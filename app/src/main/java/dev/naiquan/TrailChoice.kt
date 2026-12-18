package dev.naiquan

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
    val stats = buildList {
        fun change(label: String, amount: Int, suffix: String = "") {
            if (amount != 0) add(label + (if (amount > 0) "+" else "") + amount + suffix)
        }
        if (clipped) add("生命→$hpAfter") else change("上限", after.maxHp - before.maxHp)
        if (before.progression != null) {
            val previousStats = before.stats(gold)
            val nextStats = after.stats(goldAfter)
            change("盾", nextStats.totalShield - previousStats.totalShield)
            change("防御", nextStats.defense - previousStats.defense)
            change("攻击", nextStats.attack - previousStats.attack, "%")
            change("暴击", nextStats.crit - previousStats.crit, "%")
            change("暴伤", nextStats.critDamage - previousStats.critDamage, "%")
            change("穿透", nextStats.pen - previousStats.pen)
            change("穿透", nextStats.penPct - previousStats.penPct, "%")
        } else change("盾", after.startShield - before.startShield)
        change("胜后金", after.goldAfter - before.goldAfter)
        change("胜后回血", after.healAfter - before.healAfter)
        change("折扣", after.discount - before.discount)
    }.joinToString("  ")
    val summary = listOf(swap, shift, benefit, stats).filter { it.isNotEmpty() }.joinToString("，")
}
