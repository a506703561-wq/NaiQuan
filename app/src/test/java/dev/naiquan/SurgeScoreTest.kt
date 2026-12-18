package dev.naiquan

import org.junit.Assert.*
import org.junit.Test

class SurgeScoreTest {
    private data class Sound(val tone: SurgeTone, val rate: Float, val pan: Float, val time: Float, val level: Float)
    private class Sequence(val s: BossSurge) {
        val played = mutableListOf<Sound>()
        private val score = SurgeScore { tone, level, rate, pan ->
            assertTrue(level in .01f..1f && rate in .5f..2f && pan in -1f..1f)
            played += Sound(tone, rate, pan, s.age, level)
        }
        fun samples(tone: SurgeTone) = played.filter { it.tone == tone }
        fun frame(dt: Float, input: Controls, enabled: Boolean = true) {
            s.step(dt, input)
            score.advance(s, enabled)
            // A repeated render of the same scene must consume no second edge.
            val size = played.size
            score.advance(s, enabled)
            assertEquals(size, played.size)
        }
    }

    @Test fun shrineRisesAndLocksBeforeTheUnscoredOpeningVolley() {
        val run = Sequence(BossSurge(TrailBoss.RIFT))
        repeat(((run.s.windup - .01f) * 100).toInt()) { run.frame(.01f, Controls()) }
        val gongs = run.samples(SurgeTone.GONG)
        val rise = gongs.filter { it.time < RiftTiming.ALTAR_READY }
        assertEquals(3, rise.size)
        assertTrue(rise.zipWithNext().all { (a, b) -> a.rate < b.rate })
        assertTrue(rise.none { it.time in 1.2f..3.08f || it.time in 5.44f..7.58f })
        val clasp = run.samples(SurgeTone.JOIN).single()
        assertTrue(clasp.time > RiftTiming.ALTAR_READY)
        assertTrue(clasp.time + .83f / clasp.rate < RiftTiming.FIRST_CUT - .10f)
        assertEquals(RiftTiming.FIRST_CUT, gongs.last().time, .011f)
        val cuts = run.samples(SurgeTone.SHEAR)
        assertTrue(cuts.size >= 4)
        assertTrue(cuts.first().level > cuts[3].level && cuts[3].level > cuts[2].level)
        assertTrue(run.played.all { it.tone in setOf(SurgeTone.GONG, SurgeTone.JOIN, SurgeTone.SHEAR) })
        assertEquals(0, run.s.resolved)
    }

    @Test fun tenDirectionalWarningsAndRepliesAreIndependentOfTheBladeTrain() {
        for (hz in listOf(30, 72, 90, 120)) {
            val run = Sequence(BossSurge(TrailBoss.RIFT, 1))
            val duration = run.s.windup + run.s.span
            val directions = mutableListOf<Int>()
            repeat(((duration + RiftTiming.FINAL_DURATION + 1f) * hz).toInt()) {
                val side = run.s.side
                if (!run.s.settling && directions.size == run.s.index) directions += side
                run.frame(1f / hz, Controls(leanSide = side, lean = side != 0, duck = side == 0))
            }
            val moves = run.samples(SurgeTone.DRAW)
            val cuts = run.samples(SurgeTone.SHEAR)
            val replies = run.samples(SurgeTone.REPLY)
            assertEquals(10, moves.size)
            assertEquals(10, replies.size)
            assertTrue(replies.zipWithNext().all { (a, b) -> a.rate < b.rate })
            val tolerance = 1f / hz + .001f
            for (i in moves.indices) {
                val start = run.s.windup + run.s.interval * i
                assertEquals(start, moves[i].time, tolerance)
                assertEquals(start + run.s.interval, replies[i].time, tolerance)
                assertEquals(.73f * directions[i], moves[i].pan, .001f)
                assertEquals(directions[i] == 0, moves[i].rate < .90f)
            }
            assertEquals(setOf(-1, 0, 1), directions.toSet())
            assertTrue(cuts.size > moves.size * 10)
            for ((i, cut) in cuts.withIndex()) {
                assertEquals(RiftTiming.FIRST_CUT + .035f + i * RiftTiming.CUT_STEP, cut.time, tolerance)
                assertTrue(kotlin.math.abs(cut.pan) < .2f)
                if (cut.time >= run.s.windup) assertTrue(cut.level < moves.first().level * .4f)
            }
            assertTrue(cuts.last().time < duration && cuts.last().time > duration - .4f)
            assertTrue(run.samples(SurgeTone.MISS).isEmpty())
            val chord = run.samples(SurgeTone.BREAK).single()
            assertEquals(duration + RiftTiming.FINAL_DURATION, chord.time, tolerance)
            assertTrue(run.played.none { it.time > replies.last().time && it.time < chord.time })
        }
    }

