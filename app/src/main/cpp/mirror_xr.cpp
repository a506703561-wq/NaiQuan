#define XR_USE_PLATFORM_ANDROID
#define XR_USE_GRAPHICS_API_OPENGL_ES
#include <android/log.h>
#include <jni.h>
#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <GLES3/gl3.h>
#include <openxr/openxr.h>
#include <openxr/openxr_platform.h>

#include "mirror_inputs.h"
#include "mirror_controllers.h"

#include <algorithm>
#include <array>
#include <atomic>
#include <chrono>
#include <cmath>
#include <cstring>
#include <limits>
#include <mutex>
#include <thread>
#include <vector>

namespace {
using Clock = std::chrono::steady_clock;
using namespace std::chrono_literals;

constexpr char kTag[] = "NaiMirrorXR";
constexpr uint32_t kEyeCount = 2;
constexpr uint32_t kMaxSide = 1440;
constexpr int kPoseSize = 325;
constexpr int kHeadValid = 64;
constexpr int kFaceValid = 3;
constexpr int kLocalChanged = 512;
constexpr int kHeadTracked = 1024;
constexpr int kImagePresented = 2048;
constexpr auto kFocusGrace = 1200ms;
// The Activity watchdog still covers blocking vendor calls. Leave it room
// to run even if READY and input focus arrive several seconds apart.
constexpr auto kReadyWait = 4200ms;
constexpr auto kInitialFocusWait = 6500ms;
constexpr auto kFocusGraceNs = std::chrono::duration_cast<std::chrono::nanoseconds>(kFocusGrace).count();
constexpr XrViewConfigurationType kStereo = XR_VIEW_CONFIGURATION_TYPE_PRIMARY_STEREO;
constexpr XrSpaceLocationFlags kPoseValid = XR_SPACE_LOCATION_POSITION_VALID_BIT |
                                             XR_SPACE_LOCATION_ORIENTATION_VALID_BIT;
constexpr XrSpaceLocationFlags kPoseTracked = XR_SPACE_LOCATION_POSITION_TRACKED_BIT |
                                               XR_SPACE_LOCATION_ORIENTATION_TRACKED_BIT;

// Only the owner thread touches EGL, OpenXR or tracking data. Exit from a stale
// activity must not cancel a new mirror, even while its loader is starting.
std::mutex ownerLock;
jobject activeHost = nullptr;
std::atomic<bool> exitRequested{false};

bool clearException(JNIEnv* env) {
    if (!env->ExceptionCheck()) return false;
    env->ExceptionClear();
    return true;
}

const char* stateName(XrSessionState state) {
    switch (state) {
        case XR_SESSION_STATE_IDLE: return "IDLE";
        case XR_SESSION_STATE_READY: return "READY";
        case XR_SESSION_STATE_SYNCHRONIZED: return "SYNCHRONIZED";
        case XR_SESSION_STATE_VISIBLE: return "VISIBLE";
        case XR_SESSION_STATE_FOCUSED: return "FOCUSED";
        case XR_SESSION_STATE_STOPPING: return "STOPPING";
        case XR_SESSION_STATE_LOSS_PENDING: return "LOSS_PENDING";
        case XR_SESSION_STATE_EXITING: return "EXITING";
        default: return "UNKNOWN";
    }
}

int xrError(const char* op, XrResult result, int fallback) {
    __android_log_print(ANDROID_LOG_WARN, kTag, "XR %s result=%d stage=%d",
                        op, static_cast<int>(result), fallback);
    if (result == XR_ERROR_PERMISSION_INSUFFICIENT) return 4;
    if (result == XR_ERROR_RUNTIME_UNAVAILABLE) return 1;
    if (result == XR_ERROR_SESSION_LOST || result == XR_ERROR_INSTANCE_LOST ||
        result == XR_SESSION_LOSS_PENDING) return 9;
    return fallback;
}

int stageError(const char* op, int status) {
    __android_log_print(ANDROID_LOG_WARN, kTag, "XR %s failed stage=%d", op, status);
    return status;
}

// Inverse rigid eye pose followed by the asymmetric GLES projection. The
// resulting matrix uses the same column-major convention as android.opengl.
bool makeViewProjection(const XrView& eye, float* out) {
    const auto& q = eye.pose.orientation;
    const auto& p = eye.pose.position;
    const float x = q.x, y = q.y, z = q.z, w = q.w;
    float view[16] = {
        1 - 2*(y*y + z*z), 2*(x*y - z*w), 2*(x*z + y*w), 0,
        2*(x*y + z*w), 1 - 2*(x*x + z*z), 2*(y*z - x*w), 0,
        2*(x*z - y*w), 2*(y*z + x*w), 1 - 2*(x*x + y*y), 0,
        0, 0, 0, 1
    };
    for (int i = 0; i < 3; ++i)
        view[12+i] = -(view[i]*p.x + view[4+i]*p.y + view[8+i]*p.z);
    const float l = std::tan(eye.fov.angleLeft), r = std::tan(eye.fov.angleRight);
    const float d = std::tan(eye.fov.angleDown), u = std::tan(eye.fov.angleUp);
    if (!(r > l && u > d)) return false;
    constexpr float n = .035f, f = 30.f;
    for (int i = 0; i < 16; i += 4) {
        out[i] = (2*view[i] + (r+l)*view[i+2]) / (r-l);
        out[i+1] = (2*view[i+1] + (u+d)*view[i+2]) / (u-d);
        out[i+2] = -((f+n)*view[i+2] + 2*f*n*view[i+3]) / (f-n);
        out[i+3] = -view[i+2];
    }
    return std::all_of(out, out + 16, [](float value) { return std::isfinite(value); });
}

struct Eye {
    XrSwapchain chain = XR_NULL_HANDLE;
    std::vector<XrSwapchainImageOpenGLESKHR> images;
    GLuint framebuffer = 0, depthStencil = 0;
    GLsizei width = 0, height = 0;

