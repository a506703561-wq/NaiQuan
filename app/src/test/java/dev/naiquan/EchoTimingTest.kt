package dev.naiquan

import org.junit.Assert.*
import org.junit.Test

class EchoTimingTest {
    @Test fun chargeAndClashFollowAudioSamplesAndTrackingPause() {
        val s=BossSurge(TrailBoss.ECHO)
        assertEquals(0f,EchoTiming.mix(s),0f)
        s.step(1.4f,Controls())
        val sample=EchoTiming.sample(s.age)
        s.step(.68f,Controls(tracked=false))
        assertEquals(sample,EchoTiming.sample(s.age))
        s.step(1.2f,Controls())
        assertEquals(114660,EchoTiming.sample(s.age))
        assertEquals(0f,s.releaseAge,.0001f)
        s.step(EchoTiming.BEAT,Controls())
        assertEquals(141517,EchoTiming.sample(s.age))
        assertEquals(1f,EchoTiming.mix(s),.001f)
        assertEquals(0,s.successes)
    }

    @Test fun musicFadesAtActualEndForBothOutcomes() {
        for(win in listOf(true,false)){
            val s=BossSurge(TrailBoss.ECHO)
            assertEquals(40,s.beats)
            assertEquals(12f,s.span,.001f)
            assertEquals(740880,EchoTiming.sample(EchoTiming.MUSIC_SECONDS))
            while(!s.done){
                val input=if(win && s.releaseAge>=.15f+EchoTiming.DRIVE*s.successes)
                    Controls(listOf(Strike(Punch.JAB,Part.CHEST,true))) else Controls()
                s.step(.01f,input)
                assertTrue(EchoTiming.mix(s) in 0f..1f)
            }
            assertEquals(win,s.passed)
            assertTrue(EchoTiming.MUSIC_SECONDS >= s.windup+s.span+s.outroDuration)
            assertTrue(s.age <= EchoTiming.MUSIC_SECONDS)
            assertEquals(0f,EchoTiming.mix(s),.001f)
        }
    }
}
