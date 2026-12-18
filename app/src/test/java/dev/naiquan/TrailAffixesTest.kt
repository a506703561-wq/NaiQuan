package dev.naiquan

import org.junit.Assert.*
import org.junit.Test

class TrailAffixesTest {
    private fun TrailMap.board()=(0 until TrailMap.DEPTHS).flatMap(::row)

    @Test fun rankZeroSplitsPressureBetweenDurabilityAndDamageOnlyOnRankedTickets(){
        for(node in listOf(
            TrailNode(0,1,TrailKind.FIGHT,1,77),
            TrailNode(6,1,TrailKind.ELITE,5,77),
            TrailNode(14,1,TrailKind.BOSS,20,77,TrailBoss.ORBIT)
        )){
            fun ticket(rank:Int)=TrailMatch(node,TrailBuild(emptySet()),100,0,rank=rank)
            val base=ticket(-1)
            val ranked=ticket(0)
            val peak=ticket(15)
            assertEquals(TrailAffixes(),base.affixes)
            assertEquals(base.maxEnemyHp*1.25f,ranked.maxEnemyHp,.51f)
            assertEquals(base.enemyScale*1.20f,ranked.enemyScale,.0001f)
            assertEquals(1.5f,ranked.maxEnemyHp*ranked.enemyScale/(base.maxEnemyHp*base.enemyScale),.005f)
            assertEquals(base.maxEnemyHp*1.92f,peak.maxEnemyHp,.51f)
            assertEquals(base.enemyScale*2.10f,peak.enemyScale,.0001f)
        }
        val shop=TrailNode(2,1,TrailKind.SHOP,5,77)
        assertEquals(TrailAffixes(),TrailAffixes.forNode(0,shop))
        assertEquals(1.25f,TrailAffixes.forNode(0,shop,master=true).hpScale,.0001f)
        val free=Fight(TrailBoss.ORBIT.level,freeBoss=TrailBoss.ORBIT)
        assertEquals(free.bout.health.toFloat(),free.maxEnemyHp,0f)
    }

    @Test fun aLateShopAtRankFifteenStillAllowsATimedKnockoutWithAnOffensiveBuild(){
        val player=TrailCampaignTest()
        val build=TrailBuild(setOf(TrailItem.BASALT,TrailItem.EMBER,TrailItem.CORE,
            TrailItem.WEIGHT,TrailItem.HOLLOW,TrailItem.FAULT,TrailItem.SERRATION),
            RogueLoadout(SoulGlove.DAWN,SoulPerk.PIERCE,3,3,3))
        for(seed in listOf(1,17,42)){
            val master=TrailNode(12,1,TrailKind.ELITE,5,seed)
            val ticket=TrailMatch(master,build,build.maxHp,0,rank=15,master=true)
            val fight=player.fight(ticket)
            assertTrue(fight.ko && fight.time>0f)
        }
    }

    @Test fun seedsRestoreOffersAndNeitherBrowsingNorRaisingTheLastRankRerollsTheMap(){
        for(seed in listOf(Int.MIN_VALUE,-1,0,1,17,Int.MAX_VALUE)){
            val old=TrailMap(seed,0)
            assertTrue(old.board().none { it.outpost || it.kind==TrailKind.FORGE })
            assertEquals(TrailAffixes(),old.affixes(old.gate(14),emptyList()))
            for(rank in 0..15){
                val map=TrailMap(seed,0,rank)
                val saved=map.board()
                for(node in saved.reversed()){
                    val preview=map.preview(node,emptyList())
                    assertTrue(preview,preview.isNotBlank() && preview.length<=28)
                }
                assertEquals(saved,TrailMap(seed,0,rank).board())
                assertEquals(old.finalBoss,map.finalBoss)
                assertEquals(1,saved.count { it.boss!=null })
                assertEquals(3,saved.count { it.kind==TrailKind.FORGE })
                assertEquals(if(rank>=8)3 else 0,saved.count { it.outpost })
                assertEquals(map.finalBoss,map.gate(10).boss)
                assertTrue(TrailAffixes.rankTip(rank).length in 1..28)
            }
            assertEquals(TrailMap(seed,0,14).board(),TrailMap(seed,0,15).board())
        }
    }