    int create(XrSession session, const XrViewConfigurationView& view, int64_t format) {
        const auto w = view.recommendedImageRectWidth, h = view.recommendedImageRectHeight;
        if (!w || !h || !view.maxImageRectWidth || !view.maxImageRectHeight) return 6;
        const double scale = std::min({1.0, double(std::min(kMaxSide, view.maxImageRectWidth))/w,
                                      double(std::min(kMaxSide, view.maxImageRectHeight))/h});
        width = std::max(1, static_cast<int>(w*scale));
        height = std::max(1, static_cast<int>(h*scale));
        XrSwapchainCreateInfo info{XR_TYPE_SWAPCHAIN_CREATE_INFO};
        info.usageFlags = XR_SWAPCHAIN_USAGE_COLOR_ATTACHMENT_BIT | XR_SWAPCHAIN_USAGE_SAMPLED_BIT;
        info.format = format;
        info.sampleCount = info.faceCount = info.arraySize = info.mipCount = 1;
        info.width = width;
        info.height = height;
        XrResult result = xrCreateSwapchain(session, &info, &chain);
        if (result != XR_SUCCESS) return xrError("xrCreateSwapchain", result, 6);
        uint32_t count = 0;
        result = xrEnumerateSwapchainImages(chain, 0, &count, nullptr);
        if (result != XR_SUCCESS || !count || count > 128) return xrError("swapchain count", result, 6);
        images.resize(count, XrSwapchainImageOpenGLESKHR{XR_TYPE_SWAPCHAIN_IMAGE_OPENGL_ES_KHR});
        result = xrEnumerateSwapchainImages(chain, count, &count,
                reinterpret_cast<XrSwapchainImageBaseHeader*>(images.data()));
        if (result != XR_SUCCESS || count != images.size()) return xrError("swapchain images", result, 6);

        glGenFramebuffers(1, &framebuffer);
        glBindFramebuffer(GL_FRAMEBUFFER, framebuffer);
        glGenRenderbuffers(1, &depthStencil);
        glBindRenderbuffer(GL_RENDERBUFFER, depthStencil);
        glRenderbufferStorage(GL_RENDERBUFFER, GL_DEPTH24_STENCIL8, width, height);
        glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_STENCIL_ATTACHMENT,
                                  GL_RENDERBUFFER, depthStencil);
        glBindRenderbuffer(GL_RENDERBUFFER, 0);
        glBindFramebuffer(GL_FRAMEBUFFER, 0);
        return framebuffer && depthStencil && glGetError() == GL_NO_ERROR ? 0 : stageError("eye FBO", 6);
    }

    void destroy() {
        if (framebuffer) glDeleteFramebuffers(1, &framebuffer);
        if (depthStencil) glDeleteRenderbuffers(1, &depthStencil);
        // Color textures belong to the OpenXR runtime.
        if (chain) xrDestroySwapchain(chain);
    }
};

class MirrorSession {
public:
    MirrorSession(JNIEnv* e, jobject h) : env(e), host(h) {}
    ~MirrorSession();
    int run(jobject activity, bool allowHands);

private:
    JNIEnv* env;
    jobject host;
    jobject app = nullptr;
    jmethodID shouldExit = nullptr, glReady = nullptr, glRelease = nullptr;
    jmethodID onPose = nullptr, drawEye = nullptr, onStage = nullptr;
    jfloatArray poseArray = nullptr, matrixArray = nullptr;
    std::array<float, kPoseSize> data{};
    XrInstance instance = XR_NULL_HANDLE;
    XrSystemId system = XR_NULL_SYSTEM_ID;
    XrSession session = XR_NULL_HANDLE;
    XrSpace local = XR_NULL_HANDLE, viewSpace = XR_NULL_HANDLE;
    XrEnvironmentBlendMode blend = XR_ENVIRONMENT_BLEND_MODE_OPAQUE;
    XrSessionState state = XR_SESSION_STATE_UNKNOWN;
    bool waited = false, renderRequested = false, previewSent = false, liveSent = false;
    bool firstFace = false;
    uint32_t loggedReadStates = 0;
    int stateReports = 0;
    bool hands = false, body = false, running = false, focused = false;
    bool glStarted = false, lost = false, done = false;
    bool stopping = false, obscured = false, presented = false;
    XrTime obscuredAt = 0;
    Clock::time_point focusDeadline{};
    std::vector<XrTime> localChanges;
    EGLDisplay display = EGL_NO_DISPLAY;
    EGLConfig config = nullptr;
    EGLContext context = EGL_NO_CONTEXT;
    EGLSurface surface = EGL_NO_SURFACE;
    bool eglInitialized = false;
    Eye eyes[kEyeCount];
    MirrorInputs inputs;
    MirrorControllers controllers;
    Clock::time_point lastHead{}, lastFace{}, lastImage{};
    bool faceSeen = false;

    bool bindHost(jobject activity);
    void stage(int code, int detail);
    bool cancelled();
    int createInstance(bool allowHands);
    int createSession();
    bool openGL(const XrGraphicsRequirementsOpenGLESKHR& requirements);
    int prepareEyes();
    int poll();
    int frame();
    int sample(XrTime time, bool& headValid);
    int render(XrTime time, bool live, XrCompositionLayerProjectionView* projection, bool& ready);
    int draw(Eye& eye, const float* matrix);
    void finishSession();
};

bool MirrorSession::bindHost(jobject activity) {
    jclass cls = env->GetObjectClass(host);
    if (!cls) return false;
    shouldExit = env->GetMethodID(cls, "shouldExit", "()Z");
    if (shouldExit) glReady = env->GetMethodID(cls, "onGlReady", "()V");
    if (glReady) glRelease = env->GetMethodID(cls, "onGlRelease", "()V");
    if (glRelease) onPose = env->GetMethodID(cls, "onPose", "(J[FI)Z");
    if (onPose) drawEye = env->GetMethodID(cls, "drawEye", "([FII)V");
    if (drawEye) {
        onStage = env->GetMethodID(cls, "onStage", "(II)V");
        if (clearException(env)) onStage = nullptr;  // Optional with an older host.
    }
    env->DeleteLocalRef(cls);
    if (!drawEye) return false;
    app = env->NewGlobalRef(activity);
    if (app) poseArray = env->NewFloatArray(kPoseSize);
    if (poseArray) matrixArray = env->NewFloatArray(16);
    return matrixArray != nullptr;
}

