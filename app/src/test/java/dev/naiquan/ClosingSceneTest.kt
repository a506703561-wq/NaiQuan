package dev.naiquan

import org.junit.Assert.*
import org.junit.Test

class ClosingSceneTest {
    @Test fun wakeWaitsForTheBellyAndPlaysOnlyOnce(){
        val s=Invitation()
        repeat(60){s.tick(.1f,true)}
        repeat(400){s.tick(.1f,false)}
        assertEquals(8f,s.time,0f)
        assertFalse(s.ready);assertFalse(s.accepted)
        s.tick(.05f,true)
        assertTrue(s.accepted)
        repeat(138){s.tick(.05f,false)}
        assertFalse(s.ready)
        repeat(2){s.tick(.05f,false)}
        assertTrue(s.ready)
    }
    @Test fun touchThenMirrorThenFistThenGold(){
        val m=MirrorEnding()
        repeat(25){m.tick(.1f,true,true)}
        repeat(60){m.tick(.1f,true,false)}
        assertEquals(0,m.stage)
        m.tick(.05f,true,true)
        repeat(149){m.tick(.1f,true,true)}
        assertEquals(1,m.stage)
        repeat(50){m.tick(.05f,false,true)}
        assertEquals(1,m.stage)
        repeat(2){m.tick(.1f,true,false)}
        assertEquals(2,m.stage)
        repeat(5){m.tick(.05f,true,true)}
        m.tick(.05f,true,false)
        repeat(5){m.tick(.05f,true,true)}
        m.tick(.05f,false,true)
        assertEquals(0f,m.hold,0f)
        repeat(5){m.tick(.05f,true,true)}
        assertEquals(2,m.stage)
        m.tick(.05f,true,true)
        assertEquals(3,m.stage)
        repeat(8){m.tick(.1f,false,false)}
        assertFalse(m.complete)
        m.tick(.1f,false,false)
        assertTrue(m.complete)
    }
    @Test fun assistRequiresFiveSecondsOfUninterruptedLoss(){
        val m=MirrorEnding()
        repeat(48){m.tick(.1f,false,false)}
        assertFalse(m.canAssist)
        m.tick(.05f,true,false)
        repeat(51){m.tick(.1f,false,false)}
        assertTrue(m.canAssist)
        m.advance()
        assertEquals(1,m.stage)
        assertFalse(m.canAssist)
    }
}