    @Test fun mutedShrineDoesNotReplayBladesAndOnlyMissedDodgesSoundFailures() {
        val run = Sequence(BossSurge(TrailBoss.RIFT))
        repeat(((run.s.windup + .10f) * 100).toInt()) { run.frame(.01f, Controls(), false) }
        repeat(50) { run.frame(.01f, Controls(tracked = false)) }
        assertTrue(run.played.isEmpty())
        repeat(((run.s.span + RiftTiming.FINAL_DURATION + 1f) * 100).toInt()) { run.frame(.01f, Controls()) }
        assertEquals(9, run.samples(SurgeTone.DRAW).size)
        assertEquals(10, run.samples(SurgeTone.MISS).size)
        assertTrue(run.samples(SurgeTone.GONG).isEmpty())
        assertTrue(run.samples(SurgeTone.SHEAR).zipWithNext().all { (a, b) ->
            b.time - a.time >= RiftTiming.CUT_STEP - .011f
        })
        assertTrue(run.samples(SurgeTone.REPLY).isEmpty())
        assertTrue(run.samples(SurgeTone.BREAK).isEmpty())
        assertTrue(run.samples(SurgeTone.RUPTURE).isEmpty())
    }

    @Test fun shrineSpeechAndSpatialCutUseDifferentSwitchesAndExactResumeSamples() {
        val s = BossSurge(TrailBoss.RIFT)
        assertEquals(350595, EchoTiming.sample(RiftMix.LINE_SECONDS))
        assertEquals(125685, EchoTiming.sample(RiftTiming.FINAL_DURATION))
        s.step(RiftTiming.NAME, Controls())
        assertEquals(.06f, RiftMix.background(s, voiced=true, effects=false, scored=false), .001f)
        assertEquals(1f, RiftMix.background(s, voiced=false, effects=true, scored=false), .001f)
        assertEquals(-1, RiftMix.finaleSample(s, true))
        s.step(s.windup+s.span-s.age, Controls())
        assertEquals(10,s.resolved)
        assertFalse(s.passed)
        assertEquals(0, RiftMix.finaleSample(s,true))
        s.step(1.4f, Controls())
        assertEquals(0f, RiftMix.background(s, voiced=false, effects=true, scored=false), .001f)
        assertEquals(1f, RiftMix.background(s, voiced=true, effects=false, scored=false), .001f)
        assertEquals(-1, RiftMix.finaleSample(s,false))
        assertEquals(61740, RiftMix.finaleSample(s,true))
        s.step(4f, Controls(tracked=false))
        assertEquals(61740, RiftMix.finaleSample(s,true))
        s.step(RiftTiming.CHARGE-s.finaleAge, Controls())
        assertEquals(68355, RiftMix.finaleSample(s,true))
        s.step(RiftTiming.STRIKE-s.finaleAge, Controls())
        assertEquals(83790, RiftMix.finaleSample(s,true))
        s.step(RiftTiming.FINAL_DURATION+.25f-s.finaleAge, Controls())
        assertEquals(-1, RiftMix.finaleSample(s,true))
        assertEquals(1f, RiftMix.background(s, voiced=true, effects=true, scored=false), .001f)
    }

    @Test fun shrineScoreAndArenaCrossfadeOnceAcrossOpeningAndOnceAfterImpact() {
        for (voiced in listOf(true,false)) {
            val s=BossSurge(TrailBoss.RIFT)
            fun gain()=RiftMix.background(s,voiced,effects=true,scored=true)
            s.step(RiftTiming.NAME, Controls())
            assertEquals(if(voiced) .06f else 1f,gain(),.001f)
            assertEquals(-1,RiftMix.scoreSample(s,true))
            s.step(RiftMix.SCORE_START-s.age,Controls())
            assertEquals(0,RiftMix.scoreSample(s,true))
            var last=gain()
            for(i in 1..1755){
                s.step(.01f,Controls())
                val v=gain()
                assertTrue(v in 0f..1f)
                assertTrue(kotlin.math.abs(v-last)<.017f)
                if(i<100)assertTrue(v<=last+.0001f)
                if(i in 100..1600)assertEquals(0f,v,.0001f)
                if(i>1600)assertTrue(v>=last-.0001f)
                last=v
            }
            assertEquals(1f,gain(),.001f)
            assertEquals(-1,RiftMix.scoreSample(s,true))
        }
    }

