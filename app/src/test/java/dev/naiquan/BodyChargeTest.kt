package dev.naiquan

import org.junit.Assert.*
import org.junit.Test

/** Head-relative metres. The free hand is open unless the replay calls for two fists. */
class BodyChargeTest {
    private val detector = MotionDetector()
    private val chest = PunchTarget(-.27f, 1f, 1f)
    private val left = HandPoint(-.08f, -.27f, .28f)
    private val right = HandPoint(.08f, -.27f, .28f)
    private val open = right.copy(closed = false, openPalm = true)
    private fun frame(l: HandPoint, r: HandPoint = open) = detector.step(.02f, l, r, chest)

    @Test fun chargesNearHeadChestRibsAndLowBellyAcrossReaches() {
        for ((reach, rest) in listOf(
            .39f to left.copy(y = -.24f, z = .11f),
            .42f to left.copy(y = -.42f, z = .16f),
            .58f to left.copy(y = .04f, z = .28f),
            .58f to left,
            .58f to HandPoint(-.25f, -.31f, .12f),
            .58f to HandPoint(-.10f, -.54f, .19f),
            .82f to left.copy(y = -.54f, z = .23f)
        )) {
            detector.clear()
            val target = chest.copy(distance = reach + .34f)
            fun read(p: HandPoint) = detector.step(.02f, p, open, target, reach = reach)
            repeat(29) { assertTrue(read(rest).strikes.isEmpty()) }
            assertTrue(detector.leftCharge < .999f)
            read(rest)
            assertEquals("rest=$rest", 1f, detector.leftCharge, .001f)
            val punches = (1..12).flatMap {
                read(rest.copy(z = (rest.z + it * .05f).coerceAtMost(reach))).strikes
            }
            val hit = punches.single()
            assertEquals(Punch.CHARGE, hit.type)
            assertTrue(hit.left && hit.heavy && hit.part != null)
        }
    }

    @Test fun eyeHeightScalesTheWaistWhileTheHeadRadiusStaysFixed() {
        val low = left.copy(y = -.67f, z = .12f)
        val temple = left.copy(y = .04f, z = .28f)
        fun charge(p: HandPoint, eye: Float): Float {
            detector.clear()
            repeat(30) { detector.step(.02f, p, open, chest, eyeHeight = eye) }
            return detector.leftCharge
        }
        assertEquals(0f, charge(low, 1.15f), .001f)
        assertEquals(1f, charge(low, 1.55f), .001f)
        assertEquals(1f, charge(temple, 1.15f), .001f)
    }

    @Test fun pelvisMovesTheLowerTorsoGraduallyAndStaleJointsFallBack() {
        val hand = HandPoint(-.40f, -.53f, .10f)
        val hip = HandPoint(-.20f, -.69f, -.06f, closed = false, openPalm = false)
        fun read(p: HandPoint?) = detector.step(.02f, hand, open, chest, pelvis = p)
        repeat(30) { read(null) }
        read(hip)
        assertEquals(0f, detector.leftCharge, .001f)
        repeat(50) { assertTrue(read(hip).strikes.isEmpty()) }
        assertEquals(1f, detector.leftCharge, .001f)
        read(null)
        assertEquals(1f, detector.leftCharge, .001f)
        repeat(50) { read(hip.copy(held = true)) }
        assertEquals(0f, detector.leftCharge, .001f)
    }

    @Test fun smallThreeAxisJitterDoesNotRestartChargeOrFireTheFist() {
        repeat(60) { i ->
            val s = if (i % 2 == 0) 1f else -1f
            val p = left.copy(x = left.x + .007f * s, y = left.y - .006f * s, z = left.z + .009f * s)
            assertTrue(frame(p).strikes.isEmpty())
            if (i >= 29) assertEquals(1f, detector.leftCharge, .001f)
        }
        val hit = listOf(.36f, .40f, .45f, .51f, .56f).flatMap { frame(left.copy(z = it)).strikes }.single()
        assertEquals(Punch.CHARGE, hit.type)
    }

    @Test fun rightHandCanAlsoChargeAcrossChestRibsAndBellyButNotAtFullExtension() {
        val released = left.copy(closed = false, openPalm = true)
        for (rest in listOf(right, HandPoint(.25f, -.31f, .12f), HandPoint(.10f, -.54f, .19f))) {
            detector.clear()
            repeat(30) { assertTrue(frame(released, rest).strikes.isEmpty()) }
            assertEquals(1f, detector.rightCharge, .001f)
            assertEquals(0f, detector.leftCharge, .001f)
        }
        detector.clear()
        repeat(40) { assertTrue(frame(released, right.copy(z = .54f)).strikes.isEmpty()) }
        assertEquals(0f, detector.rightCharge, .001f)
    }

