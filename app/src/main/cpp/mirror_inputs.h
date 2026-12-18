#pragma once

#include <openxr/openxr.h>
#include "mirror_body.h"

// Owned by the XR frame loop. Stop tracking before destroying its session.
class MirrorInputs final {
public:
    MirrorInputs() = default;
    MirrorInputs(const MirrorInputs&) = delete;
    MirrorInputs& operator=(const MirrorInputs&) = delete;

    int start(XrInstance instance, XrSystemId system, XrSession session,
              bool handsEnabled, bool bodyEnabled);
    // The caller resets the frame to NaNs and clears the flags before sampling.
    int sample(XrSpace local, XrTime predicted, float* buffer, int& flags);
    // Service state only. Never retains a frame or an expression coefficient.
    int readStatus() const { return readStatus_; }
    void stop();

private:
    void startHands(XrInstance instance, XrSystemId system, XrSession session);
    int openFace();
    int sampleFace(XrTime predicted, float* weights, int& flags);
    void sampleHands(XrSpace local, XrTime predicted, float* buffer, int& flags) const;

    XrSession session_ = XR_NULL_HANDLE;
    XrFaceTrackerBD face_ = XR_NULL_HANDLE;
    PFN_xrCreateFaceTrackerBD createFace_ = nullptr;
    PFN_xrDestroyFaceTrackerBD destroyFace_ = nullptr;
    PFN_xrGetFacialSimulationDataBD readFace_ = nullptr;
    XrTime gapStart_ = 0, lastReport_ = 0;
    XrDuration faceDelay_ = 0;
    int reportedFace_ = -1;
    int readStatus_ = 0;
    bool receivedFace_ = false, reopened_ = false;
    XrHandTrackerEXT hands_[2] = {XR_NULL_HANDLE, XR_NULL_HANDLE};
    PFN_xrDestroyHandTrackerEXT destroyHand_ = nullptr;
    PFN_xrLocateHandJointsEXT locateHand_ = nullptr;
    MirrorBody body;
    bool bodyEnabled_ = false;
};
