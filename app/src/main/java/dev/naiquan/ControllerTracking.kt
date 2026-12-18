package dev.naiquan

import android.os.SystemClock
import android.util.Log
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.math.Vector3 as V
import com.pico.spatial.tracking.DataProvider
import com.pico.spatial.tracking.controller.ControllerAction
import com.pico.spatial.tracking.controller.ControllerActionData
import com.pico.spatial.tracking.controller.ControllerPose
import com.pico.spatial.tracking.controller.ControllerTrackingData
import com.pico.spatial.tracking.controller.ControllerTrackingProvider
import com.pico.spatial.tracking.hand.HandJoint.Index
import com.pico.spatial.tracking.hand.HandPose
import com.pico.spatial.tracking.hand.HandTrackingData

/** A pointer sampled once per scene tick, in the same local metres as the keys. */
internal data class ControllerRay(
    val origin: V, val direction: V, val pressed: Boolean, val down: Boolean,
    // A valid pose can arrive before the first trigger callback after reconnect.
    val releaseConfirmed: Boolean = !pressed && !down
)

/** Gameplay may sample the controller pose and UI triggers without rendering
 * either a beam or a dot. Pause and results are separate interactive pages. */
internal fun Page.drawControllerPointer(panelHit: Boolean): Boolean =
    this != Page.PLAY && (this != Page.CALIBRATE || panelHit)

/** Action and pose callbacks have independent clocks. Latch a tap that begins
 * and ends between rendered frames; a held trigger never auto-repeats. */
internal class ControllerTrigger {
    private var latest = -1L
    private var edge = -1L
    private var lastPressedPose = -1L
    private var neutral = false
    private var interruptedHold = false
    var held = false
        private set

    fun update(pressed: Boolean, pressure: Float, stamp: Long) {
        if (stamp < latest || !pressed && (!pressure.isFinite() || pressure < 0f)) return
        neutral = !pressed && pressure < .42f
        if (neutral) interruptedHold = false
        val next = pressed || pressure >= .58f || held && !neutral
        if (next && !held && !interruptedHold) edge = stamp
        if (!next) lastPressedPose = -1L
        held = next
        latest = stamp
    }

    fun ray(origin: V, direction: V, now: Long): ControllerRay {
        val down = edge >= 0L && now - edge < 80L
        edge = -1L
        // Trigger callbacks and pose callbacks have different cadences.
        // Preserve an already sampled hold while the ray is continuously
        // tracked, even when trigger pressure has stopped changing.
        val continuous = lastPressedPose >= 0L && now - lastPressedPose in 0L until 80L
        val pressed = down || held && (now - latest < 120L || continuous)
        lastPressedPose = if (pressed && held) now else -1L
        return ControllerRay(origin, direction, pressed, down, releaseConfirmed = neutral && !pressed)
    }

    fun reset() {
        // Preserve ownership across repeated resets, including for consumers
        // of raw down edges such as picking up a shop item.
        interruptedHold = interruptedHold || held
        neutral = false
        edge = -1L
        latest = -1L
        lastPressedPose = -1L
        held = false
    }
}

/** Do not capture the glove halfway through a stroke if a held trigger
 * crosses a HUD button. Only a new press over a key owns that glove. */
internal class ControllerKeyCapture {
    private var captured = false
    fun update(ray: ControllerRay?, hit: ((V, V) -> Boolean)?): Boolean {
        if (ray == null || !ray.pressed) captured = false
        else if (ray.down) captured = hit?.invoke(ray.origin, ray.direction) == true
        return captured
    }
}

/** Give the SDK time to resolve PENDING itself. A missing accessory, a system
 * overlay or denied permission is never a reason to restart its provider. */
internal class ControllerRecovery {
    private var since = -1L
    private var previous = -1L
    private var retries = 0

    fun reset() {
        since = -1L
        previous = -1L
        retries = 0
    }

    fun retry(now: Long, pendingWhileSupported: Boolean): Boolean {
        // No scene ticks during sleep. Time away cannot exhaust the grace period.
        if (now - previous !in 0L..250L || !pendingWhileSupported) since = -1L
        previous = now
        if (!pendingWhileSupported || retries >= 2) return false
        if (since < 0L) since = now
        if (now - since < (if (retries == 0) 1500L else 3000L)) return false
        retries++
        since = -1L
        return true
    }
}

/** Full Space controllers use the same stationary metre coordinates as hands.
 * Keep listener threads free of ECS calls and do all transforms on the scene thread. */
internal class ControllerTracking {
    private companion object {
        const val OPEN = 1
        const val AIM = 2
        const val PRESSED = 4
        const val CONTACT = 8
        const val RIGHT_SHIFT = 4
        const val KEY_LIFETIME = 120L
        const val POSE_LIFETIME = 80L
    }