// Coarse milestones only. Never forward a pose, weights or timestamps to the
// diagnostic callback. A broken diagnostic sink must not stop the session.
void MirrorSession::stage(int code, int detail) {
    if (!onStage) return;
    env->CallVoidMethod(host, onStage, static_cast<jint>(code), static_cast<jint>(detail));
    if (clearException(env)) onStage = nullptr;
}

bool MirrorSession::cancelled() {
    if (done || exitRequested.load(std::memory_order_acquire)) return true;
    const auto stop = env->CallBooleanMethod(host, shouldExit);
    return clearException(env) || stop == JNI_TRUE;
}

int MirrorSession::createInstance(bool allowHands) {
    JavaVM* vm = nullptr;
    if (env->GetJavaVM(&vm) != JNI_OK || !vm) return 1;
    PFN_xrVoidFunction proc = nullptr;
    XrResult result = xrGetInstanceProcAddr(XR_NULL_HANDLE, "xrInitializeLoaderKHR", &proc);
    if (result != XR_SUCCESS || !proc) return xrError("resolve xrInitializeLoaderKHR", result, 1);
    XrLoaderInitInfoAndroidKHR loader{XR_TYPE_LOADER_INIT_INFO_ANDROID_KHR};
    loader.applicationVM = vm;
    loader.applicationContext = app;
    result = reinterpret_cast<PFN_xrInitializeLoaderKHR>(proc)(
            reinterpret_cast<const XrLoaderInitInfoBaseHeaderKHR*>(&loader));
    if (result != XR_SUCCESS) return xrError("xrInitializeLoaderKHR", result, 1);

    uint32_t count = 0;
    result = xrEnumerateInstanceExtensionProperties(nullptr, 0, &count, nullptr);
    if (result != XR_SUCCESS || !count || count > 4096) return xrError("extension count", result, 1);
    std::vector<XrExtensionProperties> extensions(count, XrExtensionProperties{XR_TYPE_EXTENSION_PROPERTIES});
    result = xrEnumerateInstanceExtensionProperties(nullptr, count, &count, extensions.data());
    if (result != XR_SUCCESS) return xrError("xrEnumerateInstanceExtensionProperties", result, 1);
    auto supports = [&](const char* name) {
        return std::any_of(extensions.begin(), extensions.end(), [name](const auto& e) {
            return std::strcmp(e.extensionName, name) == 0;
        });
    };
    stage(1, (supports(XR_BD_FACIAL_SIMULATION_EXTENSION_NAME) ? 1 : 0) |
             (supports(XR_ANDROID_FACE_TRACKING_EXTENSION_NAME) ? 2 : 0) |
             (supports(XR_FB_FACE_TRACKING2_EXTENSION_NAME) ? 4 : 0) |
             (supports(XR_MND_HEADLESS_EXTENSION_NAME) ? 8 : 0));
    __android_log_print(ANDROID_LOG_INFO, kTag,
                        "Extensions BD_face=%d Android_face=%d FB_face2=%d EXT_hand=%d BD_body=%d",
                        supports(XR_BD_FACIAL_SIMULATION_EXTENSION_NAME),
                        supports(XR_ANDROID_FACE_TRACKING_EXTENSION_NAME),
                        supports(XR_FB_FACE_TRACKING2_EXTENSION_NAME),
                        supports(XR_EXT_HAND_TRACKING_EXTENSION_NAME),
                        supports(XR_BD_BODY_TRACKING_EXTENSION_NAME));
    if (!supports(XR_KHR_ANDROID_CREATE_INSTANCE_EXTENSION_NAME) ||
        !supports(XR_KHR_OPENGL_ES_ENABLE_EXTENSION_NAME)) return stageError("Android/GLES extensions", 1);
    if (!supports(XR_BD_FACIAL_SIMULATION_EXTENSION_NAME)) return stageError("BD extension", 2);

    enum : unsigned { Hand = 1, Body = 2, Metrics = 4, Controller = 8, Ultra = 16 };
    unsigned available = 0;
    if (allowHands && supports(XR_EXT_HAND_TRACKING_EXTENSION_NAME)) available |= Hand;
    if (supports(XR_BD_BODY_TRACKING_EXTENSION_NAME)) {
        available |= Body;
        if (supports(XR_BD_BODY_TRACKING_AUXILIARY_METRICS_EXTENSION_NAME)) available |= Metrics;
    }
    if (supports(XR_BD_CONTROLLER_INTERACTION_EXTENSION_NAME)) available |= Controller;
    if (supports(XR_BD_ULTRA_CONTROLLER_INTERACTION_EXTENSION_NAME)) available |= Ultra;

    XrInstanceCreateInfoAndroidKHR android{XR_TYPE_INSTANCE_CREATE_INFO_ANDROID_KHR};
    android.applicationVM = vm;
    android.applicationActivity = app;
    XrInstanceCreateInfo info{XR_TYPE_INSTANCE_CREATE_INFO};
    info.next = &android;
    std::strcpy(info.applicationInfo.applicationName, "NaiQuan");
    std::strcpy(info.applicationInfo.engineName, "NaiQuan Mirror");
    info.applicationInfo.applicationVersion = info.applicationInfo.engineVersion = 1;
    info.applicationInfo.apiVersion = XR_MAKE_VERSION(1, 0, 0);

    // Some runtimes enumerate optional hardware extensions that cannot be
    // enabled together. Preserve the face path even on those runtimes.
    const unsigned attempts[] = {
        available, available & ~Metrics, available & ~(Metrics | Ultra),
        available & (Hand | Body), available & (Hand | Controller | Ultra),
        available & Hand, available & Body, 0u
    };
    std::array<bool, 32> tried{};
    for (unsigned mask : attempts) {
        if (tried[mask]) continue;
        tried[mask] = true;
        if (cancelled()) return 9;
        const char* names[8] = {XR_KHR_ANDROID_CREATE_INSTANCE_EXTENSION_NAME,
                                XR_KHR_OPENGL_ES_ENABLE_EXTENSION_NAME,
                                XR_BD_FACIAL_SIMULATION_EXTENSION_NAME};
        uint32_t size = 3;
        if (mask & Hand) names[size++] = XR_EXT_HAND_TRACKING_EXTENSION_NAME;
        if (mask & Body) names[size++] = XR_BD_BODY_TRACKING_EXTENSION_NAME;
        if (mask & Metrics) names[size++] = XR_BD_BODY_TRACKING_AUXILIARY_METRICS_EXTENSION_NAME;
        if (mask & Controller) names[size++] = XR_BD_CONTROLLER_INTERACTION_EXTENSION_NAME;
        if (mask & Ultra) names[size++] = XR_BD_ULTRA_CONTROLLER_INTERACTION_EXTENSION_NAME;
        info.enabledExtensionCount = size;
        info.enabledExtensionNames = names;
        XrInstance candidate = XR_NULL_HANDLE;
        result = xrCreateInstance(&info, &candidate);
        if (result == XR_SUCCESS) {
            instance = candidate;
            hands = (mask & Hand) != 0;
            body = (mask & Body) != 0;
            return 0;
        }
        if (!mask || result == XR_ERROR_RUNTIME_UNAVAILABLE ||
            result == XR_ERROR_API_VERSION_UNSUPPORTED || result == XR_ERROR_LIMIT_REACHED) break;
    }
    return xrError("xrCreateInstance", result, result == XR_ERROR_EXTENSION_NOT_PRESENT ? 2 : 1);
}

