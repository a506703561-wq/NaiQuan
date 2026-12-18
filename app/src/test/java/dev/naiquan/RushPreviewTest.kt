package dev.naiquan

import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class RushPreviewTest {
    private val moves = Punch.entries.toSet()
    private val rings = listOf(Part.BELLY, Part.CHEST)
    private fun punch(index: Int) = Strike(Punch.JAB, rings[index], true, ring = index)

    @Test fun practiceAndMatchesPreviewTheFirstTargetWithoutSpendingScoringTime() {
        assertEquals(1.5f, FollowUp.RUSH_PREPARE, 0f)
        for (training in listOf(false, true)) {
            val f = FollowUp()
            f.begin(Follow.RUSH, 7, training, null, moves, Random(77))
            assertEquals(6, f.goal)
            assertEquals(4f, f.duration, 0f)
            assertEquals(Part.BELLY, f.previewPart)
            assertEquals(0f, f.previewProgress, 0f)
            assertTrue(f.hint.contains(Part.BELLY.label))
            f.tick(.75f)
            assertEquals(.5f, f.previewProgress, .0001f)
            f.tick(.60f)
            assertTrue(f.hint.contains("准备"))
            assertFalse(f.ready)
            assertEquals(-1, f.index)
            assertFalse(f.accept(punch(0), rings))
            assertEquals(4f, f.left, 0f)
            f.tick(.15f)
            assertNull(f.previewPart)
            assertEquals(1f, f.previewProgress, 0f)
            assertTrue(f.ready)
            assertEquals(0, f.index)
            assertEquals(4f, f.left, 0f)
            // The input sample was captured before the ring became live.
            assertFalse(f.accept(punch(0), rings))
            assertEquals(0, f.hits)
            assertEquals(0, f.mask)
            f.tick(.01f)
            // Six hits can all land before the first target changes.
            repeat(6) { beat ->
                assertEquals(0, f.index)
                assertTrue(f.accept(punch(0), rings))
                assertEquals(beat + 1, f.hits)
                if (beat < 5) f.tick(.20f)
            }
            assertEquals(1, f.mask)
            assertFalse(f.accept(punch(0), rings))
            assertEquals(6, f.hits)
        }
    }

    @Test fun aFrameStraddlingTheStartCannotCashInAPreviewPunch() {
        val f = FollowUp()
        f.begin(Follow.RUSH, 1, false, null, moves, Random(77))
        f.tick(1.49f)
        f.tick(.03f)
        assertTrue(f.ready)
        assertEquals(3.98f, f.left, .0001f)
        assertFalse(f.accept(punch(0), rings))
        f.tick(.98f)
        assertEquals(0, f.index)
        assertEquals(3f, f.left, .0001f)
        assertTrue(f.accept(punch(0), rings))
        f.tick(.99f)
        assertEquals(0, f.index)
        assertFalse(f.accept(punch(1), rings))
        f.tick(.01f)
        assertEquals(1, f.index)
        assertEquals(2f, f.left, .0001f)
        // The sample was taken on the old target just before the two-second switch.
        assertTrue(f.accept(punch(0), rings))
        assertFalse(f.accept(punch(1), rings))
        f.tick(.56f)
        assertFalse(f.accept(punch(0), rings))
        f.tick(1.43f)
        assertTrue(f.ready)
        assertEquals(1, f.index)
        assertTrue(f.accept(punch(1), rings))
        assertEquals(3, f.hits)
        assertEquals(3, f.mask)
        f.tick(.01f)
        assertFalse(f.ready)
        assertEquals(-1, f.index)
        assertTrue(f.expired(false))
        assertEquals(0f, f.left, 0f)
    }

    @Test fun aPendingLastStrikeCanFinishAfterFourSecondsButCannotReviveTheFirstTarget() {
        val f = FollowUp()
        f.begin(Follow.RUSH, 1, false, null, moves, Random(77))
        f.tick(1.5f)
        repeat(3) {
            f.tick(.25f)
            assertTrue(f.accept(punch(0), rings))
        }
        f.tick(1.25f)
        repeat(2) {
            f.tick(.25f)
            assertTrue(f.accept(punch(1), rings))
        }
        f.tick(1.49f)
        assertEquals(5, f.hits)
        f.tick(.02f)
        assertFalse(f.ready)
        assertFalse(f.expired(true))
        f.tick(.10f)
        assertFalse(f.accept(punch(0), rings))
        assertTrue(f.accept(punch(1), rings))
        assertFalse(f.accept(punch(1), rings))
        assertEquals(6, f.hits)
        assertEquals(3, f.mask)
    }

    @Test fun armorAndCustomRingOrderAlwaysPointToTheActualFirstPart() {
        val f = FollowUp()
        f.begin(Follow.RUSH, 5, false, Part.BELLY, moves, Random(11))
        assertEquals(Part.CHEST, f.previewPart)
        f.stop()
        assertNull(f.previewPart)
        assertEquals(0f, f.previewProgress, 0f)
        val order = listOf(Part.LEFT, Part.RIGHT)
        f.begin(Follow.RUSH, 5, false, Part.BELLY, moves, Random(11), order.first())
        val target = requireNotNull(f.previewPart)
        assertEquals(order.first(), target)
        repeat(135) { f.tick(1f / 90f) }
        assertEquals(0, f.index)
        assertEquals(4f, f.left, .0001f)
        f.tick(.02f)
        assertTrue(f.accept(Strike(Punch.JAB, target, true, ring = 0), order))
    }

    @Test fun onlyRushGetsTheLongPreviewAndFollowTheHandsStillOffersThreeMoves() {
        val f = FollowUp()
        for (kind in listOf(Follow.TARGET, Follow.SEQUENCE)) {
            f.begin(kind, 5, false, null, moves, Random(3))
            assertNull(f.previewPart)
            assertEquals(0f, f.previewProgress, 0f)
            f.tick(.34f)
            assertFalse(f.ready)
            f.tick(.01f)
            assertTrue(f.ready)
            assertEquals(3f, f.left, 0f)
        }
        val shown = mutableSetOf<Punch>()
        repeat(f.goal) {
            f.tick(.1f)
            val move = requireNotNull(f.punch)
            shown.add(move)
            assertTrue(f.accept(Strike(move, Part.CHEST, requireNotNull(f.hand)), emptyList()))
        }
        assertEquals(setOf(Punch.CROSS, Punch.HOOK, Punch.UPPER), shown)
    }
}
