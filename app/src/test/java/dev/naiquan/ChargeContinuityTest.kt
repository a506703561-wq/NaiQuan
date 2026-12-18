package dev.naiquan

import org.junit.Assert.*
import org.junit.Test

/** Measured, head-relative glove positions at 50 Hz. No synthetic tracking across gaps. */
class ChargeContinuityTest {
    private val detector = MotionDetector()
    private val target = PunchTarget(-.27f, 1f, 1f)
    private val left = HandPoint(-.08f, -.27f, .22f)
    private val right = HandPoint(.08f, -.27f, .22f)
    private val open = right.copy(closed = false, openPalm = true)

    private fun read(l: HandPoint?, r: HandPoint? = null) =
        detector.step(.02f, l, r, target, allowSingle = true)

    @Test fun fistsBesideTheCheekAndRibsChargeOnEitherSide() {
        for (point in listOf(
            HandPoint(-.24f, -.08f, .24f),
            HandPoint(-.29f, -.04f, .19f),
            HandPoint(-.36f, -.45f, .14f)
        )) {
            for (useLeft in listOf(true, false)) {
                detector.clear()
                fun frame() = if (useLeft) read(point) else read(null, point.copy(x = -point.x))
                repeat(29) { assertTrue(frame().strikes.isEmpty()) }
                assertTrue(detector.leftCharge + detector.rightCharge < .999f)
                frame()
                assertEquals(if (useLeft) 1 else 2, detector.chargeZoneMask)
                assertEquals(if (useLeft) -1 else 1, detector.chargeOwner)
                assertEquals(1f, if (useLeft) detector.leftCharge else detector.rightCharge, .001f)
                assertEquals("full", if (useLeft) detector.leftChargeState else detector.rightChargeState)
            }
        }
        detector.clear()
        repeat(35) { read(left.copy(z = .52f)) }
        assertEquals(0f, detector.leftCharge, .001f)
        assertEquals("outside", detector.leftChargeState)
    }

    @Test fun losingTheOtherHandDoesNotRestartChargeOrSplitThePunch() {
        repeat(14) { read(left, open) }
        repeat(16) { assertTrue(read(left).tracked) }
        assertEquals(1f, detector.leftCharge, .001f)
        assertEquals("missing", detector.rightChargeState)
        val hits = (1..9).flatMap { i ->
            read(left.copy(z = left.z + i * .04f), if (i == 3) open else null).strikes
        }
        assertEquals(Punch.CHARGE, hits.single().type)
        assertTrue(hits.single().left && hits.single().heavy && hits.single().part == Part.CHEST)
        assertEquals(0f, detector.leftCharge, .001f)
    }

    @Test fun aSingleRightFistCanStrikeButCannotSupplyTwoHands() {
        val hits = (0..7).flatMap { i ->
            val c = read(null, right.copy(z = right.z + i * .05f))
            assertTrue(c.tracked)
            assertFalse(c.cover || c.taunt || c.feint || c.leftGuard)
            c.strikes
        }
        assertEquals(Punch.CROSS, hits.single().type)
        assertFalse(hits.single().left)
        assertTrue(hits.single().heavy)
        repeat(20) {
            val raised = read(null, right.copy(x = .22f, y = .18f))
            assertFalse(raised.taunt || raised.cover)
            val c = detector.step(.02f, null, open, target, allowSingle = true, allowDash = true)
            assertEquals(0, c.dashHand)
            assertFalse(c.feint)
        }
    }

    @Test fun releasingAChargeDuringARetreatStaysNeutralUntilAnActualStraightLands() {
        val fight = Fight(1, seed = 77, training = true).apply { drill("CHASE") }
        repeat(100) { fight.step(.01f, Controls()) }
        assertTrue(fight.canDash)
        fun sample(point: HandPoint): Controls {
            val retreat = target.copy(distance = 1.30f, dashGap = fight.dashGap)
            val input = detector.step(.02f, null, point, retreat, allowSingle = true,
                allowDash = fight.canDash, adapt = false)
            assertTrue(input.tracked)
            assertFalse(input.feint)
            assertEquals(0, input.dashHand)
            fight.step(.02f, input)
            return input
        }
        repeat(32) { assertTrue(sample(right).strikes.isEmpty()) }
        assertEquals(1f, detector.rightCharge, .001f)
        repeat(14) { assertTrue(sample(open.copy(z = .34f)).strikes.isEmpty()) }
        assertEquals(0f, detector.rightCharge, .001f)
        for (z in listOf(.30f, .25f, .20f)) {
            assertTrue(sample(open.copy(z = z)).strikes.isEmpty())
            assertEquals(0, fight.dashHand)
            assertTrue(fight.canDash)
        }
        val stroke = listOf(.20f, .24f, .28f, .32f, .36f, .40f, .44f, .48f, .52f, .46f, .35f, .26f)
        val hit = stroke.flatMap { sample(right.copy(z = it)).strikes }.single()
        assertTrue(hit.dash)
        assertEquals(Punch.CROSS, hit.type)
        assertEquals(Part.CHEST, hit.part)
        assertEquals(1, fight.hits)
        assertEquals(1, fight.dashHand)
        assertTrue(fight.dashTime > 0f)
        assertEquals(0, fight.energy)
        fight.step(.26f, Controls())
        assertEquals(0, fight.dashHand)
    }

