package dev.naiquan

import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.*
import org.junit.Test

class MirrorFacePoseTest {
    private val rig = MirrorFacePose()
    private val neutral = MirrorExpression(valid = true)

    @Test fun aShortWinkClosesOnlyTheMeasuredEyeAndReleasesWithoutAnIdleBlink() {
        rig.update(neutral.copy(blinkLeft = .78f, blinkRight = .03f,
            gazeX = -.45f, gazeRightX = .25f), 0f, 0f)
        assertTrue(rig.left.sy <= .06f)
        assertEquals(1f, rig.right.sy, .001f)
        assertTrue(rig.left.ry < 0f && rig.right.ry > 0f)
        rig.update(neutral.copy(blinkRight = .82f), 0f, .02f)
        assertEquals(1f, rig.left.sy, .001f)
        assertTrue(rig.right.sy <= .06f)
        rig.update(MirrorExpression(), .4f, 4.38f)
        assertEquals(1f, rig.right.sy, .001f)
        assertEquals(0f, rig.left.ry, .001f)
    }

    @Test fun aClosedSmileBendsTheLipWithoutOpeningTheJawOrReusingItsRotation() {
        rig.update(neutral, 0f, 0f)
        val rest = rig.mouth.sy
        rig.update(neutral.copy(jawOpen = .30f), 0f, .02f)
        assertTrue(rig.open)
        rig.update(neutral.copy(smile = .55f, lipTilt = -.4f, jawOpen = .04f), 0f, .04f)
        assertFalse(rig.open)
        assertTrue(rig.mouth.sy > 2f * rest && rig.mouth.sx > 1f)
        assertTrue(rig.mouth.rz < 0f)
        assertEquals(0f, rig.mouth.rx, .001f)
        rig.update(MirrorExpression(), 0f, .06f)
        assertEquals(rest, rig.mouth.sy, .001f)
        assertEquals(1f, rig.mouth.sz, .001f)
        assertEquals(0f, rig.mouth.rz, .001f)
    }

    @Test fun theTongueFollowsTheJawAndStaysInFrontOfTheRoundedMuzzle() {
        // frog/1.glb: a centre Tongue vertex relative to Laugh, and the
        // front of Torso at x=0 every 10 mm from y=1.21 through y=1.30.
        val muzzle = floatArrayOf(.2200f, .2245f, .2298f, .2353f, .2418f,
            .2491f, .2563f, .2631f, .2693f, .2747f)
        var previous = 1.30f
        for (jaw in floatArrayOf(.10f, .16f, .30f, .50f, .65f, .85f, 1f)) {
            rig.update(neutral.copy(jawOpen = jaw), 0f, 0f)
            assertTrue(rig.open)
            with(rig.mouth) {
                val dy = -.0848f * sy
                val dz = -.0585f * sz
                val height = 1.299f + y + dy * cos(rx) - dz * sin(rx)
                val depth = .2941f + z + dy * sin(rx) + dz * cos(rx)
                assertTrue(height in 1.21f..previous)
                previous = height
                val sample = (height - 1.21f) * 100f
                val i = sample.toInt().coerceIn(0, muzzle.lastIndex - 1)
                val skin = muzzle[i] + (muzzle[i + 1] - muzzle[i]) * (sample - i)
                assertTrue("jaw=$jaw", depth - skin in .001f.. .020f)
            }
        }
    }
}
