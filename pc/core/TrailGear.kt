package dev.naiquan

import dev.naiquan.TrailItem.*
import dev.naiquan.TrailSet.*
import dev.naiquan.TrailSlot.*
import kotlin.math.min

internal enum class TrailSlot(val label: String) {
    GLOVE("拳套配件"), ARMOR("护甲"), CHARM("护符"), BOON("祝福"), RELIC("藏品")
}

internal enum class TrailRarity(val label: String) {
    COMMON("普通"), RARE("稀有"), LEGENDARY("传说")
}

/** Distinct pieces collected this expedition grant cumulative school bonuses.
 * A five-piece school keeps its two-piece bonus and any cross-school links. */
internal enum class TrailSet(val label: String, val pair: String, val full: String) {
    BREAK("破壁", "重拳+12%", "削甲+1"),
    CHAIN("连星", "连招尾拳+25%", "换手+18%"),
    TIDE("回潮", "反击+24%", "完美防闪得5盾"),
    GUARD("铁壁", "开场10盾", "格挡伤害−40%"),
    WIND("追风", "预警+0.08秒", "闪后首拳+45%"),
    FORTUNE("旅商", "胜利+3金", "胜利回复9血"),
    HUNT("猎星", "暴击率+10%", "前4次暴击各得3盾"),
    BLAZE("逆燃", "漏防后首拳+35%", "半血下前3拳各得5盾");

    fun fullEffect(readRings: Boolean) = when {
        readRings && this == GUARD -> "前3次闪避各得${GUARD_BONUS}盾"
        readRings && this == TIDE -> "完美闪避得5盾"
        else -> full
    }

    companion object {
        const val PAIR = 2
        const val FULL = 5
        const val GUARD_BONUS = 3

        fun tier(count: Int) = when {
            count >= FULL -> FULL
            count >= PAIR -> PAIR
            else -> 0
        }
    }
}

/** A mixed loadout keeps both two-piece bonuses. The extra reward requires
 * the corresponding action, and shares the normal additive damage cap. */
internal enum class TrailLink(val first: TrailSet, val second: TrailSet,
                              val move: String, val bonus: Int) {
    SWITCH_HEAVY(BREAK, CHAIN, "换手打重拳", 24),
    SLIP_REPLY(TIDE, WIND, "完美闪避后首拳", 30),
    SHIELD_STREAK(GUARD, FORTUNE, "每3次带盾命中", 36),
    HUNT_WEAK(HUNT, BLAZE, "变换拳路打弱点", 30);

    val label = "${first.label}×${second.label}"
    val effect = "$move+$bonus%"
    fun includes(set: TrailSet) = first == set || second == set
    fun active(build: TrailBuild) = build.count(first) >= TrailSet.PAIR && build.count(second) >= TrailSet.PAIR
}

