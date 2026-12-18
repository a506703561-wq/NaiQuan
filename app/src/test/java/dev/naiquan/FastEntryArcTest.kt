package dev.naiquan

import com.pico.spatial.core.math.Vector3
import org.junit.Assert.*
import org.junit.Test

/** Replay measured segments only. Fight logs have contact deltas, not a per-frame pose trace. */
class FastEntryArcTest {
    private val chest = PunchTarget(-.27f, 1f, 1f)

    private fun sample(d: MotionDetector, p: HandPoint?, left: Boolean = true, dt: Float = .012f,
                       mode: Follow = Follow.NONE, allow: Boolean = true, arc: Punch? = null,
                       cueLeft: Boolean? = left, immediate: Boolean = true): List<Strike> =
        d.step(dt, if (left) p else null, if (left) null else p, chest,
            practice = mode, allowSingle = true, reactNow = immediate, allowStrike = allow,
            arcCue = arc, arcCueLeft = cueLeft).strikes

    @Test fun lastFewCentimetresOnReentryNeedTwoRealSamplesAndOneReturnPerHit() {
        for (left in listOf(true, false)) for (kind in listOf(Punch.HOOK, Punch.UPPER))
            for (mode in listOf(Follow.NONE, Follow.SEQUENCE)) {
                val d = MotionDetector()
                val sign = if (left) -1f else 1f
                val entry = HandPoint(sign * .054f, -.29f, .48f)
                val end = if (kind == Punch.HOOK) entry.copy(x = sign * .01f, y = -.28f)
                    else entry.copy(y = -.246f)
                assertTrue(sample(d, null, left, mode = mode).isEmpty())
                assertTrue(sample(d, entry.copy(reacquired = true), left, mode = mode).isEmpty())
                val hits = listOf(end, end, end, entry, end, end).flatMap {
                    sample(d, it, left, mode = mode)
                }
                assertEquals(listOf(kind, kind), hits.map { it.motionType })
                assertTrue(hits.all { it.left == left && it.part == Part.CHEST && !it.heavy })
            }
    }

    @Test fun aReacquiredCountdownSampleCanStartButCannotFinishAnArc() {
        val d = MotionDetector()
        val entry = HandPoint(-.19f, -.27f, .47f)
        val mode = Follow.SEQUENCE
        assertTrue(sample(d, entry.copy(x = -.29f), mode = mode, allow = false).isEmpty())
        assertTrue(sample(d, entry.copy(reacquired = true), mode = mode, allow = false).isEmpty())
        val hit = sample(d, entry.copy(x = -.135f), mode = mode).single()
        assertEquals(Punch.HOOK, hit.motionType)
        assertEquals(.055f, hit.measuredInward, .0001f)
    }

    @Test fun shortOcclusionCanBridgeOnlyMatchingMeasuredArcs() {
        fun replay(kind: Punch, lost: Float, advance: Float, reset: Boolean = false): List<Strike> {
            val d = MotionDetector()
            val origin = HandPoint(-.20f, -.39f, .42f)
            fun at(offset: Float) = if (kind == Punch.HOOK) origin.copy(x = origin.x + offset)
                else origin.copy(x = -.06f, y = origin.y + offset)
            assertTrue(sample(d, at(0f)).isEmpty())
            assertTrue(sample(d, at(.03f)).isEmpty())
            assertTrue(sample(d, at(.03f).copy(held = true), dt = lost).isEmpty())
            return sample(d, at(.03f + advance).copy(reacquired = reset))
        }
        for (kind in listOf(Punch.HOOK, Punch.UPPER)) {
            assertEquals(kind, replay(kind, .04f, .19f).single().motionType)
            assertTrue(replay(kind, .04f, -.12f).isEmpty())
            assertTrue(replay(kind, .04f, .19f, reset = true).isEmpty())
            assertTrue(replay(kind, .04f, .29f).isEmpty())
            assertTrue(replay(kind, .08f, .19f).isEmpty())
        }
    }

