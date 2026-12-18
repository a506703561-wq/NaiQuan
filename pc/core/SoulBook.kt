package dev.naiquan

private const val GLOVE_COST = 40

internal enum class SoulGlove(val label: String, val tip: String, val requirement: String) {
    PRACTICE("练习", "无额外效果", "初始持有"),
    DAWN("破晓", "每战前两次重拳命中弱点，各得 3 点护盾", "完成觉醒真结局"),
    FIRE("赤焰", "左右交替命中两次，下一记上勾拳伤害提高 25%", "$GLOVE_COST 蛙魂"),
    ICE("冰蓝", "每战前两次完美闪避，各恢复 10 点耐力", "$GLOVE_COST 蛙魂"),
    PURPLE("极紫", "每战首次破韧后下拳必暴，已有必暴则暴伤加 15 个百分点", "单局远征完成 3 次破韧追击"),
    LEGEND("传说", "每章首次无伤击败普通或精英对手，免费刷新一次奖励", "分别击败三位远征首领"),
    GOLD("招财", "每章前两场普通对战胜利，各多得 2 金", "$GLOVE_COST 蛙魂"),
    SEEK("寻宝", "每章首个补给箱多展示一项候选，仍只拿一件", "$GLOVE_COST 蛙魂")
}

internal enum class SoulPerk(val label: String, val tip: String, val branch: Int) {
    NONE("无专长", "任一路线升满后可选择一项专长", -1),
    PIERCE("穿透", "重拳无视 10 点防御", 0),
    DODGE("回身击", "每战首次完美闪避后的下一拳必暴", 0),
    VITAL("回春", "每战首次降至 30% 生命且仍存活时回复 6 点生命", 1),
    GUARD("护体", "每战开场获得 5 点护盾", 1),
    SHOP("讲价", "商店每件减 1 金，最低 1 金", 2),
    LUCK("招福", "每场胜利多得 1 金", 2)
}

/** Permanent profile. Run gold and the loadout frozen at departure belong to TrailRun. */
internal class SoulBook {
    var souls = 0
        private set
    var streak = 0
        private set
    var lastDay = -1L
        private set
    var glove = SoulGlove.PRACTICE
        private set
    var perk = SoulPerk.NONE
        private set
    private val levels = IntArray(3)
    private val gloves = mutableSetOf(SoulGlove.PRACTICE)
    // A bit per rank for each rival. A skipped rank stays unmarked.
    private val wins = IntArray(TrailBoss.entries.size)
    val highest: Int get() = 31 - wins.reduce { a, b -> a or b }.countLeadingZeroBits()
    val maxRank: Int get() = if (highest < 0) 0 else minOf(highest + 2, 15)

    fun level(branch: Int): Int = levels.getOrNull(branch) ?: 0
    fun cost(branch: Int): Int =
        if (branch in levels.indices && levels[branch] < 3) (levels[branch] + 1) * 6 else 0

    fun upgrade(branch: Int): Boolean {
        val fee = cost(branch)
        if (fee == 0 || souls < fee) return false
        souls -= fee
        levels[branch]++
        return true
    }

    fun choose(p: SoulPerk): Boolean {
        if (p == perk || p != SoulPerk.NONE && level(p.branch) != 3) return false
        perk = p
        return true
    }

    fun owns(g: SoulGlove): Boolean = g in gloves
    fun price(g: SoulGlove): Int = when (g) {
        SoulGlove.FIRE, SoulGlove.ICE, SoulGlove.GOLD, SoulGlove.SEEK -> GLOVE_COST
        else -> 0
    }

    fun buy(g: SoulGlove): Boolean {
        val fee = price(g)
        if (fee == 0 || souls < fee || owns(g)) return false
        souls -= fee
        gloves.add(g)
        return true
    }

    fun equip(g: SoulGlove): Boolean {
        if (g == glove || !owns(g)) return false
        glove = g
        return true
    }

    fun awaken(): Boolean {
        if (!gloves.add(SoulGlove.DAWN)) return false
        if (glove == SoulGlove.PRACTICE) glove = SoulGlove.DAWN
        return true
    }

    fun unlockBreak(): Boolean = gloves.add(SoulGlove.PURPLE)
    fun unlockLegend(): Boolean = gloves.add(SoulGlove.LEGEND)

    private fun credit(amount: Int): Int {
        val received = minOf(amount, Int.MAX_VALUE - souls)
        souls += received
        return received
    }

    /** Day is the device's local calendar date expressed as an epoch day. */
    fun canSign(day: Long): Boolean = day > lastDay

    fun sign(day: Long): Int {
        if (!canSign(day)) return 0
        streak = if (day == lastDay + 1 && streak < Int.MAX_VALUE) streak + 1 else 1
        lastDay = day
        return credit(reward(streak))
    }

    /** Called once per settled run. Clearing the same rank in a later run pays again. */
    fun clear(rank: Int, boss: TrailBoss): Int {
        if (rank !in 0..maxRank) return 0
        wins[boss.ordinal] = wins[boss.ordinal] or (1 shl rank)
        if (TrailBoss.entries.all(::unlocked)) unlockLegend()
        return credit(12 + 2 * rank)
    }

    fun cleared(rank: Int, boss: TrailBoss): Boolean =
        rank in 0..15 && wins[boss.ordinal] and (1 shl rank) != 0

    fun unlocked(boss: TrailBoss): Boolean = wins[boss.ordinal] != 0

    // Names, not ordinals, are persisted. The profile fits inside a single run-save field.
    fun encode(): String = listOf(
        "sb1", souls, lastDay, streak, levels.joinToString(","), glove.name, perk.name,
        SoulGlove.entries.filter(::owns).joinToString(",") { it.name },
        TrailBoss.entries.joinToString(",") { "${it.name}=${wins[it.ordinal]}" }
    ).joinToString(";")

    companion object {
        fun reward(streakDay: Int): Int = when {
            streakDay < 1 -> 0
            streakDay % 7 == 0 -> 10
            else -> 5
        }

        fun decode(raw: String): SoulBook {
            val parts = raw.split(';')
            if (parts.first() != "sb1") return SoulBook()
            return SoulBook().apply {
                // Recover independent fields so one unknown item cannot erase a valid wallet.
                souls = parts.getOrNull(1)?.toIntOrNull()?.takeIf { it >= 0 } ?: 0
                lastDay = parts.getOrNull(2)?.toLongOrNull()?.takeIf { it >= 0 } ?: -1L
                if (lastDay >= 0) streak = parts.getOrNull(3)?.toIntOrNull()?.takeIf { it > 0 } ?: 0
                val savedLevels = parts.getOrNull(4).orEmpty().split(',')
                for (branch in levels.indices) {
                    levels[branch] = savedLevels.getOrNull(branch)?.toIntOrNull()?.takeIf { it in 0..3 } ?: 0
                }
                val owned = parts.getOrNull(7).orEmpty().split(',')
                SoulGlove.entries.filterTo(gloves) { it.name in owned }
                SoulGlove.entries.find { it.name == parts.getOrNull(5) }?.let { equip(it) }
                SoulPerk.entries.find { it.name == parts.getOrNull(6) }?.let { choose(it) }
                for (entry in parts.getOrNull(8).orEmpty().split(',')) {
                    val key = entry.substringBefore('=')
                    val boss = TrailBoss.entries.find { it.name == key } ?: continue
                    val mask = entry.substringAfter('=', "").toIntOrNull() ?: continue
                    if (mask in 0..0xffff) wins[boss.ordinal] = mask
                }
            }
        }
    }
}
