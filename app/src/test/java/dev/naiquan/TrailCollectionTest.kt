package dev.naiquan

import dev.naiquan.TrailItem.*
import dev.naiquan.TrailSet.*
import org.junit.Assert.*
import org.junit.Test

class TrailCollectionTest {
    private val jab = Strike(Punch.JAB, Part.CHEST, left = true)

    // Isolate the set by keeping its items in the pack rather than on the
    // player. Slot-level effects must not be a hidden prerequisite.
    private fun credit(set: TrailSet, n: Int) = TrailBuild(emptySet(), RogueLoadout(),
        TrailItem.entries.filter { it.set == set && it.slot != TrailSlot.RELIC }.take(n))

    private fun TrailPower.hit(left: Boolean = true, heavy: Boolean = false,
                               combo: Boolean = false, counter: Boolean = false) =
        strike(jab.copy(left = left), heavy, false, combo, counter, false, false)

    private fun eq(expected: Float, actual: Float) = assertEquals(expected, actual, .0001f)

    @Test fun allSchoolsPayExactlyOnceAtTwoAndFiveEvenWithoutTheirOwnSlots() {
        for (n in 1..6) {
            val pair = n >= 2
            val full = n >= 5
            for (school in TrailSet.entries) {
                val b = credit(school, n)
                assertEquals(n, b.count(school))
                assertEquals(if (full) 5 else if (pair) 2 else 0, b.tier(school))
                val p = TrailPower(b)
                when (school) {
                    BREAK -> {
                        eq(if (pair) 1.12f else 1f, p.hit(heavy = true))
                        assertEquals(if (full) 1 else 0, p.pierce)
                    }
                    CHAIN -> {
                        eq(if (pair) 1.25f else 1f, p.hit(combo = true))
                        eq(if (full) 1.18f else 1f, p.hit(left = false))
                    }
                    TIDE -> {
                        p.defend(dodged = false, perfect = true)
                        eq(if (pair) 1.24f else 1f, p.hit(counter = true))
                        eq(if (full) 5f else 0f, p.shield)
                    }
                    GUARD -> {
                        eq(if (pair) 10f else 0f, p.shield)
                        eq(if (full) 2f else if (pair) 10f else 20f, p.receive(20f, block = true))
                        val rings = TrailPower(b, readRings = true)
                        rings.defend(dodged = true, perfect = false)
                        eq(if (full) 13f else if (pair) 10f else 0f, rings.shield)
                    }
                    WIND -> {
                        eq(if (pair) .08f else 0f, p.lead)
                        p.defend(dodged = true, perfect = false)
                        eq(if (full) 1.45f else 1f, p.hit())
                        eq(1f, p.hit())
                    }
                    FORTUNE -> {
                        assertEquals(if (pair) 3 else 0, b.goldAfter)
                        assertEquals(if (full) 9 else 0, b.healAfter)
                    }
                    HUNT, BLAZE -> {
                        val room = TrailNode(0, 1, TrailKind.FIGHT, 1, 77)
                        val rules = RogueCombat(TrailMatch(room, b, 40, 0, rank = 0), p)
                        if (school == HUNT) {
                            assertEquals(if (pair) 20 else 10, b.stats(0).crit)
                            repeat(48) { rules.hit(jab, false, true, true, false, false) }
                            eq(if (full) 12f else 0f, p.shield)
                        } else {
                            p.receive(10f, block = false)
                            eq(if (pair) 1.35f else 1f, p.hit())
                            rules.hit(jab, false, false, true, false, true)
                            eq(if (full) 5f else 0f, p.shield)
                        }
                    }
                }
            }
        }
    }

    @Test fun fifthSameSlotPieceIsPermanentButItsPersonalEffectCanBeSwappedOut() {
        val before = TrailBuild(linkedSetOf(BASALT, EMBER, HOLLOW, FAULT), RogueLoadout())
        val fifth = TrailChoice(before, WEDGE, 100, false)
        assertTrue(fifth.gainedTier)
        assertTrue("五件" in fifth.benefit)
        assertEquals(2, TrailPower(fifth.after).pierce) // Wedge + set
        var b = fifth.after.preview(SYNC).preview(SCALE)
        repeat(10) { b = b.preview(BASALT).preview(SYNC).remove(HOLLOW).preview(HOLLOW) }
        assertEquals(5, b.count(BREAK))
        assertEquals(1, TrailPower(b).pierce) // Wedge is no longer worn
        assertEquals(listOf(TrailLink.SWITCH_HEAVY), b.links)
        val p = TrailPower(b)
        eq(1f, p.hit())
        eq(1.62f, p.hit(left = false, heavy = true)) // Sync, Fault, Break pair, link
    }

