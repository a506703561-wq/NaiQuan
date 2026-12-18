package dev.naiquan

import dev.naiquan.TrailItem.*

/** Frozen at departure, including while the run is suspended in the lobby. */
internal data class RogueLoadout(
    val glove: SoulGlove = SoulGlove.PRACTICE,
    val perk: SoulPerk = SoulPerk.NONE,
    val fist: Int = 0,
    val body: Int = 0,
    val wealth: Int = 0
) {
    init {
        require(fist in 0..3 && body in 0..3 && wealth in 0..3)
    }
}

/**
 * This snapshot is used for both comparisons and the actual match ticket.
 * Percentages are whole percentage points. Attack is additive, critDamage
 * is the entire multiplier. Conditional effects are read on contact only.
 */
internal class RogueStats(private val build: TrailBuild, gold: Int) {
    private val loadout = build.progression
    private val tens = (gold / 10).coerceIn(0, 3)
    private fun bonus(item: TrailItem, amount: Int) =
        if (loadout != null && item in build.items) amount else 0

    // Permanent gloves never occupy the accessory slot. Its base stat is
    // independent of its hit conditions and stays visible between punches.
    private fun gear(item: TrailItem?, base: Int, step: Int) =
        if (item == null || loadout == null) 0 else base + step * item.rarity.ordinal

    private val training = (loadout?.fist ?: 0) * 2
    private val accessory = gear(build.glove, 2, 2) + bonus(COIN, 6)
    private val thread = bonus(RED_THREAD, 8)
    private val hot = bonus(HOT_HAND, 7)
    val purse = bonus(EMPTY_PURSE, (3 - tens) * 4)
    val attack = training + accessory + thread + hot + purse
    private val baseCrit = if (loadout == null) 0 else 10
    private val charm = gear(build.charm, 4, 3)
    private val cat = bonus(CATS_EYE, 15)
    private val eye = bonus(SHARP_EYE, 8)
    private val hunt = if (loadout != null && build.count(TrailSet.HUNT) >= 2) 10 else 0
    val crit = baseCrit + charm + cat + eye + hunt
    private val fang = bonus(FANG, 30)
    private val claw = bonus(TALON, 18)
    val gilt = bonus(GILT_FANG, tens * 6)
    val critDamage = 150 + fang + claw + gilt

    private val armor = gear(build.armor, 4, 3)
    private val savings = bonus(SAVER, tens * 5)
    private val token = bonus(IRON_TOKEN, 10)
    private val stone = bonus(OBSIDIAN, 4)
    val defense = armor + savings + token + stone
    val pen = bonus(SERRATION, 6)
    val penPct = bonus(WAVE_DRILL, 35)
    val heavyPen = bonus(NEEDLE, 10)
    val dodgePenPct = bonus(RIPOSTE, 50)
    val firstPursuit = bonus(INCH, 1) != 0
    val lowCounter = bonus(LAST_STAND, 45)

    // Only the gold-scaled addition is applied by the combat adapter here.
    // Equipment and the active perk are applied separately at fight start.
    val startShield = bonus(PIGGY_BANK, tens * 2)
    private val guard = if (loadout?.perk == SoulPerk.GUARD) 5 else 0
    val totalShield = minOf(TrailPower.SHIELD_CAP.toInt(), build.startShield + startShield + guard)

    // Do not assemble UI strings for fight-only snapshots.
    private fun contribution(name: String?, amount: Int, unit: String = ""): String? =
        if (amount == 0 || name == null) null else "$name+$amount$unit"
    private fun explain(vararg entries: String?) =
        entries.filterNotNull().joinToString(" · ").ifEmpty { "基础0" }

    val attackSource get() = explain(
        contribution("拳法", training, "%"),
        contribution(build.glove?.title, accessory, "%"),
        contribution(RED_THREAD.title, thread, "%"),
        contribution(HOT_HAND.title, hot, "%"),
        if (EMPTY_PURSE in build.items) "空钱囊+$purse%" else null
    )
    val critSource get() = explain(
        "基础$baseCrit%", contribution(build.charm?.title, charm, "%"),
        contribution(CATS_EYE.title, cat, "%"),
        contribution(SHARP_EYE.title, eye, "%"),
        contribution("猎星2件", hunt, "%")
    )
    val critDamageSource get() = explain(
        "基础150%", contribution(FANG.title, fang, "%"),
        contribution(TALON.title, claw, "%"),
        if (GILT_FANG in build.items) "金蛙牙+$gilt%" else null
    )
    val defenseSource get() = explain(
        contribution(build.armor?.title, armor),
        contribution(IRON_TOKEN.title, token),
        contribution(OBSIDIAN.title, stone),
        if (SAVER in build.items) "守财甲+$savings" else null
    )
    val penSource get() = explain(contribution(SERRATION.title, pen))
    val penPctSource get() = explain(contribution(WAVE_DRILL.title, penPct, "%"))
    val shieldSource get() = explain(
        contribution("装备与套装", build.startShield),
        contribution(SoulPerk.GUARD.label, guard),
        if (PIGGY_BANK in build.items) "存钱罐+$startShield" else null
    )
    val sources get() = listOf(
        "攻击 $attackSource", "暴击 $critSource", "暴伤 $critDamageSource",
        "防御 $defenseSource", "固定穿透 $penSource", "比例穿透 $penPctSource", "开场盾 $shieldSource"
    )
}
