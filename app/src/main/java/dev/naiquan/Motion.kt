package dev.naiquan

import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import android.util.Log
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.tracking.DataProvider
import com.pico.spatial.tracking.body.BodyJoint
import com.pico.spatial.tracking.body.BodyTrackingProvider
import com.pico.spatial.tracking.body.BodyTrackingStartInfo
import com.pico.spatial.tracking.body.BodyTrackingStatus
import com.pico.spatial.tracking.controller.ControllerTrackingData
import com.pico.spatial.tracking.eye.EyeTrackingProvider
import com.pico.spatial.tracking.hand.HandJoint.Index
import com.pico.spatial.tracking.hand.HandPose
import com.pico.spatial.tracking.hand.HandTrackingData
import com.pico.spatial.tracking.hand.HandTrackingProvider
import com.pico.spatial.tracking.hmd.HMDTrackingData
import com.pico.spatial.tracking.hmd.HMDTrackingProvider
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** A manual resume starts measuring the dodge during the countdown. Only
 * its final hand reset may retain that measurement, never a tracking reset. */
internal class RiftResumeInput {
    private val input = RiftInput()
    private var primedAt = 0L
    private var liveSince = 0L

    fun prime(head: Vector3, look: Vector3, axis: Vector3, stamp: Long, now: Long,
              duckThreshold: Float = .128f) {
        if (stamp < liveSince) return
        primedAt = if (input.sample(head, look, axis, stamp, now, duckThreshold).tracked) stamp else 0L
    }

    fun reset(keepCountdown: Boolean, since: Long) {
        val keep = keepCountdown && primedAt > 0L && since - primedAt in 0L..79L
        if (!keep) input.clear()
        liveSince = if (keep) maxOf(since, primedAt + 1L) else since
        primedAt = 0L
    }

    fun sample(head: Vector3?, look: Vector3, axis: Vector3, stamp: Long, now: Long,
               duckThreshold: Float = .128f): Controls {
        // A cached countdown pose can neither score nor erase the baseline.
        if (stamp < liveSince) return Controls(tracked = false)
        return input.sample(head, look, axis, stamp, now, duckThreshold)
    }
}

/** A player can lower the gloves during the chant and projectile flight.
 * Never turn a lost headset, a recenter or a pending recovery into a resume. */
internal fun Controls.forOrbit(fight: Fight, stableHead: Boolean): Controls {
    if (!stableHead) return Controls(tracked = false)
    val cast = fight.surge
    if (tracked || cast?.kind != TrailBoss.ORBIT || cast.releaseAge >= 0f ||
        fight.paused || fight.resuming || fight.restoringGuard) return this
    return Controls()
}

/**
 * One full-space reader, called on the scene thread. All exported coordinates are in the
 * stationary world entity's local metres. No eye rays, body poses or hand samples are persisted.
 */
class Motion(private val context: Context) {
    companion object {
        const val HAND = "com.picovr.permission.HAND_TRACKING"
        const val EYE = "com.picovr.permission.EYE_TRACKING"
        private val FORWARD = Vector3(0f, 0f, -1f)
        private val RIGHT = Vector3(1f, 0f, 0f)
        private const val STAND_END = 1.5f
        private const val RAISE_END = 3.2f
        private const val CALIBRATION_END = 5f
        private const val REACH_MIN = .30f
        private const val REACH_MAX = .96f
        // Preserve the full 80 ms valid window even at a 120 Hz hand rate.
        private const val HAND_SAMPLES = 10
    }

    private val profile = context.getSharedPreferences("glove_fit", Context.MODE_PRIVATE)
    private val detector = MotionDetector()
    private val orbitInput = OrbitInput()
    private val riftInput = RiftResumeInput()
    private var activeSurge: BossSurge? = null
    private val fit = detector.fit
    // Retain the original bare-hand keys for existing saves. Controller
    // centres and measured palms have different travel and velocity profiles.
    private var fitMask = 0
    private fun key(name: String) = if (fitMask == 0) name else "pad${fitMask}_$name"
    private fun savedFloat(name: String) = runCatching { profile.getFloat(name, Float.NaN) }
        .getOrNull()?.takeIf { it.isFinite() }
    private fun savedReach() = (savedFloat(key("reach_m")) ?: savedFloat("reach_m"))?.coerceIn(.35f, .85f)
    private fun loadFit() {
        fit.inputMask = fitMask
        // PunchFit validates each side independently. Missing values must
        // remain invalid so default gates do not appear as a completed trial.
        fun gate(side: String) = PowerGate(
            savedFloat(key("${side}_speed")) ?: 0f,
            savedFloat(key("${side}_stroke")) ?: 0f
        )
        val trained = runCatching { profile.getBoolean(key("trial_trained"), false) }.getOrDefault(false)
        if (trained) fit.load(gate("l"), gate("r"), true)
        else fit.load()
    }
    init { loadFit() }
    private val a = Palm(GloveMount(savedFloat("l_mount") ?: Float.NaN))
    private val b = Palm(GloveMount(savedFloat("r_mount") ?: Float.NaN))
    private val lobby = LobbyHands()
    internal val mirrorFace = MirrorFace(context)
    internal val expression get() = mirrorFace.expression
    private var hmd: HMDTrackingProvider? = null
    private var hands: HandTrackingProvider? = null
    private val pads = ControllerTracking()
    private val leftCapture = ControllerKeyCapture()
    private val rightCapture = ControllerKeyCapture()
    internal fun controllerRay(leftHand: Boolean): ControllerRay? = pads.ray(leftHand)
    internal val haptics = GloveHaptics()
    private var padMask = 0
    // Hint only. A missing side keeps its last measured input type until an
    // actual pose replaces it, without affecting controller ownership.
    private var guidePadMask = 0
    private var handAllowed = false
    private var latePads: GloveSamples.Sample<ControllerTrackingData>? = null
    private var newestHands: GloveSamples.Sample<HandTrackingData>? = null
    private val handTimes = LongArray(HAND_SAMPLES)
    private val padTimes = LongArray(6)
    private var frameSides = 0
    private var frameRegained = 0
    private var pairSides = 0
    private var pairedAt = 0L
    private val pairFresh get() = pairedAt != 0L
    private var eyes: EyeTrackingProvider? = null
    private var bodyStarted = false
    @Volatile private var status = BodyTrackingStatus.NONE
    private val bodyListener = BodyTrackingProvider.TrackingStateListener { status = it.status }
    // A callback already in flight at stop must never enter the next provider's queue.
    private class HandStream {
        val queue = GloveSamples<HandTrackingData>(HAND_SAMPLES)
        val listener = DataProvider.DataListener<HandTrackingData> { data ->
            queue.offer(data, SystemClock.elapsedRealtime())
        }
    }
    private var handStream = HandStream()
    private val handBatch = ArrayList<GloveSamples.Sample<HandTrackingData>>(HAND_SAMPLES)
    private val intermediate = ArrayList<HandPair>(HAND_SAMPLES + padTimes.size - 1)
    private var handInterval = 0f
    private var frameAt = 0L
    private var renderWorld: Entity? = null
    private var lateHands: GloveSamples.Sample<HandTrackingData>? = null
    private var renderTime = 0L
    private var lastHmd: HMDTrackingData? = null
    private var lastHands: HandTrackingData? = null
    private var hmdReceived = 0L
    private var reliableHeadAt = 0L
    private var dodgeHead: Vector3? = null
    private var dodgeStamp = 0L
    private var received = 0L
    private var handStamp = 0L
    private var padStamp = 0L
    private var inputSince = 0L
    private var eyeStamp = 0L
    private var eyeReceived = 0L
    private var bodyStamp = 0L
    private var bodyReceived = 0L
    private var fresh = false
    private var pairStamp = 0L
    internal var trackedStep = 0f
        private set
    private var step = 0f
    var head = Vector3(0f, 1.55f, 0f)
        private set
    var look = FORWARD
        private set
    var headRight = RIGHT
        private set
    var headUp = Vector3.UP
        private set
    var roll = 0f
        private set
    var gaze = FORWARD
        private set
    var headValid = false
        private set
    var originChanged = false
        private set
    var usingEyes = false
        private set
    private var eye = head
    // updateEye replaces both origin and direction together. On devices without
    // eye tracking these are already the fresh headset pose from sample().
    internal val gazeOrigin get() = eye
    val left: Vector3? get() = a.center
    val right: Vector3? get() = b.center
    val leftController get() = a.controller && a.center != null
    val rightController get() = b.controller && b.center != null
    val controllers get() = leftController || rightController
    val inputLabel get() = when {
        leftController && rightController -> "双手柄"
        leftController -> if (right != null) "左柄·右手" else "左手柄"
        rightController -> if (left != null) "左手·右柄" else "右手柄"
        else -> "裸手"
    }
    private val missingLeft get() = left == null || a.held
    private val missingRight get() = right == null || b.held
    private val trackingLost get() = !headValid || originChanged || missingLeft || missingRight
    private fun usesPad(leftHand: Boolean) =
        (padMask or guidePadMask) and (if (leftHand) 1 else 2) != 0