    private class Stream {
        val provider = ControllerTrackingProvider()
        val poses = GloveSamples<ControllerTrackingData>()
        // Buttons and poses arrive on separate callbacks. Retain the short
        // history in memory so an A/X release can never close an earlier fist.
        private val times = LongArray(32) { -1L }
        private val states = IntArray(times.size)
        private var next = 0
        private val left = ControllerTrigger()
        private val right = ControllerTrigger()
        val poseListener = DataProvider.DataListener<ControllerTrackingData> {
            poses.offer(it, SystemClock.elapsedRealtime())
        }
        val actionListener = ControllerTrackingProvider.ControllerActionListener { remember(it) }

        private fun buttons(key: ControllerAction, open: Boolean, aim: Boolean): Int {
            val pressed = aim || open || key.gripPressed || key.gripValue > .18f || key.thumbstickPressed
            val touch = key.triggerTouched || key.thumbstickTouched || key.gripValue > .07f ||
                key.triggerValue > .07f
            return (if (open) OPEN else 0) or (if (aim) AIM else 0) or
                (if (pressed) PRESSED else 0) or (if (touch) CONTACT else 0)
        }

        @Synchronized private fun remember(action: ControllerActionData) {
            val now = SystemClock.elapsedRealtime()
            left.update(action.left.triggerPressed, action.left.triggerValue, now)
            right.update(action.right.triggerPressed, action.right.triggerValue, now)
            times[next] = now
            states[next] = buttons(action.left, action.left.xButtonPressed, left.held) or
                (buttons(action.right, action.right.aButtonPressed, right.held) shl RIGHT_SHIFT)
            next = (next + 1) % times.size
        }

        @Synchronized fun ray(leftHand: Boolean, origin: V, direction: V, now: Long): ControllerRay =
            (if (leftHand) left else right).ray(origin, direction, now)

        @Synchronized fun keysAt(stamp: Long): Int {
            for (offset in 1..times.size) {
                val index = (next + times.size - offset) % times.size
                val age = stamp - times[index]
                if (times[index] < 0L || age > KEY_LIFETIME) return 0
                if (age >= 0L) return states[index]
            }
            return 0
        }

        @Synchronized fun clearActions() {
            left.reset()
            right.reset()
            times.fill(-1L)
            states.fill(0)
            next = 0
        }

        fun stop() {
            runCatching { provider.removeControllerActionListener(actionListener) }
            runCatching { provider.removeListener(poseListener) }
            runCatching { provider.stop() }
            poses.clear()
            clearActions()
        }
    }

    private var stream: Stream? = null
    private val recovery = ControllerRecovery()
    private var requested = false
    private var firstPoses = 0
    private var reportedState: DataProvider.State? = null
    private var reportedSupport: DataProvider.SupportState? = null
    private var nextReport = 0L
    private val left = ControllerUse(preferTracked = true)
    private val right = ControllerUse(preferTracked = true)
    private var leftRay: ControllerRay? = null
    private var rightRay: ControllerRay? = null
    fun ray(leftHand: Boolean) = if (leftHand) leftRay else rightRay
    private var keys = 0
    private var owners = 0
    private var disconnected = false
    private var lastData: ControllerTrackingData? = null
    private var lastSeen = 0L
    val batch = ArrayList<GloveSamples.Sample<ControllerTrackingData>>(6)
    var newest: GloveSamples.Sample<ControllerTrackingData>? = null
        private set

    fun start() {
        if (requested) return
        requested = true
        recovery.reset()
        openStream()
    }

    private fun openStream() {
        reportedState = null
        reportedSupport = null
        nextReport = 0L
        firstPoses = 0
        runCatching {
            val next = Stream()
            stream = next
            // PENDING is valid until the accessory is paired or Stage has focus.
            next.provider.addControllerActionListener(next.actionListener)
            val result = next.provider.start()
            val current = runCatching { "state=${next.provider.state} support=${next.provider.supportState}" }.getOrDefault("awaiting state")
            Log.i("NaiQuan", "Controller start=$result $current")
            // Polling latestData also works when callbacks cannot be installed.
            runCatching { next.provider.addListener(next.poseListener) }
        }.onFailure {
            closeStream()
            Log.w("NaiQuan", "Controller start unavailable: ${it.javaClass.simpleName}")
        }
    }

    fun stop() {
        requested = false
        closeStream()
    }

    private fun closeStream() {
        stream?.stop()
        stream = null
        reset()
        lastData = null
    }

    fun reset() {
        stream?.poses?.clear()
        stream?.clearActions()
        newest = null
        leftRay = null
        rightRay = null
        batch.clear()
        keys = 0
        owners = 0
        disconnected = false
        lastSeen = 0L
        left.reset()
        right.reset()
    }

