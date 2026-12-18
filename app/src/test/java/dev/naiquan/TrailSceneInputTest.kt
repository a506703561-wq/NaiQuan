package dev.naiquan

import com.pico.spatial.core.math.Vector3 as V
import dev.naiquan.TrailSceneInput.Hand
import org.junit.Assert.*
import org.junit.Test

class TrailSceneInputTest {
    private val input = TrailSceneInput()
    private val item = V(0f,-.195f,-.492f)
    private val dish = V(0f,-.28f,-.335f)
    private val merchant = V(0f,-.012f,-.60f)
    private val ctl = V(.08f,-.14f,-.15f)
    private fun pad(target:V, pressed:Boolean, down:Boolean=false, base:V=ctl) =
        Hand(base,true,ray=ControllerRay(base,(target-base).normalize(),pressed,down))
    private fun pinch(p:V, down:Boolean) = Hand(p+V(0f,0f,.06f),false,p to down)
    private fun step(hand:Hand?, other:Hand?=null, head:V=V.ZERO, master:V?=merchant,
                     dt:Float=.02f, room:Int=1, ready:Boolean=true) =
        input.step(dt,room,listOf(item),dish,master,head,hand,other,ready)
    private fun pick(master:V?=merchant) {
        repeat(12) { step(pinch(item,false),master=master) }
        assertEquals(-1,step(pinch(item,true),master=master))
        assertEquals(0,input.heldIndex)
        repeat(8) { step(pinch(item,true),master=master) }
    }

    @Test fun mustWithdrawAndReenterForEachWarningOrDuel() {
        val guard = Hand(merchant+V(0f,0f,.32f),true)
        val strike = Hand(merchant+V(0f,0f,.12f),true)
        repeat(3) {
            repeat(12) { assertEquals(-1,step(guard,guard)) }
            assertEquals(-2,step(strike,strike))
            repeat(20) { assertEquals(-1,step(strike,strike)) }
        }
    }

    @Test fun tapsSlowMotionTrackingJumpsAndRecoveredHandsNeverHit() {
        val guard = Hand(merchant+V(0f,0f,.32f),true)
        repeat(15) { step(guard) }
        repeat(40) { assertEquals(-1,step(Hand(guard.palm+V(0f,0f,-.006f*it),true))) }
        step(guard)
        assertEquals(-1,step(Hand(merchant,false)))
        step(guard)
        step(null)
        assertEquals(-1,step(Hand(merchant,true)))
        step(guard)
        assertEquals(-1,step(Hand(merchant,true),dt=.01f))
        step(guard)
        assertEquals(-1,step(Hand(merchant,true),dt=.3f))
    }

    @Test fun releaseOnDishConfirmsOnceAndNeverThrowsEvenOnQuickTransfer() {
        pick()
        step(pinch((item+dish)*.5f,true))
        assertEquals(0,step(pinch(dish,false)))
        repeat(15) { assertEquals(-1,step(pinch(dish,false))) }
        assertEquals(-1,input.heldIndex)
        assertNull(input.throwVelocity)
    }

    @Test fun controllerRayWristMotionCanPlaceButCannotThrow() {
        repeat(14) { step(pad(item,false)) }
        step(pad(item,true,true))
        assertEquals(0,input.heldIndex)
        repeat(8) { step(pad(dish,true)) }
        assertTrue(input.confirmHover)
        assertNotNull(input.heldRotation)
        assertEquals(0,step(pad(dish,false)))
        repeat(14) { step(pad(item,false)) }
        step(pad(item,true,true))
        repeat(8) { step(pad(item,true)) }
        assertEquals(-1,step(pad(V(.5f,-.1f,-.2f),false)))
    }

    @Test fun heldTriggerCannotGrabThroughKeysOrSlideOffButtons() {
        repeat(14) { step(pad(item,false)) }
        step(pad(item,true,true).copy(panel=.1f))
        repeat(12) { step(pad(item,true)) }
        assertEquals(-1,input.heldIndex)
        step(pad(item,false))
        step(pad(item,true,true),ready=false)
        repeat(12) { step(pad(item,true)) }
        assertEquals(-1,input.heldIndex)
    }

    @Test fun heldItemTurnsWithWristEvenWhenAimDoesNotMove() {
        val rest = pad(item,false)
        repeat(12) { step(rest) }
        val dir = requireNotNull(rest.ray).direction
        val right = V.cross(dir,V.UP).normalize()
        step(pad(item,true,true).copy(roll=V.UP))
        repeat(10) { step(pad(item,true).copy(roll=right)) }
        val up = requireNotNull(input.heldRotation).rotateVector(V.UP)
        assertTrue(V.dot(up,right) > .95f)
        assertEquals(-1,step(rest))
    }

    @Test fun droppedTrackingCannotPlaceOrTriggerAnOffenseOnResume() {
        pick()
        step(pinch(dish,true))
        step(null)
        assertEquals(-1,step(pinch(dish,false)))
        assertEquals(-1,input.heldIndex)
        pick()
        assertEquals(-1,step(pinch(dish,false),room=2))
        assertEquals(-1,input.heldIndex)
        repeat(14) { step(pinch(item,true),room=2) }
        assertEquals(-1,input.heldIndex)
    }

    @Test fun directTheftRequiresCarryingTheItemWithTheBody() {
        pick()
        repeat(14) { i ->
            val shift = V(i*.055f,0f,0f)
            assertEquals(-1,step(pinch(item+shift,true)))
        }
        for (i in 1..13) {
            val result=step(pinch(item+V(.72f,0f,0f),true),head=V(i*.055f,0f,0f))
            assertEquals(if (i==13) -3 else -1,result)
        }
        assertEquals(-1,input.heldIndex)
    }

    @Test fun throwingRequiresFastMeasuredTravelAndUnpaidGoods() {
        pick()
        for (i in 1..4) assertEquals(-1,step(pinch(item+V(i*.052f,0f,0f),true)))
        assertEquals(-4,step(pinch(item+V(.26f,0f,0f),false)))
        assertEquals(0,input.thrownIndex)
        assertTrue(requireNotNull(input.throwVelocity).x > 2f)
        assertEquals(-1,input.heldIndex)
        pick(null)
        for (i in 1..5) assertEquals(-1,step(pinch(item+V(i*.052f,0f,0f),i<5),master=null))
        pick()
        for (i in 1..16) assertEquals(-1,step(pinch(item+V(i*.012f,0f,0f),i<16)))
    }

    @Test fun offFrameControllerReleaseUsesRecentGripMotionButNotAnOldThrow() {
        fun swing() {
            repeat(12) { step(pad(item,false)) }
            step(pad(item,true,true))
            repeat(7) { step(pad(item,true)) }
            for (i in 1..5) {
                val shift = V(i*.05f,0f,0f)
                step(pad(item+shift,true,base=ctl+shift))
            }
        }
        val shift = V(.25f,0f,0f)
        swing()
        assertEquals(-4,step(pad(item+shift,false,base=ctl+shift)))
        swing()
        repeat(6) { step(pad(item+shift,true,base=ctl+shift)) }
        assertEquals(-1,step(pad(item+shift,false,base=ctl+shift)))
    }

    @Test fun trackingCorrectionAndSourceSwitchCannotDecideAnEvent() {
        pick()
        assertEquals(-1,step(pinch(item+V(.9f,0f,0f),false)))
        assertEquals(-1,input.heldIndex)
        pick()
        assertEquals(-1,step(pad(dish,false)))
        assertEquals(-1,input.heldIndex)
    }
}
