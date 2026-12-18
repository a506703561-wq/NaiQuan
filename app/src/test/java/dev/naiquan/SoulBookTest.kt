package dev.naiquan

import org.junit.Assert.*
import org.junit.Test

class SoulBookTest {
    private fun reload(book: SoulBook): SoulBook {
        val saved = book.encode()
        assertFalse(saved.any { it == '|' || it == '\n' || it == '\r' })
        return SoulBook.decode(saved).also { assertEquals(saved, it.encode()) }
    }

    @Test fun doubleEverySevenConsecutiveDaysAcrossRestarts() {
        var book = SoulBook()
        for (i in 1..21) {
            val today = 20_000L + i
            assertTrue(book.canSign(today))
            assertEquals(if (i % 7 == 0) 10 else 5, book.sign(today))
            book = reload(book)
            assertFalse(book.canSign(today))
            assertEquals(0, book.sign(today))
            assertEquals(0, book.sign(today - 10))
            assertEquals(today, book.lastDay)
            assertEquals(i, book.streak)
            assertEquals(5 * (i + i / 7), book.souls)
        }
    }

    @Test fun missingTheSeventhDayResetsStreakAndKeepsTheWallet() {
        val book = SoulBook()
        for (day in 1L..6L) book.sign(day)
        assertEquals(5, book.sign(8L))
        assertEquals(1, book.streak)
        assertEquals(35, book.souls)
        for (day in 9L..13L) assertEquals(5, book.sign(day))
        assertEquals(10, book.sign(14L))
        assertEquals(70, reload(book).souls)
    }

    @Test fun onlyShopGlovesCanBeBoughtAndCannotChargeTwice() {
        val book = SoulBook()
        assertEquals(SoulGlove.PRACTICE, book.glove)
        for (g in SoulGlove.entries) {
            assertEquals(g == SoulGlove.PRACTICE, book.owns(g))
            assertFalse(book.equip(g))
            assertFalse(book.buy(g))
        }
        for (day in 1L..35L) book.sign(day)
        for (g in listOf(SoulGlove.DAWN, SoulGlove.PURPLE, SoulGlove.LEGEND, SoulGlove.PRACTICE)) {
            assertEquals(0, book.price(g))
            assertFalse(book.buy(g))
        }
        for (g in listOf(SoulGlove.FIRE, SoulGlove.ICE, SoulGlove.GOLD, SoulGlove.SEEK)) {
            val before = book.souls
            assertEquals(40, book.price(g))
            assertTrue(book.buy(g))
            assertFalse(book.buy(g))
            assertEquals(before - 40, book.souls)
            assertTrue(book.equip(g))
            val restored = reload(book)
            assertTrue(restored.owns(g))
            assertEquals(g, restored.glove)
        }
        assertEquals(40, book.souls)
    }

    @Test fun storyAndAchievementGrantsArePermanentWithoutWritingRankHistory() {
        val book = SoulBook()
        assertTrue(book.awaken())
        assertEquals(SoulGlove.DAWN, book.glove)
        assertTrue(book.unlockBreak())
        assertTrue(book.equip(SoulGlove.PURPLE))
        assertTrue(book.unlockLegend())
        val restored = reload(book)
        assertFalse(restored.awaken())
        assertFalse(restored.unlockBreak())
        assertFalse(restored.unlockLegend())
        assertEquals(SoulGlove.PURPLE, restored.glove)
        assertEquals(0, restored.souls)
        assertEquals(0, restored.maxRank)
        assertTrue(TrailBoss.entries.none(restored::unlocked))
    }

