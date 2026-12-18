package dev.naiquan

import dev.naiquan.TrailItem.*
import org.junit.Assert.*
import org.junit.Test

class TrailOverviewTest {
    @Test fun equippedTotalsMatchCombatTicketAndInspectingNeverWrites(){
        val saved=mutableListOf<String>()
        val run=TrailRun { saved.add(it) }
        run.begin(2,0,213)
        run.select(run.choices.first{it.kind==TrailKind.FIGHT}.lane)
        val ticket=requireNotNull(run.match)
        val snapshot=run.snapshot()
        val writes=saved.size
        val stats=run.overviewStats(false).associateBy{it.name}
        assertEquals(16,stats.size)
        assertEquals(ticket.stats.attack,stats.getValue("攻击倍率").delta)
        assertEquals(ticket.stats.defense,stats.getValue("防御力").total)
        assertEquals(22,stats.getValue("开场护盾").total)
        assertEquals(RogueCombat.chance(ticket.stats.crit,true),stats.getValue("弱点暴击").total)
        assertEquals(run.winGold(ticket.node),stats.getValue("对战奖励").total)
        assertEquals(run.winHeal,stats.getValue("胜后回血").total)
        assertTrue(run.overviewStats(true).none{it.name=="格挡耗耐"})
        assertEquals(snapshot,run.snapshot())
        assertEquals(writes,saved.size)
        assertEquals(stats.values.toList(),TrailRun(snapshot).overviewStats(false))
    }

    @Test fun collectedButRemovedGearCountsAndRelicsNeverCountTowardSets(){
        val run=TrailRun().apply{start(0,14)}
        val legacy=run.overviewStats(false)
        assertTrue(legacy.none{it.name.contains("暴击")})
        assertTrue(legacy.all{it.total==it.base+it.delta})
        val gear=TrailBuild(linkedSetOf(BASALT,EMBER,WEIGHT,SYNC,RECEIPT,NEEDLE),RogueLoadout())
        val empty=TrailSetOverview(gear)
        assertEquals(3,empty.progress(TrailSet.BREAK).count)
        assertEquals(0,empty.progress(TrailSet.FORTUNE).count)
        assertEquals(1,empty.missing(TrailLink.SWITCH_HEAVY))
        assertEquals("连星差1件",empty.linkHint(TrailLink.SWITCH_HEAVY))
        val equipped=TrailSetOverview(gear.preview(LINE))
        assertEquals(TrailLink.SWITCH_HEAVY,equipped.links.first())
        assertEquals("已联动",equipped.linkHint(TrailLink.SWITCH_HEAVY))
    }

    @Test fun linkGroupsCoverEverySchoolAndPrioritizeExistingEquipment(){
        assertEquals(TrailSet.entries.sortedBy{it.name},
            TrailLink.entries.flatMap{listOf(it.first,it.second)}.sortedBy{it.name})
        val gear=TrailBuild(linkedSetOf(TALON,NIGHTMAIL,SCOPE,COMET,SPARK,ASH,SHARP_EYE),RogueLoadout())
        val view=TrailSetOverview(gear)
        assertEquals(TrailLink.HUNT_WEAK,view.links.first())
        assertEquals(0,view.missing(TrailLink.HUNT_WEAK))
        assertEquals(5,view.progress(TrailSet.HUNT).tier)
        assertEquals(0,view.progress(TrailSet.HUNT).need)
        assertEquals(2,view.progress(TrailSet.BLAZE).tier)
        assertEquals(3,view.progress(TrailSet.BLAZE).need)
        val changed=TrailSetOverview(gear.remove(COMET))
        assertEquals(0,changed.progress(TrailSet.HUNT).need)
        assertEquals("5 件",changed.progress(TrailSet.HUNT).progress)
        assertEquals(view.activeSummary,changed.activeSummary)
    }

    @Test fun pagesSeparateSchoolsAndRetainTheOriginalReplacementOrder(){
        val bag=listOf(BASALT,SYNC,WEIGHT,SCALE,EMBER,LINE,WEDGE,RECEIPT,NEEDLE)
        val gear=TrailBuild(bag.toSet(),RogueLoadout())
        val original=gear.items.toList()
        val view=TrailSetOverview(gear)
        val pages=view.gearPages(bag,null)
        assertEquals(listOf("破壁","破壁","连星","藏品"),pages.map{it.name})
        assertTrue(pages.all{it.items.size in 1..3})
        assertEquals(bag.toSet(),pages.flatMap{it.items}.toSet())
        assertEquals(listOf(BASALT,WEDGE,SYNC),view.gearPages(bag,TrailSlot.GLOVE).flatMap{it.items})
        assertEquals("4/5",view.progress(TrailSet.BREAK).progress)
        assertEquals(original,gear.items.toList())
    }

    @Test fun collectionIncludesForgedPiecesAndMarksMissingOrStoredParts(){
        val gear=TrailBuild(setOf(WEDGE,NEEDLE),RogueLoadout(),listOf(BASALT,CHISEL))
        val view=TrailSetOverview(gear)
        val pieces=view.pieces(TrailSet.BREAK,listOf(WEDGE,BASALT,NEEDLE)).associate{it.item to it.state}
        assertEquals(TrailPieceState.WORN,pieces[WEDGE])
        assertEquals(TrailPieceState.RECORDED,pieces[CHISEL])
        assertEquals(TrailPieceState.STORED,pieces[BASALT])
        assertEquals(TrailPieceState.MISSING,pieces[WEIGHT])
        assertFalse(NEEDLE in pieces)
        assertEquals("破壁 2件",view.activeSummary)
        assertEquals(2,view.progress(TrailSet.BREAK).need)
        assertTrue(view.schools.all { view.pieces(it.school,emptyList()).size in 5..10 })
    }

    @Test fun lowerRestorationReadsAsPenaltyEvenWhenHealingIsPositive(){
        val stat=TrailStat("胜后回血",4,6,"","","")
        assertEquals("−2",stat.bonus)
        assertEquals("4",stat.value)
    }

    @Test fun activePairWinsTheTieWithTwoSinglePiecesAndOldRoutesHideUnavailableLinks(){
        val gear=TrailBuild(linkedSetOf(PADDED,RAMPART,CHISEL,BEAT),RogueLoadout())
        val view=TrailSetOverview(gear,expandedStock=false)
        assertEquals(TrailLink.SHIELD_STREAK,view.links.first())
        assertFalse(TrailLink.HUNT_WEAK in view.links)
        assertTrue(TrailLink.HUNT_WEAK in TrailSetOverview(gear).links)
    }
}
