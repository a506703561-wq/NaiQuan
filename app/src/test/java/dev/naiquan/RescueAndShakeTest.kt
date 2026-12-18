package dev.naiquan

import org.junit.Assert.*
import org.junit.Test

class RescueAndShakeTest {
    private val idle = Controls()
    private val left = Controls(leftGuard = true)
    private val right = Controls(rightGuard = true)
    private val both = Controls(leftGuard = true, rightGuard = true)
    private val cover = Controls(cover = true)

    private fun ready(level: Int, rings: Boolean, seed: Int = 77) =
        Fight(level, seed = seed, readRings = rings).apply { step(bout.intro, idle) }

    private fun Fight.until(input: Controls = idle, done: Fight.() -> Boolean) {
        repeat(9000) {
            if (done()) return
            step(.02f, input)
        }
        assertTrue("level=$level phase=$phase hp=$hp move=$move qte=$qte", done())
    }

    private fun rescue(level: Int, rings: Boolean) = ready(level, rings).apply {
        until { rescue || resolved }
        assertTrue(rescue)
        assertFalse(domainRescue)
        assertEquals(0f, hp, 0f)
        assertEquals(Guard.EITHER, guard)
        assertNull(readRing)
        assertEquals(if (level == 21) 1.30f else 1.20f, window, .0001f)
        assertEquals(.30f, perfectWindow, 0f)
    }

    @Test fun eitherHandOrTheOriginalDoubleGuardCanSaveExactlyOnce() {
        for (rings in listOf(false, true)) for ((pose, mask) in listOf(left to 1, right to 2, both to 3, cover to 3)) {
            val f = rescue(if (rings) 21 else 13, rings)
            val perfect = pose == right || pose == cover
            // The hand arrives either just inside or just outside the unchanged .30 s window.
            f.step(f.qte - (if (perfect) .30f else .34f), idle)
            f.until(pose) { !rescue }
            assertEquals(mask, f.playerBlockHands)
            assertEquals(perfect, f.lastPerfect)
            assertEquals(if (perfect) 35f else 20f, f.hp, 0f)
            assertTrue(f.rescueCounter)
            assertNull(f.readSuccess)
            assertEquals(0, f.readSuccessId)
            f.until { rescue || resolved }
            assertFalse(f.rescue)
            assertFalse(f.won)
        }
    }

    @Test fun theLatestHandCanParryEvenWithTheOtherHandAlreadyHeld() {
        for ((held, mask) in listOf(left to 2, right to 1)) {
            val f = rescue(13, true)
            f.until(held) { qte <= .18f }
            f.until(both) { !rescue }
            assertTrue(f.lastPerfect)
            assertEquals(mask, f.playerBlockHands)
            assertEquals(35f, f.hp, 0f)
        }
    }

    @Test fun evadingCannotReplaceARescueGuard() {
        val f = rescue(21, false)
        f.until(Controls(duck = true, lean = true)) { !rescue }
        assertTrue(f.resolved)
        assertFalse(f.won)
        assertFalse(f.rescueCounter)
        assertEquals(0f, f.hp, 0f)
    }

    @Test fun onlyClassicWarningsGetTheExtraTenthInTheFinale() {
        for (level in listOf(19, 20, 21)) {
            val f = ready(level, false)
            f.until { qte > 0f }
            assertEquals(if (level == 21) .75f else .65f, f.window, .0001f)
        }
        val seen = mutableSetOf<ReadRing>()
        for (seed in 0..48) {
            val f = ready(21, true, seed)
            f.until { qte > 0f }
            val ring = requireNotNull(f.readRing)
            val seconds = when (ring) {
                ReadRing.EVADE -> .82f
                ReadRing.HIT -> {
                    assertTrue(f.readPart == Part.LEFT || f.readPart == Part.RIGHT)
                    1.25f
                }
            }
            assertEquals(seconds, f.window, .0001f)
            assertEquals(seconds, f.qte, .0001f)
            assertEquals(.30f, f.perfectWindow, 0f)
            seen.add(ring)
            if (seen.size == ReadRing.entries.size) break
        }
        assertEquals(ReadRing.entries.toSet(), seen)
    }

    @Test fun ordinaryAndArmoredFlankWarningsUseTheAnnouncedAction() {
        val sides = setOf(Part.LEFT, Part.RIGHT)
        val seen = mutableSetOf<Part>()
        val armored = mutableSetOf<Int>()
        for (seed in 0..48) {
            val simple = ready(19, true, seed)
            simple.until { qte > 0f }
            assertEquals(ReadRing.HIT, simple.readRing)
            seen.add(requireNotNull(simple.readPart))
            assertEquals(1.25f, simple.window, .0001f)
            for (level in listOf(9, 19)) {
                val f = ready(level, true, seed)
                // Five ordinary contacts prime armor without hitting the plate.
                val parts = if (level == 9) listOf(Part.LEFT, Part.RIGHT, Part.LEFT, Part.RIGHT, Part.LEFT)
                    else listOf(Part.CHEST, Part.BELLY, Part.HEAD, Part.CHEST, Part.BELLY)
                for (part in parts) f.step(.01f, Controls(listOf(Strike(Punch.CROSS, part, true))))
                f.until { qte > 0f }
                if (f.readRing != ReadRing.HIT || f.readPart !in sides || !f.armored) continue
                val target = requireNotNull(f.readPart)
                assertNull(f.answerHand)
                assertFalse(f.answerHeavy)
                assertEquals("红圈 · 打" + target.label, f.armorHint)
                assertEquals(1.25f, f.window, .0001f)
                f.step(.01f, Controls(listOf(Strike(Punch.JAB, target, level == 9))))
                assertEquals(1, f.interrupts)
                assertEquals(ReadRing.HIT, f.readSuccess)
                assertFalse(f.armored)
                armored.add(level)
            }
            if (seen == sides && armored.size == 2) break
        }
        assertEquals(sides, seen)
        assertEquals(setOf(9, 19), armored)
        assertEquals(1.9f, Fight.sideReadWindow(1.9f), 0f)
    }

    @Test fun escapeCountsAlternatingShakesOnceEachInPracticeAndInCombat() {
        val practice = Fight(1, seed = 77, training = true).apply { drill("ESCAPE") }
        val match = ready(13, true).apply { until { stun > 0f } }
        for (f in listOf(practice, match)) {
            val counts = mutableListOf<Int>()
            f.onShakeCount = { counts.add(it) }
            f.step(.02f, Controls(shake = 1, tracked = false))
            f.step(.02f, idle)
            assertTrue(counts.isEmpty())
            for (n in 1..6) {
                val input = Controls(shake = if (n % 2 == 1) -1 else 1)
                f.step(.03f, input)
                f.step(.03f, idle)
                f.step(.03f, input)
                assertEquals((1..n).toList(), counts)
                assertEquals(n, f.shakes)
            }
            assertEquals(0f, f.stun, 0f)
            f.step(.02f, Controls(shake = -1))
            assertEquals((1..6).toList(), counts)
            if (f === practice) {
                f.drill("ESCAPE")
                f.step(.02f, Controls(shake = 1))
                assertEquals((1..6).toList() + 1, counts)
            }
        }
    }
}
