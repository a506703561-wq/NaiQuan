package dev.naiquan

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.roundToInt

class RogueCombatTest {
    private val jab = Strike(Punch.JAB, Part.CHEST, true)
    private val idle = Controls()

    private fun ticket(
        roll: Int = 17, level: Int = 1, hp: Int = 100,
        kit: RogueLoadout = RogueLoadout(), items: Set<TrailItem> = emptySet(),
        traits: TrailAffixes = TrailAffixes(), master: Boolean = false,
        boss: TrailBoss? = null
    ): TrailMatch {
        val kind = when {
            boss != null -> TrailKind.BOSS
            master -> TrailKind.ELITE
            else -> TrailKind.FIGHT
        }
        val node = TrailNode(0, 1, kind, boss?.level ?: level, roll, boss)
        return TrailMatch(node, TrailBuild(items, kit), hp, 0, rank = 0, master = master, affixes = traits)
    }

    private fun round(ticket: TrailMatch) = Fight(ticket.node.level, seed = 37, trail = ticket).apply {
        step(bout.intro, idle)
    }

    private fun Fight.punch(s: Strike) = step(.02f, Controls(listOf(s)))

    @Test fun weakBonusIsAppliedOnceAndPenetrationIsPercentThenFlat() {
        assertEquals(10, RogueCombat.chance(10, false))
        assertEquals(60, RogueCombat.chance(10, true))
        assertEquals(95, RogueCombat.chance(60, true))
        assertEquals(.5f, RogueCombat.remainingDamage(100, 0, 0), .001f)
        assertEquals(80f, 120f * RogueCombat.remainingDamage(100, 50, 0), .001f)
        assertEquals(100f / 140f, RogueCombat.remainingDamage(100, 50, 10), .001f)
        assertEquals(1f, RogueCombat.remainingDamage(100, 100, 20), .001f)
        assertEquals(.25f, RogueCombat.remainingDamage(700, 0, 0), .001f)
    }

    @Test fun chanceNeverChangesTechniqueScoreBreakOrLaunchAndClassicRemainsDeterministic() {
        var ordinaryCrit = 0
        var weakCrit = 0
        val heavy = jab.copy(heavy = true)
        for (roll in 0..63) {
            val t = ticket(roll)
            val direct = round(t)
            direct.punch(heavy)
            val weak = round(t)
            weak.punch(heavy.copy(part = Part.BELLY))
            if (direct.hitCritical) ordinaryCrit++
            if (weak.hitCritical) weakCrit++
            assertEquals(0, direct.launches)
            assertEquals(1, weak.launches)
            assertEquals(18f, direct.breakValue, .001f)
            assertEquals(22f, weak.breakValue, .001f)
            assertEquals(10, direct.score)
            assertEquals(40, weak.score)
            assertEquals(weak.hitCritical, weak.hitDigits.single().crit)
        }
        assertTrue(ordinaryCrit in 1..23)
        assertTrue(weakCrit in 24..57)
        val old = round(TrailMatch(ticket().node, TrailBuild(emptySet()), 100, 0))
        old.punch(heavy.copy(part = Part.BELLY))
        assertTrue(old.hitCritical)
        assertEquals(12f * 1.55f * .70f, old.maxEnemyHp - old.enemyHp, .001f)
    }

    @Test fun oneContactCanBreakShieldAndTriggerBossWithoutPrintingExcessDamage() {
        val f = round(ticket(boss = TrailBoss.ECHO, traits = TrailAffixes(shield = 1f, hpScale = .03f)))
        val mark = Strike.Mark(.2f, .75f, -1.4f)
        val blow = jab.copy(type = Punch.CHARGE, guardAtContact = false, mark = mark)
        f.step(.02f, Controls(listOf(blow, blow)))
        assertNotNull(f.surge)
        val digit = f.hitDigits.single()
        assertEquals(mark, digit.mark)
        assertEquals(1, digit.shield)
        assertEquals((f.maxEnemyHp * .70f).roundToInt(), digit.hp)
        assertFalse(digit.practice)
        f.punch(blow)
        assertEquals(1, f.hitDigits.size)
    }