bool MirrorSession::openGL(const XrGraphicsRequirementsOpenGLESKHR& requirements) {
    display = eglGetDisplay(EGL_DEFAULT_DISPLAY);
    if (display == EGL_NO_DISPLAY || !eglInitialize(display, nullptr, nullptr)) return false;
    eglInitialized = true;
    if (!eglBindAPI(EGL_OPENGL_ES_API)) return false;
    EGLint count = 0;
    const EGLint attrs[] = {
        EGL_SURFACE_TYPE, EGL_PBUFFER_BIT,
        EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT_KHR,
        EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 8,
        EGL_NONE
    };
    if (!eglChooseConfig(display, attrs, &config, 1, &count) || count != 1) return false;
    const EGLint ctx[] = {EGL_CONTEXT_CLIENT_VERSION, 3, EGL_NONE};
    context = eglCreateContext(display, config, EGL_NO_CONTEXT, ctx);
    if (context == EGL_NO_CONTEXT) return false;
    const EGLint pb[] = {EGL_WIDTH, 16, EGL_HEIGHT, 16, EGL_NONE};
    surface = eglCreatePbufferSurface(display, config, pb);
    if (surface == EGL_NO_SURFACE || !eglMakeCurrent(display, surface, surface, context)) return false;
    GLint major = 0, minor = 0;
    glGetIntegerv(GL_MAJOR_VERSION, &major);
    glGetIntegerv(GL_MINOR_VERSION, &minor);
    const XrVersion version = XR_MAKE_VERSION(major, minor, 0);
    return major >= 3 && version >= requirements.minApiVersionSupported &&
           version <= requirements.maxApiVersionSupported && glGetError() == GL_NO_ERROR;
}

int MirrorSession::createSession() {
    XrSystemGetInfo get{XR_TYPE_SYSTEM_GET_INFO};
    get.formFactor = XR_FORM_FACTOR_HEAD_MOUNTED_DISPLAY;
    XrResult result = xrGetSystem(instance, &get, &system);
    if (result != XR_SUCCESS) return xrError("xrGetSystem", result, 5);
    // The runtime can advertise BD support on a headset without a face camera.
    // Return to the existing mirror before switching display ownership.
    XrSystemFacialSimulationPropertiesBD face{XR_TYPE_SYSTEM_FACIAL_SIMULATION_PROPERTIES_BD};
    XrSystemProperties systemProperties{XR_TYPE_SYSTEM_PROPERTIES};
    systemProperties.next = &face;
    result = xrGetSystemProperties(instance, system, &systemProperties);
    if (result == XR_SUCCESS) stage(2, face.supportsFaceTracking ? 1 : 0);
    __android_log_print(ANDROID_LOG_INFO, kTag, "BD capabilities result=%d supported=%u",
                        static_cast<int>(result), face.supportsFaceTracking);
    if (result != XR_SUCCESS || !face.supportsFaceTracking) return xrError("xrGetSystemProperties(BD)", result, 3);
    PFN_xrVoidFunction proc = nullptr;
    result = xrGetInstanceProcAddr(instance, "xrGetOpenGLESGraphicsRequirementsKHR", &proc);
    if (result != XR_SUCCESS || !proc) return xrError("resolve xrGetOpenGLESGraphicsRequirementsKHR", result, 6);
    XrGraphicsRequirementsOpenGLESKHR requirements{XR_TYPE_GRAPHICS_REQUIREMENTS_OPENGL_ES_KHR};
    result = reinterpret_cast<PFN_xrGetOpenGLESGraphicsRequirementsKHR>(proc)(
            instance, system, &requirements);
    if (result != XR_SUCCESS) return xrError("xrGetOpenGLESGraphicsRequirementsKHR", result, 6);
    if (!openGL(requirements)) return stageError("EGL initialization", 6);
    XrGraphicsBindingOpenGLESAndroidKHR binding{XR_TYPE_GRAPHICS_BINDING_OPENGL_ES_ANDROID_KHR};
    binding.display = display;
    binding.config = config;
    binding.context = context;
    XrSessionCreateInfo create{XR_TYPE_SESSION_CREATE_INFO};
    create.next = &binding;
    create.systemId = system;
    result = xrCreateSession(instance, &create, &session);
    if (result != XR_SUCCESS) return xrError("xrCreateSession", result, 5);
    stage(3, 0);
    controllers.start(instance, session);
    XrReferenceSpaceCreateInfo space{XR_TYPE_REFERENCE_SPACE_CREATE_INFO};
    space.poseInReferenceSpace.orientation.w = 1.f;
    space.referenceSpaceType = XR_REFERENCE_SPACE_TYPE_LOCAL;
    result = xrCreateReferenceSpace(session, &space, &local);
    if (result != XR_SUCCESS) return xrError("xrCreateReferenceSpace(local)", result, 5);
    space.referenceSpaceType = XR_REFERENCE_SPACE_TYPE_VIEW;
    result = xrCreateReferenceSpace(session, &space, &viewSpace);
    if (result != XR_SUCCESS) return xrError("xrCreateReferenceSpace(view)", result, 5);
    return prepareEyes();
}

