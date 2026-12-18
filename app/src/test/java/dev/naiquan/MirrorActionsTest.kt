package dev.naiquan

import com.pico.spatial.core.math.Vector3 as V
import org.junit.Assert.*
import org.junit.Test

class MirrorActionsTest {
    private val gestures = MirrorGestures()
    private val silent = MirrorExpression()
    private val captured = MirrorExpression(valid = true, blinkLeft = .8f, blinkRight = .17f,
        gazeX = -.3f, gazeRightX = -.22f, smile = .2f, jawOpen = .04f, lipTilt = .5f)
    private val head = V(0f, 1.55f, 0f)
    private val look = V(0f, 0f, -1f)
    private val l = V(-.12f, 1.01f, -.13f)
    private val r = V(.12f, 1.02f, -.12f)

    private fun step(face: MirrorExpression = silent, left: V? = l, right: V? = r,
        closed: Boolean = false, roll: Float = 0f, observed: Float = .02f) =
        gestures.update(face, .02f, observed, 1f, head, look, roll, null, left, right, closed, false)

    @Test fun releasingAndRepeatingRearmsLaughterInTheSameSessionAndAfterReentry() {
        val sound = MirrorLaughCue()
        var plays = 0
        repeat(2) {
            repeat(3) {
                repeat(24) { if (sound.rising(step().laugh)) plays++ }
                repeat(17) { if (sound.rising(step(right = null).laugh)) plays++ }
            }
            repeat(15) { if (sound.rising(step().laugh)) plays++ }
            assertTrue(step().laugh > .95f)
            gestures.reset()
            sound.reset()
            assertSame(silent, step())
        }
        assertEquals(8, plays)
    }

    @Test fun gesturesDoNotClaimFaceTrackingAndDoNotDestroyAnAuthenticSample() {
        repeat(24) { step() }
        val fake = step()
        assertFalse(fake.valid)
        assertTrue(fake.laugh > .95f)
        val mixed = step(captured)
        assertTrue(mixed.valid && mixed.laugh > .95f && mixed.jawOpen > .8f)
        assertEquals(captured.blinkLeft, mixed.blinkLeft, 0f)
        assertEquals(captured.blinkRight, mixed.blinkRight, 0f)
        assertEquals(captured.gazeX, mixed.gazeX, 0f)
        assertEquals(captured.gazeRightX, mixed.gazeRightX, 0f)
        assertEquals(captured.lipTilt, mixed.lipTilt, 0f)
        repeat(18) { step(captured, null, null) }
        assertSame(captured, step(captured, null, null))
        assertSame(silent, step(silent, null, null))
    }

    @Test fun passingThroughTheWaistOrLosingMeasurementsDoesNotStartAPose() {
        repeat(3) { assertSame(captured, step(captured)) }
        repeat(30) { assertSame(captured, step(captured, observed = 0f)) }
        repeat(30) { assertSame(captured, step(captured, left = null)) }
        repeat(30) { assertSame(captured, step(captured, V(-.41f, 1f, -.04f), V(.41f, 1f, -.04f))) }
    }

    @Test fun guardRaisedHandsAndTiltCanAllBeRepeatedWithTheFaceCameraActive() {
        repeat(2) {
            val cheek = V(-.15f, 1.44f, -.16f)
            repeat(22) { step(captured, cheek, r, true) }
            assertTrue(step(captured, cheek, r, true).anger > .9f)
            val high = V(-.18f, 1.72f, -.16f)
            repeat(22) { step(captured, high, high) }
            assertTrue(step(captured, high, high).surprise > .9f)
            repeat(22) { step(captured, null, null, roll = -.42f) }
            val puzzled = step(captured, null, null, roll = -.42f)
            assertTrue(puzzled.confusion > .9f && puzzled.browTilt > .9f)
            repeat(22) { step(captured, null, null) }
            assertSame(captured, step(captured, null, null))
        }
    }

    @Test fun oneLiveRegionDoesNotRequireWeightsFromAnUnavailableCamera() {
        for (format in FaceLayout.entries) {
            val bd = format == FaceLayout.BD
            val smile = if (bd) 29 else 19
            val eye = if (bd) 5 else 28
            val data = FloatArray(52) { Float.NaN }
            data[smile] = .86f
            data[eye] = .77f
            fun read(upper:Boolean, lower:Boolean, now:Long = 1250L) =
                PicoFaceSample(1200, upper, lower, data, format).expression(now)
            val upper = requireNotNull(read(true, false))
            assertTrue(upper.valid)
            assertEquals(.77f, upper.blinkLeft, 0f)
            assertEquals(0f, upper.smile, 0f)
            val lower = requireNotNull(read(false, true))
            assertTrue(lower.valid)
            assertEquals(.43f, lower.smile, .001f)
            assertEquals(0f, lower.blinkLeft, 0f)
            assertEquals(.77f, data[eye], 0f)
            assertNull(read(false, false))
            assertNull(read(true, true, 1351))
            data[eye] = Float.NaN
            assertNull(read(true, false))
            assertTrue(requireNotNull(read(true, true)).valid)
        }
    }

    @Test fun xrSolvesTheGestureFromRawPalmsAndResetsAtRecenter() {
        val xr = MirrorXrPose(1.55f)
        val data = FloatArray(325) { Float.NaN }
        fun put(i:Int, point:V) {
            data[i] = point.x
            data[i+1] = point.y
            data[i+2] = point.z
        }
        put(0, head)
        data[3] = 0f; data[4] = 0f; data[5] = 0f; data[6] = 1f
        put(59, l); put(137, r)
        var time = 0L
        fun frame(): MirrorExpression {
            time += 20_000_000L
            assertTrue(xr.update(time, data, 64 or 4 or 8 or 1024))
            return checkNotNull(xr.frame).expression
        }
        repeat(2) {
            assertEquals(0f, frame().laugh, 0f)
            repeat(19) { frame() }
            assertTrue(frame().laugh > .95f)
            assertFalse(xr.faceValid)
            xr.recenter()
        }
    }
}