    /** Advice only. Cached poses still have the normal combat grace period. */
    internal val trackingGuide: String get() {
        if (originChanged) return "正在对齐擂台"
        if (!headValid) return "面向前方，等头显恢复定位"
        if (returnPractice == Follow.SEQUENCE && returnCueLeft != null) {
            val side = if (returnCueLeft == true) "左" else "右"
            return "把${side}拳收回胸前，继续跟拳"
        }
        if (returnPractice.eitherHand) return if (missingLeft && missingRight)
            "任一只手放回视野，收至胸前" else "一只拳收回胸前，继续追打"
        if (missingLeft && missingRight) return when {
            usesPad(true) && usesPad(false) -> "双手柄举到胸前，轻动一下"
            !handAllowed -> "拿起双手柄，或允许手部追踪"
            hands == null -> "手部追踪未启动，可拿起双手柄"
            usesPad(true) -> "左手柄和右手一起举到胸前"
            usesPad(false) -> "左手和右手柄一起举到胸前"
            else -> "双手分开举到胸前，让头显看见"
        }
        if (missingLeft || missingRight) {
            val lostLeft = missingLeft
            val side = if (lostLeft) "左" else "右"
            return when {
                usesPad(lostLeft) -> "将${side}手柄举到胸前，轻动一下"
                !handAllowed -> "拿起${side}手柄，或允许手部追踪"
                hands == null -> "手部追踪未启动，可拿起${side}手柄"
                else -> "将${side}手举到胸前，别被另一手挡住"
            }
        }
        // A visible wrist can locate the boxing glove but cannot confirm
        // the palm contact needed by the invitation and ending.
        if (!a.measuredPalm && !b.measuredPalm) return "双手分开些，让头显看清手掌"
        if (!a.measuredPalm) return "左手移到视野中央，露出手掌"
        if (!b.measuredPalm) return "右手移到视野中央，露出手掌"
        if (pairStamp == 0L) return "双手留在视野内，等待同步"
        if (a.blocked || b.blocked) {
            val leftBlocked = a.blocked
            val side = if (leftBlocked) "左" else "右"
            return if (usesPad(leftBlocked)) "松开${side}柄扳机，双拳收回胸前"
            else "收起${side}手食指，双拳收回胸前"
        }
        if (waitingForReturn) return "双拳收回胸前，继续追打"
        if (trialReturning) return fit.trialResetHint
        return when (returnMask) {
            1 -> "左拳收回胸前再打"
            2 -> "右拳收回胸前再打"
            3 -> "双拳收回胸前再打"
            else -> "双手已就位，面向擂台"
        }
    }
    fun glove(leftHand: Boolean): Vector3? {
        // The rig and effects have already been animated. Latch the freshest available
        // pair once for both gloves, leaving all controls and calibration untouched.
        if (renderTime == 0L) {
            renderTime = SystemClock.elapsedRealtime()
            lateHands = if (padMask == 3) null else runCatching {
                hands?.let { handStream.queue.preview(it.latestData, renderTime) }
            }.getOrNull()
            latePads = if (padMask == 0) null else runCatching { pads.preview(renderTime) }.getOrNull()
        }
        val palm = if (leftHand) a else b
        if (palm.controller) {
            val late = latePads
            val pose = if (leftHand) late?.data?.left else late?.data?.right
            val position = renderWorld?.let { runCatching { pads.position(pose, it, head) }.getOrNull() }
            return palm.render(renderTime, null, null, late?.time ?: 0L, position)
        }
        val late = lateHands
        val pose = if (leftHand) late?.data?.left else late?.data?.right
        val point = palm.render(renderTime, renderWorld, pose, late?.time ?: 0L) ?: return null
        return palm.mount.place(point)
    }
    val leftTip: Vector3? get() = a.tip
    val rightTip: Vector3? get() = b.tip
    // KeyDeck reads the trigger rays separately. A story controller tip
    // must never also become a fingertip click.
    internal val leftPointer get() = a.tip?.takeIf { !a.controller && a.indexExtended && !a.held }
    internal val rightPointer get() = b.tip?.takeIf { !b.controller && b.indexExtended && !b.held }
    // A curled finger can prove withdrawal but must never start a poke.
    internal fun releaseTip(leftHand: Boolean): Vector3? {
        val p = if (leftHand) a else b
        return p.tip?.takeIf { headValid && !p.controller && !p.held }
    }
    internal fun freshHand(leftHand: Boolean): Boolean {
        val bit = if (leftHand) 1 else 2
        return frameSides and bit != 0 && frameRegained and bit == 0
    }
    internal val leftOnKey get() = a.onKey
    internal val rightOnKey get() = b.onKey
    val leftClosed get() = a.closed
    val rightClosed get() = b.closed
    val both get() = headValid && left != null && right != null
    // A held or projected hand cannot advance ending interactions.
    internal val trackedHands get() = both && !a.held && !b.held && pairStamp != 0L
    internal val canMeasureFist get() = trackedHands && (a.curlVisible || b.curlVisible)
    internal fun trackedTip(leftHand: Boolean, freshOnly: Boolean = true): Vector3? {
        val p = if (leftHand) a else b
        val updated = frameSides and (if (leftHand) 1 else 2) != 0
        return p.tip?.takeIf { (!freshOnly || updated) && trackedHands && p.indexExtended && !p.onKey }
    }
    internal fun trackedFist(leftHand: Boolean): Vector3? {
        val p = if (leftHand) a else b
        return p.center?.takeIf { trackedHands && p.measuredFist && p.measuredPalm && p.closed }
    }
    /** Visual effects can follow either real glove independently of the other input. */
    internal fun reliableGrip(leftHand: Boolean): Boolean {
        val p = if (leftHand) a else b
        return headValid && p.center != null && !p.held && p.closed && !p.open && !p.onKey &&
            (p.controller || p.measuredPalm && p.measuredFist && !p.gripUncertain)
    }
    /** One measured hand is enough for a shop interaction. Never bridge a
     * tracking correction with the previous frame's punch or throw. */
    internal fun trailPalm(leftHand: Boolean): Vector3? {
        val p = if (leftHand) a else b
        return p.center?.takeIf { p.measuredPalm && !p.held && !p.reacquired &&
            (frameRegained and (if (leftHand) 1 else 2)) == 0 }
    }
    /** A high jab can hide PALM behind the knuckles. Palm.read also accepts
     * a measured wrist + knuckle centre, and GloveGrip keeps an established
     * curl for up to 80 ms. Neither fallback may buy or throw goods. */
    internal fun shopFist(leftHand: Boolean): Vector3? {
        val p = if (leftHand) a else b
        return p.center?.takeIf { !p.controller && !p.held && !p.reacquired &&
            (frameRegained and (if (leftHand) 1 else 2)) == 0 &&
            p.closed && !p.indexExtended && (p.measuredFist || p.gripUncertain) }
    }
    /** A second axis lets a player turn a held object by rolling the wrist
     * without disturbing its aim direction or twisting the headset. */
    internal fun trailRollAxis(leftHand: Boolean): Vector3? {
        val world = renderWorld ?: return null
        val p = if (leftHand) a else b
        if (p.controller) {
            val data = pads.newest?.data ?: return null
            val pose = (if (leftHand) data.left else data.right) ?: return null
            return world.convertRotationFrom(pose.rotation, null).rotateVector(Vector3.UP)
        }
        val index = p.joint(world, Index.INDEX_PROXIMAL) ?: return null
        val little = p.joint(world, Index.LITTLE_PROXIMAL) ?: return null
        return index - little
    }
    /** Render-only skeleton, with no estimated palm or glove extrapolation. */
    internal fun fingerJoint(leftHand: Boolean, joint: Index): Vector3? {
        val world = renderWorld ?: return null
        if (!headValid || !world.valid) return null
        return (if (leftHand) a else b).joint(world, joint)
    }
    /** Only the scan page requests a pinch. A single measured hand is enough,
     * without involving predicted gloves, fist classification or the other hand. */
    internal fun surveyPinch(leftHand: Boolean, down: Boolean): Pair<Vector3, Boolean>? {
        val world = renderWorld ?: return null
        if (!headValid || originChanged || !world.valid) return null
        val hand = if (leftHand) a else b
        if (hand.controller || hand.reacquired || (padMask and (if (leftHand) 1 else 2)) != 0)
            return null
        val sample = newestHands ?: return null
        if (sample.time <= inputSince || frameAt - sample.time !in -4L..79L) return null
        val raw = if (leftHand) sample.data.leftPinch else sample.data.rightPinch
        val native = raw?.takeIf { it.isReady && it.pinchValue in 0f..1f }
        val palm = hand.center?.takeUnless { hand.held }
        val index = hand.tip?.takeIf { palm != null }
        val thumb = hand.joint(world, Index.THUMB_TIP)
        // Finger occlusion can also hide the palm. The SDK's independent
        // pinch pose is still measured, unlike the cached boxing glove.
        val pose = native?.pinchPose?.position
            ?.takeIf { it.isFinite() && it != Vector3.ZERO }
            ?.let { world.convertPositionFrom(it, null) }
        return surveyGrip(head, palm, index, thumb, pose, native?.pinchValue, down)
    }
    val glovesCalibrated get() = (leftController || a.mount.ready) && (rightController || b.mount.ready)
    // A WRIST joint or a connected generic tracker is not proof of a wrist accessory.
    val wristStatus get() = when {
        leftController && rightController -> "双手柄直接定位"
        leftController -> "左柄定位 · " + if (b.hasWrist) "右腕可见" else "等待右腕"
        rightController -> "右柄定位 · " + if (a.hasWrist) "左腕可见" else "等待左腕"
        headValid && a.hasWrist && b.hasWrist -> "双腕关节可见"
        headValid && (a.hasWrist || b.hasWrist) -> "仅"+(if(a.hasWrist)"左" else "右")+"腕可见"
        else -> "等待腕部关节"
    }
    val bodyStatus get() = when {
        legsValid -> "腰腿同步"
        bodyValid -> "腰部同步"
        status==BodyTrackingStatus.LIMITED -> "身体追踪受限"
        status==BodyTrackingStatus.INVALID -> "请检查身体套件或重新校准"
        else -> if (controllers) "头显与拳套定位" else "使用头手追踪"
    }
    fun wristLabel(leftHand:Boolean):String {
        val hand=if(leftHand)a else b
        if (usesPad(leftHand)) return (if (leftHand) "左手柄" else "右手柄") + when {
            !headValid || hand.center == null || hand.held -> " · 等待追踪"
            hand.onKey || hand.indexExtended -> " · 指向"
            hand.open -> " · 张掌"
            else -> " · 握拳"
        }
        val state=when {
            !headValid || !hand.hasWrist -> "未看见"
            hand.measuredFist && hand.measuredPalm && !hand.onKey -> "已握拳"
            else -> "可见"
        }
        return (if(leftHand)"左腕" else "右腕")+"  ·  $state  /  "+if(hand.mount.ready)"已对齐" else "默认"
    }
    var aligningWrists=false
        private set
    var wristProgress=0f
        private set
    private var wristStamp=0L
    val wristHint get()=when{
        controllers -> "手柄直接定位 · 裸手时可微调"
        !aligningWrists && wristProgress>=1f -> "两只拳套已重新对齐"
        !aligningWrists -> "仅调整拳套位置，保留身高、臂展和拳速"
        trackingLost -> trackingGuide
        !a.hasWrist && !b.hasWrist -> "双手分开，露出两边手腕"
        !a.hasWrist -> "露出左手腕，别让右手挡住"
        !b.hasWrist -> "露出右手腕，别让左手挡住"
        !trackedHands -> "双手分开举到胸前，让头显看见"
        a.blocked || b.blocked -> trackingGuide
        !a.measuredFist || !b.measuredFist -> "双手握拳，收起食指"
        !a.mount.canSample || !b.mount.canSample -> "双拳分开，露出拳头上的指节"
        else -> "保持约 1 秒，等进度条填满"
    }
    fun beginWristFit(){
        if(calibrating || trialActive || controllers)return
        a.mount.begin();b.mount.begin()
        wristStamp=0L;wristProgress=0f;aligningWrists=true
    }
    fun cancelWristFit(){
        if(aligningWrists){a.mount.cancel();b.mount.cancel()}
        wristStamp=0L;wristProgress=0f;aligningWrists=false
    }
    private fun measureWrists(){
        if(!aligningWrists || !pairFresh)return
        val eligible=trackedHands && a.hasWrist && b.hasWrist && !a.onKey && !b.onKey &&
            a.measuredFist && b.measuredFist && a.mount.canSample && b.mount.canSample
        if(!eligible){wristStamp=0L;return}
        val span=pairedAt-wristStamp
        wristStamp=pairedAt
        if(span !in 1L..79L)return
        a.mount.capture();b.mount.capture()
        wristProgress=min(.999f,wristProgress+min(50L,span)*.001f)
        if(wristProgress<.999f || !a.mount.enough || !b.mount.enough)return
        val l=checkNotNull(a.mount.finish())
        val r=checkNotNull(b.mount.finish())
        profile.edit().putFloat("l_mount",l).putFloat("r_mount",r).apply()
        aligningWrists=false
        wristProgress=1f
    }
    internal fun lobbyGesture(headSpot: Vector3, bellySpot: Vector3, size: Float = 1f): LobbyGesture? {
        val world = renderWorld ?: return null
        if (!fresh || !headValid) return null
        val forward = flat(look)
        val axis = Vector3(-forward.z, 0f, forward.x)
        return lobby.observe(received, a.lobbyHand(world), b.lobbyHand(world), head, axis,
            headSpot, bellySpot, size)
    }
    val leftCharge get() = detector.leftCharge
    val rightCharge get() = detector.rightCharge
    internal val diagnosticUpdates get() = frameSides
    internal fun diagnosticHand(leftHand:Boolean):Int {
        val p=if(leftHand)a else b
        var bits=if(p.center!=null)1 else 0
        if(p.controller)bits=bits or 2
        if(p.held)bits=bits or 4
        if(p.closed)bits=bits or 8
        if(p.open)bits=bits or 16
        if(p.measuredFist)bits=bits or 32
        if(p.measuredPalm)bits=bits or 64
        if(p.curlVisible)bits=bits or 128
        if(p.blocked)bits=bits or 256
        if(frameRegained and (if(leftHand) 1 else 2) != 0)bits=bits or 512
        return bits
    }
    internal fun chargeReason(leftHand:Boolean)=if(leftHand)detector.leftChargeState else detector.rightChargeState
    internal val chargeZoneMask get()=detector.chargeZoneMask
    internal val chargeOwner get()=detector.chargeOwner
    private val evasion=EvasionTravel()
    internal val evadeProgress get()=evasion.progress
    internal val evadeCmLeft get()=evasion.remainingCm
    private val fullMask get() = (if (leftCharge >= .999f) 1 else 0) or (if (rightCharge >= .999f) 2 else 0)
    internal fun impact(fight: Fight, side: Int) = haptics.impact(fight, side)
    internal fun feedback(fight: Fight, enabled: Boolean) {
        val active = if (!enabled) 0 else
            (if (leftController && !a.held) 1 else 0) or (if (rightController && !b.held) 2 else 0)
        haptics.finish(fight, active, fullMask)
        // Fight may have entered or finished a surge on this sample. Fence
        // cached callbacks before the renderer and audio read glove state.
        syncSurge(fight.surge)
    }

