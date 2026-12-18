package dev.naiquan

import org.junit.Assert.*
import org.junit.Test

class MotionDetectorTest {
    private val det = MotionDetector()
    private val target = PunchTarget(-.27f, 1f, 1f)
    private val left = HandPoint(-.11f, -.27f, .21f)
    private val right = HandPoint(.11f, -.27f, .31f)
    private fun read(l: HandPoint? = left, r: HandPoint? = right) = det.step(.02f, l, r, target)

    @Test fun exclusiveChargeAndCancel() {
        repeat(31) { read() }
        assertEquals(1f, det.leftCharge, .001f)
        repeat(10) { read(r = right.copy(z = .2f)) }
        assertEquals(0f, det.rightCharge, .001f)
        read(left.copy(closed = false, openPalm = true), right.copy(z = .2f))
        assertEquals(0f, det.leftCharge, .001f)
        assertTrue(det.rightCharge > 0f)
        repeat(30) { read(r = right.copy(z = .2f)) }
        val cover = read(left.copy(x = -.07f, y = -.08f), right.copy(x = .07f, y = -.08f, z = .20f))
        assertTrue(cover.cover && cover.strikes.isEmpty())
        assertEquals(0f, det.leftCharge, .001f)
        assertEquals(1f, det.rightCharge, .001f)
    }

    @Test fun heavyNeedsTravelAndVelocityAndDoesNotRetrigger() {
        read()
        val punches = (1..8).flatMap { read(left.copy(z = .21f + it * .05f)).strikes }
        assertEquals(1, punches.size)
        assertTrue(punches.single().heavy)
        assertEquals(Punch.JAB, punches.single().type)
        assertTrue(read(left.copy(z = .55f)).strikes.isEmpty())
    }

    @Test fun finishUsesShortChargeAndNeverBorrowsOldCharge() {
        repeat(35) { read() }
        fun finish(z:Float) = det.step(.02f, left.copy(z=z), right, target, Phase.FINISH)
        assertTrue(finish(.21f).strikes.isEmpty())
        assertTrue(det.leftCharge < .1f)
        repeat(16) { finish(.21f) }
        val punch = (1..6).flatMap { finish(.21f + it * .04f).strikes }.single()
        assertEquals(Punch.CHARGE, punch.type)
    }

    @Test fun barragePreservesStartingRingOnLastTick() {
        val head = HandPoint(-.06f, 0f, .21f)
        val ring = target.copy(ring=Part.HEAD, index=2, lookingAtRing=true)
        det.step(.02f, head, null, ring, Phase.BARRAGE)
        assertTrue(det.step(.02f, head.copy(z=.25f), null, ring, Phase.BARRAGE).pending)
        val c = det.step(.02f, head.copy(z=.31f), null, target, Phase.BARRAGE)
        assertEquals(2, c.strikes.single().ring)
        assertFalse(c.pending)
        assertTrue(det.step(.02f, head.copy(z=.31f), null, target, Phase.BARRAGE, fresh=false).strikes.isEmpty())
    }

    @Test fun noGazeAndWrongZoneNeverScore() {
        for (look in listOf(true,false)) {
            det.clear()
            val ring = target.copy(ring = if (look) Part.HEAD else Part.CHEST, index=0, lookingAtRing=look)
            det.step(.02f, left, right, ring, Phase.BARRAGE)
            val c = det.step(.02f, left.copy(z=.3f), right, ring, Phase.BARRAGE)
            assertEquals(-1, c.strikes.single().ring)
        }
    }

    @Test fun trackingLossPreventsPhantomStrikeAndCharge() {
        repeat(31) { read() }
        assertFalse(read(null, right).tracked)
        assertTrue(read(left.copy(z=.48f)).strikes.isEmpty())
        assertEquals(0f, det.leftCharge, .001f)
    }

    @Test fun mouthGuardAndTauntAreExclusive() {
        val c = read(left.copy(x=-.21f,y=-.06f),right.copy(x=.21f,y=-.06f))
        assertTrue(c.leftGuard && c.rightGuard && !c.cover)
        val taunt=(1..15).map { read(left.copy(x=-.21f,y=.13f),right.copy(x=.21f,y=.13f)) }.last()
        assertTrue(taunt.taunt)
        assertFalse(taunt.cover || taunt.leftGuard || taunt.rightGuard)
        assertEquals(0f, det.leftCharge, .001f)
        assertEquals(0f, det.rightCharge, .001f)
    }

