package dev.naiquan

import dev.naiquan.TrailItem.*
import org.junit.Assert.*
import org.junit.Test

class RogueStatsTest {
    private val base = RogueLoadout()

    @Test fun capsPreserveEquipOrderAcrossRebuildsAndOnlyEquipmentAndBoonsCountForSets() {
        val first = TrailBuild(linkedSetOf(BASALT, WEIGHT, HOLLOW, FAULT, NEEDLE, INCH), base)
        assertEquals(4, first.count(TrailSet.BREAK))
        assertEquals(3, first.capacity(TrailSlot.BOON))
        assertEquals(2, first.capacity(TrailSlot.RELIC))
        val swapped = first.preview(BEAT).preview(SAVER)
        assertEquals(listOf(BASALT, HOLLOW, FAULT, INCH, BEAT, SAVER), swapped.items.toList())
        assertEquals(4, swapped.count(TrailSet.BREAK))
        assertTrue(WEIGHT in swapped.collected && WEIGHT !in swapped.items)
        assertEquals(0, swapped.count(TrailSet.GUARD))
        assertEquals(1, swapped.count(TrailSet.CHAIN))
        val restored = TrailBuild(first.items + BEAT + SAVER, base)
        assertEquals(swapped.items.toList(), restored.items.toList())
        assertEquals(swapped.collected, restored.collected)
        assertSame(swapped, swapped.preview(SAVER))
        assertSame(swapped, swapped.remove(NEEDLE))
        assertTrue(NEEDLE in first.items)
        assertSame(base, swapped.progression)
        assertTrue(INCH in swapped.remove(SAVER).preview(NEEDLE).items)
        val suit = restored.preview(SYNC)
        assertEquals(SYNC, suit.glove)
        assertFalse(BASALT in suit.items)
    }

    @Test fun legacyKeepsAllBlessingsAndNeverDrawsOnPermanentStats() {
        val initial = TrailBuild(setOf(WEIGHT, HOLLOW, FAULT))
        val build = initial.preview(ARC)
        assertEquals(4, build.count(TrailSet.BREAK))
        assertSame(build, build.preview(FANG))
        assertEquals(100, build.maxHp)
        assertEquals(0, build.stats(30).crit)
        val jab = Strike(Punch.JAB, Part.CHEST, left = true)
        fun hit(b: TrailBuild) = TrailPower(b).strike(jab, false, false, false, false, false, false)
        assertEquals(1.06f, hit(TrailBuild(setOf(COIN))), .0001f)
        val current = TrailBuild(setOf(COIN), base)
        assertEquals(1f, hit(current), .0001f)
        assertEquals(8, current.stats(0).attack)
    }

    @Test fun statsReflectGearTalentsAndTheActualActiveRelics() {
        val build = TrailBuild(setOf(BASALT, GIANT, CORE, CATS_EYE, FANG),
            base.copy(fist = 3, body = 3))
        val before = build.stats(0)
        assertEquals(8, before.attack)
        assertEquals(10, before.defense)
        assertEquals(35, before.crit)
        assertEquals(180, before.critDamage)
        assertEquals(134, build.maxHp)
        assertTrue(before.attackSource.contains("拳法+6%"))
        assertTrue(before.defenseSource.contains(GIANT.title))
        assertTrue(before.critSource.contains(CATS_EYE.title))
        assertTrue(before.critDamageSource.contains(FANG.title))
        val after = build.preview(RED_THREAD).stats(0)
        assertEquals(16, after.attack)
        assertEquals(20, after.crit)
        assertFalse(after.critSource.contains(CATS_EYE.title))
        assertEquals(35, before.crit)
        assertEquals(151, build.preview(HEART).preview(PROVISION).maxHp)
    }

    @Test fun goldHasDiscreteBenefitsBeforeAndAfterPurchasesAndCannotOverflow() {
        val build = TrailBuild(setOf(SAVER, PIGGY_BANK), base)
        val before = build.stats(21)
        val after = build.stats(9)
        assertEquals(10, before.defense)
        assertEquals(4, before.totalShield)
        assertEquals(0, after.defense)
        assertEquals(0, after.totalShield)
        assertEquals(5, build.stats(10).defense)
        assertEquals(15, build.stats(Int.MAX_VALUE).defense)
        assertEquals(6, build.stats(Int.MAX_VALUE).startShield)
        assertEquals(0, build.stats(-1).startShield)
        assertEquals(5, build.preview(RECEIPT).purchaseHeal)
        assertEquals(0, build.purchaseHeal)
    }

    @Test fun shieldPreviewSaturatesAtCombatCapAndSuddenDeathDisablesEverySource() {
        val build = TrailBuild(setOf(RAMPART, BASTION, PROVISION, PIGGY_BANK),
            base.copy(perk = SoulPerk.GUARD, body = 3))
        val stats = build.stats(40)
        val power = TrailPower(build)
        power.restoreShield(5)
        power.restoreShield(stats.startShield)
        assertEquals(50, stats.totalShield)
        assertEquals(power.shield.toInt(), stats.totalShield)
        power.dropShield()
        assertEquals(0, power.restoreShield(5))
        assertEquals(0f, power.shield, .0001f)
    }

    @Test fun defenseAndGearShareOneReductionCapBeforeAbsorption() {
        val p = TrailPower(TrailBuild(setOf(STONE, PROVISION), base))
        // 120 reduced by 10% and 100 defense leaves 54, then the shield absorbs 8.
        assertEquals(46f, p.receive(120f, false, 100f), .0001f)
        assertEquals(8f, p.absorbedTotal, .0001f)
        val tank = TrailPower(TrailBuild(setOf(RIPPLE, STONE, AMBER), base))
        // The two guard pieces give 10 shield on top of the shared 75% reduction cap.
        assertEquals(10f, tank.shield, .0001f)
        assertEquals(20f, tank.receive(120f, false, 200f), .0001f)
        assertEquals(30f, tank.receive(120f, false, 200f), .0001f)
        assertEquals(48f, tank.receive(120f, false, 100f), .0001f)
    }
}
