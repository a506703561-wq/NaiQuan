package dev.naiquan

import android.app.Activity
import android.content.pm.PackageManager
import android.opengl.GLES30 as GL
import android.os.SystemClock
import androidx.annotation.Keep
import kotlin.math.ceil
import kotlin.math.min

/**
 * One GL thread owns the native session. Data arrives once per predicted display
 * frame and both eyes use the same solved pose. The shared float array is borrowed.
 */
@Keep
internal class MirrorXrHost(private val activity: Activity) {
    private val input = activity.intent
    private val target = input.getIntExtra(MirrorHandoff.TARGET, MirrorHandoff.LIVE)
    private val finale = target == MirrorHandoff.FINALE
    private val limit = input.getFloatExtra("remaining", 15f).coerceIn(.1f, 15f)
    private val pose = MirrorXrPose(input.getFloatExtra("height", 1.55f))
    private val shutter = MirrorShutter(
        input.getIntExtra("delay",3).coerceIn(0,5),
        input.getIntExtra("gif",2).coerceIn(1,3),
        input.getIntExtra("video",10).coerceIn(5,15)
    )
    private val spoken = input.getBooleanExtra("voice", false)
    private val laughs = input.getBooleanExtra("mirrorLaugh", false)
    private val voice = if (spoken || laughs)
        MirrorXrVoice(activity.applicationContext, finale, shutter.delay, laughs) else null
    private var introduced = false
    private var waitingForPose = false
    private var interruptedTake = false
    private var spokenNumber = 0
    private var noticeCue: String? = null
    private var auto = target.takeIf { it in MIRROR_PHOTO..MIRROR_VIDEO }
    private val allowVideo = input.getBooleanExtra("allowVideo", true)
    private val needBody = input.getBooleanExtra("trackedBody",false)
    private val needLegs = input.getBooleanExtra("trackedLegs",false)
    private var scene: MirrorXrScene? = null
    private var finder: MirrorXrFinder? = null
    private var tools: MirrorXrControls? = null
    private var current: MirrorFrame? = null
    private var last = -1L
    private var lost = 0f
    private var partial = 0f
    private var invalid = 0f
    private var unmeasured = 0f
    private var guidance = 0f
    private var retryShot = false
    private var message = ""
    private var messageLeft = 0f
    private var lastBack = -1L
    @Volatile private var backRequested = false
    private var exitByUser = false
    private var stopAtMinimum = false
    private var failure = 0
    private var centerNext = false
    private var nextPermissionCheck = 0L
    @Volatile var pulse = SystemClock.elapsedRealtime()
        private set
    @Volatile private var closing = false
    @Volatile private var nativeLoaded = false
    @Volatile private var rendering = false
    // Allow the cold loader, scene, textures and shaders to finish before
    // the short per-frame watchdog takes over.
    fun timedOut(now:Long) = now-pulse >= if(rendering)8500L else 22000L
    private fun milestone(event:String) {
        pulse=SystemClock.elapsedRealtime()
        MirrorTrace.record(activity,event)
    }

    /** JNI milestones contain service state only. They are never a signal
     * that the avatar has received usable expression controls. */
    fun onStage(code:Int,detail:Int) {
        val stage=when(code){
            1 -> "extensions"
            2 -> "supported"
            3 -> "session"
            4 -> "state"
            5 -> "presented"
            6 -> "tracker"
            7 -> "render"
            8 -> "firstValid"
            9 -> "provider"
            else -> return
        }
        milestone("$stage=$detail")
    }

    var trackedFace = false
        private set
    var action = MirrorHandoff.BACK
        private set
    var reflectedSeconds = 0f
        private set
    var clip: MirrorClip? = null
        private set

    private external fun runSession(activity: Activity, handPermission: Boolean): Int
    private external fun requestExit()
    fun shouldExit(): Boolean = closing
    fun requestBack() { backRequested = true }
    fun shutdown() {
        closing = true
        voice?.close()
        if (nativeLoaded) runCatching { requestExit() }
    }

    fun run(): Int {
        if (closing) return 9
        if (!hasMirrorPermission(activity)) return 4
        return try {
            milestone("loading target=$target")
            System.loadLibrary("openxr_loader")
            System.loadLibrary("naimirror")
            nativeLoaded = true
            milestone("libraries ready")
            val hands = activity.checkSelfPermission(Motion.HAND) == PackageManager.PERMISSION_GRANTED
            val reason = runSession(activity, hands)
            when {
                closing -> 9
                failure != 0 -> failure
                reason != 0 -> reason
                exitByUser || action == MirrorHandoff.HOME || action == MirrorHandoff.SETTINGS -> 0
                !trackedFace -> 7
                else -> 0
            }
        } catch (e: LinkageError) {
            milestone("linkage=${e.javaClass.simpleName}")
            1
        } catch (e: RuntimeException) {
            milestone("host=${e.javaClass.simpleName}")
            6
        } finally {
            voice?.close()
            nativeLoaded = false
            current = null
            shutter.cancel()
        }
    }

