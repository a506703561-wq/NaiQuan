package dev.naiquan

import org.junit.Assert.*
import org.junit.Test

/** Run through the actual battle clock, queue and input path. No boss state is
 * set by the tests, even when crossing the split threshold. */
class TrailBossFightTest {
    private val idle = Controls()

    private fun ready(kind: TrailBoss, seed: Int = 77, rings: Boolean = true,
                      items: Set<TrailItem> = emptySet()): Fight {
        val node = TrailNode(4, 1, TrailKind.BOSS, kind.level, seed, kind)
        val match = TrailMatch(node, TrailBuild(items), 100, 0)
        return Fight(kind.level, seed = seed, trail = match, readRings = rings).apply {
            step(bout.intro, idle)
            assertEquals(Phase.FIGHT, phase)
            assertEquals(kind, bossLogic?.kind)
            assertEquals(match.maxEnemyHp, enemyHp, .001f)
        }
    }

    @Test fun everyBossShowsADodgeableVolleyThenAcceptsEitherOrdinaryHand() {
        for (kind in TrailBoss.entries) for (left in listOf(true, false)) {
            val f = ready(kind, items = setOf(TrailItem.BELL))
            val boss = requireNotNull(f.bossLogic)
            f.waitFor { qte > 0f }
            var dodges = 0
            while (f.readRing == ReadRing.EVADE && dodges < 6) {
                assertNotEquals(Dodge.NONE, f.dodge)
                val slip = Controls(duck = f.dodge == Dodge.DUCK, lean = f.dodge == Dodge.LEAN)
                f.waitFor(slip) { qte == 0f }
                assertEquals(ReadRing.EVADE, f.readSuccess)
                dodges++
                assertEquals(3f * minOf(dodges, 3), requireNotNull(f.power).shield, 0f)
                f.waitFor { qte > 0f }
            }
            assertTrue(dodges in 1..5)
            assertEquals(ReadRing.HIT, f.readRing)
            assertEquals(2, boss.castIndex)
            assertTrue(f.qte >= 1.2f)
            val before = f.enemyHp
            val ordinary = Strike(if (left) Punch.JAB else Punch.CROSS, requireNotNull(f.readPart), left)
            f.step(.02f, Controls(listOf(ordinary)))
            assertTrue("$kind left=$left", f.enemyHp < before)
            assertEquals(ReadRing.HIT, f.readSuccess)
            assertEquals(dodges + 1, f.readSuccessId)
            assertEquals(0f, f.qte, 0f)
            assertNull(boss.castIndex)
        }
    }

    private fun Fight.waitFor(input: Controls = idle, condition: Fight.() -> Boolean) {
        repeat(1200) {
            if (condition()) return
            step(.02f, input)
        }
        fail("level=$level phase=$phase move=$move qte=$qte hp=$hp/$enemyHp")
    }

    @Test fun onlyRouteBossFightsReplaceTheOpeningVolley() {
        for (kind in TrailBoss.entries) {
            assertNull(Fight(kind.level, seed = 77, readRings = true).bossLogic)
            for (rings in listOf(true, false)) {
                val f = ready(kind, rings = rings)
                f.waitFor { qte > 0f }
                val logic = requireNotNull(f.bossLogic)
                assertNotNull(logic.signal)
                assertEquals(if (rings) logic.signal else null, f.readRing)
                assertTrue(f.window >= logic.seconds)
                assertNotEquals(Guard.NONE, f.guard)
                assertNotEquals(Guard.FRONT, f.guard)
            }
        }
    }

    @Test fun orbitPaysTheHeightChangeThenShowsOneDefensibleSplitAtHalfHealth() {
        val f = ready(TrailBoss.ORBIT)
        val boss = requireNotNull(f.bossLogic)
        val initial = f.enemyHp
        fun charge(part: Part) = Controls(listOf(Strike(Punch.CHARGE, part, part == Part.CHEST)))
        f.step(.02f, charge(Part.CHEST))
        val after = f.enemyHp
        repeat(33) { f.step(.02f, idle) }
        f.step(.02f, charge(Part.BELLY))
        assertTrue(initial > after)
        assertEquals((initial - after) * 1.36f, after - f.enemyHp, .002f)

        // Alternate chest and belly. Withdraw as soon as the boss reaches
        // half HP, then answer the next volley rather than forcing a KO.
        var next = 33
        var chest = true
        for (frame in 1..6000) {
            if (boss.split && f.qte > 0f || f.phase != Phase.FIGHT) break
            val input = when {
                f.qte > 0f -> f.defendCurrentCue()
                f.enemyHp <= initial * .5f || frame < next || f.flight > 0f ||
                    f.follow != Follow.NONE || !f.canDefend -> idle
                else -> {
                    val part = if (chest) Part.CHEST else Part.BELLY
                    chest = !chest
                    next = frame + 33
                    charge(part)
                }
            }
            f.step(.02f, input)
        }
        assertTrue("boss HP=${f.enemyHp}/$initial", f.enemyHp in .01f..(initial * .5f))
        assertTrue(boss.split)
        assertEquals(Guard.BOTH, f.guard)
        assertEquals(ReadRing.EVADE, f.readRing)
        assertEquals(Dodge.DUCK, f.dodge)
        assertTrue(f.window >= 2.1f)
        f.waitFor { qte <= .16f }
        f.waitFor(Controls(duck = true)) { qte == 0f }
        assertFalse(boss.split)
        assertTrue(f.lastPerfect)
        assertTrue(f.counter > 0f)
        assertEquals(ReadRing.EVADE, f.readSuccess)
    }