    private fun syncSurge(next: BossSurge?) {
        if (activeSurge === next) return
        activeSurge = next
        reset()
    }
    val dashHand get() = detector.dashHand
    val dashProgress get() = detector.dashProgress
    internal val releaseMask get() = detector.releaseMask
    val touching get() = detector.touching
    val touchPart get() = detector.touchPart
    val touchLeft get() = detector.touchLeft
    val trained get() = fit.trained
    val trialActive get() = fit.trialActive
    val trialComplete get() = fit.trialComplete
    val trialStep get() = fit.trialStep
    val trialLeft get() = fit.trialLeft
    val trialHeavy get() = fit.trialHeavy
    val trialAction get() = fit.trialAction
    internal val trialReturning get() = trialActive && !trialReady
    internal val returnMask get() = detector.returnMask
    internal var ringLock = -1
        private set
    val trialProgress get() = if (trialComplete) 1f else trialStep / 8f
    private var trialReady = false
    private var setupRestarted = false
    private var returnPractice = Follow.NONE
    private var returnCueLeft: Boolean? = null
    private val waitingForReturn get() = returnPractice != Follow.NONE
    private var trialForward = FORWARD
    private var feedbackSeconds = 0f
    private var feedbackText = ""
    val punchHint get() = when {
        waitingForReturn -> trackingGuide
        feedbackSeconds > 0f -> feedbackText
        else -> ""
    }
    val trialHint: String get() = when {
        !trialActive -> fit.trialHint
        trackingLost -> trackingGuide
        feedbackSeconds > 0f -> feedbackText
        a.blocked || b.blocked -> trackingGuide
        (!trialReady || trialLeft) && !a.closed -> fistGuide(true)
        (!trialReady || !trialLeft) && !b.closed -> fistGuide(false)
        !trialReady -> fit.trialResetHint
        else -> fit.trialHint
    }
    var pelvis: Vector3? = null
        private set
    var pelvisRight: Vector3? = null
        private set
    var leftKnee: Vector3? = null
        private set
    var rightKnee: Vector3? = null
        private set
    internal var leftAnkle: Vector3? = null
        private set
    internal var rightAnkle: Vector3? = null
        private set
    internal var mirrorLegs=MirrorLegs.rest
        private set
    internal fun poseLegs(active:Boolean,angle:Float,dt:Float){
        mirrorLegs=if(active && headValid && bodyValid)MirrorLegs.follow(mirrorLegs,this,angle,dt)
            else MirrorLegs.rest
    }
    val bodyValid get() = pelvis != null
    val legsValid get() = bodyValid && (leftKnee != null || leftAnkle != null) &&
        (rightKnee != null || rightAnkle != null)
    val faceValid get() = expression.valid
    private val savedHeight = savedFloat("eye_m")?.coerceIn(.6f, 2.5f)
    var height = savedHeight ?: 1.55f
        private set
    var reach = savedReach() ?: .58f
        private set
    var calibrated = savedHeight != null
        private set
    private var reachCalibrated = savedReach() != null
    private var measuredFloor = false
    var roomRadius = 1.2f
    var floorY = 0f
    private var calibrating = false
    private var calibratedWithPads = 0
    private var estimated = false
    private var elapsed = 0f
    private var calibrationStamp = 0L
    private var measuredY = 0f
    private val extensions = FloatArray(256)
    private var extensionCount = 0
    private var stance: Vector3? = null
    private val bodyStance = TrackerStance()
    private var resumeHip: Vector3? = null
    private var resumeAxis: Vector3? = null
    private var crouchFactor = .103f
    private val dodgeSpace get() = (roomRadius / 1.15f).coerceIn(.65f, 1f)
    private val duckThreshold get() = height * crouchFactor * (.55f + .45f * dodgeSpace) * .80f
    private var leanFactor = .092f
    private var duckPeak = 0f
    private var leanPeak = 0f
    internal val calibrationStage: Int get() = when {
        !calibrating -> 0
        elapsed < STAND_END -> 1
        elapsed < RAISE_END -> 2
        else -> 3
    }
    internal val calibrationStep: String get() = when (calibrationStage) {
        1 -> "1 / 3 · 站位"
        2 -> "2 / 3 · 举拳"
        3 -> "3 / 3 · 臂展"
        else -> if (reachCalibrated) "校准完成" else "准备校准"
    }
    val calibrationProgress get() = when {
        calibrating -> (elapsed / CALIBRATION_END).coerceAtMost(.999f)
        reachCalibrated -> 1f
        else -> 0f
    }
    val calibrationHint: String get() = when {
        !headValid || originChanged -> trackingGuide
        !calibrating && !reachCalibrated -> "自然站立，开始校准"
        !calibrating -> if (measuredFloor && calibrated) "已记录身高和臂展" else "已记录臂展，沿用当前身高"
        calibrationStage == 1 && !measuredFloor -> "站稳平视，未识别到地面，沿用当前身高"
        calibrationStage == 1 && (head.y-floorY) !in .6f..2.5f -> "返回大厅，重新定位地面"
        calibrationStage == 1 -> "自然站立，平视前方约 1.5 秒"
        trackingLost -> trackingGuide
        calibrationStage == 2 && feedbackSeconds > 0f -> feedbackText
        else -> armCalibrationHint()
    }

    private fun fistGuide(leftHand: Boolean): String {
        val p = if (leftHand) a else b
        val side = if (leftHand) "左" else "右"
        return when {
            p.controller && p.onKey -> "松开${side}柄扳机，移开指针"
            p.controller -> if (leftHand) "松开左柄 X 键，恢复握拳" else "松开右柄 A 键，恢复握拳"
            p.indexExtended || p.onKey -> "收起${side}手食指，握紧拳头"
            !p.curlVisible -> "让头显看见${side}手指节，再握拳"
            else -> "${side}手握拳，手指收进掌心"
        }
    }

    private fun readyHeight(point: Vector3) = point.y - head.y in -.56f.. .15f

    private fun armCalibrationHint(): String {
        val l = left ?: return trackingGuide
        val r = right ?: return trackingGuide
        if (calibrationStage == 2) {
            if (!controllers && !a.measuredFist && !b.measuredFist) return "双手分开举到胸前，收起食指握拳"
            if (!a.measuredFist || a.onKey) return fistGuide(true)
            if (!b.measuredFist || b.onKey) return fistGuide(false)
            val adjustLeft = !readyHeight(l)
            if (adjustLeft || !readyHeight(r)) {
                val which = if (adjustLeft) "左拳" else "右拳"
                val point = if (adjustLeft) l else r
                return if (point.y < head.y) "将${which}举到胸前" else "将${which}放低到胸前"
            }
            return "双拳分开，保持在胸前"
        }
        // Only the farther fist measures reach. The other side must stay visible.
        val facing = flat(look)
        val ld = Vector3.dot(l - head, facing)
        val rd = Vector3.dot(r - head, facing)
        val extension = max(ld, rd)
        if (extension < REACH_MIN) return "任一拳向前伸，另一手留在胸前"
        val leftFarther = ld >= rd
        val p = if (leftFarther) a else b
        val which = if (leftFarther) "左拳" else "右拳"
        if (!p.measuredFist || p.onKey) return fistGuide(leftFarther)
        if (extension > REACH_MAX) return "${which}稍微收近，手臂不用伸直"
        return "${which}保持前伸，另一手留在视野内"
    }

    private fun granted(permission: String) =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    fun start() {
        if (hmd == null) runCatching {
            hmd = HMDTrackingProvider().also { it.start() }
        }.onFailure { Log.w("NaiMotion", "HMD not ready", it) }
        // A controller is independent of camera-based hand tracking permission.
        pads.start()
        handAllowed = granted(HAND)
        if (handAllowed) {
            if (hands == null) runCatching {
                hands = HandTrackingProvider().also {
                    it.start()
                    runCatching { it.addListener(handStream.listener) }
                        .onFailure { error -> Log.w("NaiMotion", "Polling hand poses", error) }
                }
            }.onFailure { Log.w("NaiMotion", "Hands unavailable", it) }
        } else if (hands != null) {
            stopHands()
            hands = null
            loseHands()
        }
        if (granted(EYE)) {
            if (eyes == null) runCatching {
                eyes = EyeTrackingProvider().also { it.start() }
            }.onFailure { Log.w("NaiMotion", "Using head aiming", it) }
        } else {
            runCatching { eyes?.stop() }
            eyes = null
            usingEyes = false
        }
        if (!bodyStarted) startBody(false)
    }