    fun poll(world: Entity, head: V, hands: HandTrackingData?, now: Long): Int {
        leftRay = null
        rightRay = null
        if (!requested) return 0
        val input = stream
        if (input == null) {
            if (recovery.retry(now, true)) openStream()
            return 0
        }
        val provider = input.provider
        val state = provider.state
        val support = provider.supportState
        if (now >= nextReport && (state != reportedState || support != reportedSupport)) {
            Log.i("NaiQuan", "Controller sample state=$state support=$support")
            reportedState = state
            reportedSupport = support
            nextReport = now + 1000L
        }
        if (recovery.retry(now, state != DataProvider.State.STARTED && support == DataProvider.SupportState.SUPPORTED)) {
            closeStream()
            openStream()
            return 0
        }
        if (state != DataProvider.State.STARTED || support != DataProvider.SupportState.SUPPORTED) {
            // A short radio loss is a gap in both grips, not an immediate
            // change to bare hands. Report absence once to sever the stroke.
            // Never bridge lost permission, focus or a stopped provider.
            val pending = state == DataProvider.State.PENDING || state == DataProvider.State.STARTED
            if (pending && support == DataProvider.SupportState.DEVICE_NOT_SUPPORTED &&
                owners != 0 && now - lastSeen in 0L until POSE_LIFETIME) {
                batch.clear()
                if (!disconnected) {
                    disconnected = true
                    input.poses.clear()
                    input.clearActions()
                    newest = null
                    keys = 0
                    batch.add(GloveSamples.Sample(ControllerTrackingData(null, null, 0L), now))
                }
                return owners
            }
            if (lastSeen != 0L || disconnected) reset()
            return 0
        }
        input.poses.drain(batch, provider.latestData, now)
        if (batch.isNotEmpty() && batch.first().data === lastData) batch.removeAt(0)
        val sample = batch.lastOrNull()
        if (sample != null) {
            disconnected = false
            newest = sample
            lastData = sample.data
            lastSeen = sample.time
        }
        if (now - lastSeen >= POSE_LIFETIME) {
            if (lastSeen != 0L) reset()
            return 0
        }
        // Even on a render tick without a new pose, a trigger edge may have
        // arrived. A fresh cached pose may aim a ray but never repeat a punch.
        val frame = newest?.data ?: return 0
        fun pointer(leftHand: Boolean, pose: ControllerPose?): ControllerRay? {
            pose ?: return null
            val point = position(pose, world, head) ?: return null
            // Spatial 6.3 ControllerPose exposes rotation, not a second aim pose.
            val direction = world.convertRotationFrom(pose.rotation, null).rotateVector(V.BACK)
            if (!direction.isFinite() || direction.length() < .001f) return null
            return input.ray(leftHand, point, direction.normalize(), now)
        }
        leftRay = pointer(true, frame.left)
        rightRay = pointer(false, frame.right)
        if (sample == null) return owners
        selectActions(now)
        // The usual bare-hand path does not need another hand conversion.
        fun handLocation(pose: HandPose?): V? {
            val joints = pose?.handJoints ?: return null
            fun point(index: Index) = joints.firstOrNull { it.index == index }
                ?.position?.takeIf { it != V.ZERO && it.isFinite() }
            // A fist can obscure the palm. Its wrist still distinguishes a
            // competing bare hand from a resting pad, without driving a glove.
            val location = point(Index.PALM) ?: point(Index.WRIST) ?: return null
            return world.convertPositionFrom(location, null).takeIf { it.isFinite() }
        }
        val lp = leftRay?.origin
        val rp = rightRay?.origin
        val received = (if (lp != null) 1 else 0) or (if (rp != null) 2 else 0)
        if ((received and firstPoses.inv()) != 0) {
            firstPoses = firstPoses or received
            Log.i("NaiQuan", "Controller poses left=${firstPoses and 1 != 0} right=${firstPoses and 2 != 0}")
        }
        val lh = if (lp != null) handLocation(hands?.left) else null
        val rh = if (rp != null) handLocation(hands?.right) else null
        val l = left.choose(lp, head, lh, leftRay?.pressed == true || active(keys, lp, lh), lastSeen)
        val r = right.choose(rp, head, rh, rightRay?.pressed == true || active(keys ushr RIGHT_SHIFT, rp, rh), lastSeen)
        owners = (if (l) 1 else 0) or (if (r) 2 else 0)
        return owners
    }

    fun preview(now: Long): GloveSamples.Sample<ControllerTrackingData>? {
        val input = stream ?: return null
        if (disconnected) return null
        return input.poses.preview(input.provider.latestData, now)
    }

    fun selectActions(stamp: Long) {
        keys = stream?.keysAt(stamp) ?: 0
    }

    private fun side(leftHand: Boolean) = if (leftHand) keys else keys ushr RIGHT_SHIFT
    fun opened(leftHand: Boolean) = side(leftHand) and OPEN != 0
    fun pointing(leftHand: Boolean) = side(leftHand) and AIM != 0

    // Capacitive touch alone cannot override a distinct, clearly visible palm.
    private fun active(state: Int, point: V?, palm: V?): Boolean =
        state and PRESSED != 0 || state and CONTACT != 0 && point != null &&
            (palm == null || V.distance(point, palm) <= .195f)

    fun position(pose: ControllerPose?, world: Entity, head: V): V? {
        if (pose == null || pose.position == V.ZERO || !pose.position.isFinite() ||
            pose.rotation.length() !in .83f..1.17f) return null
        val local = world.convertPositionFrom(pose.position, null)
        return local.takeIf { ControllerUse.reachable(it, head) }
    }
}
