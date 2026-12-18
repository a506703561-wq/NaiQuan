package dev.naiquan

import com.pico.spatial.core.math.Vector3 as V
import org.junit.Assert.*
import org.junit.Test

class BattlePointerTest {
    @Test fun noBeamOverTheOpponentOrOverAPauseButtonUntilTheMenuOpens() {
        for (hit in listOf(false, true)) {
            assertFalse(Page.PLAY.drawControllerPointer(hit))
            for (menu in listOf(Page.PAUSE, Page.SCAN, Page.RESULT, Page.READY, Page.HOME))
                assertTrue(menu.drawControllerPointer(hit))
        }
        assertTrue(Page.CALIBRATE.drawControllerPointer(true))
        assertFalse(Page.CALIBRATE.drawControllerPointer(false))
    }

    @Test fun aContinuousDragNeedsOneDownAndNoPeriodicTriggerPressureChange() {
        val key = ControllerTrigger()
        key.update(true, 1f, 100)
        fun sample(t: Long) = key.ray(V.ZERO, V.BACK, t)
        assertTrue(sample(101).down)
        repeat(120) {
            val kept = sample(117 + it * 16L)
            assertTrue(kept.pressed)
            assertFalse(kept.down)
        }
        key.update(false, 0f, 2030)
        assertFalse(sample(2031).pressed)
        key.update(true, 1f, 2040)
        assertTrue(sample(2040).down)
        assertFalse(sample(2300).pressed)
        key.reset()
        assertFalse(sample(2301).down)
    }
}
