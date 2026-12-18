package dev.naiquan

import org.junit.Assert.*
import org.junit.Test

class SideShieldInputTest {
    private val target = PunchTarget(-.27f, 1f, 1f)
    private val left = HandPoint(-.20f, -.083f, .296f)
    private val right = left.copy(x = .20f)
    private val detector = MotionDetector()

    private fun pose(l: HandPoint?, r: HandPoint?, fresh: Boolean = true, both: Boolean = true) =
        detector.step(.02f, l, r, target, fresh = fresh, reactNow = true, bothGuard = both)

    private fun assertSides(c: Controls, l: Boolean, r: Boolean) {
        assertEquals(l, c.leftGuard)
        assertEquals(r, c.rightGuard)
        assertFalse(c.cover)
        assertFalse(c.taunt)
        assertTrue(c.strikes.isEmpty())
    }

    @Test fun touchingBothShieldsWorksInEitherOrderOnlyWhileTheyOverlap() {
        val lowLeft = left.copy(y = -.27f)
        val lowRight = right.copy(y = -.27f)
        assertSides(pose(left, lowRight), true, false)
        assertSides(pose(left, right), true, true)
        assertSides(pose(lowLeft, right), false, true)
        assertSides(pose(left, right), true, true)
        assertSides(pose(lowLeft, lowRight), false, false)
        assertSides(pose(lowLeft, right), false, true)
        assertSides(pose(left, lowRight), true, false)
    }

    @Test fun frontalCoverCannotLightSideShieldsEvenFromThePreviousCue() {
        val l = left.copy(x = -.08f)
        val r = right.copy(x = .08f)
        assertTrue(pose(l, r, both = false).cover)
        assertSides(pose(l, r, fresh = false), false, false)
        assertSides(pose(l, r), false, false)
        assertSides(pose(left, right), true, true)
        assertSides(pose(l, r), false, false)
        assertTrue(pose(l, r, both = false).cover)
        assertTrue(detector.step(.02f, left, null, target, allowSingle = true).leftGuard)
    }

    @Test fun raisingBothFistsOutwardAndSlightlyForwardDoesNotThrowUppercuts() {
        for (reach in listOf(.45f, .58f, .73f)) {
            detector.clear()
            val scale = reach / .58f
            for (i in 0..10) {
                val p = HandPoint((-.12f - .008f * i) * scale,
                    (-.34f + .026f * i) * scale, (.24f + .011f * i) * scale)
                val c = detector.step(.02f, p, p.copy(x = -p.x), target,
                    reach = reach, bothGuard = true)
                assertTrue(c.strikes.isEmpty())
                if (i == 10) assertSides(c, true, true)
            }
        }
    }

    @Test fun aRaisedSideShieldIsNotATauntAndARealForwardCounterStillLands() {
        repeat(20) {
            assertSides(pose(left.copy(y = .13f), right.copy(y = .13f)), true, true)
        }
        detector.clear()
        val punches = listOf(.30f, .34f, .38f, .42f, .46f).flatMap { z ->
            val c = pose(left.copy(x = -.145f, y = -.055f, z = z), right)
            if (c.strikes.isNotEmpty()) assertSidesDuringCounter(c)
            c.strikes
        }
        assertEquals(Punch.JAB, punches.single().type)
        assertEquals(Part.HEAD, punches.single().part)
    }

    private fun assertSidesDuringCounter(c: Controls) {
        assertTrue(c.rightGuard)
        assertFalse(c.leftGuard || c.cover)
    }

    @Test fun aBriefLossOnlyPreservesThePreviouslyMeasuredSide() {
        assertSides(pose(left.copy(held = true), right), false, true)
        assertSides(pose(left, right), true, true)
        assertSides(pose(left.copy(repeated = true), right), true, true)
        assertSides(pose(left.copy(held = true), right), true, true)
        val missing = pose(null, right)
        assertTrue(missing.tracked)
        assertSides(missing, true, true)
        val expired = pose(null, right)
        assertFalse(expired.tracked)
        assertFalse(expired.leftGuard || expired.cover)
        assertSides(pose(left.copy(reacquired = true), right), false, true)
        assertSides(pose(left, right), true, true)
        assertFalse(pose(null, null).tracked)
    }

    @Test fun openingCrossingAndButtonsCancelTheIndividualShieldImmediately() {
        for (bad in listOf(left.copy(closed = false, openPalm = true), left.copy(overKey = true),
            left.copy(x = .18f), left.copy(z = .02f), left.copy(y = -.24f))) {
            detector.clear()
            assertSides(pose(left, right), true, true)
            assertSides(pose(bad, right), false, true)
            assertSides(pose(left.copy(held = true), right), false, true)
        }
    }

    @Test fun repeatedFramesCannotRefreshTheOcclusionAllowance() {
        assertSides(pose(left, right), true, true)
        repeat(3) { assertSides(pose(left, right, fresh = false), true, true) }
        assertSides(pose(left, right, fresh = false), false, false)
        assertSides(pose(left.copy(held = true), right.copy(held = true)), false, false)
    }
}