int MirrorSession::prepareEyes() {
    uint32_t count = 0;
    XrViewConfigurationView views[kEyeCount] = {{XR_TYPE_VIEW_CONFIGURATION_VIEW},
                                                {XR_TYPE_VIEW_CONFIGURATION_VIEW}};
    XrResult result = xrEnumerateViewConfigurationViews(instance, system, kStereo,
                                                        kEyeCount, &count, views);
    if (result != XR_SUCCESS || count != kEyeCount) return xrError("xrEnumerateViewConfigurationViews", result, 5);
    result = xrEnumerateEnvironmentBlendModes(instance, system, kStereo, 0, &count, nullptr);
    if (result != XR_SUCCESS || !count || count > 64) return xrError("blend mode count", result, 5);
    std::vector<XrEnvironmentBlendMode> modes(count);
    result = xrEnumerateEnvironmentBlendModes(instance, system, kStereo, count, &count, modes.data());
    if (result != XR_SUCCESS) return xrError("xrEnumerateEnvironmentBlendModes", result, 5);
    if (std::find(modes.begin(), modes.end(), blend) == modes.end()) blend = modes.front();

    result = xrEnumerateSwapchainFormats(session, 0, &count, nullptr);
    if (result != XR_SUCCESS || !count || count > 1024) return xrError("swapchain format count", result, 6);
    std::vector<int64_t> formats(count);
    result = xrEnumerateSwapchainFormats(session, count, &count, formats.data());
    if (result != XR_SUCCESS) return xrError("xrEnumerateSwapchainFormats", result, 6);
    // OpenXR expects linear colour from both formats. Prefer automatic sRGB
    // texture encoding/decoding with linear shader output.
    int64_t format = GL_SRGB8_ALPHA8;
    if (std::find(formats.begin(), formats.end(), format) == formats.end()) {
        format = GL_RGBA8;
        if (std::find(formats.begin(), formats.end(), format) == formats.end())
            return stageError("RGBA swapchain format", 6);
    }
    for (uint32_t i = 0; i < kEyeCount; ++i) {
        const int error = eyes[i].create(session, views[i], format);
        if (error) return error;
    }
    return 0;
}

int MirrorSession::poll() {
    for (int i = 0; i < 64; ++i) {
        XrEventDataBuffer event{XR_TYPE_EVENT_DATA_BUFFER};
        XrResult result = xrPollEvent(instance, &event);
        if (result == XR_EVENT_UNAVAILABLE) break;
        if (result != XR_SUCCESS) return xrError("xrPollEvent", result, 9);
        if (event.type == XR_TYPE_EVENT_DATA_INSTANCE_LOSS_PENDING) {
            lost = true;
            return 9;
        }
        if (event.type == XR_TYPE_EVENT_DATA_REFERENCE_SPACE_CHANGE_PENDING) {
            const auto& change = reinterpret_cast<const XrEventDataReferenceSpaceChangePending&>(event);
            if (change.session == session && change.referenceSpaceType == XR_REFERENCE_SPACE_TYPE_LOCAL)
                localChanges.push_back(change.changeTime);
            continue;
        }
        if (event.type != XR_TYPE_EVENT_DATA_SESSION_STATE_CHANGED) continue;
        const auto& change = reinterpret_cast<const XrEventDataSessionStateChanged&>(event);
        if (change.session != session) continue;
        if (state != change.state) {
            state = change.state;
            // Bound diagnostic traffic even on a controller/focus event storm.
            if (stateReports < 48) {
                ++stateReports;
                __android_log_print(ANDROID_LOG_INFO, kTag, "XR state=%s", stateName(state));
                stage(4, static_cast<int>(state));
            }
        }
        if (focused && change.state != XR_SESSION_STATE_FOCUSED) {
            obscured = true;
            obscuredAt = change.time;
            focusDeadline = Clock::now() + kFocusGrace;
            presented = false;
            focused = false;
            inputs.stop();
        }
        switch (change.state) {
            case XR_SESSION_STATE_READY:
                if (obscured) return 9;
                if (!running) {
                    XrSessionBeginInfo begin{XR_TYPE_SESSION_BEGIN_INFO};
                    begin.primaryViewConfigurationType = kStereo;
                    __android_log_print(ANDROID_LOG_INFO, kTag, "XR beginning session");
                    result = xrBeginSession(session, &begin);
                    if (result != XR_SUCCESS) return xrError("xrBeginSession", result, 5);
                    running = true;
                }
                break;
            case XR_SESSION_STATE_VISIBLE:
                // A system overlay can briefly obscure an otherwise visible mirror.
                break;
            case XR_SESSION_STATE_FOCUSED:
                if (running && !focused) {
                    // A delayed event drain can deliver both transitions together.
                    // Check the runtime timestamps as well as the local deadline.
                    if (obscured && (Clock::now() >= focusDeadline ||
                        (obscuredAt > 0 && change.time - obscuredAt >= kFocusGraceNs))) return 9;
                    if (cancelled()) return 9;
                    // Defer asset upload until READY has been acknowledged and
                    // VISIBLE can show a neutral layer without loading a rig.
                    if (!glStarted) {
                        glStarted = true;
                        env->CallVoidMethod(host, glReady);
                        if (clearException(env) || glGetError() != GL_NO_ERROR)
                            return stageError("onGlReady", 6);
                        if (cancelled()) return 9;
                    }
                    const int error = inputs.start(instance, system, session, hands, body);
                    if (stateReports < 48 || error) stage(6, error);
                    if (error) {
                        __android_log_print(ANDROID_LOG_WARN, kTag, "Input startup status=%d", error);
                        return error;
                    }
                    obscured = false;
                    presented = false;
                    focused = true;
                    faceSeen = false;
                    lastHead = lastFace = lastImage = Clock::now();
                }
                break;
            case XR_SESSION_STATE_STOPPING:
                // poll() may run inside a begun frame. End that frame first.
                stopping = true;
                return 9;
            case XR_SESSION_STATE_EXITING:
            case XR_SESSION_STATE_LOSS_PENDING:
                lost = true;
                return 9;
            default:
                // Hidden/paused sessions are never eligible to resume a capture.
                if (obscured) return 9;
                break;
        }
    }
    return obscured && Clock::now() >= focusDeadline ? 9 : 0;
}

