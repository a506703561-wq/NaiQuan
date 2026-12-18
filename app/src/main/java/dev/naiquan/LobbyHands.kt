package dev.naiquan

import com.pico.spatial.core.math.Vector3
import kotlin.math.abs

internal enum class LobbyGesture { HEAD, POKE, PAT, WAVE, HEART }

internal class LobbyHand(
    val palm: Vector3, val tip: Vector3?, val thumb: Vector3?,
    val open: Boolean, val pointing: Boolean
)

/** Only consumes fresh, measured hands outside button surfaces. */
internal class LobbyHands {
    private val leftWave = Wave()
    private val rightWave = Wave()
    private var last = 0L
    private var candidate: LobbyGesture? = null
    private var entered = 0L
    private var fired = false
    private var quietUntil = 0L
    private var lastContact = 0L

    fun reset() {
        leftWave.reset()
        rightWave.reset()
        last = 0L
        candidate = null
        fired = false
        quietUntil = 0L
        lastContact = 0L
    }

    fun observe(now: Long, left: LobbyHand?, right: LobbyHand?, head: Vector3, axis: Vector3,
                forehead: Vector3, belly: Vector3, size: Float): LobbyGesture? {
        if (now <= last) return null
        if (now - last > 120L) {
            leftWave.reset()
            rightWave.reset()
            candidate = null
        }
        last = now
        val scale = size.coerceIn(.65f, 1.25f)
        fun touch(hand: LobbyHand?): LobbyGesture? {
            if (hand == null) return null
            val tip = hand.tip
            if (hand.pointing && tip != null) {
                val toHead = Vector3.distance(tip, forehead)
                val toBelly = Vector3.distance(tip, belly)
                if (toBelly < toHead && toBelly < .13f * scale + .035f) return LobbyGesture.POKE
                if (toHead < .135f * scale + .035f) return LobbyGesture.HEAD
            }
            if (hand.open) {
                // Fingertips often overlap the face when an open palm pats the belly.
                val toBelly = Vector3.distance(hand.palm, belly)
                val toHead = Vector3.distance(hand.palm, forehead)
                if (toBelly < toHead && toBelly < .16f * scale + .05f) return LobbyGesture.PAT
                if (toHead < .16f * scale + .04f ||
                    tip != null && Vector3.distance(tip, forehead) < .13f * scale + .035f)
                    return LobbyGesture.HEAD
            }
            return null
        }

        val gesture = when {
            heart(left, right, head, axis) -> LobbyGesture.HEART
            else -> touch(left) ?: touch(right)
        }
        if (gesture == null) {
            candidate = null
            if (now - lastContact > 140L) fired = false
            val wavingLeft = leftWave.move(left, head, axis, now)
            val wavingRight = rightWave.move(right, head, axis, now)
            if (now < quietUntil || !wavingLeft && !wavingRight) return null
            quietUntil = now + 850L
            return LobbyGesture.WAVE
        }
        leftWave.reset()
        rightWave.reset()
        lastContact = now
        if (candidate != gesture) {
            candidate = gesture
            entered = now
        }
        val dwell = when (gesture) {
            LobbyGesture.HEART -> 125L
            LobbyGesture.PAT -> 24L
            else -> 42L
        }
        if (fired || now < quietUntil || now - entered < dwell) return null
        fired = true
        quietUntil = now + 360L
        return gesture
    }

    private fun heart(left: LobbyHand?, right: LobbyHand?, head: Vector3, axis: Vector3): Boolean {
        val li = left?.tip ?: return false
        val ri = right?.tip ?: return false
        val lt = left.thumb ?: return false
        val rt = right.thumb ?: return false
        // Two close fists, a clap and crossed wrists cannot stand in for the
        // top and bottom of a heart. Check the four fingertips independently.
        val span = Vector3.dot(right.palm - left.palm, axis)
        if (span !in .078f.. .32f || abs(left.palm.y - right.palm.y) > .11f) return false
        if (Vector3.distance(li, ri) > .074f || Vector3.distance(lt, rt) > .082f) return false
        val top = (li + ri) * .5f
        val bottom = (lt + rt) * .5f
        val gap = top - bottom
        if (gap.y !in .027f.. .172f || gap.length() > .19f || abs(Vector3.dot(gap, axis)) > .064f) return false
        if (top.y - head.y !in -.56f.. .19f || Vector3.distance(head, top) > .86f) return false
        return Vector3.dot(li - left.palm, axis) > .018f && Vector3.dot(right.palm - ri, axis) > .018f
    }

    /** Require an open hand and two deliberate reversals, not sign changes from jitter. */
    private class Wave {
        private var previous: Vector3? = null
        private var extrema = 0f
        private var position = 0f
        private var direction = 0
        private var legs = 0
        private var since = 0L
        fun reset() {
            previous = null
            position = 0f
            extrema = 0f
            direction = 0
            legs = 0
        }
        fun move(hand: LobbyHand?, head: Vector3, axis: Vector3, now: Long): Boolean {
            if (hand == null || !hand.open || hand.palm.y - head.y !in -.26f.. .38f) {
                reset()
                return false
            }
            val relative = hand.palm - head
            val old = previous
            if (old == null || now - since > 1050L || Vector3.distance(relative, old) > .145f) {
                reset()
                previous = relative
                since = now
                return false
            }
            previous = relative
            position += Vector3.dot(relative - old, axis)
            if (direction > 0 && position > extrema || direction < 0 && position < extrema)
                extrema = position
            val distance = position - extrema
            if (abs(distance) < .065f) return false
            direction = if (distance > 0f) 1 else -1
            extrema = position
            legs++
            if (legs < 3) return false
            reset()
            return true
        }
    }
}
