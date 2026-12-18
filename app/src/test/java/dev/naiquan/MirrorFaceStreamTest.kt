package dev.naiquan

import org.junit.Assert.*
import org.junit.Test

class MirrorFaceStreamTest {
    @Test fun trackedHandsAndHeadDoNotMaskTheLossOrRecoveryOfFacialControls() {
        val pose = MirrorXrPose(1.55f)
        val rig = MirrorFacePose()
        val data = FloatArray(325) { Float.NaN }
        data.fill(0f, 0, 59)
        data[6] = 1f
        floatArrayOf(-.29f,-.34f,-.47f).copyInto(data, 59)
        floatArrayOf(.29f,-.34f,-.47f).copyInto(data, 137)
        val output = StringBuilder()
        var now = 1_000_000_000L
        fun frame(name:String, regions:Int, left:Float, right:Float, jaw:Float) {
            data[7 + 5] = left
            data[7 + 12] = right
            data[7 + 50] = jaw
            now += 16_000_000L
            assertTrue(pose.update(now, data, 64 or 1024 or 2048 or 4 or 8 or regions))
            assertTrue(pose.leftValid && pose.rightValid)
            val f = checkNotNull(pose.frame)
            rig.update(f.expression, f.roll, f.time)
            assertEquals(regions, pose.faceRegions)
            assertEquals(regions and 1 != 0 && left > .7f, rig.left.sy < .1f)
            assertEquals(regions and 1 != 0 && right > .7f, rig.right.sy < .1f)
            assertEquals(regions and 2 != 0 && jaw > .5f, rig.open)
            fun emit(node:String, p:MirrorFacePose.Feature) = with(p) {
                output.appendLine(listOf(name,node,x,y,z,sx,sy,sz,rx,ry,rz).joinToString("\t"))
            }
            emit("EyeL",rig.left)
            emit("EyeR",rig.right)
            emit(if (rig.open) "Laugh" else "Smile",rig.mouth)
        }
        frame("rest", 0, 0f, 0f, 0f)
        frame("wink", 1, .85f, .02f, 0f)
        frame("blink", 1, .9f, .9f, 0f)
        frame("jaw", 2, .9f, .9f, .78f)
        frame("lost", 0, .9f, .9f, .78f)
        pose.recenter()
        frame("recovered", 3, .02f, .87f, .72f)
        System.getenv("NAIQUAN_FACE_PREVIEW")?.let { java.io.File(it).writeText(output.toString()) }
    }

    private val stream = MirrorFaceStream()
    private val weights = FloatArray(52)
    private fun sample(now: Long = 1000L, upper: Boolean = true, lower: Boolean = true) =
        PicoFaceSample(now, upper, lower, weights, FaceLayout.BD)

    @Test fun zeroStartupAndUnmappedChannelsAreNotEvidenceOfCapture() {
        assertNull(stream.read(sample(), 1000L))
        weights[51] = .85f // tongue-only data cannot drive this puppet
        assertNull(stream.read(sample(), 1010L))
        assertEquals(0, stream.regions)
        weights[5] = .72f
        assertNotNull(stream.read(sample(), 1020L))
        assertEquals(1, stream.regions)
        weights.fill(0f)
        assertEquals(0f, requireNotNull(stream.read(sample(), 1030L)).blinkLeft, 0f)
        stream.reset()
        assertNull(stream.read(sample(), 1040L))
    }

    @Test fun upperAndLowerCanDropOutAndReconnectIndependently() {
        weights[12] = .78f
        weights[50] = .68f
        val face = checkNotNull(stream.read(sample(), 1000L))
        assertEquals(3, stream.regions)
        assertEquals(.78f, face.blinkRight, .001f)
        assertEquals(.68f, face.jawOpen, .001f)
        val lower = checkNotNull(stream.read(sample(1090L, upper = false), 1090L))
        assertEquals(2, stream.regions)
        assertEquals(0f, lower.blinkRight, 0f)
        weights[12] = 0f
        assertNotNull(stream.read(sample(1170L), 1170L))
        assertEquals(2, stream.regions)
        weights[12] = .42f
        assertNotNull(stream.read(sample(1190L), 1190L))
        assertEquals(3, stream.regions)
        assertNull(stream.read(sample(1190L), 1341L))
        assertEquals(0, stream.regions)
    }

    @Test fun measuredLowerLipCanDriveAMissingJawWithoutOverridingAnExplicitClosure() {
        weights[43] = .70f
        weights[44] = .90f
        weights[50] = Float.NaN
        assertEquals(.80f, checkNotNull(stream.read(sample(), 1000L)).jawOpen, .001f)
        assertEquals(2, stream.regions)
        weights[24] = 1f
        assertEquals(0f, checkNotNull(stream.read(sample(), 1010L)).jawOpen, 0f)
        weights[24] = 0f
        weights[50] = 0f
        assertEquals(0f, checkNotNull(stream.read(sample(), 1020L)).jawOpen, 0f)
        assertNull(stream.read(sample(lower = false), 1030L))
    }

    @Test fun xrFaceInputReachesTheRenderedFrameWithoutHandsOrBody() {
        val pose = MirrorXrPose(1.55f)
        val data = FloatArray(325) { Float.NaN }
        data.fill(0f, 0, 6)
        data[6] = 1f
        data[7 + 5] = .81f
        data[7 + 12] = .09f
        data[7 + 29] = .60f
        data[7 + 30] = .70f
        data[7 + 50] = .70f
        val head = 64 or 1024
        assertTrue(pose.update(1_000_000_000L, data, head or 3))
        val expression = checkNotNull(pose.frame).expression
        assertTrue(expression.valid)
        assertEquals(3, pose.faceRegions)
        assertEquals(.81f, expression.blinkLeft, .001f)
        assertEquals(.09f, expression.blinkRight, .001f)
        assertEquals(.65f, expression.smile, .001f)
        assertEquals(.70f, expression.jawOpen, .001f)
        assertTrue(pose.update(1_020_000_000L, data, head))
        assertFalse(pose.faceValid)
        assertEquals(0, pose.faceRegions)
        assertEquals(0f, checkNotNull(pose.frame).expression.jawOpen, 0f)
        pose.recenter()
        data.fill(0f, 7, 59)
        assertTrue(pose.update(1_040_000_000L, data, head or 3))
        assertFalse(pose.faceValid)
    }
}
