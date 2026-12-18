#include "mirror_body.h"

#include <cmath>

namespace {
constexpr int kBodyFirst = 215;
constexpr int kBodyValid = 16;
static_assert(kBodyFirst + 3 * XR_BODY_JOINT_COUNT_BD == 287);
static_assert(XR_BODY_JOINT_HEAD_BD + 1 == XR_BODY_JOINT_WITHOUT_ARM_COUNT_BD);

template<class T>
T function(XrInstance instance, const char* name) {
    PFN_xrVoidFunction entry = nullptr;
    if (xrGetInstanceProcAddr(instance, name, &entry) != XR_SUCCESS) return nullptr;
    return reinterpret_cast<T>(entry);
}
} // namespace

void MirrorBody::start(XrInstance instance, XrSystemId system, XrSession session) {
    stop();
    if (!instance || !session || system == XR_NULL_SYSTEM_ID) return;

    XrSystemBodyTrackingPropertiesBD body{};
    body.type = XR_TYPE_SYSTEM_BODY_TRACKING_PROPERTIES_BD;
    XrSystemProperties properties{};
    properties.type = XR_TYPE_SYSTEM_PROPERTIES;
    properties.next = &body;
    if (xrGetSystemProperties(instance, system, &properties) != XR_SUCCESS ||
        !body.supportsBodyTracking) return;

    const auto create = function<PFN_xrCreateBodyTrackerBD>(instance, "xrCreateBodyTrackerBD");
    const auto destroy = function<PFN_xrDestroyBodyTrackerBD>(instance, "xrDestroyBodyTrackerBD");
    const auto locate = function<PFN_xrLocateBodyJointsBD>(instance, "xrLocateBodyJointsBD");
    if (!create || !destroy || !locate) return;

    // The hand pipeline supplies the fingers. Prefer the lighter lower-body set.
    XrBodyTrackerCreateInfoBD info{};
    info.type = XR_TYPE_BODY_TRACKER_CREATE_INFO_BD;
    info.jointSet = XR_BODY_JOINT_SET_BODY_WITHOUT_ARM_BD;
    XrBodyTrackerBD tracker = XR_NULL_HANDLE;
    auto result = create(session, &info, &tracker);
    if (result == XR_ERROR_FEATURE_UNSUPPORTED || result == XR_ERROR_VALIDATION_FAILURE) {
        // Some runtimes expose only the standard 24-joint set.
        info.jointSet = XR_BODY_JOINT_SET_FULL_BODY_JOINTS_BD;
        tracker = XR_NULL_HANDLE;
        result = create(session, &info, &tracker);
    }
    if (XR_FAILED(result) || !tracker) return;
    if (result != XR_SUCCESS) {
        // A session-loss notification may still have returned a valid handle.
        destroy(tracker);
        return;
    }
    session_ = session;
    tracker_ = tracker;
    count_ = info.jointSet == XR_BODY_JOINT_SET_FULL_BODY_JOINTS_BD ?
             XR_BODY_JOINT_COUNT_BD : XR_BODY_JOINT_WITHOUT_ARM_COUNT_BD;
    destroy_ = destroy;
    locate_ = locate;
    // Auxiliary metrics are optional. Never launch calibration from the mirror.
    state_ = function<PFN_xrGetBodyTrackingStateBD>(instance, "xrGetBodyTrackingStateBD");
}

void MirrorBody::sample(XrSpace local, XrTime predicted, float* buffer, int& flags) {
    if (!tracker_ || !buffer || !local || predicted <= 0) return;
    // Keep looking for newly connected trackers without querying idle ones at display rate.
    if (unavailableAt_ && predicted >= unavailableAt_ &&
        predicted - unavailableAt_ < 250'000'000) return;
    unavailableAt_ = 0;
    if (state_) {
        XrBodyTrackingStateBD state{};
        state.type = XR_TYPE_BODY_TRACKING_STATE_BD;
        const auto result = state_(session_, &state);
        if (result == XR_ERROR_FUNCTION_UNSUPPORTED || result == XR_ERROR_FEATURE_UNSUPPORTED) {
            state_ = nullptr;
        } else if (result != XR_SUCCESS || state.status != XR_BODY_TRACKING_STATUS_VALID_BD ||
                   state.message != XR_BODY_TRACKING_MESSAGE_NO_ERROR_BD) {
            unavailableAt_ = predicted;
            return;
        }
    }

    XrBodyJointsLocateInfoBD info{};
    info.type = XR_TYPE_BODY_JOINTS_LOCATE_INFO_BD;
    info.baseSpace = local;
    info.time = predicted;
    XrBodyJointLocationBD joints[XR_BODY_JOINT_COUNT_BD]{};
    XrBodyJointLocationsBD locations{};
    locations.type = XR_TYPE_BODY_JOINT_LOCATIONS_BD;
    locations.jointLocationCount = count_;
    locations.jointLocations = joints;
    if (locate_(tracker_, &info, &locations) != XR_SUCCESS ||
        locations.jointLocationCount != count_) return;

    // A missing shoulder must not discard a tracked leg. When status is absent,
    // require current tracking evidence to avoid replaying a frozen inferred pose.
    if (!state_ && !locations.allJointPosesTracked) {
        bool tracked = false;
        constexpr auto validTrack = XR_SPACE_LOCATION_POSITION_VALID_BIT |
                                    XR_SPACE_LOCATION_POSITION_TRACKED_BIT;
        for (int i = XR_BODY_JOINT_PELVIS_BD; i <= XR_BODY_JOINT_RIGHT_FOOT_BD; ++i)
            tracked |= (joints[i].locationFlags & validTrack) == validTrack;
        if (!tracked) {
            unavailableAt_ = predicted;
            return;
        }
    }

    // The owner initializes the whole frame to NaN. Leave absent joints untouched.
    for (uint32_t i = 0; i < count_; ++i) {
        const auto& joint = joints[i];
        if (!(joint.locationFlags & XR_SPACE_LOCATION_POSITION_VALID_BIT)) continue;
        const auto& p = joint.pose.position;
        if (!std::isfinite(p.x) || !std::isfinite(p.y) || !std::isfinite(p.z)) continue;
        const auto base = kBodyFirst + 3 * i;
        buffer[base] = p.x;
        buffer[base + 1] = p.y;
        buffer[base + 2] = p.z;
        if (i == XR_BODY_JOINT_PELVIS_BD) flags |= kBodyValid;
    }
}

void MirrorBody::stop() {
    if (tracker_ && destroy_) destroy_(tracker_);
    tracker_ = XR_NULL_HANDLE;
    session_ = XR_NULL_HANDLE;
    destroy_ = nullptr;
    locate_ = nullptr;
    state_ = nullptr;
    count_ = 0;
    unavailableAt_ = 0;
}
