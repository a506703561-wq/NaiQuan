package dev.naiquan

import com.pico.spatial.core.math.Vector3
import kotlin.math.min

/** Relate the rendered opponent to the player's calibrated forward reach.
 * Leave guard space and the extra travel of a retreat one-to-one. Never feed
 * a projected hand back into the velocity, power, retraction or charge gates. */
internal object GloveReach {
    private const val GUARD = .42f

    fun displayDepth(z: Float, reach: Float, offset: Float): Float {
        val start = reach * GUARD
        if (z <= start || reach <= 0f || offset <= 0f || !offset.isFinite()) return z
        return if (z >= reach) z + offset else z + (z - start) * (offset / (reach - start))
    }

    fun measuredDepth(z: Float, reach: Float, offset: Float): Float {
        val start = reach * GUARD
        if (z <= start || reach <= 0f || offset <= 0f || !offset.isFinite()) return z
        return if (z >= reach + offset) z - offset
        else start + (z - start) * ((reach - start) / (reach + offset - start))
    }
}

/** Keep the latest pose and all discrete input edges in capture order. */
internal fun Controls.afterSample(earlier: Controls?): Controls {
    if (earlier == null || !tracked || !earlier.tracked) return this
    if (earlier.strikes.isEmpty() && earlier.shake == 0 && !earlier.feint) return this
    return copy(strikes = earlier.strikes + strikes, feint = earlier.feint || feint,
        shake = if (shake != 0) shake else earlier.shake)
}

/** Red rings and charged moving marks accept either hand. A sequence names
 * the striking glove explicitly and must pause rather than skip that glove. */
internal val Follow.eitherHand get() = this == Follow.RUSH || this == Follow.TARGET

internal val Part.isFlank get() = this == Part.LEFT || this == Part.RIGHT

/** Ground markers use metres on the fighter; airborne markers use the
 * viewing angle as their distance changes through the launch. */
internal fun Part.redRingAimed(depth: Float, error: Float, eyes: Boolean, size: Float,
                               airborne: Boolean): Boolean {
    if (!depth.isFinite() || !error.isFinite() || error < 0f) return false
    if (airborne) {
        if (!isFlank) return AirPunch.aimed(depth, error, eyes)
        return depth > .1f && error <= depth * (if (eyes) .205f else .255f)
    }
    val tolerance = if (isFlank) (if (eyes) .225f else .255f) else (if (eyes) .145f else .175f)
    return depth > 0f && error < size * tolerance
}

/** Only the glove named by a sequence cue is required. A free-hand cue can
 * use either provider. An unspecified two-handed action still needs both. */
internal fun Follow.hasInput(left: HandPoint?, right: HandPoint?, cueLeft: Boolean?): Boolean = when {
    eitherHand -> left != null || right != null
    this == Follow.SEQUENCE && cueLeft != null -> if (cueLeft) left != null else right != null
    else -> left != null && right != null
}

/** Reacquiring tracking at full extension must not deliver a free strike.
 * A mixed pair may have been measured on different ticks of this same frame. */
internal fun Follow.returned(left: HandPoint?, right: HandPoint?, reach: Float,
                             frameSides: Int, pairFresh: Boolean, cueLeft: Boolean? = null,
                             arcCue: Punch? = null): Boolean {
    // A hook or uppercut can enter the camera at almost full extension.
    // This only unlocks a new baseline. Motion clears the previous path
    // and the detector still requires another measured pose to score.
    if (this == Follow.SEQUENCE && cueLeft != null &&
        (arcCue == Punch.HOOK || arcCue == Punch.UPPER)) {
        val p = if (cueLeft) left else right
        val side = if (cueLeft) 1 else 2
        if (frameSides and side != 0 && p != null && p.measured && p.closed && !p.overKey) return true
    }
    fun ready(p: HandPoint?) = p != null && !p.held && !p.reacquired && !p.overKey && p.z < reach * .71f
    val l = frameSides and 1 != 0 && ready(left)
    val r = frameSides and 2 != 0 && ready(right)
    return when {
        eitherHand -> l || r
        this != Follow.SEQUENCE -> false
        cueLeft == true -> l
        cueLeft == false -> r
        else -> pairFresh && ready(left) && ready(right)
    }
}

/** Keep the turn of a fast jab even if it happens entirely between scene frames.
 * The SDK callback only hands off references. All transforms stay on the scene thread. */
internal class GloveSamples<T : Any>(private val capacity: Int = 6) {
    class Sample<T>(val data: T, val time: Long)
    private val pending = ArrayDeque<Sample<T>>(capacity)
    // Polling and callbacks may report the same SDK instance out of order.
    // Compare identity only. A new observation at the same position is valid.
    private val recent = arrayOfNulls<Any>(capacity)
    private var next = 0
    private var lastTime = Long.MIN_VALUE

    @Synchronized fun offer(data: T, now: Long) {
        if (now < lastTime || recent.any { it === data }) return
        recent[next] = data
        next = (next + 1) % capacity
        lastTime = now
        if (pending.size == capacity) pending.removeFirst()
        pending.addLast(Sample(data, now))
    }

