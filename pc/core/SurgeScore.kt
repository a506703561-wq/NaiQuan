package dev.naiquan

import kotlin.math.pow

/** 24 kHz mono stems. The stereo field follows the cast. */
internal enum class SurgeTone { GONG, DRAW, SHEAR, ORBIT, JOIN, WAVE, DUET, RAY, GUARD, REPLY, MISS, BREAK, RUPTURE }

internal fun interface SurgeOutput {
    fun play(tone: SurgeTone, gain: Float, rate: Float, pan: Float)
}

/** Read the same clock and accepted answers as the scene. A repeated render, a resume
 * or an audio preference change must never re-trigger a beat already shown. */
internal class SurgeScore(private val output: SurgeOutput) {
    private var owner: BossSurge? = null
    private var charge = -1f
    private var launched = -1
    private var cut = -1
    private var successes = 0
    private var misses = 0
    private var ended = false

    fun advance(s: BossSurge, audible: Boolean) {
        if(s.retreating)return
        if (owner !== s) {
            owner = s
            charge = -1f
            launched = -1
            cut = -1
            successes = 0
            misses = 0
            ended = false
        }
        if (ended) return
        if (audible && s.releaseAge < 0f) windup(s)
        charge = s.charge
        if (s.kind == TrailBoss.RIFT && !s.settling) barrage(s, audible)
        if (s.releaseAge >= 0f && !s.settling) {
            if (launched != s.index) {
                // Never catch up missed pulses in a burst after an interruption.
                if (audible && s.beatProgress < .24f) when (s.kind) {
                    TrailBoss.RIFT -> {
                        // A low, centred warning means duck. The side steps
                        // keep their higher-pitched, spatialised sweeps.
                        val pitch = if (s.side == 0) .76f else 1.02f + s.index * .029f
                        output.play(SurgeTone.DRAW, .45f, pitch, .73f * s.side)
                    }
                    TrailBoss.ORBIT -> {
                        // The leading wave moves to the requested side before
                        // the impact. A two-handed warning stays centred.
                        val pan = .78f * s.guardSide
                        if (s.index == 0) output.play(SurgeTone.GONG, .31f, .73f, 0f)
                        output.play(SurgeTone.WAVE, .57f, 1f + .014f * (s.index % 3), pan)
                    }
                    TrailBoss.ECHO -> output.play(SurgeTone.RAY, .66f, .98f + .98f * s.successes / s.beats, 0f)
                }
                launched = s.index
            }
        }
        if (audible && s.answerAge < .16f) {
            // Resolution already selected the next guard. Keep the actual
            // explosion, hit or deflection on the side that just landed.
            val orbit = s.kind == TrailBoss.ORBIT
            val pan = if (orbit) .61f * s.guardAt(s.resolved - 1) else 0f
            if (s.successes > successes && s.lastSuccess) {
                val i = s.successes - 1
                when (s.kind) {
                    TrailBoss.RIFT -> output.play(SurgeTone.REPLY, .34f, NOTES[i], 0f)
                    TrailBoss.ORBIT -> {
                        // A two-arm brace absorbs a deeper, heavier impact.
                        val pitch = GUARD_RATES[i % GUARD_RATES.size]
                        if (pan == 0f) output.play(SurgeTone.GUARD, .86f, pitch * .87f, 0f)
                        else output.play(SurgeTone.GUARD, .76f, pitch, pan)
                    }
                    TrailBoss.ECHO -> output.play(SurgeTone.REPLY, .81f, ECHO_NOTES[i], s.lastHand * .25f)
                }
            } else if (s.misses > misses && !s.lastSuccess) {
                output.play(SurgeTone.MISS, if (orbit) .55f else .76f, if (orbit) .73f else .94f, pan)
            }
        }
        successes = s.successes
        misses = s.misses
        // In the shrine the tenth answer starts a separate PCM charge,
        // release and impact. Keep the victory chord out of that whole cut.
        if (s.settling && !s.splitting) {
            if (s.failed && s.kind != TrailBoss.RIFT) {
                // Delay until the compressed orb or losing beam actually bursts.
                if (s.finaleAge < SurgeFinish.BURST) return
                if (audible && s.finaleAge < SurgeFinish.BURST + .16f) {
                    val echo = s.kind == TrailBoss.ECHO
                    output.play(SurgeTone.RUPTURE, if (echo) 1f else .89f, if (echo) .88f else 1f, 0f)
                }
            } else if (audible && s.passed && s.outro < .20f) {
                val gain = when (s.kind) {
                    TrailBoss.RIFT -> .59f
                    TrailBoss.ORBIT -> .18f
                    TrailBoss.ECHO -> .74f
                }
                output.play(SurgeTone.BREAK, gain, 1f, 0f)
            }
            ended = true
        }
    }

