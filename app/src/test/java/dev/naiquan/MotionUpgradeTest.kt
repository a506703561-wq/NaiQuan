package dev.naiquan

import org.junit.Assert.*
import org.junit.Test

class MotionUpgradeTest {
    private val detector = MotionDetector()
    private val chest = PunchTarget(-.27f, 1f, 1f)
    private val left = HandPoint(-.07f, -.27f, .30f)
    private val right = HandPoint(.10f, -.27f, .31f)
    private val far = chest.copy(distance = 1.36f)
    private fun at(z: Float, aim: PunchTarget = chest) =
        detector.step(.02f, left.copy(z = z), right, aim)

    @Test fun acceleratingFromForwardGuardMeasuresTheStrokeOnceAndKeepsItsFirstContact() {
        listOf(.30f, .318f, .34f, .37f, .414f).forEach { assertTrue(at(it).strikes.isEmpty()) }
        assertTrue(detector.touching)
        val shifted = chest.copy(chestY = -.54f)
        val punches = listOf(.46f, .52f, .59f, .6f, .59f, .50f).flatMap { at(it, shifted).strikes }
        val punch = punches.single()
        assertEquals(Part.CHEST, punch.part)
        assertTrue(punch.heavy)
        assertTrue(punch.travel >= .16f)
        assertFalse(detector.touching)
    }

    @Test fun smallFastTapAndSlowLongStrokeRemainLight() {
        val tap = listOf(.31f, .37f, .43f, .43f, .41f).flatMap { at(it).strikes }.single()
        assertFalse(tap.heavy)
        detector.clear()
        val push = (0..20).flatMap { at(.21f + it * .018f).strikes }.single()
        assertFalse(push.heavy)
        assertTrue(push.travel > .20f)
    }

    @Test fun aShortWithdrawalRearmsTheJabButExtendedWristJitterDoesNot() {
        val punches = listOf(.32f, .365f, .411f, .35f, .394f, .445f, .441f)
            .flatMap { at(it).strikes }
        assertEquals(listOf(Punch.JAB, Punch.JAB), punches.map { it.type })
        assertTrue(punches.all { it.left && it.part == Part.CHEST && !it.heavy })
        repeat(12) { i ->
            assertTrue(at(if (i % 2 == 0) .458f else .429f).strikes.isEmpty())
        }
    }

    @Test fun fastRetractionDoesNotBoostASlowPunchOrChangeTheGuardedPart() {
        val shield = chest.copy(blockedMask = 1 shl Part.CHEST.ordinal)
        for (n in 0..10) assertTrue(at(.22f + n * .02f, shield).strikes.isEmpty())
        assertEquals(Part.CHEST, detector.touchPart)
        val final = at(.31f, chest.copy(blockedMask = 0)).strikes.single()
        assertTrue(final.guardAtContact == true)
        assertFalse(final.heavy)
        assertEquals(1f, final.speed, .001f)
    }

    @Test fun repeatedFramesAndOcclusionCannotCompletePendingContact() {
        at(.30f)
        at(.36f)
        at(.42f)
        assertTrue(detector.touching)
        repeat(3) { assertTrue(detector.step(.02f, left, right, chest, fresh = false).strikes.isEmpty()) }
        assertFalse(detector.step(.02f, null, right, chest).tracked)
        assertFalse(detector.touching)
        assertTrue(at(.58f).strikes.isEmpty())
    }

    @Test fun qteAtDeadlineDoesNotWaitForExtraSamples() {
        at(.30f)
        at(.36f)
        val input = detector.step(.02f, left.copy(z = .42f), right, chest, reactNow = true)
        assertEquals(1, input.strikes.size)
        assertFalse(detector.touching)
        assertTrue(at(.48f).strikes.isEmpty())
    }

    private fun sample(fit: PunchFit, left: Boolean, speed: Float, stroke: Float) =
        fit.sample(Strike(if (left) Punch.JAB else Punch.CROSS, Part.CHEST, left,
            speed = speed, travel = stroke * .58f), .58f)

