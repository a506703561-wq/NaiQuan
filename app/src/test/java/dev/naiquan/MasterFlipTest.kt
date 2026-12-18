package dev.naiquan

import com.pico.spatial.core.math.Vector3 as V
import org.junit.Assert.*
import org.junit.Test

class MasterFlipTest {
    private fun duel():Fight {
        val node=TrailNode(2,1,TrailKind.ELITE,5,137)
        val ticket=TrailMatch(node,TrailBuild(emptySet()),74,0,rank=0,master=true)
        return Fight(5,trail=ticket)
    }

    @Test fun shopWindupReplacesOnlyTheMerchantIntroAndFreezesTheClockUntilLanding(){
        val ordinary=Fight(5)
        ordinary.acceptMasterChallenge()
        assertEquals(Phase.INTRO,ordinary.phase)
        assertFalse(ordinary.masterEntering)
        val f=duel()
        f.acceptMasterChallenge()
        assertEquals(Phase.FIGHT,f.phase)
        assertTrue(f.masterEntering)
        repeat(30){f.step(.02f,Controls(tracked=false))}
        assertEquals(MasterFlip.LANDING,f.resumeLeft,0f)
        repeat(25){f.step(.02f,Controls())}
        val remaining=f.resumeLeft
        f.acceptMasterChallenge()
        assertEquals(remaining,f.resumeLeft,0f)
        assertTrue(f.masterEntering)
        repeat(3){f.step(.02f,Controls())}
        assertFalse(f.masterEntering)
        assertFalse(f.resuming)
        assertEquals(f.bout.duration,f.time,0f)
        assertEquals(74f,f.hp,0f)
        repeat(8){f.step(.02f,Controls())}
        assertTrue(f.time<f.bout.duration)
        f.resumeInput()
        assertFalse(f.masterEntering)
        assertTrue(f.resuming)
    }

    @Test fun counterAndLooseGoodsFlyAwayFromTheFaceAfterTheSlam(){
        assertEquals(0f,MasterFlip.toss(.51f),0f)
        assertEquals(1f,MasterFlip.toss(1f),0f)
        assertEquals(0f,V.distance(MasterFlip.pivot,MasterFlip.counter(0f)),.0001f)
        assertTrue(MasterFlip.counter(.2f).y>MasterFlip.pivot.y)
        for(i in 1..100){
            val t=i*.01f
            val p=MasterFlip.counter(t)
            assertTrue(p.x>0f && p.z<MasterFlip.pivot.z)
            assertTrue(MasterFlip.debris(t,-.18f,2).z<0f)
        }
        for(floor in listOf(-.97f,-1.54f,-2.65f)){
            val hit=MasterFlip.impact(floor)
            assertTrue(hit in .44f..1f)
            assertEquals(floor,MasterFlip.counter(hit).y-.29f,.0001f)
        }
    }

    @Test fun turningAwayFromTheMerchantDoesNotSendTheLeapThroughTheCamera(){
        val head=V(2f,1.6f,3f)
        val from=head+V(0f,-.745f,.80f)
        val feet=head+V(0f,-1.32f,-1.15f)
        assertEquals(0f,V.distance(from,MasterFlip.leap(from,feet,head,0f)),.0001f)
        assertEquals(0f,V.distance(feet,MasterFlip.leap(from,feet,head,1f)),.0001f)
        for(i in 0..100){
            val p=MasterFlip.leap(from,feet,head,i*.01f)-head
            assertTrue(V(p.x,0f,p.z).length()>.79f)
        }
    }
}
