package dev.naiquan

import dev.naiquan.FrogActing.Hands
import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class FrogEntranceTest {
    private fun FrogActing.frame(f:Fight,p:Float){
        battle(f,0f,false,false)
        val form=if(f.level==21 && p>=.5f && p<11.67f/15f)11 else f.foe
        sample(f,form,"intro",p,1,p*f.bout.intro,.012f)
    }

    @Test fun everyCampaignFormHasADistinctPerformanceAndReturnsToItsFightingMark(){
        val signatures=mutableSetOf<List<Int>>()
        for(level in Campaign.mainIds+22){
            val a=FrogActing()
            val f=Fight(level,seed=31)
            val trace=mutableListOf<Int>()
            var peak=0f
            var landing=false
            var compressed=false
            for(frame in 0..600){
                a.frame(f,frame/600f)
                peak=max(peak,a.lift)
                if(a.entry.impact>0f)landing=true
                if(landing && a.press>.03f)compressed=true
                if(frame%30==0)trace.addAll(listOf(a.pose.ordinal,(100*a.lift).roundToInt(),
                    (100*a.yaw).roundToInt(),(100*a.press).roundToInt()))
                assertTrue("form ${f.bout.form} at $frame",abs(a.x)<=.32f && a.z==0f &&
                    a.lift in 0f.. .5f && a.press in -.28f.. .40f && a.weight in 0f..1f &&
                    a.jaw in 0f..1f && a.squint in 0f..1f)
            }
            assertTrue("level $level",peak>.075f && landing && compressed)
            assertTrue(signatures.add(trace))
            assertEquals(0f,a.x,.0001f)
            assertEquals(0f,a.lift,.0001f)
            assertEquals(0f,a.press,.0001f)
            assertEquals(0f,a.weight,.0001f)
            assertEquals(1f,cos(a.yaw),.0001f)
            assertEquals(1f,cos(a.roll-if(f.bout.form==9).056f else 0f),.0001f)
        }
    }

    @Test fun eachImpactFiresOnceAcrossFrameRatesAndPauseDoesNotReplayIt(){
        val a=FrogActing()
        for(hz in listOf(24,72,90))for(level in Campaign.mainIds+22){
            val f=Fight(level,seed=13)
            val frames=(hz*f.bout.intro).toInt()
            var impacts=0
            repeat(frames+1){i->
                val p=i.toFloat()/frames
                a.frame(f,p)
                if(a.entry.impact>0f){
                    assertTrue(a.entry.impact<=1f)
                    assertTrue(a.lift<.01f)
                    impacts++
                }
                a.frame(f,p)
                assertEquals(0f,a.entry.impact,0f)
            }
            assertEquals(if(level==7)3 else 1,impacts)
        }
    }

    @Test fun glbSpecificGesturesRespectTheAvailableJoints(){
        val a=FrogActing()
        a.frame(Fight(5),.01f)
        assertEquals(1f,a.entry.seat,0f)
        a.frame(Fight(14),.454f)
        assertTrue(a.pawLift>.9f)
        a.frame(Fight(15),.629f)
        assertEquals(Hands.CAMERA,a.pose)
        assertTrue(a.entry.wink<-.9f)
        val angel=Fight(16)
        a.frame(angel,.01f)
        assertEquals(1f,a.entry.fold,0f)
        a.frame(angel,.462f)
        assertTrue(a.entry.wing>.15f && a.lift>.3f)
        a.frame(angel,.625f)
        assertTrue(a.entry.halo>.75f)
        a.frame(Fight(9),.647f)
        assertEquals(Hands.HEART,a.pose)
        val twin=Fight(21)
        a.frame(twin,.22f)
        assertTrue(a.entry.twin>.88f)
        assertEquals(Hands.GATHER,a.pose)
        a.frame(twin,.5f)
        assertEquals(0f,a.entry.twin,0f)
        a.frame(twin,.636f)
        assertTrue(a.lift>.2f)
        a.frame(twin,.84f)
        assertEquals(0f,a.lift,.001f)
    }

    @Test fun approachNeverOvershootsOrAltersTheCombatClock(){
        for(level in Campaign.mainIds+22){
            val f=Fight(level,seed=5)
            var distance=1f
            for(frame in 0..2000){
                if(f.phase!=Phase.INTRO)break
                val current=FrogEntrance.approach(f)
                assertTrue(current in 0f..distance)
                distance=current
                f.step(.02f,Controls())
            }
            assertEquals(0f,distance,.001f)
            assertEquals(Phase.FIGHT,f.phase)
            assertEquals(f.bout.duration,f.time,.0001f)
        }
    }

    @Test fun tuckReleasesBothLegsAndAnEarlyExitCancelsTheEntrance(){
        val stance=entranceLegs(1f,-.115f,0f,1.08f)
        assertTrue(stance.left.pitch>stance.right.pitch)
        for(leg in listOf(stance.left,stance.right)){
            assertTrue(leg.hipOffset.isFinite())
            assertTrue(leg.length in .5f..1.16f)
            assertTrue(leg.footRise>0f)
        }
        assertEquals(MirrorLegs.rest,entranceLegs(0f,0f,0f,1f))
        val a=FrogActing()
        val f=Fight(22)
        a.frame(f,.54f)
        a.frame(f,.588f)
        assertTrue(a.entry.impact>0f)
        f.acceptAwakening()
        a.sample(f,1,"idle",0f,1,0f,.012f)
        assertEquals(0f,a.entry.impact,0f)
        assertEquals(0f,a.lift,.001f)
    }
}
