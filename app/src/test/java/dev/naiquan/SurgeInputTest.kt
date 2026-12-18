package dev.naiquan

import com.pico.spatial.core.math.Vector3
import org.junit.Assert.*
import org.junit.Test

/** Measured-pose replays, independent of the fight timeline and damage logic. */
class SurgeInputTest {
    private val gaze = Vector3(0f, 0f, -1f)
    private val right = Vector3(1f, 0f, 0f)
    private val eye = Vector3(.6f, 1.58f, 1.4f)
    private val l = HandPoint(-.18f, -.11f, .26f)
    private val r = l.copy(x = .18f)

    @Test fun riftUsesTheInitialHorizontalAxisEvenAsTheOpponentMoves() {
        val input = RiftInput()
        var time = 3000L
        fun read(shift: Float, axis: Vector3 = right * -1f): Int {
            time += 16L
            val c = input.sample(eye + right * shift, gaze, axis, time, time)
            assertTrue(c.tracked)
            assertEquals(c.leanSide != 0, c.lean)
            return c.leanSide
        }
        assertEquals(0, read(0f, right))
        assertEquals(0, read(.07f))
        assertEquals(1, read(.08f))
        repeat(200) { assertEquals(1, read(.065f)) }
        assertEquals(0, read(.04f))
        assertEquals(-1, read(-.085f))
        assertEquals(0, read(0f))
    }

    @Test fun turningNoddingAndForwardTravelDoNotSidestep() {
        val input = RiftInput()
        val turn = Vector3(.9f, 0f, -.436f)
        input.sample(eye, gaze, right, 1L, 1L)
        assertEquals(0, input.sample(eye, turn, right, 20L, 20L).leanSide)
        assertEquals(0, input.sample(eye + right * .09f, turn, right, 40L, 40L).leanSide)
        assertEquals(0, input.sample(eye + Vector3(0f, -.22f, -.15f),
            Vector3(0f, -.6f, -.8f), right, 60L, 60L).leanSide)
        // A ring facing world +X has +Z as the player's right.
        input.clear()
        val axis = Vector3(0f, 0f, 1f)
        input.sample(eye, right, axis, 75L, 75L)
        assertEquals(-1, input.sample(eye - axis * .085f, right, axis, 100L, 100L).leanSide)
    }

    @Test fun crouchUsesTheSameCalibratedThresholdAndRejectsPitchAndStaleFrames() {
        val input = RiftInput()
        val up = Vector3(0f, .8f, -.6f)
        val down = Vector3(0f, -.8f, -.6f)
        fun read(at: Long, drop: Float, look: Vector3 = gaze, limit: Float = .128f) =
            input.sample(eye - Vector3.UP * drop, look, right, at, at, limit)
        assertFalse(read(10, 0f).duck)
        assertFalse(read(20, 0f, up).duck)
        assertFalse(read(30, .10f, down).duck)
        assertFalse(read(40, .11f).duck)
        assertTrue(read(50, .14f).duck)
        assertTrue(read(60, .11f).duck)
        assertFalse(read(70, .09f).duck)
        assertTrue(read(80, .11f, limit = .095f).duck)
        assertFalse(input.sample(eye, gaze, right, 80, 170).tracked)
        assertFalse(read(185, .17f).duck)
        assertFalse(read(195, .17f).duck)
        assertFalse(input.sample(null, gaze, right, 205, 205).tracked)
    }

    @Test fun aMissingStaleOrRecenteredHeadReestablishesNeutral() {
        val input = RiftInput()
        val shifted = eye + right * .09f
        assertTrue(input.sample(eye, gaze, right, 100L, 100L).tracked)
        assertEquals(1, input.sample(shifted, gaze, right, 120L, 120L).leanSide)
        assertFalse(input.sample(shifted, gaze, right, 120L, 200L).tracked)
        assertEquals(0, input.sample(shifted, gaze, right, 220L, 220L).leanSide)
        assertFalse(input.sample(null, gaze, right, 240L, 240L).tracked)
        assertEquals(0, input.sample(eye, gaze, right, 260L, 260L).leanSide)
        assertEquals(0, input.sample(shifted, gaze, right, 400L, 400L).leanSide)
        input.clear()
        assertEquals(0, input.sample(eye, gaze, right, 420L, 420L).leanSide)
    }

