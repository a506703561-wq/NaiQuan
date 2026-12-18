package dev.naiquan

import com.pico.spatial.core.math.Vector3 as V
import com.pico.spatial.tracking.hand.HandJoint.Index
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pad, then three segments from base to tip on each finger, thumb first.
 * Each entry is xyz relative to the palm, quaternion xyzw, then scale xyz.
 * Mirror entries already face the viewer. The torso moves the palm anchor
 * but must not rotate the fingers again. Capture copies no raw joint records.
 */
internal class MirrorDigits {
    val transforms = FloatArray(16 * 10)
    private var joinX = 0f
    private var joinY = 0f
    private var joinZ = 0f
    val wristX get() = joinX
    val wristY get() = joinY
    internal val wristZ get() = joinZ

    internal fun restoreWrist(x: Float, y: Float, z: Float) {
        joinX = x
        joinY = y
        joinZ = z
    }

    /** End the forearm inside the heel of the palm, including on a bent wrist. */
    fun wrist(hand: V, yaw: Float, pitch: Float, roll: Float, width: Float, height: Float): V {
        // Apply the inverse body transform to a vector by cancelling its pivot.
        val local = checkNotNull(mirrorLocalHand(
            V(joinX, joinY + .782f * height, joinZ), yaw, pitch, roll, width, height
        ))
        return V(hand.x + local.x, hand.y + local.y - .782f, hand.z + local.z)
    }

    /** One observed hand. Return null for invalid or unavailable OpenXR joints. */
    fun interface JointSource { fun joint(index: Int): V? }

    fun sample(palm: V, bearing: Float?, size: Float, joints: JointSource): Boolean =
        solve(palm, bearing, size) { joints.joint(it) }

    fun sample(m: Motion, left: Boolean, palm: V, bearing: Float?, size: Float): Boolean =
        solve(palm, bearing, size) { m.fingerJoint(left, spatialIndex[it]) }

    /** Null bearing means first person, in the player's true scale and orientation. */
    private inline fun solve(palm: V, bearing: Float?, size: Float, read: (Int) -> V?): Boolean {
        if (!size.isFinite() || size <= 0f || bearing != null && !bearing.isFinite()) return false
        val wrist = read(1) ?: return false
        if (V.distance(wrist, palm) !in 0f.. .16f) return false
        val index = read(7) ?: return false
        val middle = read(12) ?: return false
        val ring = read(17) ?: return false
        val little = read(22) ?: return false
        val knuckles = (index + middle + ring + little) * .25f
        val width = little - index
        val span = width.length()
        val axis = knuckles - wrist
        val length = axis.length()
        if (length !in .042f.. .157f || span !in .025f.. .112f) return false

        // Keep form 01's broad hands. Only the mirror changes proportion.
        val mirrored = bearing != null
        val gain = if (mirrored) (1.34f / size).coerceIn(1.12f, 1.67f) else 1f
        val scale = (span / .063f).coerceIn(.74f, 1.25f) * gain
        val c = if (bearing == null) 1f else cos(bearing)
        val s = if (bearing == null) 0f else sin(bearing)
        val sign = if (mirrored) -1f else 1f
        val dx = (c * axis.x - s * axis.z) / length
        val dy = axis.y / length
        val dz = (s * axis.x + c * axis.z) * sign / length
        val data = transforms
        align(0, dx, dy, dz)
        // Use the line of knuckles for palm roll, even with the hand edge-on.
        val a = data[3]
        val b = data[4]
        val w = data[6]
        val wx = c * width.x - s * width.z
        val wz = (s * width.x + c * width.z) * sign
        val alongX = wx * (1f - 2f*b*b) + width.y * (2f*a*b) - wz * (2f*w*b)
        val alongY = wx * (2f*a*b) + width.y * (1f - 2f*a*a) + wz * (2f*w*a)
        if (alongX*alongX + alongY*alongY < .12f * span * span) return false
        val roll = .5f * atan2(alongY, alongX)
        val cr = cos(roll)
        val sr = sin(roll)
        data[3] = a * cr + b * sr
        data[4] = b * cr - a * sr
        data[5] = w * sr
        data[6] = w * cr
        val center = (wrist - palm + (knuckles - palm)) * (.375f * gain)
        data[0] = c * center.x - s * center.z + dx * (.004f * scale)
        data[1] = center.y + dy * (.004f * scale)
        data[2] = (s * center.x + c * center.z) * sign + dz * (.004f * scale)
        data[7] = span * (.5f * gain) + .017f * scale
        data[8] = (if (mirrored) .028f else .024f) * scale
        data[9] = length * (.54f * gain) + .010f * scale
        val heel = data[9] * .62f
        joinX = data[0] - dx * heel
        joinY = data[1] - dy * heel
        joinZ = data[2] - dz * heel

        // Only this packed result is retained. Each joint is read once.
        for (finger in 0..4) {
            val first = 2 + finger * 5
            var previous = when (finger) {
                0 -> read(first) ?: return false
                1 -> index
                2 -> middle
                3 -> ring
                else -> little
            }
            var ax = (previous.x - palm.x) * gain
            var ay = (previous.y - palm.y) * gain
            var az = (previous.z - palm.z) * gain
            for (segment in 0..2) {
                val next = read(first + segment + 1) ?: return false
                val lengthM = V.distance(previous, next)
                if (lengthM !in .003f.. .092f) return false
                val bx = (next.x - palm.x) * gain
                val by = (next.y - palm.y) * gain
                val bz = (next.z - palm.z) * gain
                val distance = lengthM * gain
                val vx = ((bx - ax) * c - (bz - az) * s) / distance
                val vy = (by - ay) / distance
                val vz = ((bx - ax) * s + (bz - az) * c) * sign / distance
                val radius = widths[finger] * scale * (1f - .04f * segment)
                val cap = radius * .90f
                // Overlap at flexed joints, stop exactly at the measured tip.
                val back = if (segment == 2) cap * .5f else 0f
                val offset = (1 + 3 * finger + segment) * 10
                data[offset] = ((ax + bx) * c - (az + bz) * s) * .5f - vx * back
                data[offset + 1] = (ay + by) * .5f - vy * back
                data[offset + 2] = ((ax + bx) * s + (az + bz) * c) * (.5f * sign) - vz * back
                align(offset, vx, vy, vz)
                data[offset + 7] = radius
                data[offset + 8] = radius
                data[offset + 9] = distance * .5f + cap - back
                ax = bx
                ay = by
                az = bz
                previous = next
            }
        }
        return true
    }