    @Test fun sparseRealSwingsAndBunchedReportsSurviveWhileJumpsDoNot() {
        val edge = HandPoint(-.19f, -.27f, .47f)
        fun swipe(length: Float, interval: Float): List<Strike> {
            val d = MotionDetector()
            sample(d, edge)
            return sample(d, edge.copy(x = edge.x + length), dt = interval)
        }
        assertEquals(Punch.HOOK, swipe(.38f, .040f).single().motionType)
        assertEquals(Punch.HOOK, swipe(.11f, .008f).single().motionType)
        assertTrue(swipe(.14f, .008f).isEmpty())
        assertTrue(swipe(.44f, .040f).isEmpty())
        assertTrue(swipe(.38f, .09f).isEmpty())
    }

    @Test fun aDipOrOutwardWindUpDoesNotEraseTheTightTurnAtContact() {
        for (kind in listOf(Punch.HOOK, Punch.UPPER)) {
            val d = MotionDetector()
            val start = HandPoint(-.12f, -.27f, .20f)
            val turn = if (kind == Punch.HOOK) start.copy(x = -.22f, z = .305f)
                else start.copy(y = -.37f, z = .305f)
            val end = if (kind == Punch.HOOK) turn.copy(x = -.15f, z = .36f)
                else turn.copy(y = -.30f, z = .36f)
            val hit = listOf(start, turn, end).flatMap { sample(d, it, dt = .02f) }.single()
            assertEquals(kind, hit.motionType)
            assertTrue(hit.matchesArrow(kind))
            assertEquals(.07f, if (kind == Punch.HOOK) hit.measuredInward else hit.measuredLift, .0001f)
        }
    }

    @Test fun anEarlyContactCanFinishTurningOnTheNextMeasuredTickOfTheNamedArc() {
        val start = HandPoint(-.16f, -.31f, .30f)
        val first = start.copy(x = -.14f, y = -.30f, z = .405f)
        for (kind in listOf(Punch.UPPER, Punch.HOOK)) {
            val d = MotionDetector()
            fun read(p: HandPoint) = sample(d, p, mode = Follow.SEQUENCE, arc = kind, immediate = false)
            assertTrue(read(start).isEmpty())
            assertTrue(read(first).isEmpty())
            val end = if (kind == Punch.HOOK) first.copy(x = -.08f, z = .416f)
                else first.copy(y = -.24f, z = .416f)
            val hit = read(end).single()
            assertTrue(hit.matchesArrow(kind))
            assertEquals(.012f, hit.contactDelay, .0001f)
            assertEquals(.105f, hit.dz, .0001f)
            assertTrue(read(end).isEmpty())
            assertTrue(read(start).isEmpty())
        }
    }

    @Test fun aMatchingCueTheWrongHandAndLastTicksAreNeverDelayed() {
        for (arc in listOf(Punch.UPPER, Punch.HOOK, Punch.CROSS, null)) {
            val d = MotionDetector()
            val start = HandPoint(-.16f, -.31f, .30f)
            val end = if (arc == Punch.UPPER) start.copy(y = -.22f, z = .41f) else start.copy(z = .41f)
            val hits = listOf(start, end).flatMap {
                sample(d, it, mode = Follow.SEQUENCE, arc = arc, cueLeft = arc != Punch.HOOK, immediate = false)
            }
            assertEquals(0f, hits.single().contactDelay, 0f)
        }
    }

    @Test fun headMotionRetractionAndAnExpiredCueCannotRescueAStraight() {
        val first = HandPoint(-.14f, -.30f, .405f, worldPosition = Vector3(-.14f, 1.24f, -.405f),
            worldForward = Vector3(0f, 0f, -1f))
        for (end in listOf(first.copy(y = -.21f), first.copy(y = -.21f, z = .36f), null)) {
            val d = MotionDetector()
            fun read(p: HandPoint, expired: Boolean = false) =
                d.step(.012f, p, null, chest, practice = Follow.SEQUENCE, allowSingle = true,
                    finishOnly = expired, arcCue = Punch.UPPER, arcCueLeft = true).strikes
            assertTrue(read(first.copy(z = .30f, worldPosition = Vector3(-.14f, 1.24f, -.30f))).isEmpty())
            assertTrue(read(first).isEmpty())
            if (end != null) assertFalse(read(end).single().matchesArrow(Punch.UPPER))
            else assertTrue(read(first.copy(y = -.21f), expired = true).isEmpty())
        }
    }
}
