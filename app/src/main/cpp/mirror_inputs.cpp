#include "mirror_inputs.h"

#include <android/log.h>
#include <algorithm>
#include <cmath>
#include <limits>
#include <vector>

namespace {
constexpr char kTag[] = "NaiMirrorXR";
constexpr int kUnsupported = 3;
constexpr int kPermissionDenied = 4;
constexpr int kFaceError = 7;

constexpr int kUpperFace = 1;
constexpr int kLowerFace = 2;
constexpr int kLeftHand = 4;
constexpr int kRightHand = 8;
constexpr int kHandsSupported = 32;

constexpr int kFaceOffset = 7;
constexpr int kHandsOffset = kFaceOffset + XR_FACE_EXPRESSION_COUNT_BD;
constexpr int kHandStride = 3 * XR_HAND_JOINT_COUNT_EXT;
static_assert(kHandsOffset == 59 && kHandsOffset + 2 * kHandStride == 215);

// The BD default mode is camera-only. No audio or lip-viseme input is requested.
constexpr auto kFaceOnly = XR_FACIAL_SIMULATION_MODE_DEFAULT_BD;
constexpr XrDuration kMaxFaceAge = 150'000'000;  // 150 ms in the OpenXR clock.
constexpr XrDuration kRecentFrame = 33'000'000; // Ask for a past frame on non-predictive trackers.
constexpr XrDuration kColdRetry = 1'900'000'000;
constexpr XrDuration kWarmRetry = 1'000'000'000;
constexpr XrDuration kBusyRetry = 300'000'000;

int faceError(XrResult result) {
    __android_log_print(ANDROID_LOG_WARN, kTag, "BD tracker failure result=%d", static_cast<int>(result));
    switch (result) {
        case XR_ERROR_PERMISSION_INSUFFICIENT:
            return kPermissionDenied;
        case XR_ERROR_FUNCTION_UNSUPPORTED:
        case XR_ERROR_EXTENSION_NOT_PRESENT:
        case XR_ERROR_EXTENSION_DEPENDENCY_NOT_ENABLED:
        case XR_ERROR_FEATURE_UNSUPPORTED:
            return kUnsupported;
        case XR_SESSION_LOSS_PENDING:
        case XR_ERROR_SESSION_LOST:
        case XR_ERROR_INSTANCE_LOST:
            return 9;
        default:
            return kFaceError;
    }
}

template <typename Proc>
XrResult loadProc(XrInstance instance, const char* name, Proc& out) {
    PFN_xrVoidFunction raw = nullptr;
    const XrResult result = xrGetInstanceProcAddr(instance, name, &raw);
    if (result != XR_SUCCESS) return result;
    out = reinterpret_cast<Proc>(raw);
    return out ? XR_SUCCESS : XR_ERROR_FUNCTION_UNSUPPORTED;
}

template <typename Properties>
XrResult queryProperties(XrInstance instance, XrSystemId system, Properties& extension) {
    XrSystemProperties properties{};
    properties.type = XR_TYPE_SYSTEM_PROPERTIES;
    properties.next = &extension;
    return xrGetSystemProperties(instance, system, &properties);
}

// Preserve absent channels as NaN through JNI. Kotlin distinguishes a live
// neutral pose from an absent mouth or a buffer the tracker never populated.
bool normalizeHalf(float* first, float* end, bool valid) {
    bool received = false;
    if (valid) {
        for (auto* p = first; p != end; ++p) {
            if (std::isfinite(*p) && *p >= 0.f && *p <= 1.f) received = true;
            else *p = std::numeric_limits<float>::quiet_NaN();
        }
    }
    if (!received) std::fill(first, end, std::numeric_limits<float>::quiet_NaN());
    return received;
}
}  // namespace

