package dev.naiquan

import org.junit.Assert.*
import org.junit.Test

/** Scene-independent replays. Inputs are relative to the impact, so changing
 * render rate cannot change the number or order of accepted responses. */
class SurgeTimelineTest {
    private val idle = Controls()
    private val covered = Controls(cover = true)
    private val raised = Controls(leftGuard = true, rightGuard = true)
    private val jab = Strike(Punch.JAB, Part.CHEST, left = true)
    private val cross = Strike(Punch.CROSS, Part.BELLY, left = false)
    private fun dodge(side: Int) = Controls(lean = side != 0, leanSide = side, duck = side == 0)
    private fun guard(side: Int) = Controls(leftGuard = side <= 0, rightGuard = side >= 0)
    private fun hit(strike: Strike) = Controls(strikes = listOf(strike))

    @Test fun riftInterleavesTwoDucksWithoutRepeatingTheSameLateralMove() {
        for (first in listOf(1, -1)) {
            val s = BossSurge(TrailBoss.RIFT, first)
            s.step(s.windup, idle)
            assertEquals(10, s.beats)
            val pattern = listOf(first, -first, 0, first, -first, first, -first, 0, first, -first)
            assertEquals(pattern, List(s.beats, s::dodgeAt))
            repeat(s.beats) { i ->
                val expected = pattern[i]
                assertEquals(expected, s.side)
                assertEquals(i, s.index)
                s.step(s.interval, dodge(first))
                assertEquals(i + 1, s.resolved)
                assertEquals(expected == first, s.lastSuccess)
            }
            assertEquals(0b0100101001L, s.hitMask)
            assertEquals(6, s.misses)
            assertFalse(s.passed)
        }
        for (pose in listOf(idle, Controls(lean = true), Controls(duck = true), Controls(duck = true, leanSide = 1))) {
            val s = BossSurge(TrailBoss.RIFT)
            s.step(s.windup, idle)
            repeat(s.beats) { s.step(s.interval, pose) }
            assertEquals(if (pose.duck) 0b0010000100L else 0L, s.hitMask)
        }
    }

    @Test fun bladesDuringTheIntroAndBetweenArrowsDoNotResolveDodges() {
        val s = BossSurge(TrailBoss.RIFT)
        assertEquals(11.85f, s.windup, .0001f)
        assertEquals(.90f, s.interval, .0001f)
        assertEquals(9f, s.span, .0001f)
        var shown = 0
        while (true) {
            val at = RiftTiming.FIRST_CUT + shown * RiftTiming.CUT_STEP
            if (at >= s.windup + s.span) break
            s.step(at - s.age, idle)
            val expected = ((at - s.windup) / s.interval).toInt().coerceAtLeast(0)
            assertEquals(expected, s.resolved)
            assertEquals(expected, s.misses)
            shown++
        }
        assertTrue(shown > s.beats)
        s.step(s.windup + s.span - s.age, idle)
        assertEquals(10, s.resolved)
        assertTrue(s.settling)
        s.step(1f, dodge(s.side))
        assertEquals(10, s.misses)
        assertTrue(s.splitting && !s.done && s.outro==0f)
        s.step(1.11f, dodge(s.side))
        assertTrue(s.splitting && s.finaleAge>RiftTiming.STRIKE)
        assertEquals(10,s.resolved)
        assertEquals(0,s.successes)
    }