    @Test fun aCrouchMeasuredDuringResumeSurvivesTheHandResetButNotARecenter() {
        val stance = RiftResumeInput()
        val wave = BossSurge(TrailBoss.RIFT)
        wave.step(wave.windup + 3 * wave.interval - .01f, Controls())
        assertEquals(0, wave.side)
        stance.reset(false, 1000L)
        for (tick in 1..55) {
            val position = eye - Vector3.UP * ((tick - 8) * .009f).coerceIn(0f, .16f)
            val at = 1000L + tick * 10L
            stance.prime(position, gaze, right, at, at)
        }
        stance.reset(true, 1552L)
        val crouched = eye - Vector3.UP * .16f
        val pose = stance.sample(crouched, gaze, right, 1560L, 1560L)
        assertTrue(pose.duck)
        wave.step(.02f, pose)
        assertEquals(0b100L, wave.hitMask)
        stance.reset(false, 1562L)
        assertFalse(stance.sample(crouched, gaze, right, 1570L, 1570L).duck)
    }

    @Test fun holdingTheDodgeFromTheResumeCountdownProtectsTheFirstLiveWave() {
        for (side in listOf(-1, 1)) {
            val stance = RiftResumeInput()
            val wave = BossSurge(TrailBoss.RIFT, side)
            wave.step(wave.windup + wave.interval - .01f, Controls())
            stance.reset(false, 1000L)
            val shifted = eye + right * (.09f * side)
            for (tick in 1..55) {
                val position = eye + (shifted - eye) * ((tick - 8) * .1f).coerceIn(0f, 1f)
                val at = 1000L + tick * 10L
                stance.prime(position, gaze, right, at, at)
            }
            stance.reset(true, 1552L)
            // No new SDK sample yet. A duplicate must neither score nor
            // throw away the axis and neutral position set at tick 1.
            assertFalse(stance.sample(shifted, gaze, right, 1550L, 1555L).tracked)
            val first = stance.sample(shifted, gaze, right, 1560L, 1560L)
            assertEquals(side, first.leanSide)
            wave.step(.02f, first)
            assertEquals(1, wave.successes)
            assertEquals(0, stance.sample(eye, gaze, right, 1580L, 1580L).leanSide)
        }
    }

    @Test fun onlyOneFreshSameOriginCountdownResetRetainsTheRiftBaseline() {
        val stance = RiftResumeInput()
        val shifted = eye + right * .09f
        fun prepare(t: Long) {
            stance.reset(false, t)
            stance.prime(eye, gaze, right, t + 10, t + 10)
            stance.prime(shifted, gaze, right, t + 30, t + 30)
        }
        prepare(1000L)
        stance.reset(false, 1032L) // recenter, invalid head or another attack
        assertEquals(0, stance.sample(shifted, gaze, right, 1040L, 1040L).leanSide)
        prepare(2000L)
        stance.reset(true, 2030L)
        assertFalse(stance.sample(shifted, gaze, right, 2030L, 2032L).tracked)
        assertEquals(1, stance.sample(shifted, gaze, right, 2040L, 2040L).leanSide)
        stance.reset(true, 2042L) // no second manual countdown
        assertEquals(0, stance.sample(shifted, gaze, right, 2050L, 2050L).leanSide)
        prepare(3000L)
        stance.reset(true, 3110L) // expired while paused
        assertEquals(0, stance.sample(shifted, gaze, right, 3120L, 3120L).leanSide)
    }

    @Test fun orbitAcceptsTightOrSeparatedFistsButRejectsButtonsOpenHandsAndExtension() {
        val input = OrbitInput()
        var time = 0L
        fun read(a: HandPoint, b: HandPoint): Controls {
            time += 12L
            return input.sample(a, b, .58f, time, time, true)
        }
        val separated = read(l, r)
        assertTrue(separated.leftGuard && separated.rightGuard && !separated.cover)
        assertTrue(read(l.copy(x = -.05f), r.copy(x = .05f)).cover)
        for (bad in listOf(r.copy(overKey = true), r.copy(closed = false, openPalm = true),
                r.copy(z = .55f), r.copy(y = -.32f), r.copy(reacquired = true))) {
            val c = read(l, bad)
            assertTrue(c.tracked && c.leftGuard && !c.rightGuard && !c.cover && c.strikes.isEmpty())
            assertTrue(read(l, r).rightGuard)
        }
    }