    private fun startBody(calibrate: Boolean) {
        runCatching {
            BodyTrackingProvider.addTrackingStateListener(bodyListener)
            bodyStarted = true
            BodyTrackingProvider.start(BodyTrackingStartInfo.Builder().apply {
                needCalibration = calibrate
            }.build())
        }.onFailure {
            stopBody()
            Log.i("NaiMotion", "Body trackers unavailable, using head and hands")
        }
    }

    /** Explicit accessory action only. Starting the game does not summon a system calibration overlay. */
    fun requestBodyCalibration() {
        stopBody()
        startBody(true)
    }

    private fun stopBody() {
        if (bodyStarted) {
            runCatching { BodyTrackingProvider.removeTrackingStateListener(bodyListener) }
            runCatching { BodyTrackingProvider.stop() }
        }
        bodyStarted = false
        status = BodyTrackingStatus.NONE
        bodyStamp = 0L
        clearBody()
    }

    private fun stopHands() {
        runCatching { hands?.removeListener(handStream.listener) }
        runCatching { hands?.stop() }
        handStream = HandStream()
        lastHands = null
    }

    fun stop() {
        cancelWristFit()
        mirrorFace.stop()
        runCatching { hmd?.stop() }
        stopHands()
        pads.stop()
        runCatching { eyes?.stop() }
        stopBody()
        hmd = null
        hands = null
        eyes = null
        usingEyes = false
        eyeStamp = 0L
        headValid = false
        originChanged = false
        measuredFloor = false
        lastHmd = null
        guidePadMask = 0
        reliableHeadAt = 0L
        dodgeHead = null
        dodgeStamp = 0L
        loseHands()
        reset()
    }

    private fun clearStance() {
        evasion.clear()
        stance = null
        resumeHip = null
        resumeAxis = null
        bodyStance.reset()
    }

    /** Establish the reference before the player responds to the paused attack.
     * No punch samples, charge or reaction timers advance during preparation. */
    fun primeResumeStance(target: Vector3? = null) {
        if (!headValid || originChanged || calibrating) return
        // Ignore a pre-menu pose or the cached pose held through a tracking spike.
        val current = dodgeHead?.takeIf { dodgeStamp == hmdReceived && dodgeStamp >= inputSince }
        val home = stance ?: current?.also { stance = it } ?: return
        val lateral = resumeAxis ?: run {
            val forward = flat(if (target != null && target.isFinite()) target - home else look)
            Vector3(-forward.z, 0f, forward.x).also { resumeAxis = it }
        }
        if (activeSurge?.kind == TrailBoss.RIFT && current != null)
            riftInput.prime(current, look, lateral, dodgeStamp, frameAt, duckThreshold)
        val hip = pelvis ?: return
        // TrackerStance needs consecutive live samples to settle. Once the
        // player has leaned or ducked, keep observing without learning that pose.
        val initialHip = resumeHip
        val neutral = current != null && Vector3.distance(current, home) <= .04f &&
            (initialHip == null || Vector3.distance(initialHip, hip) <= .04f)
        if (neutral && initialHip == null) resumeHip = hip
        bodyStance.observe(bodyReceived, hip, leftKnee, rightKnee, leftAnkle, rightAnkle, lateral, neutral)
    }

    fun reset(keepStance: Boolean = false) {
        detector.clear()
        orbitInput.clear()
        ringLock = -1
        // Keep the current pose for navigation, discard pre-transition input edges.
        // This also fences callbacks still pending in the controller queue.
        inputSince = SystemClock.elapsedRealtime()
        riftInput.reset(keepStance && headValid && !originChanged && !calibrating &&
            activeSurge?.kind == TrailBoss.RIFT, inputSince)
        intermediate.clear()
        frameSides = 0
        frameRegained = 0
        pairSides = 0
        pairedAt = 0L
        pairStamp = 0L
        trackedStep = 0f
        fresh = false
        a.stopForecast()
        b.stopForecast()
        haptics.reset()
        lobby.reset()
        trialReady = false
        returnPractice = Follow.NONE
        returnCueLeft = null
        feedbackSeconds = 0f
        if (!keepStance) clearStance()
        leanPeak = 0f
        duckPeak = 0f
    }

    fun cancelCalibration() {
        if (!calibrating) return
        a.mount.cancel()
        b.mount.cancel()
        calibrating = false
        elapsed = 0f
        calibrationStamp = 0L
        extensionCount = 0
        reset()
    }

    fun acceptFloor(y:Float,measured:Boolean) {
        floorY=y
        measuredFloor=measured && headValid && head.y-y in .6f..2.5f
        // Use the current eye-to-floor distance as a session default. Never
        // overwrite an explicit height or either hand's learned punch profile.
        if(measuredFloor && !calibrated)height=head.y-y
    }

    fun beginCalibration() {
        cancelWristFit()
        fit.cancel()
        setupRestarted = false
        a.mount.begin()
        b.mount.begin()
        calibratedWithPads = 0
        elapsed = 0f
        calibrationStamp = 0L
        measuredY = 0f
        extensionCount = 0
        calibrating = true
        reset()
    }

    private fun advanceCalibration() {
        if (!calibrating || !headValid) return
        // Count only consecutive measurements, not repeated render frames or tracking gaps.
        val standing = elapsed < STAND_END
        if (!standing && !pairFresh) return
        if (!standing) showSetupRestart()
        val stamp = if (standing) hmdReceived else pairedAt
        val now = SystemClock.elapsedRealtime()
        if (now - hmdReceived >= 80L || now - stamp >= 80L ||
            !standing && (!both || a.held || b.held)) {
            calibrationStamp = 0L
            return
        }
        val gap = stamp - calibrationStamp
        calibrationStamp = stamp
        if (gap !in 1L..79L) return
        val dt = min(gap, 50L) * .001f
        if (!standing) calibratedWithPads = calibratedWithPads or padMask
        when {
            standing && measuredFloor -> {
                val grounded = head.y-floorY
                if (grounded !in .6f..2.5f) return
                measuredY += (grounded - measuredY) * dt / max(.001f, elapsed + dt)
            }
            standing -> Unit // A virtual floor is derived from the old height.
            elapsed < RAISE_END -> {
                if (!a.measuredFist || !b.measuredFist || !readyHeight(checkNotNull(left)) ||
                    !readyHeight(checkNotNull(right))) return
                if (a.onKey || b.onKey) return
                a.mount.capture()
                b.mount.capture()
            }
            else -> {
                val facing = flat(look)
                val l = Vector3.dot(checkNotNull(left) - head, facing)
                val r = Vector3.dot(checkNotNull(right) - head, facing)
                val extended = if (l >= r) a else b
                if (!extended.measuredFist || extended.onKey) return
                val extension = max(l, r)
                if (extension !in REACH_MIN..REACH_MAX) return
                extended.mount.capture()
                extensions[extensionCount++ % extensions.size] = extension
            }
        }
        elapsed += dt
        if (elapsed >= CALIBRATION_END && extensionCount >= 24) {
            // The 85th percentile keeps the comfortable extension, rejecting isolated jumps.
            val n = min(extensionCount, extensions.size)
            extensions.sort(0, n)
            reach = extensions[((n - 1) * .85f).toInt()].coerceIn(.35f, .85f)
            val edit = profile.edit().putFloat(key("reach_m"), reach)
            // Only a complete bare-hand fit can replace existing wrist offsets.
            fun saveMount(name: String, mount: GloveMount) {
                if (calibratedWithPads != 0) { mount.cancel(); return }
                edit.remove(name)
                mount.finish()?.let { edit.putFloat(name, it) }
            }
            saveMount("l_mount", a.mount)
            saveMount("r_mount", b.mount)
            if (measuredFloor) {
                height = measuredY.coerceIn(.6f, 2.5f)
                edit.putFloat("eye_m", height)
                calibrated = true
            }
            fit.load()
            edit.putBoolean(key("trial_trained"), false)
                .remove(key("l_speed")).remove(key("l_stroke")).remove(key("r_speed")).remove(key("r_stroke")).apply()
            calibrating = false
            reachCalibrated = true
            crouchFactor = .103f
            leanFactor = .092f
            reset()
        }
    }

    fun beginTrial() {
        reset()
        setupRestarted = false
        fit.begin()
    }

    fun cancelTrial() {
        reset()
        fit.cancel()
    }

    fun skipTrial() {
        reset()
        fit.skip()
    }

    private fun reportHint(message: String) {
        if (message.isNotEmpty()) {
            feedbackText = message
            feedbackSeconds = .75f
        }
    }

    // A radio dropout can briefly switch masks before both sides are visible.
    // Wait for the real pair so the explanation is not hidden by a loss hint.
    private fun showSetupRestart() {
        if (!setupRestarted || trackingLost) return
        setupRestarted = false
        reportHint(if (trialActive) "$inputLabel · 从第 1 拳重新试拳" else "$inputLabel · 重新举拳校准")
    }

    private class HandPair(val left: Observed?, val right: Observed?, val dt: Float, val stamp: Long)
    private class Observed(val center: Vector3, val closed: Boolean, val open: Boolean, val held: Boolean,
                           val repeated: Boolean, val onKey: Boolean, val reacquired: Boolean)
    private fun Palm.snapshot() = center?.let {
        Observed(it, closed, open, held || gripUncertain, repeated, blocked, reacquired)
    }

    private fun project(center: Vector3, closed: Boolean, open: Boolean, held: Boolean,
                        forward: Vector3, axis: Vector3, repeated: Boolean = false, onKey: Boolean = false,
                        reacquired: Boolean = false): HandPoint {
        val d = center - head
        return HandPoint(Vector3.dot(d, axis), d.y, Vector3.dot(d, forward), closed, open, held,
            worldPosition = center, worldForward = forward, repeated = repeated, overKey = onKey,
            reacquired = reacquired)
    }

    private fun Palm.toPoint(forward: Vector3, axis: Vector3) =
        center?.let { project(it, closed, open, held || gripUncertain, forward, axis, repeated, blocked, reacquired) }

    private fun Observed.point(forward: Vector3, axis: Vector3) =
        project(center, closed, open, held, forward, axis, repeated, onKey, reacquired)