    @Test fun noHealthLossFromPracticeButRealAndPracticePursuitsAreReported() {
        val f = Fight(1, training = true)
        f.drill("GUARD")
        repeat(15) { f.punch(jab.copy(part = Part.HEAD)) }
        assertEquals(12, f.hitDigits.size)
        assertTrue(f.hitDigits.all { it.practice && it.hp > 0 })
        f.drill("BARRAGE")
        assertTrue(f.hitDigits.isEmpty())
        repeat(200) { if (!f.followReady) f.step(.01f, idle) }
        f.punch(jab.copy(part = f.ring, ring = f.ringIndex))
        assertTrue(f.hitDigits.single().practice)
        assertEquals(3, f.hitDigits.single().hp)
        assertEquals(f.maxEnemyHp, f.enemyHp, 0f)

        val fight = round(ticket(level = 5, kit = RogueLoadout(SoulGlove.PURPLE)))
        repeat(4) { fight.punch(jab.copy(part = Part.HEAD, heavy = true)) }
        fight.punch(jab.copy(part = Part.LEFT))
        fight.punch(jab.copy(part = Part.RIGHT))
        fight.punch(jab.copy(part = Part.LEFT, heavy = true))
        assertEquals(Follow.RUSH, fight.follow)
        assertEquals(0, fight.rogueBreaks)
        repeat(200) { if (!fight.followReady) fight.step(.01f, idle) }
        fight.punch(jab.copy(part = fight.ring, ring = fight.ringIndex))
        assertTrue(fight.hitDigits.last().crit)
        fight.punch(jab.copy(part = fight.ring, ring = fight.ringIndex))
        assertEquals(2, fight.followHits)
        assertEquals(1, fight.rogueBreaks)
    }

    @Test fun knockoutDigitsStopAtZeroAndScoringHitsCreateNoDigits() {
        val f = round(ticket(traits = TrailAffixes(hpScale = .02f)))
        f.punch(jab.copy(part = Part.BELLY, heavy = true))
        assertTrue(f.ko)
        assertEquals(f.maxEnemyHp.toInt(), f.hitDigits.single().hp)
        assertEquals(Phase.BARRAGE, f.phase)
        f.punch(jab.copy(part = f.ring, ring = f.ringIndex))
        assertEquals(1, f.hitDigits.size)
    }

    @Test fun gloveAndPerkChargesAreSpentOnValidHitsOnly() {
        val t = ticket(kit = RogueLoadout(SoulGlove.PURPLE, SoulPerk.DODGE))
        val combat = RogueCombat(t, TrailPower(t.build))
        combat.perfectDodge()
        combat.beginPursuit()
        val block = combat.hit(jab, false, false, false, false, false)
        assertFalse(block.critical)
        val next = combat.hit(jab, false, false, true, false, false, true)
        assertTrue(next.critical)
        assertEquals(1.65f, next.scale, .001f)

        val fire = ticket(kit = RogueLoadout(SoulGlove.FIRE))
        val flames = RogueCombat(fire, TrailPower(fire.build))
        fun strength(s: Strike): Float {
            val result = flames.hit(s, false, false, true, false, false)
            return result.scale / if (result.critical) 1.5f else 1f
        }
        assertEquals(1f, strength(jab), .001f)
        assertEquals(1f, strength(jab.copy(left = false)), .001f)
        assertEquals(1.25f, strength(jab.copy(type = Punch.UPPER)), .001f)
        assertEquals(1f, strength(jab.copy(type = Punch.UPPER)), .001f)
    }

