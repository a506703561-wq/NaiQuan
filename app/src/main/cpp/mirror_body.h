#pragma once

#include <openxr/openxr.h>

// Optional input owned by the focused session. All calls run on its XR thread.
class MirrorBody {
public:
    MirrorBody() = default;
    MirrorBody(const MirrorBody&) = delete;
    MirrorBody& operator=(const MirrorBody&) = delete;

    void start(XrInstance instance, XrSystemId system, XrSession session);
    void sample(XrSpace local, XrTime predicted, float* buffer, int& flags);
    void stop();

private:
    XrSession session_ = XR_NULL_HANDLE;
    XrBodyTrackerBD tracker_ = XR_NULL_HANDLE;
    PFN_xrDestroyBodyTrackerBD destroy_ = nullptr;
    PFN_xrLocateBodyJointsBD locate_ = nullptr;
    PFN_xrGetBodyTrackingStateBD state_ = nullptr;
    uint32_t count_ = 0;
    XrTime unavailableAt_ = 0;
};
