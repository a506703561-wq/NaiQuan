package dev.naiquan

import dev.naiquan.TrailItem.*
import org.junit.Assert.*
import org.junit.Test

class TrailGearTest {
    private fun power(vararg items: TrailItem) = TrailPower(TrailBuild(items.toSet()))
    private val jab = Strike(Punch.JAB, Part.CHEST, left = true)
    private val charge = Strike(Punch.CHARGE, Part.LEFT, left = false, trajectory = Punch.UPPER)
    private fun TrailPower.hit(s: Strike = jab, heavy: Boolean = s.type == Punch.CHARGE,
                               weak: Boolean = false, combo: Boolean = false,
                               counter: Boolean = false, plate: Boolean = false, nova: Boolean = false) =
        strike(s, heavy, weak, combo, counter, plate, nova)
    private fun eq(expected: Float, actual: Float) = assertEquals(expected, actual, .0001f)

    @Test fun catalogHasThreeGradesAcrossAllSlotsAndReachableFivePieceSchools() {
        val all = TrailItem.entries
        assertEquals(all.size, all.map { it.title }.distinct().size)
        assertTrue(all.all { it.title.length in 1..5 && it.desc.length in 1..22 })
        for (slot in TrailSlot.entries) {
            val pool = all.filter { it.slot == slot }
            assertTrue(pool.size >= if (slot == TrailSlot.BOON) 24 else 10)
            assertEquals(TrailRarity.entries.toSet(), pool.map { it.rarity }.toSet())
        }
        for (school in TrailSet.entries) {
            val boons = all.filter { it.set == school && it.slot == TrailSlot.BOON }
            assertEquals(4, boons.size)
            val pieces = boons + all.first { it.set == school && it.slot == TrailSlot.GLOVE }
            for (n in 0..5) {
                val build = TrailBuild(pieces.take(n).toSet(), RogueLoadout())
                assertEquals(n, build.count(school))
                assertEquals(n >= 2, school.pair in build.synergy)
                assertEquals(n >= 5, school.full in build.synergy)
                assertEquals(minOf(3, n), build.items.count { it.slot == TrailSlot.BOON })
            }
        }
    }

    @Test fun openingChoicesAreDistinctPlayablePairs() {
        assertEquals(3, TrailKits.kits.size)
        assertEquals(TrailKits.kits.size, TrailKits.labels.size)
        assertEquals(TrailKits.kits.size, TrailKits.tips.size)
        val starts = TrailKits.kits.map(::TrailBuild)
        for (build in starts) {
            assertNotNull(build.glove)
            assertNotNull(build.armor)
            assertNull(build.charm)
            assertTrue(build.synergy.isNotEmpty())
        }
        val heavy = TrailPower(starts[0])
        repeat(3) { eq(1.30f, heavy.hit(charge)) }
        eq(10f, heavy.shield)
        val quick = TrailPower(starts[1])
        eq(1f, quick.hit())
        eq(1.43f, quick.hit(jab.copy(left = false), combo = true))
        eq(4f, quick.shield)
        val safe = TrailPower(starts[2])
        eq(22f, safe.shield)
        eq(1.15f, safe.hit())
        eq(1f, safe.receive(23f, false))
        eq(1f, safe.hit())
    }

    @Test fun everyItemChangesARealRouteOrCombatOutcome() {
        fun exercise(b: TrailBuild): List<Number> {
            val p = TrailPower(b)
            return listOf(b.maxHp, b.healAfter, b.discount, b.goldAfter, p.shield, p.pierce,
                p.staminaCost, p.lead, p.hit(), p.hit(charge, weak = true, combo = true, nova = true),
                p.shield, p.hit(plate = true), p.pursuit(), p.receive(10f, false), p.hit(),
                p.receive(10f, true), p.defend(true, true), p.shield, p.hit(counter = true))
        }
        for (item in TrailItem.entries) {
            // The shield-dependent glove needs a live shield on both sides
            // of the comparison. PROVISION belongs to an unrelated school.
            val base = if (item == PADDED) setOf(PROVISION) else emptySet()
            if (item.slot == TrailSlot.RELIC || item in setOf(TALON, SHARP_EYE, HOT_HAND, PHOENIX)) {
                // Ranked-only effects can depend on current gold and health.
                fun rankedEffects(gear: Set<TrailItem>): List<Number> {
                    val b = TrailBuild(gear, RogueLoadout())
                    val s = b.stats(30)
                    val ticket = TrailMatch(TrailNode(0, 1, TrailKind.FIGHT, 1, 34), b, 10, 0, rank = 0)
                    val strike = RogueCombat(ticket, TrailPower(b))
                        .hit(jab, false, false, true, false, lowHealth = true)
                    return listOf(s.attack, s.crit, s.critDamage, s.defense, s.pen, s.penPct,
                        s.startShield, s.heavyPen, s.dodgePenPct, s.lowCounter,
                        if (s.firstPursuit) 1 else 0, b.purchaseHeal, b.healAfter, b.goldAfter,
                        b.maxHp, b.stats(0).attack, strike.scale)
                }
                assertNotEquals(item.title, rankedEffects(base), rankedEffects(base + item))
            } else {
                assertNotEquals(item.title, exercise(TrailBuild(base)), exercise(TrailBuild(base + item)))
            }
        }
    }