    @Test fun bothHugSidesArePlayableWithoutRedirectingACentreHit() {
        val zones = listOf(Part.LEFT,Part.RIGHT,Part.BELLY,Part.HEAD,Part.CHEST)
        for(part in zones) {
            det.clear()
            val strikes = (0..6).flatMap {
                val p = HandPoint(part.markerX, target.chestY + part.markerY, .20f + it * .04f)
                read(p).strikes
            }
            assertEquals(part, strikes.single().part)
        }
    }

    @Test fun quadrupedMarkersAndHitsFollowTheWideRig() {
        val wide = target.copy(form = 4, size = .82f)
        for (part in Part.entries) {
            val hand = HandPoint(part.xFor(4) * wide.size, wide.chestY + part.yFor(4) * wide.size, .49f)
            assertEquals(part, wide.zone(hand, .58f, false))
            assertEquals(part, wide.copy(ring = part, index = 1, lookingAtRing = true).zone(hand, .58f, true))
            for (form in 1..12) if (form != 4) {
                assertEquals(part.markerX, part.xFor(form), .0001f)
                assertEquals(part.markerY, part.yFor(form), .0001f)
                assertEquals(part.markerZ, part.zFor(form), .0001f)
            }
        }
        val farLeft = HandPoint(-.425f, wide.chestY - .15f, .49f)
        assertEquals(Part.LEFT, target.copy(form = 4).zone(farLeft, .58f, false))
        assertNull(target.zone(farLeft, .58f, false))
        assertEquals(.46f, Part.HEAD.zFor(4), .0001f)
        assertEquals(.512f, Part.BELLY.zFor(4), .0001f)
    }

    @Test fun frozenFramesDoNotProduceMotionOrExtendCharge() {
        repeat(5) { read() }
        val charge = det.leftCharge
        repeat(4) {
            val c = det.step(.02f, left, right, target, fresh = false)
            assertTrue(c.strikes.isEmpty())
            assertEquals(charge, det.leftCharge, .001f)
        }
        repeat(3) { det.step(.02f, left, right, target, fresh = false) }
        assertEquals(0f, det.leftCharge, .001f)
    }

    @Test fun classifyArcsAndDualFists() {
        fun arc(x:Float, y:Float):List<Strike> {
            det.clear()
            return (0..5).flatMap { i ->
                read(HandPoint(-.04f + x*(4-i), -.27f + y*(4-i), .34f + .02f*i)).strikes
            }
        }
        assertEquals(Punch.HOOK, arc(-.045f,0f).single().type)
        assertEquals(Punch.UPPER, arc(0f,-.045f).single().type)
        assertTrue(arc(0f,.045f).isEmpty())
        det.clear()
        val pair = (0..6).flatMap { i ->
            val z=.20f + .04f*i
            read(left.copy(z=z), right.copy(z=z)).strikes
        }
        assertEquals(Punch.DOUBLE, pair.single().type)
    }

    @Test fun shakesProduceOneEdgePerAlternationOnlyWhileStunned() {
        val shakes = mutableListOf<Int>()
        // Establish a neutral measured pose before the first opposed movement.
        val initial = det.step(.02f, left.copy(y=-.3f), right.copy(y=-.3f), target, stun=true)
        assertEquals(0, initial.shake)
        assertTrue(initial.strikes.isEmpty())
        for (i in 1..6) {
            val y = if (i % 2 == 0) -.09f else .09f
            repeat(4) {
                val c = det.step(.02f,left.copy(y=-.3f+y),right.copy(y=-.3f-y),target,stun=true)
                if (c.shake != 0) shakes += c.shake
                assertTrue(c.strikes.isEmpty())
            }
        }
        assertEquals(listOf(-1,1,-1,1,-1,1), shakes)
        assertTrue(read().strikes.isEmpty())
    }
}
