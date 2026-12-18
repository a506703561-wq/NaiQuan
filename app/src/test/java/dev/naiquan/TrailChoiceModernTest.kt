package dev.naiquan

import dev.naiquan.TrailItem.*
import org.junit.Assert.*
import org.junit.Test

class TrailChoiceModernTest {
    @Test fun payingForEquipmentPreviewsLostSavingsAndDefence() {
        val before = TrailBuild(setOf(SAVER, PIGGY_BANK), RogueLoadout())
        val purchase = TrailChoice(before, BASALT, 100, true, gold = 28, goldAfter = 19)
        assertTrue(purchase.stats, "防御-5" in purchase.stats)
        assertTrue(purchase.stats, "盾-2" in purchase.stats)
        assertTrue(purchase.stats, "攻击+2%" in purchase.stats)
        val free = TrailChoice(before, BASALT, 100, true, gold = 28)
        assertEquals("攻击+2%", free.stats)
        assertEquals(setOf(SAVER, PIGGY_BANK), before.items)
    }

    @Test fun relicReplacementComparesOnlyActiveSlots() {
        val before = TrailBuild(linkedSetOf(CATS_EYE, RED_THREAD), RogueLoadout())
        val offer = TrailChoice(before, FANG, 100, true)
        assertEquals(CATS_EYE, offer.removed)
        assertTrue("暴击-15%" in offer.stats)
        assertTrue("暴伤+30%" in offer.stats)
        assertEquals(0, offer.after.count(TrailSet.CHAIN))
        assertFalse(offer.gainedTier)
        assertEquals("2/2 槽", offer.shift)
    }

    @Test fun shieldPerkAndPreviousBlessingLimitTheGain() {
        val before = TrailBuild(setOf(RAMPART, BASTION, PROVISION, PADDED, PIGGY_BANK),
            RogueLoadout(perk = SoulPerk.GUARD))
        assertEquals(50, before.stats(30).totalShield)
        val next = TrailChoice(before, WEIGHT, 100, true, gold = 30, goldAfter = 22)
        assertEquals(49, next.after.stats(22).totalShield)
        assertTrue("盾-1" in next.stats)
    }
}