    @Test fun fixedSchedulesResolveOncePerWaveAtDifferentRenderRates() {
        for (hz in listOf(30, 60, 72, 90, 120)) {
            for (kind in listOf(TrailBoss.RIFT, TrailBoss.ORBIT)) {
                val s = BossSurge(kind)
                val dt = 1f / hz
                val deadline = s.windup + s.span
                val times = mutableListOf<Float>()
                repeat(((deadline + s.finaleDuration + 1f) * hz).toInt()) { frame ->
                    val beat = (((frame + 1) * dt - s.windup - .12f) / s.interval).toInt()
                    val input = if (kind == TrailBoss.ORBIT) guard(s.guardAt(beat))
                        else dodge(s.dodgeAt(beat))
                    val previous = s.resolved
                    s.step(dt, input)
                    if (s.resolved != previous) times.add(s.age)
                    assertTrue(s.charge in 0f..1f && s.beatProgress in 0f..1f && s.outro in 0f..1f)
                }
                assertEquals("$kind at $hz Hz", 10, times.size)
                for ((i, t) in times.withIndex())
                    assertEquals(s.windup + (i + 1) * s.interval, t, dt + .0001f)
                assertTrue(s.passed && s.done)
                assertEquals((1L shl s.beats) - 1, s.hitMask)
                assertEquals(deadline + s.finaleDuration + .85f, s.age, dt + .0001f)
            }
        }
    }

    @Test fun orbitRandomizesTenDistinctTransitionsPerFightAndFreezesTheOrder() {
        val orders = mutableSetOf<List<Int>>()
        repeat(64) { seed ->
            val s = BossSurge(TrailBoss.ORBIT, seed = seed)
            assertEquals(OrbitTiming.IMPACT, s.windup, 0f)
            assertEquals(10, s.beats)
            val order = List(s.beats, s::guardAt)
            orders.add(order)
            assertTrue(order.zipWithNext().all { (a,b) -> a != b })
            for (hand in -1..1) assertTrue(order.count { it == hand } in 3..4)
            val replay = BossSurge(TrailBoss.ORBIT, seed = seed)
            assertEquals(order, List(s.beats, replay::guardAt))
            s.step(s.windup - .01f, guard(order.first()))
            assertEquals(0, s.resolved)
            assertFalse(s.ready)
            s.step(.01f, idle)
            order.forEachIndexed { i, side ->
                s.step(8f, Controls(tracked = false))
                assertEquals(i, s.index)
                assertEquals(side, s.guardSide)
                s.step(s.interval, guard(side))
                assertTrue(s.lastSuccess)
            }
            assertEquals(order, List(s.beats, s::guardAt))
            assertTrue(s.passed)
        }
        assertTrue(orders.size > 24)
    }

    @Test fun orbitRejectsTheOppositeHandAndHoldingBothCannotClearSingleHandBursts() {
        for (input in listOf(raised, covered, guard(-1), guard(1), idle)) {
            val s = BossSurge(TrailBoss.ORBIT, seed = 41)
            s.step(s.windup, idle)
            repeat(s.beats) {
                val expected = when (input) {
                    raised, covered -> s.guardSide == 0
                    idle -> false
                    else -> input == guard(s.guardSide)
                }
                s.step(s.interval, input)
                assertEquals(expected, s.lastSuccess)
            }
            assertEquals(10, s.resolved)
            assertTrue(s.successes <= 4)
        }
        val taunt = BossSurge(TrailBoss.ORBIT)
        taunt.step(taunt.windup, idle)
        repeat(taunt.beats) { taunt.step(taunt.interval, guard(taunt.guardSide).copy(taunt = true)) }
        assertEquals(10, taunt.misses)
    }

    @Test fun orbitUsesOnlySubframesAtOrBeforeTheDeadline() {
        fun replay(offset: Float): BossSurge {
            val s = BossSurge(TrailBoss.ORBIT)
            s.step(s.windup + s.interval - .020f, idle)
            // After the deadline, an on-time pose for the new burst can
            // become ready but must not erase a late miss on the first one.
            val first = guard(s.guardSide)
            val next = guard(s.guardAt(1))
            val samples = listOf(Controls.GuardSample(.002f, idle),
                Controls.GuardSample(offset, first), Controls.GuardSample(.036f, next))
            s.step(.040f, next.copy(guards = samples))
            assertEquals(1, s.resolved)
            return s
        }
        assertTrue(replay(.015f).lastSuccess)
        assertTrue(replay(.020f).lastSuccess)
        val late = replay(.025f)
        assertFalse(late.lastSuccess)
        assertTrue(late.ready)
        late.step(late.interval, idle)
        assertEquals(2, late.misses)
    }