/** IDs are save keys. Keep the text and prices independent of the IDs. */
internal enum class TrailItem(
    val title: String, val desc: String, val slot: TrailSlot, val price: Int, val set: TrailSet,
    val dodgeShield: Int = 0
) {
    BASALT("玄岩拳垫", "重拳伤害+18%", GLOVE, 9, BREAK),
    SYNC("对拍腕带", "左右换手命中，伤害+18%", GLOVE, 9, CHAIN),
    PADDED("守擂衬垫", "有护盾时拳伤+15%", GLOVE, 9, GUARD),
    FOAM("浪尖缠带", "反击窗口内拳伤+36%", GLOVE, 13, TIDE),
    FEATHER("飞羽绑带", "闪避后首拳伤害+45%", GLOVE, 12, WIND),
    COIN("金穗腕带", "胜利多得3金，拳伤+6%", GLOVE, 10, FORTUNE),
    WEDGE("凿山拳垫", "削甲+1，打中护甲伤害+55%", GLOVE, 14, BREAK),
    RHYTHM("三连星", "每第3次命中，伤害+65%", GLOVE, 18, CHAIN),
    ANCHOR("沉潮绑带", "蓄力命中后，两拳伤害+35%", GLOVE, 18, TIDE),
    SWIFT("燕回缠带", "变换拳路命中，伤害+28%", GLOVE, 17, WIND),

    EMBER("熔岩护胸", "每战前2记重拳命中各得5盾", ARMOR, 9, BREAK),
    SCALE("星鳞甲", "完成连招得4盾，每战3次", ARMOR, 9, CHAIN),
    RAMPART("城门护腹", "开场获得12点护盾", ARMOR, 10, GUARD),
    SURF("白浪甲", "完美格挡或闪避得6盾，每战3次", ARMOR, 13, TIDE),
    CLOUD("云肩", "来招预警延长0.12秒", ARMOR, 12, WIND),
    CLOAK("远行衣", "每次胜利回复6血", ARMOR, 10, FORTUNE),
    BELL("铜铃护胸", "格挡伤害−55%，耗耐−15%", ARMOR, 14, GUARD, dodgeShield = 3),
    RIPPLE("涟漪甲", "减伤10%，漏防后首拳+55%", ARMOR, 18, TIDE),
    EAGLE("隼翼甲", "每战前3次闪避各得5盾、回15耐", ARMOR, 17, WIND),
    GIANT("巨像重甲", "生命上限+28，格挡耗耐+12%", ARMOR, 18, BREAK),

    CHISEL("破甲钉", "打中护甲时额外削甲1层", CHARM, 9, BREAK),
    TAG("赛点签", "连招尾拳伤害+32%", CHARM, 9, CHAIN),
    MOON("月湾坠", "反击+20%，完美防闪回12耐", CHARM, 13, TIDE),
    WATCH("怀表", "来招预警延长0.10秒", CHARM, 10, WIND),
    KEY("旅店钥匙", "胜利回复6血，购物减1金", CHARM, 13, FORTUNE),
    BAND("虎纹护腕", "格挡耗耐−25%", CHARM, 8, GUARD, dodgeShield = 2),
    CORE("地心石", "重拳命中弱点，伤害+40%", CHARM, 17, BREAK),
    SEAL("飞星印", "破韧追打伤害+45%", CHARM, 12, CHAIN),
    BADGE("商队徽记", "每件商品减3金，胜利多得2金", CHARM, 17, FORTUNE),
    AMBER("琥珀珠", "每战前2次漏防各减伤55%", CHARM, 17, GUARD),

    WEIGHT("沉劲", "重拳伤害+12%", BOON, 8, BREAK),
    HOLLOW("洞察", "命中弱点伤害+20%", BOON, 13, BREAK),
    FAULT("断层", "打甲伤害+35%，重拳+8%", BOON, 12, BREAK),
    ARC("弧光", "摆拳和上勾拳伤害+32%", BOON, 17, BREAK),
    BEAT("快节奏", "非重拳伤害+16%", BOON, 8, CHAIN),
    LINE("一线穿", "刺拳、直拳、快拳伤害+18%", BOON, 12, CHAIN),
    SWITCH("换边", "左右换手命中，伤害+20%", BOON, 13, CHAIN),
    FINALE("余响", "连招尾拳+36%，追打+20%", BOON, 18, CHAIN),
    TURN("借力", "反击窗口内拳伤+20%", BOON, 8, TIDE),
    REFLUX("潮返", "完美格挡或完美闪避后首拳+35%", BOON, 13, TIDE),
    RESERVOIR("蓄势", "蓄力拳伤害+22%", BOON, 13, TIDE),
    DAWN("日出", "破晓拳+65%，反击+15%", BOON, 18, TIDE),
    BASTION("筑垒", "开场获得10点护盾", BOON, 9, GUARD),
    STONE("磐石", "所有受击伤害−10%", BOON, 14, GUARD),
    HEART("坚心", "生命上限+17", BOON, 13, GUARD),
    PILLAR("不动", "格挡伤害−35%，格挡耗耐−20%", BOON, 18, GUARD, dodgeShield = 4),
    OMEN("听风", "来招预警延长0.08秒", BOON, 10, WIND),
    BREATH("换气", "闪避成功回复13点耐力", BOON, 8, WIND),
    FLANK("侧风", "命中任一侧腹伤害+30%", BOON, 12, WIND),
    GALE("疾风", "追打+35%，闪后首拳+25%", BOON, 18, WIND),
    TIPS("小费", "胜利多得3金", BOON, 8, FORTUNE),
    HERB("草药茶", "胜利回复5血", BOON, 9, FORTUNE),
    BARGAIN("熟客", "每件商品减2金", BOON, 12, FORTUNE),
    PROVISION("满载", "生命上限+12，开场获得8盾", BOON, 19, FORTUNE),

    // A relic's school hints at combos but never advances a set.
    PIGGY_BANK("存钱罐", "开战每10金得2盾，最多6盾", RELIC, 9, FORTUNE),
    RECEIPT("药铺小票", "每店首次花钱购物回复5血", RELIC, 8, FORTUNE),
    LAST_STAND("孤注一掷", "生命低于一半时反击伤害+45%", RELIC, 12, TIDE),
    NEEDLE("穿心钉", "重拳无视10点防御", RELIC, 9, BREAK),
    RIPOSTE("拆招", "完美闪避后首拳无视50%防御", RELIC, 12, WIND),
    INCH("一寸劲", "每战首次破韧追击无视全部防御", RELIC, 13, BREAK),
    SAVER("守财甲", "每10金加5防御，最多15点", RELIC, 13, GUARD),
    RED_THREAD("赤线", "攻击+8%", RELIC, 13, CHAIN),
    CATS_EYE("猫眼石", "暴击率+15%", RELIC, 14, WIND),
    FANG("月狼牙", "暴击伤害+30%", RELIC, 17, CHAIN),
    IRON_TOKEN("铁令牌", "防御+10", RELIC, 12, GUARD),
    SERRATION("鲨齿", "所有拳法无视6点防御", RELIC, 10, BREAK),
    WAVE_DRILL("碎浪锥", "所有拳法无视35%防御", RELIC, 17, TIDE),

    // Append only. The two earlier catalogues still drive their saved room rolls.
    TALON("鹰爪缠带", "暴击伤害+18%", GLOVE, 13, HUNT),
    NIGHTMAIL("夜巡甲", "每战前3次命中弱点各得4盾", ARMOR, 12, HUNT),
    SCOPE("瞄星镜", "变换拳路打中弱点，伤害+38%", CHARM, 17, HUNT),
    FIRST_LIGHT("启明星", "每战首拳命中伤害+85%", BOON, 8, HUNT),
    SHARP_EYE("锐眼", "暴击率+8%", BOON, 13, HUNT),
    COMET("彗尾", "破韧追打伤害+28%", BOON, 9, HUNT),
    AFTERGLOW("逐月", "命中弱点后下一拳伤害+30%", BOON, 17, HUNT),

    CINDER("烬火腕带", "漏防后两拳伤害+28%", GLOVE, 12, BLAZE),
    FURNACE("熔炉护胸", "生命上限+22，胜利少回2血", ARMOR, 9, BLAZE),
    PHOENIX("火羽坠", "生命低于一半时常规拳伤+22%", CHARM, 14, BLAZE),
    SPARK("引火", "开场6盾，重拳伤害+6%", BOON, 9, BLAZE),
    HOT_HAND("炽手", "攻击+7%", BOON, 13, BLAZE),
    ASH("余烬", "每战首次漏防减伤40%", BOON, 10, BLAZE),
    ERUPTION("喷发", "上勾拳伤害+46%", BOON, 17, BLAZE),

    EMPTY_PURSE("空钱囊", "不足10/20/30金，攻击+12/8/4%", RELIC, 14, FORTUNE),
    GILT_FANG("金蛙牙", "每10金暴伤+6%，最多18%", RELIC, 10, HUNT),
    LUNCHBOX("饭盒", "胜利回复3血，多得1金", RELIC, 12, FORTUNE),
    OBSIDIAN("黑曜石", "生命上限+10，防御+4", RELIC, 13, BLAZE);

    companion object {
        val classic = entries.take(PIGGY_BANK.ordinal)
        val ranked180 = entries.take(WAVE_DRILL.ordinal + 1)
    }

    val sleeve: String get() = when (this) {
        TALON -> "gear_feather"
        CINDER -> "gear_basalt"
        else -> "gear_" + name.lowercase()
    }

    val rarity = when {
        price >= 17 -> TrailRarity.LEGENDARY
        price >= 12 -> TrailRarity.RARE
        else -> TrailRarity.COMMON
    }

    fun description(readRings: Boolean) = when {
        !readRings -> desc
        dodgeShield > 0 -> "每战前3次闪避各得${dodgeShield}盾"
        this == SURF -> "完美闪避得6盾，每战3次"
        this == MOON -> "反击+20%，完美闪避回12耐"
        this == REFLUX -> "完美闪避后首拳+35%"
        else -> desc
    }
}

