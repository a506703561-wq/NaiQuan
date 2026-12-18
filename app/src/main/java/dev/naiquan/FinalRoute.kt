package dev.naiquan

/** Each campaign medal is a bit mask for victory and the two independent goals. */
internal object FinalRoute {
    private const val THREE_STARS = 0b111

    /** Old and elite challenges occupied the same three slots. A star can
     * carry over once per slot and never grants progress to a different form.
     * Timing and score records stay on the actual opponent difficulty. */
    fun mergeLegacy(legacy: IntArray): IntArray {
        val merged = IntArray(Campaign.mainIds.last() + 1)
        for (id in 1..merged.lastIndex) {
            val mask = legacy.getOrNull(id) ?: continue
            if (mask !in 1..THREE_STARS) continue
            val target = Campaign.mainId(id)
            merged[target] = merged[target] or mask
        }
        return merged
    }

    fun stars(medals: IntArray): Int = Campaign.mainIds.sumOf { medals[it].countOneBits() }

    fun firstUncleared(medals: IntArray): Int = Campaign.mainIds.firstOrNull {
        medals[it] and 1 == 0
    } ?: Campaign.mainIds.last()

    private fun missing(medals: IntArray) = Campaign.mainIds.firstOrNull {
        medals.getOrNull(it) != THREE_STARS
    }

    fun open(medals: IntArray): Boolean = missing(medals) == null
    fun firstMissing(medals: IntArray): Int = missing(medals) ?: Campaign.mainIds.last()
    fun ending(secretMode: Boolean, won: Boolean, awoken: Boolean): Boolean =
        secretMode && won && !awoken
}
