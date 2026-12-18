package dev.naiquan

import org.junit.Assert.*
import org.junit.Test

private fun Fight.punchForDamage(part: Part, type: Punch = Punch.JAB, heavy: Boolean = false) {
    step(.02f, Controls(listOf(Strike(type, part, type != Punch.UPPER, heavy))))
}

private fun Fight.awaitFirstWarning() {
    repeat(1200) {
        if (qte > 0f) return
        step(.01f, Controls())
    }
    fail("Missing attack at level $level, phase=$phase, hp=$hp/$enemyHp")
}

/** Exercise a genuine heavy-critical KO with an empty energy gauge. */
internal fun Fight.knockOutWithFirstLevelHeavyCrit() {
    repeat(8) { punchForDamage(Part.CHEST) }
    awaitFirstWarning()
    assertTrue(armored)
    val side = if (opening == Part.LEFT) Part.RIGHT else Part.LEFT
    repeat(14) { punchForDamage(side) }
    assertEquals(17.6f, enemyHp, .001f)
    assertEquals(0, energy)
    punchForDamage(Part.BELLY, Punch.CHARGE)
    assertTrue(ko && hitCritical)
    assertEquals(Phase.BARRAGE, phase)
}

/** Four enhanced springs fill energy. Add seven off-target contacts during the
 * protected attack, including one unenhanced spring, to leave 19.28 HP.
 * A charged chest hit then leaves 6.68 HP for three 2.8-point rush hits. */
internal fun Fight.prepareThirdRushHitKnockout() {
    assertTrue(armored)
    val side = if (opening == Part.LEFT) Part.RIGHT else Part.LEFT
    punchForDamage(side)
    punchForDamage(side, Punch.UPPER)
    repeat(5) { punchForDamage(side) }
    assertTrue(armored && qte > 0f)
    assertEquals(100, energy)
    assertEquals(19.28f, enemyHp, .001f)
}

/** All expectations come from the original combat values, independent of the
 * production multiplier. Checks go through the public frame-input contract. */
class DamageScaleTest {
    private val idle = Controls()
    private val cover = Controls(cover = true)
    private fun bout(level: Int = 1, practice: Boolean = false) =
        Fight(level, seed = 77, training = practice).apply { step(bout.intro, idle) }

    private fun Fight.receive(input: Controls, late: Boolean = false) {
        awaitFirstWarning()
        repeat(200) {
            if (qte <= 0f) return
            step(.01f, if (late && qte > .18f) idle else input)
        }
        fail("Attack did not resolve at level $level")
    }

    @Test fun ordinaryContactsScaleBothWaysButKeepPointsAndBreakGain() {
        val attacking = bout()
        attacking.punchForDamage(Part.CHEST)
        assertEquals(6f * .70f, attacking.bout.health - attacking.enemyHp, .001f)
        assertEquals(10, attacking.score)
        assertEquals(10f, attacking.breakValue, .001f)
        assertEquals(1, attacking.hits)

        val defending = bout()
        defending.receive(idle)
        assertEquals(7f * .70f, 100f - defending.hp, .001f)
        assertEquals(10, defending.enemyScore)
        assertEquals(100f, defending.stamina, .001f)
    }

    @Test fun normalGuardScalesChipOnlyAndPerfectGuardStillCancelsEverything() {
        val guarded = bout()
        guarded.receive(cover)
        assertFalse(guarded.lastPerfect)
        assertEquals(7f * .30f * .70f, 100f - guarded.hp, .001f)
        assertEquals(3, guarded.enemyScore)
        // Cover costs 20 stamina per game second, plus the full five on contact.
        assertEquals(100f - 10f * guarded.window - 5f, guarded.stamina, .15f)
        val perfect = bout()
        perfect.receive(cover, late = true)
        assertTrue(perfect.lastPerfect)
        assertEquals(100f, perfect.hp, 0f)
        assertEquals(15, perfect.score)
        assertEquals(20, perfect.energy)
        assertEquals(22f, perfect.breakValue, .001f)
    }

