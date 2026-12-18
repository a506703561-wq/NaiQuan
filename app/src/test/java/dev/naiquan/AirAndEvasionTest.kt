package dev.naiquan

import org.junit.Assert.*
import org.junit.Test

class AirAndEvasionTest {
    @Test fun duckUsesRelativeHeightWithHysteresisAtContact(){
        val d=EvasionTravel()
        fun drop(value:Float)=d.update(Dodge.DUCK,value,0f,.12f,.11f)
        drop(.02f)
        assertFalse(d.duck)
        assertEquals(10,d.remainingCm)
        drop(.122f)
        assertTrue(d.duck)
        assertEquals(0,d.remainingCm)
        drop(.105f)
        assertTrue(d.duck)
        drop(.08f)
        assertFalse(d.duck)
        assertEquals(4,d.remainingCm)
        drop(Float.NaN)
        assertEquals(0f,d.progress,0f)
        assertFalse(d.duck)
    }

    @Test fun bothSidesCountButLookingDownOrTurningInPlaceDoesNot(){
        val d=EvasionTravel()
        for(sign in listOf(-1,1)){
            d.clear()
            d.update(Dodge.LEAN,.15f,0f,.125f,.115f)
            assertFalse(d.lean)
            d.update(Dodge.LEAN,.01f,.127f*sign,.125f,.115f)
            assertTrue(d.lean)
            assertFalse(d.duck)
            assertEquals(1f,d.progress,0f)
            d.update(Dodge.LEAN,.01f,0f,.125f,.115f)
            assertFalse(d.lean)
        }
    }

    @Test fun airborneTargetRequiresGazeAndRealPunchButNoOverheadReach() {
        val aim=PunchTarget(1.13f,1.13f,1f,Part.HEAD,1,true,airborne=true)
        val glove=HandPoint(-.11f,-.15f,.35f)
        assertTrue(AirPunch.aimed(1.7f,.16f,false))
        assertFalse(AirPunch.aimed(1.7f,.44f,false))
        assertFalse(AirPunch.aimed(-1f,0f,true))
        assertNull(aim.copy(lookingAtRing=false).zone(glove,.6f,true))
        assertNull(aim.copy(airborne=false).zone(glove,.6f,true))
        assertNull(aim.zone(glove.copy(x=.65f),.6f,true))
        assertEquals(Part.HEAD,aim.zone(glove,.6f,true))
        val d=MotionDetector()
        fun frame(z:Float)=d.step(.016f,glove.copy(z=z),null,aim,Phase.BARRAGE,.6f)
        repeat(16){assertTrue(frame(.19f).strikes.isEmpty())}
        val hits=listOf(.22f,.26f,.31f,.36f,.37f,.37f,.37f).flatMap{frame(it).strikes}
        assertEquals(1,hits.size)
        assertEquals(1,hits.first().ring)
        assertEquals(Part.HEAD,hits.first().part)
    }
}
