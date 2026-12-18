package dev.naiquan

import com.pico.spatial.core.math.Vector3 as V
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.abs

/** One fixed mirror plane for Stage, stereo rendering and capture.
 * In mirror space X remains on the same side, only the normal Z is reflected.
 * Pose values are in unscaled model metres and angles in radians. */
internal class MirrorKinematics(
    head: V, look: V, rollRadians: Float, pelvis: V?,
    height: Float, angle: Float, private val origin: V, hipRight: V? = null
) {
    constructor(m: Motion, angle: Float, origin: V) :
        this(m.head, m.look, m.roll, m.pelvis, m.height, angle, origin, m.pelvisRight)

    val size = (height / 1.55f).coerceIn(.68f, 1.25f)
    private val c = cos(angle)
    private val s = sin(angle)
    private fun across(p: V) = (c * (p.x - origin.x) - s * (p.z - origin.z)) / size
    private fun towards(p: V) = -(s * (p.x - origin.x) + c * (p.z - origin.z)) / size
    // The single torso of the frog carries both the face and the waist. Keep
    // small head translations even when a seated player's tracked hips are still.
    private val hips = pelvis?.takeIf {
        (head.y - it.y) / size in .15f..1.07f && V.distance(it, head) / size < 1.22f
    }
    private val axis = hips?.let { hip ->
        val eyeAtHip = hip + V.UP * (.43f * height)
        head + (eyeAtHip - head) * .38f
    } ?: head
    val lean = across(axis).coerceIn(-1.45f, 1.45f)
    // The stance has just 40 cm between hip and floor. Transfer progressively
    // more of a deep crouch into knee flexion and soft body compression.
    // The hand conversion below uses this applied displacement, never the raw drop.
    val squat = stanceOffset((axis.y - origin.y) / size)
    val depth = towards(axis).coerceIn(-1.5f, .71f)
    private val delta = angle - atan2(-look.x, -look.z)
    private val headTurn = atan2(sin(delta), cos(delta)).coerceIn(-1.12f, 1.12f)
    // The torso has no separate neck bone. Let the hip line contribute to
    // a turn without overriding a deliberate look to the opposite side.
    val yaw = hipRight?.takeIf { hips != null }?.let {
        val x = c * it.x - s * it.z
        val z = s * it.x + c * it.z
        if (x > 0f) .72f * headTurn + .28f * atan2(z, x).coerceIn(-1.05f, 1.05f)
        else headTurn
    } ?: headTurn
    val pitch = -asin(look.y.coerceIn(-1f, 1f)).coerceIn(-.86f, .73f)
    val roll = rollRadians.coerceIn(-.85f, .85f)

    // Subtract the *applied* displacement, including any waist correction.
    // Moving the torso around a stationary hand must leave that hand in place.
    fun hand(p: V) = V(
        across(p) - lean,
        EYES + (p.y - origin.y) / size - squat,
        towards(p) - depth
    )

    companion object {
        const val PLANE = 1.24f
        const val DROP = .32f
        const val EYES = 1.44f
        const val MAX_DROP = .174f

        private fun stanceOffset(offset: Float): Float {
            val travel = offset.coerceIn(-.86f, .64f)
            val taper = if (travel < 0f) 4.6f else 9f
            return travel / (1f + taper * abs(travel))
        }

        /** Same floor-aware pose for the live puppet, both XR eyes and export.
         * While leaning, reserve a little extra height for the rounded belly. */
        fun bodyHeight(squat: Float, pitch: Float, roll: Float, breath: Float): Float {
            val drop = (-squat / MAX_DROP).coerceIn(0f, 1f)
            val upright = cos(pitch) * cos(roll)
            val compression = drop * drop * (.078f + .089f * upright * upright)
            return 1f + .011f * breath - compression
        }
    }
}