    @Test fun orbitAllowsShortPoseJitterButAnOldGuardCannotSurviveSeveralPulses() {
        for (gap in listOf(.05f, .16f)) {
            val s = BossSurge(TrailBoss.ORBIT)
            s.step(s.windup + s.interval - gap, guard(s.guardSide))
            assertTrue(s.ready)
            s.step(gap, idle)
            assertEquals(gap < .1f, s.lastSuccess)
            s.step(s.interval, idle)
            assertFalse(s.lastSuccess)
        }
    }

    @Test fun invalidTicksAndTrackingLossFreezeChargeImpactsAndTheExit() {
        for (kind in TrailBoss.entries) {
            val s = BossSurge(kind)
            fun freeze() {
                val age = s.age
                val count = s.resolved
                val mask = s.hitMask
                val input = raised.copy(strikes = listOf(jab), leanSide = s.side)
                for (dt in listOf(Float.NaN, Float.POSITIVE_INFINITY, 0f, -1f)) s.step(dt, input)
                s.step(15f, input.copy(tracked = false))
                assertEquals(age, s.age, 0f)
                assertEquals(count, s.resolved)
                assertEquals(mask, s.hitMask)
            }
            freeze()
            s.step(s.windup + .12f, idle)
            freeze()
            s.step(s.span, idle)
            assertTrue(s.settling && !s.done)
            assertEquals(s.beats, s.misses)
            freeze()
            s.step(s.finaleDuration+s.outroDuration, idle)
            assertTrue(s.done)
        }
    }

    @Test fun beamRejectsEarlyHitsMissedPunchesAndDuplicateContacts() {
        val s = BossSurge(TrailBoss.ECHO)
        s.step(s.windup - .02f, hit(jab))
        s.step(.04f, hit(jab.copy(contactDelay = .035f)))
        s.step(.12f, hit(cross.copy(part = null)))
        s.step(.12f, hit(jab).copy(taunt = true))
        assertEquals(0, s.successes)
        s.step(.12f, Controls(strikes = listOf(jab.pairedWith(cross), cross)))
        assertEquals(1, s.successes)
        assertTrue(s.ready)
        s.step(.01f, hit(jab.copy(contactDelay = .01f)))
        assertEquals(1, s.successes)
        s.step(.3f, raised)
        assertFalse(s.ready)
        assertEquals(1, s.resolved)
    }

    @Test fun beamRetainsDistinctCallbacksInOneSlowFrameAndStopsAtTarget() {
        val s=BossSurge(TrailBoss.ECHO)
        s.step(s.windup,idle)
        val first=hit(jab.copy(contactDelay=.065f))
        val last=hit(cross.copy(contactDelay=.005f))
        s.step(.08f,last.afterSample(first))
        assertEquals(2,s.successes)
        repeat(s.beats - 3){s.step(EchoTiming.DRIVE,hit(jab))}
        s.step(.06f,idle)
        s.step(.08f,last.afterSample(first))
        assertEquals(s.beats,s.resolved)
        assertEquals(-1,s.lastHand)
        assertTrue(s.settling)
    }

    @Test fun regularAlternatingPunchesSustainTheClashForTenSeconds() {
        for (hz in listOf(30, 60, 72, 90, 120)) {
            val s = BossSurge(TrailBoss.ECHO)
            val dt = 1f / hz
            s.step(s.windup, idle)
            var next = .25f
            var left = true
            while (!s.settling) {
                val delay = s.releaseAge + dt - next
                if (delay < 0f) s.step(dt, idle)
                else {
                    val strike = if (left) jab else cross
                    s.step(dt, hit(strike.copy(contactDelay = delay)))
                    left = !left
                    next += .25f
                }
            }
            assertTrue("at $hz Hz", s.passed)
            assertEquals(10f, s.releaseAge, dt + .0001f)
            assertEquals(1f, s.playerShare, 0f)
        }
    }