internal object TrailKits {
    val labels = listOf("破壁重拳", "连星快打", "铁壁守擂")
    val kits = listOf(setOf(BASALT, EMBER), setOf(SYNC, SCALE), setOf(PADDED, RAMPART))
    val tips = listOf("重拳起手，攒盾再破甲", "左右换手，用连招补盾", "带22盾入场，有盾增伤")
}

/** New runs have a fixed talent/glove snapshot. A null snapshot identifies a
 * pre-upgrade expedition, which keeps its uncapped, always-active blessings. */
internal class TrailBuild(
    items: Set<TrailItem>, val progression: RogueLoadout? = null,
    collected: Collection<TrailItem> = emptySet()
) {
    // Register before the slot cap is applied. Wearing a different item only
    // changes individual item effects, never school bonuses. Relics are separate.
    val collected: Set<TrailItem> = buildSet {
        collected.filterTo(this) { it.slot != RELIC }
        items.filterTo(this) { it.slot != RELIC }
    }
    // The insertion order is also the preview/replacement order, including after a save.
    val items: Set<TrailItem> = if (progression == null) items.toSet() else {
        val slots = IntArray(TrailSlot.entries.size)
        items.toList().asReversed().filter {
            ++slots[it.slot.ordinal] <= capacity(it.slot)
        }.asReversed().toSet()
    }
    val glove = this.items.firstOrNull { it.slot == GLOVE }
    val armor = this.items.firstOrNull { it.slot == ARMOR }
    val charm = this.items.firstOrNull { it.slot == CHARM }
    private val counts = IntArray(TrailSet.entries.size).also { out ->
        for (item in this.collected) out[item.set.ordinal]++
    }
    fun count(set: TrailSet) = counts[set.ordinal]
    fun tier(set: TrailSet) = TrailSet.tier(count(set))
    val links = TrailLink.entries.filter { it.active(this) }
    fun capacity(slot: TrailSlot) = when (slot) {
        BOON -> if (progression == null) Int.MAX_VALUE else 3
        RELIC -> if (progression == null) 0 else 2
        else -> 1
    }
    fun preview(item: TrailItem): TrailBuild {
        val limit = capacity(item.slot)
        if (item in items || limit == 0) return this
        // Modern runs enforce caps in the constructor, even on a restored snapshot.
        val kept = if (progression == null && item.slot != BOON)
            items.filterNot { it.slot == item.slot }.toSet() else items
        return TrailBuild(kept + item, progression, collected)
    }
    fun remove(item: TrailItem): TrailBuild =
        if (item !in items) this else TrailBuild(items - item, progression, collected)

    fun stats(gold: Int) = RogueStats(this, gold)
    val synergy = TrailSet.entries.filter { tier(it) > 0 }.joinToString(" · ") {
        if (tier(it) == TrailSet.FULL) "${it.label}5 ${it.pair}、${it.full}" else "${it.label}2 ${it.pair}"
    }
    private fun bonus(item: TrailItem, value: Int) = if (item in items) value else 0
    val maxHp = (100 + bonus(GIANT, 28) + bonus(HEART, 17) + bonus(PROVISION, 12) +
        bonus(FURNACE, 22) + bonus(OBSIDIAN, 10)).coerceAtMost(145) +
        2 * (progression?.body ?: 0)
    val healAfter = bonus(CLOAK, 6) + bonus(KEY, 6) + bonus(HERB, 5) + bonus(LUNCHBOX, 3) -
        bonus(FURNACE, 2) + if (tier(FORTUNE) == TrailSet.FULL) 9 else 0
    val goldAfter = bonus(COIN, 3) + bonus(BADGE, 2) + bonus(TIPS, 3) + bonus(LUNCHBOX, 1) +
        if (count(FORTUNE) >= 2) 3 else 0
    val discount = bonus(KEY, 1) + bonus(BADGE, 3) + bonus(BARGAIN, 2)
    val purchaseHeal = if (progression != null) bonus(RECEIPT, 5) else 0
    val startShield = bonus(RAMPART, 12) + bonus(BASTION, 10) + bonus(PROVISION, 8) + bonus(SPARK, 6) +
        if (count(GUARD) >= 2) 10 else 0
}