    @Test fun riftCracksAfterAMissAndTheNextLiveSlipCleansesThem() {
        // Start from a single, light hit so this test measures cracks, not
        // the independent player-stun mechanic of a heavy two-handed blow.
        val f = (0..32).firstNotNullOf { seed ->
            ready(TrailBoss.RIFT, seed).apply { waitFor { qte > 0f } }
                .takeIf { it.guard != Guard.BOTH }
        }
        val boss = requireNotNull(f.bossLogic)
        assertEquals(ReadRing.EVADE, f.readRing)
        val hp = f.hp
        f.waitFor { boss.cracks == 1 }
        assertTrue(f.hp < hp)
        f.waitFor { readRing == ReadRing.EVADE && qte <= .45f }
        val slip = Controls(lean = f.dodge == Dodge.LEAN, duck = f.dodge == Dodge.DUCK)
        f.waitFor(slip) { readSuccess == ReadRing.EVADE }
        assertEquals(0, boss.cracks)
    }

    @Test fun echoUsesMeasuredHandPatternAndShortTimingRatherThanANewRoll() {
        val f = ready(TrailBoss.ECHO)
        val boss = requireNotNull(f.bossLogic)
        f.step(.02f, Controls(listOf(Strike(Punch.HOOK, Part.LEFT, true))))
        repeat(9) { f.step(.02f, idle) }
        f.step(.02f, Controls(listOf(Strike(Punch.CROSS, Part.RIGHT, false))))
        assertEquals(2, f.hits)
        f.waitFor { qte > 0f }
        assertEquals(Guard.LEFT, f.guard)
        assertEquals(ReadRing.EVADE, f.readRing)
        assertEquals(Dodge.DUCK, f.dodge)
        val first = f.readId
        val interval = boss.seconds
        f.waitFor(Controls(duck = true)) { readId != first }
        assertEquals(Guard.RIGHT, f.guard)
        assertEquals(ReadRing.EVADE, f.readRing)
        assertEquals(Dodge.LEAN, f.dodge)
        assertTrue(boss.seconds < interval)
        assertTrue(f.window >= boss.seconds)
    }

    @Test fun rikaUsesTheLiveGuardAndSlipClockInBothRingModes() {
        for (rings in listOf(true, false)) for (seed in listOf(77, 78)) {
            val f = ready(TrailBoss.ECHO, seed, rings)
            val boss = requireNotNull(f.bossLogic)
            for (frame in 1..3000) {
                if (f.rikaAssist || f.phase != Phase.FIGHT) break
                assertEquals(0, f.rikaCueId)
                f.step(.02f, f.defendCurrentCue())
            }
            assertTrue("seed=$seed rings=$rings move=${f.move} phase=${f.phase}", f.rikaAssist)
            assertTrue(f.move.startsWith("里香"))
            assertEquals(1, f.rikaCueId)
            assertTrue(f.window >= 1.36f)
            assertTrue(f.guard == Guard.LEFT || f.guard == Guard.RIGHT)
            assertEquals(Dodge.LEAN, f.dodge)
            assertEquals(ReadRing.EVADE, boss.signal)
            assertEquals(if (rings) ReadRing.EVADE else null, f.readRing)
            val input = if (rings) Controls(lean = true)
                else Controls(leftGuard = f.guard == Guard.LEFT, rightGuard = f.guard == Guard.RIGHT)
            val hp = f.hp
            val id = f.readId
            val wins = f.readSuccessId
            f.waitFor { qte <= .16f }
            assertTrue(f.rikaAssist)
            f.waitFor(input) { !rikaAssist }
            assertFalse(boss.rikaAssist)
            assertTrue(f.lastPerfect)
            assertEquals(hp, f.hp, 0f)
            assertEquals(1, f.rikaCueId)
            assertEquals(id, f.readId)
            assertEquals(wins + if (rings) 1 else 0, f.readSuccessId)
            if (rings) assertEquals(ReadRing.EVADE, f.readSuccess)
        }
    }
}
