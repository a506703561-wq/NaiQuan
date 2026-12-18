package dev.naiquan

import kotlin.math.roundToInt

/** The fitting room and the smith must quote the same changes. In particular,
 * the price may cross a ten-gold threshold and a new piece may retain a set
 * even though the individual item being removed no longer contributes. */
internal fun TrailBuild.changesTo(
    after: TrailBuild, gold: Int, goldAfter: Int, readRings: Boolean, clippedHp: Int? = null
): List<String> {
    val before = this
    return buildList {
        fun change(label: String, amount: Int, suffix: String = "") {
            if (amount != 0) add(label + (if (amount > 0) "+" else "") + amount + suffix)
        }
        if (clippedHp != null) add("生命→$clippedHp") else change("生命上限", after.maxHp - before.maxHp)
        if (before.progression != null) {
            val a = before.stats(gold)
            val z = after.stats(goldAfter)
            change("开场盾", z.totalShield - a.totalShield)
            change("防御", z.defense - a.defense)
            change("攻击", z.attack - a.attack, "%")
            change("暴击", z.crit - a.crit, "%")
            change("暴伤", z.critDamage - a.critDamage, "%")
            change("穿透", z.pen - a.pen)
            change("穿透", z.penPct - a.penPct, "%")
            // Only list a second penetration value if its weight-specific
            // component changed. A flat bonus already applies to all hits.
            if (z.heavyPen != a.heavyPen) {
                change("重拳穿透", RogueCombat.fixedPenetration(z, after.progression?.perk, true) -
                    RogueCombat.fixedPenetration(a, before.progression.perk, true))
            }
        } else change("开场盾", after.startShield - before.startShield)
        val oldPower = TrailPower(before, readRings)
        val newPower = TrailPower(after, readRings)
        change("削甲", newPower.pierce - oldPower.pierce)
        change("预警", ((newPower.lead - oldPower.lead) * 1000).roundToInt(), "毫秒")
        if (!readRings) change("格挡耗耐",
            ((newPower.staminaCost - oldPower.staminaCost) * 100).roundToInt(), "%")
        change("胜后金", after.goldAfter - before.goldAfter)
        change("胜后回血", after.healAfter - before.healAfter)
        change("折扣", after.discount - before.discount)
    }
}

/** Calculated from the same swap as the actual loadout. The old item stays
 * in the bag. Removing an HP bonus can lower current health permanently. */
internal class TrailChoice(
    val before: TrailBuild, val item: TrailItem, hp: Int, readRings: Boolean,
    gold: Int = 0, goldAfter: Int = gold
) {
    val after = before.preview(item)
    val current = item in before.items
    val removed = before.items.firstOrNull { it !in after.items }
    val gainedLink = after.links.firstOrNull { it !in before.links }
    val hpAfter = minOf(hp, after.maxHp)
    val clipped = hpAfter < hp
    private val school = item.set
    private val count = after.count(school)
    val gainedTier = after.tier(school) > before.tier(school)
    private val relic = item.slot == TrailSlot.RELIC
    val shift = if (relic) "${after.items.count { it.slot == item.slot }}/2 槽"
        else if (before.count(school) == count) "${school.label} $count 件"
        else "${school.label} ${before.count(school)}→$count"
    val swap = when {
        current -> "已生效"
        removed != null -> "换下${removed.title}"
        item.slot == TrailSlot.BOON && before.progression != null -> "祝福 ${after.items.count { it.slot == item.slot }}/3"
        item.slot == TrailSlot.BOON -> "本次远征持续生效"
        else -> "填入空位"
    }
    val benefit = when {
        relic -> "藏品单独生效"
        gainedLink != null -> "联动 · ${gainedLink.effect}"
        count >= TrailSet.FULL -> "五件 · ${school.fullEffect(readRings)}"
        count > TrailSet.PAIR -> "差${TrailSet.FULL-count}件 · ${school.fullEffect(readRings)}"
        count == TrailSet.PAIR -> "两件 · ${school.pair}"
        else -> "再1件 · ${school.pair}"
    }
    // Animated shelf tickets only need the short swap, not a full stat table.
    val stats by lazy(LazyThreadSafetyMode.NONE) {
        before.changesTo(after, gold, goldAfter, readRings, hpAfter.takeIf { clipped }).joinToString("  ")
    }
    val summary get() = listOf(swap, shift, benefit, stats).filter { it.isNotEmpty() }.joinToString("，")
}