    @Test fun openingShieldsAndLifeRecoveryHaveSeparateLimits() {
        val t = ticket(kit = RogueLoadout(SoulGlove.DAWN, SoulPerk.GUARD))
        val power = TrailPower(t.build)
        val combat = RogueCombat(t, power)
        repeat(3) { combat.hit(jab, true, true, true, false, false) }
        assertEquals(11f, power.shield, .001f)
        assertEquals(0f, combat.receive(8f, false, false), .001f)
        assertTrue(combat.flawless)
        assertEquals(2f, combat.receive(5f, false, false), .001f)
        assertFalse(combat.flawless)

        val ice = ticket(kit = RogueLoadout(SoulGlove.ICE, SoulPerk.VITAL))
        val frost = RogueCombat(ice, TrailPower(ice.build))
        repeat(2) { assertEquals(10f, frost.perfectDodge(), 0f) }
        assertEquals(0f, frost.perfectDodge(), 0f)
        assertEquals(0f, frost.afterLoss(40f, 0f, 100), 0f)
        assertEquals(36f, frost.afterLoss(40f, 30f, 100), 0f)
        assertEquals(27f, frost.afterLoss(36f, 27f, 100), 0f)
    }

    @Test fun firstPursuitPenetrationAndCounterBonusDoNotLeakIntoFollowingHits() {
        val t = ticket(kit = RogueLoadout(perk = SoulPerk.PIERCE),
            traits = TrailAffixes(defense = 100), items = setOf(TrailItem.INCH, TrailItem.LAST_STAND))
        val combat = RogueCombat(t, TrailPower(t.build))
        fun scale(pursuit: Boolean, low: Boolean, counter: Boolean): Float {
            val result = combat.hit(jab, true, false, true, counter, low, pursuit)
            return result.scale / if (result.critical) 1.5f else 1f
        }
        assertEquals(1f, scale(true, false, false), .001f)
        assertEquals(100f / 190f, scale(true, false, false), .001f)
        assertEquals(145f / 190f, scale(false, true, true), .001f)
        assertEquals(100f / 190f, scale(false, true, false), .001f)
    }

    @Test fun shieldRiposteAnnouncesANormalWindowAndEnemyTraitsRespectDefense() {
        val traits = TrailAffixes(shield = 2f, riposte = true, drain = true, pierce = 25, frenzy = true)
        val t = ticket(traits = traits, items = setOf(TrailItem.IRON_TOKEN))
        val f = round(t)
        f.punch(jab)
        assertEquals(0f, f.foeShield, .001f)
        assertEquals(2, f.hitDigits.single().shield)
        assertTrue(f.qte >= f.bout.window)
        val combat = RogueCombat(t, TrailPower(t.build))
        assertEquals(1.35f, combat.guardCost(), .001f)
        // 10 defense, 25% penetration. Enemy frenzy applies to ordinary attacks.
        assertEquals(100f / 107.5f * 20f, combat.receive(20f, false, false), .001f)
        assertEquals(100f / 107.5f * 25f, combat.receive(20f, false, true), .001f)
    }

    @Test fun thinArmorBypassesDefenseAtWeakPointsAndDodgePenetrationExpires() {
        val t = ticket(traits = TrailAffixes(defense = 100, weakArmor = true),
            items = setOf(TrailItem.RIPOSTE, TrailItem.SERRATION))
        val combat = RogueCombat(t, TrailPower(t.build))
        fun normalized(weak: Boolean): Float {
            val result = combat.hit(jab, false, weak, true, false, false)
            return result.scale / when {
                result.critical -> 1.5f
                weak -> 1.15f
                else -> 1f
            }
        }
        assertEquals(1f, normalized(true), .001f)
        combat.perfectDodge()
        assertEquals(100f / 144f, normalized(false), .001f)
        assertEquals(100f / 194f, normalized(false), .001f)
    }

    @Test fun masterDoubleKnockoutIsAnImmediateLossWithoutRescueOrTiebreak() {
        val f = round(ticket(level = 5, hp = 1, traits = TrailAffixes(hpScale = .01f), master = true))
        repeat(1000) { if (f.qte <= 0f) f.step(.01f, idle) }
        assertTrue(f.qte > 0f)
        f.step(f.qte, Controls(listOf(jab.copy(type = Punch.CHARGE, guardAtContact = false))))
        assertEquals(0f, f.hp, .001f)
        assertEquals(0f, f.enemyHp, .001f)
        assertTrue(f.resolved)
        assertFalse(f.won || f.overtime || f.rescue)
    }
}
