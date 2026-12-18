package dev.naiquan

import org.junit.Assert.*
import org.junit.Test

/** Exercise actual map choices, combat, one-use tickets and saved state together. */
class ModernJourneyTest {
    private val player=TrailCampaignTest()

    private fun reload(run:TrailRun):TrailRun {
        val saved=run.snapshot()
        return TrailRun(saved).also {
            assertEquals(saved,it.snapshot())
            assertEquals(run.soul.encode(),it.soul.encode())
            assertEquals(run.active.toList(),it.active.toList())
            assertEquals(run.offers,it.offers)
            assertEquals(run.history,it.history)
            assertEquals(run.node,it.node)
        }
    }

    private fun fresh(seed:Int):TrailRun=TrailRun().apply {
        soul.awaken()
        saveSoul()
        begin(0,0,seed)
        assertEquals(0,rank)
        assertEquals(TrailStage.MAP,stage)
    }

    @Test fun rankZeroClearSurvivesReloadAndOnlyANewRunPaysAgain(){
        val seed=(0..127).first { TrailMap(it,0,0).finalBoss==TrailBoss.ECHO }
        val priority=listOf(TrailKind.CACHE,TrailKind.REST,TrailKind.EVENT,TrailKind.SHOP,
            TrailKind.FORGE,TrailKind.FIGHT,TrailKind.ELITE,TrailKind.BOSS)
        var run=fresh(seed)
        repeat(2){ attempt ->
            if(attempt>0){
                run.abandon()
                run.begin(0,0,seed)
            }
            repeat(TrailMap.DEPTHS){ depth ->
                assertEquals(TrailStage.MAP,run.stage)
                assertEquals(depth,run.depth)
                val next=run.choices.minBy { priority.indexOf(it.kind) }
                run.select(next.lane)
                run=reload(run)
                if(next.isFight){
                    val ticket=requireNotNull(run.match)
                    assertEquals(0,ticket.rank)
                    val f=player.fight(ticket)
                    run.finish(f)
                    val settled=run.snapshot()
                    run.finish(f)
                    run.creditFinalHits(f)
                    assertEquals(settled,run.snapshot())
                    run=reload(run)
                    run.finish(f)
                    assertEquals(settled,run.snapshot())
                    if(next.boss==null){
                        assertEquals(TrailStage.REWARD,run.stage)
                        run.take(0)
                    }
                }else when(next.kind){
                    TrailKind.CACHE -> run.take(0)
                    TrailKind.REST -> run.decide(0)
                    else -> run.leave()
                }
                assertEquals(depth+1,run.depth)
            }
            assertEquals(TrailStage.CLEAR,run.stage)
            assertEquals(12,run.soulReward)
            assertEquals(12*(attempt+1),run.soul.souls)
            assertTrue(run.soul.cleared(0,TrailBoss.ECHO))
            assertTrue(run.unlocked(TrailBoss.ECHO))
            assertEquals(2,run.soul.maxRank)
        }
        run.abandon()
        run.begin(0,3,seed)
        assertEquals(TrailStage.START,run.stage)
        run.begin(0,2,seed)
        assertEquals(2,reload(run).rank)
        assertFalse(run.soul.cleared(1,TrailBoss.ECHO))
        assertEquals(24,run.soul.souls)
    }

    @Test fun oldCrisisBadgeSurvivesWithoutSkippingRanksOrPayingSouls(){
        val badge=1 shl (TrailBoss.entries.size+TrailBoss.RIFT.ordinal)
        val old="v1|START|0|CRISIS|0|100|0|0|0|8|$badge||-1||||"
        val run=TrailRun(old)
        run.soul.awaken()
        run.saveSoul()
        run.begin(0,1,19)
        assertEquals(TrailStage.START,run.stage)
        run.begin(0,0,19)
        val restored=reload(run)
        assertEquals(0,restored.rank)
        assertEquals(0,restored.soul.souls)
        assertEquals(0,restored.soul.maxRank)
        assertEquals(listOf(TrailBoss.RIFT),TrailBoss.entries.filter(restored::unlocked))
        assertFalse(restored.soul.cleared(0,TrailBoss.RIFT))
    }