    private fun advanceTrial() {
        if (!trialActive) return
        if (!both) {
            reset()
            return
        }
        showSetupRestart()
        // Pin the forward axis for a sample. Looking sideways cannot create a fast punch.
        if (!trialReady) trialForward = flat(look)
        val axis = Vector3(-trialForward.z, 0f, trialForward.x)
        val progress = trialStep
        val dt = step / (intermediate.size + 1)
        val goal = PunchTarget(-.25f, reach + .32f, 1f)
        fun read(l: HandPoint?, r: HandPoint?, interval: Float) {
            if (progress != trialStep || l == null || r == null) return
            if (!trialReady) {
                if (!fresh || l.held || r.held || !l.closed || !r.closed || max(l.z, r.z) > reach * .64f) return
                trialReady = true
            }
            detector.step(dt, l, r, goal, reach = reach, fresh = fresh, sampleInterval = interval)
            reportHint(detector.feedback)
        }
        for (sample in intermediate)
            read(sample.left?.point(trialForward, axis), sample.right?.point(trialForward, axis), sample.dt)
        intermediate.clear()
        read(a.toPoint(trialForward, axis), b.toPoint(trialForward, axis), handInterval)
        if (progress == trialStep) return
        reset()
        if (trialComplete) {
            // Persist only the four scalars and only after a full eight-stroke trial.
            val leftGate = fit.baseline(true)
            val rightGate = fit.baseline(false)
            profile.edit().putBoolean(key("trial_trained"), trained)
                .putFloat(key("l_speed"), leftGate.speed).putFloat(key("l_stroke"), leftGate.stroke)
                .putFloat(key("r_speed"), rightGate.speed).putFloat(key("r_stroke"), rightGate.stroke).apply()
        }
    }

    /** Call once per visible scene frame, after the world entity has been attached. */
    fun sample(world: Entity, dt: Float, overKey: (Vector3) -> Boolean = { false },
               mirror:Boolean=false, controllerTouch:Boolean=false,
               rayOverKey: ((Vector3, Vector3) -> Boolean)? = null) {
        ringLock = -1
        step = if (dt.isFinite()) dt.coerceIn(0f, .2f) else 0f
        feedbackSeconds = (feedbackSeconds - step).coerceAtLeast(0f)
        fresh = false
        frameSides = 0
        frameRegained = 0
        pairedAt = 0L
        trackedStep = 0f
        val wasTracked = headValid
        originChanged = false
        headValid = false
        usingEyes = false
        val now = SystemClock.elapsedRealtime()
        renderWorld = world
        renderTime = 0L
        lateHands = null
        latePads = null
        intermediate.clear()
        if (world.valid) runCatching {
            val source = hmd ?: return@runCatching
            if (source.state != DataProvider.State.STARTED) return@runCatching
            val frame = source.latestData ?: return@runCatching
            if (lastHmd !== frame) {
                lastHmd = frame
                hmdReceived = now
            }
            if (now - hmdReceived > 250L) return@runCatching
            val data = frame.hmdPose
            val pos = world.convertPositionFrom(data.position, null)
            val rotation = world.convertRotationFrom(data.rotation, null)
            val dir = rotation.rotateVector(FORWARD)
            if (!pos.isFinite() || pos.length() > 500f || pos == Vector3.ZERO || dir.length() !in .8f..1.2f)
                return@runCatching
            // Catch a coordinate reset at the end of a brief dropout without
            // treating a walk during a long interruption as a recenter.
            val recent=reliableHeadAt!=0L && now-reliableHeadAt in 0L..450L
            val travel = Vector3.distance(pos, head)
            originChanged = (wasTracked || recent) && travel > 1.1f
            // A stale frame or one implausible tracking jump cannot dodge an
            // attack. Normal head motion is used immediately, even without trackers.
            val gap = hmdReceived - reliableHeadAt
            if (!recent || originChanged) clearStance()
            if (recent && gap in 1L..79L && travel <= .033f + .0055f * gap) {
                dodgeHead = pos
                dodgeStamp = hmdReceived
            } else if (!wasTracked || now - dodgeStamp >= 80L) {
                // Discard stale movement evidence, not the player's neutral
                // reference. A brief same-origin dropout can occur mid-dodge.
                dodgeHead = null
            }
            reliableHeadAt=hmdReceived
            headValid = true
            head = pos
            look = dir.normalize()
            headRight = rotation.rotateVector(RIGHT)
            headUp = rotation.rotateVector(Vector3.UP)
            roll = asin(headRight.y.coerceIn(-1f, 1f))
            if (!calibrated && !calibrating && !estimated && head.y in .6f..2.5f) {
                height = head.y
                estimated = true
            }
        }
        gaze = look
        eye = head
        if (!headValid || originChanged) {
            val sameOrigin = !originChanged && reliableHeadAt != 0L && now - reliableHeadAt in 0L..450L
            dodgeHead = null
            dodgeStamp = 0L
            if (originChanged) cancelWristFit()
            wristStamp=0L
            if (originChanged) measuredFloor = false
            calibrationStamp = 0L
            loseHands()
            clearBody(keepStance = sameOrigin)
            reset(keepStance = sameOrigin)
            return
        }
        runCatching { updateHands(world, SystemClock.elapsedRealtime(), overKey, controllerTouch, rayOverKey) }
            .onFailure { loseHands() }
        runCatching { updateEye(world, now) }
        runCatching { updateBody(world, now, mirror) }.onFailure { clearBody() }
        advanceCalibration()
        measureWrists()
        advanceTrial()
    }

    private fun loseHands() {
        if (received != 0L) detector.clear()
        orbitInput.clear()
        haptics.reset()
        if (calibrating && elapsed >= STAND_END) calibrationStamp = 0L
        handStream.queue.clear()
        handBatch.clear()
        intermediate.clear()
        pads.reset()
        leftCapture.update(null, null)
        rightCapture.update(null, null)
        padMask = 0
        newestHands = null
        frameSides = 0
        frameRegained = 0
        pairSides = 0
        pairedAt = 0L
        lateHands = null
        latePads = null
        renderWorld = null
        received = 0L
        handStamp = 0L
        padStamp = 0L
        pairStamp = 0L
        trackedStep = 0f
        handInterval = 0f
        a.clear()
        b.clear()
        fresh = false
    }

    private fun switchSources(mask: Int) {
        // A controller and a palm have different physical origins. Never bridge
        // either across a stroke, charge, trial, pointing dwell or glove forecast.
        val changed = mask xor padMask
        padMask = mask
        detector.clear()
        orbitInput.clear()
        haptics.reset()
        lobby.reset()
        if (aligningWrists) cancelWristFit()
        if (calibrating && elapsed > STAND_END || trialActive && trialStep > 0) setupRestarted = true
        if (calibrating) {
            // Standing height belongs to the wearer. Arm extension and
            // knuckle samples must start again with a single consistent rig.
            elapsed = min(elapsed, STAND_END)
            calibrationStamp = 0L
            extensionCount = 0
            extensions.fill(0f)
            calibratedWithPads = 0
            a.mount.begin()
            b.mount.begin()
        }
        val trial = trialActive
        if (fitMask != mask) {
            fitMask = mask
            loadFit()
            val saved = savedReach()
            reach = saved ?: .58f
            reachCalibrated = saved != null
        }
        if (trial) fit.begin()
        feedbackSeconds = 0f
        trialReady = false
        pairSides = 0
        pairStamp = 0L
        received = 0L
        handStamp = 0L
        padStamp = 0L
        handInterval = 0f
        // The unchanged hand may not have a sample in this tick. Keep its
        // measured pose until its own expiry, never replay it as a new stroke.
        if (changed and 1 != 0) a.clear() else a.stopForecast()
        if (changed and 2 != 0) b.clear() else b.stopForecast()
    }

    private fun updateHands(world: Entity, now: Long, overKey: (Vector3) -> Boolean, touch: Boolean,
                            rayOverKey: ((Vector3, Vector3) -> Boolean)?) {
        frameAt = now
        handBatch.clear()
        val source = hands
        // One provider losing permission or support must not take down the other.
        runCatching {
            if (source != null && source.state == DataProvider.State.STARTED) {
                handStream.queue.drain(handBatch, source.latestData, now)
            } else newestHands = null
        }.onFailure { handBatch.clear(); newestHands = null }
        // Clearing the queue on tracking loss also clears its identity filter. Do not
        // turn the last cached SDK frame into a fresh pose after reacquisition.
        val stale = handBatch.indexOfFirst { it.data === lastHands }
        if (stale >= 0) handBatch.removeAt(stale)
        handBatch.lastOrNull()?.let {
            lastHands = it.data
            newestHands = it
        }
        val hand = newestHands?.takeIf { now - it.time < 80L }
        val mask = runCatching { pads.poll(world, head, hand?.data, now) }.getOrElse { pads.reset(); 0 }
        val leftKey = leftCapture.update(pads.ray(true), rayOverKey)
        val rightKey = rightCapture.update(pads.ray(false), rayOverKey)
        if (a.controller) a.onKey = leftKey
        if (b.controller) b.onKey = rightKey
        val switched = mask != padMask || mask != fitMask
        if (switched) switchSources(mask)
        val handCount = if (mask == 3) 0 else handBatch.size
        val padCount = if (mask == 0) 0 else pads.batch.size
        // Reconstruct bursts per provider before merging. A hand-only update is
        // not a missing controller sample. It must leave that arm's clock intact.
        if (handCount > 0) handStamp = distribute(handBatch, handTimes, handStamp)
        if (padCount > 0) padStamp = distribute(pads.batch, padTimes, padStamp)
        var hi = if (switched && handCount > 0) handCount - 1 else 0
        var pi = if (switched && padCount > 0) padCount - 1 else 0
        // Spreading a callback cluster must never move a menu gesture or a
        // pre-pause punch to the live side of the input fence.
        while (hi < handCount && (handBatch[hi].time <= inputSince || handTimes[hi] <= inputSince)) hi++
        while (pi < padCount && (pads.batch[pi].time <= inputSince || padTimes[pi] <= inputSince)) pi++
        if (hi == handCount && pi == padCount) {
            a.expire(now)
            b.expire(now)
            if (a.center == null || b.center == null) {
                pairSides = 0
                pairStamp = 0L
            }
            return
        }
        fun read(palm: Palm, leftHand: Boolean, hand: HandTrackingData?, pad: ControllerTrackingData?,
                 stamp: Long) {
            val controlled = mask and (if (leftHand) 1 else 2) != 0
            palm.reacquired = false
            if (if (controlled) pad == null else hand == null) {
                palm.expire(stamp)
                palm.repeated = true
                return
            }
            palm.repeated = false
            if (!controlled) {
                palm.read(if (leftHand) hand?.left else hand?.right, world, head, stamp)
                val pointer = if (leftHand) leftPointer else rightPointer
                palm.onKey = pointer?.let(overKey) == true
                return
            }
            val pose = if (leftHand) pad?.left else pad?.right
            val point = pads.position(pose, world, head)
            val hit = if (leftHand) leftKey else rightKey
            val tip = if (touch && !hit && point != null && pose != null && pads.pointing(leftHand))
                point + world.convertRotationFrom(pose.rotation, null).rotateVector(Vector3.BACK) * .115f else null
            palm.readController(point, tip, pads.opened(leftHand), stamp, hit)
        }
        fun nearest(times: LongArray, index: Int, count: Int, other: Long): Boolean {
            val difference = abs(times[index] - other)
            return difference <= 2L && (index == 0 || abs(times[index - 1] - other) >= difference) &&
                (index + 1 == count || abs(times[index + 1] - other) >= difference)
        }
        while (hi < handCount || pi < padCount) {
            val h = if (hi < handCount) handTimes[hi] else Long.MAX_VALUE
            val p = if (pi < padCount) padTimes[pi] else Long.MAX_VALUE
            // Group only mutually nearest simultaneous measurements. This
            // preserves a genuine double punch and keeps distinct jabs separate.
            val together = hi < handCount && pi < padCount &&
                nearest(handTimes, hi, handCount, p) && nearest(padTimes, pi, padCount, h)
            val bare = if (h <= p || together) handBatch[hi++].data else null
            val pad = if (p <= h || together) pads.batch[pi++] else null
            val stamp = max(received, if (together) max(h, p) else min(h, p))
            val span = stamp - received
            if (received != 0L && span >= 80L) {
                detector.clear()
                orbitInput.clear()
                haptics.reset()
                trialReady = false
                pairStamp = 0L
                pairSides = 0
                pairedAt = 0L
                trackedStep = 0f
                frameSides = 0
                frameRegained = 0
                intermediate.clear()
            }
            handInterval = when {
                span in 1L..79L -> span * .001f
                span == 0L -> .001f
                else -> min(step / (handCount + padCount), .018f)
            }
            received = stamp
            if (pad != null) pads.selectActions(min(p, pad.time))
            read(a, true, bare, pad?.data, stamp)
            read(b, false, bare, pad?.data, stamp)
            val changed = (if (!a.repeated) 1 else 0) or (if (!b.repeated) 2 else 0)
            // A visible wrist and knuckles can still measure reach with the
            // palm occluded. A story touch requires both actual palm centres.
            val present = (if (a.center != null && !a.held) 1 else 0) or
                (if (b.center != null && !b.held) 2 else 0)
            val seen = changed and present
            guidePadMask = (guidePadMask and seen.inv()) or (padMask and seen)
            frameSides = frameSides or changed
            // Count a reset even if a later sample in this frame was clean,
            // and never recount the same reset on a frame with no samples.
            if (a.reacquired) frameRegained = frameRegained or 1
            if (b.reacquired) frameRegained = frameRegained or 2
            pairSides = (pairSides or changed) and present
            val paired = pairSides == 3
            if (present != 3) pairedAt = 0L
            if (paired) { pairSides = 0; pairedAt = stamp }
            if (present != 3 || !a.measuredPalm || !b.measuredPalm) {
                pairStamp = 0L
                trackedStep = 0f
            } else if (paired) {
                val dt = stamp - pairStamp
                if (pairStamp != 0L && dt in 1L..79L) trackedStep = (trackedStep + dt * .001f).coerceAtMost(.079f)
                else if (dt >= 80L) trackedStep = 0f
                pairStamp = stamp
            }
            if (hi < handCount || pi < padCount)
                intermediate.add(HandPair(a.snapshot(), b.snapshot(), handInterval, stamp))
        }
        handBatch.clear()
        fresh = true
    }

