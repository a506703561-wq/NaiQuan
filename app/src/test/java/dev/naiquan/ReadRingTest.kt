package dev.naiquan

import org.junit.Assert.*
import org.junit.Test

/** Respond only to the announced move, using the same frame inputs as a match. */
class ReadRingTest {
    private val idle = Controls()
    private val cover = Controls(cover = true)
    private val lean = Controls(lean = true)
    private val duck = Controls(duck = true)

    private fun Fight.until(input: Controls = idle, done: Fight.() -> Boolean) {
        repeat(1500) {
            if (done()) return
            step(.01f, input)
        }
        fail("level=$level phase=$phase move=$move ring=$readRing time=$qte hp=$hp/$enemyHp")
    }

    private fun first(level: Int) = Fight(level, seed = 77, readRings = true).apply {
        step(bout.intro, idle)
        until { qte > 0f }
    }

    private fun Fight.defend(input: Controls, late: Boolean = true) {
        assertTrue(qte > 0f)
        if (late) until { qte <= .18f }
        until(input) { qte == 0f }
    }

    private fun Fight.hit(part: Part?, left: Boolean = true, heavy: Boolean = false) {
        step(.01f, Controls(listOf(Strike(Punch.CROSS, part, left, heavy))))
    }

    private fun Fight.answerWarning() {
        val expected = requireNotNull(readRing)
        val previous = readSuccessId
        when (expected) {
            ReadRing.HIT -> hit(requireNotNull(readPart))
            ReadRing.EVADE -> defend(when (dodge) {
                Dodge.LEAN -> lean
                Dodge.DUCK -> duck
                Dodge.NONE -> error("Undodgeable yellow warning in level $level")
            })
        }
        assertEquals("level=$level ring=$expected", previous + 1, readSuccessId)
        assertEquals(expected, readSuccess)
    }

    @Test fun defaultModeRetainsFreeChoiceOfDefense() {
        val f = Fight(1, seed = 77)
        f.step(f.bout.intro, idle)
        f.until { qte > 0f }
        assertNull(f.readRing)
        assertEquals(Dodge.LEAN, f.dodge)
        f.defend(lean)
        assertTrue(f.lastPerfect)
        assertEquals(1.5f, f.counter, .001f)
        assertNull(f.readSuccess)
    }

    @Test fun everyFirstWarningHasAPlayableAction() {
        for (level in 1..22) {
            val f = first(level)
            val action = requireNotNull(f.readRing) { "Missing warning in level $level" }
            val expected = when (level) {
                1, 7, 14, 18, 19 -> ReadRing.HIT
                2, 6, 11, 13, 15, 17, 20 -> ReadRing.EVADE
                else -> null
            }
            if (expected != null) assertEquals("level=$level", expected, action)
            assertEquals(1f, f.readRemaining, .0001f)
            when (action) {
                ReadRing.HIT -> {
                    assertNotNull(f.readPart)
                    assertEquals(f.opening, f.readPart)
                    assertTrue(f.readPart != f.armorPart || f.armorExposed)
                }
                ReadRing.EVADE -> assertNotEquals(Dodge.NONE, f.dodge)
            }
            if (action != ReadRing.HIT) assertNull(f.readPart)
            f.answerWarning()
        }
    }

    @Test fun reactingToVisibleWarningsCanEarnEveryColorSpecificCampaignStar() {
        val actions = setOf(Stat.GUARD, Stat.PARRY, Stat.DODGE, Stat.EVADE,
            Stat.HUG_GUARD, Stat.HUG_DODGE, Stat.INTERRUPT, Stat.RETURN)
        for (level in Campaign.mainIds) {
            val bout = Campaign[level]
            val required = (if (bout.a.stat in actions) 2 else 0) or (if (bout.b.stat in actions) 4 else 0)
            if (required == 0) continue
            val f = first(level)
            // A critical can cancel queued attacks. Only count real warnings.
            for (beat in 1..16) {
                f.until { qte > 0f }
                f.answerWarning()
                if (f.counter > 0f && (bout.a.stat == Stat.RETURN || bout.b.stat == Stat.RETURN)) {
                    assertNull(f.readRing)
                    f.hit(requireNotNull(f.opening))
                }
                if (f.stars and required == required) break
            }
            assertEquals("Missing challenge in level $level", required, f.stars and required)
        }
    }

    @Test fun trackingLossFreezesTheSameRingAndDoesNotAwardAnAnswer() {
        val f = first(2)
        val id = f.readId
        val previous = f.readSuccessId
        f.step(f.window / 2, idle)
        assertEquals(.5f, f.readRemaining, .0001f)
        val remaining = f.qte
        val clock = f.time
        f.step(3f, cover.copy(tracked = false))
        assertTrue(f.paused)
        assertEquals(remaining, f.qte, 0f)
        assertEquals(clock, f.time, 0f)
        assertEquals(previous, f.readSuccessId)
        f.step(.01f, idle)
        assertFalse(f.paused)
        assertEquals(id, f.readId)
        assertEquals(ReadRing.EVADE, f.readRing)
        assertEquals((remaining - .01f) / f.window, f.readRemaining, .0001f)
        f.defend(lean)
        assertEquals(ReadRing.EVADE, f.readSuccess)
        assertTrue(f.readPerfect)
        assertNotEquals(previous, f.readSuccessId)
        assertNull(f.readRing)
        assertEquals(0f, f.readRemaining, 0f)
        val success = f.readSuccessId
        f.until { qte > 0f }
        assertNotEquals(id, f.readId)
        assertEquals(success, f.readSuccessId)
    }

