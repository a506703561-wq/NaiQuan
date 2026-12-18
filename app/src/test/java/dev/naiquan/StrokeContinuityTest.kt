package dev.naiquan

import com.pico.spatial.core.math.Vector3
import org.junit.Assert.*
import org.junit.Test

/** Synthetic headset-relative measurements. The device logs contain event timing but no raw poses. */
class StrokeContinuityTest {
    private val target = PunchTarget(-.27f, 1f, 1f)
    private val left = HandPoint(-.06f, -.27f, .32f)
    private val right = left.copy(x = .06f)
    private val open = right.copy(closed = false, openPalm = true)

    @Test fun denseCallbacksCanRepeatAPoseBetweenMeasuredDriveSteps() {
        val detector = MotionDetector()
        val hits = mutableListOf<Strike>()
        fun read(z: Float) {
            hits += detector.step(.006f, left.copy(z = z), open, target, allowCharge = false).strikes
        }
        for (n in 0..11) {
            read(.30f + n * .018f)
            read(.30f + n * .018f)
        }
        read(.41f)
        val hit = hits.single()
        assertEquals(Part.CHEST, hit.part)
        assertTrue(hit.heavy)
        assertTrue(hit.travel >= .162f)
    }

    @Test fun compactAlternatingPunchesKeepTheFirstDirectionAndNeverBecomeDouble() {
        val d = MotionDetector()
        val sides = List(8) { it % 2 == 0 }
        val hits = mutableListOf<Strike>()
        val home = .34f
        for ((i, side) in sides.withIndex()) {
            val peak = if (i == 0) .406f else .397f
            for (z in listOf(home, .371f, peak, .362f, home)) {
                val l = left.copy(z = if (side) z else home)
                val r = right.copy(z = if (side) home else z)
                hits += d.step(.012f, l, r, target, reactNow = true).strikes
            }
        }
        assertEquals(sides, hits.map { it.left })
        assertTrue(hits.all { it.part == Part.CHEST && it.type != Punch.DOUBLE })
        assertTrue(hits.drop(2).all { it.type == Punch.RAPID })
    }

    @Test fun shortPullNeedsAFreshDriveBeyondThePeakAndWobbleCannotRepeat() {
        fun hits(depths: List<Float>): List<Strike> {
            val d = MotionDetector()
            return depths.flatMap { z ->
                d.step(.012f, left.copy(z = z), open, target, reactNow = true).strikes
            }
        }
        val first = listOf(.32f, .37f, .42f)
        val rebounds = first + List(20) { if (it % 2 == 0) .39f else .42f }
        assertEquals(1, hits(rebounds).size)
        assertEquals(2, hits(first + listOf(.39f, .42f, .45f)).size)
    }

    @Test fun aFlatInwardHookAndItsFollowThroughAreOneContactOnEitherSide() {
        for (fromLeft in listOf(true, false)) {
            val d = MotionDetector()
            val hits = (0..10).flatMap { i ->
                val x = (-.25f + .042f * i) * if (fromLeft) 1f else -1f
                val p = HandPoint(x, -.27f, .34f - i * .001f)
                d.step(.015f, if (fromLeft) p else open, if (fromLeft) open else p,
                    target, reactNow = true).strikes
            }
            assertEquals(Punch.HOOK, hits.single().motionType)
            assertEquals(fromLeft, hits.single().left)
        }
    }

    @Test fun aLoadedHandKeepsItsOwnPowerAcrossAShortTurnAndVerticalLift() {
        val d = MotionDetector()
        val rest = HandPoint(-.04f, -.46f, .26f)
        repeat(30) { d.step(.02f, rest, open, target) }
        assertEquals(1f, d.leftCharge, .001f)
        val hits = mutableListOf<Strike>()
        fun move(y: Float, z: Float) {
            hits += d.step(.011f, rest.copy(y = y, z = z), right, target).strikes
        }
        move(-.46f, .30f)
        move(-.46f, .34f)
        move(-.46f, .37f)
        repeat(5) {
            move(-.46f, .37f)
            assertEquals(0f, d.rightCharge, .001f)
        }
        move(-.42f, .369f)
        move(-.38f, .37f)
        move(-.34f, .371f)
        move(-.30f, .372f)
        val hit = hits.single()
        assertEquals(Punch.CHARGE, hit.type)
        assertEquals(Punch.UPPER, hit.motionType)
        assertTrue(hit.left && hit.heavy && hit.follows(Punch.UPPER))
    }