    @Test fun orbitSamplesTheTwoProvidersIndependentlyAndTimesOutAnOccludedGlove() {
        val input = OrbitInput()
        val cached = r.copy(repeated = true)
        fun read(a: HandPoint?, b: HandPoint?, at: Long, fresh: Boolean = true) =
            input.sample(a, b, .58f, at, at, fresh)
        assertFalse(read(l, cached, 10L).rightGuard)
        assertTrue(read(l.copy(repeated = true), r, 20L).leftGuard)
        assertTrue(read(l, r.copy(held = true), 60L).rightGuard)
        assertTrue(read(l, null, 120L).rightGuard)
        assertFalse(read(l, cached, 135L).rightGuard)
        assertFalse(read(l, r, 225L, fresh = false).tracked)
        input.clear()
        assertFalse(read(l.copy(repeated = true), r, 230L).leftGuard)
        assertTrue(read(l, r, 240L).leftGuard)
        assertFalse(read(null, null, 320L).tracked)
    }

    private val target = PunchTarget(-.27f, 1f, 1f)
    private fun echo(d: MotionDetector, point: HandPoint?, left: Boolean = true, fresh: Boolean = true) =
        d.echo(.012f, point.takeIf { left }, point.takeUnless { left }, .58f, fresh, .012f)

    @Test fun compactImpactsRequireOneRealDrivePerHitAndNoCharge() {
        for (alternating in listOf(false, true)) {
            val d = MotionDetector()
            val glove = HandPoint(-.06f, -.27f, .32f)
            repeat(70) { assertTrue(echo(d, glove).strikes.isEmpty()) }
            val hits = ArrayList<Strike>()
            repeat(EchoTiming.TARGET) { i ->
                val left = !alternating || i % 2 == 0
                for (z in listOf(.32f, .35f, .38f, .38f, .37f, .32f)) {
                    val c = echo(d, glove.copy(x = if (left) -.06f else .06f, z = z), left)
                    assertTrue(c.tracked)
                    hits += c.strikes
                }
            }
            assertEquals(EchoTiming.TARGET, hits.size)
            assertTrue(hits.all { it.part == Part.CHEST && it.type != Punch.CHARGE && !it.dash })
            assertEquals(0f, d.leftCharge + d.rightCharge, 0f)
        }
    }

    @Test fun echoAcceptsArcsButNeverAwardsAJumpAMissOrCachedMotion() {
        val d = MotionDetector()
        for (kind in listOf(Punch.HOOK, Punch.UPPER)) {
            d.clear()
            val start = HandPoint(-.16f, -.32f, .43f)
            val end = if (kind == Punch.HOOK) start.copy(x = -.08f) else start.copy(y = -.24f)
            assertTrue(echo(d, start).strikes.isEmpty())
            assertEquals(kind, echo(d, end).strikes.single().motionType)
            repeat(10) { assertTrue(echo(d, end, fresh = false).strikes.isEmpty()) }
        }
        d.clear()
        assertFalse(echo(d, null).tracked)
        assertTrue(echo(d, l.copy(z = .5f, reacquired = true)).strikes.isEmpty())
        assertTrue(echo(d, l.copy(z = .5f)).strikes.isEmpty())
        d.clear()
        for (z in listOf(.30f, .37f, .44f, .50f, .38f, .30f))
            assertTrue(echo(d, l.copy(x = -.72f, z = z)).strikes.isEmpty())
        d.clear()
        assertTrue(echo(d, l.copy(z = .30f)).strikes.isEmpty())
        d.clear() // a provider switch or the end of the beam
        assertTrue(d.step(.02f, l.copy(z = .48f), r, target).strikes.isEmpty())
    }