int MirrorSession::sample(XrTime time, bool& headValid) {
    data.fill(std::numeric_limits<float>::quiet_NaN());
    int flags = 0;
    // Apply all changes that took effect by this display time. A later
    // pending change must survive even if several events arrived together.
    auto pending = std::remove_if(localChanges.begin(), localChanges.end(),
                                  [time](XrTime t) { return t <= time; });
    if (pending != localChanges.end()) {
        localChanges.erase(pending, localChanges.end());
        flags |= kLocalChanged;
        presented = false;
    }
    XrSpaceLocation head{XR_TYPE_SPACE_LOCATION};
    XrResult result = xrLocateSpace(viewSpace, local, time, &head);
    if (result == XR_SUCCESS && (head.locationFlags & kPoseValid) == kPoseValid) {
        const auto& p = head.pose.position;
        const auto& q = head.pose.orientation;
        const float pose[] = {p.x, p.y, p.z, q.x, q.y, q.z, q.w};
        if (std::all_of(pose, pose+7, [](float v) { return std::isfinite(v); })) {
            std::copy(pose, pose+7, data.begin());
            flags |= kHeadValid;
            headValid = true;
            if ((head.locationFlags & kPoseTracked) == kPoseTracked) flags |= kHeadTracked;
            if (presented) flags |= kImagePresented;
        }
    } else if (result != XR_SUCCESS && result != XR_ERROR_TIME_INVALID) {
        return xrError("xrLocateSpace(view)", result, 7);
    }
    const int error = inputs.sample(local, time, data.data(), flags);
    const int read = inputs.readStatus();
    const int category = read / 10;
    if (category >= 1 && category <= 8 && !(loggedReadStates & (1u << category))) {
        stage(9, read);
        loggedReadStates |= 1u << category;
    }
    if (error) return error;
    controllers.sample(local, time, data.data(), flags);
    if (exitRequested.load()) return 9;
    // Face acquisition can lag behind the first valid head and hand poses.
    // Never let a valid hand/head conceal a dead face stream, or vice versa.
    const auto now = Clock::now();
    if (headValid) lastHead = now;
    else if (liveSent && now - lastHead >= 1800ms) return stageError("head tracking timeout", 8);
    if ((flags & kFaceValid) != 0) {
        if (!firstFace) {
            firstFace = true;
            stage(8, flags & kFaceValid);
        }
        lastFace = now;
        faceSeen = true;
    } else if (now - lastFace >= (faceSeen ? 3000ms : 5000ms)) {
        __android_log_print(ANDROID_LOG_WARN, kTag, "BD sample timeout, seen=%d", faceSeen);
        return 7;
    }

    // Before the very first live projection the startup deadline owns an
    // invalid view. Do not start Kotlin's shorter lost-head timer yet.
    if (!headValid && !liveSent) return 0;
    env->SetFloatArrayRegion(poseArray, 0, kPoseSize, data.data());
    if (clearException(env)) return stageError("JNI pose buffer", 6);
    const jboolean keep = env->CallBooleanMethod(host, onPose, static_cast<jlong>(time),
                                                poseArray, static_cast<jint>(flags));
    if (clearException(env)) return stageError("onPose", 6);
    done = keep != JNI_TRUE;
    return 0;
}

int MirrorSession::draw(Eye& eye, const float* matrix) {
    if (matrix) {
        env->SetFloatArrayRegion(matrixArray, 0, 16, matrix);
        if (clearException(env)) return stageError("JNI matrix buffer", 6);
    }

    XrSwapchainImageAcquireInfo acquire{XR_TYPE_SWAPCHAIN_IMAGE_ACQUIRE_INFO};
    uint32_t index = 0;
    XrResult result = xrAcquireSwapchainImage(eye.chain, &acquire, &index);
    if (result != XR_SUCCESS) return xrError("xrAcquireSwapchainImage", result, 6);
    XrSwapchainImageWaitInfo wait{XR_TYPE_SWAPCHAIN_IMAGE_WAIT_INFO};
    wait.timeout = 100'000'000; // 100 ms per attempt, never wait forever on a lost image.
    for (int attempt = 0; attempt < 2; ++attempt) {
        result = xrWaitSwapchainImage(eye.chain, &wait);
        if (result != XR_TIMEOUT_EXPIRED || exitRequested.load()) break;
    }
    // OpenXR only permits releasing a successfully waited image. Otherwise
    // destroy the whole swapchain during teardown.
    if (result != XR_SUCCESS) return xrError("xrWaitSwapchainImage", result, 6);
    int error = 6;
    if (index < eye.images.size()) {
        glBindFramebuffer(GL_FRAMEBUFFER, eye.framebuffer);
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D,
                               eye.images[index].image, 0);
        if (glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE) {
            glViewport(0, 0, eye.width, eye.height);
            glDisable(GL_SCISSOR_TEST);
            glColorMask(GL_TRUE, GL_TRUE, GL_TRUE, GL_TRUE);
            glDepthMask(GL_TRUE);
            glStencilMask(0xff);
            glClearColor(.021f, .054f, .067f, 1.f);
            glClearDepthf(1.f);
            glClearStencil(0);
            glClear(GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT | GL_STENCIL_BUFFER_BIT);
            if (matrix && !exitRequested.load())
                env->CallVoidMethod(host, drawEye, matrixArray, static_cast<jint>(eye.width),
                                    static_cast<jint>(eye.height));
            if (clearException(env)) error = stageError("drawEye", 6);
            else if (glGetError() != GL_NO_ERROR) error = stageError("eye rendering", 6);
            else error = 0;
        } else error = stageError("eye framebuffer incomplete", 6);
        glBindFramebuffer(GL_FRAMEBUFFER, 0);
        glFlush();
    } else error = stageError("swapchain image index", 6);
    XrSwapchainImageReleaseInfo release{XR_TYPE_SWAPCHAIN_IMAGE_RELEASE_INFO};
    result = xrReleaseSwapchainImage(eye.chain, &release);
    return result == XR_SUCCESS ? error : xrError("xrReleaseSwapchainImage", result, 6);
}