    @Test fun trialBuildsIndependentProfilesUsingEightValidExamples() {
        val fit = detector.fit
        fit.begin()
        assertEquals("换左手", sample(fit, false, 1f, .35f))
        assertEquals(0, fit.trialStep)
        repeat(2) { sample(fit, true, 1f, .26f) }
        repeat(2) { sample(fit, false, 1.4f, .32f) }
        assertTrue(fit.trialHeavy)
        repeat(2) { sample(fit, true, 2f, .44f) }
        repeat(2) { sample(fit, false, 2.4f, .52f) }
        assertTrue(fit.trained && fit.trialComplete)
        assertFalse(fit.trialActive || fit.fallback)
        assertEquals(1.5f, fit.gate(true).speed, .001f)
        assertEquals(.35f, fit.gate(true).stroke, .001f)
        assertEquals(1.90f, fit.gate(false).speed, .001f)
        assertEquals(.42f, fit.gate(false).stroke, .001f)
        fit.begin()
        sample(fit, true, 2f, .36f)
        fit.skip()
        assertTrue(fit.trialComplete && !fit.trialActive)
        assertEquals(1.5f, fit.gate(true).speed, .001f)
        fit.load()
        assertFalse(fit.trained)
        assertEquals(PowerGate(), fit.gate(false))
    }

    @Test fun unseparableTrialFallsBackToOtherHandOrDefaults() {
        val fit = detector.fit
        fit.begin()
        repeat(8) { sample(fit, fit.trialLeft, 1.45f, .28f) }
        assertFalse(fit.trained)
        assertTrue(fit.fallback && fit.trialComplete)
        fit.begin()
        repeat(6) { sample(fit, fit.trialLeft, 1.15f, .30f) }
        repeat(2) { sample(fit, false, 2.15f, .45f) }
        assertTrue(fit.trained && fit.fallback)
        assertEquals(1.65f, fit.gate(true).speed, .001f)
        assertEquals(fit.gate(true), fit.gate(false))
    }

    @Test fun trialWorksFromTrackedSamplesAllTheWayToANaturalHeavy() {
        val fit = detector.fit
        fit.begin()
        repeat(8) { n ->
            detector.clear()
            val useLeft = fit.trialLeft
            val heavy = fit.trialHeavy
            for (frame in 0..10) {
                val z = if (heavy) .20f + frame * .042f else .31f + frame * .021f
                detector.step(.02f, if (useLeft) left.copy(z = z) else left,
                    if (useLeft) right else right.copy(z = z), chest)
            }
            assertEquals(n + 1, fit.trialStep)
        }
        assertTrue(fit.trained && fit.trialComplete)
        assertFalse(fit.fallback)
        detector.clear()
        val strong = (0..10).flatMap { at(.20f + it * .042f).strikes }.single()
        assertTrue(strong.heavy)
    }

    @Test fun adaptationUsesCompleteBatchesAndStaysInsidePersonalBounds() {
        val fit = detector.fit
        repeat(24) { fit.observe(true, 4.5f, .18f) }
        repeat(11) { fit.observe(true, 4.5f, .8f) }
        assertEquals(PowerGate(), fit.gate(true))
        fit.observe(true, 4.5f, .8f)
        assertEquals(1.45f * 1.05f, fit.gate(true).speed, .0001f)
        repeat(96) { fit.observe(true, 4.5f, .8f) }
        assertEquals(1.45f * 1.15f, fit.gate(true).speed, .0001f)
        assertTrue(fit.gate(true).stroke <= .28f * 1.15f)
        assertEquals(PowerGate(), fit.gate(false))
    }

    private val retreat = far.copy(dashGap = .28f)
    private val stroke = listOf(.20f, .24f, .28f, .32f, .36f, .40f, .44f, .48f, .52f, .46f, .35f, .26f)
    private fun pursuit(l: HandPoint, r: HandPoint = right, target: PunchTarget = retreat,
                        allowed: Boolean = true) =
        detector.step(.02f, l, r, target, allowDash = allowed, adapt = false)

    @Test fun eitherClosedFistCanFollowARealRetreatWithoutAPalmGesture() {
        for (useLeft in listOf(true, false)) {
            detector.clear()
            val hit = stroke.flatMap { z ->
                if (useLeft) pursuit(left.copy(z = z)).strikes
                else pursuit(left, right.copy(x = .07f, z = z)).strikes
            }.single()
            assertTrue(hit.dash)
            assertEquals(useLeft, hit.left)
            assertEquals(if (useLeft) Punch.JAB else Punch.CROSS, hit.type)
            assertEquals(Part.CHEST, hit.part)
        }
        assertNull(far.zone(left, .58f, false))
        assertEquals(Part.CHEST, far.zone(left, .58f, false, dash = true))
        assertNull(far.copy(distance = 1.9f).zone(left, .58f, false, dash = true))
    }

