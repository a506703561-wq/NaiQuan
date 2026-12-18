package dev.naiquan

import com.pico.spatial.core.math.Vector3 as V
import org.junit.Assert.*
import org.junit.Test

class ControllerReconnectTest {
    private fun ControllerTrigger.pose(now: Long) = ray(V.ZERO, V.BACK, now)

    private fun TriggerLatch.click(now: Long, ray: ControllerRay?) =
        sample(now, ray != null, true, ray?.down == true, ray?.pressed == true,
            ray?.releaseConfirmed == true)

    @Test fun poseBeforeActionsCannotClickTheNextPageEvenAfterTheCoverExpires() {
        val latch = TriggerLatch()
        val trigger = ControllerTrigger()
        trigger.update(true, 1f, 100)
        assertTrue(latch.click(101, trigger.pose(101)))
        assertFalse(latch.click(200, null))
        trigger.reset()
        trigger.reset()
        val poseOnly = trigger.pose(1200)
        assertFalse(poseOnly.pressed)
        assertFalse(poseOnly.releaseConfirmed)
        assertFalse(latch.click(1200, poseOnly))
        assertTrue(latch.awaitingRelease)
        trigger.update(false, .50f, 1210)
        assertFalse(latch.click(1211, trigger.pose(1211)))
        assertTrue(latch.awaitingRelease)
        trigger.update(true, 1f, 1220)
        val resumed = trigger.pose(1221)
        assertTrue(resumed.pressed)
        assertFalse(resumed.down)
        assertFalse(latch.click(1221, resumed))
        trigger.update(false, 0f, 1230)
        assertFalse(latch.click(1231, trigger.pose(1231)))
        assertFalse(latch.awaitingRelease)
        assertTrue(latch.nativeUntil > 1231)
        trigger.update(true, 1f, 1300)
        assertTrue(latch.click(1301, trigger.pose(1301)))
        assertFalse(latch.click(1302, trigger.pose(1302)))
    }

    @Test fun replacingTheProviderOrLosingFramesCannotTurnAHoldIntoANewDown() {
        val latch = TriggerLatch()
        val original = ControllerTrigger()
        original.update(true, 1f, 100)
        assertTrue(latch.click(101, original.pose(101)))
        val stale = original.pose(320)
        assertFalse(stale.pressed)
        assertFalse(stale.releaseConfirmed)
        assertFalse(latch.click(320, stale))
        assertTrue(latch.awaitingRelease)
        val replacement = ControllerTrigger()
        assertFalse(latch.click(950, replacement.pose(950)))
        replacement.update(true, 1f, 1000)
        val down = replacement.pose(1001)
        assertTrue(down.down)
        assertFalse(latch.click(1001, down))
        replacement.update(false, Float.NaN, 1002)
        assertFalse(latch.click(1003, replacement.pose(1003)))
        assertTrue(latch.awaitingRelease)
        replacement.update(false, .3f, 1010)
        assertFalse(latch.click(1011, replacement.pose(1011)))
        replacement.update(false, .7f, 1100)
        assertTrue(latch.click(1101, replacement.pose(1101)))
    }

    @Test fun idleReconnectAndShortTapsStillWorkWithoutRepeatedActionCallbacks() {
        val latch = TriggerLatch()
        val trigger = ControllerTrigger()
        trigger.reset()
        assertFalse(latch.click(100, trigger.pose(100)))
        assertFalse(latch.awaitingRelease)
        trigger.update(true, 1f, 105)
        trigger.update(false, 0f, 108)
        val tap = trigger.pose(110)
        assertFalse(tap.releaseConfirmed)
        assertTrue(latch.click(110, tap))
        val up = trigger.pose(120)
        assertTrue(up.releaseConfirmed)
        assertFalse(latch.click(120, up))
        trigger.update(true, 1f, 200)
        assertTrue(latch.click(201, trigger.pose(201)))
    }
}