int MirrorSession::render(XrTime time, bool live, XrCompositionLayerProjectionView* projection, bool& ready) {
    XrViewLocateInfo locate{XR_TYPE_VIEW_LOCATE_INFO};
    locate.viewConfigurationType = kStereo;
    locate.displayTime = time;
    locate.space = local;
    XrViewState viewState{XR_TYPE_VIEW_STATE};
    XrView views[kEyeCount] = {{XR_TYPE_VIEW}, {XR_TYPE_VIEW}};
    uint32_t count = 0;
    XrResult result = xrLocateViews(session, &locate, &viewState, kEyeCount, &count, views);
    if (result == XR_ERROR_TIME_INVALID) return 0;
    if (result != XR_SUCCESS) return xrError("xrLocateViews", result, 6);
    if (count != kEyeCount || !(viewState.viewStateFlags & XR_VIEW_STATE_ORIENTATION_VALID_BIT)) return 0;
    if (!(viewState.viewStateFlags & XR_VIEW_STATE_POSITION_VALID_BIT)) {
        if (live) return 0;
        // Uniform colour has no parallax. Do not consume an invalid position.
        for (auto& view : views) view.pose.position = {};
    }
    float matrices[kEyeCount][16];
    if (live) {
        for (uint32_t i = 0; i < kEyeCount; ++i)
            if (!makeViewProjection(views[i], matrices[i])) return 0;
        // onPose can advance the shutter. Only the focused, live path may
        // sample input, and only when both views are ready for this frame.
        if (exitRequested.load()) return 9;
        bool headValid = false;
        const int sampleError = sample(time, headValid);
        if (sampleError || done || !headValid) return sampleError;
    }
    for (uint32_t i = 0; i < kEyeCount; ++i) {
        if (exitRequested.load()) return 9;
        Eye& eye = eyes[i];
        const int error = draw(eye, live ? matrices[i] : nullptr);
        if (error) return error;
        projection[i].pose = views[i].pose;
        projection[i].fov = views[i].fov;
        projection[i].subImage.swapchain = eye.chain;
        projection[i].subImage.imageRect.extent = {eye.width, eye.height};
    }
    ready = true;
    return 0;
}

int MirrorSession::frame() {
    XrFrameWaitInfo wait{XR_TYPE_FRAME_WAIT_INFO};
    XrFrameState next{XR_TYPE_FRAME_STATE};
    if (!waited) {
        waited = true;
        __android_log_print(ANDROID_LOG_INFO, kTag, "XR first xrWaitFrame state=%s", stateName(state));
    }
    XrResult result = xrWaitFrame(session, &wait, &next);
    if (result != XR_SUCCESS) return xrError("xrWaitFrame", result, 9);
    XrFrameBeginInfo begin{XR_TYPE_FRAME_BEGIN_INFO};
    result = xrBeginFrame(session, &begin);
    if (result != XR_SUCCESS && result != XR_FRAME_DISCARDED) return xrError("xrBeginFrame", result, 9);

    // Every begun frame ends, including callback failure, cancellation, and
    // not-yet-visible frames. Wait/begin/end drive the runtime into FOCUSED.
    XrCompositionLayerProjectionView views[kEyeCount] = {
        {XR_TYPE_COMPOSITION_LAYER_PROJECTION_VIEW}, {XR_TYPE_COMPOSITION_LAYER_PROJECTION_VIEW}
    };
    const XrTime predicted = next.predictedDisplayTime;
    bool ready = false;
    if (result == XR_FRAME_DISCARDED) presented = false;
    // Focus or LOCAL may have changed while xrWaitFrame was blocking.
    int error = exitRequested.load() ? 9 : poll();
    if (!error && obscured && obscuredAt > 0 && predicted - obscuredAt >= kFocusGraceNs)
        error = 9;
    const bool live = focused && state == XR_SESSION_STATE_FOCUSED;
    if (!error && next.shouldRender == XR_TRUE && !renderRequested) {
        renderRequested = true;
        __android_log_print(ANDROID_LOG_INFO, kTag, "XR first shouldRender state=%s", stateName(state));
        stage(7, static_cast<int>(state));
    }
    if (!error && live && Clock::now() - lastImage >= (liveSent ? 1800ms : 3200ms))
        error = liveSent ? stageError("projection interrupted", 8) : stageError("first projection timeout", 15);
    // VISIBLE can precede FOCUSED until the first projection is submitted.
    // Always paint a new neutral layer in this state, including during overlays.
    if (!error && next.shouldRender == XR_TRUE && (live || state == XR_SESSION_STATE_VISIBLE))
        error = render(predicted, live, views, ready);

    XrCompositionLayerProjection projection{XR_TYPE_COMPOSITION_LAYER_PROJECTION};
    projection.space = local;
    projection.viewCount = kEyeCount;
    projection.views = views;
    auto layer = reinterpret_cast<const XrCompositionLayerBaseHeader*>(&projection);
    XrFrameEndInfo end{XR_TYPE_FRAME_END_INFO};
    end.displayTime = predicted;
    end.environmentBlendMode = blend;
    if (exitRequested.load() || done || error) ready = false;
    end.layerCount = ready ? 1 : 0;
    end.layers = ready ? &layer : nullptr;
    result = xrEndFrame(session, &end);
    if (error || done) return error;
    if (result != XR_SUCCESS) return xrError("xrEndFrame", result, 9);
    // A successful submission enables interaction only on the next frame.
    // Any blank, unfocused or invalid-view frame requires a fresh submission.
    presented = ready && live;
    if (presented) {
        lastImage = Clock::now();
        if (!liveSent) {
            liveSent = true;
            __android_log_print(ANDROID_LOG_INFO, kTag, "XR first live projection");
            stage(5, static_cast<int>(state));
        }
    } else if (ready && !previewSent) {
        previewSent = true;
        __android_log_print(ANDROID_LOG_INFO, kTag, "XR first neutral projection");
    } else if (!ready) std::this_thread::sleep_for(3ms);
    return 0;
}

