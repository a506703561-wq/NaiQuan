package dev.naiquan

import com.pico.spatial.core.math.Vector3
import org.junit.Assert.*
import org.junit.Test

/** Head-relative metres. Replay measured glove samples, including the return, through the real detector. */
class CompactArcTest {
    private fun sample(detector: MotionDetector, p: HandPoint, left: Boolean, dt: Float,
                       reach: Float = .58f, mode: Follow = Follow.NONE, immediate: Boolean = false) =
        detector.step(dt, p.takeIf { left }, p.takeUnless { left }, PunchTarget(-.27f, reach + .40f, 1f),
            reach = reach, practice = mode, allowSingle = true, reactNow = immediate).strikes

    @Test fun shortBentElbowStrokesWorkInCombatAndOnTheNamedHandWithSparseSamples() {
        for (left in listOf(true, false)) for (reach in listOf(.43f, .58f, .78f))
            for (mode in listOf(Follow.NONE, Follow.SEQUENCE)) for (kind in listOf(Punch.HOOK, Punch.UPPER)) {
                val detector = MotionDetector()
                val sign = if (left) -1f else 1f
                val travel = (.11f * reach).coerceIn(.056f, .08f)
                val start = if (kind == Punch.HOOK) HandPoint(.16f * sign, -.27f, reach * .475f)
                    else HandPoint(.08f * sign, -.35f, reach * .50f)
                val end = if (kind == Punch.HOOK) start.copy(x = start.x - travel * sign, y = -.253f)
                    else start.copy(y = start.y + travel, z = start.z - .006f)
                // A 25 Hz camera may capture the entire outward stroke in a single tick.
                val hit = listOf(start, end, start).flatMap {
                    sample(detector, it, left, .04f, reach, mode)
                }.single()
                assertEquals(kind, hit.motionType)
                assertEquals(left, hit.left)
                assertEquals(Part.CHEST, hit.part)
                assertFalse(hit.heavy)
            }
    }

    @Test fun theFirstSampleOfAQuickReversalIsNotLostAfterACompactUppercut() {
        for (left in listOf(true, false)) {
            val detector = MotionDetector()
            val hits = listOf(-.355f, -.32f, -.286f, -.318f, -.351f, -.318f, -.285f, -.285f, -.285f)
                .flatMap { y -> sample(detector, HandPoint(if (left) -.09f else .09f, y, .30f),
                    left, .014f, immediate = true) }
            assertEquals(listOf(Punch.UPPER, Punch.UPPER), hits.map { it.type })
            assertTrue(hits.all { it.part == Part.CHEST && it.left == left })
        }
    }

    @Test fun returningDuringPowerSamplingRearmsTheGloveEvenIfTheReturnIsFartherForward() {
        for (kind in listOf(Punch.UPPER, Punch.HOOK)) {
            val detector = MotionDetector()
            val home = if (kind == Punch.UPPER) HandPoint(-.09f, -.35f, .31f)
                else HandPoint(-.16f, -.27f, .31f)
            val end = if (kind == Punch.UPPER) home.copy(y = -.285f, z = .305f)
                else home.copy(x = -.095f, z = .305f)
            val hits = listOf(home, end, home, end, home).flatMap {
                sample(detector, it, true, .02f)
            }
            assertEquals(listOf(kind, kind), hits.map { it.type })
        }
    }

    @Test fun fastAlternatingShortHooksCanCompleteTheCombinationWithoutPhantomRepeats() {
        val detector = MotionDetector()
        val target = PunchTarget(-.27f, 1f, 1f)
        val hits = mutableListOf<Strike>()
        for (left in listOf(true, false, true)) {
            for (x in listOf(.16f, .13f, .097f, .10f, .096f, .13f, .16f)) {
                val l = HandPoint(if (left) -x else -.16f, -.27f, .28f)
                val r = HandPoint(if (left) .16f else x, -.27f, .28f)
                hits += detector.step(.012f, l, r, target).strikes
            }
        }
        assertEquals(listOf(true, false, true), hits.map { it.left })
        assertTrue(hits.all { it.type == Punch.HOOK && it.part == Part.CHEST })
        val chain = Chain()
        val combos = hits.map { chain.tick(.084f); chain.strike(it) }
        assertEquals(listOf(null, null, "摇头晃脑"), combos)
    }

    @Test fun aMeasuredDiagonalCanStillAnswerACueAfterEarlyStraightContact() {
        for (left in listOf(true, false)) for (kind in listOf(Punch.UPPER, Punch.HOOK)) {
            val detector = MotionDetector()
            val sign = if (left) -1f else 1f
            val start = HandPoint(sign * .14f, -.34f, .26f)
            val end = if (kind == Punch.HOOK) start.copy(x = sign * .076f, z = .403f)
                else start.copy(y = -.28f, z = .403f)
            val hit = listOf(start, end).flatMap {
                sample(detector, it, left, .035f, mode = Follow.SEQUENCE)
            }.single()
            assertTrue(hit.motionType.isStraight)
            assertTrue(hit.follows(kind))
            assertFalse(hit.follows(if (kind == Punch.HOOK) Punch.UPPER else Punch.HOOK))
        }
    }

    @Test fun smallWobblesOutwardResetsAndHeadMotionCannotSupplyAnArc() {
        val start = HandPoint(-.09f, -.34f, .31f)
        val fixed = start.copy(worldPosition = Vector3(-.09f, 1.2f, -.31f),
            worldForward = Vector3(0f, 0f, -1f))
        val paths = listOf(
            List(30) { i -> if (i % 2 == 0) start else start.copy(x = -.058f, y = -.305f) },
            listOf(start, start.copy(x = -.18f)),
            listOf(start, start.copy(y = -.44f)),
            listOf(fixed, fixed.copy(x = -.015f)),
            listOf(fixed, fixed.copy(y = -.225f)),
            listOf(start, start.copy(y = -.22f, reacquired = true)),
            listOf(start, start.copy(x = -.008f, closed = false, openPalm = true))
        )
        for (path in paths) {
            val detector = MotionDetector()
            assertTrue(path.flatMap { sample(detector, it, true, .016f, immediate = true) }.isEmpty())
        }
    }
}