    @Test fun frozenGoldGloveAndLuckCountOnlyTheFirstTwoOrdinaryWinsForTheBonus(){
        var run=TrailRun()
        run.soul.awaken()
        repeat(14){ run.soul.sign(20800L+it) }
        repeat(3){ assertTrue(run.soul.upgrade(2)) }
        assertTrue(run.soul.choose(SoulPerk.LUCK))
        assertTrue(run.soul.buy(SoulGlove.GOLD))
        assertTrue(run.soul.equip(SoulGlove.GOLD))
        run.saveSoul()
        val seed=(0..255).first { s ->
            val map=TrailMap(s,0,0)
            map.row(1)[1].kind==TrailKind.FIGHT && map.row(2).any { it.kind==TrailKind.FIGHT }
        }
        run.begin(0,0,seed)
        assertEquals(15,run.gold)
        assertTrue(run.soul.choose(SoulPerk.NONE))
        assertTrue(run.soul.equip(SoulGlove.DAWN))
        run.saveSoul()
        repeat(3){ depth ->
            run=reload(run)
            val n=if(depth==1)run.choices.single { it.lane==1 }
                else run.choices.first { it.kind==TrailKind.FIGHT }
            val payout=7+1+if(depth<2)2 else 0
            assertEquals(payout,run.winGold(n))
            val before=run.gold
            run.select(n.lane)
            val ticket=requireNotNull(run.match)
            assertEquals(SoulGlove.GOLD,ticket.glove)
            assertEquals(SoulPerk.LUCK,ticket.perk)
            run.finish(player.fight(ticket))
            assertEquals(before+payout,run.gold)
            assertEquals(minOf(depth+1,2),run.bonusWins)
            run.leave()
        }
        run.abandon()
        run.begin(0,0,seed)
        assertEquals(SoulGlove.DAWN,run.loadout?.glove)
        assertEquals(SoulPerk.NONE,run.loadout?.perk)
        assertEquals(0,run.bonusWins)
    }

    @Test fun streakSurvivesRestartAndRouteDamageWithoutChangingAnActiveLoadout(){
        var saved=""
        val day=20800L
        val run=TrailRun { saved=it }
        run.soul.awaken()
        run.begin(0,0,29)
        val equipped=run.loadout
        repeat(6){ assertEquals(5,run.soul.sign(day+it)) }
        run.saveSoul()
        val resumed=TrailRun(saved){ saved=it }
        assertEquals(0,resumed.soul.sign(day+5))
        assertEquals(0,resumed.soul.sign(day-1))
        assertEquals(10,resumed.soul.sign(day+6))
        assertEquals(40,resumed.soul.souls)
        assertTrue(resumed.soul.buy(SoulGlove.SEEK))
        assertTrue(resumed.soul.equip(SoulGlove.SEEK))
        resumed.saveSoul()
        val current=TrailRun(saved)
        assertEquals(equipped,current.loadout)
        assertEquals(SoulGlove.DAWN,current.loadout?.glove)
        assertEquals(0,current.soul.souls)
        assertEquals(SoulGlove.SEEK,current.soul.glove)
        // The valid permanent profile must survive a truncated route tail.
        val recovered=TrailRun(saved.substringBeforeLast('|').substringBeforeLast('|'))
        assertEquals(TrailStage.START,recovered.stage)
        assertEquals(current.soul.encode(),recovered.soul.encode())
        assertEquals(0,recovered.soul.sign(day+6))
        assertEquals(5,recovered.soul.sign(day+8))
        assertEquals(1,recovered.soul.streak)
        recovered.begin(0,0,29)
        assertEquals(SoulGlove.SEEK,recovered.loadout?.glove)
        recovered.select(recovered.choices.single { it.kind==TrailKind.CACHE }.lane)
        assertEquals(4,recovered.offers.distinct().size)
        assertTrue(reload(recovered).seekUsed)
    }