    @Test fun aMeasuredSingleHandStrokeCanBridgeOneHeldPoseWithoutBorrowingAJump() {
        fun replay(next: Float): List<Strike> {
            val d = MotionDetector()
            fun read(p: HandPoint) = d.step(.012f, p, null, target, allowSingle = true, reactNow = true)
            read(left)
            read(left.copy(z = .36f))
            read(left.copy(z = .38f))
            val paused = read(left.copy(z = .38f, held = true))
            assertTrue(paused.strikes.isEmpty())
            return read(left.copy(z = next)).strikes
        }
        assertEquals(Punch.JAB, replay(.42f).single().motionType)
        assertTrue(replay(.61f).isEmpty())
        assertTrue(replay(.31f).isEmpty())
    }

    @Test fun aDiagonalBellyStrikeUsesBothMeasuredAxesButRetractionAddsNoPower() {
        val d = MotionDetector()
        fun read(t: Float) = d.step(.02f, HandPoint(-.04f, -.37f - t * .12f, .235f + t * .123f),
            open, target, allowCharge = false).strikes
        val heavy = (0..5).flatMap { read(it / 5f) } + read(.5f)
        assertEquals(Punch.JAB, heavy.single().motionType)
        assertEquals(Part.BELLY, heavy.single().part)
        assertTrue(heavy.single().heavy)
        d.clear()
        val tap = (0..4).flatMap { read(it / 5f) } + read(.35f)
        assertFalse(tap.single().heavy)
    }

    @Test fun shieldLiftAndThreeAxisJitterStayDefensive() {
        val d = MotionDetector()
        for (i in 0..8) {
            val p = HandPoint(-.20f, -.323f + i * .03f, .325f)
            assertTrue(d.step(.015f, p, open, target).strikes.isEmpty())
        }
        d.clear()
        repeat(50) { i ->
            val sign = if (i % 2 == 0) 1f else -1f
            val p = left.copy(x = -.08f + .012f * sign, y = -.27f + .01f * sign, z = .39f + .014f * sign)
            assertTrue(d.step(.006f, p, open, target).strikes.isEmpty())
        }
    }

    @Test fun returningFromAnUppercutIsRecoveryButANewLiftCanScore() {
        val d = MotionDetector()
        fun stroke(positions: List<Float>) = positions.flatMap { y ->
            d.step(.016f, HandPoint(-.04f, y, .42f), open, target, reactNow = true).strikes
        }
        val outward = (0..8).map { -.45f + it * .045f }
        assertEquals(Punch.UPPER, stroke(outward).single().type)
        assertTrue(stroke(outward.asReversed().drop(1)).isEmpty())
        assertEquals(Punch.UPPER, stroke(outward.drop(1)).single().type)
    }

    @Test fun downwardSwingsCannotStrikeOrSupplyAnAlternateEvenWhenCharged() {
        for (advance in listOf(0f, .008f, .020f)) {
            val d = MotionDetector()
            val start = HandPoint(-.05f, -.08f, .25f)
            repeat(32) { d.step(.02f, start, open, target) }
            assertEquals(1f, d.leftCharge, .001f)
            repeat(10) { i ->
                val p = start.copy(y = start.y - i * .045f, z = start.z + i * advance)
                assertTrue(d.step(.02f, p, open, target).strikes.isEmpty())
            }
            d.clear()
            repeat(10) { i ->
                val p = start.copy(y = start.y - i * .045f, z = .41f + i * advance)
                assertTrue(d.step(.02f, p, open, target, allowCharge = false).strikes.isEmpty())
            }
        }
        assertNull(alternateArc(Punch.CROSS, .02f, -.14f, .16f, .58f))
    }

    @Test fun measuredLowStraightsAndHooksRetainTheirChargedPath() {
        for (hook in listOf(false, true)) {
            val d = MotionDetector()
            val start = if (hook) HandPoint(-.19f, -.36f, .27f) else HandPoint(-.04f, -.37f, .235f)
            repeat(32) { d.step(.02f, start, open, target) }
            val hits = (1..5).flatMap { i ->
                val p = if (hook) HandPoint(start.x + .05f * i, start.y - .026f * i, start.z + .016f * i)
                    else start.copy(y = start.y - .024f * i, z = start.z + .0246f * i)
                d.step(.02f, p, open, target).strikes
            }
            assertEquals(Punch.CHARGE, hits.single().type)
            assertEquals(if (hook) Punch.HOOK else Punch.JAB, hits.single().motionType)
            assertEquals(Part.BELLY, hits.single().part)
        }
    }

