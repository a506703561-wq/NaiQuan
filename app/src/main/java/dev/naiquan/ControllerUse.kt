package dev.naiquan

import com.pico.spatial.core.math.Vector3 as V

/** A tracked pose can belong to a controller lying on the table. Claim a side
 * only after pickup or touch, and release it when an independent hand returns.
 * Coordinates are metres in the same stationary space for all three points. */
internal class ControllerUse(private val preferTracked: Boolean = false) {
    private var anchor: V? = null
    private var lastPoint: V? = null
    private var anchorAt = 0L
    private var seenAt = 0L
    private var usedAt = 0L
    private var handAwaySince = 0L
    private var owned = false

    fun reset() {
        anchor = null
        lastPoint = null
        anchorAt = 0L
        seenAt = 0L
        usedAt = 0L
        handAwaySince = 0L
        owned = false
    }

    fun choose(point: V?, head: V, hand: V?, active: Boolean, now: Long): Boolean {
        if (now - seenAt !in 0L..79L) reset()
        // A short dropout keeps the source selected, never the missing pose.
        if (point == null || !reachable(point, head)) return owned
        val prior = lastPoint
        val gap = now - seenAt
        // Use the same distance and speed envelope as the punch detector.
        // A tracking correction must not count as picking up a resting pad.
        val jump = prior != null && !plausibleGloveStep(V.distance(point, prior), gap * .001f)
        lastPoint = point
        seenAt = now
        val origin = anchor
        val separation = hand?.let { V.distance(point, it) }
        // A lone noisy sample from an unattended pad cannot take over the
        // glove. Never make an already held controller wait for confirmation.
        val confirmed = owned || active || separation != null && separation <= .15f ||
            prior != null && origin != null && V.distance(prior, origin) >= .012f &&
            V.dot(prior - origin, point - origin) > 0f
        val moving = confirmed && !jump && origin != null &&
            V.distance(point, origin) >= if (owned) .012f else .028f
        if (origin == null || jump || moving || now - anchorAt > 310L) {
            anchor = point
            anchorAt = now
        }
        // A hand moving across the edge of the grip should not repeatedly
        // switch the input source, dropping guard and restarting the trial.
        val away = separation != null && separation > if (handAwaySince == 0L) .195f else .15f
        if (!away || active) handAwaySince = 0L
        else if (handAwaySince == 0L) handAwaySince = now
        val holding = owned && !jump && separation != null && separation <= .12f
        // In the ring a tracked controller is a complete glove, even when a
        // player comes in holding it still and camera hands are unavailable.
        // The mirror's independent hand/pad picker keeps its pickup policy.
        val trackedGrip = preferTracked && (separation == null || separation <= .15f)
        if (active || holding || trackedGrip || moving && !away) {
            usedAt = now
            owned = true
        }
        // A supported close palm can sustain a stationary guard. A bare hand
        // hovering over an unused controller cannot claim it in the first place.
        if (handAwaySince != 0L && now - handAwaySince >= (if (preferTracked) 350L else 115L) ||
            now - usedAt > if (hand != null) 1700L else 5000L) owned = false
        return owned
    }

    companion object {
        fun reachable(point: V, head: V): Boolean =
            V.distance(point, head) in .04f..1.44f && point.y - head.y in -1.31f..1.05f
    }
}
