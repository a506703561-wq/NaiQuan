package dev.naiquan

import com.pico.spatial.core.math.Vector3 as V
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/** One native sample in XR local space. Only the solved pose survives the
 * callback. Both eyes and any photo taken this frame use that same pose. */
internal class MirrorXrPose(private val height: Float) {
    val mirrorToWorld = FloatArray(16).apply { this[0]=1f; this[5]=1f; this[10]=1f; this[15]=1f }
    var frame: MirrorFrame? = null
        private set
    val faceValid get() = frame?.expression?.valid == true
    private val faceStream = MirrorFaceStream()
    val faceLabel get() = faceStream.label
    val faceRegions get() = faceStream.regions
    var bodyValid = false
        private set
    var legsValid = false
        private set
    val leftValid get() = left.valid
    val rightValid get() = right.valid
    val leftController get() = left.controller
    val rightController get() = right.controller

    private var origin: V? = null
    private var angle = 0f
    private var firstNanos = -1L
    private var lastNanos = -1L
    private val left = Hand(-1f, 4, 59, 128, 287)
    private val right = Hand(1f, 8, 137, 256, 299)
    private val gestures = MirrorGestures()
    private val neutral = MirrorExpression()

    fun recenter() {
        origin = null
        clearPose()
    }

    private fun clearPose(): Boolean {
        frame = null
        faceStream.reset()
        bodyValid = false
        legsValid = false
        left.reset()
        right.reset()
        gestures.reset()
        lastNanos = -1L
        return false
    }

    fun update(timeNanos: Long, data: FloatArray, flags: Int): Boolean {
        if (flags and 64 == 0 || data.size < 311 || timeNanos < 0L) return clearPose()
        val head = point(data, 0)?.takeIf { it.length() <= 500f } ?: return clearPose()
        val factor = quaternionFactor(data, 3) ?: return clearPose()
        val x = data[3]
        val y = data[4]
        val z = data[5]
        val w = data[6]
        // Rotate local -Z and +X with the same xyzw quaternion as the XR view.
        val look = V(-factor * (x*z + y*w), factor * (x*w - y*z), factor * (x*x + y*y) - 1f)
        val roll = asin((factor * (x*y + z*w)).coerceIn(-1f, 1f))
        val anchor = origin ?: head.also {
            angle = if (look.x*look.x + look.z*look.z > .0001f) atan2(-look.x, -look.z)
                else atan2(factor * (y*w - x*z), 1f - factor * (y*y + z*z))
            origin = it
        }
        if (firstNanos < 0L || timeNanos < firstNanos) firstNanos = timeNanos
        val dt = if (lastNanos < 0L) 0f else ((timeNanos - lastNanos) * 1e-9f).coerceAtLeast(0f)
        lastNanos = timeNanos
        val time = (timeNanos - firstNanos) * 1e-9f

        // BD joint positions share the head's reference space. An absent
        // ankle doesn't disqualify a measured knee or the opposite leg.
        fun joint(index: Int) = if (flags and 16 == 0) null else point(data, 215 + index * 3)
        val wearerHeight = height.takeIf { it.isFinite() && it > 0f } ?: 1.55f
        val size = (wearerHeight / 1.55f).coerceIn(.68f, 1.25f)
        val hip = joint(0)?.takeIf {
            (head.y - it.y) / size in .15f..1.07f && V.distance(it, head) / size < 1.22f
        }
        val leftHip = joint(1)
        val rightHip = joint(2)
        val axis = if (leftHip != null && rightHip != null && V.distance(leftHip,rightHip) in .075f.. .52f)
            rightHip - leftHip else null
        val pose = MirrorKinematics(head, look, roll, hip, wearerHeight, angle, anchor, axis)
        place(anchor, pose.size)
        bodyValid = hip != null
        val legs = MirrorLegs.follow(frame?.legs ?: MirrorLegs.rest, hip, joint(4), joint(5),
            joint(7), joint(8), wearerHeight, angle, dt)
        // A measured leg can be standing still. Only an absent leg returns the rest singleton.
        legsValid = legs.left !== MirrorLeg.rest && legs.right !== MirrorLeg.rest

        // Native has validated the capture timestamp in the frame's XrTime
        // domain. Use that same clock for dropouts, including after recentering.
        val now = timeNanos / 1_000_000L
        val sample = if (flags and 3 == 0) null else
            PicoFaceSample(now, flags and 1 != 0, flags and 2 != 0,
                data.copyOfRange(7, 59), FaceLayout.BD)
        val face = faceStream.read(sample, now)
        left.update(data, flags, head, pose, angle, timeNanos, dt)
        right.update(data, flags, head, pose, angle, timeNanos, dt)
        val expression = gestures.update(face ?: neutral, dt, if (flags and 1024 != 0) dt else 0f,
            size, head, look, roll, hip, left.measured, right.measured, left.closed, right.closed)
        frame = MirrorFrame(left.position, right.position, left.closed, right.closed,
            pose.yaw, pose.pitch, pose.roll, pose.lean, pose.squat, legs,
            expression, time, left.digits, right.digits, pose.depth)
        return true
    }

