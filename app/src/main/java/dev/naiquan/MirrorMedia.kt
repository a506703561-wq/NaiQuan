package dev.naiquan

import android.Manifest.permission.CAMERA
import android.Manifest.permission.RECORD_AUDIO
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import java.io.Closeable

/**
 * A single wearer's opt-in. Android's saved permission is never treated as a request to turn
 * on a sensor. A permission dialog can pause the stage, and can return before ON_RESUME.
 * Called on the UI thread. All late callbacks are checked against the current request.
 */
internal class MirrorMedia(context: Context) : Closeable {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private var pending: String? = null
    private var resumed = true
    private var closed = false
    private var camera: MirrorCamera? = null
    private var capture: MirrorMicrophone? = null
    private var cameraNotice: String? = null
    private var micNotice: String? = null
    private var recordingIssue: String? = null
    private var finishedIssue: String? = null
    /** Only the last stop() result. An opt-out or a silent format is not a failure. */
    internal val voiceIssue: String? get() = finishedIssue
    private val timeout = Runnable {
        pending?.let {
            permissionResult(it, false)
            if (it == CAMERA) cameraNotice = "相机授权超时，可重试或选房间照片"
            else micNotice = "麦克风授权超时，可重试或直接录像"
        }
    }

    var requestPermission: ((String) -> Unit)? = null
    val permissionPending get() = pending != null
    var roomRequested = false
        private set
    var micRequested = false
        private set
    var micEnabled = false
        private set
    val micActive get() = capture?.active == true
    var room: Bitmap? = null
        private set
    val roomActive get() = roomRequested && room != null && resumed
    // Restoring a live room after a microphone dialog can publish a camera frame
    // after permissionResult(). Keep the two notices independent of that ordering.
    val status: String get() = when (pending) {
        CAMERA -> "请在系统提示中选择是否允许使用相机"
        RECORD_AUDIO -> "请在系统提示中选择是否允许录音"
        else -> cameraNotice ?: micNotice ?: recordingIssue ?: when {
            roomRequested && !roomActive -> "正在打开相机，请等实景画面出现"
            roomActive && micEnabled -> "开拍时固定方框内的实景，只有录像才收音"
            roomActive -> "只拍方框内的实景，开拍后背景保持静止"
            micEnabled -> "已选麦克风，录像开始后才收音"
            else -> ""
        }
    }

    private fun allowed(permission: String) =
        app.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun clearPending() {
        pending = null
        main.removeCallbacks(timeout)
    }

    private fun access(permission: String) {
        cameraNotice = null
        micNotice = null
        if (allowed(permission)) {
            enable(permission)
            return
        }
        pending = permission
        main.postDelayed(timeout, 60_000L)
        try {
            val ask = requestPermission
            if (ask == null) permissionResult(permission, false) else ask(permission)
        } catch (_: RuntimeException) {
            permissionResult(permission, false)
        }
    }

    fun permissionResult(permission: String, granted: Boolean) {
        if (closed || pending != permission) return
        clearPending()
        if (granted && allowed(permission)) {
            if (resumed) enable(permission)
        } else if (permission == CAMERA) {
            requestRoom(false)
            cameraNotice = "相机未获授权，可在「实景合拍」选房间照片"
        } else {
            requestMic(false)
            micNotice = "麦克风未获授权，仍可录像，不会收音"
        }
    }

    private fun enable(permission: String) {
        if (!resumed || closed) return
        if (permission == RECORD_AUDIO && micRequested && !micEnabled) {
            micEnabled = true
        }
        if (permission != CAMERA || !roomRequested || camera != null) return
        val source = MirrorCamera(app)
        camera = source
        source.start(
            frame = { bitmap ->
                if (camera === source && resumed && roomRequested) {
                    // The camera publishes a new immutable snapshot. A clip may retain the old one.
                    room = bitmap
                }
            },
            error = { message ->
                if (camera === source) {
                    requestRoom(false)
                    cameraNotice = "$message，可在「实景合拍」选房间照片"
                }
            }
        )
    }

    fun requestRoom(enabled: Boolean) {
        if (!enabled) {
            if (pending == CAMERA) clearPending()
            cameraNotice = null
            roomRequested = false
            releaseCamera()
        } else if (!closed && resumed && !roomRequested && pending == null) {
            roomRequested = true
            access(CAMERA)
        }
    }

    private fun releaseCamera() {
        val old = camera
        camera = null
        room = null
        old?.close()
    }

    fun requestMic(enabled: Boolean) {
        if (!enabled) {
            if (pending == RECORD_AUDIO) clearPending()
            micNotice = null
            micRequested = false
            micEnabled = false
            cancel()
        } else if (!closed && resumed && !micRequested && pending == null) {
            micRequested = true
            access(RECORD_AUDIO)
        }
    }

    /** Only called once the video countdown is over. Photos and GIFs never enter this path. */
    fun start(mic: Boolean) {
        cancel()
        if (closed || !resumed || !mic || !micRequested) return
        if (!micEnabled || !allowed(RECORD_AUDIO)) {
            lostVoice("麦克风未获授权")
            return
        }
        val source = MirrorMicrophone(app)
        capture = source
        source.start { reason ->
            if (capture === source) lostVoice(reason)
        }
    }

    private fun lostVoice(reason: String) {
        requestMic(false)
        recordingIssue = "$reason，这段视频不含录音"
    }

    fun pause(paused: Boolean) {
        capture?.pause(paused)
    }

    /** An effects-only export still needs the resource provider. No sensor is opened here. */
    fun stop(): MirrorAudio {
        val recording = capture
        capture = null
        val voice = recording?.finish(keep = true)
        if (recording != null && voice == null) {
            lostVoice(recording.issue ?: "麦克风没收到声音")
        }
        finishedIssue = recordingIssue
        recordingIssue = null
        return MirrorAudio(app.resources, voice)
    }

    fun cancel() {
        recordingIssue = null
        finishedIssue = null
        val recording = capture
        capture = null
        recording?.finish(keep = false)
    }

    fun onPause() {
        resumed = false
        if (!permissionPending) {
            reset()
        } else {
            // No hardware is retained by the background activity, even for a permission dialog.
            cancel()
            releaseCamera()
            micEnabled = false
        }
    }

    fun onResume() {
        if (closed) return
        resumed = true
        // A dialog for one sensor may return after ON_RESUME. The other sensor's previously
        // granted choice must still be restored in this session.
        if (micRequested && pending != RECORD_AUDIO) {
            if (allowed(RECORD_AUDIO)) enable(RECORD_AUDIO) else requestMic(false)
        }
        if (roomRequested && pending != CAMERA) {
            if (allowed(CAMERA)) enable(CAMERA) else requestRoom(false)
        }
    }

    fun reset() {
        clearPending()
        requestRoom(false)
        requestMic(false)
    }

    override fun close() {
        closed = true
        reset()
        requestPermission = null
    }
}