/** One instance per fight. Route progression, time, ranking and KO handling
 * stay with their existing owners. A paired strike counts only once. */
internal class TrailPower(build: TrailBuild, private val readRings: Boolean = false) {
    private val kit = build.items
    private val legacy = build.progression == null
    private val heavySet = build.count(BREAK) >= 2
    private val comboSet = build.count(CHAIN) >= 2
    private val switchSet = build.tier(CHAIN) == TrailSet.FULL
    private val counterSet = build.count(TIDE) >= 2
    private val parrySet = build.tier(TIDE) == TrailSet.FULL
    private val dodgeSet = build.tier(WIND) == TrailSet.FULL
    private val blockSet = build.tier(GUARD) == TrailSet.FULL
    private val blazeSet = build.count(BLAZE) >= 2
    private val links = build.links
    // The ring rules offer no ordinary blocks. Switch guard-only bonuses
    // once at the start of the fight, without changing an item's save key.
    private val dodgeShield = if (readRings)
        kit.sumOf { it.dodgeShield } + (if (blockSet) TrailSet.GUARD_BONUS else 0) else 0
    private fun bonus(item: TrailItem, value: Int) = if (item in kit) value else 0

    val pierce = bonus(WEDGE, 1) + bonus(CHISEL, 1) + if (build.tier(BREAK) == TrailSet.FULL) 1 else 0
    val lead = (bonus(CLOUD, 12) + bonus(WATCH, 10) + bonus(OMEN, 8) +
        if (build.count(WIND) >= 2) 8 else 0) / 100f
    private val guardSavings = if (readRings) 0 else bonus(BELL, 15) + bonus(BAND, 25) + bonus(PILLAR, 20)
    val staminaCost = (100 - guardSavings + bonus(GIANT, 12)) / 100f
    var shield = build.startShield.toFloat()
        private set
    var absorbedTotal = 0f
        private set
    var last = ""
        private set
    var serial = 0
        private set

