package dev.naiquan

import com.pico.spatial.core.math.Vector3 as V
import org.junit.Assert.*
import org.junit.Test

class HandInputContinuityTest {
    @Test fun physicalAndDisplayedDepthAreInversesOutsideTheGuardPocket() {
        for (reach in listOf(.35f, .58f, .85f)) for (offset in listOf(0f, .08f, .26f, .34f)) {
            val pocket = .42f * reach
            var previous = -1f
            for (z in listOf(-.03f, .08f, pocket, reach * .65f, reach, reach + .28f)) {
                val displayed = GloveReach.displayDepth(z, reach, offset)
                assertTrue(displayed > previous)
                previous = displayed
                assertEquals(z, GloveReach.measuredDepth(displayed, reach, offset), .00001f)
                if (z <= pocket || offset == 0f) assertEquals(z, displayed, 0f)
                if (z >= reach) assertEquals(z + offset, displayed, .00001f)
            }
        }
    }

    @Test fun projectedSkinStillRequiresAimAndADashForARetreat() {
        val reach = .58f
        fun aim(extra: Float): PunchTarget {
            val spots = Array(Part.entries.size) { i ->
                val x = if (i == Part.BELLY.ordinal) 0f else .40f
                HandPoint(x, -.35f, GloveReach.measuredDepth(reach + .26f + extra, reach, .26f))
            }
            return PunchTarget(-.25f, reach + .27f + extra, 1f, skin = spots)
        }
        val glove = HandPoint(0f, -.35f, .49f)
        assertEquals(Part.BELLY, aim(0f).zone(glove, reach, false))
        assertNull(aim(0f).zone(glove.copy(x = -.31f), reach, false))
        assertNull(aim(0f).zone(glove.copy(y = .08f), reach, false))
        val retreat = aim(.27f)
        assertTrue(retreat.inDashRange(reach))
        assertNull(retreat.zone(glove, reach, false))
        assertEquals(Part.BELLY, retreat.zone(glove, reach, false, dash = true))
        assertNull(aim(.68f).zone(glove, reach, false, dash = true))
    }

    @Test fun aPolledPeakCanFollowAnEarlierCallbackInTheSameFrame() {
        val queue = GloveSamples<Any>()
        val batch = mutableListOf<GloveSamples.Sample<Any>>()
        val start = Any()
        val peak = Any()
        val back = Any()
        queue.offer(start, 100L)
        assertSame(peak, queue.preview(peak, 110L)?.data)
        queue.offer(back, 120L)
        queue.offer(peak, 121L) // Delayed delivery of the already polled object.
        queue.drain(batch, back, 124L)
        assertEquals(listOf(start, peak, back), batch.map { it.data })
        queue.drain(batch, peak, 128L)
        assertTrue(batch.isEmpty())
    }

    @Test fun clusteredBareHandInputKeepsTheWholeFreshWindowOnly() {
        val queue = GloveSamples<Any>(10)
        val samples = List(12) { Any() }
        val out = mutableListOf<GloveSamples.Sample<Any>>()
        samples.forEachIndexed { i, sample -> queue.offer(sample, 100L + i * 8L) }
        queue.offer(Any(), 180L) // A callback that raced a more recent read.
        queue.drain(out, samples.last(), 192L)
        assertEquals(samples.takeLast(10), out.map { it.data })
        queue.drain(out, samples.last(), 200L)
        assertTrue(out.isEmpty())
        queue.clear()
        queue.offer(samples.last(), 205L)
        queue.drain(out, samples.last(), 285L)
        assertTrue(out.isEmpty())
    }

