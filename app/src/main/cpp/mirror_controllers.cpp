#include "mirror_controllers.h"

#include <algorithm>
#include <cmath>
#include <cstdio>
#include <initializer_list>

namespace {
constexpr const char* kHands[] = {"/user/hand/left", "/user/hand/right"};
constexpr int kBase = 287;
constexpr int kStride = 12;
constexpr int kAimBase = kBase + 2 * kStride;
constexpr int kPoseSize = 7;
static_assert(kAimBase + 2 * kPoseSize == 325);

// Never bind /input/system/click. PICO Ultra, PICO 4 and Touch expose the
// application menu on the left only. Neo3 exposes it on both controllers.
enum class Layout { Touch, Neo3, Simple };
struct Profile {
    const char* path;
    Layout layout;
};
constexpr Profile kProfiles[] = {
    {"/interaction_profiles/bytedance/pico_ultra_controller_bd", Layout::Touch},
    {"/interaction_profiles/bytedance/pico4_controller", Layout::Touch},
    {"/interaction_profiles/bytedance/pico_neo3_controller", Layout::Neo3},
    {"/interaction_profiles/oculus/touch_controller", Layout::Touch},
    {"/interaction_profiles/khr/simple_controller", Layout::Simple},
};

// Write only complete, tracked poses. Unavailable rays retain the caller's NaNs.
bool pose(XrSession session, XrAction action, XrPath hand, XrSpace space,
          XrSpace local, XrTime predicted, float* out) {
    if (!space) return false;
    XrActionStateGetInfo info{XR_TYPE_ACTION_STATE_GET_INFO};
    info.action = action;
    info.subactionPath = hand;
    XrActionStatePose state{XR_TYPE_ACTION_STATE_POSE};
    if (xrGetActionStatePose(session, &info, &state) != XR_SUCCESS || !state.isActive) return false;
    XrSpaceLocation location{XR_TYPE_SPACE_LOCATION};
    // A stale last-known position must not displace a currently tracked palm.
    constexpr XrSpaceLocationFlags required = XR_SPACE_LOCATION_POSITION_VALID_BIT |
        XR_SPACE_LOCATION_POSITION_TRACKED_BIT | XR_SPACE_LOCATION_ORIENTATION_VALID_BIT;
    if (xrLocateSpace(space, local, predicted, &location) != XR_SUCCESS ||
        (location.locationFlags & required) != required) return false;
    const auto& p = location.pose.position;
    const auto& q = location.pose.orientation;
    const float norm = q.x*q.x + q.y*q.y + q.z*q.z + q.w*q.w;
    if (!std::isfinite(p.x) || !std::isfinite(p.y) || !std::isfinite(p.z) ||
        !(norm > .98f && norm < 1.02f)) return false;
    out[0] = p.x; out[1] = p.y; out[2] = p.z;
    out[3] = q.x; out[4] = q.y; out[5] = q.z; out[6] = q.w;
    return true;
}

float axis(XrSession session, XrAction action, XrPath hand) {
    XrActionStateGetInfo info{XR_TYPE_ACTION_STATE_GET_INFO};
    info.action = action;
    info.subactionPath = hand;
    XrActionStateFloat state{XR_TYPE_ACTION_STATE_FLOAT};
    if (xrGetActionStateFloat(session, &info, &state) != XR_SUCCESS ||
        !state.isActive || !std::isfinite(state.currentState)) return 0.f;
    return std::clamp(state.currentState, 0.f, 1.f);
}

float button(XrSession session, XrAction action, XrPath hand) {
    XrActionStateGetInfo info{XR_TYPE_ACTION_STATE_GET_INFO};
    info.action = action;
    info.subactionPath = hand;
    XrActionStateBoolean state{XR_TYPE_ACTION_STATE_BOOLEAN};
    return xrGetActionStateBoolean(session, &info, &state) == XR_SUCCESS &&
           state.isActive && state.currentState ? 1.f : 0.f;
}
}  // namespace