    /** The transient peaks about 50–70 ms into the sound, as the slash passes
     * the player. Keep strong directional information exclusive to DRAW.
     * Consume muted cuts too, and never replay a backlog of missed swishes. */
    private fun barrage(s: BossSurge, audible: Boolean) {
        val elapsed = s.age - (RiftTiming.FIRST_CUT + .035f)
        if (elapsed < 0f) return
        val next = (elapsed / RiftTiming.CUT_STEP).toInt()
        if (next <= cut) return
        cut = next
        if (!audible || elapsed - next * RiftTiming.CUT_STEP > .055f) return
        // Leave room for the final response before SurgeSounds clears the pool.
        if (s.span - s.releaseAge < .12f) return
        val level = when {
            s.releaseAge < 0f -> .77f
            s.beatProgress < .38f || s.beatProgress > .82f -> .47f
            else -> 1f
        }
        val i = next % CUT_GAIN.size
        output.play(SurgeTone.SHEAR, .68f * (if (next == 0) .31f else CUT_GAIN[i] * level),
            CUT_RATE[i], if (i % 2 == 0) .12f else -.12f)
    }

    private fun windup(s: BossSurge) {
        fun crosses(p: Float) = charge < p && s.charge >= p && s.charge - p < .08f
        when (s.kind) {
            TrailBoss.RIFT -> {
                // Leave both spoken phrases clear, then accent the rising
                // foundation and the last metallic clasp under the choir.
                fun at(t: Float) = crosses(t / s.windup) && s.age - t < .10f
                if (at(0f)) output.play(SurgeTone.GONG, .12f, .99f, 0f)
                if (at(3.69f)) output.play(SurgeTone.GONG, .11f, 1.13f, 0f)
                if (at(RiftTiming.RISE + 1.12f)) output.play(SurgeTone.GONG, .17f, 1.23f, 0f)
                if (at(RiftTiming.ALTAR_READY + .03f)) output.play(SurgeTone.JOIN, .27f, 1.84f, 0f)
                if (at(RiftTiming.FIRST_CUT)) output.play(SurgeTone.GONG, .21f, .96f, 0f)
            }
            TrailBoss.ORBIT -> {
                // Leave the consonants of the recorded invocation clear. The
                // last rising transient peaks in the pause before the name.
                fun at(t: Float) = crosses(t / s.windup) && s.age - t < .10f
                if (at(.03f)) output.play(SurgeTone.ORBIT, .123f, .79f, -.87f)
                if (at(OrbitTiming.AZURE)) output.play(SurgeTone.ORBIT, .113f, 1.18f, .87f)
                if (at(OrbitTiming.SCARLET)) output.play(SurgeTone.ORBIT, .127f, .98f, -.78f)
                if (at(4.85f)) output.play(SurgeTone.ORBIT, .116f, 1.24f, .50f)
                if (at(OrbitTiming.MERGE - .77f)) output.play(SurgeTone.ORBIT, .165f, 1.33f, -.15f)
                if (at(OrbitTiming.MERGE - .64f)) output.play(SurgeTone.ORBIT, .156f, 1.36f, .15f)
                if (at(OrbitTiming.MERGE)) output.play(SurgeTone.JOIN, .238f, 1.02f, 0f)
                if (at(OrbitTiming.PINCH + .04f)) output.play(SurgeTone.ORBIT, .177f, 1.53f, -.08f)
                if (at(OrbitTiming.FIRE - 1.51f)) output.play(SurgeTone.DRAW, .293f, .91f, 0f)
                if (at(OrbitTiming.FIRE)) {
                    output.play(SurgeTone.SHEAR, .33f, 1.47f, -.09f)
                    output.play(SurgeTone.RAY, .54f, .98f, 0f)
                }
            }
            TrailBoss.ECHO -> {
                if (crosses(0f)) output.play(SurgeTone.DUET, .61f, .80f, -.44f)
                if (crosses(.17f)) output.play(SurgeTone.DUET, .62f, 1.07f, .54f)
                if (crosses(.36f)) output.play(SurgeTone.DUET, .61f, 1.18f, -.25f)
                if (crosses(.59f)) output.play(SurgeTone.DUET, .64f, 1.32f, .28f)
                if (crosses(.74f)) output.play(SurgeTone.DUET, .58f, 1.61f, 0f)
                if (crosses(.81f)) output.play(SurgeTone.DRAW, .56f, 1.10f, 0f)
            }
        }
    }

    private companion object {
        // Three to four tails overlap at 12 cuts/s. Let the accent travel
        // across successive bursts instead of forcing an audible metronome.
        val CUT_GAIN = floatArrayOf(.21f, .12f, .091f, .25f, .11f, .18f, .14f, .094f, .22f, .12f, .16f)
        val CUT_RATE = floatArrayOf(1.17f, 1.43f, 1.28f, 1.06f, 1.54f, 1.11f, 1.34f, 1.47f, 1.02f, 1.35f, 1.26f)
        val NOTES = floatArrayOf(.75f, .842f, .9449f, 1f, 1.124f, 1.26f, 1.414f, 1.5f, 1.68f, 1.782f)
        val GUARD_RATES = floatArrayOf(1f, 1.085f, .953f, 1.041f, .923f, 1.073f, .981f)
        // Keep the original 15-semitone climb across the entire punch target.
        val ECHO_NOTES = FloatArray(EchoTiming.TARGET) { i ->
            2f.pow((15f * i / (EchoTiming.TARGET - 1) - 5f) / 12f)
        }
    }
}
