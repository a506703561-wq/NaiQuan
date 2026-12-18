package dev.naiquan

import kotlin.math.*

/** Two read-only panels track the viewing direction, never the opponent's
 * recoil. A little damping absorbs quick head jitter while the angular cap
 * keeps both panels in view after a fast turn. All angles are radians. */
internal class BattleLayout {
    companion object {
        const val OFFSET = .482f // centre 27.6 degrees from straight ahead
        const val WIDTH = .338f // 342 dp attachment, 320 dp of visible content
        const val LIMIT = .058f
    }
    var yaw = 0f; private set
    var pitch = 0f; private set
    var radius = .73f; private set
    private var last = Float.NaN

    fun reset() { last = Float.NaN }

    fun update(heading: Float, elevation: Float, distance: Float, now: Float) {
        val dt = now - last
        val snap = !dt.isFinite() || dt < 0f || dt > .18f
        last = now
        val decay = if (snap) 0f else exp(-dt * 15f)
        val delta = yaw - heading
        yaw = heading + (atan2(sin(delta), cos(delta)) * decay).coerceIn(-LIMIT, LIMIT)
        val target = elevation.coerceIn(-1.10f, 1.10f) + .056f
        pitch = target + ((pitch - target) * decay).coerceIn(-LIMIT, LIMIT)
        // The larger part of the chest must stay behind the status plane
        // even when a tall rival leaps toward the player in the introduction.
        val range = (distance * .70f).coerceIn(.55f, .79f)
        radius = if (snap) range else minOf(range + .045f,
            range + (radius - range) * exp(-dt * 6f))
    }
}

internal val Phase.hasSideVitals get() = this == Phase.INTRO || this == Phase.FIGHT ||
    this == Phase.BARRAGE || this == Phase.FINISH
