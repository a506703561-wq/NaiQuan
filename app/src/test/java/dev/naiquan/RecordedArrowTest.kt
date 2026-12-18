package dev.naiquan

import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class RecordedArrowTest {
    // Quantised first-contact displacements from two controller bouts.
    // The logs contain no frame-by-frame pose stream, so exercise scoring
    // separately from the generated motion paths in the detector tests.
    private fun contact(p: Punch, x: Int, y: Int, z: Int, speed: Int) =
        Strike(p, Part.CHEST, p == Punch.JAB, heavy = true, speed = speed / 100f,
            travel = z / 100f, dx = x / 100f, dy = y / 100f, dz = z / 100f)

    @Test fun fastControllerDiagonalsFollowTheNamedArrowButDoNotRewriteOrdinaryHits() {
        val lift = listOf(contact(Punch.JAB, 1, 9, 44, 800), contact(Punch.JAB, 7, 12, 45, 1007))
        val hook = listOf(contact(Punch.CROSS, -12, 15, 34, 678).copy(alternate = Punch.UPPER),
            contact(Punch.CROSS, -7, 15, 41, 777), contact(Punch.UPPER, -9, 28, 44, 637))
        for (s in lift + hook) {
            val arc = if (s.left) Punch.UPPER else Punch.HOOK
            assertTrue(s.matchesArrow(arc))
            assertFalse(s.follows(arc))
            assertFalse(s.copy(part = null).matchesArrow(arc))
            assertFalse(s.copy(measuredInward = 0f, measuredLift = 0f).matchesArrow(arc))
        }
        val early = contact(Punch.JAB, 9, 4, 35, 895)
        assertFalse(early.matchesArrow(Punch.UPPER))
        assertTrue(early.copy(measuredLift = .077f).matchesArrow(Punch.UPPER))
        assertFalse(contact(Punch.CROSS, 12, 0, 35, 800).matchesArrow(Punch.HOOK))
        assertFalse(contact(Punch.JAB, 0, 0, 35, 800).matchesArrow(Punch.UPPER))
        assertFalse(contact(Punch.JAB, 0, 12, 35, 50).matchesArrow(Punch.UPPER))
    }

    @Test fun eitherHookSideNeedsInwardTravelAndARealContact() {
        for (left in listOf(true, false)) {
            val type = if (left) Punch.JAB else Punch.CROSS
            val inward = if (left) 9 else -9
            val hit = contact(type, inward, 8, 35, 520)
            assertTrue(hit.matchesArrow(Punch.HOOK))
            assertFalse(contact(type, -inward, 8, 35, 520).matchesArrow(Punch.HOOK))
            assertFalse(hit.copy(dash = true).matchesArrow(Punch.HOOK))
        }
    }

    @Test fun onlyAValidNewArrowExtendsTheArcTimer() {
        for (kind in listOf(Punch.HOOK, Punch.UPPER)) {
            val seq = FollowUp()
            seq.begin(Follow.SEQUENCE, 7, false, null, setOf(kind), Random(7))
            seq.tick(.35f)
            seq.tick(2.5f)
            val hit = Strike(kind, Part.CHEST, requireNotNull(seq.hand))
            assertTrue(seq.accept(hit, emptyList()))
            assertEquals(2.3f, seq.left, .001f)
            seq.tick(2.06f)
            assertFalse(seq.accept(hit, emptyList()))
            assertEquals(.24f, seq.left, .001f)
            assertTrue(seq.accept(hit.copy(left = !hit.left), emptyList()))
        }
    }

    @Test fun fullExtensionCanEstablishANewArcOriginButNeverCountsByItself() {
        val p = HandPoint(-.26f, -.31f, .54f, reacquired = true)
        fun permits(pose: HandPoint?, move: Punch, sides: Int = 1) =
            Follow.SEQUENCE.returned(pose, null, .58f, sides, false, true, move)
        for (move in listOf(Punch.HOOK, Punch.UPPER)) {
            assertTrue(permits(p, move))
            assertFalse(permits(p.copy(overKey = true), move))
            assertFalse(permits(p.copy(held = true), move))
            assertFalse(permits(p.copy(repeated = true), move))
            assertFalse(permits(p.copy(closed = false), move))
            assertFalse(permits(p, move, 2))
            assertFalse(permits(null, move))
        }
        assertFalse(permits(p, Punch.CROSS))
        assertFalse(Follow.RUSH.returned(p, null, .58f, 1, false, true, Punch.HOOK))
    }

    @Test fun recoveryRequiresActualTravelAndTheHitAnimationMatchesTheArrow() {
        for (kind in listOf(Punch.HOOK, Punch.UPPER)) {
            val f = Fight(7, seed = 14, training = true)
            f.taught = setOf(kind)
            f.drill("SEQUENCE")
            f.step(.35f, Controls())
            assertEquals(kind, f.nextPunch)
            val hand = requireNotNull(f.nextLeft)
            val hit = if (hand) contact(Punch.JAB, 9, 10, 34, 650)
                else contact(Punch.CROSS, -9, 10, 34, 650)
            f.step(.02f, Controls(tracked = false))
            f.step(.02f, Controls(listOf(hit)))
            assertEquals(0, f.followHits)
            f.step(.02f, Controls(tracked = false))
            f.step(.02f, Controls(listOf(hit), freshArcContact = true))
            assertEquals(1, f.followHits)
            assertEquals(kind, f.hitMotion)
            assertEquals(10, f.score)
            assertEquals(hit.left, f.punchLeft)
        }
    }
}