int MirrorInputs::start(XrInstance instance, XrSystemId system, XrSession session,
                        bool handsEnabled, bool bodyEnabled) {
    stop();
    if (!instance || system == XR_NULL_SYSTEM_ID || !session) return kFaceError;

    PFN_xrEnumerateFacialSimulationModesBD enumerate = nullptr;
    XrResult result = loadProc(instance, "xrEnumerateFacialSimulationModesBD", enumerate);
    if (result != XR_SUCCESS) return faceError(result);
    result = loadProc(instance, "xrCreateFaceTrackerBD", createFace_);
    if (result != XR_SUCCESS) return faceError(result);
    result = loadProc(instance, "xrDestroyFaceTrackerBD", destroyFace_);
    if (result != XR_SUCCESS) return faceError(result);
    result = loadProc(instance, "xrGetFacialSimulationDataBD", readFace_);
    if (result != XR_SUCCESS) return faceError(result);

    XrSystemFacialSimulationPropertiesBD support{
        XR_TYPE_SYSTEM_FACIAL_SIMULATION_PROPERTIES_BD, nullptr, XR_FALSE};
    result = queryProperties(instance, system, support);
    if (result != XR_SUCCESS) return faceError(result);
    if (!support.supportsFaceTracking) return kUnsupported;

    uint32_t count = 0;
    result = enumerate(session, 0, &count, nullptr);
    if (result != XR_SUCCESS) return faceError(result);
    if (count == 0 || count > 256) {
        __android_log_print(ANDROID_LOG_WARN, kTag, "BD modes count=%u", count);
        return kUnsupported;
    }
    std::vector<XrFacialSimulationModeBD> modes(count, XR_FACIAL_SIMULATION_MODE_MAX_ENUM_BD);
    result = enumerate(session, count, &count, modes.data());
    if (result != XR_SUCCESS) return faceError(result);
    if (count > modes.size()) return kFaceError;
    const auto end = modes.begin() + count;
    const bool cameraOnly = std::find(modes.begin(), end, kFaceOnly) != end;
    __android_log_print(ANDROID_LOG_INFO, kTag, "BD modes=%u cameraOnly=%d", count, cameraOnly);
    if (!cameraOnly) return kUnsupported;

    session_ = session;
    const int status = openFace();
    if (status) return status;

    // An unavailable hand or body tracker must not disable facial expressions.
    if (handsEnabled) startHands(instance, system, session);
    bodyEnabled_ = bodyEnabled;
    if (bodyEnabled_) body.start(instance, system, session);
    return 0;
}

int MirrorInputs::openFace() {
    faceDelay_ = 0;
    const XrFaceTrackerCreateInfoBD info{XR_TYPE_FACE_TRACKER_CREATE_INFO_BD, nullptr, kFaceOnly};
    XrFaceTrackerBD tracker = XR_NULL_HANDLE;
    const XrResult result = createFace_(session_, &info, &tracker);
    __android_log_print(ANDROID_LOG_INFO, kTag, "BD create result=%d retry=%d",
                        static_cast<int>(result), reopened_);
    if (result == XR_SUCCESS && tracker) {
        face_ = tracker;
        return 0;
    }
    if (XR_SUCCEEDED(result) && tracker) destroyFace_(tracker);
    // The previous focus owner can still be releasing its camera. Defer one
    // attempt without sleeping on the frame thread. Never retry a denial.
    if (!reopened_ && (result == XR_ERROR_LIMIT_REACHED || result == XR_ERROR_RUNTIME_FAILURE ||
                       result == XR_SESSION_NOT_FOCUSED)) return 0;
    return faceError(result);
}

void MirrorInputs::startHands(XrInstance instance, XrSystemId system, XrSession session) {
    PFN_xrCreateHandTrackerEXT create = nullptr;
    if (loadProc(instance, "xrCreateHandTrackerEXT", create) != XR_SUCCESS ||
        loadProc(instance, "xrDestroyHandTrackerEXT", destroyHand_) != XR_SUCCESS ||
        loadProc(instance, "xrLocateHandJointsEXT", locateHand_) != XR_SUCCESS) return;

    XrSystemHandTrackingPropertiesEXT support{
        XR_TYPE_SYSTEM_HAND_TRACKING_PROPERTIES_EXT, nullptr, XR_FALSE};
    if (queryProperties(instance, system, support) != XR_SUCCESS ||
        !support.supportsHandTracking) return;

    for (int side = 0; side < 2; ++side) {
        const XrHandTrackerCreateInfoEXT info{
            XR_TYPE_HAND_TRACKER_CREATE_INFO_EXT, nullptr,
            side == 0 ? XR_HAND_LEFT_EXT : XR_HAND_RIGHT_EXT, XR_HAND_JOINT_SET_DEFAULT_EXT};
        XrHandTrackerEXT tracker = XR_NULL_HANDLE;
        if (XR_SUCCEEDED(create(session, &info, &tracker))) hands_[side] = tracker;
    }
}

