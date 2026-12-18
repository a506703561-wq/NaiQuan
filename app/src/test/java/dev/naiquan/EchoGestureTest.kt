package dev.naiquan

import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3 as V
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.*
import org.junit.Test

class EchoGestureTest {
    private fun turn(yaw:Float,pitch:Float,roll:Float) =
        Quat(0f,sin(yaw*.5f),0f,cos(yaw*.5f)) *
            Quat(sin(pitch*.5f),0f,0f,cos(pitch*.5f)) *
            Quat(0f,0f,sin(roll*.5f),cos(roll*.5f))

    @Test fun oneRaisedIndexStaysClearOfTheSmileDuringTheLine() {
        val s=BossSurge(TrailBoss.ECHO)
        val actor=FrogActing()
        assertFalse(SurgePose.pointing(null))
        assertFalse(SurgePose.pointing(s))
        s.step(.46f,Controls())
        repeat(36) {
            actor.cast.sample(actor,s)
            val hand=actor.cast.left
            val orient=turn(actor.yaw,actor.pitch,actor.roll)
            val rotation=turn(hand.yaw,hand.pitch,hand.bank)
            assertTrue(SurgePose.pointing(s))
            assertTrue(orient.rotateVector(rotation.rotateVector(V.UP)).y>.986f)
            val tip=hand.wrist+rotation.rotateVector(SurgePose.ECHO_TIP)
            val lip=V(0f,1.329f,.282f)
            assertTrue(orient.rotateVector(lip-tip).x>.22f)
            assertTrue(tip.y>1.10f && tip.z>.4f)
            assertTrue(actor.jaw in .10f.. .23f && actor.crook>.20f)
            assertTrue(actor.cast.right.wrist.y<hand.wrist.y-.2f)
            s.step(1f/30f,Controls())
        }
        for(kind in listOf(TrailBoss.RIFT,TrailBoss.ORBIT)){
            val other=BossSurge(kind)
            other.step(.85f,Controls())
            assertFalse(SurgePose.pointing(other))
        }
    }

    @Test fun raisedIndexTurnsForwardAndOtherHandStaysBackThroughoutTheClash() {
        val s=BossSurge(TrailBoss.ECHO)
        val actor=FrogActing()
        val ally=CompanionCast()
        fun sample(){
            actor.cast.sample(actor,s)
            ally.sample(s)
        }
        s.step(1.54f,Controls());sample()
        val raised=ally.wrist(-1f,true)
        assertTrue(raised.y>.20f && ally.wrist(1f,false).y>.25f)
        s.step(2.32f-s.age,Controls());sample()
        assertTrue(SurgePose.pointing(s))
        val l=actor.cast.left.wrist
        val r=actor.cast.right.wrist
        val joined=ally.wrist(-1f,true)
        assertTrue((r-l).length()>.8f && joined.z>raised.z+.25f)
        s.step(EchoTiming.FIRE-s.age,Controls());sample()
        val sent=ally.wrist(-1f,true)
        assertTrue(actor.cast.left.wrist.z>l.z+.16f && actor.cast.right.wrist.z<r.z)
        assertTrue(sent.z>joined.z+.2f)
        repeat(s.beats){
            sample()
            val h=actor.cast.left
            val q=turn(actor.yaw,actor.pitch,actor.roll)*turn(h.yaw,h.pitch,h.bank)
            val axis=q.rotateVector(V.UP)
            assertTrue(SurgePose.pointing(s))
            assertTrue(axis.z>.84f && axis.x<-.32f && axis.y<0f)
            assertTrue(actor.cast.right.wrist.z<0f && actor.cast.right.wrist.y<h.wrist.y-.3f)
            s.step(.25f,Controls(listOf(Strike(Punch.JAB,Part.CHEST,it%2==0))))
        }
        s.step(.22f,Controls());sample()
        assertTrue(s.passed)
        assertTrue(actor.startle>.9f && actor.z<-.12f && actor.cast.left.wrist.z<.49f)
        assertTrue(ally.wrist(-1f,true).z<sent.z-.18f)
        s.step(.8f,Controls());sample()
        assertTrue(s.done)
        assertFalse(SurgePose.pointing(s))
        assertEquals(0f,actor.weight,.001f)
        assertEquals(0f,ally.weight,.001f)
    }
}