    @Test fun suddenDeathClearsShieldWithoutAbsorptionAndPreventsRefills() {
        val p = power(PADDED, SURF, BASTION)
        eq(20f, p.shield)
        eq(1.15f, p.hit())
        p.dropShield()
        eq(0f, p.shield)
        eq(0f, p.absorbedTotal)
        p.defend(dodged = false, perfect = true)
        eq(0f, p.shield)
        eq(1f, p.hit())
        eq(9f, p.receive(9f, false))
    }

    @Test fun gearIsSnapshottedAndBarriersNeverLeakAcrossFights() {
        val bag = mutableSetOf(FOAM, SURF, MOON, REFLUX, RESERVOIR)
        val build = TrailBuild(bag)
        bag.clear()
        val p = TrailPower(build)
        assertEquals(5, build.count(TrailSet.TIDE))
        eq(12f, p.defend(false, true))
        eq(11f, p.shield)
        eq(2.15f, p.hit(counter = true))
        eq(1.80f, p.hit(counter = true))
        repeat(3) { p.defend(false, true) }
        eq(38f, p.shield)
        repeat(8) { p.defend(false, true) }
        eq(TrailPower.SHIELD_CAP, p.shield)
        val next = TrailPower(build)
        eq(0f, next.shield)
        eq(1.80f, next.hit(counter = true))
        assertTrue(p.serial > 0 && p.last.isNotBlank())
    }

    @Test fun armorStaminaAndChipMitigationAreIndependentOfUnguardedDamage() {
        val p = power(BELL, BAND, PILLAR, STONE)
        eq(.40f, p.staminaCost)
        eq(10f, p.shield)
        eq(10f, p.receive(80f, block = true))
        eq(0f, p.shield)
        eq(10f, p.absorbedTotal)
        eq(72f, p.receive(80f, block = false))
        eq(10f, p.absorbedTotal)
        val a = power(AMBER)
        eq(9f, a.receive(20f, false))
        eq(20f, a.receive(20f, true))
        eq(9f, a.receive(20f, false))
        eq(20f, a.receive(20f, false))
    }

    @Test fun guardGearFollowsTheSelectedRulesAndOnlyPaysOnThreeRealDodges() {
        for ((item, gain) in listOf(BELL to 3, BAND to 2, PILLAR to 4)) {
            val build = TrailBuild(setOf(item))
            val classic = TrailPower(build, readRings = false)
            val rings = TrailPower(build, readRings = true)
            assertTrue("格挡" in item.description(false))
            assertTrue("闪避各得${gain}盾" in item.description(true))
            rings.defend(dodged = false, perfect = true)
            eq(0f, rings.shield)
            repeat(4) {
                classic.defend(dodged = true, perfect = it % 2 == 0)
                rings.defend(dodged = true, perfect = it % 2 == 0)
                eq(0f, classic.shield)
                eq(gain.toFloat() * minOf(it + 1, 3), rings.shield)
            }
        }
        val full = TrailBuild(setOf(BELL, BAND, PILLAR, PADDED, HEART))
        val rings = TrailPower(full, readRings = true)
        assertEquals("前3次闪避各得3盾", TrailSet.GUARD.fullEffect(true))
        eq(1f, rings.staminaCost)
        repeat(5) { rings.defend(dodged = true, perfect = true) }
        eq(46f, rings.shield)
        rings.dropShield()
        eq(10f, rings.receive(10f, block = true))
    }

    @Test fun dodgeBonusSurvivesWhiffsAndDoesNotMultiplyOnRepeatedDodges() {
        val p = power(FEATHER, CLOUD, WATCH, OMEN, GALE, BREATH)
        eq(.38f, p.lead)
        repeat(2) { eq(13f, p.defend(dodged = true, perfect = false)) }
        eq(1f, p.hit(jab.copy(part = null)))
        eq(1f, p.hit(jab.copy(guardAtContact = true)))
        eq(2.15f, p.hit())
        eq(1f, p.hit())
        eq(1.35f, p.pursuit())
    }

    @Test fun powerGlovesRespectLeadMotionAndOneContactPerDouble() {
        val anchor = power(ANCHOR)
        eq(1f, anchor.hit(charge))
        eq(1.35f, anchor.hit())
        eq(1.35f, anchor.hit())
        eq(1f, anchor.hit())
        val rhythm = power(RHYTHM)
        eq(1f, rhythm.hit(jab.pairedWith(jab.copy(left = false))))
        eq(1f, rhythm.hit(jab.copy(part = null)))
        eq(1f, rhythm.hit())
        eq(1.65f, rhythm.hit())
        val swift = power(SWIFT)
        eq(1f, swift.hit(charge))
        eq(1f, swift.hit(jab.copy(type = Punch.UPPER)))
        eq(1.28f, swift.hit())
    }

