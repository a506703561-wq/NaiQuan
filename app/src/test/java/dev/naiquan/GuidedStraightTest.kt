package dev.naiquan

import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class GuidedStraightTest {
    private val chest = PunchTarget(-.27f, 1f, 1f)
    private val left = HandPoint(-.06f, -.27f, .30f)
    private val right = left.copy(x = .06f)

    private fun replay(points: List<HandPoint>, leftHand: Boolean = true,
                       mode: Follow = Follow.SEQUENCE): List<Strike> {
        val detector = MotionDetector()
        return points.flatMap { p ->
            detector.step(.02f, if (leftHand) p else null, if (leftHand) null else p, chest,
                practice = mode, allowSingle = true, reactNow = true).strikes
        }
    }

    @Test fun shortStraightWorksOnEitherCueWithoutTheRestingHand() {
        val follow = FollowUp()
        follow.begin(Follow.SEQUENCE, 5, true, null, setOf(Punch.CROSS), Random(9))
        follow.tick(.35f)
        val detector = MotionDetector()
        repeat(2) {
            val namedLeft = requireNotNull(follow.hand)
            val hand = if (namedLeft) left else right
            val side = if (namedLeft) 1 else 2
            val l = hand.takeIf { namedLeft }
            val r = hand.takeUnless { namedLeft }
            assertTrue(Follow.SEQUENCE.hasInput(l, r, namedLeft))
            assertFalse(Follow.SEQUENCE.hasInput(l, r, !namedLeft))
            assertTrue(Follow.SEQUENCE.returned(l, r, .58f, side, false, namedLeft))
            assertFalse(Follow.SEQUENCE.returned(l, r, .58f, side, false, !namedLeft))
            val hit = listOf(.30f, .34f, .38f, .38f, .31f).flatMap { z ->
                follow.tick(.02f)
                detector.step(.02f, l?.copy(z = z), r?.copy(z = z), chest,
                    practice = Follow.SEQUENCE, allowSingle = true).strikes
            }.single()
            assertEquals(if (namedLeft) Punch.JAB else Punch.CROSS, hit.type)
            assertFalse(follow.accept(hit.copy(left = !namedLeft), emptyList()))
            assertFalse(follow.accept(hit.copy(part = null), emptyList()))
            assertTrue(follow.accept(hit, emptyList()))
        }
        assertEquals(2, follow.hits)
    }

    @Test fun returnRequiresFreshNamedHandAndIgnoresTheOpenOrHiddenOtherHand() {
        val mode = Follow.SEQUENCE
        val palm = left.copy(closed = false, openPalm = true)
        assertTrue(mode.returned(palm, right, .58f, 2, false, false))
        assertTrue(mode.returned(null, right, .58f, 2, false, false))
        assertFalse(mode.returned(palm, right, .58f, 1, false, false))
        assertFalse(mode.returned(palm, right.copy(held = true), .58f, 3, true, false))
        assertFalse(mode.returned(palm, right.copy(reacquired = true), .58f, 3, true, false))
        assertFalse(mode.returned(palm, right.copy(z = .52f), .58f, 3, true, false))
    }

    @Test fun risingDriveKeepsItsLiftAndCountsAsAStraightOnlyInASequence() {
        val points = (0..3).map { i -> left.copy(y = -.39f + .04f * i, z = .20f + .04f * i) }
        val guided = replay(points).single()
        assertEquals(Punch.UPPER, guided.motionType)
        assertTrue(guided.follows(Punch.UPPER))
        assertTrue(guided.follows(Punch.CROSS))
        assertEquals(Part.CHEST, guided.part)
        assertEquals(0f, guided.dx, .001f)
        assertEquals(.12f, guided.dy, .001f)
        assertEquals(.12f, guided.dz, .001f)
        val normal = replay(points, mode = Follow.NONE).single()
        assertEquals(Punch.UPPER, normal.motionType)
        assertFalse(normal.follows(Punch.CROSS))
    }

    @Test fun inwardStraightIsEligibleButARealHookOrVerticalLiftIsNot() {
        val inward = replay((0..5).map { i ->
            right.copy(x = .18f - .0208f * i, z = .20f + .04f * i)
        }, leftHand = false).single()
        assertTrue(inward.follows(Punch.HOOK))
        assertTrue(inward.follows(Punch.CROSS))
        val hook = replay((0..3).map { i -> left.copy(x = -.20f + .04f * i, z = .34f) }).single()
        assertEquals(Punch.HOOK, hook.type)
        assertFalse(hook.follows(Punch.CROSS))
        val lift = replay((0..5).map { i -> left.copy(y = -.42f + .04f * i, z = .38f) }).single()
        assertEquals(Punch.UPPER, lift.type)
        assertFalse(lift.follows(Punch.CROSS))
    }

    @Test fun aLateVerticalTurnCannotBorrowEarlierExtension() {
        val hit = replay(listOf(
            left.copy(y = -.38f, z = .21f), left.copy(y = -.37f, z = .27f),
            left.copy(y = -.35f, z = .31f), left.copy(y = -.27f, z = .32f)
        )).single()
        assertEquals(Punch.UPPER, hit.motionType)
        assertFalse(hit.follows(Punch.CROSS))
    }

    @Test fun anExpiredSequenceCannotCompleteAnEarlierDrive() {
        val detector = MotionDetector()
        for (z in listOf(.20f, .26f, .32f, .39f, .46f)) {
            val input = detector.step(.02f, left.copy(z = z), right, chest,
                practice = Follow.SEQUENCE, finishOnly = z >= .39f)
            assertTrue(input.strikes.isEmpty())
            assertFalse(input.pending)
        }
    }

    @Test fun countdownAndReacquisitionKeepOnlyTheLatestRealStartingPoint() {
        val detector = MotionDetector()
        fun read(z: Float, active: Boolean, repeated: Boolean = false) =
            detector.step(.02f, left.copy(z = z, repeated = repeated), right, chest,
                practice = Follow.SEQUENCE, allowStrike = active).strikes
        for (z in listOf(.20f, .27f, .34f, .41f)) assertTrue(read(z, false).isEmpty())
        assertTrue(read(.43f, true).isEmpty())
        assertTrue(read(.30f, false).isEmpty())
        assertTrue(read(.30f, false, repeated = true).isEmpty())
        assertTrue(read(.34f, true).isEmpty())
        val first = read(.38f, true).single()
        assertEquals(.08f, first.dz, .001f)
        assertEquals(Punch.JAB, first.type)
    }

    @Test fun gazeCanCatchUpBeforeContactOnlyOnTheOriginalRing() {
        val initial = chest.copy(ring = Part.CHEST, index = 0)
        val aimed = initial.copy(lookingAtRing = true)
        fun punch(start: PunchTarget, end: PunchTarget): Strike {
            val detector = MotionDetector()
            return listOf(.20f, .24f, .31f).flatMap { z ->
                detector.step(.02f, left.copy(z = z), null, if (z < .30f) start else end,
                    practice = Follow.RUSH, allowSingle = true).strikes
            }.single()
        }
        assertEquals(0, punch(initial, aimed).ring)
        assertEquals(0, punch(aimed, aimed.copy(index = 1)).ring)
        assertEquals(-1, punch(initial, initial).ring)
        assertEquals(-1, punch(initial, aimed.copy(index = 1)).ring)
        assertEquals(-1, punch(initial, aimed.copy(ring = Part.HEAD)).ring)
    }

    @Test fun completedRushDisplayDiscardsOpenDrivesAndNewAttacks() {
        val detector = MotionDetector()
        val ring = chest.copy(ring = Part.CHEST, index = 0, lookingAtRing = true)
        for ((i, z) in listOf(.20f, .24f, .31f, .22f, .31f, .42f).withIndex()) {
            val input = detector.step(.02f, left.copy(z = z), null, ring,
                practice = Follow.RUSH, allowSingle = true, allowStrike = i < 2)
            assertTrue(input.strikes.isEmpty())
            if (i >= 2) assertFalse(input.pending)
        }
    }
}