    private var blows = 0
    private var previousLeft = false
    private var previousType: Punch? = null
    private var heavies = 0
    private var combos = 0
    private var misses = 0
    private var dodges = 0
    private var perfects = 0
    private var chargedHits = 0
    private var afterSlip = false
    private var perfectSlip = false
    private var shieldedHits = 0
    private var afterParry = false
    private var afterMiss = false
    private var cinderHits = 0
    private var afterWeak = false
    private var weakHits = 0
    private var shieldDisabled = false

    /** One-hit overtime removes the barrier without reporting a hit or
     * allowing a later parry to put a spent shield back on the HUD. */
    fun dropShield() {
        shieldDisabled = true
        shield = 0f
    }

    fun signal(text: String) {
        last = text
        serial++
    }

    fun restoreShield(value: Int): Int {
        if (shieldDisabled || value <= 0 || shield >= SHIELD_CAP) return 0
        val before = shield
        shield = min(SHIELD_CAP, shield + value)
        return kotlin.math.ceil(shield - before).toInt()
    }

    /** Use the actual lead punch; a promised attack or stale aim is not a hit.
     * Bonuses add instead of multiplying across schools. */
    fun strike(s: Strike, heavy: Boolean, vulnerable: Boolean, combo: Boolean,
               counter: Boolean, plate: Boolean, nova: Boolean): Float {
        if (s.part == null || s.guardAtContact == true) return 1f
        val kind = s.motionType
        val swapped = blows > 0 && s.left != previousLeft
        val varied = previousType != null && kind != previousType
        previousLeft = s.left
        previousType = kind
        blows++
        // The modern stat panel and damage formula already include this flat attack bonus.
        var percent = if (legacy) bonus(COIN, 6) else 0
        var guard = 0
        if (shield > 0f) percent += bonus(PADDED, 15)
        if (heavy) {
            heavies++
            percent += bonus(BASALT, 18) + bonus(WEIGHT, 12) + bonus(FAULT, 8)
            if (heavySet) percent += 12
            if (vulnerable) percent += bonus(CORE, 40)
            if (heavies <= 2) guard += bonus(EMBER, 5)
        } else percent += bonus(BEAT, 16)
        if (swapped) {
            percent += bonus(SYNC, 18) + bonus(SWITCH, 20)
            if (switchSet) percent += 18
        }
        if (combo) {
            combos++
            percent += bonus(TAG, 32) + bonus(FINALE, 36)
            if (comboSet) percent += 25
            if (combos <= 3) guard += bonus(SCALE, 4)
        }
        if (counter) {
            percent += bonus(FOAM, 36) + bonus(MOON, 20) + bonus(TURN, 20) + bonus(DAWN, 15)
            if (counterSet) percent += 24
        }
        if (blows == 1) percent += bonus(FIRST_LIGHT, 85)
        if (varied) percent += bonus(SWIFT, 28)
        if (vulnerable) {
            percent += bonus(HOLLOW, 20)
            if (varied) percent += bonus(SCOPE, 38)
            if (++weakHits <= 3) guard += bonus(NIGHTMAIL, 4)
        }
        if (afterWeak) percent += bonus(AFTERGLOW, 30)
        afterWeak = vulnerable
        if (heavy) percent += bonus(SPARK, 6)
        if (kind == Punch.UPPER) percent += bonus(ERUPTION, 46)
        if (plate) percent += bonus(WEDGE, 55) + bonus(FAULT, 35)
        if (nova) percent += bonus(DAWN, 65)
        if (blows % 3 == 0) percent += bonus(RHYTHM, 65)
        if (kind.isStraight) percent += bonus(LINE, 18)
        if (kind == Punch.HOOK || kind == Punch.UPPER) percent += bonus(ARC, 32)
        if (s.part == Part.LEFT || s.part == Part.RIGHT) percent += bonus(FLANK, 30)
        if (chargedHits > 0) {
            percent += 35
            chargedHits--
        }
        if (s.type == Punch.CHARGE) {
            percent += bonus(RESERVOIR, 22)
            if (ANCHOR in kit) chargedHits = 2
        }
        if (afterSlip) {
            percent += bonus(FEATHER, 45) + bonus(GALE, 25)
            if (dodgeSet) percent += 45
        }
        if (afterParry) percent += bonus(REFLUX, 35)
        if (afterMiss) percent += bonus(RIPPLE, 55) + if (blazeSet) 35 else 0
        if (cinderHits > 0) {
            percent += 28
            cinderHits--
        }
        // Check the shield at contact, before armour can reward this hit.
        if (shield > 0f) shieldedHits++
        val beforeLinks = percent
        for (link in links) {
            val active = when (link) {
                TrailLink.SWITCH_HEAVY -> swapped && heavy
                TrailLink.SLIP_REPLY -> perfectSlip
                TrailLink.SHIELD_STREAK -> shield > 0f && shieldedHits % 3 == 0
                TrailLink.HUNT_WEAK -> varied && vulnerable
            }
            if (active) percent += link.bonus
        }
        afterSlip = false
        perfectSlip = false
        afterParry = false
        afterMiss = false
        val gained = restoreShield(guard)
        percent = min(percent, MAX_BONUS)
        when {
            percent > beforeLinks -> signal("联动 +${percent - beforeLinks}%")
            gained > 0 -> signal("护盾 +$gained")
            plate && pierce > 0 -> signal("额外削甲 $pierce")
            percent > 0 -> signal(when {
                counter -> "反击 +$percent%"
                combo -> "连招 +$percent%"
                else -> "拳伤 +$percent%"
            })
        }
        return 1f + percent / 100f
    }

