package dev.naiquan

import kotlin.math.max
import kotlin.random.Random

/** Seconds from cast start. Only DODGE_START opens the ten scored windows. */
internal object RiftTiming {
    const val INVOKE = 1.34f
    const val NAME = 5.44f
    const val RISE = 6.78f
    const val ALTAR_READY = 10.15f
    const val SEAL_READY = 10.67f
    const val DODGE_START = 11.85f
    const val FIRST_CUT = 10.76f
    const val CUT_STEP = .083f
    // The final stroke is purely visual. These offsets begin after dodge ten.
    const val CHARGE = 1.55f
    const val STRIKE = 1.90f
    const val FINAL_DURATION = 2.85f
}

internal val TrailBoss.surgeTitle get() = when (this) {
    TrailBoss.RIFT -> "伏魔御厨子"
    TrailBoss.ORBIT -> "虚式·茈"
    TrailBoss.ECHO -> "咒力大炮"
}

/** Player responses only. The number of blades drawn by the shrine is cosmetic. */
internal val TrailBoss.surgeBeats get() = when (this) {
    TrailBoss.RIFT -> 10
    TrailBoss.ORBIT -> 10
    TrailBoss.ECHO -> EchoTiming.TARGET
}

/** The boss owns one continuous timeline. Poses, pressure waves, audio and
 * the player's deadline all use these seconds, independent of render rate. */