int MirrorInputs::sample(XrSpace local, XrTime predicted, float* buffer, int& flags) {
    if (!session_ || !buffer) return kFaceError;
    if (predicted <= 0) return 0;
    const int result = sampleFace(predicted, buffer + kFaceOffset, flags);
    if (result != 0) return result;
    if (local) {
        sampleHands(local, predicted, buffer, flags);
        if (bodyEnabled_) body.sample(local, predicted, buffer, flags);
    }
    return 0;
}

int MirrorInputs::sampleFace(XrTime predicted, float* weights, int& flags) {
    if (!gapStart_) gapStart_ = predicted;
    const XrDuration retryAfter = !face_ ? kBusyRetry : (receivedFace_ ? kWarmRetry : kColdRetry);
    if (!reopened_ && predicted - gapStart_ >= retryAfter) {
        reopened_ = true;
        if (face_) {
            const XrResult release = destroyFace_(face_);
            if (XR_SUCCEEDED(release)) face_ = XR_NULL_HANDLE;
            if (release != XR_SUCCESS) return faceError(release);
        }
        const int status = openFace();
        if (status) return status;
    }
    if (!face_) return 0;
    // A tracker may also accept the future timestamp but leave the sample
    // empty. Try the recent frame on the single cold/warm reacquisition.
    if (reopened_ && predicted > kRecentFrame) faceDelay_ = kRecentFrame;
    const float missing = std::numeric_limits<float>::quiet_NaN();
    float* const end = weights + XR_FACE_EXPRESSION_COUNT_BD;
    XrFacialSimulationDataBD data{};
    auto sample = [&](XrDuration delay) {
        const XrFacialSimulationDataGetInfoBD info{
            XR_TYPE_FACIAL_SIMULATION_DATA_GET_INFO_BD, nullptr, predicted - delay};
        data = {XR_TYPE_FACIAL_SIMULATION_DATA_BD, nullptr, XR_FACE_EXPRESSION_COUNT_BD,
                weights, XR_FALSE, XR_FALSE, 0};
        return readFace_(face_, &info, &data);
    };
    XrResult result = sample(faceDelay_);
    // Some providers reject a predicted (future) XR time. Switch the face
    // query alone to a recent frame and still validate against display time.
    // A denial, stale sample or lost session must never enter this path.
    if (result == XR_ERROR_TIME_INVALID && !faceDelay_ && predicted > kRecentFrame) {
        faceDelay_ = kRecentFrame;
        std::fill(weights, end, missing);
        result = sample(faceDelay_);
        __android_log_print(ANDROID_LOG_INFO, kTag, "BD recent-frame retry result=%d",
                            static_cast<int>(result));
    }
    const bool current = result == XR_SUCCESS &&
                         data.faceExpressionWeightCount == XR_FACE_EXPRESSION_COUNT_BD &&
                         data.time > 0 && std::abs(predicted - data.time) <= kMaxFaceAge;
    const int providerMask = (data.isUpperFaceDataValid ? kUpperFace : 0) |
                             (data.isLowerFaceDataValid ? kLowerFace : 0);
    if (current) {
        // The two validity fields are independent in XR_BD_facial_simulation.
        float* const lower = weights + XR_FACE_EXPRESSION_NOSE_SNEER_L_BD;
        if (normalizeHalf(weights, lower, data.isUpperFaceDataValid)) flags |= kUpperFace;
        if (normalizeHalf(lower, end, data.isLowerFaceDataValid)) flags |= kLowerFace;
    } else {
        std::fill(weights, end, missing);
    }
    const int mask = flags & (kUpperFace | kLowerFace);
    // A successful read with an untouched zero-filled buffer must not disable
    // the one cold-start retry. Neutral frames remain usable after acquisition.
    const bool acquired = mask && (receivedFace_ ||
        std::any_of(weights, end, [](float v) { return v > 0.f; }));
    // Separate a rejected frame from a camera that is not producing any.
    // The low bits record only which regions the runtime marked valid.
    const int state = result != XR_SUCCESS ? 1 :
        data.faceExpressionWeightCount != XR_FACE_EXPRESSION_COUNT_BD ? 2 :
        !providerMask ? 3 : data.time <= 0 ? 4 : !current ? 5 :
        !mask ? 6 : !acquired ? 7 : 8;
    readStatus_ = state * 10 + providerMask;
    // Record only stream state, never a weight, joint, expression or image.
    if ((mask != reportedFace_ && (!lastReport_ || predicted - lastReport_ >= 1'000'000'000)) ||
        (acquired && !receivedFace_)) {
        __android_log_print(ANDROID_LOG_INFO, kTag, "BD read result=%d count=%u current=%d valid=%d acquired=%d status=%d",
                            static_cast<int>(result), data.faceExpressionWeightCount, current, mask, acquired, readStatus_);
        lastReport_ = predicted;
        reportedFace_ = mask;
    }
    if (acquired) {
        gapStart_ = 0;
        receivedFace_ = true;
        reopened_ = false;
    }
    if (result != XR_SUCCESS && result != XR_ERROR_TIME_INVALID &&
        result != XR_SESSION_NOT_FOCUSED && result != XR_ERROR_RUNTIME_FAILURE)
        return faceError(result);
    return 0;
}

void MirrorInputs::sampleHands(XrSpace local, XrTime predicted, float* buffer, int& flags) const {
    const XrHandJointsLocateInfoEXT info{
        XR_TYPE_HAND_JOINTS_LOCATE_INFO_EXT, nullptr, local, predicted};
    constexpr XrSpaceLocationFlags required =
        XR_SPACE_LOCATION_POSITION_VALID_BIT | XR_SPACE_LOCATION_POSITION_TRACKED_BIT;
    for (int side = 0; side < 2; ++side) {
        if (!hands_[side]) continue;
        flags |= kHandsSupported;
        XrHandJointLocationEXT joints[XR_HAND_JOINT_COUNT_EXT]{};
        XrHandJointLocationsEXT locations{
            XR_TYPE_HAND_JOINT_LOCATIONS_EXT, nullptr, XR_FALSE, XR_HAND_JOINT_COUNT_EXT, joints};
        if (locateHand_(hands_[side], &info, &locations) != XR_SUCCESS ||
            !locations.isActive || locations.jointCount != XR_HAND_JOINT_COUNT_EXT) continue;

        float* const out = buffer + kHandsOffset + side * kHandStride;
        for (int i = 0; i < XR_HAND_JOINT_COUNT_EXT; ++i) {
            if ((joints[i].locationFlags & required) != required) continue;
            const XrVector3f& p = joints[i].pose.position;
            if (!std::isfinite(p.x) || !std::isfinite(p.y) || !std::isfinite(p.z)) continue;
            out[3 * i] = p.x;
            out[3 * i + 1] = p.y;
            out[3 * i + 2] = p.z;
            flags |= side == 0 ? kLeftHand : kRightHand;
        }
    }
}

void MirrorInputs::stop() {
    if (bodyEnabled_) body.stop();
    bodyEnabled_ = false;
    for (auto& hand : hands_) {
        if (hand) destroyHand_(hand);
        hand = XR_NULL_HANDLE;
    }
    if (face_) destroyFace_(face_);
    face_ = XR_NULL_HANDLE;
    session_ = XR_NULL_HANDLE;
    gapStart_ = lastReport_ = 0;
    reportedFace_ = -1;
    readStatus_ = 0;
    receivedFace_ = reopened_ = false;
    destroyHand_ = nullptr;
    locateHand_ = nullptr;
    createFace_ = nullptr;
    destroyFace_ = nullptr;
    readFace_ = nullptr;
}
