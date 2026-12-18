package dev.naiquan

import com.pico.spatial.core.math.Vector3 as V
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt

/** Fixed simulation quotas: 14 emitters and 142 particles across both hands.
 * Slots never switch meshes or materials. Decorative trails yield to a hit. */
internal enum class ParticleLane(val slots: Int, val limit: Int, val reserve: Int, val angularCap: Float) {
    JET(6, 10, 2, .145f),
    EMBER(4, 12, 1, .065f),
    CHIP(2, 9, 0, .061f),
    MIST(2, 8, 0, .19f)
}

internal enum class SprayPath {
    DRIVE, RADIAL, RISE, REBOUND, FLOOR_LEFT, FLOOR_RIGHT, GROUND,
    ARC_START, ARC_MIDDLE, ARC_END
}

/** Metres, seconds, m/s, half-cone degrees and m/s². One immutable recipe
 * per layer. Timing is handled by the native one-shot burst clock. */
internal class Spray(
    val lane: ParticleLane, val count: Int, val life: Float, val size: Float,
    val speed: Float, val cone: Float, val gravity: Float,
    val path: SprayPath = SprayPath.DRIVE, val delay: Float = 0f
) {
    fun quantity(near: Float, crowded: Boolean): Int {
        val factor = (1f - .38f * near) * (if (crowded) .62f else 1f)
        return (count * factor + .5f).toInt().coerceIn(2, lane.limit)
    }

    fun diameter(distance: Float, crowded: Boolean) =
        minOf(size, distance * lane.angularCap) * (if (crowded) .81f else 1f)
}

/** Build the fan once per impact from its measured world-space travel.
 * The screen-plane tangent is only for arranging the sweep and rotating
 * short streaks. The main jet retains depth, and debris falls in world Y. */
internal class ImpactFan(val origin: V, head: V, travel: V) {
    private val view = (head - origin).normalize()
    private val horizontal = sqrt(view.x * view.x + view.z * view.z)
    private val right = if (horizontal < .001f) V(1f, 0f, 0f) else V(view.z, 0f, -view.x) / horizontal
    private val up = V(view.y * right.z, view.z * right.x - view.x * right.z, -view.y * right.x)
    private val drive = travel.normalize()
    private val x = V.dot(drive, right)
    private val y = V.dot(drive, up)
    private val length = sqrt(x * x + y * y)
    private val tangent = if (length < .001f) up else (right * x + up * y) / length
    private val bend = if (length < .001f) right else
        (up * abs(x) - right * (if (x < 0f) -y else y)) / length
    private val scale = ((head - origin).length() / .70f).coerceIn(.46f, 1.3f)

    fun point(path: SprayPath): V = when (path) {
        SprayPath.ARC_START -> origin - tangent * (.084f * scale) + bend * (.025f * scale)
        SprayPath.ARC_END -> origin + tangent * (.084f * scale) + bend * (.025f * scale)
        SprayPath.FLOOR_LEFT -> origin - right * .11f
        SprayPath.FLOOR_RIGHT -> origin + right * .11f
        else -> origin
    }

    fun direction(path: SprayPath): V = when (path) {
        SprayPath.RISE -> (V.UP + tangent * .31f).normalize()
        SprayPath.REBOUND -> (V.UP * .38f - tangent).normalize()
        SprayPath.FLOOR_LEFT -> (V.UP * .12f - right).normalize()
        SprayPath.FLOOR_RIGHT -> (V.UP * .12f + right).normalize()
        SprayPath.GROUND, SprayPath.RADIAL -> V.UP
        SprayPath.ARC_START -> (tangent - bend * .61f).normalize()
        SprayPath.ARC_END -> (tangent + bend * .61f).normalize()
        SprayPath.ARC_MIDDLE -> tangent
        SprayPath.DRIVE -> drive
    }

    fun roll(direction: V) = atan2(V.dot(direction, up), V.dot(direction, right)) * 57.29578f
}