    fun onGlReady() {
        milestone("graphics ready")
        scene = MirrorXrScene(activity.assets)
        if (!finale) finder = runCatching {
            MirrorXrFinder(activity,checkNotNull(scene).avatar,
                input.getIntExtra("framing",1).coerceIn(0,2),
                input.getIntExtra("background",1).coerceIn(0,2))
        }.getOrNull()
        tools = MirrorXrControls(allowVideo, shutter.delay, shutter.gif, shutter.video)
            .also { it.finale = finale }
        milestone("scene ready")
    }

    fun onGlRelease() {
        try { tools?.close() } finally {
            tools = null
            finder?.close()
            finder = null
            scene?.close()
            scene = null
        }
    }

    private fun leave(code: Int): Boolean {
        action = code
        voice?.close()
        return false
    }
    private fun notice(text: String, cue: String? = null) {
        message = text
        messageLeft = 1.8f
        noticeCue = cue
    }

    private fun cancelShot() {
        auto = null
        retryShot = false
        stopAtMinimum = false
        shutter.cancel()
        notice("已取消 · 继续取景", "menu_mirror_cancel")
    }

    private fun prompt(ready: Boolean, missingHands: Boolean) {
        if(!spoken)return
        val audio = voice ?: return
        if (!shutter.recording || shutter.counting) interruptedTake = false
        if (!shutter.counting) spokenNumber = 0
        if (!ready) {
            waitingForPose = true
            if (shutter.recording && !shutter.counting) interruptedTake = true
            audio.cue(when {
                !missingHands || partial < .45f -> null
                shutter.recording -> "menu_mirror_lost"
                else -> "menu_hands"
            })
            return
        }
        if (waitingForPose) {
            waitingForPose = false
            audio.cue(null)
        }
        when {
            shutter.counting -> if (spokenNumber != shutter.number) {
                spokenNumber = shutter.number
                audio.cue(audio.numbers[spokenNumber], shutter.numberWindow)
            }
            shutter.recording -> audio.cue(when {
                interruptedTake -> null
                stopAtMinimum -> "menu_mirror_hold"
                else -> "menu_mirror_record"
            })
            messageLeft > 0f -> audio.cue(noticeCue)
            !introduced -> audio.cue(if (finale) "menu_mirror_wave" else "menu_mirror_finder")
        }
        introduced = true
    }

    // Some runtimes surface the same press as both a controller action and
    // Android Back. Treat it as one request and never discard a recorded clip.
    private fun back(time: Long): Boolean {
        if (lastBack >= 0L && time - lastBack in 0L..350_000_000L) return true
        lastBack = time
        when {
            auto != null || shutter.counting -> cancelShot()
            shutter.canStop -> {
                clip = shutter.finish()
                return leave(MirrorHandoff.DRAFT)
            }
            shutter.recording -> stopAtMinimum = true
            else -> {
                exitByUser = true
                return leave(if (finale) MirrorHandoff.BACK else MirrorHandoff.SETTINGS)
            }
        }
        return true
    }

    private fun fallback(code: Int): Boolean {
        if (shutter.canStop) {
            clip = shutter.finish()
            return leave(MirrorHandoff.DRAFT)
        }
        failure = code
        voice?.close()
        return false
    }

