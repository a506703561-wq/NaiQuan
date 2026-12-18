package dev.naiquan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Recorded units are metres relative to the head, with 20 ms between frames unless noted. */
class RapidTrackingTest {
    private val detector = MotionDetector()
    private val chest = PunchTarget(-.27f, 1f, 1f)
    private val left = HandPoint(-.06f, -.27f, .30f)
    private val right = HandPoint(.06f, -.27f, .30f)

    private fun sample(l: Float = left.z, r: Float = right.z, fresh: Boolean = true) =
        detector.step(.02f, left.copy(z = l), right.copy(z = r), chest, fresh = fresh).strikes

    @Test fun alternatingHandsCountOncePerStrokeAndPreserveTheRapidChain() {
        sample()
        val sides = List(8) { it % 2 == 0 }
        val punches = sides.flatMap { isLeft ->
            listOf(.36f, .42f, .47f, .41f, .34f, .30f).flatMap { z ->
                if (isLeft) sample(l = z) else sample(r = z)
            }
        }
        assertEquals(sides, punches.map { it.left })
        assertTrue(punches.all { it.part == Part.CHEST })
        assertTrue(punches.any { it.type == Punch.RAPID })
    }

    @Test fun consecutiveShortJabsCanRetractImmediatelyAfterContact() {
        sample()
        repeat(4) { i ->
            val jabs = listOf(.36f, .42f, .36f, .30f, .30f, .30f).flatMap { sample(l = it) }
            assertEquals("jab ${i + 1}", 1, jabs.size)
            assertEquals(Part.CHEST, jabs.single().part)
        }
    }

    @Test fun fullExtensionAfterFirstContactStillAllowsTheNextPunchFromForwardGuard() {
        // First hit at 42 cm, peak at 58 cm, retract 17 cm before punching again.
        val punches = listOf(.24f, .30f, .36f, .42f, .50f, .58f, .51f, .45f,
            .41f, .42f, .48f, .55f, .59f, .59f).flatMap { sample(r = it) }
        assertEquals(listOf(Part.CHEST, Part.CHEST), punches.map { it.part })
    }

    @Test fun hookCrossingTheHeadBetweenTwoSamplesHitsButPassingAboveMisses() {
        val opponent = PunchTarget(-.27f * .68f, .80f, .68f)
        fun hook(y: Float): List<Strike> {
            val motion = MotionDetector()
            // Both samples fall outside the small head. The line between them crosses its centre at y=0.
            return listOf(-.14f, .14f, .14f).flatMap { x ->
                motion.step(.04f, HandPoint(x, y, .60f), right, opponent).strikes
            }
        }
        assertEquals(Part.HEAD, hook(0f).single().part)
        assertTrue(hook(.18f).none { it.part != null })
    }

    @Test fun smallMovementsWhileStillExtendedCannotRepeatAHit() {
        val extension = listOf(.30f, .36f, .42f, .49f, .55f)
        val wobble = List(18) { if (it % 2 == 0) .52f else .55f }
        val punches = (extension + wobble).flatMap { sample(l = it) }
        assertEquals(1, punches.size)
    }

    @Test fun repeatedTrackingFramesMidStrokeDoNotLoseOrDuplicateThePunch() {
        sample()
        sample(l = .35f)
        repeat(2) { assertTrue(sample(l = .35f, fresh = false).isEmpty()) }
        val punches = listOf(.48f, .54f, .53f).flatMap { sample(l = it) }
        repeat(2) { assertTrue(sample(l = .53f, fresh = false).isEmpty()) }
        assertEquals(Part.CHEST, punches.single().part)
    }

    @Test fun resumingAfterLongTrackingGapDoesNotStrikeAcrossUnknownMotion() {
        sample()
        repeat(12) { assertTrue(sample(fresh = false).isEmpty()) }
        val resume = listOf(.54f, .54f, .47f, .40f, .33f, .30f)
        assertTrue(resume.flatMap { sample(l = it) }.isEmpty())
        val next = listOf(.36f, .44f, .51f, .50f).flatMap { sample(l = it) }
        assertEquals(Part.CHEST, next.single().part)
    }
}