    fun pursuit(): Float {
        val percent = bonus(SEAL, 45) + bonus(FINALE, 20) + bonus(GALE, 35) + bonus(COMET, 28)
        if (percent > 0) signal("追打 +$percent%")
        return 1f + percent / 100f
    }

    /** Called once when a real defense resolves. Perfect dodges also count as
     * dodges. Holding a pose between two warnings does not regenerate shields. */
    fun defend(dodged: Boolean, perfect: Boolean): Float {
        var stamina = 0
        var guard = 0
        if (dodged) {
            afterSlip = true
            dodges++
            stamina += bonus(BREATH, 13)
            if (dodges <= 3) guard += dodgeShield
            if (dodges <= 3 && EAGLE in kit) {
                stamina += 15
                guard += 5
            }
        }
        if (perfect) {
            if (dodged) perfectSlip = true
            perfects++
            afterParry = true
            stamina += bonus(MOON, 12)
            if (perfects <= 3) guard += bonus(SURF, 6)
            if (parrySet) guard += 5
        }
        val gained = restoreShield(guard)
        when {
            gained > 0 -> signal("护盾 +$gained")
            stamina > 0 -> signal("回耐 +$stamina")
            dodged && (dodgeSet || FEATHER in kit || GALE in kit) -> signal("闪避 · 下拳增强")
            perfect && REFLUX in kit -> signal("完美 · 下拳增强")
        }
        return stamina.toFloat()
    }