    @Synchronized fun drain(into: MutableList<Sample<T>>, latest: T, now: Long) {
        into.clear()
        // latestData can already contain the peak while the callback for the
        // preceding sample is still queued. Keep both, in measurement order.
        offer(latest, now)
        while (pending.isNotEmpty()) {
            val sample = pending.removeFirst()
            if (now - sample.time < 80L) into.add(sample)
        }
    }

    // Late render reads must not consume the next scene tick's measured stroke.
    @Synchronized fun preview(latest: T, now: Long): Sample<T>? {
        offer(latest, now)
        return pending.lastOrNull()?.takeIf { now - it.time < 40L }
    }

    @Synchronized fun clear() {
        pending.clear()
        recent.fill(null)
        next = 0
        lastTime = Long.MIN_VALUE
    }
}

/** A single off-path point can be followed by a normally moving fist. Accept
 * the measured return only if it is much closer to the old path than to the
 * suspect position. A confirmed jump must start a new trajectory. */
internal fun continuesAfterSpike(old: Vector3, rejected: Vector3, next: Vector3, elapsedMs: Long): Boolean {
    val travel = Vector3.distance(old, next)
    if (travel <= .030f) return true
    if (elapsedMs !in 1L..35L || travel > min(.14f, .010f + .009f * elapsedMs)) return false
    val separation = Vector3.distance(rejected, next)
    return separation > travel + .020f && separation >= .6f * Vector3.distance(old, rejected)
}

/** Render-only extrapolation. Neither the hit detector nor calibration receives this offset. */
internal fun gloveLead(distance: Float, spanMs: Long, ageMs: Long,
                       alongPrevious: Float = 0f): Float {
    if (spanMs !in 5L..48L || distance !in .008f.. .34f || ageMs !in 0L..59L ||
        !alongPrevious.isFinite()) return 0f
    val speed = distance * 1000f / spanMs
    if (speed !in .45f..12f) return 0f

    // A 120 Hz stream missing three samples is already stale. Also limit the
    // influence of an old average measured across a long acquisition gap.
    val fadeStart = (spanMs * 3 / 2).coerceIn(14L, 30L)
    val fadeEnd = (spanMs * 3).coerceIn(34L, 60L)
    if (ageMs >= fadeEnd) return 0f
    val freshness = min(1f, (fadeEnd - ageMs).toFloat() / (fadeEnd - fadeStart))
    val reliability = min(1f, 32f / spanMs)
    val strength = min(1f, (speed - .45f) / .9f)

    // Give a sustained jab more lead than a first sample or a change of
    // direction. Never magnify a short, noisy interval into several strokes.
    val agreement = if (alongPrevious > speed) speed / alongPrevious else (alongPrevious / speed).coerceAtLeast(0f)
    val drive = agreement * ((speed - 1.35f) / 1.65f).coerceIn(0f, 1f)
    val horizon = min(13L + ageMs, 25L) + drive * 7f
    var fraction = min(horizon / spanMs, 1.3f + drive * .55f)

    // The measured velocity is the mean over the last interval. Estimate its
    // value at the end, integrate braking only up to rest, and never predict a
    // reversal. A real retract immediately provides its own measured direction.
    if (alongPrevious > speed) {
        val loss = (alongPrevious - speed) / speed
        val endSpeed = 1f - .5f * loss
        if (endSpeed <= 0f) return 0f
        val t = min(fraction, endSpeed / loss)
        fraction = t * (endSpeed - .5f * loss * t)
    }
    return min((.052f + drive * .023f) / distance, fraction) *
        strength * freshness * reliability * reliability
}

/** Wrist-relative curl is preferred. Occlusion fallbacks require a directly
 * observed palm and the same finger's joints, all from this sample. */
internal fun gloveCurl(wrist: Vector3?, palm: Vector3?, base: Vector3?, tip: Vector3?,
                       middle: Vector3?, distal: Vector3?): Float? {
    if (base == null) return null
    if (tip != null) {
        val finger = Vector3.distance(base, tip)
        if (finger !in .009f.. .14f) return null
        val span = palm?.let { Vector3.distance(it, tip) }
        if (span != null && span !in .004f.. .205f) return null
        if (wrist != null) {
            val bone = Vector3.distance(wrist, base)
            if (bone in .035f.. .16f) {
                val length = Vector3.distance(wrist, tip)
                return if (length in .018f.. .27f) length / bone else null
            }
        }
        // No wrist. Project the observed finger along the palm-to-knuckle
        // axis. A finger folding back towards the palm and a finger pointing
        // away score on opposite sides of the grip hysteresis band.
        if (palm == null || span == null) return null
        val knuckle = Vector3.distance(palm, base)
        if (knuckle !in .018f.. .085f) return null
        val along = (span * span - knuckle * knuckle - finger * finger) / (2f * knuckle * finger)
        return when {
            span <= .073f && along < .22f -> 1.35f
            span >= .075f && along > .55f && finger > .041f -> 1.78f
            else -> null
        }
    }
    // A hidden fingertip is common in a fist. Require an actual fold at
    // the middle joint with the distal joint returning towards the palm.
    // A shortened straight finger cannot create a fist or an open-palm dash.
    if (palm == null || middle == null || distal == null) return null
    val first = Vector3.distance(base, middle)
    val second = Vector3.distance(middle, distal)
    if (first !in .014f.. .069f || second !in .008f.. .05f) return null
    val chord = Vector3.distance(base, distal)
    val end = Vector3.distance(palm, distal)
    return if (chord in .012f..(.84f * (first + second)) && end in .009f.. .078f &&
        end < Vector3.distance(palm, middle)) 1.35f else null
}