    /** The centre lane at the first compulsory fight keeps access to either shop. */
    /** Same starting build and route for both ranks. This is a perfect
     * input feasibility check, not an estimate of the player's win rate. */
    @Test fun allFinalBossesRemainReachableAndBeatableAcrossTheLastTrialBoundary(){
        val priority=listOf(TrailKind.CACHE,TrailKind.REST,TrailKind.ELITE,TrailKind.FIGHT,
            TrailKind.EVENT,TrailKind.SHOP,TrailKind.FORGE,TrailKind.BOSS)
        for(boss in TrailBoss.entries){
            val seed=(0..127).first { TrailMap(it,0,15).finalBoss==boss }
            val routes=mutableListOf<List<Int>>()
            for(rank in 14..15){
                var run=TrailRun()
                val book=run.soul
                book.awaken()
                for(r in 0..13)assertTrue(book.clear(r,TrailBoss.ECHO)>0)
                for(branch in 0..2)repeat(3){assertTrue(book.upgrade(branch))}
                assertTrue(book.choose(SoulPerk.PIERCE))
                run.begin(0,rank,seed)
                repeat(TrailMap.DEPTHS){ depth ->
                    assertEquals(depth,run.depth)
                    val next=run.choices.minBy { priority.indexOf(it.kind) }
                    run.select(next.lane)
                    run=reload(run)
                    if(next.isFight){
                        val ticket=requireNotNull(run.match)
                        assertEquals(rank,ticket.rank)
                        if(next.boss!=null)assertEquals(boss,next.boss)
                        run.finish(player.fight(ticket))
                        if(next.boss==null)run.take(0)
                    }else when(next.kind){
                        TrailKind.CACHE -> run.take(0)
                        TrailKind.REST -> run.decide(0)
                        else -> run.leave()
                    }
                }
                run=reload(run)
                assertEquals(TrailStage.CLEAR,run.stage)
                assertEquals(12+2*rank,run.soulReward)
                assertTrue(run.soul.cleared(rank,boss))
                routes.add(run.history.toList())
            }
            assertEquals(routes.first(),routes.last())
        }
    }

    private fun shop():TrailRun {
        // A tariff chapter moves the shop from the crossing to the next camp.
        // Select a real route with a shop on the third floor for this fixture.
        val seed=(0..127).first { n -> TrailMap(n,0,0).choices(2,1).any { it.kind==TrailKind.SHOP } }
        val run=fresh(seed)
        run.select(run.choices.single { it.kind==TrailKind.CACHE }.lane)
        run.leave()
        run.select(1)
        run.finish(player.fight(requireNotNull(run.match)))
        run.leave()
        run.select(run.choices.single { it.kind==TrailKind.SHOP }.lane)
        assertEquals(TrailStage.NODE,run.stage)
        assertTrue(run.offers.size>1)
        return run
    }

    @Test fun warmingTheMasterDoesNotCommitOrReplaceHisTicket(){
        val run=shop()
        val before=run.snapshot()
        val preview=requireNotNull(run.shopPreview())
        assertNull(run.match)
        assertEquals(before,run.snapshot())
        assertTrue(preview.master)
        repeat(3){run.hitMaster()}
        val ticket=requireNotNull(run.match)
        assertNotSame(preview,ticket)
        assertSame(ticket,run.shopPreview())
        assertEquals(preview.node,ticket.node)
        assertEquals(preview.foeShield,ticket.foeShield,0f)
        assertEquals(preview.build.glove,ticket.build.glove)
        run.finish(player.fight(ticket))
        assertNull(run.shopPreview())
    }

    @Test fun takingUnpaidStockAwayOrThrowingItLocksTheStoreImmediately(){
        for(thrown in listOf(true,false)){
            var run=shop()
            val rack=run.offers.toList()
            val gold=run.gold
            if(thrown)run.hitMaster()
            run.provokeMaster(thrown)
            val why=if(thrown)MasterCause.THROW else MasterCause.ESCAPE
            assertEquals(why,run.provocation)
            assertTrue(run.robbery)
            run=reload(run)
            val ticket=requireNotNull(run.match)
            assertTrue(ticket.master)
            run.provokeMaster(!thrown)
            run.hitMaster()
            run.refresh()
            run.take(0)
            run.leave()
            assertSame(ticket,run.match)
            assertEquals(why,run.provocation)
            assertEquals(rack,run.offers)
            assertEquals(gold,run.gold)
            if(thrown){
                run.abandon()
                assertEquals(TrailStage.LOST,reload(run).stage)
            }else{
                run.finish(player.fight(ticket))
                run=reload(run)
                assertTrue(run.robbed)
                run.provokeMaster(true)
                assertNull(run.match)
                assertTrue(run.offers.all{run.price(it)==0})
                run.leave()
                assertEquals(MasterCause.NONE,reload(run).provocation)
            }
        }
    }

    @Test fun angryMerchantGetsOneVisibleWindupAndNoClockWhileTrackingIsLost(){
        val rage=MasterRage()
        assertFalse(rage.active)
        rage.start()
        repeat(100){assertFalse(rage.step(.013f,true))}
        val progress=rage.progress
        assertEquals(.5f,progress,.001f)
        rage.start()
        repeat(350){assertFalse(rage.step(.02f,false))}
        assertEquals(progress,rage.progress,0f)
        assertEquals(1,(1..130).count{rage.step(.013f,true)})
        assertEquals(1f,rage.progress,0f)
        assertFalse(rage.active)
    }

