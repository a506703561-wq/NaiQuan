package dev.naiquan

import kotlin.random.Random

/**
 * A hidden endless match borrows a real, fitted body and a second school of attacks.
 * The chosen kit follows the body's skin. Campaign and reward data are never modified.
 * Keep this draw until the player advances so pausing and retrying cannot swap the kit.
 */
class ChaosRound private constructor(
    val bout: Bout,
    internal val school: Int
) {
    // Show only responses allowed by the selected rules. For a mixed first
    // cue the color is chosen when the move is announced, not on this screen.
    fun brief(readRings: Boolean): String {
        val dodge = when (school) { 5, 9, 12 -> Dodge.DUCK; else -> Dodge.LEAN }
        val response = when {
            school == 11 -> if (readRings) "红圈一拳打断" else "按提示左右格挡三拍"
            !readRings -> "可${dodge.label}"
            school == 12 -> "黄圈${dodge.label}"
            else -> "红圈打，黄圈${dodge.label}"
        }
        return "借招「${techniques.getValue(school)}」$response   ·   " +
            bout.base.label + grades.getValue(bout.armor) + "初始 ${bout.armor} 点"
    }

    /** The opponent opens with the borrowed technique and alternates it with its own.
     * The original threat supplies direction, evasion, opening and damage, so mixed
     * fights stay on the same QTE/armour path as story fights. */
    internal fun attack(ai: Opponent, sequence: Int, position: Int): Threat {
        if ((sequence + position) % 2 != 0) return ai.attack(bout.form)
        val borrowed = ai.attack(school)
        // FrogActing reads the leading 赫 / 苍 / 茈 to pose the arms. Keep the
        // original school in front even when another body performs the move.
        val name = borrowed.label
        val marked = if (SEPARATOR in name) name.replaceFirst(SEPARATOR, SEPARATOR + MARK)
                     else MARK + name
        return borrowed.copy(label = marked)
    }

    internal fun borrowed(move: String) = MARK in move

    companion object {
        private const val MARK = "借招·"
        private const val SEPARATOR = " · "

        // Only rows with two sampled kits are eligible. Each key is a campaign ID,
        // each alternate location matches tools/fit_plates.py and kit<ID>alt.glb.
        private val sites = mapOf(
            5 to Part.CHEST, 7 to Part.LEFT, 9 to Part.BELLY, 11 to Part.BELLY,
            14 to Part.CHEST, 15 to Part.LEFT, 16 to Part.BELLY, 17 to Part.CHEST,
            18 to Part.CHEST, 19 to Part.RIGHT, 20 to Part.LEFT
        )
        private val techniques = mapOf(
            2 to "弹跳冲撞", 3 to "弹簧突袭", 4 to "贴地飞扑", 5 to "比心佯攻",
            6 to "斥力推掌", 9 to "温柔拍击", 10 to "引力突袭", 11 to "紫色冲击",
            12 to "爱的抱抱"
        )
        private val grades = mapOf(3 to "轻甲", 4 to "中甲", 6 to "重甲")
        private val noGoal = Goal(Stat.NONE)

        fun roll(previous: ChaosRound?, streak: Int, random: Random = Random.Default): ChaosRound {
            val hosts = sites.keys.filterNot { it == previous?.bout?.id }
            // Later wins bias the next draw toward elites and bosses without removing
            // earlier forms from the shuffle. The first encounter may be any form.
            val hard = random.nextInt(10) < streak.coerceIn(0, 6)
            val level = (if (hard) hosts.filter { it >= 14 } else hosts).random(random)
            val original = Campaign[level]
            val skill = techniques.keys.filter {
                it != original.form && it != previous?.school &&
                    // Rolling and four-footed bodies cannot make a two-handed sign.
                    (original.form !in 2..4 || it in 2..4 || it == 11)
            }.random(random)
            val other = sites.getValue(level)
            val plate = when (previous?.bout?.base) {
                original.base -> other
                other -> original.base
                else -> if (random.nextBoolean()) other else original.base
            }
            val durability = grades.keys.filterNot { it == previous?.bout?.armor }.random(random)
            val match = original.copy(
                name = "混搭 · " + original.name.removeSuffix("再战"),
                base = plate, armor = durability, a = noGoal, b = noGoal
            )
            return ChaosRound(match, skill)
        }
    }
}