    @Test fun bothSpringBonusesScaleOnceWithoutChangingComboRewards() {
        for (enhanced in listOf(false, true)) {
            val f = bout()
            f.punchForDamage(if (enhanced) Part.BELLY else Part.CHEST)
            val before = f.enemyHp
            val score = f.score
            f.punchForDamage(Part.HEAD, Punch.UPPER)
            val extra = if (enhanced) 8f else 4f
            assertEquals((6f + extra) * .70f, before - f.enemyHp, .001f)
            assertTrue(f.combo.startsWith("肚皮弹簧"))
            assertEquals(enhanced, f.combo.endsWith("+"))
            assertEquals(30, f.score - score)
            assertEquals(25, f.energy)
        }
    }

    @Test fun aChargeIntoTheGuardStillAppliesFullBreakPressureButReducedChip() {
        val f = bout(5)
        assertEquals(Part.HEAD, f.guardPart)
        val before = f.enemyHp
        f.punchForDamage(Part.HEAD, Punch.CHARGE)
        assertTrue(f.hitBlocked)
        assertEquals(18f * .30f * .70f, before - f.enemyHp, .001f)
        assertEquals(24f, f.breakValue, .001f)
        assertEquals(3, f.score)
        assertEquals(0, f.hits)
        assertEquals(3, f.armor)
    }

    @Test fun armorRetainsDurabilityAndAHeavyBreakStillPiercesThePlate() {
        val f = bout(17)
        val before = f.enemyHp
        f.punchForDamage(Part.BELLY, Punch.CHARGE)
        assertEquals(1, f.armor)
        assertEquals(18f * .45f * .70f, before - f.enemyHp, .001f)
        val afterPlate = f.enemyHp
        f.punchForDamage(Part.BELLY, heavy = true)
        assertEquals(0, f.armor)
        assertTrue(f.hitCritical)
        assertEquals(12f * 1.55f * .70f, afterPlate - f.enemyHp, .001f)
        assertEquals(1, f.launches)
    }

    @Test fun playerRealmScalesTheSingleBonusAndBaseHitTogether() {
        val f = bout()
        repeat(5) { f.receive(cover, late = true) }
        assertEquals(100, f.energy)
        assertTrue(f.unleash())
        val neutral = if (f.opening == Part.LEFT) Part.RIGHT else Part.LEFT
        val before = f.enemyHp
        f.punchForDamage(neutral, Punch.CHARGE)
        assertTrue(f.hitNova)
        assertFalse(f.realmReady)
        assertEquals((18f + 36f) * .70f, before - f.enemyHp, .001f)
    }

    @Test fun trainingRegistersRealHitsOnEitherSideWithoutRemovingHealth() {
        val f = bout(practice = true)
        f.punchForDamage(Part.CHEST, Punch.CHARGE)
        assertEquals(1, f.hits)
        assertEquals(10, f.score)
        assertEquals(f.bout.health.toFloat(), f.enemyHp, 0f)
        f.receive(idle)
        assertTrue(f.enemyScore > 0)
        assertEquals(100f, f.hp, 0f)
    }

    @Test fun trainingAlsoSuppressesFollowUpAndBreachDamage() {
        val f = bout(practice = true)
        val full = f.enemyHp
        f.drill("BARRAGE")
        f.step(1.5f, idle)
        repeat(6) {
            f.step(.10f, Controls(listOf(Strike(Punch.JAB, f.ring, true, ring = f.ringIndex))))
        }
        f.step(.25f, idle)
        assertTrue(f.followWon)
        assertEquals(75, f.score)
        assertEquals(full, f.enemyHp, 0f)

        f.drill("BREACH")
        f.receive(cover, late = true)
        assertTrue(f.breach > 0f)
        f.punchForDamage(Part.HEAD, Punch.CHARGE)
        assertTrue(f.breached)
        assertEquals(full, f.enemyHp, 0f)
        assertEquals(100f, f.hp, 0f)
    }

    @Test fun aCleanIncomingHitStillDecidesOvertime() {
        val f = bout()
        f.step(f.bout.duration, idle)
        assertTrue(f.overtime)
        assertEquals(1f, f.hp, 0f)
        f.receive(idle)
        assertTrue(f.resolved)
        assertFalse(f.rescue || f.won)
        assertEquals(0f, f.hp, 0f)
    }
}
