package dev.naiquan

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ResultReceiver
import android.os.SharedMemory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import java.lang.ref.WeakReference

internal fun hasMirrorPermission(context: Context) =
    context.checkSelfPermission("com.picovr.permission.FACE_TRACKING") == PackageManager.PERMISSION_GRANTED &&
        context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

/** No extra menu, icon or independent destination. The hidden renderer either
 * returns a solved puppet clip to this studio or relinquishes the mirror to Stage. */
internal object MirrorHandoff {
    const val LIVE = -1
    const val FINALE = -2
    const val BACK = 0
    const val SETTINGS = 1
    const val HOME = 2
    const val DRAFT = 3
    const val COMPLETE = 4
    const val TARGET = "target"
    const val RECEIVER = "framesReceiver"
    const val MEMORY = "poseClip"
    const val RESULT = "mirrorAction"
    const val REASON = "reason"
    const val TIME = "reflectedSeconds"
}

@Composable
internal fun BindMirrorTracking(g: Club, host: Activity?, visible: Boolean, ready: Boolean) {
    val canLaunch by rememberUpdatedState(visible && ready)
    val route = g.mirrorRoute
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        route.returned(if (it.resultCode == Activity.RESULT_OK) it.data else null)
    }
    DisposableEffect(route, host) {
        // On some Stage hosts the registry is supplied without LocalActivity.
        // Wait through a permission-sheet resume, then use that same registry.
        route.canStart = { canLaunch && host?.isFinishing != true && host?.isDestroyed != true }
        route.launch = { intent ->
            if (!route.canStart()) false
            else { launcher.launch(intent); true }
        }
        onDispose { route.unbind() }
    }
}

internal class MirrorRoute(private val g: Club) {
    var canStart: () -> Boolean = { false }
    var launch: ((Intent) -> Boolean)? = null
    var away = false
        private set
    private val path = MirrorCapturePath()
    val failed get() = path.reason != 0
    val motionOnly get() = path.motionOnly || customMedia() || !g.facePermission
    val note get() = when {
        g.page == Page.MIRROR && customMedia() -> "关闭实景相机和麦克风可用面捕"
        requesting -> "请确认面捕权限"
        path.pending != null && g.facePermission -> "正在连接面捕"
        failed -> mirrorFailure(path.reason)
        path.motionOnly -> "仅同步头手和身体 · 右侧可切回面捕"
        g.page == Page.MIRROR && !g.motion.faceValid && g.facePermission ->
            "设置页同步头手 · 点面捕取景可试表情"
        else -> ""
    }
    val faceAction get() = when {
        !g.facePermission -> "开启面捕"
        failed -> "重试面捕"
        else -> "面捕取景"
    }
    val mayRetry get() = !away && !requesting && path.pending==null && !customMedia() && !g.motion.faceValid
    val awaitingShutter get() = away || path.waitingShot
    private val studio get() = g.studio
    private var current: Int? = null
    private var serial = 0L
    private var received: MirrorClip? = null
    private var awaitingClip = false
    private val permissions=g.context.getSharedPreferences("naiquan-permissions",Context.MODE_PRIVATE)
    private var requesting=false
    private var offered=false
    private val main = Handler(Looper.getMainLooper())

    init {
        studio.requestTrackedShot = { kind ->
            if (g.page != Page.MIRROR) false
            else if (away || requesting) true
            else {
                val granted = g.facePermission
                val media = customMedia()
                val tracked = path.requestShot(kind, granted, media, g.motion.faceValid)
                MirrorTrace.record(g.context, "route_shutter xr=$tracked granted=$granted media=$media motion=${path.motionOnly}")
                tracked
            }
        }
        studio.returnToView = {
            if (g.page == Page.MIRROR && !away && !requesting &&
                path.useTracker(g.facePermission, customMedia(), g.motion.faceValid)) {
                path.reset(MirrorHandoff.LIVE)
            }
        }
    }

