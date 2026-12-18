package dev.naiquan

import kotlin.random.Random

/** The combat ticket is frozen at entry. Neither changing a profile nor
 * opening the equipment panel can reroll a strike or change this opponent. */
internal class RogueCombat(private val ticket: TrailMatch, private val power: TrailPower) {
    private val stats = ticket.stats
    private val affixes = ticket.affixes
    private val glove = ticket.glove
    private val perk = ticket.perk
    // Isolated from the opponent's RNG and the drop table.
    private val dice = Random(ticket.seed xor 0x4E514352)

    private var dawnHits = 0
    private var fireLeft: Boolean? = null
    private var fireReady = false
    private var slips = 0
    private var afterSlip = false
    private var slipCritical = false
    private var purpleUsed = false
    private var purpleReady = false
    private var pursuitUsed = false
    private val hunts = ticket.build.tier(TrailSet.HUNT) == TrailSet.FULL
    private val blazes = ticket.build.tier(TrailSet.BLAZE) == TrailSet.FULL
    private val phoenix = TrailItem.PHOENIX in ticket.build.items
    private var huntCharges = 4
    private var blazeCharges = 3
    private var healed = false
    var flawless = true
        private set
    var riposte = false
        private set

    init {
        power.restoreShield(stats.startShield + if (perk == SoulPerk.GUARD) 5 else 0)
    }

    fun shieldBroken() { riposte = affixes.riposte }
    fun riposteStarted() { riposte = false }

    fun beginPursuit() {
        if (glove == SoulGlove.PURPLE && !purpleUsed) {
            purpleReady = true
            purpleUsed = true
            power.signal("极紫 · 下拳必暴")
        }
    }

    /** Called only after the perfect dodge has actually resolved. */
    fun perfectDodge(): Float {
        slips++
        afterSlip = true
        if (perk == SoulPerk.DODGE && slips == 1) {
            slipCritical = true
            power.signal("回身击 · 下拳必暴")
        }
        return if (glove == SoulGlove.ICE && slips <= 2) 10f else 0f
    }

    data class Hit(val critical: Boolean, val scale: Float)

    /** A paired strike and an overlap between a moving and fixed weak point
     * each have just one roll. A deflection cannot consume a next-hit effect. */
    fun hit(s: Strike, heavy: Boolean, weak: Boolean, eligible: Boolean,
            counter: Boolean, lowHealth: Boolean, pursuit: Boolean = false): Hit {
        val attack = 1f + stats.attack / 100f
        // Deflected blows still deal chip damage. Fixed penetration depends
        // on punch weight, not on whether the hit may spend a one-shot effect.
        val flat = fixedPenetration(stats, perk, heavy)
        if (!eligible) {
            return Hit(false, attack * remainingDamage(affixes.defense, stats.penPct, flat))
        }
        val critical = purpleReady || slipCritical || dice.nextInt(100) < chance(stats.crit, weak)
        val critDamage = stats.critDamage + if (purpleReady && slipCritical) 15 else 0
        val impact = when {
            critical -> critDamage / 100f
            weak -> 1.15f
            else -> 1f
        }
        var bonus = if (counter && lowHealth) stats.lowCounter else 0
        // Count resolved contacts, not attempts or damage ticks. No charge can
        // recharge on crossing half health again or bypass the overtime cap.
        if (hunts && critical && huntCharges > 0) {
            huntCharges--
            val gained = power.restoreShield(3)
            if (gained > 0) power.signal("猎星 · 护盾 +$gained")
        }
        if (lowHealth) {
            if (phoenix && !pursuit) bonus += 22
            if (blazes && blazeCharges > 0) {
                blazeCharges--
                val gained = power.restoreShield(5)
                if (gained > 0) power.signal("逆燃 · 护盾 +$gained")
            }
        }
        if (glove == SoulGlove.DAWN && heavy && weak && dawnHits < 2) {
            dawnHits++
            val gained = power.restoreShield(3)
            if (gained > 0) power.signal("破晓 · 护盾 +$gained")
        }
        if (glove == SoulGlove.FIRE) {
            if (fireReady) {
                if (s.motionType == Punch.UPPER) {
                    bonus += 25
                    power.signal("赤焰 · 上勾拳 +25%")
                    fireReady = false
                    fireLeft = null
                }
            } else {
                if (fireLeft == !s.left) {
                    fireReady = true
                    power.signal("赤焰 · 上勾拳就绪")
                }
                fireLeft = s.left
            }
        }
        val ignore = weak && affixes.weakArmor || pursuit && !pursuitUsed && stats.firstPursuit
        val percent = stats.penPct + if (afterSlip) stats.dodgePenPct else 0
        val through = if (ignore) 1f else remainingDamage(affixes.defense, percent, flat)
        if (pursuit) pursuitUsed = true
        afterSlip = false
        slipCritical = false
        purpleReady = false
        return Hit(critical, attack * (1f + bonus / 100f) * impact * through)
    }

    fun guardCost() = if (affixes.drain) 1.35f else 1f

    /** Gear reduction and defense share a cap. TrailPower pays the shield
     * only after both reductions. Signature move timing and quotas stay fixed. */
    fun receive(raw: Float, block: Boolean, enraged: Boolean): Float {
        val incoming = if (enraged && affixes.frenzy) raw * 1.25f else raw
        val defense = stats.defense * (100 - affixes.pierce.coerceIn(0, 100)) / 100f
        val loss = power.receive(incoming, block, defense)
        if (loss > 0f) flawless = false
        return loss
    }

    /** Healing never revives a KO, cancels a signature, or restores flawless status. */
    fun afterLoss(before: Float, hp: Float, maxHp: Int): Float {
        if (perk == SoulPerk.VITAL && !healed && before > maxHp * .30f && hp > 0f && hp <= maxHp * .30f) {
            healed = true
            power.signal("回春 · 生命 +6")
            return minOf(maxHp.toFloat(), hp + 6f)
        }
        return hp
    }

    companion object {
        fun fixedPenetration(stats: RogueStats, perk: SoulPerk?, heavy: Boolean): Int {
            if (!heavy) return stats.pen
            return stats.pen + stats.heavyPen + (if (perk == SoulPerk.PIERCE) 10 else 0)
        }

        fun chance(base: Int, weak: Boolean) = (base + if (weak) 50 else 0).coerceIn(0, 95)

        fun remainingDamage(defense: Int, percent: Int, flat: Int): Float {
            val effective = (defense * (100 - percent.coerceIn(0, 100)) / 100f - flat).coerceAtLeast(0f)
            return maxOf(.25f, 100f / (100f + effective))
        }
    }
}