    @Test fun shrineMusicFollowsTheCastThroughTrackingLossAndMutedEffects() {
        val s=BossSurge(TrailBoss.RIFT)
        assertEquals(773955,EchoTiming.sample(RiftMix.SCORE_SECONDS))
        s.step(14f,Controls())
        assertEquals(7*44100,RiftMix.scoreSample(s,true))
        s.step(2f,Controls(tracked=false))
        assertEquals(7*44100,RiftMix.scoreSample(s,true))
        assertEquals(-1,RiftMix.scoreSample(s,false))
        s.step(2f,Controls())
        assertEquals(9*44100,RiftMix.scoreSample(s,true))
        assertEquals(0f,RiftMix.background(s,voiced=false,effects=false,scored=true),.001f)
        assertEquals(1f,RiftMix.background(s,voiced=true,effects=false,scored=false),.001f)
        s.step(s.windup+s.span+1.4f-s.age,Controls())
        assertTrue(RiftMix.scoreSample(s,true)>0)
        assertEquals(-1,RiftMix.finaleSample(s,false))
        assertEquals(0f,RiftMix.background(s,voiced=true,effects=true,scored=true),.001f)
    }

    @Test fun mutedFinalImpactNeverQueuesALateVictoryChord() {
        val run = Sequence(BossSurge(TrailBoss.RIFT))
        val s = run.s
        run.frame(s.windup, Controls())
        repeat(s.beats) {
            val side=s.side
            run.frame(s.interval, Controls(leanSide=side,lean=side!=0,duck=side==0))
        }
        assertTrue(s.passed && s.splitting)
        run.frame(RiftTiming.FINAL_DURATION + .02f, Controls(), false)
        run.frame(.02f, Controls())
        assertTrue(run.samples(SurgeTone.BREAK).isEmpty())
    }

    @Test fun orbitConvergesFiresThenResolvesEachGuardOnItsOriginalSide() {
        for (hz in listOf(30, 72, 90, 120)) {
            val s = BossSurge(TrailBoss.ORBIT)
            val run = Sequence(s)
            val dt = 1f / hz
            val tolerance = dt + .001f
            repeat(((s.windup + s.span + 1f) * hz).toInt()) {
                val side = s.guardSide
                run.frame(dt, Controls(leftGuard = side == -1, rightGuard = side == 1, cover = side == 0))
            }
            val orbit = run.samples(SurgeTone.ORBIT)
            assertTrue(orbit.first().pan < -.75f && orbit[1].pan > .75f)
            assertTrue(kotlin.math.abs(orbit.last().pan) < .20f)
            assertTrue(orbit.all { it.level < .2f })
            assertEquals(OrbitTiming.MERGE, run.samples(SurgeTone.JOIN).single().time, tolerance)
            assertEquals(OrbitTiming.FIRE, run.samples(SurgeTone.RAY).single().time, tolerance)
            val warnings = run.samples(SurgeTone.WAVE)
            val guards = run.samples(SurgeTone.GUARD)
            val blasts = run.samples(SurgeTone.GONG)
            assertEquals(10, warnings.size)
            assertEquals(10, guards.size)
            assertEquals(OrbitTiming.IMPACT, blasts.single().time, tolerance)
            assertTrue(guards.all { it.rate in .80f..1.09f })
            assertTrue(run.samples(SurgeTone.RUPTURE).isEmpty())
            for (i in warnings.indices) {
                assertEquals(s.windup + i * s.interval, warnings[i].time, tolerance)
                assertEquals(s.windup + (i + 1) * s.interval, guards[i].time, tolerance)
                assertEquals(.78f * s.guardAt(i), warnings[i].pan, .001f)
                assertEquals(.61f * s.guardAt(i), guards[i].pan, .001f)
                assertEquals(if (s.guardAt(i) == 0) .86f else .76f, guards[i].level, .001f)
            }
            assertTrue(run.samples(SurgeTone.MISS).isEmpty())
        }
    }