    @Test fun aChargedStraightKeepsItsPowerAndSimultaneousFistsOnlyChaseOnce() {
        repeat(35) { pursuit(left.copy(z = .20f)) }
        assertEquals(1f, detector.leftCharge, .001f)
        val charged = stroke.flatMap { pursuit(left.copy(z = it)).strikes }.single()
        assertTrue(charged.dash && charged.heavy)
        assertEquals(Punch.CHARGE, charged.type)
        assertEquals(Punch.JAB, charged.motionType)
        detector.clear()
        val both = stroke.flatMap { z ->
            pursuit(left.copy(z = z), right.copy(x = .07f, z = z)).strikes
        }.single()
        assertTrue(both.dash)
        assertEquals(Part.CHEST, both.part)
    }

    @Test fun aBluffLeavesTheGuardAvailableAndDistanceAloneDoesNotEnablePursuit() {
        val guard = left.copy(x = -.15f, y = -.08f, z = .22f)
        assertTrue(pursuit(guard, target = far, allowed = false).leftGuard)
        for ((target, allowed) in listOf(far to false, far to true, retreat to false)) {
            detector.clear()
            val punches = stroke.flatMap { pursuit(left.copy(z = it), right, target, allowed).strikes }
            assertTrue(punches.isNotEmpty())
            assertTrue(punches.all { !it.dash && it.part == null })
        }
    }

    @Test fun closingAnOpenHandOrReacquiringTrackingCannotReplaceAnActualStroke() {
        val open = left.copy(closed = false, openPalm = true)
        repeat(12) { assertTrue(pursuit(open.copy(z = .34f)).strikes.isEmpty()) }
        assertTrue(pursuit(open.copy(z = .23f)).strikes.isEmpty())
        repeat(4) { assertTrue(pursuit(left.copy(z = .43f)).strikes.isEmpty()) }
        assertFalse(detector.step(.02f, null, right, retreat, allowDash = true).tracked)
        repeat(4) { assertTrue(pursuit(left.copy(z = .52f)).strikes.isEmpty()) }
        assertTrue(pursuit(left.copy(z = .36f)).strikes.isEmpty())
        assertTrue(stroke.flatMap { pursuit(left.copy(z = it)).strikes }.single().dash)
    }

    @Test fun projectedRetreatAdjustsDepthWithoutCorrectingBadAim() {
        for (depth in listOf(.49f, 1.36f)) for (offset in listOf(0f, .60f)) {
            detector.clear()
            val skin = Array(Part.entries.size) { i ->
                val p = Part.entries[i]
                HandPoint(p.markerX + offset, chest.chestY + p.markerY, depth)
            }
            val target = retreat.copy(skin = skin)
            val punch = stroke.flatMap { pursuit(left.copy(z = it), target = target).strikes }.single()
            assertEquals(offset == 0f, punch.dash)
            assertEquals(if (offset == 0f) Part.CHEST else null, punch.part)
        }
    }

    @Test fun flurryKeepsTheCircleAtLaunchWhenTheOtherHandLeavesView() {
        val marked = chest.copy(ring = Part.CHEST, index = 0, lookingAtRing = true)
        fun rush(z: Float, target: PunchTarget, hand: HandPoint? = right) =
            detector.step(.02f, left.copy(z = z), hand, target, practice = Follow.RUSH,
                allowSingle = Follow.RUSH.eitherHand)
        assertFalse(detector.step(.02f, null, null, marked, practice = Follow.RUSH, allowSingle = true).tracked)
        rush(.2f, marked)
        assertTrue(rush(.24f, marked).pending)
        val score = rush(.31f, marked.copy(ring = Part.HEAD, index = 1), null)
        assertEquals(0, score.strikes.single().ring)
        assertTrue(score.tracked)
        assertFalse(score.pending)
    }

