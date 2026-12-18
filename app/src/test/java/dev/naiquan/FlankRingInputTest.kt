package dev.naiquan

import org.junit.Assert.*
import org.junit.Test

class FlankRingInputTest {
    private val torso = PunchTarget(-.27f, 1f, 1f)
    private val fist = HandPoint(-.07f, -.27f, .42f)

    private fun straight(target: PunchTarget, p: HandPoint, mode: Follow = Follow.NONE): Strike {
        val d = MotionDetector()
        return listOf(.22f, .27f, .32f, .37f, .42f, .46f).flatMap { z ->
            d.step(.02f, p.copy(z = z), null, target, practice = mode,
                reactNow = true, allowSingle = true).strikes
        }.single()
    }

    @Test fun eitherFlankAcceptsNearbyChestAndBellyWithoutChangingOrdinaryContact() {
        for (side in listOf(Part.LEFT, Part.RIGHT)) {
            val target = torso.copy(readSide = side)
            val x = if (side == Part.LEFT) -.07f else .07f
            for (body in listOf(Part.CHEST, Part.BELLY)) {
                val point = fist.copy(x = x, y = torso.chestY + body.markerY)
                val hit = straight(target, point)
                assertEquals(body, hit.part)
                assertEquals(side, hit.sideContact)
                assertNull(straight(torso, point).sideContact)
                assertNull(straight(target, point.copy(x = -x)).sideContact)
                assertNull(straight(target, point.copy(x = 0f)).sideContact)
            }
        }
    }

    @Test fun level21ScoresOnlyTheMeasuredFlankEvenWithTwoSimultaneousFists() {
        val sides=mutableSetOf<Part>()
        for(seed in 0..96){
            val f=Fight(21,seed=seed,readRings=true)
            f.step(f.bout.intro,Controls())
            for(frame in 0..500){
                if(f.qte>0f)break
                f.step(.02f,Controls())
            }
            val side=f.readPart ?: continue
            if(!side.isFlank || side in sides)continue
            val target=torso.copy(readSide=side)
            val x=if(side==Part.LEFT)-.07f else .07f
            val correct=straight(target,fist.copy(x=x))
            val wrong=straight(target,fist.copy(x=-x))
            assertEquals(Part.CHEST,correct.part)
            assertEquals(side,correct.sideContact)
            val hp=f.enemyHp
            for(miss in listOf(wrong,correct.copy(sideContact=null),correct.copy(guardAtContact=true))){
                f.step(.04f,Controls(listOf(miss)))
                assertEquals(hp,f.enemyHp,0f)
                assertEquals(0,f.readSuccessId)
                assertEquals(side,f.readPart)
            }
            val pair=wrong.copy(type=Punch.DOUBLE,left=false,partner=correct)
            f.step(.04f,Controls(listOf(pair)))
            assertEquals(1,f.readSuccessId)
            assertEquals(1,f.hits)
            assertEquals(side,f.hitPart)
            assertTrue(f.enemyHp<hp)
            sides.add(side)
            if(sides.size==2)break
        }
        assertEquals(setOf(Part.LEFT,Part.RIGHT),sides)
    }

    @Test fun guardsPlatesDistanceAndNonFlankPromptsForbidAdjacentCredit() {
        val target = torso.copy(readSide = Part.LEFT)
        for (part in listOf(Part.LEFT, Part.CHEST)) {
            assertNull(straight(target.copy(plate = part), fist).sideContact)
            val hit = straight(target.copy(blockedMask = 1 shl part.ordinal), fist)
            assertNull(hit.sideContact)
            assertEquals(part == Part.CHEST, hit.guardAtContact)
        }
        assertNull(straight(target.copy(readSide = Part.HEAD), fist).sideContact)
        assertNull(straight(target, fist.copy(y = -.17f)).sideContact)
        assertNull(straight(target, fist.copy(y = 0f)).sideContact)
        val d = MotionDetector()
        repeat(16) {
            assertTrue(d.step(.02f, fist, null, target, allowSingle = true).strikes.isEmpty())
        }
    }

    @Test fun evidenceFollowsTheMovedBodyAndRequiresAReachableFlank() {
        val skin = Array(Part.entries.size) { i ->
            val part = Part.entries[i]
            HandPoint(part.markerX + .24f, torso.chestY + part.markerY, .60f)
        }
        val target = torso.copy(readSide = Part.LEFT, skin = skin)
        val point = fist.copy(x = .17f)
        assertEquals(Part.LEFT, straight(target, point).sideContact)
        assertNull(straight(target, point.copy(x = .31f)).sideContact)
        skin[Part.LEFT.ordinal] = skin[Part.LEFT.ordinal].copy(z = .92f)
        assertNull(straight(target, point).sideContact)
    }