    @Test fun cappedBonusesDoNotEraseTheCounterplay() {
        val p = power(WEDGE, GIANT, CHISEL, WEIGHT, HOLLOW, FAULT, ARC, TURN, RESERVOIR,
            FLANK, DAWN, FINALE, GALE)
        assertEquals(3, p.pierce)
        eq(1.12f, p.staminaCost)
        eq(1f + TrailPower.MAX_BONUS / 100f,
            p.hit(charge, combo = true, weak = true, counter = true, plate = true, nova = true))
        eq(2f, power(SEAL, FINALE, GALE).pursuit())
    }

    @Test fun merchantBenefitsStackButNeverGiveFreePurchasesOrInfiniteMaxHealth() {
        val merchant = TrailBuild(setOf(COIN, CLOAK, BADGE, TIPS, HERB, BARGAIN, PROVISION))
        assertEquals(11, merchant.goldAfter)
        assertEquals(20, merchant.healAfter)
        assertEquals(5, merchant.discount)
        assertTrue(TrailItem.entries.all { it.price > merchant.discount })
        assertEquals(145, TrailBuild(setOf(GIANT, HEART, PROVISION)).maxHp)
        assertEquals(100, TrailBuild(emptySet()).maxHp)
    }

    @Test fun mixedSetsRewardActualSwitchesDodgesAndShieldedContacts() {
        val switch = power(BASALT, EMBER, LINE, SWITCH)
        val upper = jab.copy(type = Punch.UPPER, left = false)
        eq(1.18f, switch.hit())
        eq(1f, switch.hit(upper.copy(part = null), heavy = true))
        eq(1.74f, switch.hit(upper, heavy = true))
        assertEquals("联动 +24%", switch.last)
        eq(1.30f, switch.hit(upper, heavy = true))

        val slip = power(SURF, RESERVOIR, WATCH, OMEN)
        slip.defend(dodged = false, perfect = true)
        eq(1f, slip.hit())
        slip.defend(dodged = true, perfect = false)
        eq(1f, slip.hit())
        repeat(2) { slip.defend(dodged = true, perfect = true) }
        eq(1f, slip.hit(jab.copy(guardAtContact = true)))
        eq(1.30f, slip.hit())
        eq(1f, slip.hit())

        val safe = power(RAMPART, BAND, TIPS, HERB)
        repeat(2) { eq(1f, safe.hit()) }
        eq(1f, safe.hit(jab.copy(part = null)))
        eq(1.36f, safe.hit())
        safe.dropShield()
        repeat(3) { eq(1f, safe.hit()) }
    }

    @Test fun replacementShowsBothSidesOfTheSwapAndUsesTheSameBuild() {
        val initial = TrailBuild(setOf(BASALT, GIANT, LINE, SWITCH))
        val swap = TrailChoice(initial, RAMPART, 128, readRings = true)
        assertEquals(GIANT, swap.removed)
        assertEquals(2, swap.after.tier(TrailSet.BREAK))
        assertEquals(listOf(TrailLink.SWITCH_HEAVY), swap.after.links)
        assertTrue(swap.clipped)
        assertTrue("生命→100" in swap.stats)
        assertTrue("盾+12" in swap.stats)
        assertEquals(100, swap.hpAfter)
        assertEquals(setOf(BASALT, RAMPART, LINE, SWITCH), swap.after.items)
        assertEquals(setOf(BASALT, GIANT, LINE, SWITCH), initial.items)
        val undo = TrailChoice(swap.after, GIANT, swap.hpAfter, readRings = true)
        assertNull(undo.gainedLink)
        assertFalse(undo.gainedTier)
        assertEquals(100, undo.hpAfter)
        assertEquals(initial.items, undo.after.items)
        val current = TrailChoice(initial, BASALT, 110, readRings = true)
        assertSame(current.before, current.after)
        assertTrue(current.stats.isEmpty())
        assertEquals(initial.collected, current.after.collected)
    }

    @Test fun sameSchoolReplacementDoesNotPretendToGainOrLoseASet() {
        val current = TrailBuild(setOf(BASALT, GIANT, LINE, SWITCH))
        val swap = TrailChoice(current, WEDGE, 128, true)
        assertFalse(swap.gainedTier)
        assertEquals(3, swap.after.count(TrailSet.BREAK))
        assertEquals(2, swap.after.tier(TrailSet.BREAK))
        assertEquals(current.links, swap.after.links)
        assertEquals(1, swap.after.items.count { it.slot == TrailSlot.GLOVE })
        val boon = TrailChoice(current, WEIGHT, 128, false)
        assertNull(boon.removed)
        assertEquals(current.items + WEIGHT, boon.after.items)
    }
}
