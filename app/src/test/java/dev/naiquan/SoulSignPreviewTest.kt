package dev.naiquan

import org.junit.Assert.*
import org.junit.Test

class SoulSignPreviewTest {
    @Test fun stampStripAdvancesOnlyAfterMidnightAndShowsThePayout() {
        val book = SoulBook()
        for (day in 1..15) {
            val date = 21_000L + day
            val slot = (day-1) % 7 + 1
            val before = SoulSignPreview(book, date)
            assertTrue(before.available)
            assertEquals(slot, before.slot)
            assertEquals(slot-1, before.earned)
            assertEquals(day-1, before.count)
            assertEquals(if (slot==7) 10 else 5, before.reward)
            assertEquals(before.reward, book.sign(date))
            val after = SoulSignPreview(book, date)
            assertFalse(after.available)
            assertEquals(slot, after.slot)
            assertEquals(slot, after.earned)
            assertEquals(day, after.count)
            assertEquals(7-slot, after.untilDouble)
        }
    }

    @Test fun staleClockCannotPromptAnotherClaimAndMissingDayResetsPreviewOnly() {
        val book = SoulBook()
        for (day in 1L..6L) book.sign(day)
        val original = book.encode()
        val rewind = SoulSignPreview(book, 2L)
        assertTrue(rewind.rolledBack)
        assertFalse(rewind.available)
        assertEquals(6, rewind.earned)
        val late = SoulSignPreview(book, 8L)
        assertTrue(late.missed)
        assertEquals(0, late.count)
        assertEquals(0, late.earned)
        assertEquals(1, late.slot)
        assertEquals(5, late.reward)
        assertEquals(original, book.encode())
    }
}