    /** Column-major T(anchor) * Ry(angle) * S(size) * T(0, -.32, -1.24). */
    private fun place(anchor: V, size: Float) {
        val c = cos(angle) * size
        val s = sin(angle) * size
        mirrorToWorld[0] = c
        mirrorToWorld[2] = -s
        mirrorToWorld[5] = size
        mirrorToWorld[8] = s
        mirrorToWorld[10] = c
        mirrorToWorld[12] = anchor.x - MirrorKinematics.PLANE * s
        mirrorToWorld[13] = anchor.y - MirrorKinematics.DROP * size
        mirrorToWorld[14] = anchor.z - MirrorKinematics.PLANE * c
    }

    private class Hand(
        side: Float, val handFlag: Int, val jointsAt: Int,
        val controllerFlag: Int, val controllerAt: Int
    ) {
        private val rest = V(.43f * side, .49f, .12f)
        private val grip = GloveGrip()
        private val use = ControllerUse()
        var controller = false
        var measured: V? = null
            private set
        var position = rest
        var closed = false
        var valid = false
        var digits: MirrorDigits? = null

        fun reset() {
            controller = false
            measured = null
            use.reset()
            valid = false
            position = rest
            closed = false
            digits = null
            grip.reset()
        }

        fun update(data: FloatArray, flags: Int, head: V, pose: MirrorKinematics,
                   angle: Float, timeNanos: Long, dt: Float) {
            digits = null
            fun reachable(p: V) = V.distance(p, head) <= 1.65f
            fun joint(i: Int) = if (flags and handFlag == 0) null else point(data, jointsAt + i * 3)
            val wrist = joint(1)?.takeIf(::reachable)
            val palm = joint(0)?.takeIf { reachable(it) &&
                (wrist == null || V.distance(wrist, it) in .012f.. .14f)
            } ?: wrist?.let { base ->
                val knuckle = joint(12)?.takeIf { V.distance(base, it) in .045f.. .15f }
                if (knuckle == null) base else base + (knuckle - base) * .52f
            }
            val gripPoint = if (flags and controllerFlag != 0 && quaternionFactor(data, controllerAt + 3) != null)
                point(data, controllerAt)?.takeIf { ControllerUse.reachable(it, head) } else null
            // Grip pose, squeeze, trigger, X/A, Y/B, menu. Evidence of use
            // must belong to this controller, including when both are visible.
            val primary = data[controllerAt + 9] >= .5f
            val active = gripPoint != null && (primary || data[controllerAt + 10] >= .5f ||
                data[controllerAt + 11] >= .5f || data[controllerAt + 7] > .07f ||
                data[controllerAt + 8] > .07f)
            val now = timeNanos / 1_000_000L
            controller = use.choose(gripPoint, head, palm, active, now) && gripPoint != null
            if (controller && gripPoint != null) {
                grip.reset()
                measured = gripPoint
                position = pose.hand(gripPoint)
                closed = !primary
                valid = true
                return
            }
            measured = palm
            if (palm != null) {
                position = pose.hand(palm)
                fun curl(index: Int): Float? {
                    val base = wrist ?: return null
                    val knuckle = joint(index) ?: return null
                    val tip = joint(index + 3) ?: return null
                    val length = V.distance(base, knuckle)
                    return if (length in .035f.. .16f) V.distance(base, tip) / length else null
                }
                grip.read(curl(7), curl(12), curl(17), now)
                closed = grip.closed
                valid = true
                // Each clip frame owns a distinct packed transform array.
                if (wrist != null) digits = MirrorDigits().takeIf {
                    it.sample(palm, angle, pose.size, MirrorDigits.JointSource { i ->
                        if (i == 1) wrist else joint(i)
                    })
                }
                return
            }
            valid = false
            closed = false
            grip.reset()
            position = if (dt >= .25f) rest else rest + (position - rest) * exp(-dt * 23f)
        }
    }

    private companion object {
        fun point(data: FloatArray, at: Int): V? {
            val x = data[at]
            val y = data[at + 1]
            val z = data[at + 2]
            return if (x.isFinite() && y.isFinite() && z.isFinite()) V(x, y, z) else null
        }

        fun quaternionFactor(data: FloatArray, at: Int): Float? {
            val x = data[at]
            val y = data[at + 1]
            val z = data[at + 2]
            val w = data[at + 3]
            val norm = x*x + y*y + z*z + w*w
            return if (norm.isFinite() && norm > 1e-6f) 2f / norm else null
        }
    }
}
