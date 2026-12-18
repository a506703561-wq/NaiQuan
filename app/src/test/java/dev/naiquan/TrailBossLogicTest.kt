package dev.naiquan

import org.junit.Assert.*
import org.junit.Test

class TrailBossLogicTest {
    private val chest = Strike(Punch.JAB, Part.CHEST, true)
    private val belly = Strike(Punch.HOOK, Part.BELLY, false)

    @Test fun everyBossOffersReadableClassicAndRingCountersAndDeterministicVariation() {
        for (kind in TrailBoss.entries) {
            val book = mutableSetOf<List<Threat>>()
            val colors = mutableSetOf<ReadRing>()
            val hands = mutableSetOf<Guard>()
            for (seed in 1..12) {
                val a = TrailBossLogic(kind, seed)
                val b = TrailBossLogic(kind, seed)
                for (i in 0 until 15) {
                    val hp = 1f - i / 15f
                    val angry = i % 2 == 0
                    val moves = a.volley(hp, angry)
                    val replay = b.volley(hp, angry)
                    assertEquals(moves, replay)
                    assertTrue(moves.size in 2..6)
                    book.add(moves)
                    for ((j, t) in moves.withIndex()) {
                        a.announce(t)
                        b.announce(replay[j])
                        val color = requireNotNull(a.signal)
                        colors.add(color)
                        hands.add(t.guard)
                        assertEquals(a.seconds, b.seconds, 0f)
                        assertEquals(a.signal, b.signal)
                        assertTrue(a.seconds in .82f..2.11f)
                        assertTrue(t.guard in listOf(Guard.LEFT, Guard.RIGHT, Guard.BOTH))
                        assertNotEquals(Dodge.NONE, t.dodge)
                        assertTrue(t.open == Part.BELLY || t.open == Part.CHEST)
                        assertEquals(if (j == moves.lastIndex) ReadRing.HIT else ReadRing.EVADE, color)
                        if (color == ReadRing.HIT) assertTrue(a.seconds >= 1.2f)
                        val index = requireNotNull(a.castIndex)
                        assertEquals(index == 2, color == ReadRing.HIT)
                        assertEquals(t.label.startsWith("里香"), a.rikaAssist)
                        if (kind != TrailBoss.ECHO) assertFalse(a.rikaAssist)
                        when (kind) {
                            TrailBoss.ORBIT -> {
                                val move = listOf("苍", "赫", "双星")[index]
                                assertTrue(t.label.startsWith(move))
                                if (move == "双星") {
                                    assertFalse(t.hug)
                                    assertEquals(0, t.violetBeat)
                                }
                            }
                            TrailBoss.RIFT -> assertTrue(t.label.startsWith(listOf("捌", "解", "交错")[index]))
                            TrailBoss.ECHO -> if (color == ReadRing.HIT)
                                assertEquals("术式间隙", t.label)
                        }
                        if (t.hug) {
                            assertTrue(t.label.contains("抱"))
                            assertEquals(ReadRing.EVADE, color)
                            assertEquals(Dodge.DUCK, t.dodge)
                        }
                    }
                }
                assertEquals(3, a.phase)
            }
            assertEquals(setOf(ReadRing.HIT, ReadRing.EVADE), colors)
            assertEquals(setOf(Guard.LEFT, Guard.RIGHT, Guard.BOTH), hands)
            assertTrue("$kind: identical sequences", book.size > 5)
        }
    }

    @Test fun orbitNeverRewardsHittingTheSameHeightOrMissing() {
        val boss = TrailBossLogic(TrailBoss.ORBIT, 99)
        assertEquals(1f, boss.hit(chest, false), 0f)
        assertEquals(1f, boss.hit(belly.copy(part = null), false), 0f)
        assertEquals(1f, boss.hit(belly.copy(guardAtContact = true), false), 0f)
        assertEquals(1f, boss.hit(chest, false), 0f)
        assertEquals(1.36f, boss.hit(belly, false), 0f)
        assertEquals(1f, boss.hit(belly, false), 0f)
        assertEquals(1.36f, boss.hit(chest, false), 0f)
    }

