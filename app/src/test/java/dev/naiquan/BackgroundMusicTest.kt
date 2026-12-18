package dev.naiquan

import org.junit.Assert.*
import org.junit.Test

class BackgroundMusicTest {
    @Test fun foregroundMusicOnlyStopsForTheSwitchOrMicrophone() {
        for(enabled in listOf(false,true))
            for(paused in listOf(false,true))
                for(mic in listOf(false,true)) {
                    val wanted=BackgroundMusic.shouldPlay(enabled,paused,mic)
                    if(enabled && !paused && !mic)assertTrue(wanted) else assertFalse(wanted)
                }
    }

    @Test fun pauseSetupAndMissingFightFramesKeepTheCurrentSong() {
        val current=BackgroundMusic.track(null,21,match=true,lobby=false)
        assertEquals("sifeng",current)
        val pause=BackgroundMusic.track(current,0,match=false,lobby=false)
        val ready=BackgroundMusic.track(pause,0,match=false,lobby=false)
        val resumed=BackgroundMusic.track(ready,21,match=true,lobby=false)
        assertSame(current,pause)
        assertSame(current,ready)
        assertEquals(current,resumed)
        assertNull(BackgroundMusic.track(null,0,match=false,lobby=false))
    }

    @Test fun trackChangesOnlyWhenTheNewSceneHasItsOwnMusic() {
        val lobby=BackgroundMusic.track(null,0,match=false,lobby=true)
        assertEquals("keys",lobby)
        assertEquals(lobby,BackgroundMusic.track(lobby,1,match=false,lobby=false))
        var current=lobby
        for(level in 1..22){
            current=BackgroundMusic.track(current,level,match=true,lobby=false)
            assertEquals(ArenaChoice.track(level,true,false),current)
        }
        assertEquals("pulse",current)
        assertEquals(lobby,BackgroundMusic.track(current,0,match=false,lobby=true))
    }

    @Test fun eachRecordingKeepsItsOriginalFullLevel() {
        val expected=mapOf("keys" to .117f,"rain" to .148f,"sifeng" to .18f,
            "family" to .29f,"pulse" to .29f)
        for((song,gain) in expected) {
            assertEquals(gain,BackgroundMusic.gain(song),0f)
            val held=BackgroundMusic.track(song,0,match=false,lobby=false)
            assertEquals(gain,BackgroundMusic.gain(requireNotNull(held)),0f)
        }
    }
}
