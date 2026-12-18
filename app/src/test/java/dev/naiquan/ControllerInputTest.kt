package dev.naiquan

import com.pico.spatial.core.math.Vector3 as V
import org.junit.Assert.*
import org.junit.Test

class ControllerInputTest {
    @Test fun recoveryRequiresSustainedForegroundAndGivesTheSdkTimeToConnect() {
        val recovery = ControllerRecovery()
        for (time in 0L..5000L step 50L) assertFalse(recovery.retry(time, false))
        for (time in 5050L..6300L step 50L) assertFalse(recovery.retry(time, true))
        // Sleeping or leaving Full Space interrupts the interval.
        for (time in 8650L..10000L step 50L) assertFalse(recovery.retry(time, true))
        assertFalse(recovery.retry(10050L, false))
        for (time in 10100L..11550L step 50L) assertFalse(recovery.retry(time, true))
        assertTrue(recovery.retry(11600L, true))
    }

    @Test fun controllerRecoveryIsBoundedUntilARealResume() {
        val recovery = ControllerRecovery()
        repeat(2) {
            val attempts = (0L..20000L step 50L).filter { recovery.retry(it, true) }
            assertEquals(listOf(1500L, 4550L), attempts)
            recovery.reset()
        }
    }

    private val head = V(0f, 1.6f, 0f)
    private val grip = V(-.10f, 1.33f, -.25f)

    @Test fun stationaryControllersAreGlovesWithoutHandDataOrAButtonPress() {
        for (x in listOf(-.1f, .1f)) {
            val use = ControllerUse(preferTracked = true)
            val position = V(x, grip.y, grip.z)
            for (stamp in 1000L..7500L step 20L)
                assertTrue(use.choose(position, head, null, false, stamp))
            assertTrue(use.choose(null, head, null, false, 7530L))
            assertFalse(use.choose(null, head, null, false, 7600L))
            assertFalse(use.choose(V(0f, 0f, -3f), head, null, true, 7610L))
        }
    }

    @Test fun aMomentaryOpticalPalmDoesNotStealTheControllerButPuttingItDownReturnsToHands() {
        val use = ControllerUse(preferTracked = true)
        val palm = grip + V(.02f, .014f, .01f)
        val away = grip + V(.38f, 0f, 0f)
        assertTrue(use.choose(grip, head, palm, false, 500L))
        for (stamp in 520L..720L step 20L) assertTrue(use.choose(grip, head, away, false, stamp))
        assertTrue(use.choose(grip, head, null, false, 740L))
        for (stamp in 760L..1160L step 20L) use.choose(grip, head, away, false, stamp)
        assertFalse(use.choose(grip, head, away, false, 1180L))
        assertTrue(use.choose(grip, head, away, true, 1200L))
    }

    @Test fun triggerEdgesSurviveShortClicksAndAreIndependentOfPoseUpdates() {
        val left = ControllerTrigger()
        val right = ControllerTrigger()
        left.update(true, .2f, 1000L)
        left.update(false, 0f, 1003L)
        val click = left.ray(grip, V.BACK, 1011L)
        assertTrue(click.down && click.pressed)
        assertFalse(right.ray(grip, V.BACK, 1011L).pressed)
        assertFalse(left.ray(grip, V.BACK, 1022L).pressed)
        left.update(false, .61f, 1031L)
        assertTrue(left.ray(grip, V.BACK, 1032L).down)
        left.update(false, .49f, 1039L)
        val held = left.ray(grip, V.BACK, 1043L)
        assertTrue(held.pressed)
        assertFalse(held.down)
        left.update(false, .30f, 1050L)
        assertFalse(left.ray(grip, V.BACK, 1054L).pressed)
        left.update(false, .8f, 1060L)
        assertFalse(left.ray(grip, V.BACK, 1500L).pressed)
        left.update(true, 1f, 1510L)
        left.reset()
        assertFalse(left.ray(grip, V.BACK, 1511L).down)
    }

    @Test fun triggerCaptureBelongsOnlyToTheGloveThatPressedOnAKey() {
        val left = ControllerKeyCapture()
        val right = ControllerKeyCapture()
        val press = ControllerRay(grip, V.BACK, pressed = true, down = true)
        val held = press.copy(down = false)
        assertTrue(left.update(press) { _, _ -> true })
        assertFalse(right.update(press) { _, _ -> false })
        assertTrue(left.update(held) { _, _ -> false })
        assertFalse(right.update(held) { _, _ -> true })
        assertFalse(left.update(held.copy(pressed = false)) { _, _ -> true })
        assertFalse(right.update(null, null))
    }

    @Test fun actualControllerStrokesFeedTheCombatDetectorWithoutAnyOpticalJoints() {
        for (left in listOf(true, false)) {
            val glove = Motion.Palm(GloveMount(Float.NaN))
            val detector = MotionDetector()
            val target = PunchTarget(-.27f, 1f, 1f)
            val x = if (left) -.07f else .07f
            val hits = listOf(.22f, .27f, .32f, .37f, .42f, .46f).flatMapIndexed { index, z ->
                glove.readController(V(x, grip.y, -z), null, false, 500L + index * 20L, false)
                assertTrue(glove.controller && glove.measuredPalm && glove.measuredFist)
                assertTrue(glove.closed && !glove.held && !glove.hasWrist)
                val delta = requireNotNull(glove.center) - head
                val point = HandPoint(delta.x, delta.y, -delta.z, glove.closed, glove.open, glove.held,
                    overKey = glove.blocked, worldPosition = glove.center, worldForward = V.BACK)
                detector.step(.02f, if (left) point else null, if (left) null else point, target,
                    reactNow = true, allowSingle = true).strikes
            }
            assertEquals(1, hits.size)
            assertEquals(left, hits.single().left)
            assertEquals(Part.CHEST, hits.single().part)
        }
    }

    @Test fun openHandAndMenuAndStoryPointersNeverLookLikePunches() {
        val glove = Motion.Palm(GloveMount(Float.NaN))
        glove.readController(grip, null, true, 500L, false)
        assertTrue(glove.open && !glove.closed)
        glove.readController(grip, null, false, 520L, true)
        assertTrue(glove.blocked && !glove.closed && !glove.measuredFist)
        glove.readController(grip, grip + V.BACK * .115f, false, 540L, false)
        assertTrue(glove.indexExtended && !glove.open && !glove.closed)
        glove.readController(grip, null, false, 560L, false)
        assertTrue(!glove.blocked && glove.closed && glove.measuredFist)
    }
}