    @Test fun theMerchantsChallengeOnlySpeaksWhenTheShopFirstBecomesVisible(){
        val rage=MasterRage()
        var cues=0
        rage.start()
        repeat(120){rage.step(.02f,false){cues++}}
        rage.step(0f,true){cues++}
        assertEquals(0,cues)
        rage.step(.014f,true){cues++}
        assertEquals(1,cues)
        rage.start()
        repeat(300){rage.step(.02f,it%3!=0){cues++}}
        assertFalse(rage.active)
        assertEquals(1,cues)
        rage.start()
        rage.step(.014f,true){cues++}
        assertEquals(2,cues)
    }

    private fun provoke(shop:TrailRun):TrailRun {
        var run=shop
        val stock=run.offers.toList()
        val prices=stock.map(run::price)
        val before=Triple(run.gold,run.hp,run.depth)
        repeat(2){
            run.hitMaster()
            run=reload(run)
            assertEquals(it+1,run.warnings)
            assertEquals(prices,run.offers.map(run::price))
            assertNull(run.match)
            assertFalse(run.robbery)
            assertFalse(run.robbed)
        }
        run.hitMaster()
        run=reload(run)
        assertTrue(run.robbery)
        assertTrue(requireNotNull(run.match).master)
        run.take(0)
        run.refresh()
        run.leave()
        assertEquals(Triple(run.gold,run.hp,run.depth),before)
        assertEquals(stock,run.offers)
        assertTrue(requireNotNull(run.match).master)
        return run
    }

    @Test fun beatingTheMasterMakesOnlyRemainingStockFreeAndNeverDuplicatesItems(){
        var run=shop()
        val bought=run.offers.first { run.price(it)<=run.gold }
        val balance=run.gold-run.price(bought)
        run.take(run.offers.indexOf(bought))
        val stock=run.offers.toList()
        run=provoke(run)
        val win=player.fight(requireNotNull(run.match))
        assertTrue(win.ko)
        run.finish(win)
        run=reload(run)
        assertEquals(TrailStage.NODE,run.stage)
        assertEquals(TrailKind.SHOP,run.node?.kind)
        assertTrue(run.robbed)
        assertFalse(run.robbery)
        assertFalse(run.canRefresh)
        assertEquals(balance,run.gold)
        assertEquals(stock,run.offers)
        assertTrue(run.offers.all { run.price(it)==0 })
        run.refresh()
        run.hitMaster()
        assertNull(run.match)
        for(item in stock){
            run.take(run.offers.indexOf(item))
            run=reload(run)
            run.finish(win)
            assertFalse(item in run.offers)
            assertEquals(1,run.bag.count { it==item })
            assertEquals(balance,run.gold)
        }
        assertEquals(1,run.bag.count { it==bought })
        assertEquals(0,run.soul.souls)
        run.leave()
        assertEquals(TrailStage.MAP,run.stage)
        assertFalse(run.robbed)
        assertEquals(0,run.warnings)
    }

    @Test fun beatingTheClockIsMandatoryEvenWithAScoreLead(){
        val store=shop()
        store.refresh()
        assertTrue(store.refreshed)
        var run=provoke(store)
        val surrendered=reload(run)
        surrendered.abandon()
        assertEquals(TrailStage.LOST,reload(surrendered).stage)
        val ticket=requireNotNull(run.match)
        val f=Fight(ticket.node.level,seed=ticket.seed,trail=ticket)
        f.step(f.bout.intro,Controls())
        f.step(.02f,Controls(listOf(Strike(Punch.JAB,Part.CHEST,true))))
        assertTrue(f.score>f.enemyScore)
        f.step(f.bout.duration+1f,Controls())
        assertTrue(f.resolved && !f.won && !f.overtime)
        assertTrue(f.hp>0 && f.enemyHp>0 && f.score>f.enemyScore)
        run.finish(f)
        run=reload(run)
        val lost=run.snapshot()
        run.finish(f)
        run.leave()
        run.take(0)
        assertEquals(TrailStage.LOST,run.stage)
        assertNull(run.match)
        assertEquals(lost,run.snapshot())
        assertEquals(0,run.soul.souls)
    }
}
