package dev.naiquan

import org.junit.Assert.*
import org.junit.Test

class AwakenedReturnTest {
    private val idle = Controls()
    private val cover = Controls(cover = true)

    private fun Fight.until(input: Controls = idle, done: Fight.() -> Boolean) {
        repeat(400) {
            if (done()) return
            step(.02f, input)
        }
        fail("move=$move phase=$phase follow=$follow flight=$flight pressure=$breakValue")
    }

    private fun Fight.heavy(part: Part) =
        step(.06f, Controls(listOf(Strike(Punch.CHARGE, part, answerHand ?: true, heavy = true))))

    private fun Fight.completeRush() {
        assertEquals(Follow.RUSH, follow)
        until { followReady }
        repeat(6) { step(.15f, Controls(listOf(Strike(Punch.JAB, ring, it % 2 == 0, ring = ringIndex)))) }
        until { flight > 0f }
        assertTrue(followWon)
        assertEquals(0f, breakValue, 0f)
    }

    // Pick real wall outcomes without overriding the return or the announced cue.
    private fun landing(rope: Boolean, rings: Boolean = false) = (0..63).firstNotNullOf { seed ->
        val f = Fight(22, seed = seed, readRings = rings)
        f.acceptAwakening()
        for (part in listOf(Part.CHEST, Part.HEAD, Part.LEFT, Part.RIGHT)) f.heavy(part)
        f.completeRush()
        if (f.willRebound != rope) return@firstNotNullOf null
        f.until { flight == 0f }
        f
    }

    @Test fun freeReturnBanksPressureThroughImitationUntilAnActualAttack() {
        val f = landing(rope = false)
        assertTrue(f.bracedReturn)
        assertEquals(Part.BELLY, f.guardPart)
        assertNull(f.weak)
        val hp = f.enemyHp
        f.heavy(Part.BELLY)
        assertTrue(f.hitBlocked)
        assertEquals(hp - 18f * .3f * .70f, f.enemyHp, .001f)
        assertEquals(24f, f.breakValue, 0f)
        f.until { transforming }
        repeat(3) { f.heavy(Part.CHEST) }
        assertTrue(f.bracedReturn)
        assertFalse(f.hitBlocked)
        assertEquals(99f, f.breakValue, 0f)
        assertEquals(1, f.launches)
        assertEquals(0f, f.flight, 0f)
        assertEquals(Follow.NONE, f.follow)
        f.until { qte > 0f }
        assertFalse(f.bracedReturn)
        assertNull(f.guardPart)
        f.heavy(requireNotNull(f.opening))
        assertEquals(1, f.interrupts)
        assertEquals(Follow.RUSH, f.follow)
    }

    @Test fun ropeReplyStillAllowsAPerfectBlockAndALaunchingCounter() {
        val f = landing(rope = true)
        assertTrue(f.ropeAttack)
        assertFalse(f.bracedReturn)
        f.until { qte <= .16f }
        f.until(cover) { counter > 0f }
        assertTrue(f.lastPerfect)
        f.heavy(requireNotNull(f.opening))
        assertTrue(f.hitCritical)
        assertTrue(f.flight > 0f)
        assertEquals(2, f.launches)
    }

    @Test fun ropeReplyAcceptsTheAnnouncedRingWithoutGuarding() {
        val f = landing(rope = true, rings = true)
        assertTrue(f.ropeAttack)
        assertFalse(f.bracedReturn)
        val cue = requireNotNull(f.readRing)
        val hp = f.hp
        val successes = f.readSuccessId
        when (cue) {
            ReadRing.HIT -> f.step(.01f, Controls(listOf(Strike(Punch.JAB, requireNotNull(f.readPart), true))))
            ReadRing.EVADE -> {
                assertNotEquals(Dodge.NONE, f.dodge)
                f.until(Controls(duck = f.dodge == Dodge.DUCK, lean = f.dodge == Dodge.LEAN)) { qte == 0f }
            }
        }
        assertEquals(cue, f.readSuccess)
        assertEquals(successes + 1, f.readSuccessId)
        assertEquals(hp, f.hp, 0f)
        assertEquals(0, f.playerBlockId)
    }

    @Test fun weakReturnLeavesTheBellyExposedWithoutAnotherLaunch() {
        val f = Fight(22, seed = 77)
        f.acceptAwakening()
        for (frame in 1..4000) {
            if (f.mood == Mood.WEAK) break
            f.step(.02f, if (f.qte in .001f.. .16f) cover else idle)
        }
        assertEquals(Mood.WEAK, f.mood)
        repeat(4) { if (f.follow == Follow.NONE) f.heavy(Part.BELLY) }
        f.completeRush()
        assertFalse(f.willRebound)
        f.until { flight == 0f }
        assertEquals(Part.BELLY, f.weak)
        f.heavy(Part.BELLY)
        assertTrue(f.hitCritical)
        assertTrue(f.breakValue > 0f)
        assertEquals(0f, f.flight, 0f)
    }
}
