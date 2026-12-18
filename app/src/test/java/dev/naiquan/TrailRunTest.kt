package dev.naiquan

import org.junit.Assert.*
import org.junit.Test

/** Drive the actual room transitions. No saved fields are modified to create
 * a particular inventory, shop or map. */
class TrailRunTest {
    private fun enter(kind:TrailKind,seed:Int):TrailRun = TrailRun().apply{
        start(0,seed)
        select(choices.first{it.kind==kind}.lane)
    }

    @Test fun onlyCommittedDecisionsSaveAndAnUnfinishedRoomCannotBeRerolled(){
        val writes=mutableListOf<String>()
        val run=TrailRun{writes.add(it)}
        run.start(-1,0)
        run.select(1)
        assertTrue(writes.isEmpty())
        run.start(2,-77)
        assertEquals(TrailKits.kits[2],run.active)
        assertEquals(1,writes.size)
        val cache=run.choices.single{it.kind==TrailKind.CACHE}
        run.select(cache.lane)
        val available=run.offers.toList()
        assertEquals(3,available.distinct().size)
        assertTrue(available.none{it in run.bag})
        run.start(0,101)
        run.select((cache.lane+1)%3)
        run.equip(available.first())
        run.take(-1)
        run.take(available.size)
        run.decide(0)
        assertEquals(2,writes.size)
        val resumed=TrailRun(writes.last()){writes.add(it)}
        assertEquals(run.snapshot(),resumed.snapshot())
        assertEquals(cache,resumed.node)
        assertEquals(available,resumed.offers)
        resumed.take(0)
        resumed.take(1)
        resumed.leave()
        assertEquals(3,writes.size)
        assertEquals(3,resumed.bag.size)
        assertTrue(available.first() in resumed.active)
        assertEquals(listOf(cache.lane),resumed.history)
        assertEquals(TrailStage.MAP,resumed.stage)
        assertEquals(12,resumed.gold)
        assertEquals(resumed.snapshot(),writes.last())
    }

    @Test fun swapKeepsUnequippedGearAndCannotRefillHealth(){
        // Find a real offer for the armour that increases the HP ceiling.
        val run=(0..511).asSequence().map{enter(TrailKind.CACHE,it)}
            .first{TrailItem.GIANT in it.offers}
        val old=requireNotNull(run.armed(TrailSlot.ARMOR))
        val hp=run.hp
        run.take(run.offers.indexOf(TrailItem.GIANT))
        assertEquals(TrailItem.GIANT,run.armed(TrailSlot.ARMOR))
        assertTrue(old in run.bag && old !in run.active)
        assertTrue(run.build.maxHp>hp)
        val before=run.hp
        repeat(3){
            run.equip(old)
            run.equip(TrailItem.GIANT)
        }
        assertEquals(before.coerceAtMost(hp),run.hp)
        assertEquals(1,run.active.count{it.slot==TrailSlot.ARMOR})
        val restored=TrailRun(run.snapshot())
        assertEquals(run.bag,restored.bag)
        assertEquals(run.active,restored.active)
        assertEquals(run.hp,restored.hp)
        assertEquals(run.build.maxHp,restored.build.maxHp)
    }

    @Test fun savedEventGivesTheSameItemAndChargesExactlyOnce(){
        val run=(0..127).asSequence().map{enter(TrailKind.EVENT,it)}.first{r->
            requireNotNull(r.event).options.any{(it.health<0 || it.coins<0) &&
                (it.gift!=null || it.random) && it.available(r.hp,r.gold)}
        }
        val options=requireNotNull(run.event).options
        val index=options.indexOfFirst{(it.health<0 || it.coins<0) &&
            (it.gift!=null || it.random) && it.available(run.hp,run.gold)}
        val pick=options[index]
        val exact=run.giftPreview(pick.gift)
        assertNotNull(exact)
        assertTrue(requireNotNull(exact).title in pick.preview(exact))
        val restored=TrailRun(run.snapshot())
        val hp=run.hp
        val gold=run.gold
        run.decide(index)
        restored.decide(index)
        restored.decide(index)
        restored.leave()
        assertEquals(run.snapshot(),restored.snapshot())
        assertEquals(gold+pick.coins,run.gold)
        assertEquals((hp+pick.health).coerceAtMost(100),run.hp)
        assertEquals(3,run.bag.size)
        assertEquals(exact,run.bag.last())
        assertTrue(run.bag.last() in run.active)
        pick.gift?.let{assertEquals(it,run.bag.last().slot)}
        assertEquals(1,run.depth)
    }

    @Test fun shopRetainsUnsoldOffersAndNeverChargesForInvalidOrUnaffordableItems(){
        val run=(0..255).asSequence().mapNotNull{seed->
            val r=enter(TrailKind.EVENT,seed)
            r.leave()
            val shop=r.choices.firstOrNull{it.kind==TrailKind.SHOP} ?: return@mapNotNull null
            r.select(shop.lane)
            r.takeIf{it.offers.any{item->it.price(item)<=it.gold} &&
                it.offers.any{item->it.price(item)>it.gold}}
        }.first()
        val stock=run.offers.toList()
        val before=run.snapshot()
        run.take(stock.indexOfFirst{run.price(it)>run.gold})
        run.take(stock.size)
        assertEquals(before,run.snapshot())
        val index=stock.indexOfFirst{run.price(it)<=run.gold}
        val item=stock[index]
        val after=run.gold-run.price(item)
        run.take(index)
        val resumed=TrailRun(run.snapshot())
        assertEquals(stock-item,resumed.offers)
        assertEquals(after,resumed.gold)
        assertTrue(item in resumed.active)
        assertEquals(1,resumed.bag.count{it==item})
        resumed.take(resumed.offers.indexOf(item))
        resumed.leave()
        resumed.leave()
        assertEquals(after,resumed.gold)
        assertEquals(2,resumed.depth)
        assertNull(resumed.node)
        assertTrue(resumed.offers.isEmpty())
    }