    @Test fun wrongDefenseDoesNotCountEvenInThePerfectWindow() {
        for ((level, wrong) in listOf(1 to lean, 2 to cover, 2 to duck, 13 to lean, 17 to cover)) {
            val f = first(level)
            val previous = f.readSuccessId
            f.defend(wrong)
            assertEquals("level=$level", previous, f.readSuccessId)
            assertNull(f.readSuccess)
            assertFalse(f.lastPerfect)
            assertEquals(0f, f.counter, 0f)
            assertTrue("level=$level", f.hp < 100f)
        }
    }

    @Test fun earlyDefenseWorksButOnlyFreshDefenseEarnsACounter() {
        for ((level, input) in listOf(17 to duck, 2 to lean)) {
            val early = first(level)
            val action = early.readRing
            early.defend(input, late = false)
            assertEquals(action, early.readSuccess)
            assertFalse(early.readPerfect)
            assertEquals(0f, early.counter, 0f)
            assertEquals(0, early.score)
            val late = first(level)
            late.defend(input)
            assertEquals(action, late.readSuccess)
            assertTrue(late.readPerfect && late.lastPerfect)
            assertEquals(20, late.score)
            assertEquals(1.5f, late.counter, .001f)
            assertEquals(100f, late.hp, 0f)
            assertTrue(late.earnedPerfect)
        }
    }

    @Test fun aPunchCannotReplaceADodgeButThePlayerCanStillRecover() {
        for ((level, input) in listOf(17 to duck, 2 to lean)) {
            val f = first(level)
            val action = f.readRing
            val hp = f.enemyHp
            val previous = f.readSuccessId
            f.hit(f.bout.base, heavy = true)
            assertEquals(action, f.readRing)
            assertEquals(previous, f.readSuccessId)
            assertEquals(hp, f.enemyHp, 0f)
            assertEquals(0, f.score)
            assertEquals(0, f.interrupts)
            assertEquals(0f, f.flight, 0f)
            f.defend(input)
            assertEquals(action, f.readSuccess)
            assertTrue(f.readPerfect)
        }
    }

    @Test fun redRejectsWrongBodyPartAndUsesTheActualMatchingHandOnce() {
        val f = first(7)
        val target = requireNotNull(f.readPart)
        val wrong = Part.entries.first { it != target && it != f.armorPart }
        val hp = f.enemyHp
        val previous = f.readSuccessId
        f.hit(wrong, heavy = true)
        assertEquals(previous, f.readSuccessId)
        assertEquals(hp, f.enemyHp, 0f)
        assertEquals(0, f.score)
        assertEquals(target, f.readPart)
        val pair = Strike(Punch.DOUBLE, wrong, true, heavy = true,
            partner = Strike(Punch.CROSS, target, false))
        f.step(.01f, Controls(listOf(pair)))
        assertEquals(ReadRing.HIT, f.readSuccess)
        assertFalse(f.readPerfect)
        assertEquals(target, f.hitPart)
        assertFalse(f.punchLeft)
        assertEquals(1, f.hits)
        assertEquals(1, f.interrupts)
        assertEquals(0, f.launches)
        assertEquals(0f, f.qte, 0f)
    }

    @Test fun redOnlyAddsTenPointsForAHitInsideTheLastThreeTenths() {
        fun interrupt(remaining: Float) = first(7).apply {
            step(qte - remaining, idle)
            hit(requireNotNull(readPart))
            assertEquals(ReadRing.HIT, readSuccess)
            assertEquals(1, interrupts)
            assertEquals(0f, qte, 0f)
        }
        val early = interrupt(.33f)
        val perfect = interrupt(.29f)
        assertFalse(early.readPerfect)
        assertTrue(perfect.readPerfect)
        assertEquals(early.score + 10, perfect.score)
        assertEquals(early.enemyHp, perfect.enemyHp, 0f)
        val missed = first(7)
        missed.defend(cover)
        assertNull(missed.readSuccess)
        assertTrue(missed.hp < 100f)
        assertEquals(0, missed.interrupts)
    }

    @Test fun eitherBareJabInterruptsAnArmoredRedWarningWithoutWaiting() {
        for (level in listOf(7, 19)) for (left in listOf(false, true)) {
            val f = Fight(level, seed = 77, readRings = true)
            f.step(f.bout.intro, idle)
            for (part in listOf(Part.CHEST, Part.BELLY, Part.HEAD, Part.CHEST, Part.BELLY)) f.hit(part)
            f.until { qte > 0f }
            assertTrue(f.armored)
            assertEquals(ReadRing.HIT, f.readRing)
            val target = requireNotNull(f.readPart)
            assertNull(f.answerHand)
            assertFalse(f.answerHeavy)
            assertEquals("红圈 · 打${target.label}", f.readCommand)
            val hp = f.enemyHp
            f.step(.01f, Controls(listOf(Strike(Punch.JAB, target, left))))
            assertTrue(f.enemyHp < hp)
            assertEquals(1, f.interrupts)
            assertEquals(1, f.readSuccessId)
            assertNull(f.readRing)
            assertFalse(f.armored)
        }
    }

    @Test fun lessonIsOneImmediateHitFollowedByTwoDistinctDodges() {
        assertEquals(listOf(ReadRing.HIT, ReadRing.EVADE), ReadRing.entries.toList())
        assertEquals(listOf(Dodge.NONE, Dodge.DUCK, Dodge.LEAN), readLessonMoves.map { it.dodge })
        for (level in Campaign.mainIds) {
            val bout = Campaign[level]
            for (goal in listOf(bout.a, bout.b))
                assertFalse(goal.stat in setOf(Stat.GUARD, Stat.PARRY, Stat.HUG_GUARD))
        }
    }
}