    @Test fun ordinaryAndCommissionRoutesCanBeCompletedWithoutAnEliteOrPaidPurchase(){
        for(rank in listOf(0,7,8,14,15))for(seed in 0..50){
            val map=TrailMap(seed,0,rank)
            for(start in listOf(0,5,10)){
                val chapter=(start..start+4).flatMap(map::row)
                val forms=chapter.filter { it.isFight }.map { Campaign[it.level].form }
                assertEquals(forms.distinct(),forms)
                val entry=map.row(start).single { it.kind==TrailKind.EVENT }
                val ordinary=map.choices(start+1,entry.lane).first { it.kind==TrailKind.FIGHT }
                val bypass=map.choices(start+2,ordinary.lane).single { it.lane==1 }
                assertFalse(bypass.isFight)
                assertTrue(map.choices(start+3,bypass.lane).any { it.kind==TrailKind.FORGE })
                assertTrue(chapter.any { it.kind==TrailKind.SHOP })
                assertTrue(chapter.any { it.kind==TrailKind.REST })
                for(lane in 0..2){
                    assertTrue(map.choices(start+1,lane).any { it.kind==TrailKind.FIGHT })
                    assertTrue(map.choices(start+2,lane).any { !it.isFight })
                    assertTrue(map.choices(start+3,lane).all { !it.isFight })
                }
            }
        }
    }

    @Test fun outpostIsOptionalAndRelievesOnlyItsOwnGateAndTrial(){
        for(seed in 0..63){
            val map=TrailMap(seed,0,15)
            val route=mutableListOf<Int>()
            val rules=mutableSetOf<TrailTrial>()
            for(start in listOf(0,5,10)){
                val post=map.row(start+2).single { it.outpost }
                val gate=map.gate(start)
                val trial=map.trial(start,route)
                assertNotEquals(TrailTrial.NONE,trial)
                assertTrue(rules.add(trial))
                assertFalse(map.outpostCleared(gate.depth,route))
                val initial=map.affixes(gate,route)
                assertTrue(initial.shield>0)
                route.add(1)
                route.add(1)
                assertTrue(map.choices(start+2,route.last()).contains(post))
                assertFalse(map.outpostCleared(start+2,route))
                val bypass=route+1
                assertEquals(trial,map.trial(start+3,bypass))
                assertEquals(initial,map.affixes(gate,bypass))
                route.add(post.lane)
                val service=when(trial){
                    TrailTrial.FAMINE -> TrailKind.REST
                    TrailTrial.TARIFF -> TrailKind.SHOP
                    TrailTrial.LOCK -> TrailKind.CACHE
                    TrailTrial.NONE -> error("missing rank 15 trial")
                }
                assertTrue(map.choices(start+3,route.last()).any { it.kind==service })
                assertEquals(TrailTrial.NONE,map.trial(start+3,route))
                route.add(1)
                val resumed=TrailMap(seed,0,15)
                assertEquals(initial.copy(shield=0f,riposte=false),resumed.affixes(gate,route))
                assertEquals(TrailTrial.NONE,resumed.trial(start+4,route))
                route.add(gate.lane)
            }
            assertEquals(TrailTrial.entries.toSet()-TrailTrial.NONE,rules)
            assertEquals(TrailTrial.NONE,map.trial(15,route))
            assertEquals(TrailTrial.NONE,TrailMap(seed,0,14).trial(0,emptyList()))
        }
    }

    @Test fun ranksEscalateAndNeverAssignTheSameTraitTwice(){
        val pairs=mutableSetOf<List<Boolean>>()
        for(seed in 0..63){
            val elite=TrailNode(1,1,TrailKind.ELITE,5,seed)
            var previous=TrailAffixes()
            for(rank in 0..15){
                val a=TrailAffixes.forNode(rank,elite)
                if(rank>0){
                    assertTrue(a.hpScale>previous.hpScale)
                    assertTrue(a.damageScale>previous.damageScale)
                    assertTrue(a.defense>previous.defense)
                }
                val percentages=Regex("[0-9]+").findAll(TrailAffixes.rankTip(rank)).map{it.value.toInt()}.toList()
                assertEquals(a.hpScale,1f+percentages.first()/100f,.0001f)
                assertEquals(a.damageScale,1f+percentages.last()/100f,.0001f)
                assertEquals(rank>=2,a.shield>0f)
                assertEquals(rank in 1..3,a.weakArmor)
                val traits=listOf(a.riposte,a.frenzy,a.drain,a.pierce>0)
                assertEquals(when(rank){in 0..3->0; in 4..11->1; else->2},traits.count { it })
                if(rank>=12)pairs.add(traits)
                previous=a
            }
        }
        assertEquals(6,pairs.size)
    }
}