    @Test fun orbitDialogueFollowsTheFrozenSampleAndHonoursTheVoiceSwitch() {
        val s = BossSurge(TrailBoss.ORBIT)
        assertEquals(1f, OrbitMix.background(s, true), .001f)
        s.step(OrbitTiming.MERGE, Controls())
        val marker = EchoTiming.sample(s.age)
        assertEquals(.11f, OrbitMix.background(s, true), .001f)
        assertEquals(1f, OrbitMix.background(s, false), .001f)
        s.step(6f, Controls(tracked = false))
        assertEquals(marker, EchoTiming.sample(s.age))
        s.step(OrbitTiming.IMPACT - s.age, Controls())
        assertEquals(595350, EchoTiming.sample(s.age))
        assertEquals(.11f, OrbitMix.background(s, true), .001f)
        s.step(.36f, Controls())
        assertEquals(.555f, OrbitMix.background(s, true), .001f)
        s.step(.36f, Controls())
        assertEquals(1f, OrbitMix.background(s, true), .001f)
    }

    @Test fun repliesFollowConfirmedHandsAndAnEarlyBreakStopsTheTrain() {
        val run = Sequence(BossSurge(TrailBoss.ECHO))
        repeat(((run.s.windup + run.s.span + 1f) * 100).toInt()) { step ->
            val strikes = if (step % 25 == 0)
                listOf(Strike(Punch.JAB, Part.CHEST, step % 50 == 0)) else emptyList()
            run.frame(.01f, Controls(strikes))
        }
        val replies = run.samples(SurgeTone.REPLY)
        assertEquals(EchoTiming.TARGET, replies.size)
        assertTrue(replies.last().rate < 2f)
        assertTrue(replies.last().time - run.s.windup in 9.8f..10.1f)
        assertTrue(replies.zipWithNext().all { (a, b) -> a.rate < b.rate && a.pan * b.pan < 0f })
        assertEquals(replies.last().time, run.samples(SurgeTone.BREAK).single().time, .001f)
        assertTrue(run.samples(SurgeTone.RAY).all { it.time < replies.last().time })
        assertTrue(run.samples(SurgeTone.RUPTURE).isEmpty())
    }

    @Test fun failedOrbAndBeamBurstOnlyOnceAtCompressionEnd() {
        for (kind in listOf(TrailBoss.ORBIT, TrailBoss.ECHO)) {
            for (audible in listOf(true, false)) {
                val run = Sequence(BossSurge(kind))
                val s = run.s
                run.frame(s.windup + s.span, Controls())
                assertTrue(s.failed)
                run.frame(.50f, Controls())
                run.frame(.25f, Controls(tracked = false))
                assertTrue(run.samples(SurgeTone.RUPTURE).isEmpty())
                run.frame(.011f, Controls(), audible)
                run.frame(.02f, Controls())
                run.frame(1.5f, Controls())
                val bursts = run.samples(SurgeTone.RUPTURE)
                if (audible) assertEquals(s.windup + s.span + .51f, bursts.single().time, .002f)
                else assertTrue(bursts.isEmpty())
                assertTrue(run.samples(SurgeTone.BREAK).isEmpty())
            }
        }
    }

    @Test fun noCatchUpAfterMuteOrTrackingLossAndFailureIsDistinct() {
        val run = Sequence(BossSurge(TrailBoss.ORBIT))
        val s = run.s
        repeat(((s.windup + s.interval + .22f) * 100).toInt()) { run.frame(.01f, Controls(), false) }
        repeat(50) { run.frame(.01f, Controls(tracked = false)) }
        assertTrue(run.played.isEmpty())
        repeat(((s.span + 1f) * 100).toInt()) { run.frame(.01f, Controls()) }
        assertTrue(run.samples(SurgeTone.JOIN).isEmpty())
        assertTrue(run.samples(SurgeTone.RAY).isEmpty())
        assertEquals(9, run.samples(SurgeTone.MISS).size)
        assertTrue(run.samples(SurgeTone.GONG).isEmpty())
        assertEquals(1, run.samples(SurgeTone.RUPTURE).size)
        assertEquals(8, run.samples(SurgeTone.WAVE).size)
        for ((i, miss) in run.samples(SurgeTone.MISS).withIndex()) {
            assertEquals(.61f * s.guardAt(i + 1), miss.pan, .001f)
        }
        assertTrue(run.samples(SurgeTone.BREAK).isEmpty())
    }
}
