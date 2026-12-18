package dev.naiquan

import dev.naiquan.TrailItem.*
import org.junit.Assert.*
import org.junit.Test

class ExpandedGearTest {
    private val jab = Strike(Punch.JAB, Part.CHEST, left = true)
    private fun gear(vararg items: TrailItem) = TrailBuild(items.toSet(), RogueLoadout())
    private fun combat(build: TrailBuild, power: TrailPower): RogueCombat {
        val room = TrailNode(0, 1, TrailKind.FIGHT, 1, 77)
        return RogueCombat(TrailMatch(room, build, 40, 0, rank = 0, affixes = TrailAffixes()), power)
    }
    private fun TrailPower.strikeAt(s: Strike = jab, weak: Boolean = false) =
        strike(s, false, weak, false, false, false, false)

    @Test fun critBuildGuardsOnlyFourResolvedCriticalStrikesWithoutChangingTheRoll() {
        val build = gear(TALON, SHARP_EYE, SCOPE, COMET, AFTERGLOW, GILT_FANG)
        val stats = build.stats(0)
        assertEquals(5, build.count(TrailSet.HUNT))
        assertEquals(38, stats.crit) // base, legendary charm, eye and two-piece
        assertEquals(168, stats.critDamage)
        assertTrue("猎星2件+10%" in stats.critSource)
        assertEquals(18, gear(SHARP_EYE, GILT_FANG).stats(0).crit)
        val power = TrailPower(build)
        val rules = combat(build, power)
        var hits = 0
        repeat(32) {
            assertFalse(rules.hit(jab, false, true, false, false, false).critical)
            if (rules.hit(jab, false, true, true, false, false).critical) hits++
            assertEquals(minOf(hits, 4) * 3f, power.shield, .0001f)
        }
        assertTrue(hits > 4)
    }

    @Test fun comebackIsFiniteAndMissBenefitsSurviveWhiffsButNeverStackWithThemselves() {
        val build = gear(CINDER, FURNACE, PHOENIX, ASH, ERUPTION)
        val power = TrailPower(build)
        assertEquals(122, build.maxHp)
        assertEquals(-2, build.healAfter)
        assertEquals(6f, power.receive(10f, false), .0001f)
        assertEquals(10f, power.receive(10f, false), .0001f)
        assertEquals(1f, power.strikeAt(jab.copy(part = null)), .0001f)
        assertEquals(1.63f, power.strikeAt(), .0001f)
        assertEquals(1.28f, power.strikeAt(), .0001f)
        assertEquals(1f, power.strikeAt(), .0001f)
        val rules = combat(build, power)
        repeat(5) { n ->
            rules.hit(jab, false, false, false, false, true)
            rules.hit(jab, false, false, true, false, false)
            val hit = rules.hit(jab, false, false, true, false, true)
            assertEquals(1.04f * 1.22f * (if (hit.critical) 1.5f else 1f), hit.scale, .0001f)
            assertEquals(5f * minOf(n + 1, 3), power.shield, .0001f)
        }
        power.dropShield()
        rules.hit(jab, false, false, true, false, true)
        assertEquals(0f, power.shield, .0001f)
    }

    @Test fun changingTrajectoryIntoAWeakSpotRequiresBothPairsAndAnActualHit() {
        val build = gear(TALON, NIGHTMAIL, PHOENIX, HOT_HAND)
        assertEquals(listOf(TrailLink.HUNT_WEAK), build.links)
        val power = TrailPower(build)
        val hook = jab.copy(type = Punch.HOOK)
        assertEquals(1f, power.strikeAt(jab, true), .0001f)
        assertEquals(1f, power.strikeAt(hook.copy(guardAtContact = true), true), .0001f)
        assertEquals(1.30f, power.strikeAt(hook, true), .0001f)
        assertEquals(1f, power.strikeAt(hook, true), .0001f)
        assertEquals(1f, power.strikeAt(jab, false), .0001f)
        assertEquals(1.30f, power.strikeAt(hook, true), .0001f)
        assertEquals(12f, power.shield, .0001f)
        assertEquals(build.links, build.preview(KEY).links)
        val hunt = TrailPower(gear(SCOPE, AFTERGLOW))
        assertEquals(1f, hunt.strikeAt(jab), .0001f)
        assertEquals(1.38f, hunt.strikeAt(hook, true), .0001f)
        assertEquals(1.30f, hunt.strikeAt(jab), .0001f)
        assertEquals(1f, hunt.strikeAt(jab), .0001f)
    }

    @Test fun spendingAndSavingMoveInOppositeDirectionsAndRelicsNeverAddSetCredit() {
        val build = gear(EMPTY_PURSE, GILT_FANG)
        for ((gold, attack, critDamage) in listOf(Triple(0, 12, 150), Triple(9, 12, 150),
            Triple(10, 8, 156), Triple(20, 4, 162), Triple(30, 0, 168), Triple(Int.MAX_VALUE, 0, 168))) {
            val s = build.stats(gold)
            assertEquals(attack, s.attack)
            assertEquals(critDamage, s.critDamage)
        }
        val offer = TrailChoice(build, HOT_HAND, 100, true, 21, 8)
        assertTrue("攻击+15%" in offer.stats && "暴伤-12%" in offer.stats)
        val supplies = gear(OBSIDIAN, LUNCHBOX)
        assertEquals(110, supplies.maxHp)
        assertEquals(4, supplies.stats(0).defense)
        assertEquals(3, supplies.healAfter)
        assertEquals(1, supplies.goldAfter)
        assertTrue(TrailSet.entries.all { build.count(it) == 0 && supplies.count(it) == 0 })
    }

    @Test fun oldDraftPoolsStayBoundToOldRunsAndNewItemsRoundTripInStockAndInventory() {
        assertEquals(54, TrailItem.classic.size)
        assertEquals(67, TrailItem.ranked180.size)
        val seen = mutableSetOf<TrailSet>()
        for (seed in 0..64) {
            val current = TrailRun().apply { begin(0, 0, seed) }
            val oldSave = current.snapshot().replace(",expanded|", "|")
            val previous = TrailRun(oldSave)
            assertEquals(oldSave, previous.snapshot())
            assertFalse(previous.expandedStock)
            val classic = TrailRun().apply { start(0, seed) }
            for (run in listOf(classic, previous, current)) {
                run.select(run.choices.single { it.kind == TrailKind.CACHE }.lane)
                assertEquals(seed, run.seed)
                assertEquals(run.snapshot(), TrailRun(run.snapshot()).snapshot())
            }
            assertTrue(classic.offers.all { it in TrailItem.classic })
            assertTrue(previous.offers.all { it in TrailItem.ranked180 })
            val item = current.offers.firstOrNull { it !in TrailItem.ranked180 } ?: continue
            current.take(current.offers.indexOf(item))
            val reopened = TrailRun(current.snapshot())
            assertTrue(reopened.expandedStock)
            assertTrue(item in reopened.active)
            if (item.slot != TrailSlot.RELIC) seen += item.set
        }
        assertTrue(seen.containsAll(listOf(TrailSet.HUNT, TrailSet.BLAZE)))
        assertEquals(FEATHER.sleeve, TALON.sleeve)
        assertEquals(BASALT.sleeve, CINDER.sleeve)
    }
}