    /** Some firmware releases report a cluster of poses in the same millisecond.
     * Share only the elapsed time observed since the last render-side sample. */
    private fun distribute(batch: List<GloveSamples.Sample<*>>, output: LongArray, previous: Long): Long {
        val count = batch.size
        val elapsed = batch.last().time - previous
        val clustered = count > 1 && previous != 0L && elapsed in count.toLong()..79L &&
            (batch.first().time - previous < 5L ||
                (1 until count).any { batch[it].time - batch[it - 1].time < 5L })
        for (i in batch.indices)
            output[i] = if (clustered) previous + elapsed * (i + 1) / count else max(previous, batch[i].time)
        return output[count - 1]
    }

    private fun updateEye(world: Entity, now: Long) {
        val source = eyes ?: return
        if (source.state != DataProvider.State.STARTED ||
            source.supportState != DataProvider.SupportState.SUPPORTED) return
        val data = source.latestData ?: return
        if (data.timestamp <= 0L) return
        if (eyeStamp != data.timestamp) {
            eyeStamp = data.timestamp
            eyeReceived = now
        }
        if (now - eyeReceived > 180L || (eyeStamp in 1_000_000_000_000L..9_999_999_999_999L &&
                System.currentTimeMillis() - eyeStamp !in -100L..180L)) return
        val pose = data.eyePose
        if (pose.rotation.length() !in .85f..1.15f) return
        val origin = world.convertPositionFrom(pose.position, null)
        val dir = world.convertRotationFrom(pose.rotation, null).rotateVector(FORWARD)
        if (Vector3.distance(origin, head) !in 0f.. .30f || dir.length() !in .8f..1.2f) return
        val unit = dir.normalize()
        if (Vector3.dot(unit, look) < .15f) return
        usingEyes = true
        eye = origin
        gaze = unit
    }

    private fun clearBody(keepStance: Boolean = false) {
        pelvis = null
        pelvisRight = null
        leftKnee = null
        rightKnee = null
        leftAnkle = null
        rightAnkle = null
        mirrorLegs = MirrorLegs.rest
        if (!keepStance) {
            resumeHip = null
            bodyStance.reset()
        }
    }

    private fun updateBody(world: Entity, now: Long, mirror:Boolean) {
        if (!bodyStarted || status != BodyTrackingStatus.VALID ||
            BodyTrackingProvider.state != DataProvider.State.STARTED) return clearBody()
        val data = BodyTrackingProvider.latestData
        val lifetime = if (mirror) 150L else 110L
        if (data.timestamp <= 0L || data.timestamp in 1_000_000_000_000L..9_999_999_999_999L &&
            System.currentTimeMillis() - data.timestamp !in -100L..lifetime) return clearBody()
        if (data.timestamp == bodyStamp) {
            if (now - bodyReceived > lifetime) clearBody()
            return
        }
        if (data.timestamp < bodyStamp || now - bodyReceived > lifetime) {
            resumeHip = null
            bodyStance.reset()
        }
        bodyStamp = data.timestamp
        bodyReceived = now
        fun point(index: BodyJoint.Index): Vector3? {
            val joint = data.bodyPose.bodyJoints.firstOrNull { it.index == index } ?: return null
            if (joint.position == Vector3.ZERO || !joint.position.isFinite()) return null
            val p = world.convertPositionFrom(joint.position, null)
            return p.takeIf { Vector3.distance(head, it) in .10f..2.4f }
        }
        val hipPoint = point(BodyJoint.Index.PELVIS) ?: return clearBody()
        val offset = head - hipPoint
        if (offset.y !in .18f..1.24f || offset.x * offset.x + offset.z * offset.z > .8f * .8f)
            return clearBody()
        pelvis = hipPoint
        val l = point(BodyJoint.Index.LEFT_HIP)
        val r = point(BodyJoint.Index.RIGHT_HIP)
        pelvisRight = if (l != null && r != null && Vector3.distance(l, r) in .075f.. .52f)
            (r - l).normalize() else null
        val scale = (height / 1.55f).coerceIn(.68f, 1.25f)
        fun segment(index: BodyJoint.Index, from: Vector3?) = point(index)?.takeIf {
            // Keep a valid ankle for the mirror even if its knee is occluded.
            if (from == null) Vector3.distance(hipPoint, it) / scale in .14f..1.46f
            else Vector3.distance(from, it) / scale in .14f.. .79f
        }
        leftKnee = segment(BodyJoint.Index.LEFT_KNEE, hipPoint)
        rightKnee = segment(BodyJoint.Index.RIGHT_KNEE, hipPoint)
        leftAnkle = segment(BodyJoint.Index.LEFT_ANKLE, leftKnee)
        rightAnkle = segment(BodyJoint.Index.RIGHT_ANKLE, rightKnee)
    }

    private fun flat(ray: Vector3): Vector3 {
        val len = sqrt(ray.x * ray.x + ray.z * ray.z)
        return if (len > .01f) Vector3(ray.x / len, 0f, ray.z / len) else FORWARD
    }

    /** Preserve a measured release and re-raise inside one render tick.
     * Re-reading a cached pose must not renew either guard's lifetime. */
    private fun orbitControls(forward: Vector3, axis: Vector3, left: HandPoint?, right: HandPoint?): Controls {
        val guards = if (fresh) ArrayList<Controls.GuardSample>(intermediate.size + 1) else null
        fun remember(stamp: Long, pose: Controls) {
            if (guards == null) return
            val offset = (step - (frameAt - stamp) * .001f).coerceIn(0f, step)
            guards.add(Controls.GuardSample(offset, pose))
        }
        for (sample in intermediate) {
            val pose = orbitInput.sample(sample.left?.point(forward, axis), sample.right?.point(forward, axis),
                reach, sample.stamp, sample.stamp, fresh)
            remember(sample.stamp, pose)
        }
        val input = orbitInput.sample(left, right, reach, received, frameAt, fresh)
        intermediate.clear()
        fresh = false
        if (guards == null || !input.tracked) return input
        remember(received, input)
        return input.copy(guards = guards)
    }

