package dev.naiquan

import org.junit.Assert.*
import org.junit.Test

class FinalRouteTest {
    private val idle = Controls()

    private fun Fight.until(input: Controls = idle, condition: Fight.() -> Boolean) {
        repeat(800) {
            if (condition()) return
            step(.01f, input)
        }
        fail("Level $level, phase $phase, foe $foe, QTE $qte, hint $hint")
    }

    @Test fun onlyTheThreeBitsOfEachOfficialBoutOpenTheLobbyChallenge() {
        val awards = IntArray(23)
        assertEquals(5, FinalRoute.firstMissing(awards))
        assertFalse(FinalRoute.open(awards))
        for (level in Campaign.mainIds) {
            val bout = Campaign[level]
            assertEquals(level, bout.id)
            assertNotEquals(Stat.NONE, bout.a.stat)
            assertNotEquals(Stat.NONE, bout.b.stat)
            assertNotEquals(bout.a, bout.b)
            awards[level] = 7
        }
        assertEquals(36, FinalRoute.stars(awards))
        assertTrue(FinalRoute.open(awards))
        assertEquals(21, FinalRoute.firstMissing(awards))
        // Tutorial, expedition and secret medals cannot replace a missed objective.
        awards.fill(7)
        for (level in Campaign.mainIds) for (bit in listOf(1, 2, 4)) {
            awards[level] = 7 xor bit
            assertFalse("level=$level missing=$bit", FinalRoute.open(awards))
            assertEquals(level, FinalRoute.firstMissing(awards))
            assertEquals(35, FinalRoute.stars(awards))
            awards[level] = 7
        }
        awards[21] = 6
        awards[17] = 5
        awards[9] = 3
        assertEquals(9, FinalRoute.firstMissing(awards))
        awards[9] = awards[9] or 4
        assertEquals(17, FinalRoute.firstMissing(awards))
        assertEquals(21, FinalRoute.firstUncleared(awards))
    }

    @Test fun missingOrMalformedSavesCannotUnlockByTotalBitCount() {
        assertFalse(FinalRoute.open(IntArray(0)))
        assertEquals(5, FinalRoute.firstMissing(IntArray(0)))
        val incomplete = IntArray(21) { 7 }
        assertFalse(FinalRoute.open(incomplete))
        assertEquals(21, FinalRoute.firstMissing(incomplete))
        val malformed = IntArray(22) { 7 }
        malformed[14] = 0b1011
        assertFalse(FinalRoute.open(malformed))
        assertEquals(14, FinalRoute.firstMissing(malformed))
    }

    @Test fun onlyFirstVictoryInSecretModePlaysTheEnding() {
        for (mask in 0..7) {
            val secret = mask and 1 != 0
            val won = mask and 2 != 0
            val awoken = mask and 4 != 0
            assertEquals("mask=$mask", mask == 3, FinalRoute.ending(secret, won, awoken))
        }
    }

    @Test fun tracksFollowTheActivePageAndBoss() {
        for (level in 1..22) {
            assertEquals("keys", ArenaChoice.track(level, match = false, lobby = true))
            assertNull(ArenaChoice.track(level, match = false, lobby = false))
            val expected = when (level) {
                19, 20 -> "rain"
                21 -> "sifeng"
                22 -> "pulse"
                else -> "family"
            }
            assertEquals("track for $level", expected, ArenaChoice.track(level, match = true, lobby = false))
        }
        assertEquals("keys", ArenaChoice.track(0, match = false, lobby = true))
    }

    @Test fun hiddenBossTelegraphsAndKeepsItsBorrowedFormForExactlyOneChain() {
        val hidden = Campaign[22]
        assertEquals(Campaign[1].form, hidden.form)
        assertEquals(Stat.NONE, hidden.a.stat)
        assertEquals(Stat.NONE, hidden.b.stat)
        val fight = Fight(22, habits = IntArray(16).also { it[0] = 50 }, seed = 77)
        fight.acceptAwakening()
        assertEquals(Phase.FIGHT, fight.phase)
        fight.until { transforming }
        assertEquals(hidden.form, fight.foe)
        assertEquals(Guard.NONE, fight.guard)
        assertEquals(0f, fight.qte, 0f)
        fight.until { qte > 0f }
        val borrowed = fight.foe
        assertTrue("Expected a multi-hit form, got $borrowed", borrowed in 2..11)
        assertFalse(fight.transforming)
        val block = Controls(cover = true)
        fight.until(block) { qte == 0f }
        assertFalse(fight.lastPerfect)
        assertEquals(borrowed, fight.foe)
        fight.until(block) { qte > 0f }
        assertEquals(borrowed, fight.foe)
        fight.until(block) { qte == 0f }
        assertEquals(hidden.form, fight.foe)
        assertEquals(0, fight.stars)
    }

    @Test fun goalsResetOnRetryAndAwardIndependentlyOfVictory() {
        fun start() = Fight(5, seed = 77).apply { step(bout.intro, idle) }
        val hit = Controls(strikes = listOf(Strike(Punch.JAB, Part.BELLY, true)))
        val first = start()
        repeat(2) { first.step(.01f, hit) }
        assertEquals(0, first.stars)
        first.step(.01f, hit)
        assertEquals(2, first.stars)
        assertFalse(first.won)
        val next = start()
        assertEquals(0, next.stars)
        next.step(.01f, hit)
        next.step(.18f, idle)
        // The elite opener covers its head. Finish the belly combo on the exposed chest.
        assertTrue(next.blocks(Part.HEAD))
        assertFalse(next.blocks(Part.CHEST))
        next.step(.01f, Controls(strikes = listOf(Strike(Punch.UPPER, Part.CHEST, true))))
        assertEquals(4, next.stars)
        assertEquals(6, first.stars or next.stars)
    }
}