void MirrorControllers::start(XrInstance instance, XrSession session) {
    if (session == session_) return;
    stop();
    if (!instance || !session) return;
    for (int hand = 0; hand < 2; ++hand) {
        if (xrStringToPath(instance, kHands[hand], &hands_[hand]) != XR_SUCCESS) return;
    }
    XrActionSetCreateInfo setInfo{XR_TYPE_ACTION_SET_CREATE_INFO};
    std::snprintf(setInfo.actionSetName, sizeof(setInfo.actionSetName), "mirror");
    std::snprintf(setInfo.localizedActionSetName, sizeof(setInfo.localizedActionSetName), "奶镜");
    XrActionSet created = XR_NULL_HANDLE;
    if (xrCreateActionSet(instance, &setInfo, &created) != XR_SUCCESS) return;
    set_ = created;

    struct Action { const char* name; const char* display; XrActionType type; };
    constexpr Action definitions[] = {
        {"grip", "手柄位置", XR_ACTION_TYPE_POSE_INPUT},
        {"aim", "手柄指向", XR_ACTION_TYPE_POSE_INPUT},
        {"squeeze", "握把", XR_ACTION_TYPE_FLOAT_INPUT},
        {"trigger", "扳机", XR_ACTION_TYPE_FLOAT_INPUT},
        {"primary", "X / A", XR_ACTION_TYPE_BOOLEAN_INPUT},
        {"secondary", "Y / B", XR_ACTION_TYPE_BOOLEAN_INPUT},
        {"menu", "菜单", XR_ACTION_TYPE_BOOLEAN_INPUT},
    };
    static_assert(sizeof(definitions) / sizeof(Action) == InputCount);
    for (int i = 0; i < InputCount; ++i) {
        XrActionCreateInfo info{XR_TYPE_ACTION_CREATE_INFO};
        std::snprintf(info.actionName, sizeof(info.actionName), "%s", definitions[i].name);
        std::snprintf(info.localizedActionName, sizeof(info.localizedActionName), "%s", definitions[i].display);
        info.actionType = definitions[i].type;
        info.countSubactionPaths = 2;
        info.subactionPaths = hands_;
        if (xrCreateAction(set_, &info, &actions_[i]) != XR_SUCCESS) return stop();
    }

    // Unsupported vendor profiles can be rejected independently of the core ones.
    bool accepted = false;
    for (const Profile& profile : kProfiles) {
        XrInteractionProfileSuggestedBinding suggestion{XR_TYPE_INTERACTION_PROFILE_SUGGESTED_BINDING};
        if (xrStringToPath(instance, profile.path, &suggestion.interactionProfile) != XR_SUCCESS) continue;
        XrActionSuggestedBinding bindings[2 * InputCount]{};
        suggestion.suggestedBindings = bindings;
        for (int hand = 0; hand < 2; ++hand) {
            auto bind = [&](Input input, const char* component) {
                char path[XR_MAX_PATH_LENGTH];
                std::snprintf(path, sizeof(path), "%s/input/%s", kHands[hand], component);
                XrPath binding = XR_NULL_PATH;
                if (xrStringToPath(instance, path, &binding) == XR_SUCCESS)
                    bindings[suggestion.countSuggestedBindings++] = {actions_[input], binding};
            };
            bind(Grip, "grip/pose");
            bind(Aim, "aim/pose");
            if (profile.layout == Layout::Simple) {
                // OpenXR converts the digital Select value to 0.0 / 1.0.
                bind(Trigger, "select/click");
            } else {
                bind(Squeeze, "squeeze/value");
                bind(Trigger, "trigger/value");
                bind(Primary, hand == 0 ? "x/click" : "a/click");
                bind(Secondary, hand == 0 ? "y/click" : "b/click");
            }
            if (hand == 0 || profile.layout != Layout::Touch) bind(Menu, "menu/click");
        }
        if (suggestion.countSuggestedBindings &&
            xrSuggestInteractionProfileBindings(instance, &suggestion) == XR_SUCCESS) accepted = true;
    }
    if (!accepted) return stop();
    XrSessionActionSetsAttachInfo attach{XR_TYPE_SESSION_ACTION_SETS_ATTACH_INFO};
    attach.countActionSets = 1;
    attach.actionSets = &set_;
    if (xrAttachSessionActionSets(session, &attach) != XR_SUCCESS) return stop();
    session_ = session;
    for (int hand = 0; hand < 2; ++hand) {
        XrActionSpaceCreateInfo info{XR_TYPE_ACTION_SPACE_CREATE_INFO};
        info.subactionPath = hands_[hand];
        info.poseInActionSpace.orientation.w = 1.f;
        for (Input input : {Grip, Aim}) {
            info.action = actions_[input];
            XrSpace space = XR_NULL_HANDLE;
            if (xrCreateActionSpace(session, &info, &space) == XR_SUCCESS) poses_[input][hand] = space;
        }
    }
}

void MirrorControllers::sample(XrSpace local, XrTime predicted, float* buffer, int& flags) {
    if (!session_ || !local || !buffer) return;
    XrActiveActionSet active{set_, XR_NULL_PATH};
    XrActionsSyncInfo sync{XR_TYPE_ACTIONS_SYNC_INFO};
    sync.countActiveActionSets = 1;
    sync.activeActionSets = &active;
    // XR_SESSION_NOT_FOCUSED is a positive result, yet no actions may be consumed.
    if (xrSyncActions(session_, &sync) != XR_SUCCESS) return;
    for (int hand = 0; hand < 2; ++hand) {
        float* out = buffer + kBase + hand * kStride;
        if (!pose(session_, actions_[Grip], hands_[hand], poses_[Grip][hand], local, predicted, out)) continue;
        pose(session_, actions_[Aim], hands_[hand], poses_[Aim][hand], local, predicted,
             buffer + kAimBase + hand * kPoseSize);
        out[7] = axis(session_, actions_[Squeeze], hands_[hand]);
        out[8] = axis(session_, actions_[Trigger], hands_[hand]);
        out[9] = button(session_, actions_[Primary], hands_[hand]);
        out[10] = button(session_, actions_[Secondary], hands_[hand]);
        out[11] = button(session_, actions_[Menu], hands_[hand]);
        flags |= 128 << hand;
    }
}

void MirrorControllers::stop() {
    session_ = XR_NULL_HANDLE;
    for (auto& pair : poses_) {
        for (XrSpace& space : pair) {
            if (space) xrDestroySpace(space);
            space = XR_NULL_HANDLE;
        }
    }
    // Destroying an action set also destroys all of its actions.
    if (set_) xrDestroyActionSet(set_);
    set_ = XR_NULL_HANDLE;
    for (XrAction& action : actions_) action = XR_NULL_HANDLE;
    for (XrPath& hand : hands_) hand = XR_NULL_PATH;
}