    /**
     * Call after sample(). Target is the actual frog's chest in world-local metres.
     * Yaw is measured towards that chest; looking down to aim must not change a glove's height.
     */
    fun controls(
        fight: Fight, target: Vector3, scale: Float = 1f,
        surface: ((Part) -> Vector3)? = null, allowCharge: Boolean = true, movingMark: Vector3? = null
    ): Controls {
        ringLock = -1
        val surge = fight.surge
        syncSurge(surge)
        if (controllers) haptics.begin(fight, fullMask) else haptics.reset()
        if (trialActive) return Controls(tracked = both)
        if (!headValid || calibrating) {
            // sample() already invalidates the stance for recentering or a long gap.
            reset(keepStance = !calibrating && !originChanged)
            returnPractice = fight.follow
            returnCueLeft = if (returnPractice == Follow.SEQUENCE) fight.nextLeft else null
            return Controls(tracked = false)
        }
        if (surge != null && (surge.depleted || surge.settling)) {
            // After the lethal or last answer, hands may drop while the cast
            // finishes. A lost head pose or a recenter still pauses playback.
            intermediate.clear()
            fresh = false
            return Controls(tracked = !originChanged)
        }
        val delta = target - head
        val forward = flat(delta)
        val axis = Vector3(-forward.z, 0f, forward.x)
        if (surge?.kind == TrailBoss.RIFT) {
            // No glove, eye or body tracker is needed for this movement.
            intermediate.clear()
            fresh = false
            return riftInput.sample(dodgeHead, look, axis, dodgeStamp, frameAt, duckThreshold)
        }
        if (surge?.kind == TrailBoss.ORBIT) {
            // Keep the per-glove sample clocks warm so a valid guard at the
            // transition doesn't need to wait for another provider update.
            val measured = orbitControls(forward, axis, a.toPoint(forward, axis), b.toPoint(forward, axis))
            return measured.forOrbit(fight, headValid && !originChanged)
        }
        val size = scale.coerceIn(.4f, 1.8f)
        val practice = if (surge == null) fight.follow else Follow.NONE
        val cueLeft = if (practice == Follow.SEQUENCE) fight.nextLeft else null
        val arcCue = if (cueLeft != null) fight.nextPunch?.takeIf { it == Punch.HOOK || it == Punch.UPPER } else null
        var arcRestart = false
        val preparing = practice != Follow.NONE && !fight.followReady && fight.followLeft > 0f
        val leftPose = a.toPoint(forward, axis)
        val rightPose = b.toPoint(forward, axis)
        if (practice != Follow.NONE) {
            val enough = practice.hasInput(leftPose, rightPose, cueLeft)
            returnCueLeft = cueLeft
            if (!enough) returnPractice = practice
            if (waitingForReturn && practice.returned(leftPose, rightPose, reach, frameSides, pairFresh, cueLeft, arcCue)) {
                returnPractice = Follow.NONE
                detector.clear()
                // All samples in this batch are newer than the last missing
                // frame. Do not discard an entire swing between render ticks.
                arcRestart = arcCue != null
                if (!arcRestart) intermediate.clear()
            }
            // Only the sequence needs a fresh neutral pose for its first jab.
            // Ring / mark launches must wait for an actual target.
            if (waitingForReturn || preparing && practice != Follow.SEQUENCE) {
                detector.clear()
                return Controls(tracked = enough && !waitingForReturn)
            }
        } else {
            returnPractice = Follow.NONE
            returnCueLeft = null
        }
        val ring = fight.ring
        val form = fight.foe
        val airborne = fight.phase == Phase.BARRAGE
        val chestDepth = Vector3.dot(delta, forward)
        val extra = if (airborne || fight.flight > 0f) 0f else RingReach.offset(chestDepth, reach, form, size)
        // Undo only the depth added for presentation. Lateral aim, height and
        // all measured velocities remain in the unscaled player coordinate frame.
        fun depth(z: Float) = GloveReach.measuredDepth(z, reach, extra)
        val skin = if (surge?.kind == TrailBoss.ECHO) null else surface?.let { position ->
            Array(Part.entries.size) { n ->
                val world = position(Part.entries[n])
                val point = world - head
                HandPoint(Vector3.dot(point, axis), point.y, depth(Vector3.dot(point, forward)),
                    worldPosition = world)
            }
        }
        if (surge?.kind == TrailBoss.ECHO) {
            val dt = step / (intermediate.size + 1)
            // Account for the callback's real place in this frame, including
            // a hit just before the wind-up ends or just before the last beat.
            fun measured(l: HandPoint?, r: HandPoint?, interval: Float, stamp: Long): Controls {
                val c = detector.echo(dt, l, r, reach, fresh, interval)
                if (c.strikes.isEmpty() || stamp >= frameAt) return c
                val age = ((frameAt - stamp) * .001f).coerceAtMost(min(step, .079f))
                return c.copy(strikes = c.strikes.map { it.copy(contactDelay = age) })
            }
            var prior: Controls? = null
            for (sample in intermediate) {
                prior = measured(sample.left?.point(forward, axis), sample.right?.point(forward, axis),
                    sample.dt, sample.stamp).afterSample(prior)
            }
            intermediate.clear()
            val input = measured(leftPose, rightPose, handInterval, received)
            fresh = false
            return input.afterSample(prior)
        }
        fun spot(part: Part) = skin?.get(part.ordinal) ?: HandPoint(
            part.xFor(form) * size, delta.y + part.yFor(form) * size,
            depth(chestDepth - part.zFor(form) * size)
        )
        val moving = if (practice != Follow.TARGET || ring == null) null
        else if (movingMark != null && movingMark.isFinite()) {
            val point = movingMark - head
            HandPoint(Vector3.dot(point, axis), point.y, depth(Vector3.dot(point, forward)), worldPosition = movingMark)
        } else {
            val first = spot(fight.targetFrom)
            val last = spot(fight.targetTo)
            val t = fight.targetT.coerceIn(0f, 1f)
            HandPoint(first.x + (last.x - first.x) * t, first.y + (last.y - first.y) * t,
                first.z + (last.z - first.z) * t)
        }
        val locked = if (ring == null || moving != null) false else {
            // Eye aim stays on the visible ring, before any depth correction.
            val point = spot(ring)
            val mark = if (airborne && movingMark != null && movingMark.isFinite()) movingMark
                else if (point.worldPosition != null) point.worldPosition - forward * .046f
                else head + axis * point.x + Vector3(0f, point.y, 0f) +
                    forward * (chestDepth - ring.zFor(form) * size - .046f)
            val relative = mark - eye
            val depth = Vector3.dot(gaze, relative)
            val error = (relative - gaze * depth).length()
            ring.redRingAimed(depth, error, usingEyes, size, airborne)
        }
        if (locked) ringLock = fight.ringIndex
        var blockedMask = 0
        if (fight.guarding) for (part in Part.entries) {
            if (fight.blocks(part)) blockedMask = blockedMask or (1 shl part.ordinal)
        }
        val chaseGap = if (fight.canDash && !fight.fakeRetreat && fight.guard == Guard.NONE)
            fight.dashGap else 0f
        val aim = PunchTarget(delta.y, depth(chestDepth), size, ring, fight.ringIndex,
            locked, form, skin, moving, blockedMask, airborne, dashGap = chaseGap,
            readSide = fight.readPart?.takeIf { it.isFlank },
            plate = fight.armorPart?.takeUnless { fight.armorExposed })
        val measuredHead = dodgeHead
        val home = stance ?: measuredHead?.also { stance = it }
        val neutral = fight.guard == Guard.NONE && fight.phase == Phase.FIGHT
        bodyStance.observe(bodyReceived, pelvis, leftKnee, rightKnee, leftAnkle, rightAnkle, axis, neutral)
        val shift = if (measuredHead != null && home != null) abs(Vector3.dot(measuredHead - home, axis)) else 0f
        val offset = max(shift, bodyStance.offset)
        // A seated player or a different standing height must not start with
        // a free dodge. Compare with this attack's neutral pose, not the floor.
        val drop = max(if(measuredHead!=null && home!=null) home.y-measuredHead.y else 0f, bodyStance.drop)
        // A confined space reduces a duck less than a sidestep.
        evasion.update(fight.dodge,drop,offset,duckThreshold,height*leanFactor*dodgeSpace*.83f)
        val duck=evasion.duck
        val lean=evasion.lean
        if (neutral) {
            // Drift the neutral stance only outside the incoming attack, so a held dodge stays valid.
            val alpha = min(1f, step * 2.6f)
            if (measuredHead != null && home != null) stance = home + (measuredHead - home) * alpha
            if (duckPeak > .065f) crouchFactor = (crouchFactor * .90f + .075f * duckPeak / height)
                .coerceIn(.065f, .12f)
            if (leanPeak > .06f) leanFactor = (leanFactor * .90f + .075f * leanPeak / height)
                .coerceIn(.065f, .11f)
            duckPeak = 0f
            leanPeak = 0f
        } else if (fight.phase == Phase.FIGHT) {
            duckPeak = max(duckPeak, drop)
            leanPeak = max(leanPeak, offset)
        }
        val bodyHip = pelvis?.let { project(it, false, false, false, forward, axis) }
        val evadeOnly = fight.phase==Phase.FIGHT && fight.readRing==ReadRing.EVADE &&
            home!=null && measuredHead!=null && fight.stun<=0f
        // A hand disappearing at the cheek must not invalidate the other
        // hand's measured stroke. Keep both hands mandatory for paired tasks.
        val eitherGuard = fight.rescue || fight.guard == Guard.EITHER
        val bothGuard = fight.guard == Guard.BOTH &&
            fight.readRing == null
        val oneHand = fight.phase==Phase.FINISH || fight.phase==Phase.FIGHT &&
            fight.stun<=0f && (eitherGuard || practice.eitherHand || cueLeft != null ||
                practice==Follow.NONE && (fight.guard==Guard.NONE || fight.readRing==ReadRing.HIT ||
                    evadeOnly || fight.guard==Guard.LEFT && leftPose!=null ||
                    fight.guard==Guard.RIGHT && rightPose!=null))
        val dt = step / (intermediate.size + 1)
        fun read(l: HandPoint?, r: HandPoint?, measured: Float) = detector.step(dt, l, r,
            aim, fight.phase, reach, fresh, fight.stun > 0f, fight.stiff > 0f, duck, lean,
            practice = practice,
            finishOnly = practice != Follow.NONE && !preparing && !fight.followReady,
            allowDash = chaseGap > 0f,
            reactNow = fight.guard != Guard.NONE && fight.qte < .085f || fight.time <= .085f ||
                fight.counter in .0001f.. .085f,
            adapt = fight.level != 0 && !fight.training && fight.drill.isEmpty() &&
                !fight.domain && fight.breach <= 0f, sampleInterval = measured,
            eyeHeight = height, pelvis = bodyHip, allowCharge = allowCharge,
            allowSingle = oneHand && (cueLeft == null || practice.hasInput(l, r, cueLeft)),
            eitherGuard = eitherGuard, bothGuard = bothGuard,
            allowStrike = !preparing && !fight.barrageRising && !fight.rushComplete &&
                (!fight.restoringGuard || arcRestart) && fight.flight <= 0f &&
                !(fight.transforming && fight.level == 21) && !fight.rescue,
            arcCue = arcCue.takeIf { fight.followLeft > .080f }, arcCueLeft = cueLeft)
            .also { reportHint(detector.feedback) }
        // The last pose may be a counter already leaving a shield. Keep the
        // intervening poses until Fight has resolved the incoming contact.
        val pairsBefore = detector.validPairs
        val guards = if (intermediate.isNotEmpty() && fight.guard != Guard.NONE && !fight.restoringGuard)
            ArrayList<Controls.GuardSample>(intermediate.size + 1) else null
        fun remember(stamp: Long, pose: Controls) {
            if (guards == null) return
            if (!pose.tracked) { guards.clear(); return }
            val offset = (step - (frameAt - stamp) * .001f).coerceIn(0f, step)
            guards.add(Controls.GuardSample(offset, pose))
        }
        var prior: Controls? = null
        for (sample in intermediate) {
            val c = read(sample.left?.point(forward, axis), sample.right?.point(forward, axis), sample.dt)
            remember(sample.stamp, c)
            prior = c.afterSample(prior)
        }
        intermediate.clear()
        val input = read(leftPose, rightPose, handInterval)
        fresh = false
        // With a glove and a controller their first real samples can land on
        // different frames. Keep the QTE paused until both can defend again.
        if (evadeOnly && !input.tracked) return Controls(tracked=true,duck=duck,lean=lean)
        val oneMeasured=oneHand && input.tracked &&
            (cueLeft!=false && a.center!=null && !a.held && frameSides and 1 != 0 ||
                cueLeft!=true && b.center!=null && !b.held && frameSides and 2 != 0)
        if (fight.restoringGuard && !evadeOnly && !oneMeasured && (detector.validPairs == pairsBefore || home == null))
            return Controls(tracked = false)
        val merged = input.afterSample(prior)
        if (arcRestart && prior != null && merged.tracked && merged.strikes.any {
                it.left == cueLeft && it.matchesArrow(arcCue) ||
                    it.partner?.let { p -> p.left == cueLeft && p.matchesArrow(arcCue) } == true
            }) return merged.copy(freshArcContact = true)
        if (guards.isNullOrEmpty() || !merged.tracked) return merged
        remember(received, input)
        return merged.copy(guards = guards)
    }