    @Test fun splitIsCommittedOnlyWhenShownAndCounterCanBeSpentOnce() {
        val boss = TrailBossLogic(TrailBoss.ORBIT, 5)
        val normal = boss.volley(.501f, false)
        normal.forEach { boss.announce(it); assertFalse(boss.split) }
        boss.volley(.50f, true) // interrupted before the first attack could be shown
        assertEquals(2, boss.phase)
        val split = boss.volley(.20f, false).first()
        boss.announce(split)
        assertTrue(boss.split)
        assertEquals(3, boss.phase)
        assertTrue(boss.seconds >= 2f)
        assertEquals(ReadRing.EVADE, boss.signal)
        assertEquals(Dodge.DUCK, split.dodge)
        assertEquals(Guard.BOTH, split.guard)
        boss.defend(split, block = false, dodged = true, perfect = false)
        assertFalse(boss.split)
        assertEquals(1f, boss.hit(chest.copy(part = null), false), 0f)
        assertEquals(1.55f, boss.hit(chest, false), 0f)
        assertEquals(1f, boss.hit(chest, false), 0f)
        repeat(5) {
            boss.volley(.20f, true).forEach { boss.announce(it); assertFalse(boss.split) }
        }
        assertEquals(3, boss.phase)
    }

    @Test fun strayOrCancelledBeatsCannotAcquireBossRules() {
        val boss = TrailBossLogic(TrailBoss.ORBIT, 55)
        val t = boss.volley(.4f, false).first()
        for (other in listOf(t.copy(), t.copy(rope = true), t.copy(rage = true))) {
            boss.announce(other)
            assertNull(boss.signal)
            assertNull(boss.castIndex)
            assertEquals(0f, boss.seconds, 0f)
            assertFalse(boss.split)
        }
        boss.announce(t)
        assertTrue(boss.split)
        assertEquals(1.55f, boss.hit(belly, interrupt = true), 0f)
        assertFalse(boss.split)
        assertNull(boss.signal)
        boss.volley(.27f, false)
        boss.announce(t)
        assertNull(boss.signal)
    }

    @Test fun riftPenalizesOnlyFollowingMissesAndDefensiveTimingRepairsTheStack() {
        val boss = TrailBossLogic(TrailBoss.RIFT, 7)
        fun respond(block: Boolean = false, slip: Boolean = false, perfect: Boolean = false): Float {
            val moves = boss.volley(.63f, false)
            val t = moves.first()
            boss.announce(t)
            assertEquals(ReadRing.EVADE, boss.signal)
            return boss.defend(t, block, slip, perfect)
        }
        assertEquals(1f, respond(), 0f)
        assertEquals(1.12f, respond(), .0001f)
        assertEquals(1.24f, respond(), .0001f)
        assertEquals(1.36f, respond(), .0001f)
        assertEquals(3, boss.cracks)
        assertEquals(1f, respond(block = true), 0f)
        assertEquals(3, boss.cracks)
        assertEquals(1f, respond(slip = true), 0f)
        assertEquals(0, boss.cracks)
        assertEquals(1.5f, boss.hit(belly, false), .0001f)
        assertEquals(1f, boss.hit(belly, false), 0f)
        respond()
        respond()
        boss.announce(boss.volley(.5f, false).last())
        assertEquals(ReadRing.HIT, boss.signal)
        boss.hit(chest, interrupt = true)
        assertEquals(1, boss.cracks)
        respond(block = true, perfect = true)
        assertEquals(0, boss.cracks)
        assertEquals(1.30f, boss.hit(chest, false), .0001f)
    }

    @Test fun echoReplaysRealHandOrderAndCompressedTimingAndFreezesTheAnnouncedPattern() {
        val boss = TrailBossLogic(TrailBoss.ECHO, 7)
        boss.hit(chest, false, 1f)
        boss.hit(belly, false, 1.2f)
        boss.hit(chest, false, 2.3f)
        val first = boss.volley(.9f, false)
        assertEquals(listOf(Guard.RIGHT, Guard.LEFT), first.take(2).map { it.guard })
        boss.announce(first.first())
        assertEquals(Dodge.DUCK, first.first().dodge)
        assertEquals(ReadRing.EVADE, boss.signal)
        val short = boss.seconds
        boss.hit(belly, false, 3f)
        boss.announce(first[1])
        assertEquals(ReadRing.EVADE, boss.signal)
        assertEquals(Dodge.LEAN, first[1].dodge)
        assertTrue(boss.seconds > short + .2f)
        val next = boss.volley(.55f, false)
        assertEquals(listOf(Guard.RIGHT, Guard.LEFT, Guard.RIGHT), next.take(3).map { it.guard })
        assertEquals(2, boss.phase)
        boss.hit(chest.copy(type = Punch.DOUBLE), false, 3.9f)
        val pair = boss.volley(.2f, true)[2]
        boss.announce(pair)
        assertEquals(Guard.BOTH, pair.guard)
        assertEquals(ReadRing.EVADE, boss.signal)
        assertEquals(Dodge.DUCK, pair.dodge)
        assertEquals(3, boss.phase)
    }