    @Test fun missingOrStaleHandCannotStartOrReconnectAStroke() {
        repeat(30) { read(left) }
        assertFalse(read(null).tracked)
        assertEquals(0f, detector.leftCharge, .001f)
        assertTrue(read(left.copy(z = .51f)).strikes.isEmpty())
        repeat(35) {
            assertTrue(read(left.copy(held = true)).strikes.isEmpty())
            assertEquals(0f, detector.leftCharge, .001f)
        }
        read(left, open)
        read(null, open)
        assertTrue(read(left.copy(z = .48f), open).strikes.isEmpty())
        assertEquals(0f, detector.leftCharge, .001f)
        assertFalse(detector.step(.02f, left, null, target).tracked)
    }

    @Test fun interleavedProviderAndShortOcclusionCannotEraseOrAdvanceEarnedCharge() {
        repeat(10) { read(left) }
        val earned = detector.leftCharge
        assertTrue(read(left.copy(repeated = true)).strikes.isEmpty())
        assertEquals(earned, detector.leftCharge, .001f)
        read(left)
        val resumed = detector.leftCharge
        assertEquals(earned + .04f / .6f, resumed, .001f)
        repeat(2) {
            val c = read(left.copy(held = true))
            assertFalse(c.tracked)
            assertTrue(c.strikes.isEmpty())
            assertEquals(resumed, detector.leftCharge, .001f)
        }
        assertTrue(read(left).tracked)
        assertEquals(resumed + .02f / .6f, detector.leftCharge, .001f)
        repeat(5) { read(left.copy(held = true)) }
        assertEquals(0f, detector.leftCharge, .001f)
    }

    @Test fun uncertainGripPausesEarnedTimeButOpenPalmAndButtonsCancelImmediately() {
        val uncertain = left.copy(closed = false, openPalm = false)
        repeat(14) { read(left, right) }
        val saved = detector.leftCharge
        repeat(4) {
            assertTrue(read(uncertain, right).strikes.isEmpty())
            assertEquals("uncertain", detector.leftChargeState)
            assertEquals(saved, detector.leftCharge, .001f)
            assertEquals(0f, detector.rightCharge, .001f)
        }
        repeat(16) { read(left, right) }
        assertEquals(1f, detector.leftCharge, .001f)
        read(left.copy(closed = false, openPalm = true), right)
        assertEquals(0f, detector.leftCharge, .001f)
        assertTrue(detector.rightCharge > 0f)
        read(null, right.copy(overKey = true))
        assertEquals(0f, detector.rightCharge, .001f)
        repeat(20) { read(uncertain) }
        assertEquals(0, detector.chargeOwner)
        repeat(15) { read(left) }
        repeat(7) { read(uncertain) }
        assertEquals(0f, detector.leftCharge, .001f)
    }

    @Test fun fullGloveMayAccelerateGraduallyAcrossTheEdgeOfThePocket() {
        val temple = left.copy(y = .04f, z = .28f)
        repeat(30) { read(temple) }
        val hits = listOf(.296f, .312f, .322f, .332f, .342f, .352f, .362f, .40f, .444f)
            .flatMap { read(temple.copy(z = it)).strikes }
        assertEquals(Punch.CHARGE, hits.single().type)
        assertEquals(Part.HEAD, hits.single().part)
    }

    @Test fun singleHandFinishStillNeedsItsOwnThreeTenthsOfASecond() {
        repeat(30) { read(left) }
        fun finish(z: Float) = detector.step(.02f, left.copy(z = z), null, target,
            phase = Phase.FINISH, allowSingle = true)
        repeat(14) { assertTrue(finish(left.z).strikes.isEmpty()) }
        assertTrue(detector.leftCharge < .999f)
        finish(left.z)
        assertEquals(1f, detector.leftCharge, .001f)
        val hit = (1..7).flatMap { finish(left.z + it * .04f).strikes }.single()
        assertEquals(Punch.CHARGE, hit.type)
    }

    @Test fun naturalHeavyLessonMeasuresExtensionAfterFirstContactWithoutCharging() {
        fun frame(z: Float) = detector.step(.02f, left.copy(z = z), null, target,
            allowCharge = false, allowSingle = true)
        repeat(35) { frame(.31f) }
        assertEquals(0f, detector.leftCharge, .001f)
        assertEquals("disabled", detector.leftChargeState)
        val hit = listOf(.35f, .39f, .42f, .446f, .47f, .49f, .47f)
            .flatMap { frame(it).strikes }.single()
        assertEquals(Punch.JAB, hit.type)
        assertTrue(hit.heavy)
        assertTrue(hit.travel >= .17f)
        detector.clear()
        val tap = listOf(.31f, .37f, .43f, .36f).flatMap { frame(it).strikes }.single()
        assertFalse(tap.heavy)
    }
}