    fun change(dest: Page) {
        serial++
        requesting=false
        offered=false
        path.reset(if (dest == Page.MIRROR) MirrorHandoff.LIVE else null)
        if (dest == Page.MIRROR) MirrorTrace.record(g.context, "route_enter granted=${g.facePermission}")
        current = null
        away = false
        awaitingClip = false
        received = null
    }

    fun unbind() {
        // The launcher belongs to the host. The shutter callbacks and pending
        // view belong to Club and must survive a replacement of that host.
        canStart = { false }
        launch = null
    }

    fun cancelShot(reason: Int) {
        if (!away && !requesting && path.waitingShot) {
            path.cancelShot(reason)
            MirrorTrace.record(g.context, "route_cancel reason=$reason")
        }
    }

    fun finale() { path.reset(MirrorHandoff.FINALE) }
    private fun destination():Int? = when {
        g.page==Page.MIRROR -> MirrorHandoff.LIVE
        g.page==Page.ENDING && g.stage==1 -> MirrorHandoff.FINALE
        else -> null
    }

    /** The system permission sheet pauses the Stage. Resume only live viewing,
     * never a capture, and only while still in the same mirror. */
    fun requestStarted(){
        if(destination()==null)return
        requesting=true
        offered=true
        path.clearPending()
        permissions.edit().putBoolean("mirror_access_offered",true).apply()
    }
    fun permissionResult(){
        if(!requesting)return
        requesting=false
        val target=destination() ?: return
        val granted=g.facePermission
        if(granted) path.reset(target) else path.complete(4)
        MirrorTrace.record(g.context, "route_permission granted=$granted")
    }
    fun retry(){
        if(!mayRetry)return
        val target=destination() ?: return
        MirrorTrace.record(g.context, "route_retry granted=${g.facePermission}")
        if(g.facePermission) path.reset(target) else g.requestFace()
    }
    fun chooseMotionOnly() {
        if (g.page != Page.MIRROR || !mayRetry || studio.busy || motionOnly) return
        path.chooseMotionOnly()
        MirrorTrace.record(g.context, "route_motion_only")
    }
    // Captions and imported photos are applied by Stage to the returned pose
    // clip. Never send them to the tracker. Live media still needs Stage.
    private fun customMedia() = studio.microphone || studio.media.roomRequested ||
        studio.background == 3 && !studio.usingRoomPhoto

    /** Only an entry edge or shutter action can start this. A resume, lost
     * permission, or a miss can never cause a loop of Activity launches. */
    fun offer() {
        val target = path.pending ?: return
        if (away || requesting || g.loading || g.error.isNotEmpty()) return
        if (!g.motion.headValid) {
            cancelShot(8)
            return
        }
        val ending = target == MirrorHandoff.FINALE
        if (ending && (g.page != Page.ENDING || g.stage != 1) || !ending && g.page != Page.MIRROR) {
            path.clearPending()
            return
        }
        if(g.motion.faceValid){
            path.clearPending()
            return
        }
        if(!ending && (studio.busy || studio.hasDraft || studio.panels.prompt != null ||
            studio.panels.tool != MirrorTool.MAIN))return
        if (g.age < (if (ending) .82f else .12f)) return
        if(launch==null || !canStart()){
            if (path.hostTimedOut(g.time)) {
                path.complete(5)
                MirrorTrace.record(g.context, "route_host_timeout reason=5")
            }
            return
        }
        path.clearPending()
        if (!ending && customMedia()) {
            if (target >= 0) path.complete(9)
            MirrorTrace.record(g.context, "route_live_media")
            return
        }
        if(!g.facePermission){
            MirrorTrace.record(g.context, "route_permission granted=false")
            path.complete(4)
            // Upgraded installs may only have been offered hand and eye access.
            // Never loop on denial. A later explicit retry remains available.
            if(target<0 && !offered && !permissions.getBoolean("mirror_access_offered",false)){
                offered=true
                g.requestFace()
            }
            return
        }
        MirrorTrace.record(g.context, "route_launch shot=${target >= 0} finale=$ending")
        val ticket = ++serial
        val intent = Intent(g.context, MirrorXrActivity::class.java)
            .putExtra(MirrorHandoff.TARGET, target)
            .putExtra("voice", g.book.voice)
            .putExtra("mirrorLaugh",g.book.sounds && (ending || studio.effects))
            .putExtra("height", g.motion.height)
            .putExtra("delay", studio.delaySeconds)
            .putExtra("gif", studio.gifSeconds)
            .putExtra("video", studio.videoSeconds)
            .putExtra("allowVideo", studio.background != 0 || studio.transparentVideo)
            .putExtra("framing", studio.framing)
            .putExtra("background",if (studio.usingRoomPhoto) 1 else studio.background)
            .putExtra("remaining", if (ending) 15f - g.age else 0f)
            .putExtra("trackedBody", g.motion.bodyValid)
            .putExtra("trackedLegs", g.motion.legsValid)
            .putExtra(MirrorHandoff.RECEIVER, ClipReceiver(this, ticket, main))
        current = target
        away = true
        if (!runCatching { launch?.invoke(intent) == true }.getOrDefault(false)) {
            away = false
            current = null
            path.complete(5)
            MirrorTrace.record(g.context, "route_launch_failed reason=5")
        }
    }