    @Test fun aSingleOutlierMayReturnToAnOngoingStrokeButNotConfirmALargeJump() {
        val old = V(0f, 1.31f, -.25f)
        val spike = V(.27f, 1.28f, -.53f)
        val continued = V(0f, 1.31f, -.335f)
        assertTrue(continuesAfterSpike(old, spike, continued, 22L))
        assertTrue(continuesAfterSpike(old, spike, old, 22L))
        assertFalse(continuesAfterSpike(old, spike, continued, 5L))
        assertFalse(continuesAfterSpike(old, spike, continued, 60L))
        assertFalse(continuesAfterSpike(old, spike, V(.25f, 1.28f, -.52f), 22L))
        assertFalse(continuesAfterSpike(old, V(0f, 1.31f, -.41f), V(0f, 1.31f, -.385f), 22L))
    }

    @Test fun eitherFollowHandCanReturnButAnAlternatingSequenceNeedsBoth() {
        val l = HandPoint(-.10f, -.27f, .25f)
        val r = l.copy(x = .10f)
        for (mode in listOf(Follow.RUSH, Follow.TARGET)) {
            assertTrue(mode.returned(l, null, .58f, 1, false))
            assertTrue(mode.returned(null, r, .58f, 2, false))
            assertTrue(mode.returned(l, r.copy(z = .55f), .58f, 3, true))
            assertFalse(mode.returned(l, null, .58f, 2, false))
            assertFalse(mode.returned(l.copy(z = .55f), null, .58f, 1, false))
            assertFalse(mode.returned(l.copy(held = true), null, .58f, 1, false))
            assertFalse(mode.returned(l.copy(overKey = true), null, .58f, 1, false))
            assertFalse(mode.returned(l.copy(reacquired = true), null, .58f, 1, false))
        }
        assertFalse(Follow.SEQUENCE.returned(l, null, .58f, 1, false))
        assertFalse(Follow.SEQUENCE.returned(l, r, .58f, 3, false))
        assertFalse(Follow.SEQUENCE.returned(l, r.copy(z = .55f), .58f, 3, true))
        assertTrue(Follow.SEQUENCE.returned(l, r, .58f, 3, true))
    }

    @Test fun aSoloGloveKeepsTheRushRingAndMovingMarkSelectedAtRelease() {
        for (left in listOf(true, false)) {
            val detector = MotionDetector()
            val hand = HandPoint(if (left) -.07f else .07f, -.27f, .21f)
            val chest = PunchTarget(-.27f, 1f, 1f, ring = Part.CHEST, index = 0, lookingAtRing = true)
            fun frame(z: Float, mode: Follow, target: PunchTarget): Controls {
                val sample = hand.copy(z = z)
                val input = detector.step(.02f, if (left) sample else null, if (left) null else sample,
                    target, practice = mode, allowSingle = mode.eitherHand)
                assertTrue(input.tracked)
                return input
            }
            frame(.20f, Follow.RUSH, chest)
            val launch = frame(.24f, Follow.RUSH, chest)
            assertTrue(launch.pending)
            val next = chest.copy(ring = Part.HEAD, index = 1)
            val hit = frame(.31f, Follow.RUSH, next).afterSample(launch)
            val rush = frame(.37f, Follow.RUSH, next).afterSample(hit).strikes.single()
            assertEquals(0, rush.ring)
            assertEquals(left, rush.left)

            detector.clear()
            val world = V(.23f, 1.28f, -.92f)
            val spot = chest.copy(index = -1, lookingAtRing = false, movingSpot = hand.copy(worldPosition = world))
            repeat(31) { frame(.21f, Follow.TARGET, spot) }
            frame(.26f, Follow.TARGET, spot)
            val moved = spot.copy(ring = Part.HEAD, movingSpot = hand.copy(y = .08f))
            val charged = listOf(.31f, .36f, .42f, .47f).flatMap {
                frame(it, Follow.TARGET, moved).strikes
            }.single()
            assertEquals(left, charged.left)
            assertTrue(charged.targetHit && charged.heavy)
            assertEquals(Part.CHEST, charged.part)
            assertEquals(Strike.Mark(world.x, world.y, world.z), charged.mark)
        }
    }
}