    @Test fun eachBranchCostsSixTwelveEighteenAndOnePerkIsActive() {
        val book = SoulBook()
        assertFalse(book.upgrade(0))
        assertFalse(book.upgrade(-1))
        assertFalse(book.upgrade(3))
        for (day in 1L..21L) book.sign(day)
        for (b in 0..2) {
            val perks = SoulPerk.entries.filter { it.branch == b }
            assertEquals(2, perks.size)
            for (level in 0..2) {
                assertEquals(level, book.level(b))
                assertFalse(book.choose(perks.first()))
                val before = book.souls
                val cost = listOf(6, 12, 18)[level]
                assertEquals(cost, book.cost(b))
                assertTrue(book.upgrade(b))
                assertEquals(before - cost, book.souls)
            }
            assertEquals(3, book.level(b))
            assertEquals(0, book.cost(b))
            assertFalse(book.upgrade(b))
            for (perk in perks) {
                assertTrue(book.choose(perk))
                assertEquals(perk, reload(book).perk)
            }
        }
        assertEquals(12, book.souls)
        assertTrue(book.choose(SoulPerk.NONE))
        assertEquals(SoulPerk.NONE, reload(book).perk)
    }

    @Test fun jumpAcrossSegmentsAndReplayWithoutCreditingSkippedRanks() {
        var book = SoulBook()
        assertEquals(-1, book.highest)
        assertEquals(0, book.maxRank)
        assertEquals(0, book.clear(1, TrailBoss.RIFT))
        val route = listOf(0, 2, 4, 6, 8, 10, 12, 13, 15)
        var reward = 0
        for (rank in route) {
            assertEquals(0, book.clear(book.maxRank + 1, TrailBoss.RIFT))
            assertEquals(12 + 2 * rank, book.clear(rank, TrailBoss.ECHO))
            reward += 12 + 2 * rank
            book = reload(book)
            assertEquals(reward, book.souls)
            assertEquals(rank, book.highest)
            assertEquals(minOf(rank + 2, 15), book.maxRank)
        }
        for (rank in 0..15) assertEquals(rank in route, book.cleared(rank, TrailBoss.ECHO))
        assertFalse(book.unlocked(TrailBoss.RIFT))
        assertEquals(12, book.clear(0, TrailBoss.ECHO))
        assertEquals(42, book.clear(15, TrailBoss.RIFT))
        assertFalse(book.owns(SoulGlove.LEGEND))
        assertEquals(14, book.clear(1, TrailBoss.ORBIT))
        assertEquals(15, book.highest)
        assertEquals(reward + 68, book.souls)
        assertTrue(reload(book).owns(SoulGlove.LEGEND))
    }

    @Test fun allFortyEightRankAndBossPairsSurviveRoundTrip() {
        val book = SoulBook()
        for (rank in 0..15) for (boss in TrailBoss.entries) {
            assertFalse(book.cleared(rank, boss))
            assertEquals(12 + 2 * rank, book.clear(rank, boss))
        }
        val restored = reload(book)
        for (rank in 0..15) for (boss in TrailBoss.entries) assertTrue(restored.cleared(rank, boss))
        assertFalse(restored.cleared(-1, TrailBoss.ECHO))
        assertFalse(restored.cleared(32, TrailBoss.ECHO))
    }

    @Test fun invalidFieldsCannotGrantAFreePerkOrEraseAnIndependentWallet() {
        val restored = SoulBook.decode("sb1;23;123;4;2,99,-1;DAWN;DODGE;FUTURE,ICE;RIFT=-1,ECHO=1")
        assertEquals(23, restored.souls)
        assertEquals(0, restored.sign(123L))
        assertEquals(4, restored.streak)
        assertEquals(SoulGlove.PRACTICE, restored.glove)
        assertTrue(restored.owns(SoulGlove.ICE))
        assertEquals(SoulPerk.NONE, restored.perk)
        assertEquals(2, restored.level(0))
        assertEquals(0, restored.level(1))
        assertEquals(0, restored.level(2))
        assertFalse(restored.unlocked(TrailBoss.RIFT))
        assertTrue(restored.cleared(0, TrailBoss.ECHO))
        assertEquals(SoulBook().encode(), SoulBook.decode("").encode())
    }
}