internal class GloveGrip {
    var closed = false
        private set
    var open = false
        private set
    var uncertain = false
        private set
    var pointing = false
        private set
    private var lastCurl = 0L
    private var lastPoint = 0L

    fun reset() {
        closed = false
        open = false
        uncertain = false
        pointing = false
        lastCurl = 0L
        lastPoint = 0L
    }

    fun read(index: Float?, middle: Float?, ring: Float?, now: Long, fast: Boolean = false,
             indexSpan: Float? = null) {
        // A missing finger never creates a closed fist or a dash. A known curled
        // fist can stay closed through a few frames of self-occlusion.
        val curl = if (middle != null && ring != null) (middle + ring) * .5f else middle ?: ring
        val threshold = if (closed) 1.60f else 1.46f
        val extendedMiddle = middle != null && middle >= 1.68f
        val extendedRing = ring != null && ring >= 1.68f
        val released = extendedMiddle && extendedRing ||
            index != null && index >= 1.68f && (extendedMiddle || extendedRing)
        val folded = curl != null && curl < threshold && !extendedMiddle && !extendedRing
        if (folded) lastCurl = now
        val grace = when {
            curl == null -> 80L
            fast -> 65L
            else -> 45L
        }
        closed = folded || closed && !released && now - lastCurl in 0L until grace
        uncertain = closed && !folded
        val extended = if (open) 1.53f else 1.63f
        open = !closed && index != null && middle != null && ring != null &&
            minOf(index, middle, ring) >= extended
        // A clear point must block a strike before the fingertip reaches a
        // menu key. A brief loss of the other fingers cannot turn it into a jab.
        val curled = min(middle ?: Float.MAX_VALUE, ring ?: Float.MAX_VALUE)
        val point = indexSpan != null && curled < 1.60f &&
            (if (index == null) indexSpan > .095f else indexSpan > .070f && index > 1.57f)
        if (point) lastPoint = now
        // The proximal joint may be hidden after a tap while the actual
        // fingertip is already tucked against the palm.
        val tucked = if (index != null) index < 1.46f else indexSpan != null && indexSpan in .004f.. .055f
        pointing = point || pointing && !open && !tucked &&
            (index == null && folded || now - lastPoint in 0L until 65L)
    }
}

/**
 * Match the glove pad to the wearer's closed metacarpals. The authored pad is
 * centred 26 mm ahead of the model origin, rendered at 0.91 scale. Persist only
 * one bounded correction per hand. Keep hit velocity and reach on measured palms.
 */
internal class GloveMount(saved: Float) {
    private var offset = saved.takeIf { it in -.014f.. .022f }
    private val samples = FloatArray(128)
    private var count = 0
    private var measuring = false
    private var distance = 0f
    private var direction = Vector3.ZERO
    private var aligned = false
    val ready get() = offset != null
    val requested get() = measuring || ready
    val canSample get() = measuring && distance > 0f
    val enough get() = count >= 12

    fun begin() {
        count = 0
        measuring = true
        clearDirection()
    }
    fun cancel() {
        count = 0
        measuring = false
    }
    fun clearDirection() {
        distance = 0f
        direction = Vector3.ZERO
        aligned = false
    }
    fun observe(axis: Vector3?) {
        distance = axis?.length() ?: 0f
        if (axis == null || distance !in .012f.. .078f) {
            distance = 0f
            // The wrist may still supply a usable centre while the knuckle
            // is hidden. Release its old correction instead of pinning it.
            if (aligned) direction = if (direction.length() < .04f) Vector3.ZERO else direction * .68f
            return
        }
        val observed = axis / distance
        // Only smooth the tiny model offset. Keep the actual palm and the
        // calibration samples untouched. A bad joint cannot flip a 22 mm
        // correction to the opposite side of the hand in one frame.
        direction = if (!aligned || !ready) observed else {
            val delta = observed - direction
            direction + delta * min(.72f, .46f / delta.length().coerceAtLeast(.46f))
        }
        aligned = true
    }
    fun capture() {
        if (measuring && distance > 0f) samples[count++ % samples.size] = distance
    }
    fun finish(): Float? {
        val n = min(count, samples.size)
        offset = if (n >= 12) {
            samples.sort(0, n)
            (samples[n / 2] - .026f * .91f).coerceIn(-.014f, .022f)
        } else null
        cancel()
        return offset
    }
    fun place(center: Vector3): Vector3 = offset?.let { center + direction * it } ?: center
}