internal class BossSurge(val kind: TrailBoss, firstSide: Int = -1, seed: Int = 0,
                         val withRetreat:Boolean=false) {
    val title = kind.surgeTitle
    val windup = when (kind) {
        TrailBoss.RIFT -> RiftTiming.DODGE_START
        TrailBoss.ORBIT -> OrbitTiming.IMPACT
        TrailBoss.ECHO -> EchoTiming.FIRE
    }
    val beats = kind.surgeBeats
    val interval = when (kind) {
        TrailBoss.RIFT -> .90f
        TrailBoss.ORBIT -> .87f
        // Cosmetic pulses only. Scoring follows contacts, not these beats.
        TrailBoss.ECHO -> EchoTiming.WINDOW / EchoTiming.TARGET
    }
    val span = interval * beats
    private val first = if (firstSide > 0) 1 else -1
    private val dodges = if (kind == TrailBoss.RIFT)
        intArrayOf(first, -first, 0, first, -first, first, -first, 0, first, -first)
    else null
    // Shuffle once per cast, independently of the opponent's decision RNG.
    // Every trio contains one left, one right and one two-handed blast. The
    // next trio may never start with the previous pose, even after a miss.
    private val guardOrder = if (kind != TrailBoss.ORBIT) null else {
        val rng = Random(seed)
        val order = IntArray(beats)
        val trio = intArrayOf(-1, 0, 1)
        for (start in order.indices step trio.size) {
            do {
                trio.shuffle(rng)
            } while (start > 0 && trio[0] == order[start - 1])
            trio.copyInto(order, start, endIndex = minOf(trio.size, beats - start))
        }
        order
    }
    private var stop = windup + span
    private var lastAnswer = -100f
    private var lastPose = -100f
    private var lastStrike = -100f
    private var driveUntil = 0f
    val echoImpactAge get() = (age - lastStrike).coerceAtLeast(0f)
    // A fight owns the threshold hit immediately. Count in the footwork
    // before sample zero of the authored voice, effects and response track.
    // Standalone clip previews can still start exactly on that first sample.
    val retreatDuration=if(withRetreat)SurgeRetreat.DURATION else 0f
    private var elapsed = -retreatDuration.toDouble()
    val retreating get()=elapsed<0.0
    val retreatAge get()=retreatDuration+elapsed.toFloat().coerceAtMost(0f)
    var age = 0f
        private set
    val charge get() = (age / windup).coerceAtMost(1f)
    val releaseAge get() = age - windup
    val progress get() = (releaseAge / span).coerceIn(0f, 1f)
    val settling get() = age >= stop
    val finaleAge get() = age - stop
    val finaleDuration = if(kind==TrailBoss.RIFT)RiftTiming.FINAL_DURATION else 0f
    val splitting get() = settling && finaleAge<finaleDuration
    var depleted = false
    val failed get() = settling && !passed
    val outroDuration get() = if(failed && kind!=TrailBoss.RIFT) 2.05f else .85f
    val outro get() = ((finaleAge - finaleDuration) / outroDuration).coerceIn(0f, 1f)
    val done get() = age >= stop + finaleDuration + outroDuration
    val index get() = if (kind == TrailBoss.ECHO)
        (releaseAge / interval).toInt().coerceIn(0, beats - 1) else resolved.coerceAtMost(beats - 1)
    val beatProgress get() = if (settling) 1f else (releaseAge / interval - index).coerceIn(0f, 1f)
    /** A zero in the shrine pattern is a duck, never a neutral head. */
    fun dodgeAt(index: Int) = dodges?.get(index.coerceIn(0, dodges.lastIndex))
        ?: if (index % 2 == 0) first else -first
    val side get() = dodgeAt(index)
    /** Player-relative, -1 = left only, 1 = right only, 0 = both. */
    fun guardAt(index: Int): Int = guardOrder?.get(index.coerceIn(0, beats - 1)) ?: 0
    val guardSide get() = guardAt(index)
    fun guardHands(index: Int) = when (guardAt(index)) { -1 -> 1; 1 -> 2; else -> 3 }
    var successes = 0
        private set
    var resolved = 0
        private set
    val misses get() = resolved - successes
    var hitMask = 0L
        private set
    val passed get() = successes == beats
    // One shared gauge: pushing the opponent entirely off the lane wins.
    // A timeout resolves at once even though the contact still animates home.
    val playerShare get() = if(settling && !passed)0f else shareAt(successes.toFloat())
    fun shareAt(hits:Float)=EchoTiming.START+(1f-EchoTiming.START)*(hits/beats).coerceIn(0f,1f)
    var lastSuccess = false
        private set
    var lastHand = 0
        private set
    // EPS may accept a frame a fraction of a microsecond before the deadline.
    val answerAge get() = (age - lastAnswer).coerceAtLeast(0f)
    val ready get() = !depleted && when (kind) {
        TrailBoss.ECHO -> lastSuccess && answerAge <= EchoTiming.DRIVE
        else -> age - lastPose <= GRACE
    }

    private fun answer(accepted: Boolean, at: Float) {
        if (accepted) {
            hitMask = hitMask or (1L shl resolved)
            successes++
        }
        lastAnswer = at
        lastSuccess = accepted
        resolved++
    }

    private fun pose(c: Controls, stamp: Float) {
        if (!c.tracked || c.taunt) return
        if (kind == TrailBoss.RIFT) {
            val matched = if (side == 0) c.duck else !c.duck && c.leanSide == side
            if (matched) lastPose = stamp
        } else if (stamp >= windup) {
            // A tight cover and two separated raised fists are both valid
            // double guards. A held cover cannot solve a single-hand cue.
            val hands = if (c.cover) 3 else
                (if (c.leftGuard) 1 else 0) or (if (c.rightGuard) 2 else 0)
            if (hands == guardHands(index)) lastPose = stamp
        }
    }

    // Only the cast clock is frozen on tracking loss. A pending dodge or
    // guard still has its original 100 ms of tolerance in real time. Do not
    // carry it through a pause menu or erase already scored beats.
    fun interruptPose(gap: Float = Float.POSITIVE_INFINITY) {
        if (lastPose >= 0f) lastPose = if (gap > GRACE) -100f else lastPose - gap
    }

    fun step(dt: Float, input: Controls) {
        if (done || !dt.isFinite() || dt <= 0f) return
        if (!input.tracked) {
            interruptPose(dt)
            return
        }
        val c = if(depleted) EMPTY else input
        val start = elapsed.toFloat()
        elapsed += dt.toDouble()
        age = elapsed.toFloat().coerceAtLeast(0f)
        if (start >= stop || age < windup) return
        if (kind == TrailBoss.ECHO) {
            // Only actual glove contacts advance the clash. A held arm and a
            // merged pair are each at most one punch, never a stream of hits.
            if (!c.taunt) for (strike in c.strikes) {
                val contact = (age - strike.contactDelay.coerceIn(0f, .08f))
                if (strike.part == null || !contact.isFinite() || contact < windup ||
                    contact > stop + EPS || contact - lastStrike < .040f-EPS) continue
                lastStrike = contact
                // The counter-beam can absorb four punches at once and vents
                // one every 250 ms. Excess contacts still ripple the beam,
                // but cannot earn points or continue pushing after you stop.
                // Use measured time so delayed pairs and pauses stay fair.
                val until = max(driveUntil,contact) + EchoTiming.DRIVE
                if (until - contact > EchoTiming.BURST * EchoTiming.DRIVE + EPS) continue
                driveUntil = until
                lastHand = if (strike.left) -1 else 1
                answer(true, contact)
                // Motion may deliver two time-ordered contacts in a single
                // slow frame. Stop only after the final punch cancels the beam.
                if (passed) {
                    stop = minOf(age, stop)
                    break
                }
            }
            if (age + EPS >= stop && !passed) {
                lastSuccess = false
                lastAnswer = stop
                resolved = beats
            }
        } else {
            // Preserve ordered input around an impact. A late guard in the
            // same render interval cannot protect the preceding wave.
            var sample = 0
            while (resolved < beats) {
                val deadline = windup + interval * (resolved + 1)
                val until = minOf(age, deadline)
                if (kind == TrailBoss.ORBIT && c.guards.isNotEmpty()) {
                    while (sample < c.guards.size) {
                        val sub = c.guards[sample]
                        val stamp = start + sub.offset.coerceIn(0f, dt)
                        if (stamp > until + EPS) break
                        pose(sub.pose, stamp)
                        sample++
                    }
                } else if (deadline >= age - dt.coerceAtMost(.1f) - EPS) pose(c, until)
                if (age + EPS < deadline) break
                answer(deadline - lastPose <= GRACE, deadline)
                lastPose = -100f
                if (age <= deadline + EPS) break
            }
        }
        // An EPS deadline may have settled one sample before the exact
        // endpoint. Advance the internal clock as well as its visible copy,
        // otherwise the next delayed punch can reopen a settled beam.
        if (resolved == beats) {
            elapsed = max(elapsed, stop.toDouble())
            age = elapsed.toFloat()
        }
    }

    private companion object {
        val EMPTY = Controls()
        const val GRACE = .10f
        const val EPS = .00001f
    }
}
