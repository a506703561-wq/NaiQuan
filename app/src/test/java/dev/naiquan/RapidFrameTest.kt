package dev.naiquan

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Synthetic one-second captures. Tracking and presentation run on separate clocks. */
class RapidFrameTest {
    private val rates = listOf(60, 72, 90, 120)
    private val chest = PunchTarget(-.27f, 1f, 1f)
    private class Pose(val l: HandPoint, val r: HandPoint)

    private fun replay(hz: Int, fps: Int, sides: List<Boolean>, stroke: Float): List<Strike> {
        val motion = MotionDetector()
        val queue = GloveSamples<Pose>()
        val batch = mutableListOf<GloveSamples.Sample<Pose>>()
        val punches = mutableListOf<Strike>()
        val left = HandPoint(-.06f, -.27f, .30f)
        val right = left.copy(x = .06f)
        var latest = Pose(left, right)
        var tick = 0
        var previousMs = 0L
        for (frame in 0..fps) {
            while (tick * fps <= frame * hz) {
                val phase = tick * sides.size
                val up = 1f - abs(2f * (phase % hz) / hz - 1f)
                val z = left.z + stroke * up
                latest = if (sides[(phase / hz) % sides.size]) Pose(left.copy(z = z), right)
                    else Pose(left, right.copy(z = z))
                queue.offer(latest, tick * 1000L / hz)
                tick++
            }
            queue.drain(batch, latest, frame * 1000L / fps)
            val dt = 1f / fps / batch.size.coerceAtLeast(1)
            var input: Controls? = null
            for (sample in batch) {
                val pose = sample.data
                input = motion.step(dt, pose.l, pose.r, chest,
                    sampleInterval = (sample.time - previousMs) * .001f).afterSample(input)
                previousMs = sample.time
            }
            punches += (input ?: motion.step(dt, latest.l, latest.r, chest, fresh = false)).strikes
        }
        return punches
    }

    @Test fun shortStrokesRemainDistinctAtDifferentTrackingAndDisplayRates() {
        val alternating = List(6) { it % 2 == 0 }
        val sameHand = List(6) { true }
        for (hz in rates) for (fps in rates) for (sides in listOf(alternating, sameHand)) {
            val punches = replay(hz, fps, sides, .15f)
            val label = "tracking ${hz}Hz, display ${fps}Hz"
            assertEquals(label, sides, punches.map { it.left })
            assertTrue(label, punches.all { it.part == Part.CHEST && it.type != Punch.DOUBLE })
        }
    }

    @Test fun handWobbleWithoutExtensionNeverScores() {
        for (fps in rates) assertTrue(replay(120, fps, List(6) { true }, .03f).isEmpty())
    }

    @Test fun twoImpactsInsideOneSceneFrameKeepTheirOrderThroughRetraction() {
        val motion = MotionDetector()
        fun read(l: Float, r: Float) = motion.step(.008f, HandPoint(-.06f, -.27f, l),
            HandPoint(.06f, -.27f, r), chest, reactNow = true)
        read(.30f, .30f)
        read(.36f, .33f)
        val first = read(.43f, .38f)
        val second = read(.45f, .45f).afterSample(first)
        val final = read(.41f, .44f).afterSample(second)
        assertEquals(listOf(true, false), final.strikes.map { it.left })
        assertTrue(final.strikes.none { it.type == Punch.DOUBLE })
    }

    @Test fun repeatedSdkObjectAndStaleQueueEntriesCannotReplay() {
        val queue = GloveSamples<Any>()
        val batch = mutableListOf<GloveSamples.Sample<Any>>()
        val latest = Any()
        queue.offer(Any(), 10L)
        queue.offer(latest, 150L)
        queue.offer(latest, 151L)
        queue.drain(batch, latest, 155L)
        assertEquals(listOf(latest), batch.map { it.data })
        queue.drain(batch, latest, 170L)
        assertTrue(batch.isEmpty())
    }
}