    // SharedMemory is carried by the receiver's Binder transaction, never
    // directly by an Android Activity result or a temporary file.
    private class ClipReceiver(route: MirrorRoute, val ticket: Long, handler: Handler) : ResultReceiver(handler) {
        private val owner = WeakReference(route)
        override fun onReceiveResult(resultCode: Int, resultData: Bundle?) {
            val memory = resultData?.getParcelable(MirrorHandoff.MEMORY, SharedMemory::class.java) ?: return
            memory.use {
                val route = owner.get() ?: return
                if (ticket != route.serial || route.g.page != Page.MIRROR || !route.away) return
                route.received = MirrorFrameTransfer.decode(it)
                if (route.awaitingClip) route.consume()
            }
        }
    }

    private fun consume() {
        val clip = received
        received = null
        awaitingClip = false
        away = false
        if (g.page != Page.MIRROR) return
        if (clip != null) studio.acceptShot(clip)
        else {
            path.complete(11)
            MirrorTrace.record(g.context, "route_no_clip reason=11")
        }
    }

    fun returned(result: Intent?) {
        val target = current ?: return
        current = null
        val action = result?.getIntExtra(MirrorHandoff.RESULT, MirrorHandoff.BACK) ?: MirrorHandoff.BACK
        val reason = result?.getIntExtra(MirrorHandoff.REASON, 9) ?: 9
        val tracked = result?.getBooleanExtra("trackedFace", false) == true
        // Returning to the settings page without ever receiving a face sample
        // must not imply that the next shutter is a head-and-hands recording.
        path.complete(if (reason == 0 && action == MirrorHandoff.SETTINGS && !tracked) 7 else reason)
        MirrorTrace.record(g.context, "route_return reason=${path.reason} tracked=$tracked")
        g.needsCenter = true
        if (target == MirrorHandoff.FINALE) {
            away = false
            g.reflectEnding(result?.getFloatExtra(MirrorHandoff.TIME, 0f) ?: 0f)
            return
        }
        if (g.page != Page.MIRROR) { away = false; return }
        if (action == MirrorHandoff.DRAFT && reason == 0) {
            awaitingClip = true
            if (received != null) consume() else {
                val ticket = serial
                main.postDelayed({ if (ticket == serial && awaitingClip) consume() }, 900L)
            }
            return
        }
        received = null
        away = false
        if (reason == 0 && action == MirrorHandoff.HOME) g.home()
    }
}