    @Test fun beamAcceptsShortOffCentrePunchesButNotHeldArmsJitterOpenPalmsOrHeadMotion() {
        val d = MotionDetector()
        val home = HandPoint(.44f, -.42f, .21f)
        val tip = home.copy(z = .28f)
        assertNull(target.zone(tip, .58f, false))
        assertTrue(echo(d, home, false).strikes.isEmpty())
        assertEquals(1, echo(d, tip, false).strikes.size)
        repeat(40) { i ->
            assertTrue(echo(d, tip.copy(z = .28f + (i % 2) * .006f), false).strikes.isEmpty())
        }
        for (p in listOf(home.copy(closed = false, openPalm = true), home.copy(overKey = true),
            home.copy(worldPosition = eye, worldForward = gaze))) {
            d.clear()
            for (z in listOf(.21f, .24f, .28f, .33f, .35f, .29f, .22f)) {
                assertTrue(echo(d, p.copy(z = z), false).strikes.isEmpty())
            }
        }
    }

    @Test fun lookingUpAtTheShrineAllowsEightShiftsAndTwoDucksWithoutAnyHandSample() {
        val input = RiftInput()
        val wave = BossSurge(TrailBoss.RIFT)
        var shift = 0f
        var drop = 0f
        val raisedGaze = Vector3(0f, .8f, -.6f)
        for (tick in 1..((wave.windup + wave.span + wave.finaleDuration + 1f) * 50).toInt()) {
            val wanted = if (wave.releaseAge < 0f) 0f else wave.side * .095f
            shift += (wanted - shift).coerceIn(-.025f, .025f)
            val targetDrop = if (wave.releaseAge >= 0f && wave.side == 0) .17f else 0f
            drop += (targetDrop - drop).coerceIn(-.022f, .022f)
            val lifted = if (tick == 1) eye else eye + Vector3(0f, .055f, .055f)
            val c = input.sample(lifted + right * shift - Vector3.UP * drop, if (tick == 1) gaze else raisedGaze,
                right, tick * 20L, tick * 20L)
            assertTrue(c.tracked && !c.cover && c.strikes.isEmpty())
            if (wave.releaseAge < 0f) assertEquals(0, c.leanSide)
            wave.step(.02f, c)
        }
        assertEquals(10, wave.successes)
        assertTrue(wave.passed && wave.done)
    }

    @Test fun orbitAlternatesMeasuredGuardsAndCannotBorrowALateGuard() {
        val input = OrbitInput()
        val wave = BossSurge(TrailBoss.ORBIT)
        fun read(t: Long, side: Int) = input.sample(
            if (side <= 0) l else l.copy(y = -.36f),
            if (side >= 0) r else r.copy(y = -.36f), .58f, t, t, true)
        wave.step(wave.windup, read(20L, wave.guardSide))
        val wrong = read(540L, if (wave.guardSide == 0) -1 else 0)
        wave.step(wave.interval - .01f, wrong)
        val late = read(730L, wave.guardSide)
        wave.step(.02f, late.copy(guards = listOf(
            Controls.GuardSample(.002f, wrong), Controls.GuardSample(.018f, late))))
        assertEquals(1, wave.misses)
        repeat((wave.span / .02f).toInt()) { i ->
            val t = 750L + i * 20L
            val c = read(t, wave.guardSide)
            wave.step(.02f, c.copy(guards = listOf(Controls.GuardSample(.005f, c))))
        }
        assertEquals(10, wave.resolved)
        assertEquals(9, wave.successes)
        assertEquals(1, wave.misses)
    }

    @Test fun aBeamEndsOnTheLastMeasuredContactAndIgnoresWindupPunches() {
        val d = MotionDetector()
        val wave = BossSurge(TrailBoss.ECHO)
        fun cycle() {
            for (z in listOf(.30f, .34f, .39f, .44f, .38f, .32f, .30f, .30f)) {
                wave.step(.012f, echo(d, HandPoint(-.06f, -.27f, z)))
            }
        }
        cycle()
        assertEquals(0, wave.successes)
        wave.step(wave.windup - wave.age, echo(d, HandPoint(-.06f, -.27f, .30f)))
        repeat(wave.beats) {
            repeat(13) { wave.step(.012f, echo(d, HandPoint(-.06f, -.27f, .30f))) }
            cycle()
            assertEquals(it + 1, wave.successes)
        }
        assertTrue(wave.passed && wave.settling)
    }
}