    @Test fun anUppercutCanFlowIntoAHookOnTheSameOrOppositeHand() {
        for (sameHand in listOf(false, true)) {
            val d = MotionDetector()
            val rest = if (sameHand) open else HandPoint(.21f, -.08f, .42f)
            fun read(l: HandPoint, r: HandPoint = rest) =
                d.step(.016f, l, r, target, reactNow = true).strikes
            val rise = (0..8).flatMap { read(HandPoint(-.04f, -.44f + it * .045f, .42f)) }
            assertEquals(Punch.UPPER, rise.single().motionType)
            if (sameHand) repeat(4) {
                assertTrue(read(HandPoint(-.04f - .0425f * (it + 1), -.08f, .42f)).isEmpty())
            }
            val hook = (1..5).flatMap { i ->
                val x = .21f - i * .04f
                if (sameHand) read(HandPoint(-x, -.08f, .42f))
                else read(HandPoint(-.04f, -.08f - .04f * i, .42f), rest.copy(x = x))
            }
            assertEquals(Punch.HOOK, hook.single().motionType)
            assertEquals(sameHand, hook.single().left)
        }
    }

    @Test fun compactHooksOnBothSidesNeedARealReturnBeforeTheNextSwing() {
        for (fromLeft in listOf(true, false)) {
            val d = MotionDetector()
            fun side(x: Float): List<Strike> {
                val p = HandPoint(if (fromLeft) -x else x, -.27f, .295f)
                return d.step(.015f, if (fromLeft) p else open, if (fromLeft) open else p,
                    target, reactNow = true).strikes
            }
            val first = listOf(.18f, .16f, .14f, .12f, .10f).flatMap(::side).single()
            assertEquals(Punch.HOOK, first.type)
            assertEquals(fromLeft, first.left)
            repeat(10) { assertTrue(side(if (it % 2 == 0) .115f else .10f).isEmpty()) }
            assertTrue(listOf(.125f, .15f, .175f).flatMap(::side).isEmpty())
            val second = listOf(.15f, .125f, .10f).flatMap(::side).single()
            assertEquals(Punch.HOOK, second.type)
            assertEquals(fromLeft, second.left)
        }
    }

    @Test fun forwardThenInwardIsAHookButTheSameSmallContinuousDriftStaysStraight() {
        for (fromLeft in listOf(true, false)) {
            fun replay(turns: Boolean, fixedWorldX: Boolean = false): Strike {
                val d = MotionDetector()
                val depths = listOf(.206f, .25f, .30f, .35f, .375f, .40f)
                val edges = listOf(.21f, .206f, .20f, .194f, .163f, .126f)
                val sign = if (fromLeft) -1f else 1f
                return depths.indices.flatMap { i ->
                    val z = depths[i]
                    val x = sign * (if (turns) edges[i] else .21f - .40f * (z - depths.first()))
                    val p = HandPoint(x, -.27f, z, worldForward = Vector3(0f, 0f, -1f),
                        worldPosition = Vector3(if (fixedWorldX) .21f * sign else x, 1.2f, -z))
                    d.step(.015f, if (fromLeft) p else open, if (fromLeft) open else p,
                        target, reactNow = true).strikes
                }.single()
            }
            assertEquals(Punch.HOOK, replay(true).motionType)
            val straight = if (fromLeft) Punch.JAB else Punch.CROSS
            for (hit in listOf(replay(false), replay(true, true))) {
                assertEquals(straight, hit.motionType)
                assertFalse(hit.follows(Punch.HOOK))
            }
        }
    }

    @Test fun pursuitCooldownIsSharedByBothHandsAndSurvivesATrackingGap() {
        val d = MotionDetector()
        val retreat = target.copy(distance = 1.30f, dashGap = .26f)
        fun read(l: HandPoint?, r: HandPoint?) =
            d.step(.012f, l, r, retreat, allowDash = true, reactNow = true)
        fun punch(useLeft: Boolean, offTarget: Boolean = false) =
            listOf(.22f, .27f, .32f, .37f, .42f, .35f, .22f).flatMap { z ->
                val l = left.copy(x = if (offTarget) -.50f else left.x, z = if (useLeft) z else .22f)
                val r = right.copy(z = if (useLeft) .22f else z)
                read(l, r).strikes
            }.single()
        val miss = punch(true, offTarget = true)
        assertFalse(miss.dash)
        assertNull(miss.part)
        val chased = punch(false)
        assertTrue(chased.dash && chased.heavy)
        assertEquals(Punch.CROSS, chased.motionType)
        assertFalse(read(null, null).tracked)
        val tooSoon = punch(true)
        assertFalse(tooSoon.dash)
        assertNull(tooSoon.part)
        repeat(14) { read(left.copy(z = .22f), right.copy(z = .22f)) }
        assertTrue(punch(true).dash)
    }
}
