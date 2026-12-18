package dev.naiquan

import android.content.ActivityNotFoundException
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.pico.spatial.core.math.Vector3
import java.io.OutputStream
import java.util.concurrent.Executors
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * One wearer at a time. Capture stores local puppet poses and an optional single room still.
 * Only a confirmed save creates a MediaStore item. GL and codec work share one serial worker.
 */
class MirrorStudio(context: Context) {
    private val app = context.applicationContext
    internal val media = MirrorMedia(app)
    internal val panels = MirrorPanelState()
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "NaiQuan-Mirror") }
    private val library = MirrorLibrary(app)
    private val writer = MirrorWriter(app, library)
    private val prefs = app.getSharedPreferences("mirror_notice", Context.MODE_PRIVATE)
    val needsNotice get() = !prefs.getBoolean("shared_album", false)
    var savedRevision = 0L
        private set
    @Volatile private var closed = false
    @Volatile private var session = 0L
    private var message = ""
    private var workNotice = ""
    private var previewFailed = false
    private var waitingForPreview = false
    private var fallback = false
    private var liveTime = 0f
    private var origin: Vector3? = null
    private var bearing = 0f
    private var roomImage: Bitmap? = null
    private var importedRoom = false
    private var photoSerial = 0L
    private var photoPicker: Long? = null
    private var photoDecode: Long? = null
    internal var launchRoomPhoto: ((Long) -> Boolean)? = null
    internal var requestTrackedShot: ((Int) -> Boolean)? = null
    internal var returnToView: (() -> Unit)? = null
    private var receivedShot = false
    internal val choosingPhoto get() = photoPicker != null || photoDecode != null
    internal val usingRoomPhoto get() = importedRoom && roomImage != null && background == 3
    private var selectedBackground = 1
    private var draft: MirrorClip? = null
    private var recording = -1
    private var recordingFps = 1
    private var length = 0
    private var wait = 0f
    private var elapsedNanos = 0L
    private var clockAnchor = 0L
    private var started = false
    private var missingInput: String? = null
    private val trackingPaused get() = missingInput != null
    private var requiresRoom = false
    private var resetting = false
    private val poses = ArrayList<MirrorFrame>(450)
    private var previewDirty = true
    private var previewClock = 0f
    private var previewQueued = false
    private var previewVersion = 0L
    private var editVersion = 0L
    private var displayedVersion = -1L
    private var displayedFrame = -1
    private var playClock = 0f
    // The producer never writes into the bitmap currently displayed by either panel.
    private val previews = arrayOfNulls<Bitmap>(3)
    private var slot = 0
    private var painter: MirrorArtwork? = null
    private fun artwork() = painter ?: MirrorArtwork(app).also { painter = it }

    var preview: Bitmap? = null
        private set
    var exporting = false
        private set
    @Volatile private var exportPercent = 0
    var dirty = false
        private set
    val hasDraft get() = draft != null
    val isRecording get() = recording >= 0
    val recordingVideo get() = recording == MIRROR_VIDEO
    internal val mayFinishEarly get() = recordingVideo || (recording == MIRROR_LOOP && length > 1)
    val countdown get() = ceil(wait).toInt()
    val canStop get() = started && recording != MIRROR_PHOTO && poses.size >= recordingFps
    val busy get() = exporting || isRecording || media.permissionPending || choosingPhoto
    val sourceVideo get() = draft?.kind == MIRROR_VIDEO
    val transparentVideo get() = MirrorWebm.available
    val canGif get() = draft?.let { it.kind != MIRROR_PHOTO && it.frames.size >= it.fps } == true
    val frameCount get() = draft?.frames?.size ?: 0
    val fps get() = draft?.fps ?: recordingFps
    val roomReady get() = roomImage != null || media.roomActive
    internal val shotName get() = when (recording) {
        MIRROR_PHOTO -> "拍照"
        MIRROR_LOOP -> "动图"
        MIRROR_VIDEO -> "录像"
        else -> ""
    }

    internal fun liveSignal(m: Motion): String = when {
        !m.headValid || m.originChanged -> "等待头显定位"
        else -> m.mirrorFace.signal
    }

    // Motion knows which side is held, occluded or controlled by a pad. Only
    // use its recovery guide while missing real input, never its combat cues.
    private fun missing(m: Motion): String? = when {
        m.originChanged -> "定位已变化，请重新取景"
        !m.trackedHands -> m.trackingGuide
        else -> null
    }
    internal fun trackingHint(m: Motion): String = missing(m).orEmpty()

    private val recordingStatus: String get() {
        if (trackingPaused) {
            val state = when {
                countdown > 0 -> "倒计时暂停"
                started -> "录制暂停"
                else -> "等待拍摄"
            }
            return "$state · $missingInput"
        }
        if (countdown > 0) return "$shotName · 倒计时 $countdown 秒"
        if (!started) return "准备$shotName"
        val left = (length - elapsedNanos / 1_000_000_000L).coerceAtLeast(0L)
        val action = if (recordingVideo) "录像中" else "动图录制中"
        return "$action · 还剩 $left 秒"
    }

    internal val previewReady get() = preview != null && displayedVersion == editVersion &&
        (kind != MIRROR_PHOTO || displayedFrame == cursor)

    private val draftStatus: String get() {
        if (!previewReady) return "正在更新预览，确认后可保存"
        if (!dirty) return "已保存 · 可继续编辑或返回大厅"
        val shown = draft?.frames?.getOrNull(displayedFrame)
        val signal = if (shown?.expression?.valid == true) "本帧有面捕" else "本帧无面捕"
        val type = when (kind) {
            MIRROR_VIDEO -> "录像"
            MIRROR_LOOP -> "动图"
            else -> "照片"
        }
        return "${type}草稿 · $signal · 点保存到相册"
    }

    val status: String get() {
        if (exporting) {
            val action = if (panels.exitAfter >= 0L) "保存后退出" else "正在保存到相册"
            return if (exportPercent > 0) "$action · $exportPercent%" else action
        }
        if (panels.tool == MirrorTool.WORKS) return when {
            loadingWorks -> ""
            workNotice.isNotEmpty() -> workNotice
            selectedWork != null && thumbnailImage == null && !thumbnailPending ->
                "缩略图不可用，请点查看原件"
            else -> ""
        }
        if (isRecording) return recordingStatus
        val text = when {
            photoPicker != null -> "请从本机选择一张房间照片"
            photoDecode != null -> "正在读取房间照片"
            media.permissionPending -> media.status
            previewFailed -> "预览失败，请切换构图重试"
            waitingForPreview -> if (previewReady) "预览已更新，确认后再保存" else "正在更新预览"
            message.isNotBlank() -> message
            hasDraft -> draftStatus
            media.status.isNotBlank() -> media.status
            background == 3 && !roomReady -> "请等待实景预览，或切换背景"
            trackingPaused -> "追踪恢复后可拍摄"
            preview == null -> "正在生成取景预览"
            delaySeconds == 0 -> "摆好动作再按，拍完先预览"
            else -> "倒计时内摆好动作，拍完先预览"
        }
        return if (fallback && preview != null) "$text · 奶蛙贴纸" else text
    }

    var framing = 1
        set(value) {
            if (busy && !resetting) return
            val next = value.coerceIn(0, 2)
            if (field != next) { field = next; changed() }
        }
    var background: Int
        get() = if (selectedBackground == 3 && roomImage == null && !media.roomRequested) 1 else selectedBackground
        set(value) {
            if (busy) return
            val next = value.coerceIn(0, 3)
            if (next == 3 && hasDraft && roomImage == null) {
                message = "实景需在拍摄前主动开启"
                return
            }
            if (next == selectedBackground && (next != 3 || media.roomRequested || roomImage != null)) return
            selectedBackground = next
            if (next == 0 && !hasDraft && media.micRequested) media.requestMic(false)
            if (next == 3 && roomImage == null) media.requestRoom(true)
            else media.requestRoom(false)
            if (next != 3 && !hasDraft) forgetRoom()
            clearPreview()
            changed()
        }
    var delaySeconds = 3
        set(value) { if (!busy || resetting) field = when (value) { 0, 5 -> value; else -> 3 } }
    var videoSeconds = 10
        set(value) { if (!busy || resetting) field = when (value) { 5, 15 -> value; else -> 10 } }
    var gifSeconds = 2
        set(value) { if (!busy || resetting) field = value.coerceIn(1, 3) }
    var effects = true
        set(value) {
            if ((busy && !resetting) || field == value) return
            field = value
            if (sourceVideo) changed()
        }
    var microphone: Boolean
        get() = media.micRequested
        set(value) {
            if (busy) return
            if (hasDraft) { message = "麦克风需在录制前选择"; return }
            message = ""
            media.requestMic(value)
        }

    private fun forgetRoom() {
        roomImage = null
        importedRoom = false
    }

    internal fun chooseRoomPhoto() {
        if (closed || busy || hasDraft || panels.tool != MirrorTool.MAIN) return
        // The picker is a separate foreground activity. Clear both sensor selections before
        // it can pause this one, even if the picker subsequently fails or is cancelled.
        media.reset()
        forgetRoom()
        if (selectedBackground == 3) selectedBackground = 1
        clearPreview()
        message = ""
        val request = ++photoSerial
        photoPicker = request
        try {
            if (launchRoomPhoto?.invoke(request) == true) return
            message = "暂时无法选图，请稍后重试"
        } catch (_: ActivityNotFoundException) {
            message = "系统没有可用的本机选图器，请使用其他背景"
        } catch (_: SecurityException) {
            message = "系统未允许选图，请使用其他背景"
        } catch (_: RuntimeException) {
            message = "无法打开本机选图器，请重试"
        }
        photoPicker = null
    }

    internal fun roomPhotoResult(request: Long, accepted: Boolean, uri: Uri?) {
        if (closed || photoPicker != request) return
        photoPicker = null
        if (!accepted || uri == null) {
            message = if (accepted) "请选择一张可读取的本机照片" else "选图已取消 · 相机和麦克风已关闭"
            return
        }
        photoDecode = request
        val token = session
        worker.execute {
            if (closed || token != session) return@execute
            var error = "读取失败，请换一张本机照片"
            val image = try {
                MirrorRoomPhoto.decode(app.contentResolver, uri)
            } catch (_: SecurityException) {
                error = "未获所选照片的读取权限，请重新选择"
                null
            } catch (_: Exception) {
                null
            } catch (_: OutOfMemoryError) {
                error = "图片过大，请换一张较小的照片"
                null
            }
            main.post {
                if (closed || token != session || photoDecode != request) {
                    image?.recycle()
                    return@post
                }
                photoDecode = null
                if (image == null) {
                    message = error
                    return@post
                }
                roomImage = image
                importedRoom = true
                selectedBackground = 3
                clearPreview()
                changed()
                message = "已选房间照片 · 仅方框内入镜"
            }
        }
    }

    private var label = MirrorText()
    private val undoList = ArrayDeque<MirrorText>()
    private var lastEdit = -1
    private var editTime = 0L
    var caption: String
        get() = label.text
        set(value) {
            val line = value.replace('\n', ' ').replace('\r', ' ')
            val end = Character.offsetByCodePoints(line, 0, min(24, Character.codePointCount(line, 0, line.length)))
            edit(label.copy(text = line.substring(0, end)), 1)
        }
    var style: Int
        get() = label.style
        set(value) = edit(label.copy(style = value.coerceIn(0, 2)), 2)
    var textScale: Float
        get() = label.scale
        set(value) = edit(label.copy(scale = value.coerceIn(.55f, 1.8f)), 3)
    var textX: Float
        get() = label.x
        set(value) = edit(label.copy(x = value.coerceIn(0f, 1f)), 4)
    var textY: Float
        get() = label.y
        set(value) = edit(label.copy(y = value.coerceIn(0f, 1f)), 4)
    fun moveText(dx: Float, dy: Float) {
        edit(label.copy(x = (textX + dx).coerceIn(0f, 1f), y = (textY + dy).coerceIn(0f, 1f)), 4)
    }
    val canUndo get() = undoList.isNotEmpty()
    private fun edit(next: MirrorText, kind: Int) {
        if (busy || label == next) return
        val now = SystemClock.elapsedRealtime()
        // Drag/scale gestures and IME composition updates each form a single undo step.
        if (lastEdit != kind || kind == 2 || now - editTime >= 450L) {
            if (undoList.size == 24) undoList.removeFirst()
            undoList.addLast(label)
        }
        lastEdit = kind
        editTime = now
        label = next
        changed()
    }
    fun undo() {
        if (busy || !canUndo) return
        label = undoList.removeLast()
        lastEdit = -1
        changed()
    }
    private fun changed() {
        dirty = hasDraft
        editVersion++
        waitingForPreview = false
        previewFailed = false
        message = ""
        previewDirty = true
    }

    private var kind = MIRROR_PHOTO
    private var cursor = 0
    private var from = 0
    private var to = 0
    private var reverse = false
    private var running = false
    var output: Int
        get() = kind
        set(value) {
            if (!hasDraft || busy || value == kind || value !in 0..2) return
            if (value == MIRROR_VIDEO && !sourceVideo || value == MIRROR_LOOP && !canGif) return
            if (running && value == MIRROR_PHOTO) freezePreview()
            kind = value
            if (kind == MIRROR_LOOP && cursor !in from..to) cursor = from
            playing = kind != MIRROR_PHOTO
            changed()
        }
    var playing: Boolean
        get() = running
        set(value) {
            if (running && !value) freezePreview()
            running = value && hasDraft && kind != MIRROR_PHOTO && !busy
            if (running) cut()?.let { playClock = it.tickFor(cursor).toFloat() / it.fps }
            previewDirty = true
        }
    private fun freezePreview() {
        if (displayedVersion == editVersion && displayedFrame in 0 until frameCount) cursor = displayedFrame
        running = false
        previewVersion++
    }
    var frame: Int
        get() = if (running && displayedVersion == editVersion && displayedFrame >= 0) displayedFrame else cursor
        set(value) {
            if (!hasDraft || busy) return
            running = false
            val next = value.coerceIn(0, frameCount - 1)
            if (next == cursor && next == displayedFrame) return
            previewVersion++
            cursor = next
            if (kind == MIRROR_PHOTO) changed() else previewDirty = true
        }
    fun stepFrame(delta: Int) { frame += delta }
    var firstFrame: Int
        get() = from
        set(value) {
            if (!canGif || busy) return
            from = value.coerceIn(0, frameCount - fps)
            to = to.coerceIn(from + fps - 1, min(frameCount, from + 3 * fps) - 1)
            frame = from
            changed()
        }
    var lastFrame: Int
        get() = to
        set(value) {
            if (!canGif || busy) return
            to = value.coerceIn(fps - 1, frameCount - 1)
            from = from.coerceIn((to - 3 * fps + 1).coerceAtLeast(0), to - fps + 1)
            frame = to
            changed()
        }
    var pingPong: Boolean
        get() = reverse
        set(value) {
            if (busy || value == reverse) return
            reverse = value
            changed()
        }
    fun selectSeconds(seconds: Int = 2) {
        if (!canGif || busy) return
        val samples = min(frameCount, fps * seconds.coerceIn(1, 3))
        from = min(frame, frameCount - samples)
        to = from + samples - 1
        cursor = from
        playing = true
        changed()
    }
    private fun cut() = draft?.let { MirrorCut(kind, it, cursor, from, to, reverse) }
    private fun look(): MirrorLook? {
        val scene = background
        val photo = if (scene == 3) roomImage ?: media.room ?: return null else null
        return MirrorLook(framing, scene, photo, label)
    }

    @Suppress("UNUSED_PARAMETER")
    fun takePhoto(motion: Motion) = begin(MIRROR_PHOTO)
    fun startGif() = begin(MIRROR_LOOP)
    fun startVideo() = begin(MIRROR_VIDEO)
    internal fun continueShot(type:Int) = begin(type, allowRouting = false)
    private fun begin(type: Int, allowRouting: Boolean = true) {
        if (busy || closed || hasDraft) return
        if (type == MIRROR_VIDEO && background == 0 && !transparentVideo) {
            message = "设备不支持透明短片，请改录 GIF 或切换背景"
            return
        }
        if (background == 3 && !roomReady) return
        if (allowRouting && requestTrackedShot?.invoke(type) == true) return
        receivedShot = false
        poses.clear()
        requiresRoom = background == 3
        recording = type
        recordingFps = when (type) { MIRROR_PHOTO -> 1; MIRROR_LOOP -> 12; else -> 30 }
        length = when (type) { MIRROR_PHOTO -> 0; MIRROR_LOOP -> gifSeconds; else -> videoSeconds }
        started = false
        missingInput = null
        elapsedNanos = 0L
        clockAnchor = 0L
        wait = delaySeconds.toFloat()
        message = ""
    }
    fun stopRecording() {
        if (!canStop) return
        if (!trackingPaused) advanceRecording(poses.last())
        finish()
    }
    /** The microphone counts wall time, whereas game dt is capped for physics. Fill dropped
     * camera ticks with the last real pose and never include a tracking pause in this clock. */
    private fun advanceRecording(frame: MirrorFrame): Boolean {
        val now = SystemClock.elapsedRealtimeNanos()
        val limit = length.toLong() * 1_000_000_000L
        if (clockAnchor != 0L) {
            elapsedNanos = (elapsedNanos + (now - clockAnchor).coerceAtLeast(0L)).coerceAtMost(limit)
        }
        clockAnchor = now
        val target = min(length * recordingFps, (elapsedNanos * recordingFps / 1_000_000_000L).toInt() + 1)
        while (poses.size + 1 < target) poses.add(poses.last())
        if (poses.size < target) poses.add(frame)
        return elapsedNanos == limit
    }
    private fun finish() {
        val captured = recording
        val audio = if (captured == MIRROR_VIDEO) media.stop() else null
        val frames = poses.toList()
        poses.clear()
        recording = -1
        started = false
        missingInput = null
        wait = 0f
        present(MirrorClip(captured, recordingFps, frames, audio))
        if (captured == MIRROR_VIDEO && audio?.hasVoice == false)
            media.voiceIssue?.let { message = it }
    }
    /** The exact same editor, time selection, effects and save consent are used
     * when a pose clip arrives from the internal stereo renderer. */
    internal fun acceptShot(clip:MirrorClip) {
        if (closed || busy || hasDraft || clip.frames.isEmpty()) return
        panels.clear()
        message = ""
        receivedShot = true
        missingInput = null
        present(if (clip.kind == MIRROR_VIDEO) clip.copy(audio = MirrorAudio(app.resources,null)) else clip)
    }
    private fun present(clip:MirrorClip) {
        draft = clip
        clearPreview()
        kind = clip.kind
        cursor = 0
        from = 0
        to = min(clip.frames.size, clip.fps * (if (clip.kind == MIRROR_LOOP) gifSeconds else 2)) - 1
        reverse = false
        playing = clip.kind != MIRROR_PHOTO
        changed()
    }
    fun cancel() {
        if (!isRecording) return
        val counting = countdown > 0
        media.cancel()
        poses.clear()
        recording = -1
        wait = 0f
        elapsedNanos = 0L
        clockAnchor = 0L
        started = false
        missingInput = null
        if (roomImage != null && !importedRoom) {
            forgetRoom()
            selectedBackground = 1
            clearPreview()
        }
        message = if (counting) "已取消倒计时，可重新拍摄" else "已取消拍摄，未保存"
    }
    fun discard(reopen:Boolean = true) {
        if (busy || !hasDraft) return
        val back = reopen && receivedShot
        clearDraft()
        clearPreview()
        message = ""
        if (back) returnToView?.invoke()
    }
    private fun clearDraft() {
        receivedShot = false
        draft = null
        dirty = false
        running = false
        kind = MIRROR_PHOTO
        from = 0
        to = 0
        cursor = 0
        reverse = false
        if (roomImage != null && !usingRoomPhoto) {
            forgetRoom()
            if (selectedBackground == 3) selectedBackground = 1
        }
    }
    fun retake() {
        if (busy) return
        val type = draft?.kind ?: return
        val room = background == 3 && !usingRoomPhoto
        discard(reopen = false)
        if (room) {
            message = "请重新开启实景，确认取景后再拍"
            return
        }
        begin(type)
    }
    private fun capture(frame: MirrorFrame, dt: Float) {
        if (trackingPaused) {
            if (recordingVideo && started) media.pause(false)
            if (started) clockAnchor = SystemClock.elapsedRealtimeNanos()
            // The interval ending with the first good sample was still a pause.
            missingInput = null
        } else wait = (wait - dt).coerceAtLeast(0f)
        if (wait > 0f) return
        if (!started) {
            if (requiresRoom && !usingRoomPhoto) {
                val room = media.room
                if (!media.roomActive || room == null) {
                    cancel()
                    clearPreview()
                    message = "实景已中断，请重新开启或切换背景"
                    return
                }
                roomImage = room
                media.requestRoom(false)
            }
            if (recordingVideo && background != 0) media.start(media.micEnabled)
            clockAnchor = SystemClock.elapsedRealtimeNanos()
            started = true
            poses.add(frame)
            if (recording == MIRROR_PHOTO) finish()
            return
        }
        if (advanceRecording(frame)) finish()
    }
    fun sample(motion: Motion, dt: Float, mirrorYaw: Float? = null, mirrorOrigin: Vector3? = null,
               time: Float? = null) {
        if (closed || exporting || media.permissionPending || choosingPhoto || panels.tool == MirrorTool.WORKS) return
        val delta = if (dt.isFinite()) dt.coerceIn(0f, .1f) else 0f
        liveTime = time ?: (liveTime + delta)
        previewClock += delta
        if (origin == null && motion.headValid) {
            origin = motion.head
            bearing = atan2(-motion.look.x, -motion.look.z)
        }
        var live: MirrorFrame? = null
        if (!hasDraft) {
            if (selectedBackground == 3 && roomImage == null && !media.roomRequested) {
                selectedBackground = 1
                if (isRecording) cancel()
                clearPreview()
                message = media.status.ifBlank { "无法获取实景，请选择其他背景" }
            }
            val unavailable = missing(motion)
            if (unavailable != null) {
                val firstLoss = !trackingPaused
                missingInput = unavailable
                if (firstLoss) {
                    clearPreview()
                    if (started && recordingVideo) media.pause(true)
                    if (started && advanceRecording(poses.last())) finish()
                    clockAnchor = 0L
                }
                return
            }
            if (!isRecording) missingInput = null
            if (isRecording || previewDirty || previewClock >= .11f) {
                live = MirrorFrame.capture(motion, liveTime, mirrorYaw ?: bearing, mirrorOrigin ?: origin ?: motion.head)
                if (isRecording) capture(live, delta)
            }
        }
        if (running) {
            val cut = cut() ?: return
            playClock = (playClock + delta) % (cut.count.toFloat() / cut.fps)
            cursor = cut.index((playClock * cut.fps).toInt().coerceIn(0, cut.count - 1))
        }
        if (previewQueued || !previewDirty && (hasDraft && !running || previewClock < .09f)) return
        val show = draft?.frames?.getOrNull(cursor) ?: live ?: return
        val style = look() ?: return
        if (!hasDraft && !previewDirty && previewClock < .11f) return
        previewDirty = false
        previewClock = 0f
        queuePreview(show, style)
    }
    private fun clearPreview() {
        previewVersion++
        waitingForPreview = false
        previewFailed = false
        displayedFrame = -1
        displayedVersion = -1L
        preview = null
        previewDirty = true
    }
    private fun queuePreview(frame: MirrorFrame, look: MirrorLook) {
        val token = session
        val version = previewVersion
        val edits = editVersion
        val index = if (hasDraft) cursor else -1
        val front = preview
        previewQueued = true
        worker.execute {
            var image: Bitmap? = null
            var sticker = false
            try {
                if (token == session && !closed) {
                    slot = (slot + 1) % previews.size
                    if (previews[slot] === front) slot = (slot + 1) % previews.size
                    val bmp = previews[slot] ?: Bitmap.createBitmap(320, 320, Bitmap.Config.ARGB_8888)
                        .also { previews[slot] = it }
                    val art = artwork()
                    art.render(bmp, frame, look)
                    sticker = art.fallback
                    image = bmp
                }
            } catch (e: Exception) {
                Log.w("NaiMirror", "Preview unavailable", e)
            } catch (e: OutOfMemoryError) {
                Log.w("NaiMirror", "Insufficient preview memory", e)
            } finally {
                main.post {
                    previewQueued = false
                    if (!closed && token == session && version == previewVersion) {
                        preview = image
                        displayedFrame = index
                        displayedVersion = edits
                        fallback = sticker
                        previewFailed = image == null && edits == editVersion
                    }
                }
            }
        }
    }

    fun save() {
        if (busy || closed) return
        val cut = cut() ?: return
        val look = look() ?: run {
            message = "背景不可用，请切换背景后再保存"
            return
        }
        if (!previewReady) {
            previewDirty = true
            waitingForPreview = true
            return
        }
        waitingForPreview = false
        val webm = cut.kind == MIRROR_VIDEO && look.background == 0
        if (webm && !transparentVideo) {
            message = "透明短片不可用，请选择 GIF 或切换背景"
            return
        }
        if (needsNotice) prefs.edit().putBoolean("shared_album", true).apply()
        running = false
        exportPercent = 0
        exporting = true
        val token = session
        val withEffects = effects
        val expectedSticker = fallback
        worker.execute {
            var result: String? = null
            var sticker = false
            var renderChanged = false
            var failure: String? = null
            try {
                val art = artwork()
                result = writer.save(art, cut, look, withEffects, expectedSticker) { exportPercent = it }
                sticker = art.fallback
            } catch (_: MirrorRenderChanged) {
                renderChanged = true
            } catch (e: Exception) {
                failure = writer.failureHint(e)
                Log.w("NaiMirror", "Export failed", e)
            } catch (e: OutOfMemoryError) {
                failure = writer.failureHint(e)
                Log.w("NaiMirror", "Insufficient memory for export", e)
            } finally {
                main.post {
                    exporting = false
                    if (!closed && token == session) {
                        message = result ?: failure ?: when {
                            renderChanged -> {
                                clearPreview()
                                "已切换贴纸，请确认预览再保存"
                            }
                            webm -> "透明视频保存失败，可重试、换背景或导出透明 GIF"
                            cut.kind != MIRROR_PHOTO -> "保存失败，可重试或改存单张图片"
                            else -> "保存失败 · 已保留编辑，可重试"
                        }
                        if (result != null) {
                            fallback = sticker
                            dirty = false
                            savedRevision++
                            loadWorks()
                        }
                    }
                }
            }
        }
    }

    var works: List<MirrorWork> = emptyList()
        private set
    var loadingWorks = false
        private set
    private var selectedWork: MirrorWork? = null
    private var thumbnailImage: Bitmap? = null
    private var thumbnailPending = false
    fun clearThumbnail() {
        selectedWork = null
        thumbnailImage = null
    }
    fun thumbnail(work: MirrorWork?): Bitmap? {
        if (closed || work == null || work !in works) {
            clearThumbnail()
            return null
        }
        if (selectedWork != work) {
            selectedWork = work
            thumbnailImage = null
            if (!thumbnailPending) requestThumbnail(work)
        }
        return thumbnailImage
    }
    private fun requestThumbnail(work: MirrorWork) {
        val token = session
        thumbnailPending = true
        worker.execute {
            val bitmap = runCatching { library.thumbnail(work) }.getOrNull()
            main.post {
                thumbnailPending = false
                val target = selectedWork
                if (!closed && target != null) {
                    if (token == session && target == work) {
                        thumbnailImage = bitmap
                    } else requestThumbnail(target)
                }
            }
        }
    }
    fun loadWorks() {
        if (loadingWorks || closed) return
        refresh(null)
    }
    fun delete(work: MirrorWork) {
        if (loadingWorks || closed || work !in works) return
        refresh(work)
    }
    private fun refresh(deleting: MirrorWork?) {
        val token = session
        // The album is also refreshed after a successful export. A later query
        // failure must not replace the editor's save result or location.
        workNotice = ""
        loadingWorks = true
        worker.execute {
            var deleted = false
            val result = runCatching {
                if (deleting != null) {
                    library.delete(deleting)
                    deleted = true
                }
                library.works()
            }
            main.post {
                if (!closed && token == session) {
                    loadingWorks = false
                    result.onSuccess {
                        works = it
                        if (selectedWork?.let { selected -> selected in it } != true) clearThumbnail()
                        if (deleting != null) workNotice = "作品已删除"
                    }.onFailure {
                        workNotice = when {
                            deleted -> {
                                works = works.filterNot { item -> item == deleting }
                                if (selectedWork == deleting) clearThumbnail()
                                "已删除，列表刷新失败"
                            }
                            deleting == null -> "读取作品失败，请点刷新"
                            else -> "删除失败，请刷新作品"
                        }
                    }
                }
            }
        }
    }
    fun view(work: MirrorWork) = open(work, false)
    fun share(work: MirrorWork) = open(work, true)
    private fun open(work: MirrorWork, share: Boolean) {
        if (closed || busy || work !in works) return
        if (dirty) { workNotice = "请先保存或放弃编辑"; return }
        workNotice = ""
        runCatching { library.open(work, share) }.onFailure {
            workNotice = if (share) "系统分享不可用，请从相册操作" else "请从本机相册查看"
        }
    }
    fun onPause() {
        if (closed) return
        val authorizing = media.permissionPending || photoPicker != null
        media.onPause()
        if (authorizing) {
            clearPreview()
            worker.execute { previews.fill(null) }
        } else reset()
    }
    fun reset() {
        if (closed) return
        session++
        photoPicker = null
        photoDecode = null
        forgetRoom()
        clearPreview()
        media.reset()
        panels.clear()
        poses.clear()
        started = false
        recording = -1
        wait = 0f
        elapsedNanos = 0L
        clockAnchor = 0L
        missingInput = null
        clearDraft()
        selectedBackground = 1
        requiresRoom = false
        resetting = true
        framing = 1
        delaySeconds = 3
        videoSeconds = 10
        gifSeconds = 2
        effects = true
        resetting = false
        origin = null
        liveTime = 0f
        label = MirrorText()
        undoList.clear()
        lastEdit = -1
        works = emptyList()
        clearThumbnail()
        loadingWorks = false
        workNotice = ""
        fallback = false
        message = ""
        // An already committed export owns its immutable snapshot until it finishes.
        worker.execute {
            painter?.close()
            painter = null
            previews.fill(null)
        }
    }
    fun close() {
        if (closed) return
        reset()
        closed = true
        launchRoomPhoto = null
        media.close()
        worker.shutdown()
    }

    /** GIF89a with transparent index 0. Reset before LZW reaches ten-bit codes. */
    internal class Loop(private val out: OutputStream, private val size: Int) {
        private val table = IntArray(512 * 256)
        private val block = ByteArray(255)
        private var count = 0
        private var bits = 0
        private var pending = 0
        private fun word(n: Int) { out.write(n); out.write(n shr 8) }
        private fun flush() {
            if (count > 0) {
                out.write(count)
                out.write(block, 0, count)
                count = 0
            }
        }
        private fun code(value: Int) {
            pending = pending or (value shl bits)
            bits += 9
            while (bits >= 8) {
                block[count++] = pending.toByte()
                if (count == block.size) flush()
                pending = pending ushr 8
                bits -= 8
            }
        }

        init {
            out.write("GIF89a".toByteArray())
            word(size); word(size)
            out.write(247); word(0)
            out.write(ByteArray(3))
            repeat(252) { i ->
                out.write(i / 42 * 51)
                out.write((i / 6 % 7 * 255f / 6f).roundToInt())
                out.write(i % 6 * 51)
            }
            out.write(ByteArray(9))
            out.write(byteArrayOf(33, -1, 11))
            out.write("NETSCAPE2.0".toByteArray())
            out.write(byteArrayOf(3, 1, 0, 0, 0))
        }

        fun add(pixels: IntArray, delay: Int) {
            require(pixels.size == size * size)
            out.write(byteArrayOf(33, -7, 4, 9))
            word(delay); word(0)
            out.write(44)
            word(0); word(0); word(size); word(size)
            out.write(0); out.write(8)
            code(256)
            var next = 258
            var prefix = -1
            table.fill(0)
            val used = IntArray(256)
            for (color in pixels) {
                val index = if (color ushr 24 < 128) 0 else {
                    val red = ((color shr 16 and 255) * 5 + 127) / 255
                    val green = ((color shr 8 and 255) * 6 + 127) / 255
                    val blue = ((color and 255) * 5 + 127) / 255
                    1 + red*42 + green*6 + blue
                }
                if (prefix == -1) { prefix = index; continue }
                val key = prefix*256 + index
                val entry = table[key]
                if (entry != 0) prefix = entry else {
                    code(prefix)
                    used[next - 258] = key
                    table[key] = next++
                    prefix = index
                    if (next == 509) {
                        code(256)
                        repeat(next - 258) { table[used[it]] = 0 }
                        next = 258
                    }
                }
            }
            code(prefix)
            code(257)
            if (bits > 0) {
                block[count++] = pending.toByte()
                bits = 0
                pending = 0
            }
            flush()
            out.write(0)
        }
        fun end() = out.write(59)
    }
}
