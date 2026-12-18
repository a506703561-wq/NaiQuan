package dev.naiquan

import org.junit.Assert.*
import org.junit.Test

class GloveTrackingTest {
    @Test fun gripHysteresisAndDeliberateRelease() {
        val grip = GloveGrip()
        grip.read(1.2f, 1.38f, 1.42f, 100L)
        assertTrue(grip.closed)
        assertFalse(grip.open)
        grip.read(1.2f, 1.55f, 1.55f, 120L)
        assertTrue(grip.closed)
        grip.read(1.7f, 1.64f, 1.64f, 140L)
        assertTrue(grip.closed)
        grip.read(1.8f, 1.8f, 1.8f, 150L)
        assertTrue(grip.open)
        assertFalse(grip.closed)
        grip.read(1.56f, 1.56f, 1.56f, 160L)
        assertTrue(grip.open)
        grip.read(null, 1.8f, 1.8f, 170L)
        assertFalse(grip.open)
        assertFalse(grip.closed)
    }

    @Test fun missingFingersCanOnlyPreserveAnExistingFistBriefly() {
        val grip = GloveGrip()
        grip.read(1.1f, null, null, 100L)
        assertFalse(grip.closed)
        grip.read(null, 1.2f, null, 110L)
        assertTrue(grip.closed)
        grip.read(null, null, null, 189L)
        assertTrue(grip.closed)
        grip.read(null, null, null, 190L)
        assertFalse(grip.closed)
        grip.read(1.8f, null, 1.8f, 200L)
        assertFalse(grip.open)
        grip.read(null, null, 1.1f, 210L)
        assertTrue(grip.closed)
        grip.reset()
        grip.read(null, null, null, 220L)
        assertFalse(grip.closed)
        assertFalse(grip.open)
    }

    @Test fun fastHandBridgesOneUncertainFingerButNeverAnOpenPalm() {
        val grip = GloveGrip()
        grip.read(1.2f, 1.3f, 1.3f, 100L)
        grip.read(null, 1.77f, null, 160L, fast = true)
        assertTrue(grip.closed)
        grip.read(null, 1.77f, null, 165L, fast = true)
        assertFalse(grip.closed)
        grip.read(1.2f, 1.3f, 1.3f, 200L)
        grip.read(1.8f, 1.8f, 1.8f, 210L, fast = true)
        assertTrue(grip.open)
        assertFalse(grip.closed)
    }

    @Test fun leadIsLimitedInDistanceAndFadesBetweenThirtyAndSixtyMilliseconds() {
        fun offset(distance: Float, age: Long) = distance * gloveLead(distance, 20L, age)
        assertEquals(.026f, offset(.04f, 0L), .00001f)
        assertEquals(.050f, offset(.04f, 30L), .00001f)
        assertEquals(.050f * 2f / 3f, offset(.04f, 40L), .00001f)
        assertEquals(.052f, offset(.18f, 0L), .00001f)
        assertEquals(.052f, offset(.18f, 30L), .00001f)
        assertEquals(.052f / 3f, offset(.18f, 50L), .00001f)
        assertEquals(0f, offset(.18f, 60L), 0f)
        assertEquals(0f, offset(.18f, 79L), 0f)
        assertEquals(0f, offset(.18f, 80L), 0f)
    }

    @Test fun leadUsesThePreviousVelocityOnlyWhileTheHandStillDrivesForward() {
        fun offset(previous: Float) = .08f * gloveLead(.08f, 20L, 0L, previous)
        assertEquals(.075f, offset(4f), .00001f)
        assertEquals(offset(0f), offset(-4f), .00001f)
        assertTrue(offset(8f) < offset(0f))
    }

    @Test fun latePreviewDoesNotConsumeOrDuplicateTheNextMeasuredSample() {
        val queue = GloveSamples<Any>()
        val out = mutableListOf<GloveSamples.Sample<Any>>()
        val first = Any()
        val peak = Any()
        queue.offer(first, 100L)
        queue.offer(peak, 115L)
        assertSame(peak, queue.preview(peak, 120L)?.data)
        assertNull(queue.preview(peak, 155L))
        queue.drain(out, peak, 156L)
        assertEquals(listOf(first, peak), out.map { it.data })
        assertNull(queue.preview(peak, 157L))
        queue.drain(out, peak, 158L)
        assertTrue(out.isEmpty())
    }

    @Test fun leadRejectsNoiseOutliersAndUnusableIntervals() {
        for (d in listOf(0f, .006f, .30f, Float.NaN, Float.POSITIVE_INFINITY))
            assertEquals(0f, gloveLead(d, 20L, 0L), 0f)
        for (span in listOf(0L, 4L, 49L))
            assertEquals(0f, gloveLead(.04f, span, 0L), 0f)
        assertEquals(0f, gloveLead(.01f, 40L, 0L), 0f)
    }

    @Test fun pollingAndCallbacksKeepDistinctSamplesInOrderWithoutReplaying() {
        data class Frame(val z: Float)
        val queue = GloveSamples<Frame>()
        val out = mutableListOf<GloveSamples.Sample<Frame>>()
        val start = Frame(.30f)
        val peak = Frame(.52f)
        val back = start.copy()
        queue.drain(out, start, 100L)
        assertSame(start, out.single().data)
        queue.offer(start, 102L)
        queue.offer(peak, 115L)
        queue.offer(peak, 116L)
        queue.offer(back, 130L)
        val still = back.copy()
        queue.offer(still, 145L)
        queue.drain(out, still, 146L)
        assertEquals(listOf(115L, 130L, 145L), out.map { it.time })
        assertSame(peak, out[0].data)
        assertSame(back, out[1].data)
        assertSame(still, out[2].data)
        queue.drain(out, still, 155L)
        assertTrue(out.isEmpty())
    }

    @Test fun expiredSamplesStayExpiredUntilANewCaptureOrReset() {
        val queue = GloveSamples<Any>()
        val out = mutableListOf<GloveSamples.Sample<Any>>()
        val old = Any()
        val fresh = Any()
        queue.offer(old, 100L)
        queue.offer(fresh, 101L)
        queue.drain(out, fresh, 180L)
        assertSame(fresh, out.single().data)
        queue.offer(old, 190L)
        queue.drain(out, old, 270L)
        assertTrue(out.isEmpty())
        queue.drain(out, old, 275L)
        assertTrue(out.isEmpty())
        queue.offer(fresh, 280L)
        queue.clear()
        queue.drain(out, fresh, 300L)
        assertEquals(300L, out.single().time)
    }

    @Test fun backlogIsBoundedAndPreservesNewestSamples() {
        val queue = GloveSamples<Any>()
        val out = mutableListOf<GloveSamples.Sample<Any>>()
        val frames = List(9) { Any() }
        frames.forEachIndexed { index, frame -> queue.offer(frame, 100L + index * 6L) }
        queue.drain(out, frames.last(), 150L)
        assertEquals(frames.takeLast(6), out.map { it.data })
    }

    @Test fun mergingRetainsPunchOrderButOnlyTheLatestGuardPose() {
        val jab = Strike(Punch.JAB, Part.BELLY, true)
        val cross = Strike(Punch.CROSS, Part.HEAD, false)
        val a = Controls(listOf(jab), leftGuard = true)
        val b = Controls(listOf(cross), rightGuard = true)
        val merged = b.afterSample(a)
        assertEquals(listOf(jab, cross), merged.strikes)
        assertTrue(merged.rightGuard)
        assertFalse(merged.leftGuard)
        assertTrue(Controls(tracked = false).afterSample(merged).strikes.isEmpty())
    }
}
