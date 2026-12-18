package dev.naiquan

import org.junit.Assert.*
import org.junit.Test

class CombatTempoTest {
    private val forms = (1..12).map { Temperament[it] }
    private val styles = forms + Temperament.awakened
    private val idle = Controls()

    private fun CombatTempo.assertEntry(expected: Mood, id: Int) {
        assertEquals(expected, mood)
        assertEquals(id, serial)
        assertEquals(0f, age, 0f)
        assertEquals(1f, remaining, 0f)
        assertEquals(-1, guardBeat)
    }

    private fun angry(style: Temperament) = CombatTempo().apply {
        assertTrue(step(style.calm, style, clear = true))
        assertEntry(Mood.ANGRY, 1)
    }

    @Test fun twelveFormsAndTheAwakenedOpponentCompleteAFullCycle() {
        assertEquals(13, styles.map { it.style }.distinct().size)
        assertEquals(setOf(4, 5, 6), forms.map { it.flurry }.toSet())
        for (s in styles) {
            assertTrue(s.style, s.calm in 10f..14f)
            assertTrue(s.style, s.fury in 10f..14f)
            assertTrue(s.style, s.rest in 8f..11f)
            assertTrue(s.style, s.flurry in 4..6)
            val t = CombatTempo()
            t.assertEntry(Mood.NORMAL, 0)
            assertNull(t.guard())
            assertFalse(t.step(s.calm / 2, s, true))
            assertEquals(s.calm / 2, t.age, .0001f)
            assertEquals(.5f, t.remaining, .0001f)
            assertTrue(t.step(s.calm / 2, s, true))
            t.assertEntry(Mood.ANGRY, 1)
            assertNull(t.guard())
            // A delayed first attack cannot let the entire angry phase expire unseen.
            assertFalse(t.step(s.fury + 1f, s, true))
            assertEquals(0f, t.remaining, 0f)
            repeat(s.flurry - 1) {
                t.answer(success = false, perfect = false)
                assertFalse(t.step(.01f, s, true))
            }
            t.answer(success = false, perfect = false)
            assertTrue(t.step(.01f, s, true))
            t.assertEntry(Mood.WEAK, 2)
            assertFalse(t.step(s.rest / 2, s, true))
            assertEquals(.5f, t.remaining, .0001f)
            assertTrue(t.step(s.rest / 2, s, true))
            t.assertEntry(Mood.NORMAL, 3)
            assertNull(t.guard())
        }
    }

    @Test fun aPendingAttackOrCounterDelaysEachTransitionUntilItIsClear() {
        val s = Temperament[1]
        val t = CombatTempo()
        for ((serial, duration) in listOf(s.calm, s.fury, s.rest).withIndex()) {
            val current = t.mood
            if (current == Mood.ANGRY) repeat(s.flurry) { t.answer(true, false) }
            assertFalse(t.step(duration + .1f, s, clear = false))
            assertFalse(t.step(.2f, s, clear = false))
            assertEquals(current, t.mood)
            assertEquals(serial, t.serial)
            assertEquals(0f, t.remaining, 0f)
            assertTrue(t.step(.01f, s, clear = true))
            t.assertEntry(listOf(Mood.ANGRY, Mood.WEAK, Mood.NORMAL)[serial], serial + 1)
        }
    }

    @Test fun invalidDeltasCannotSpendTheLastFrameOrApplyAQueuedProvocation() {
        val t = CombatTempo()
        val s = Temperament[5]
        t.step(s.calm, s, clear = false)
        for (dt in listOf(0f, -.1f, Float.NaN, Float.POSITIVE_INFINITY)) {
            assertFalse(t.step(dt, s, clear = true, provoked = true))
            assertEquals(s.calm, t.age, 0f)
            assertEquals(0f, t.remaining, 0f)
            assertEquals(Mood.NORMAL, t.mood)
            assertEquals(0, t.serial)
        }
        assertTrue(t.step(.01f, s, clear = true))
        t.assertEntry(Mood.ANGRY, 1)
    }

    @Test fun defenseHelpsButCannotSkipTheFirstSevenSecondsOrCancelTheNextGroup() {
        for (s in styles) {
            val missed = angry(s)
            val blocked = angry(s)
            val perfect = angry(s)
            // Two complete groups, with a clear interval after each.
            repeat(2) {
                repeat(s.flurry) {
                    missed.answer(false, false)
                    blocked.answer(true, false)
                    perfect.answer(true, true)
                }
                for (t in listOf(missed, blocked, perfect)) {
                    assertFalse(s.style, t.step(3.49f, s, true))
                    assertTrue(t.remaining > 0f)
                }
                assertTrue(perfect.remaining < blocked.remaining)
                assertTrue(blocked.remaining < missed.remaining)
            }
            assertTrue(perfect.step(s.fury - perfect.age - .2f, s, true))
            assertTrue(blocked.step(s.fury - blocked.age - .2f, s, true))
            assertFalse(missed.step(s.fury - missed.age - .2f, s, true))
            assertTrue(missed.step(.21f, s, true))
            blocked.assertEntry(Mood.WEAK, 2)
            perfect.assertEntry(Mood.WEAK, 2)
        }
    }