    private fun align(offset: Int, x: Float, y: Float, z: Float) {
        val w = 1f + z.coerceIn(-1f, 1f)
        val n = sqrt(x*x + y*y + w*w)
        val singular = n < .00001f
        transforms[offset + 3] = if (singular) 0f else -y / n
        transforms[offset + 4] = if (singular) 1f else x / n
        transforms[offset + 5] = 0f
        transforms[offset + 6] = if (singular) 0f else w / n
    }

    companion object {
        private val widths = floatArrayOf(.014f, .012f, .0125f, .0118f, .0103f)
        // OpenXR XR_HAND_JOINT_SET_DEFAULT_EXT. Map by name rather than
        // relying on a Spatial SDK release retaining the same enum ordinals.
        private val spatialIndex = arrayOf(
            Index.PALM, Index.WRIST,
            Index.THUMB_METACARPAL, Index.THUMB_PROXIMAL, Index.THUMB_DISTAL, Index.THUMB_TIP,
            Index.INDEX_METACARPAL,
            Index.INDEX_PROXIMAL, Index.INDEX_INTERMEDIATE, Index.INDEX_DISTAL, Index.INDEX_TIP,
            Index.MIDDLE_METACARPAL,
            Index.MIDDLE_PROXIMAL, Index.MIDDLE_INTERMEDIATE, Index.MIDDLE_DISTAL, Index.MIDDLE_TIP,
            Index.RING_METACARPAL,
            Index.RING_PROXIMAL, Index.RING_INTERMEDIATE, Index.RING_DISTAL, Index.RING_TIP,
            Index.LITTLE_METACARPAL,
            Index.LITTLE_PROXIMAL, Index.LITTLE_INTERMEDIATE, Index.LITTLE_DISTAL, Index.LITTLE_TIP
        )

        /** A clip owns these samples in memory. Never share the mutable live-hand buffer. */
        fun capture(m: Motion, left: Boolean, angle: Float, size: Float): MirrorDigits? {
            val palm = (if (left) m.left else m.right) ?: return null
            return MirrorDigits().takeIf { it.sample(m, left, palm, angle, size) }
        }
    }
}