    @Test fun existingSavesRebuildUnequippedPiecesWhileRelicsAndShopStockGiveNoCredit() {
        val initial = TrailRun().apply { begin(0, 0, 42) }
        val save = initial.snapshot().replace("|BASALT,EMBER|BASALT,EMBER|",
            "|BASALT,EMBER,WEDGE,WEIGHT,HOLLOW,NEEDLE,SYNC,SCALE|SYNC,SCALE,WEIGHT,NEEDLE|")
        assertNotEquals(initial.snapshot(), save)
        val run = TrailRun(save)
        assertEquals(save, run.snapshot())
        assertEquals(5, run.build.count(BREAK))
        assertTrue(NEEDLE !in run.build.collected)
        assertTrue(WEDGE in run.build.collected && WEDGE !in run.active)
        run.equip(WEIGHT)
        run.equip(WEDGE)
        run.equip(SYNC)
        val again = TrailRun(run.snapshot())
        assertEquals(5, again.build.count(BREAK))
        assertEquals(listOf(TrailLink.SWITCH_HEAVY), again.build.links)
        assertEquals(1, TrailPower(again.build).pierce)
        again.select(again.choices.single { it.kind == TrailKind.CACHE }.lane)
        assertEquals(run.build.collected, again.build.collected)
        assertTrue(again.offers.none { it in again.build.collected })
        again.abandon()
        again.begin(1, 0, 42)
        assertEquals(TrailKits.kits[1], again.build.collected)
        assertTrue(again.build.links.isEmpty())
    }

    @Test fun equipmentCanFinishASchoolEvenAfterAllFourBlessingsAreCollected() {
        val initial = TrailRun().apply { begin(0, 0, 9) }
        val save = initial.snapshot().replace("|BASALT,EMBER|BASALT,EMBER|",
            "|BASALT,EMBER,BEAT,LINE,SWITCH,FINALE|BASALT,EMBER,LINE,SWITCH,FINALE|")
        val run = TrailRun(save)
        run.select(run.choices.single { it.kind == TrailKind.CACHE }.lane)
        val fifth = run.offers.first()
        assertEquals(CHAIN, fifth.set)
        assertTrue(fifth.slot !in listOf(TrailSlot.RELIC, TrailSlot.BOON))
        val preview = TrailChoice(run.build, fifth, run.hp, true)
        run.take(0)
        val restored = TrailRun(run.snapshot())
        assertEquals(5, restored.build.tier(CHAIN))
        assertEquals(2, restored.build.tier(BREAK))
        assertEquals(preview.after.collected, restored.build.collected)
        assertEquals(preview.after.items, restored.build.items)
    }

    @Test fun everyFullSetCanBeEarnedOnARealRouteBeforeTheFinalFight() {
        val player = TrailCampaignTest()
        fun route(school: TrailSet, seed: Int): Boolean {
            val kit = TrailKits.kits.indexOfFirst { it.first().set == school }.coerceAtLeast(0)
            val run = TrailRun().apply { begin(kit, 0, seed) }
            fun TrailOption.fits() = parcel?.school == school && available(run.hp, run.gold)
            fun matching() = run.offers.indexOfFirst { it.set == school && it.slot != TrailSlot.RELIC }
            while (run.depth < TrailMap.DEPTHS - 1) {
                val next = run.choices.maxBy { node ->
                    when {
                        node.kind == TrailKind.EVENT && run.previewEvent(node).options.any { it.fits() } -> 5
                        node.kind == TrailKind.CACHE -> 4
                        node.isFight -> 3
                        node.kind == TrailKind.SHOP -> 2
                        else -> 1
                    }
                }
                val before = run.build.collected
                run.select(next.lane)
                if (next.isFight) run.finish(player.fight(requireNotNull(run.match)))
                when (next.kind) {
                    TrailKind.SHOP -> {
                        val index = matching()
                        if (index >= 0) run.take(index)
                        run.leave()
                    }
                    TrailKind.EVENT -> {
                        val index = requireNotNull(run.event).options.indexOfFirst { it.fits() }
                        if (index >= 0) run.decide(index) else run.leave()
                    }
                    TrailKind.REST -> run.decide(0)
                    TrailKind.FORGE -> run.leave()
                    else -> {
                        if (matching() < 0 && run.canRefresh) run.refresh()
                        if (matching() >= 0) run.take(matching()) else run.leave()
                    }
                }
                assertEquals(next.depth + 1, run.depth)
                assertTrue(run.build.collected.containsAll(before))
                if (run.build.tier(school) == 5) {
                    assertEquals(5, TrailRun(run.snapshot()).build.tier(school))
                    return true
                }
            }
            return false
        }
        for (school in TrailSet.entries)
            assertTrue(school.label, (0..12).any { route(school, it) })
    }
}