    internal class Palm(val mount: GloveMount) {
        var center: Vector3? = null
        var tip: Vector3? = null
        var indexExtended = false
        var onKey = false
        var repeated = false
        var reacquired = false
        private var expired = false
        private var rejected: Vector3? = null
        private val grip = GloveGrip()
        var controller = false
            private set
        private var padOpen = false
        val blocked get() = onKey || !controller && grip.pointing
        // Keep the displayed palm live. Combat may retain its prior guard
        // briefly, but cannot earn charge or launch a hit from an unknown grip.
        val gripUncertain get() = !controller && grip.uncertain
        val closed get() = (if (controller) !padOpen && !indexExtended else grip.closed) && !blocked
        val open get() = (if (controller) padOpen else grip.open) && !blocked
        var measuredFist = false
            private set
        var curlVisible = false
            private set
        var measuredPalm = false
            private set
        val hasWrist get() = !controller && !held && center != null && joints[Index.WRIST.ordinal] != null
        var held = false
            private set
        private var lastSeen = 0L
        private var span = 0L
        private var displacement = Vector3.ZERO
        private var priorVelocity = Vector3.ZERO
        private val joints = arrayOfNulls<Vector3>(Index.entries.size)
        private val converted = arrayOfNulls<Vector3>(Index.entries.size)
        private var dirty = true

        fun joint(world: Entity, joint: Index): Vector3? {
            val point = center ?: return null
            if (held || controller) return null
            if (joint == Index.PALM) return point.takeIf { measuredPalm }
            if (joint == Index.INDEX_TIP) return tip
            val i = joint.ordinal
            val raw = joints[i] ?: return null
            if (dirty) { converted.fill(null); dirty = false }
            converted[i]?.let { return it }
            val local = world.convertPositionFrom(raw, null)
            if (!local.isFinite() || Vector3.distance(local, point) > .225f) return null
            converted[i] = local
            return local
        }
        fun clear() {
            center = null
            tip = null
            controller = false
            padOpen = false
            repeated = false
            reacquired = false
            expired = false
            rejected = null
            onKey = false
            indexExtended = false
            grip.reset()
            measuredFist = false
            curlVisible = false
            measuredPalm = false
            mount.clearDirection()
            lastSeen = 0L
            held = false
            stopForecast()
        }

        fun stopForecast() {
            span = 0L
            displacement = Vector3.ZERO
            priorVelocity = Vector3.ZERO
        }

        private fun velocity(): Vector3 {
            if (span !in 5L..48L || held) return Vector3.ZERO
            val speed = displacement * (1000f / span)
            return if (speed.length() <= 12f) speed else Vector3.ZERO
        }

        fun render(now: Long, world: Entity?, pose: HandPose?, stamp: Long, latePad: Vector3? = null): Vector3? {
            val point = center ?: return null
            // A valid new measurement can arrive after a short dropout, in
            // time to draw this frame. Do not extrapolate across the gap.
            if (held && stamp <= lastSeen) return point
            fun predict(at: Vector3, delta: Vector3, dt: Long, age: Long, prior: Vector3): Vector3 {
                if (!closed || reacquired) return at
                val length = delta.length()
                if (length < .008f) return at
                val along = Vector3.dot(prior, delta) / length
                val lead = gloveLead(length, dt, age, along)
                return if (lead > 0f) at + delta * lead else at
            }
            if (stamp > 0L && stamp >= lastSeen) {
                // A newer but invalid pose must also stop the older forecast.
                val late = if (controller) {
                    latePad ?: return point
                } else {
                    if (pose == null || world == null) return point
                    val raw = pose.handJoints.firstOrNull { it.index == Index.PALM }?.position ?: return point
                    if (raw == Vector3.ZERO || !raw.isFinite()) return point
                    val wrist = pose.handJoints.firstOrNull { it.index == Index.WRIST }?.position
                    if (wrist != null && wrist != Vector3.ZERO && wrist.isFinite() &&
                        Vector3.distance(wrist, raw) !in .012f.. .14f) return point
                    runCatching { world.convertPositionFrom(raw, null) }.getOrNull() ?: return point
                }
                val delta = late - point
                val dt = stamp - lastSeen
                if (!late.isFinite() || delta.length() > min(.34f, .012f * dt.coerceAtLeast(8L))) return point
                if (held || !measuredPalm) return late
                return predict(late, delta, dt, (now - stamp).coerceAtLeast(0L), velocity())
            }
            return predict(point, displacement, span, (now - lastSeen).coerceAtLeast(0L), priorVelocity)
        }

        fun expire(now: Long) {
            if (center != null && now - lastSeen >= 80L) {
                clear()
                expired = true
            }
        }

        private fun miss() {
            if (mount.requested) mount.observe(null)
            stopForecast()
            tip = null
            curlVisible = false
            measuredFist = false
            measuredPalm = false
            held = center != null
        }

        fun lobbyHand(world: Entity): LobbyHand? {
            val point = center ?: return null
            if (held || onKey || !measuredPalm) return null
            val thumb = joint(world, Index.THUMB_TIP)?.takeIf { Vector3.distance(it, point) in .018f.. .17f }
            return LobbyHand(point, tip, thumb, open, indexExtended && !open)
        }

        /** Real grip centre is already in world space. Controller buttons only
         * change the pose. All strikes still need a measured physical stroke. */
        fun readController(point: Vector3?, contact: Vector3?, opened: Boolean, now: Long, overButton: Boolean) {
            expire(now)
            if (point == null) return miss()
            if (!updateCenter(point, now, true)) return miss()
            controller = true
            tip = contact
            indexExtended = contact != null
            padOpen = opened && !indexExtended
            onKey = overButton
            measuredFist = closed
            curlVisible = true
        }

        private fun updateCenter(point: Vector3, now: Long, measured: Boolean): Boolean {
            val old = center
            val dt = now - lastSeen
            val delta = if (old == null) Vector3.ZERO else point - old
            val distance = delta.length()
            // Suppress a single impossible tracking spike. If the next reading
            // confirms a new location, rebase only this glove rather than
            // counting either half of a jump as a punch or a withdrawal.
            val spike = rejected
            if (old != null && spike == null &&
                !plausibleGloveStep(distance, dt * .001f)) {
                rejected = point
                return false
            }
            // The rejected point was sent only as a held sample. The detector
            // still requires a committed stroke on both sides of this gap.
            reacquired = expired || old != null && spike != null && !continuesAfterSpike(old, spike, point, dt)
            expired = false
            rejected = null
            if (old == null || held || reacquired || measured != measuredPalm || dt <= 0L) {
                stopForecast()
            } else {
                priorVelocity = velocity()
                span = dt
                displacement = delta
            }
            measuredPalm = measured
            lastSeen = now
            held = false
            center = point
            return true
        }

        fun read(pose: HandPose?, world: Entity, head: Vector3, now: Long) {
            expire(now)
            if (pose == null) return miss()
            joints.fill(null)
            dirty = true
            for (joint in pose.handJoints) {
                val point = joint.position
                if (point.isFinite() && point != Vector3.ZERO) joints[joint.index.ordinal] = point
            }
            val wrist = joints[Index.WRIST.ordinal]
            val direct = joints[Index.PALM.ordinal]?.takeIf {
                wrist == null || Vector3.distance(wrist, it) in .012f.. .14f
            }
            val palm = direct ?: run {
                // If the central knuckle is hidden behind the fist, the two adjacent
                // measured knuckles can locate its centre without extrapolating a hit.
                if (wrist == null) return miss()
                val knuckle = joints[Index.MIDDLE_PROXIMAL.ordinal] ?: run {
                    val index = joints[Index.INDEX_PROXIMAL.ordinal] ?: return miss()
                    val ring = joints[Index.RING_PROXIMAL.ordinal] ?: return miss()
                    (index + ring) * .5f
                }
                if (Vector3.distance(wrist, knuckle) !in .045f.. .15f) return miss()
                wrist + (knuckle - wrist) * .52f
            }
            val local = world.convertPositionFrom(palm, null)
            if (!local.isFinite() || Vector3.distance(head, local) > 1.45f ||
                !updateCenter(local, now, direct != null)) return miss()
            if (mount.requested) {
                val knuckle = joints[Index.MIDDLE_PROXIMAL.ordinal] ?: run {
                    val first = joints[Index.INDEX_PROXIMAL.ordinal]
                    val third = joints[Index.RING_PROXIMAL.ordinal]
                    if (first != null && third != null) (first + third) * .5f else null
                }
                mount.observe(if (direct != null && knuckle != null)
                    world.convertPositionFrom(knuckle, null) - local else null)
            }
            tip = joints[Index.INDEX_TIP.ordinal]?.takeIf { Vector3.distance(palm, it) < .225f }
                ?.let { world.convertPositionFrom(it, null) }
            fun curl(base: Index, middle: Index, distal: Index, end: Index) =
                gloveCurl(wrist, direct, joints[base.ordinal], joints[end.ordinal],
                    joints[middle.ordinal], joints[distal.ordinal])
            val middle = curl(Index.MIDDLE_PROXIMAL, Index.MIDDLE_INTERMEDIATE,
                Index.MIDDLE_DISTAL, Index.MIDDLE_TIP)
            val ring = curl(Index.RING_PROXIMAL, Index.RING_INTERMEDIATE, Index.RING_DISTAL, Index.RING_TIP)
            curlVisible = middle != null || ring != null
            val index = curl(Index.INDEX_PROXIMAL, Index.INDEX_INTERMEDIATE, Index.INDEX_DISTAL, Index.INDEX_TIP)
            // Pointing commonly curls the middle and ring fingers into the palm.
            // It must still be distinguishable from a closed boxing glove.
            val indexSpan = tip?.let { Vector3.distance(local, it) }
            indexExtended = if (index != null) index > 1.53f else indexSpan != null && indexSpan > .075f
            val fast = span in 5L..48L && displacement.length() > .0013f * span
            grip.read(index, middle, ring, now, fast, indexSpan)
            // Brief occlusion can preserve a guard in combat, but is not a measurement.
            measuredFist = grip.closed && !grip.uncertain && !indexExtended && !blocked
        }
    }
}
