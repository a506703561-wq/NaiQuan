package dev.naiquan

import kotlin.math.ceil

/** One optional extra strike per player realm. The match owns the 100-point cost
 * and five-second clock. A miss, covered zone or unbroken plate never wastes it. */
internal class PlayerRealm {
    var spent = true
        private set
    private var attemptAt = 0f

    fun open() {
        spent = false
        attemptAt = 0f
    }

    fun spend(remaining: Float, strike: Strike, exposed: Boolean): Boolean {
        if (spent || !remaining.isFinite() || remaining <= 0f || strike.part == null) return false
        if (strike.type != Punch.CHARGE && strike.type != Punch.DOUBLE) return false
        // The realm hint replaces the usual hit text. A stopped finisher needs
        // its own feedback so the player knows the bonus is still available.
        attemptAt = remaining
        if (!exposed) return false
        spent = true
        return true
    }

    fun hint(remaining: Float): String {
        if (!remaining.isFinite() || remaining <= 0f) return ""
        val second = ceil(remaining).toInt().coerceIn(1, 5)
        val recent = attemptAt - remaining in 0f..0.72f
        return when {
            spent && recent -> hit[second]
            spent -> unleashed[second]
            recent -> retained[second]
            else -> ready[second]
        }
    }

    companion object {
        const val BONUS = 36f
        val BONUS_LABEL = java.lang.String.format(java.util.Locale.ROOT,"%.1f",BONUS*Fight.DAMAGE_SCALE)
        private val ready = Array(6) { "蓄力拳或双拳齐出，打空当触发破晓拳  ${it}秒" }
        private val retained = Array(6) { "破晓拳还在，换个空当再打  ${it}秒" }
        private val hit = Array(6) { "破晓拳追加 $BONUS_LABEL 点伤害 · 拳域剩 ${it}秒" }
        private val unleashed = Array(6) { "每拳都算重拳 · 拳域剩 ${it}秒" }
    }
}
