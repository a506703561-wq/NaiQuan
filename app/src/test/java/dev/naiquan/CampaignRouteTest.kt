package dev.naiquan

import org.junit.Assert.*
import org.junit.Test

class CampaignRouteTest {
    private val ids = listOf(5, 7, 9, 11, 14, 15, 16, 17, 18, 19, 20, 21)

    @Test fun routeIsContiguousAndDoesNotJumpToAnIntroOrTheHiddenFight() {
        assertEquals(ids, Campaign.mainIds)
        assertEquals(36, Campaign.totalStars)
        assertEquals(0, Campaign.number(0))
        assertEquals(13, Campaign.number(22))
        assertEquals(21, Campaign.previous(22))
        val medals = IntArray(22)
        ids.forEachIndexed { index, id ->
            assertEquals(index + 1, Campaign.number(id))
            assertEquals(ids.getOrNull(index - 1) ?: ids.first(), Campaign.previous(id))
            assertEquals(ids.getOrNull(index + 1) ?: ids.last(), Campaign.next(id))
            assertEquals(id, FinalRoute.firstUncleared(medals))
            medals[id] = 1
        }
        assertFalse(FinalRoute.open(medals))
        assertEquals(ids.first(), FinalRoute.firstMissing(medals))
    }

    @Test fun oldStarsMergeOnlyWithTheSameFormAndNeverCountTwice() {
        val oldToNew = mapOf(1 to 5, 2 to 7, 3 to 9, 4 to 11, 6 to 14, 8 to 15,
            10 to 16, 12 to 18, 13 to 17)
        for ((old, current) in oldToNew) {
            assertEquals(current, Campaign.mainId(old))
            assertEquals(Campaign[current].form, Campaign[old].form)
            val legacy = IntArray(23).apply {
                this[0] = 7
                this[22] = 7
                this[old] = 3
                this[current] = 5
            }
            val merged = FinalRoute.mergeLegacy(legacy)
            assertEquals(0, merged[old])
            assertEquals(7, merged[current])
            assertEquals(3, FinalRoute.stars(merged))
            assertArrayEquals(merged, FinalRoute.mergeLegacy(merged))
            assertEquals(3, legacy[old])
            assertEquals(5, legacy[current])
        }
    }

    @Test fun migratedSaveCannotSkipAnUnbeatenOpponentOrLockTheEnding() {
        val old = IntArray(22)
        old[1] = 7
        old[2] = 6
        old[5] = 1
        old[9] = 1
        assertEquals(7, FinalRoute.firstUncleared(FinalRoute.mergeLegacy(old)))
        old[2] = 7
        assertEquals(11, FinalRoute.firstUncleared(FinalRoute.mergeLegacy(old)))
        old.fill(7)
        val complete = FinalRoute.mergeLegacy(old)
        assertTrue(FinalRoute.open(complete))
        assertEquals(Campaign.totalStars, FinalRoute.stars(complete))
        old[21] = 0b1011
        assertFalse(FinalRoute.open(FinalRoute.mergeLegacy(old)))
    }

    @Test fun neitherRingModeRequiresBlockingOrChargingForAStar() {
        val disallowed = setOf(Stat.GUARD, Stat.HUG_GUARD, Stat.PARRY, Stat.CHARGE)
        for (id in ids) {
            val bout = Campaign[id]
            assertFalse(bout.a.stat in disallowed || bout.b.stat in disallowed)
            for (mask in 0..7) for (rings in listOf(true, false)) {
                val guide = bout.guideFor(mask, rings)
                assertFalse(guide, "蓝圈" in guide || "蓝挡" in guide || "护脸" in guide)
            }
        }
    }

    @Test fun timeStarsUseTheRelaxedLimitAtHundredthSecondPrecision() {
        val goals = ids.flatMap { listOf(Campaign[it].a, Campaign[it].b) }.filter { it.stat == Stat.FAST }
        assertEquals(listOf(85, 105), goals.map { it.count })
        for (goal in goals) {
            val end = goal.count * 100
            assertTrue(goal.withinTime(end))
            assertFalse(goal.withinTime(end + 1))
            assertTrue(goal.progress(0, end, resolved = true, won = true).startsWith("★"))
            assertTrue(goal.progress(0, end, resolved = true, won = false).startsWith("☆"))
        }
    }
}
