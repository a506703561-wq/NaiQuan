#pragma once

#include <openxr/openxr.h>

// Owned by the XR session thread. Losing focus suspends sampling, but the session's
// action set stays attached until teardown, even if no controllers are connected.
class MirrorControllers {
public:
    MirrorControllers() = default;
    MirrorControllers(const MirrorControllers&) = delete;
    MirrorControllers& operator=(const MirrorControllers&) = delete;

    void start(XrInstance instance, XrSession session);
    void sample(XrSpace local, XrTime predicted, float* buffer, int& flags);
    void stop();

private:
    enum Input { Grip, Aim, Squeeze, Trigger, Primary, Secondary, Menu, InputCount };
    XrSession session_ = XR_NULL_HANDLE;
    XrActionSet set_ = XR_NULL_HANDLE;
    XrAction actions_[InputCount]{};
    XrPath hands_[2]{};
    XrSpace poses_[2][2]{};  // [Grip or Aim][left or right]
};