    @Test fun weakGuardsAlternateOncePerBeatAndNeverRestartInsideAGap() {
        for (s in styles) {
            val t = angry(s)
            repeat(s.flurry) { t.answer(true, false) }
            assertTrue(t.step(s.fury, s, true))
            assertTrue(s.style, s.gap >= 2.5f)
            assertNotEquals(s.first, s.second)
            assertEquals(s.first, t.guard())
            assertNull(t.guard())
            t.step(s.hold / 2, s, true)
            assertNull(t.guard())
            t.step((s.hold + s.gap) / 2, s, true)
            assertNull(t.guard())
            t.step(s.gap / 2 + .01f, s, true)
            assertEquals(s.second, t.guard())
            assertEquals(1, t.guardBeat)
            assertNull(t.guard())
            assertTrue(s.style, s.rest - t.age - s.hold >= 2.5f)
            // A partial third guard would eat into the last combination.
            while (t.age + .05f < s.rest) {
                assertFalse(t.step(.05f, s, true))
                assertNull(t.guard())
            }

            // A late first guard poll must also leave the opening unguarded.
            val skipped = angry(s)
            repeat(s.flurry) { skipped.answer(false, false) }
            assertTrue(skipped.step(s.fury, s, true))
            skipped.step(s.hold + s.gap / 2, s, true)
            assertNull(skipped.guard())
            assertEquals(-1, skipped.guardBeat)
        }
    }

    @Test fun contactRespectsTheMinimumCalmTimeButATauntCanProvokeAnEarlyFlurry() {
        val s = Temperament[1]
        val t = CombatTempo()
        repeat(30) { t.contact(power = true) }
        assertFalse(t.step(6.99f, s, true))
        assertTrue(t.remaining > 0f)
        assertTrue(t.step(.02f, s, true))
        t.reset()
        t.assertEntry(Mood.NORMAL, 0)
        assertFalse(t.step(.1f, s, clear = false, provoked = true))
        assertTrue(t.step(.1f, s, clear = true, provoked = true))
        t.assertEntry(Mood.ANGRY, 1)
        assertFalse(t.step(.1f, s, true, provoked = true))
        repeat(s.flurry) { t.answer(true, false) }
        assertFalse(t.step(.1f, s, true, provoked = true))
        assertTrue(t.step(s.fury, s, true, provoked = true))
        t.assertEntry(Mood.WEAK, 2)
        assertFalse(t.step(.1f, s, true, provoked = true))
        assertEquals(Mood.WEAK, t.mood)
    }

    @Test fun aFullFlurryPreservesReactionTimeAndLeavesRoomForACombination() {
        val f = Fight(1, seed = 77)
        f.step(f.bout.intro, idle)
        val style = Temperament[f.foe]
        val initialSerial = f.moodSerial
        assertTrue(f.moodVisible)
        assertEquals(Mood.NORMAL, f.mood)
        f.step(.2f, idle)
        assertEquals(.2f, f.moodAge, .001f)
        val age = f.moodAge
        f.step(1f, Controls(tracked = false))
        assertFalse(f.moodVisible)
        assertEquals(age, f.moodAge, 0f)

        val moods = mutableListOf(f.mood)
        val normal = mutableListOf<Int>()
        val angry = mutableListOf<Int>()
        val guards = mutableListOf<Part?>()
        var gapFrames = 0
        val dt = .02f
        for (frame in 1..3000) {
            val previous = f.mood
            val qte = f.qte
            f.step(dt, f.defendCurrentCue())
            assertEquals(Phase.FIGHT, f.phase)
            assertTrue(f.moodRemaining in 0f..1f)
            assertEquals(style.style, f.moodStyle)
            assertEquals(f.mood.label, f.moodLabel)
            if (qte > dt) {
                assertEquals(previous, f.mood)
                assertEquals(qte - dt, f.qte, .0001f)
            }
            if (previous != f.mood) moods.add(f.mood)
            assertEquals(initialSerial + moods.lastIndex, f.moodSerial)
            if (qte <= 0f && f.qte > 0f) {
                assertTrue(f.window >= f.bout.window - .0001f)
                when (f.mood) {
                    Mood.NORMAL -> normal.add(frame)
                    Mood.ANGRY -> angry.add(frame)
                    Mood.WEAK -> fail("Attack started during weakness")
                }
            }
            if (f.mood == Mood.WEAK) {
                assertEquals(0f, f.qte, 0f)
                assertFalse(f.blocks(requireNotNull(f.moodOpening)))
                if (guards.lastOrNull() != f.guardPart) guards.add(f.guardPart)
                if (guards.size == 2 && f.guardPart == null) gapFrames++
            }
            if (moods.size == 4) break
        }
        assertEquals(listOf(Mood.NORMAL, Mood.ANGRY, Mood.WEAK, Mood.NORMAL), moods)
        assertTrue(normal.size >= 2)
        assertTrue(angry.size >= style.flurry)
        val normalSpacing = (normal.last() - normal.first()).toFloat() / (normal.size - 1)
        val firstGroup = angry.take(style.flurry).zipWithNext { a,b -> b-a }
        assertTrue(firstGroup.all { it < normalSpacing })
        assertEquals(0, f.playerHurtId)
        assertEquals(listOf(style.first, null, style.second), guards.take(3))
        assertTrue(gapFrames * dt >= 2.5f - 2 * dt)
    }

    @Test fun tutorialAndDedicatedPracticeNeverEnterTheCombatCycle() {
        val tutorial = Fight(0, seed = 77).apply { step(bout.intro, idle) }
        val practice = Fight(1, seed = 77, training = true).apply { drill("GUARD") }
        for (f in listOf(tutorial, practice)) {
            val serial = f.moodSerial
            repeat(640) {
                f.step(.02f, idle)
                assertFalse(f.moodVisible)
                assertEquals(0f, f.moodAge, 0f)
                assertEquals(Mood.NORMAL, f.mood)
                assertEquals(serial, f.moodSerial)
            }
        }
        assertEquals(Part.HEAD, practice.guardPart)
    }
}