    @Test fun sweepUsesTheMeasuredCrossingInsteadOfTheMissedEndpoint() {
        val target = torso.copy(readSide = Part.LEFT)
        var side: Part? = null
        val outside = fist.copy(x = -.49f)
        assertNull(target.zone(outside, .58f, false))
        val part = target.contact(fist, outside, .40f, .58f, false, false) { side = it }
        assertEquals(Part.CHEST, part)
        assertEquals(Part.LEFT, side)
        side = null
        target.contact(fist.copy(x = .07f), outside, .40f, .58f, false, false) { side = it }
        assertNull(side)
    }

    @Test fun groundFlankRequiresItsOwnGazeAndAnExposedSameSideContact() {
        val red = torso.copy(ring = Part.LEFT, index = 1, lookingAtRing = true)
        val hit = straight(red, fist, Follow.RUSH)
        assertEquals(Part.LEFT, hit.part)
        assertEquals(1, hit.ring)
        assertNull(hit.sideContact)
        assertEquals(-1, straight(red, fist.copy(x = .07f), Follow.RUSH).ring)
        assertEquals(-1, straight(red.copy(lookingAtRing = false), fist, Follow.RUSH).ring)
        assertEquals(-1, straight(red.copy(plate = Part.CHEST), fist, Follow.RUSH).ring)
        assertEquals(Part.CHEST, red.zone(fist, .58f, false))
        val moving = red.copy(movingSpot = fist.copy(x = -.30f))
        assertNull(moving.zone(fist, .58f, true))
    }

    @Test fun extraGazeAndAirSpaceApplyOnlyToSideMarkers() {
        for (side in listOf(Part.LEFT, Part.RIGHT)) {
            assertTrue(side.redRingAimed(1f, .21f, true, 1f, false))
            assertTrue(side.redRingAimed(2f, .40f, true, 1f, true))
            assertTrue(side.redRingAimed(2f, .48f, false, 1f, true))
            assertFalse(side.redRingAimed(-1f, 0f, false, 1f, false))
            assertFalse(side.redRingAimed(2f, .60f, false, 1f, true))
            val air = torso.copy(ring = side, index = 0, lookingAtRing = true, airborne = true)
            val edge = fist.copy(x = if (side == Part.LEFT) -.44f else .44f)
            assertEquals(side, air.zone(edge, .58f, true))
            assertNull(air.zone(edge.copy(x = -edge.x), .58f, true))
            assertNull(air.zone(edge.copy(z = .15f), .58f, true))
            assertNull(air.copy(lookingAtRing = false).zone(edge, .58f, true))
            assertNull(air.copy(ring = Part.CHEST).zone(edge, .58f, true))
        }
        for (body in listOf(Part.CHEST, Part.BELLY, Part.HEAD)) {
            assertFalse(body.redRingAimed(1f, .21f, true, 1f, false))
            assertFalse(body.redRingAimed(2f, .40f, true, 1f, true))
            assertFalse(body.redRingAimed(2f, .48f, false, 1f, true))
        }
    }

    @Test fun eitherRescueFistCanCoverTheCentreWithoutTheOtherHandInView() {
        val raised = HandPoint(0f, -.055f, .25f)
        for (left in listOf(true, false)) {
            val d = MotionDetector()
            fun pose(p: HandPoint, rescue: Boolean = true) = d.step(.02f,
                p.takeIf { left }, p.takeUnless { left }, torso, allowStrike = false,
                allowSingle = true, eitherGuard = rescue)
            val normal = pose(raised, false)
            assertFalse(normal.leftGuard || normal.rightGuard || normal.cover)
            val saved = pose(raised)
            assertTrue(saved.tracked)
            assertEquals(left, saved.leftGuard)
            assertEquals(!left, saved.rightGuard)
            assertFalse(saved.cover)
            assertTrue(saved.strikes.isEmpty())
            assertTrue(pose(raised.copy(repeated = true)).tracked)
            val held = pose(raised.copy(held = true))
            assertTrue(held.tracked && (held.leftGuard || held.rightGuard))
            repeat(5) { pose(raised.copy(held = true)) }
            assertFalse(pose(raised.copy(held = true)).tracked)
            for (invalid in listOf(raised.copy(closed = false), raised.copy(overKey = true),
                raised.copy(y = -.34f), raised.copy(reacquired = true))) {
                val c = pose(invalid)
                assertFalse(c.leftGuard || c.rightGuard)
            }
        }
    }
}