int MirrorSession::run(jobject activity, bool allowHands) {
    if (!bindHost(activity)) return stageError("bindHost", 6);
    if (cancelled()) return 9;
    int error = createInstance(allowHands);
    if (cancelled()) return 9;
    if (error) {
        __android_log_print(ANDROID_LOG_WARN, kTag, "XR instance status=%d", error);
        return error;
    }
    error = createSession();
    if (cancelled()) return 9;
    if (error) {
        __android_log_print(ANDROID_LOG_WARN, kTag, "XR session status=%d", error);
        return error;
    }
    __android_log_print(ANDROID_LOG_INFO, kTag, "XR waiting for READY");
    const auto start = Clock::now();
    while (!cancelled()) {
        error = poll();
        if (error) return error;
        const auto elapsed = Clock::now() - start;
        if (!running) {
            if (elapsed >= kReadyWait) return stageError("READY timeout", 5);
            std::this_thread::sleep_for(8ms);
            continue;
        }
        if (!focused && !obscured && elapsed >= kInitialFocusWait)
            return stageError("initial FOCUSED timeout", 14);
        error = frame();
        if (error) return error;
    }
    return done ? 0 : 9;
}

void MirrorSession::finishSession() {
    // xrEndSession is only valid after STOPPING. If the runtime is already
    // disappearing, fall through to destruction without blocking the host.
    if (!running || lost) return;
    if (stopping) {
        xrEndSession(session);
        return;
    }
    if (xrRequestExitSession(session) != XR_SUCCESS) return;
    const auto deadline = Clock::now() + 120ms;
    while (Clock::now() < deadline) {
        XrEventDataBuffer event{XR_TYPE_EVENT_DATA_BUFFER};
        const XrResult result = xrPollEvent(instance, &event);
        if (result == XR_EVENT_UNAVAILABLE) {
            std::this_thread::sleep_for(4ms);
            continue;
        }
        if (result != XR_SUCCESS || event.type == XR_TYPE_EVENT_DATA_INSTANCE_LOSS_PENDING) break;
        if (event.type != XR_TYPE_EVENT_DATA_SESSION_STATE_CHANGED) continue;
        const auto& change = reinterpret_cast<const XrEventDataSessionStateChanged&>(event);
        if (change.session != session) continue;
        if (change.state == XR_SESSION_STATE_STOPPING) {
            xrEndSession(session);
            break;
        }
        if (change.state == XR_SESSION_STATE_EXITING ||
            change.state == XR_SESSION_STATE_LOSS_PENDING) break;
    }
}

MirrorSession::~MirrorSession() {
    clearException(env);
    inputs.stop();
    finishSession();
    controllers.stop();
    if (glStarted) {
        env->CallVoidMethod(host, glRelease);
        clearException(env);
    }
    for (auto& eye : eyes) eye.destroy();
    if (viewSpace) xrDestroySpace(viewSpace);
    if (local) xrDestroySpace(local);
    if (session) xrDestroySession(session);
    if (instance) xrDestroyInstance(instance);
    if (eglInitialized) {
        eglMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
        if (surface != EGL_NO_SURFACE) eglDestroySurface(display, surface);
        if (context != EGL_NO_CONTEXT) eglDestroyContext(display, context);
        eglTerminate(display);
        eglReleaseThread();
    }
    data.fill(std::numeric_limits<float>::quiet_NaN());
    if (poseArray) {
        env->SetFloatArrayRegion(poseArray, 0, kPoseSize, data.data());
        clearException(env);
        env->DeleteLocalRef(poseArray);
    }
    if (matrixArray) {
        env->SetFloatArrayRegion(matrixArray, 0, 16, data.data());
        clearException(env);
        env->DeleteLocalRef(matrixArray);
    }
    if (app) env->DeleteGlobalRef(app);
}
} // namespace

extern "C" JNIEXPORT jint JNICALL
Java_dev_naiquan_MirrorXrHost_runSession(JNIEnv* env, jobject host, jobject activity,
                                        jboolean handPermission) {
    if (!host || !activity) return 5;
    {
        std::lock_guard<std::mutex> lock(ownerLock);
        if (activeHost) return 5;
        activeHost = env->NewGlobalRef(host);
        if (!activeHost) {
            clearException(env);
            return 6;
        }
        exitRequested.store(false, std::memory_order_release);
    }
    // Query shouldExit after publishing ownership to cover an exit requested
    // before runSession entered native code.
    int status = 6;
#if defined(__cpp_exceptions)
    try
#endif
    {
        MirrorSession mirror(env, host);
        status = mirror.run(activity, handPermission == JNI_TRUE);
    }
#if defined(__cpp_exceptions)
    catch (...) {
        clearException(env);
        status = 6;
    }
#endif
    {
        std::lock_guard<std::mutex> lock(ownerLock);
        if (exitRequested.load()) status = 9;
        env->DeleteGlobalRef(activeHost);
        activeHost = nullptr;
    }
    __android_log_print(ANDROID_LOG_INFO, kTag, "XR end status=%d", status);
    return status;
}

extern "C" JNIEXPORT void JNICALL
Java_dev_naiquan_MirrorXrHost_requestExit(JNIEnv* env, jobject host) {
    std::lock_guard<std::mutex> lock(ownerLock);
    if (activeHost && env->IsSameObject(activeHost, host))
        exitRequested.store(true, std::memory_order_release);
}