    @Test fun physicalForksRestrictTheNextChoiceAndSkippingACachePaysOnce(){
        val run=(0..63).asSequence().map{enter(TrailKind.CACHE,it)}
            .first{it.node?.lane!=1}
        val from=requireNotNull(run.node).lane
        val before=run.gold
        run.leave()
        run.leave()
        assertEquals(before+5,run.gold)
        val restored=TrailRun(run.snapshot())
        val blocked=2-from
        assertTrue(restored.choices.none{it.lane==blocked})
        restored.select(blocked)
        assertEquals(run.snapshot(),restored.snapshot())
        restored.select(1)
        assertEquals(1,restored.node?.lane)
    }

    @Test fun truncatedSaveReturnsToStarterChoiceWithoutInventingItems(){
        val run=enter(TrailKind.CACHE,5)
        val invalid=run.snapshot().take(12)
        val restored=TrailRun(invalid)
        assertEquals(TrailStage.START,restored.stage)
        assertNull(restored.match)
        assertTrue(restored.bag.isEmpty())
        restored.start(1,5)
        assertEquals(TrailKits.kits[1],restored.active)
        assertEquals(run.map.row(0),restored.choices)
    }

    @Test fun cacheOffersSupportTheStartingBuildAndDoNotSilentlyReroll(){
        for(kit in TrailKits.kits.indices)for(seed in 0..12){
            val run=TrailRun().apply{
                start(kit,seed)
                select(choices.first{it.kind==TrailKind.CACHE}.lane)
            }
            val save=run.snapshot()
            assertTrue(save.startsWith("v1|"))
            assertEquals(3,run.offers.map{it.slot}.distinct().size)
            val boon=run.offers.first()
            assertEquals(TrailSlot.BOON,boon.slot)
            val school=TrailKits.kits[kit].first().set
            assertTrue(TrailLink.entries.any{it.includes(school) && it.includes(boon.set)})
            assertEquals(TrailSlot.CHARM,run.offers[1].slot)
            val preview=TrailChoice(run.build,boon,run.hp,true)
            val restored=TrailRun(save)
            assertEquals(run.offers,restored.offers)
            assertEquals(save,run.snapshot())
            restored.take(0)
            assertEquals(preview.after.items,restored.active)
            assertEquals(preview.hpAfter,restored.hp)
        }
    }

    @Test fun refreshCostsOncePersistsAndNeverRepeatsStockOrReplacesOwnedGear(){
        val original=enter(TrailKind.CACHE,71)
        val before=original.snapshot()
        val writes=mutableListOf<String>()
        val run=TrailRun(before){writes.add(it)}
        assertTrue(run.canRefresh)
        run.refresh()
        original.refresh()
        assertEquals(original.snapshot(),run.snapshot())
        val saved=writes.single()
        assertEquals(saved,run.snapshot())
        assertEquals(12-run.refreshCost,run.gold)
        assertEquals(3,run.offers.distinct().size)
        val old=TrailRun(before)
        assertTrue(run.offers.none{it in old.offers || it in old.bag})
        assertEquals(old.active,run.active)
        val restored=TrailRun(saved){writes.add(it)}
        assertEquals(run.offers,restored.offers)
        assertTrue(restored.refreshed)
        assertFalse(restored.canRefresh)
        restored.refresh()
        assertEquals(saved,writes.single())
        restored.take(0)
        assertEquals(2,writes.size)
        assertFalse(restored.refreshed)
        assertFalse(restored.canRefresh)
        assertEquals(TrailStage.MAP,restored.stage)
        val mapSave=restored.snapshot()
        restored.refresh()
        assertEquals(mapSave,restored.snapshot())
    }

    @Test fun shopNeverTakesTheLastCoinsForARefreshWithNoAffordableChoice(){
        fun secondShop(start:TrailKind)= (0..255).asSequence().mapNotNull { seed->
            val run=enter(start,seed)
            run.leave()
            val shop=run.choices.firstOrNull{it.kind==TrailKind.SHOP} ?: return@mapNotNull null
            run.select(shop.lane)
            run
        }.first()
        val short=secondShop(TrailKind.EVENT)
        assertFalse(short.canRefresh)
        val saved=short.snapshot()
        short.refresh()
        assertEquals(saved,short.snapshot())
        val rich=secondShop(TrailKind.CACHE)
        assertTrue(rich.canRefresh)
        val previous=rich.offers.toList()
        rich.refresh()
        assertTrue(rich.offers.none{it in previous})
        assertTrue(rich.offers.any{rich.price(it)<=rich.gold})
        val purchased=rich.offers.first{rich.price(it)<=rich.gold}
        rich.take(rich.offers.indexOf(purchased))
        val resumed=TrailRun(rich.snapshot())
        assertTrue(purchased in resumed.active)
        assertFalse(resumed.canRefresh)
        assertEquals(rich.offers,resumed.offers)
    }
}
