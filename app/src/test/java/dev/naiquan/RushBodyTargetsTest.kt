package dev.naiquan

import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class RushBodyTargetsTest {
    @Test fun everyArmorLayoutKeepsFiveSeparateScoringSlotsOnExposedBodyParts() {
        for (plate in listOf<Part?>(null) + Part.entries) {
            val order = FollowUp.rushOrder(plate)
            assertEquals(5, order.size)
            assertTrue(order.none { it == Part.HEAD || it == plate })
            assertTrue(order.zipWithNext().none { (a, b) -> a == b })
            val rush = FollowUp()
            rush.begin(Follow.RUSH, 19, false, plate, emptySet(), Random(42))
            assertEquals(order.first(), rush.previewPart)
            rush.tick(FollowUp.RUSH_PREPARE)
            for (i in 0 until FollowUp.RUSH_TARGETS) {
                rush.tick(.125f)
                assertEquals(i, rush.index)
                assertTrue(rush.accept(Strike(Punch.JAB, order[i], true, ring = i), order))
                rush.tick(FollowUp.RUSH_BEAT - .125f)
            }
        }
    }

    @Test fun staleFaceOrCoveredTargetsCannotPreviewOrScore() {
        val rush = FollowUp()
        for (part in listOf(Part.HEAD, Part.BELLY)) {
            rush.begin(Follow.RUSH, 5, true, Part.BELLY, emptySet(), Random(1), part)
            assertEquals(Part.CHEST, rush.previewPart)
            rush.tick(FollowUp.RUSH_PREPARE)
            rush.tick(.01f)
            assertFalse(rush.accept(Strike(Punch.JAB, part, true, ring = 0), listOf(part)))
            assertEquals(0, rush.hits)
            assertEquals(0, rush.mask)
        }
    }

    @Test fun practiceAndFinisherShareBodyOnlyOrdersForRegularAndBossRounds() {
        for (level in listOf(1, 19, 22)) {
            val f = Fight(level, seed = 7, training = true)
            val route = List(f.finisherRingCount) { f.finisherRing(it) }
            assertEquals(if (level < 19) 3 else 5, route.size)
            assertFalse(Part.HEAD in route)
            f.drill("BARRAGE")
            assertEquals(Part.BELLY, f.rushPreview)
            assertNull(f.ring)
            f.step(FollowUp.RUSH_PREPARE, Controls())
            assertEquals(route.first(), f.ring)
            f.step(FollowUp.RUSH_BEAT, Controls())
            assertEquals(Part.CHEST, f.ring)
            assertEquals(route[1], f.ring)
        }
    }
}