    @Test fun movingWithinTheBodyPocketDoesNotRequireStillness() {
        repeat(45) { i ->
            val step = kotlin.math.abs(i % 12 - 6)
            val p = left.copy(y = -.27f - step * .02f, z = .15f + step * .016f)
            assertTrue(frame(p).strikes.isEmpty())
            if (i >= 29) assertEquals(1f, detector.leftCharge, .001f)
        }
    }

    @Test fun passingBrieflyThroughThePocketAndHoldingAnExtendedArmCannotCharge() {
        repeat(4) {
            for (z in listOf(.54f, .44f, .34f, .24f, .14f, .24f, .34f, .44f, .54f)) {
                assertFalse(frame(left.copy(z = z)).strikes.any { it.type == Punch.CHARGE })
                assertTrue(detector.leftCharge < .3f)
            }
        }
        repeat(40) { assertTrue(frame(left.copy(z = .54f)).strikes.isEmpty()) }
        assertEquals(0f, detector.leftCharge, .001f)
    }

    @Test fun onlyTheCurrentOwnerCanUseTheHeadBoundaryTolerance() {
        val inside = left.copy(y = .04f, z = .28f)
        val edge = inside.copy(z = .30f)
        repeat(31) { frame(edge) }
        assertEquals(0f, detector.leftCharge, .001f)
        frame(inside)
        repeat(30) { assertTrue(frame(edge).strikes.isEmpty()) }
        assertEquals(1f, detector.leftCharge, .001f)
        frame(edge.copy(z = .35f))
        assertEquals(0f, detector.leftCharge, .001f)
    }

    @Test fun firstFistKeepsOwnershipUntilOpenedEvenIfOtherTucksCloser() {
        repeat(10) { frame(left) }
        val tucked = right.copy(z = .12f)
        repeat(30) { frame(left, tucked) }
        assertEquals(1f, detector.leftCharge, .001f)
        assertEquals(0f, detector.rightCharge, .001f)
        val released = left.copy(closed = false, openPalm = true)
        repeat(30) { frame(released, tucked) }
        assertEquals(0f, detector.leftCharge, .001f)
        assertEquals(1f, detector.rightCharge, .001f)
        val hits = (1..8).flatMap { frame(released, tucked.copy(z = .12f + it * .05f)).strikes }
        assertEquals(Punch.CHARGE, hits.single().type)
        assertFalse(hits.single().left)
    }

    @Test fun chargingContinuesIntoCoverAndAForwardStrikeReleasesItOnce() {
        val guardL = left.copy(y = -.08f, z = .20f)
        val guardR = right.copy(y = -.08f, z = .20f)
        repeat(10) { frame(left) }
        repeat(35) {
            val c = frame(guardL, guardR)
            assertTrue(c.cover && c.strikes.isEmpty())
            if (it >= 19) assertEquals(1f, detector.leftCharge, .001f)
            assertEquals(0f, detector.rightCharge, .001f)
        }
        val hit = listOf(.22f, .26f, .30f, .34f, .38f, .42f, .46f, .50f).flatMap { z ->
            frame(guardL.copy(z = z), guardR).strikes
        }.single()
        assertEquals(Punch.CHARGE, hit.type)
        assertTrue(hit.left && hit.heavy && hit.travel >= .20f)
        assertEquals(Part.HEAD, hit.part)
    }

    @Test fun disablingChargeKeepsCoverAndNaturalHeavyPunches() {
        val guardL = left.copy(y = -.08f, z = .20f)
        val guardR = right.copy(y = -.08f, z = .20f)
        fun disabled(z: Float) = detector.step(.02f, guardL.copy(z = z), guardR, chest,
            allowCharge = false)
        repeat(35) { assertTrue(disabled(.20f).cover) }
        assertEquals(0f, detector.leftCharge, .001f)
        assertEquals(0f, detector.rightCharge, .001f)
        val hit = (1..6).flatMap { disabled(.20f + it * .05f).strikes }.single()
        assertEquals(Punch.JAB, hit.type)
        assertTrue(hit.left && hit.heavy)
    }

    @Test fun shortOcclusionFreezesOnlyTheHiddenHandWhileTheOtherCanHit() {
        val rest = left.copy(z = .16f)
        repeat(14) { frame(rest, right) }
        val before = detector.leftCharge
        assertTrue(before > 0f)
        val hits = listOf(.36f, .42f, .49f).flatMap { z ->
            val c = frame(rest.copy(held = true), right.copy(z = z))
            assertTrue(c.tracked)
            assertEquals(before, detector.leftCharge, .001f)
            c.strikes
        }
        assertEquals(Punch.CROSS, hits.single().type)
        assertEquals(Part.CHEST, hits.single().part)
        assertTrue(frame(rest, right.copy(z = .40f)).strikes.isEmpty())
        assertEquals(before + .02f / .6f, detector.leftCharge, .001f)
    }
}
