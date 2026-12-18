package dev.naiquan

import org.junit.Assert.*
import org.junit.Test

class TrailFittingTest {
    private fun room(map:TrailMap)=(0 until TrailMap.DEPTHS).flatMap(map::row).single{
        it.kind==TrailKind.EVENT && TrailEvents.onMap(map,it,map.rank) in TrailEvents.fittings
    }

    @Test fun oneReachableFittingPerNewRouteWithoutMovingTheCommissionOrChangingOldRooms(){
        val seen=mutableSetOf<TrailEvent>()
        val floors=mutableSetOf<Int>()
        for(rank in 0..15)for(seed in -8..8){
            val map=TrailMap(seed,0,rank)
            val old=TrailMap(seed,0,rank,expandedStock=false)
            val fitting=room(map)
            seen+=TrailEvents.onMap(map,fitting,rank)
            floors+=fitting.depth
            assertTrue(fitting in map.choices(fitting.depth,1))
            for(depth in 0 until TrailMap.DEPTHS){
                assertEquals(old.row(depth),map.row(depth))
                for(n in old.row(depth).filter{it.kind==TrailKind.EVENT}){
                    val previous=TrailEvents.onMap(old,n,rank)
                    assertTrue(previous==TrailEvents.trial || previous in TrailEvents.modern)
                    if(n!=fitting)assertEquals(previous,TrailEvents.onMap(map,n,rank))
                    else assertNotEquals(TrailEvents.trial,previous)
                }
            }
        }
        assertEquals(setOf(5,10),floors)
        assertEquals(TrailEvents.fittings.toSet(),seen)
    }

    @Test fun everySchoolCanCompleteFiveWithNoRelicsAndNoDuplicateCharges(){
        for(school in TrailSet.entries){
            val gear=TrailItem.entries.filter{it.set==school && it.slot in setOf(
                TrailSlot.GLOVE,TrailSlot.ARMOR,TrailSlot.CHARM)}.distinctBy{it.slot}
            for(count in 1..4){
                val prior=TrailItem.entries.first{it.set==school && it.slot==TrailSlot.BOON}
                val build=TrailBuild(gear.take(count).toSet(),RogueLoadout(),if(count==4)setOf(prior) else emptySet())
                val expected=listOf(0,1,2,2,1)[count]
                for(card in TrailEvents.fittings){
                    val result=TrailFitting.resolve(card,build,build.items,357)
                    val option=result.options.first()
                    val parcel=requireNotNull(option.parcel)
                    assertEquals(expected,parcel.items.size)
                    val after=parcel.items.fold(build){b,i->b.preview(i)}
                    assertEquals(count+expected,after.count(school))
                    assertTrue(after.items.containsAll(parcel.items))
                    assertTrue(parcel.items.none{it.slot==TrailSlot.RELIC || it in build.collected})
                    assertEquals(card.options.first().coins*expected/2,option.coins)
                    assertEquals(card.options.first().health*expected/2,option.health)
                    if(count>=3){
                        assertEquals(5,after.tier(school))
                        assertTrue(parcel.benefit(false).contains(school.fullEffect(false)))
                        assertTrue(TrailFitting.resolve(card,after,after.items,357).options.none{it.parcel!=null})
                    }
                    assertEquals(result,TrailFitting.resolve(card,build,build.items.reversed(),357))
                }
            }
        }
    }

    @Test fun alternativeCanCompleteALinkAndAnExhaustedBagNeverPaysForDuplicates(){
        val build=TrailBuild(setOf(TrailItem.BASALT,TrailItem.EMBER,TrailItem.TAG),RogueLoadout())
        for(card in TrailEvents.fittings){
            val options=TrailFitting.resolve(card,build,build.items,32).options
            assertEquals(TrailSet.BREAK,options[0].parcel?.school)
            assertEquals(TrailLink.SWITCH_HEAVY,options[1].parcel?.link)
            assertTrue(options[1].available(1,0))
            val exhausted=TrailFitting.resolve(card,build,TrailItem.entries,32)
            assertTrue(exhausted.options.all{it.parcel==null && it.available(1,0)})
            assertTrue(exhausted.options.any{it.coins>0})
        }
    }

    // Construct an actual v3 checkpoint at a reachable chapter entrance.
    private fun enter(seed:Int,hp:Int=100,gold:Int=12):TrailRun {
        val base=TrailRun().apply{begin(0,0,seed)}
        val n=room(base.map)
        val snapshot=base.snapshot().split('|').toMutableList()
        val offset=4 // v3 header
        snapshot[offset+4]=n.depth.toString()
        snapshot[offset+5]=hp.toString()
        snapshot[offset+6]=gold.toString()
        snapshot[offset+11]=List(n.depth){"1"}.joinToString(",")
        val run=TrailRun(snapshot.joinToString("|"))
        val preview=run.previewEvent(run.choices.single{it.lane==n.lane})
        run.select(n.lane)
        assertEquals(preview,run.event)
        return run
    }

    @Test fun savingWithTheBoxOnTheCounterChargesExactlyWhatWasPreviewedOnBothInputPaths(){
        for(seed in 0..12){
            val run=enter(seed)
            val before=run.snapshot()
            val rack=TrailRack(run)
            assertEquals(TablePiece.PARCEL,rack.picks[0].piece)
            assertEquals(before,run.snapshot())
            val restored=TrailRun(before)
            assertEquals(run.event,restored.event)
            val option=requireNotNull(restored.event).options[0]
            val equipment=requireNotNull(option.parcel)
            val gold=run.gold
            val hp=run.hp
            val oldBag=run.bag.toSet()
            rack.resolve(run,0)
            rack.resolve(run,1)
            restored.decide(0)
            restored.decide(0)
            assertEquals(restored.snapshot(),run.snapshot())
            assertEquals(gold+option.coins,run.gold)
            assertEquals(hp+option.health,run.hp)
            assertTrue(run.active.containsAll(equipment.items))
            assertTrue(run.bag.containsAll(oldBag))
            assertEquals(4,run.build.count(equipment.school))
            assertEquals(run.snapshot(),TrailRun(run.snapshot()).snapshot())
        }
    }

    @Test fun anUnaffordableParcelStaysOnTheCounterAndTheFreeChoiceStillWorks(){
        for(seed in 0..8){
            val run=enter(seed,1,0)
            val rack=TrailRack(run)
            val before=run.snapshot()
            assertFalse(rack.picks[0].available)
            run.decide(0)
            rack.resolve(run,0)
            assertEquals(before,run.snapshot())
            assertTrue(rack.picks[1].available)
            rack.resolve(run,1)
            assertEquals(1,run.hp)
            assertEquals(TrailStage.MAP,run.stage)
        }
    }
}
