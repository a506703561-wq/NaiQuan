package dev.naiquan

import com.pico.spatial.core.math.Vector3 as V
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Stage and OpenXR recognize the same four poses, in measured wearer space.
 * Only a deliberate hold adds an expression. Its envelope is independent of
 * the face sample, so a tracked smile cannot latch a pose after release.
 */
internal class MirrorGestures {
    private class Hold {
        private var time = 0f
        var strength = 0f
            private set

        fun reset() {
            time = 0f
            strength = 0f
        }

        fun step(amount: Float, observed: Float, dt: Float) {
            time = if (amount > 0f) (time + observed).coerceAtMost(.19f)
                else (time - dt * 2f).coerceAtLeast(0f)
            val target = amount * ramp(time, .08f, .17f)
            strength += (target - strength) * (1f - exp(-dt * 19f))
            if (target == 0f && strength < .005f) strength = 0f
        }
    }

    private val belly = Hold()
    private val guard = Hold()
    private val raised = Hold()
    private val tilt = Hold()

    fun reset() {
        belly.reset()
        guard.reset()
        raised.reset()
        tilt.reset()
    }

    fun update(
        face: MirrorExpression, dt: Float, observed: Float, size: Float,
        head: V, look: V, roll: Float, hip: V?,
        left: V?, right: V?, leftClosed: Boolean, rightClosed: Boolean
    ): MirrorExpression {
        if (!dt.isFinite() || dt < 0f || dt > .25f) {
            reset()
            return face
        }
        val step = dt.coerceAtMost(.08f)
        val handStep = if (observed.isFinite()) observed.coerceIn(0f, .08f) else 0f
        val scale = size.coerceIn(.72f, 1.26f)
        var holding = false
        var fist = 0f
        var open = 0f
        if (left != null && right != null) {
            val ly = (left.y - head.y) / scale
            val ry = (right.y - head.y) / scale
            // Lifting a controller to point at a button must not look angry.
            if (leftClosed && V.distance(left,head) <= .43f * scale)
                fist = ramp(ly, -.35f, -.14f)
            if (rightClosed && V.distance(right,head) <= .43f * scale)
                fist = max(fist, ramp(ry, -.35f, -.14f))
            if (!leftClosed && !rightClosed) open = ramp(minOf(ly, ry), -.10f, .04f)

            // Looking down leaves the belly on the vertical torso axis.
            val cx = if (hip == null) head.x else .8f * hip.x + .2f * head.x
            val cz = if (hip == null) head.z else .8f * hip.z + .2f * head.z
            val y = if (hip == null) -.54f else ((hip.y - head.y) / scale + .13f).coerceIn(-.66f, -.40f)
            val norm = sqrt(look.x * look.x + look.z * look.z)
            if (norm > .12f) {
                val dx = ((left.x + right.x) * .5f - cx) / scale
                val dz = ((left.z + right.z) * .5f - cz) / scale
                val across = abs(dx * look.z - dz * look.x) / norm
                val depth = (dx * look.x + dz * look.z) / norm
                val spanX = (left.x - right.x) / scale
                val spanZ = (left.z - right.z) / scale
                val margin = if (belly.strength > .3f) .035f else 0f
                val limit = .39f + margin
                holding = abs(ly - y) <= .17f + margin && abs(ry - y) <= .17f + margin &&
                    abs(ly - ry) < .20f && across <= .165f + margin &&
                    depth >= -.07f - margin && depth <= .36f + margin &&
                    spanX * spanX + spanZ * spanZ <= limit * limit
            }
        }
        belly.step(if (holding) 1f else 0f, handStep, step)
        guard.step(fist, handStep, step)
        raised.step(open, handStep, step)
        tilt.step(ramp(abs(roll), .16f, .34f) * (1f - maxOf(fist, open, belly.strength)), step, step)
        val laugh = belly.strength
        val surprise = raised.strength
        val serious = guard.strength
        val puzzle = tilt.strength
        if (maxOf(laugh, surprise, serious, puzzle) == 0f) return face

        // Preserve actual eyelids, gaze, lip asymmetry, stronger facial inputs
        // and, crucially, the original validity bit on every rendered frame.
        val brow = if (abs(face.browTilt) >= puzzle) face.browTilt else if (roll < 0f) puzzle else -puzzle
        return face.copy(
            smile = max(face.smile, .90f * laugh),
            jawOpen = maxOf(face.jawOpen, .94f * laugh, .80f * surprise),
            laugh = max(face.laugh, laugh), anger = max(face.anger, serious),
            surprise = max(face.surprise, surprise),
            confusion = max(face.confusion, puzzle), browTilt = brow
        )
    }

    private companion object {
        fun ramp(value: Float, low: Float, high: Float): Float {
            val u = ((value - low) / (high - low)).coerceIn(0f, 1f)
            return u * u * (3f - 2f * u)
        }
    }
}

/** One sound per action, rearmed by relaxing between poses. */
internal class MirrorLaughCue {
    private var held = false
    fun reset() { held = false }
    fun rising(strength: Float): Boolean {
        val before = held
        held = strength >= if (held) .28f else .52f
        return !before && held
    }
}