    fun onPose(timeNanos: Long, data: FloatArray, flags: Int): Boolean {
        pulse = SystemClock.elapsedRealtime()
        if (closing) return false
        if (!rendering) {
            rendering=true
            milestone("first pose")
        }
        if (pulse >= nextPermissionCheck) {
            nextPermissionCheck = pulse + 1000L
            if (!hasMirrorPermission(activity)) {
                failure = 4
                return false
            }
        }
        // Only the frame thread mutates the shutter. System Back must never
        // race a sample or turn an existing clip into an interrupted session.
        if (backRequested) {
            backRequested = false
            if (!back(timeNanos)) return false
            tools?.resetInput()
        }
        // Only count time after a submitted image. Discard pending touches
        // and held buttons across a reference-space jump or a system overlay.
        val stable = flags and 2048 != 0 && flags and 512 == 0 && !centerNext
        val measured = flags and 1024 != 0
        val dt = if (last < 0 || !stable) 0f else ((timeNanos - last) * 1e-9f).coerceIn(0f,.10f)
        val wallStep = if (last < 0) 0f else ((timeNanos-last)*1e-9f).coerceIn(0f,.1f)
        last = timeNanos
        unmeasured = if (measured && stable) 0f else unmeasured + wallStep
        if (unmeasured > 2.1f) return fallback(8)
        if (!stable || !measured) tools?.resetInput()
        if (centerNext || flags and 512 != 0) {
            pose.recenter()
            centerNext = false
            // The initial LOCAL space may settle before the first face sample.
            // A later jump cannot silently retarget a shot already in progress.
            if (shutter.recording || (auto != null && trackedFace)) return fallback(10)
        }
        val active = pose.update(timeNanos, data, flags)
        current = pose.frame
        if (!active) {
            prompt(false, false)
            invalid += dt
            return if (invalid >= 1.5f) fallback(8) else true
        }
        invalid = 0f
        val frame = current ?: return true
        voice?.expression(frame.expression.laugh, measured && stable && !shutter.counting)
        if(!trackedFace && pose.faceValid)milestone("first usable face frame target=$target")
        trackedFace = trackedFace || pose.faceValid
        lost = if (pose.faceValid) 0f else lost + dt
        if (lost > (if(trackedFace)2.65f else 4.6f))
            return fallback(if (flags and 3 != 0) 13 else 7)
        val both = pose.leftValid && pose.rightValid
        val capture = auto != null || shutter.recording
        val bodyReady = !capture || (!needBody || pose.bodyValid) && (!needLegs || pose.legsValid)
        val visibleFrame = measured && stable
        val ready = visibleFrame && pose.faceValid && both && bodyReady
        partial = if (both) 0f else partial + dt
        // Missing hands pause a take. Looking into the mirror with arms at
        // rest must never tear down a healthy face session.
        if (finale) {
            if (visibleFrame && pose.faceValid) reflectedSeconds += dt
            if (reflectedSeconds >= limit) return leave(MirrorHandoff.COMPLETE)
        }
        if (auto == MIRROR_VIDEO && !allowVideo) {
            auto = null
            notice("换暖白或拳馆可录像")
        }
        if (auto != null && ready) {
            shutter.start(checkNotNull(auto))
            auto = null
        }
        val busy = shutter.recording || auto != null
        if (ready && !busy && !finale) {
            messageLeft = (messageLeft - dt).coerceAtLeast(0f)
            if (retryShot) {
                retryShot = false
                notice("已恢复 · 请重新拍摄", "menu_mirror_ready")
            }
            if (messageLeft == 0f) guidance += dt
        }
        val status = when {
            !visibleFrame -> if (shutter.recording) "已暂停 · 等待定位" else "正在定位镜子"
            auto != null && !pose.faceValid -> "待拍摄 · 等待表情"
            shutter.recording && !pose.faceValid -> "已暂停 · 等待表情"
            !pose.faceValid -> if (trackedFace) "等待表情信号" else pose.faceLabel
            auto != null && !bodyReady -> "待拍摄 · 等待身体追踪"
            !bodyReady -> if (shutter.recording) "已暂停 · 等待身体追踪" else "等待身体追踪"
            auto != null && !both -> when {
                pose.leftValid -> "待拍摄 · 抬起右手"
                pose.rightValid -> "待拍摄 · 抬起左手"
                else -> "待拍摄 · 抬起双手"
            }
            finale -> "${pose.faceLabel} · ${ceil(limit - reflectedSeconds).toInt()} 秒"
            !both && !busy -> pose.faceLabel
            !both -> when {
                !pose.leftValid && !pose.rightValid ->
                    if (shutter.recording) "已暂停 · 请抬起双手" else "抬起双手或拿起手柄"
                !pose.leftValid -> if (shutter.recording) "已暂停 · 抬起左手" else "抬起左手或拿起左手柄"
                else -> if (shutter.recording) "已暂停 · 抬起右手" else "抬起右手或拿起右手柄"
            }
            stopAtMinimum -> "录满 1 秒后预览"
            shutter.recording -> shutter.text
            messageLeft > 0f -> message
            guidance < 3f -> pose.faceLabel
            guidance < 5.6f -> if (finder == null) "左侧设置 · 右侧拍摄" else "左侧取景 · 右侧拍摄"
            guidance < 8.2f -> "拍完先预览 · 点保存才写入相册"
            guidance < 10.8f && pose.leftController && pose.rightController -> "按住 X 或 A 张掌"
            guidance < 10.8f && pose.leftController -> "按住 X 张开左手"
            guidance < 10.8f && pose.rightController -> "按住 A 张开右手"
            guidance < 13.6f -> "双手捧腹笑 · 举掌惊讶 · 歪头疑惑"
            pose.faceRegions != 3 || guidance % 8f < 5f -> pose.faceLabel
            pose.legsValid -> "腰腿同步"
            pose.bodyValid -> "腰部同步"
            pose.leftController && pose.rightController -> "双手柄同步"
            pose.leftController -> "左柄右手同步"
            pose.rightController -> "左手右柄同步"
            else -> "双手同步"
        }
        var visible = flags
        if (!pose.leftController) visible = visible and 128.inv()
        if (!pose.rightController) visible = visible and 256.inv()
        if (!pose.leftValid) visible = visible and 4.inv()
        if (!pose.rightValid) visible = visible and 8.inv()
        val click = tools?.update(timeNanos, data, if (visibleFrame) visible else 0, pose.mirrorToWorld,
            status, busy, shutter.canStop, shutter.counting, ready && messageLeft == 0f) ?: 0
        when (click) {
            1, 2, 3 -> {
                when {
                    click == 3 && !allowVideo -> notice("换暖白或拳馆可录像")
                    !ready -> retryShot = true
                    else -> {
                        retryShot = false
                        messageLeft = 0f
                        stopAtMinimum = false
                        shutter.start(click-1)
                    }
                }
            }
            4 -> return leave(MirrorHandoff.SETTINGS)
            5 -> { centerNext = true; notice("镜子已归位") }
            6 -> return leave(MirrorHandoff.HOME)
            7 -> cancelShot()
            8 -> if (shutter.canStop) clip = shutter.finish()
            9 -> if (!back(timeNanos)) return false
        }
        if (clip == null && shutter.recording && ready)
            clip = shutter.tick(frame, dt)
        if (clip == null && stopAtMinimum && shutter.canStop) clip = shutter.finish()
        if (clip != null) return leave(MirrorHandoff.DRAFT)
        prompt(ready, visibleFrame && pose.faceValid && bodyReady && !both)
        return true
    }

