package dev.naiquan

import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Test

class FleshTest {
    @Test fun dentLeadsRippleAndRebounds(){
        val a=SoftTissue()
        a.contact("BELLY",1f,1)
        a.tick(0f)
        assertTrue(a.weights[0]>.5f)
        assertEquals(0f,a.weights[5],.0001f)
        a.tick(.071f)
        assertTrue(abs(a.weights[5])>.15f)
        a.tick(.155f)
        assertTrue(a.weights[0]<0f)
        a.tick(.5f);a.tick(1f);a.tick(1.5f)
        assertTrue(a.weights.all{it==0f})
    }
    @Test fun localizedContactsSurviveRapidAlternation(){
        val a=SoftTissue()
        a.contact("LEFT",.8f,-1);a.tick(.1f)
        assertTrue(a.weights[1]>.3f)
        assertEquals(0f,a.weights[2],.001f)
        a.contact("RIGHT",.9f,1);a.tick(.13f)
        assertTrue(a.weights[1]>.3f&&a.weights[2]>.3f)
        a.contact("HEAD",.96f,1);a.tick(.16f)
        assertTrue(a.weights[3]>.35f)
        assertTrue(a.weights[2]>.3f)
    }
    @Test fun impactsDoNotAccumulateInfiniteStretch(){
        val a=SoftTissue()
        for(n in 0..240){
            a.contact("CHEST",1f,1)
            a.tick(n/120f)
            assertTrue(a.weights.all{it in -.58f..1.07f})
        }
        a.tick(3.5f)
        assertTrue(a.weights.all{it==0f})
    }
    @Test fun rootRetainsPhaseAndDirectionAcrossFrameRates(){
        fun roll(hz:Int):BodyResponse{
            val r=BodyResponse()
            r.push(Part.LEFT,-1,Punch.UPPER,.91f)
            repeat(hz/10){r.tick(1f/hz)}
            return r
        }
        val a=roll(60);val b=roll(120)
        assertTrue(a.rise>0f && a.spin<0f)
        assertEquals(a.depth,b.depth,.0001f)
        assertEquals(a.tilt,b.tilt,.0001f)
        repeat(300){a.tick(.0166f)}
        assertTrue(abs(a.depth)<.00001f)
    }
    @Test fun ropeGivesAtImpactAndReleases(){
        assertEquals(0f,rebound(0f),.001f)
        assertEquals(1f,rebound(.39f),.001f)
        assertTrue(rebound(.47f)>1f)
        assertEquals(0f,rebound(1f),.001f)
        for(i in 1..1000){
            assertTrue(abs(rebound(i/1000f)-rebound((i-1)/1000f))<.005f)
        }
    }
}