    @Test fun movingSpotKeepsTheReleasePointWithoutRequiringEyeTracking() {
        val spot = chest.copy(ring = Part.CHEST, movingSpot = left)
        fun practice(z: Float, target: PunchTarget) =
            detector.step(.02f, left.copy(z = z), right, target, practice = Follow.TARGET)
        repeat(31) { practice(.21f, spot) }
        assertEquals(1f, detector.leftCharge, .001f)
        practice(.26f, spot)
        val moved = spot.copy(ring = Part.HEAD, movingSpot = left.copy(y = .08f))
        val hit = listOf(.31f, .36f, .42f, .47f).flatMap { practice(it, moved).strikes }.single()
        assertEquals(Punch.CHARGE, hit.type)
        assertEquals(Part.CHEST, hit.part)
        assertEquals(-1, hit.ring)
        assertTrue(hit.targetHit)
        detector.clear()
        val short = listOf(.23f,.29f,.35f,.42f).flatMap { practice(it, spot).strikes }.single()
        assertFalse(short.targetHit)
        detector.clear()
        repeat(31) { practice(.21f, moved) }
        // A sweep can still enter the target after crossing the depth plane.
        // Resolve the miss only when this hand starts to retract.
        val outbound = listOf(.26f,.31f,.36f,.42f).map { practice(it, moved) }
        assertTrue(outbound.all { it.strikes.isEmpty() })
        val wrong = practice(.36f, moved).strikes.single()
        assertEquals(Punch.CHARGE, wrong.type)
        assertNull(wrong.part)
        assertFalse(wrong.targetHit)
        assertTrue(practice(.28f, moved).strikes.isEmpty())
    }

    @Test fun sequenceRequiresTheActualPunchAndNeverMergesSides() {
        fun qte(z: Float) = detector.step(.02f, left.copy(z = z), right.copy(z = z),
            chest, practice = Follow.SEQUENCE)
        repeat(31) { qte(.21f) }
        assertEquals(0f, detector.leftCharge, .001f)
        val actions = listOf(.27f,.33f,.39f,.45f).flatMap { qte(it).strikes }
        assertEquals(listOf(Punch.JAB, Punch.CROSS), actions.map { it.type })
    }

    @Test fun finalPursuitSampleCanCompleteOnlyAPunchAlreadyLaunched() {
        val original = chest.copy(ring = Part.CHEST, movingSpot = left)
        fun hit(l: Float, r: Float = .32f, expired: Boolean = false) =
            detector.step(.02f, left.copy(z = l), right.copy(z = r), original,
                practice = Follow.TARGET, finishOnly = expired)
        repeat(31) { hit(.22f) }
        assertTrue(hit(.28f).pending)
        val result = listOf(.33f, .38f, .43f).flatMap { hit(it, it + .05f, true).strikes }
        assertTrue(result.single().targetHit)
        assertFalse(hit(.48f, .54f, true).pending)
    }

    @Test fun renderedTargetsFollowSurfaceAndRange() {
        val shape = Array(Part.entries.size) {
            val part = Part.entries[it]
            HandPoint(part.markerX + .05f, part.markerY + chest.chestY, .55f)
        }
        shape[Part.HEAD.ordinal] = HandPoint(-.27f, .045f, .66f)
        val target = chest.copy(skin = shape)
        val hand = HandPoint(-.29f, .045f, .49f)
        assertEquals(Part.HEAD, target.zone(hand, .58f, false))
        assertNull(chest.zone(hand, .58f, false))
        assertFalse(target.inDashRange(.58f))
        assertTrue(far.inDashRange(.58f))
    }

    @Test fun virtualGapOnlyChangesDepthDuringTheRetreat() {
        for (reach in listOf(.36f, .58f, .82f)) {
            // The glove remains in front of the rendered chest, whose X/Y
            // coordinates and guard state are independent of the retreat.
            val shape = Array(Part.entries.size) { i ->
                val part = Part.entries[i]
                HandPoint(.07f + part.markerX, -.27f + part.markerY, reach - .03f)
            }
            val near = chest.copy(skin = shape, blockedMask = 1 shl Part.CHEST.ordinal)
            val hand = HandPoint(.07f, -.27f, reach * .82f)
            assertEquals(Part.CHEST, near.zone(hand, reach, false))
            assertFalse(near.inDashRange(reach))
            val retreat = near.copy(dashGap = .26f)
            assertTrue(retreat.inDashRange(reach))
            assertEquals(Part.CHEST, retreat.zone(hand, reach, false))
            assertEquals(Part.CHEST, retreat.zone(hand, reach, false, dash = true))
            assertTrue(retreat.guarded(Part.CHEST) == true)
            assertNull(retreat.zone(hand.copy(x = -.59f), reach, false, dash = true))
            assertEquals(Part.CHEST, retreat.copy(dashGap = 0f).zone(hand, reach, false))
            val distant = retreat.copy(skin = Array(shape.size){i -> shape[i].copy(z = reach + .85f)})
            assertNull(distant.zone(hand, reach, false))
            assertEquals(Part.CHEST, distant.zone(hand, reach, false, dash = true))
            assertNull(distant.copy(dashGap = 0f).zone(hand, reach, false, dash = true))
        }
    }
}