    @Test fun quickPunchesCanNeverClearTheBeamWithOnlyAnOpeningFlurry() {
        for (alternate in listOf(false, true)) {
            val s = BossSurge(TrailBoss.ECHO)
            s.step(s.windup, idle)
            assertEquals(40, s.beats)
            assertEquals(.30f, s.interval, .0001f)
            assertEquals(12f, s.span, .0001f)
            assertEquals(.25f, s.playerShare, .0001f)
            var strikes = 0
            while (!s.settling) {
                val strike = if (alternate && strikes % 2 == 1) cross else jab
                repeat(5) { s.step(.012f, idle) }
                val before = s.successes
                s.step(.012f, hit(strike))
                strikes++
                if (strikes == 40) {
                    assertTrue(s.releaseAge < 3f)
                    assertTrue(s.successes in 14..16)
                }
                assertEquals(0f, s.echoImpactAge, .0001f)
                if (s.successes > before) assertEquals(if (strike.left) -1 else 1, s.lastHand)
                assertEquals(.25f + .75f * s.successes / s.beats, s.playerShare, .0001f)
            }
            assertTrue(s.passed && s.releaseAge in 9f..9.2f)
            assertEquals((1L shl s.beats) - 1, s.hitMask)
            assertEquals(0, s.misses)
            s.step(.5f, hit(cross))
            assertTrue(s.outro in .5f.. .65f)
            s.step(.36f, hit(jab))
            assertTrue(s.done)
            assertEquals(s.beats, s.resolved)
        }
    }

    @Test fun echoCanRecoverARestButNeitherWaitingNorTrackingLossPushesForYou() {
        val s=BossSurge(TrailBoss.ECHO)
        s.step(s.windup,idle)
        repeat(10){s.step(.25f,hit(jab))}
        s.step(1f,idle)
        repeat(4){s.step(.05f,hit(cross))}
        assertEquals(14,s.successes)
        s.step(8f,idle.copy(tracked=false))
        s.step(.05f,hit(jab))
        assertEquals(14,s.successes)
        s.step(.05f,hit(cross))
        assertEquals(15,s.successes)
        repeat(25){s.step(.25f,hit(jab))}
        assertTrue(s.passed)
        assertEquals(10.05f,s.releaseAge,.0001f)

        val burst=BossSurge(TrailBoss.ECHO)
        burst.step(burst.windup,idle)
        repeat(60){burst.step(.05f,hit(jab))}
        val hits=burst.successes
        assertTrue(hits in 14..16)
        burst.step(9.01f,idle)
        assertTrue(burst.failed)
        assertEquals(hits,burst.successes)
        assertEquals(40-hits,burst.misses)
    }

    @Test fun partialBeamCreditsOnlyTheContactsBeforeExpiryAndPreservesTheRemainder() {
        fun replay(delay: Float): BossSurge {
            val s = BossSurge(TrailBoss.ECHO)
            s.step(s.windup, idle)
            repeat(4) { s.step(.30f, hit(jab)) }
            assertEquals(0, s.misses)
            s.step(s.span - s.releaseAge - .02f, idle)
            s.step(.04f, hit(cross.copy(contactDelay = delay)))
            assertTrue(s.settling && !s.passed)
            s.step(.12f, hit(cross))
            assertEquals(s.beats, s.resolved)
            assertEquals(0f, s.playerShare, 0f)
            return s
        }
        val timely = replay(.035f)
        assertEquals(0b11111L, timely.hitMask)
        assertEquals(timely.beats - 5, timely.misses)
        val late = replay(.005f)
        assertEquals(0b1111L, late.hitMask)
        assertEquals(late.beats - 4, late.misses)
    }
}
