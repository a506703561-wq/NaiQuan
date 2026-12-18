package dev.naiquan

import org.junit.Assert.*
import org.junit.Test

class TrailWorkshopTest {
    @Test fun eachCommissionHasAnActualFightAndAReachableForgeAndNeverRerolls(){
        val roster=mutableSetOf<TrailEvent>()
        val chapters=mutableSetOf<Int>()
        for(seed in listOf(Int.MAX_VALUE,Int.MIN_VALUE)+(-48..48)){
            val rank=Math.floorMod(seed,16)
            val map=TrailMap(seed,0,rank)
            val restored=TrailMap(seed,0,rank)
            val nodes=(0 until TrailMap.DEPTHS).flatMap(map::row).filter { it.kind==TrailKind.EVENT }
            val cards=nodes.map { TrailEvents.onMap(map,it,rank) }
            assertEquals(cards.size,cards.distinct().size)
            assertEquals(cards,nodes.map { TrailEvents.onMap(restored,it,rank) })
            val event=nodes.single { TrailEvents.onMap(map,it,rank).options.first().commission }
            assertEquals(0,event.depth%TrailMap.CHAPTER_SIZE)
            assertTrue(map.choices(event.depth+1,event.lane).any { battle->
                battle.isFight && map.choices(event.depth+2,battle.lane).any { branch->
                    map.choices(event.depth+3,branch.lane).any { it.kind==TrailKind.FORGE }
                }
            })
            chapters+=event.depth/TrailMap.CHAPTER_SIZE
            roster+=cards

            val old=TrailMap(seed,0)
            for(i in 0 until TrailMap.DEPTHS)for(n in old.row(i))if(n.kind==TrailKind.EVENT){
                assertSame(TrailEvents[n.roll],TrailEvents.onMap(old,n,-1))
            }
        }
        assertEquals(setOf(0,1,2),chapters)
        assertEquals((TrailEvents.modern+TrailEvents.trial+TrailEvents.fittings).toSet(),roster)
    }

    @Test fun onlyTheVeryNextVictoryCanFulfilTheOrder(){
        assertEquals(TrailCommission.NONE,TrailCommission.NONE.afterWin(9))
        assertEquals(TrailCommission.MISSED,TrailCommission.PENDING.afterWin(1).afterWin(3))
        assertEquals(TrailCommission.EARNED,TrailCommission.PENDING.afterWin(2).afterWin(0))
        assertEquals(TrailCommission.EARNED,TrailCommission.PENDING.afterWin(3))
    }

    @Test fun forgeExchangesOneWornPieceForOneUnownedItemInTheSameSlot(){
        val relic=TrailItem.entries.first { it.slot==TrailSlot.RELIC }
        for(kit in TrailKits.kits){
            val items=kit + setOf(TrailItem.BAND,TrailItem.WEIGHT,relic)
            val bag=items+TrailItem.BADGE
            val build=TrailBuild(items)
            val choices=TrailWorkshop.plan(build,bag,91,TrailCommission.NONE)
            assertEquals(listOf(TrailSlot.GLOVE,TrailSlot.ARMOR,TrailSlot.CHARM),choices.map{it.source.slot})
            assertEquals(choices,TrailWorkshop.plan(build,bag.reversed(),91,TrailCommission.MISSED))
            assertEquals(choices.map { it.copy(cost=0) },TrailWorkshop.plan(build,bag,91,TrailCommission.EARNED))
            for(offer in choices){
                assertEquals(offer.source.slot,offer.target.slot)
                assertEquals(TrailRarity.RARE,offer.target.rarity)
                assertEquals(7,offer.cost)
                assertFalse(offer.target in bag)
                assertTrue(offer.source in build.items)
                assertEquals(items-offer.source+offer.target,build.preview(offer.target).items)
            }
            assertTrue(TrailWorkshop.plan(build,TrailItem.entries,91,TrailCommission.EARNED).isEmpty())
        }
    }

    @Test fun acceptOrderFightReopenAndRedeemExactlyOnce(){
        val seed=(0..3000 step 3).first { value->
            val board=TrailMap(value,0,0)
            val event=board.row(0).single { it.kind==TrailKind.EVENT }
            TrailEvents.onMap(board,event,0)==TrailEvents.trial &&
                board.choices(1,event.lane).any { it.level==2 }
        }
        val opening=TrailRun().apply {
            begin(0,0,seed)
            select(choices.single { it.kind==TrailKind.EVENT }.lane)
        }
        assertEquals(TrailEvents.trial,opening.event)
        for(accept in listOf(false,true)){
            val order=TrailRun(opening.snapshot())
            order.decide(if(accept)0 else 1)
            val route=TrailRun(order.snapshot())
            assertEquals(if(accept)TrailCommission.PENDING else TrailCommission.NONE,route.commission)
            route.select(route.choices.single { it.level==2 }.lane)
            val bout=earnCounters(requireNotNull(route.match))
            route.finish(bout)
            assertEquals(if(accept)TrailCommission.EARNED else TrailCommission.NONE,route.commission)
            route.leave() // reward
            route.select(1) // centre passage always offers an event or supply cache
            route.leave()
            route.select(route.choices.single { it.kind==TrailKind.FORGE }.lane)
            val resumed=TrailRun(route.snapshot())
            assertEquals(route.forgeOffers,resumed.forgeOffers)
            val pick=resumed.forgeOffers.first()
            assertEquals(accept,pick.cost==0)
            resumed.forge(0)
            assertEquals(TrailCommission.NONE,resumed.commission)
            assertEquals(route.gold-pick.cost,resumed.gold)
            assertTrue(pick.target in resumed.active)
            assertFalse(pick.source in resumed.bag)
            val after=resumed.snapshot()
            val replay=TrailRun(after)
            assertTrue(pick.source !in replay.bag && pick.source in replay.build.collected)
            assertTrue(pick.target in replay.build.collected)
            assertEquals(resumed.build.collected,replay.build.collected)
            assertTrue(replay.build.count(pick.source.set)>=route.build.count(pick.source.set))
            replay.forge(0)
            assertEquals(after,replay.snapshot())
            assertEquals(4,replay.depth)
        }
    }

    // Wait for two different perfect dodges before boxing normally. All
    // contacts use Fight.step rather than a patched counter or save field.
    private fun earnCounters(ticket:TrailMatch):Fight {
        val fight=Fight(ticket.node.level,seed=ticket.seed,readRings=true,trail=ticket)
        val idle=Controls()
        fight.step(fight.bout.intro,idle)
        var next=0
        var left=false
        for(frame in 1..10000){
            if(fight.resolved)break
            val input=when {
                fight.qte>0f -> if(fight.qte<=.18f)fight.defendCurrentCue() else idle
                frame<next || !fight.canDefend || fight.flight>0f -> idle
                fight.rogueCounters<2 && fight.counter<=0f -> idle
                else -> {
                    next=frame+30
                    left=!left
                    val kind=if(fight.rogueCounters<2)Punch.JAB else Punch.CHARGE
                    Controls(listOf(Strike(kind,fight.opening ?: fight.bout.base,left)))
                }
            }
            fight.step(.02f,input)
        }
        assertTrue("counters=${fight.rogueCounters}",fight.rogueCounters>=2)
        assertTrue(fight.resolved && fight.won)
        return fight
    }
}