    @Test fun echoGroupsStraightVariantsAndRewardsSwitchingThePunchArc() {
        val boss = TrailBossLogic(TrailBoss.ECHO, 2)
        assertEquals(1f, boss.hit(chest, false), 0f)
        assertEquals(1f, boss.hit(chest.copy(type = Punch.CROSS, left = false), false), 0f)
        assertEquals(.84f, boss.hit(chest.copy(type = Punch.RAPID), false), 0f)
        assertTrue(boss.echoRead)
        assertEquals(1.32f, boss.hit(belly, false), 0f)
        assertFalse(boss.echoRead)
        assertEquals(1.32f, boss.hit(belly.copy(type = Punch.UPPER), false), 0f)
    }

    @Test fun rikaGetsASingleDefensibleSlotAndCannotReplaceTheRecordedHandSequence() {
        val guarded = mutableSetOf<Guard>()
        for (seed in 1..12) {
            val boss = TrailBossLogic(TrailBoss.ECHO, seed)
            boss.hit(chest, false, 1f)
            boss.hit(belly, false, 1.25f)
            boss.hit(chest, false, 2f)
            var gap = 0
            var assists = 0
            var previous: Guard? = null
            repeat(12) { round ->
                val half = round >= 6
                val moves = boss.volley(if (half) .25f else .9f, true)
                assertTrue(moves.size in 2..6)
                val expected = if (half) listOf(Guard.LEFT, Guard.RIGHT, Guard.LEFT)
                    else listOf(Guard.RIGHT, Guard.LEFT)
                assertEquals(expected, moves.filter { it.label.startsWith("复制") }.map { it.guard })
                assertEquals(if (gap >= (if (half) 3 else 5)) 1 else 0,
                    moves.count { it.label.startsWith("里香") })
                for ((i, t) in moves.withIndex()) {
                    boss.announce(t)
                    val signal = requireNotNull(boss.signal)
                    if (boss.rikaAssist) {
                        assertEquals(0, i)
                        assertTrue(boss.seconds >= 1.3f)
                        assertTrue(t.guard == Guard.LEFT || t.guard == Guard.RIGHT)
                        assertEquals(Dodge.LEAN, t.dodge)
                        assertEquals(ReadRing.EVADE, signal)
                        assertFalse("挡" in t.label)
                        assertNotEquals(previous, t.guard)
                        guarded.add(t.guard)
                        previous = t.guard
                        assists++
                        gap = 0
                    } else gap++
                    // This test keeps the original recorded hand sequence
                    // by blocking the finisher in classic controls.
                    boss.defend(t, signal == ReadRing.HIT, signal == ReadRing.EVADE, true)
                    assertFalse(boss.rikaAssist)
                    assertNull(boss.signal)
                }
            }
            assertTrue(assists >= 5)
        }
        assertEquals(setOf(Guard.LEFT, Guard.RIGHT), guarded)
    }

    @Test fun unannouncedAndDiscardedCuesDoNotSpendOrAdvanceRikasInterval() {
        val boss = TrailBossLogic(TrailBoss.ECHO, 8)
        repeat(3) {
            val first = boss.volley(.9f, false).first()
            boss.announce(first)
            boss.announce(first)
            assertFalse(boss.rikaAssist)
        }
        repeat(5) {
            val t = boss.volley(.51f, false).first()
            assertFalse(t.label.startsWith("里香"))
            boss.announce(t.copy())
            assertNull(boss.signal)
        }
        val discarded = boss.volley(.5f, false).first()
        val assist = boss.volley(.5f, false).first()
        assertTrue(discarded.label.startsWith("里香"))
        boss.announce(discarded)
        assertFalse(boss.rikaAssist)
        boss.announce(assist)
        assertTrue(boss.rikaAssist)
        assertEquals(ReadRing.EVADE, boss.signal)
        assertEquals(Dodge.LEAN, assist.dodge)
        boss.hit(chest, interrupt = true)
        assertFalse(boss.rikaAssist)
        assertFalse(boss.volley(.2f, true).first().label.startsWith("里香"))
    }
}