    /** Guarded chip damage reaches this function after the game's normal
     * block reduction. Absorption cannot negate a failed dodge or earn a parry. */
    fun receive(dealt: Float, block: Boolean, defense: Float = 0f): Float {
        if (dealt <= 0f || !dealt.isFinite()) return 0f
        var reduced = bonus(RIPPLE, 10) + bonus(STONE, 10)
        if (block && !readRings) {
            reduced += bonus(BELL, 55) + bonus(PILLAR, 35)
            if (blockSet) reduced += 40
        } else if (!block) {
            afterMiss = true
            if (CINDER in kit) cinderHits = 2
            misses++
            if (misses == 1) reduced += bonus(ASH, 40)
            if (misses <= 2) reduced += bonus(AMBER, 55)
        }
        reduced = reduced.coerceAtMost(MAX_REDUCTION)
        // Defense and equipment share one cap before the shield absorbs damage.
        val geared = dealt * (100 - reduced) / 100f
        val left = if (defense > 0f)
            maxOf(dealt * (100 - MAX_REDUCTION) / 100f, geared * (100f / (100f + defense)))
        else geared
        val absorbed = min(shield, left)
        shield -= absorbed
        absorbedTotal += absorbed
        when {
            absorbed > 0f -> signal(if (shield == 0f) "护盾耗尽" else "护盾吸收")
            reduced > 0 -> signal("减伤 $reduced%")
        }
        return left - absorbed
    }

    companion object {
        const val SHIELD_CAP = 50f
        const val MAX_BONUS = 180
        const val MAX_REDUCTION = 75
    }
}