    fun drawEye(viewProjection: FloatArray, width: Int, height: Int) {
        val frame = current
        if (frame == null || closing) {
            GL.glClearColor(.016f,.038f,.048f,1f)
            GL.glClear(GL.GL_COLOR_BUFFER_BIT or GL.GL_DEPTH_BUFFER_BIT or GL.GL_STENCIL_BUFFER_BIT)
            return
        }
        scene?.draw(viewProjection,width,height,pose.mirrorToWorld,frame)
        finder?.draw(viewProjection,width,height,pose.mirrorToWorld,frame)
        tools?.draw(viewProjection,width,height,pose.mirrorToWorld)
    }
}

/** Record solved animation only, at the same sampling rates as MirrorStudio.
 * A missing face pauses the retained time, so no invented frames fill a dropout. */
private class MirrorShutter(val delay: Int, val gif: Int, val video: Int) {
    private var kind = -1
    private var fps = 1
    private var duration = 0
    private var elapsed = 0f
    private val samples = ArrayList<MirrorFrame>(450)
    val recording get() = kind >= 0
    val counting get() = recording && elapsed < 0f
    val number get() = ceil(-elapsed).toInt().coerceIn(0, delay)
    val numberWindow get() = ((1 - number - elapsed) * 1000f).toInt().coerceIn(1, 1000)
    val canStop get() = kind > 0 && samples.size >= fps
    val text: String get() {
        val mode = when (kind) { MIRROR_LOOP -> "动图"; MIRROR_VIDEO -> "录像"; else -> "拍照" }
        return when {
            counting -> "$mode · 倒计时 $number 秒"
            kind == MIRROR_PHOTO -> "正在拍照"
            else -> "$mode · 还剩 ${ceil(duration - elapsed).toInt().coerceAtLeast(1)} 秒"
        }
    }

    fun start(type: Int) {
        if (recording) return
        samples.clear()
        kind = type
        fps = when (type) { MIRROR_LOOP -> 12; MIRROR_VIDEO -> 30; else -> 1 }
        duration = when (type) { MIRROR_LOOP -> gif; MIRROR_VIDEO -> video; else -> 0 }
        elapsed = -delay.toFloat()
    }

    fun tick(frame: MirrorFrame, dt: Float): MirrorClip? {
        elapsed += dt
        if (elapsed < 0) return null
        if (kind == MIRROR_PHOTO) {
            samples.add(frame)
            return finish()
        }
        val target = min(duration * fps, (elapsed * fps).toInt() + 1)
        while (samples.size + 1 < target) samples.add(samples.lastOrNull() ?: frame)
        if (samples.size < target) samples.add(frame)
        return if (elapsed >= duration) finish() else null
    }
    fun finish() = MirrorClip(kind, fps, samples.toList(), null).also { cancel() }
    fun cancel() { kind = -1; samples.clear() }
}
