package dev.naiquan

import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3 as V
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class SurgeRetreatTest {
    private val turn=Quat(0f,0f,0f,1f)
    private val eye=V(0f,1.6f,0f)
    private val chest=V(0f,1.04f,-1.1f)
    private val idle=Controls()

    @Test fun staggeredFootPlantsPrecedeTheVoiceAndTheArenaSwap(){
        for(kind in TrailBoss.entries){
            val s=BossSurge(kind,withRetreat=true)
            val a=FrogActing()
            val art=SurgeArt({_,_,_,_,_->fail("early stage")},{_,_,_,_->fail("early particles")})
            val score=SurgeScore { _,_,_,_-> fail("early sound") }
            var shift=SurgePose.stageShift(s,turn,1f)
            assertEquals(0f,shift.length(),.0001f)
            assertEquals(0f,SurgeRetreat.recover(s),0f)
            var rear=0f
            var front=0f
            for(frame in 1..85){
                s.step(.01f,idle)
                assertTrue(s.retreating)
                assertEquals(0f,s.age,0f)
                score.advance(s,true)
                art.draw(s,eye,chest,turn,1f,null,null,null)
                val next=SurgePose.stageShift(s,turn,1f)
                assertTrue(next.z<=shift.z && (next-shift).length()<.016f)
                shift=next
                a.cast.sample(a,s)
                val legs=SurgeRetreat.stance(s,a.pitch,a.roll,1f-a.press)
                val first=legs.forSide(SurgeRetreat.side(s))
                val second=legs.forSide(-SurgeRetreat.side(s))
                if(first.footRise>.09f)rear=s.retreatAge
                if(second.footRise>.06f)front=s.retreatAge
                assertTrue(first.length in .50f..1.16f && second.length in .50f..1.16f)
            }
            assertTrue(rear>0f && front>rear)
            assertTrue(abs(shift.x)>.2f && shift.z<-.4f)
            assertEquals(1f,SurgeRetreat.recover(s),0f)
            s.step(.02f,idle)
            assertFalse(s.retreating)
            assertTrue((SurgePose.stageShift(s,turn,1f)-shift).length()<.001f)
            if(kind==TrailBoss.RIFT){
                val feet=art.shrine(s,eye,chest,turn,1f).feet
                assertTrue((feet-(chest-V.UP*1.04f+shift)).length()<.001f)
            }
            s.step(s.windup-s.age,idle)
            assertEquals(SurgePose.stageShift(BossSurge(kind).apply{step(windup,idle)},turn,1f).z,
                SurgePose.stageShift(s,turn,1f).z,.001f)
            s.step(s.span+s.finaleDuration+3f,idle)
            assertTrue(s.done)
            assertEquals(0f,SurgePose.stageShift(s,turn,1f).length(),.0001f)
        }
    }

    @Test fun trackingPauseCannotConsumeTheStepOrBorrowTimeFromTheFirstResponse(){
        for(kind in TrailBoss.entries){
            val s=BossSurge(kind,withRetreat=true)
            s.step(.39f,idle)
            val shift=SurgePose.stageShift(s,turn,1f)
            s.step(2f,Controls(tracked=false))
            assertEquals(.39f,s.retreatAge,.00001f)
            assertEquals(shift,SurgePose.stageShift(s,turn,1f))
            s.step(s.retreatDuration-s.retreatAge+s.windup-.01f,idle)
            assertEquals(-.01f,s.releaseAge,.00001f)
            assertEquals(0,s.resolved)
        }
    }
}
