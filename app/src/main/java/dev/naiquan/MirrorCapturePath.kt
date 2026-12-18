package dev.naiquan

/** One-shot requests. Negative targets are live views, never recordings. */
internal class MirrorCapturePath {
    var pending: Int? = null
        private set
    var motionOnly = false
        private set
    var reason = 0
        private set
    private var waitingSince: Float? = null
    val waitingShot get() = (pending ?: -1) >= 0

    fun reset(view: Int? = null) {
        motionOnly = false
        complete()
        pending = view
    }

    fun chooseMotionOnly() {
        complete()
        motionOnly = true
    }

    fun useTracker(granted: Boolean, liveMedia: Boolean, inlineFace: Boolean) =
        granted && !motionOnly && !liveMedia && !inlineFace

    /** A new shutter press must work even if the first view never connected.
     * Returning false explicitly delegates this shot to the Stage camera. */
    fun requestShot(kind: Int, granted: Boolean, liveMedia: Boolean, inlineFace: Boolean): Boolean {
        if (waitingShot) return true
        if (!useTracker(granted, liveMedia, inlineFace)) {
            clearPending()
            return false
        }
        reset(kind)
        return true
    }

    fun clearPending() {
        pending = null
        waitingSince = null
    }

    fun complete(failure: Int = 0) {
        clearPending()
        reason = failure
    }

    fun cancelShot(failure: Int) {
        if (waitingShot) complete(failure)
    }

    // A permission sheet can briefly outlive its callback. Only count time
    // while Stage is ticking, so a paused headset does not eat this grace.
    fun hostTimedOut(now: Float): Boolean {
        val start = waitingSince ?: now.also { waitingSince = it }
        return now - start >= 3f
    }
}

internal fun mirrorFailure(reason: Int) = when (reason) {
    0 -> ""
    1 -> "无法连接头显追踪服务"
    2 -> "当前系统未提供面捕接口"
    3 -> "当前设备未提供相机面捕"
    4 -> "面捕需允许面部追踪和麦克风"
    5 -> "面捕取景未能启动"
    6 -> "面捕画面未能载入"
    7 -> "无面捕信号 · 检查佩戴和面部追踪开关"
    8 -> "定位暂时中断"
    9 -> "面捕会话中断"
    10 -> "定位已变化，请重新拍摄"
    11 -> "画面未传回，请重新拍摄"
    12 -> "面捕启动超时"
    13 -> "未检测到表情变化 · 戴稳后重试"
    14 -> "面捕未取得前台焦点"
    15 -> "面捕首帧未显示"
    else -> "面捕暂时中断"
}
