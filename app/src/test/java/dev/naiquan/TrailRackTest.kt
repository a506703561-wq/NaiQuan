package dev.naiquan

import org.junit.Assert.*
import org.junit.Test

class TrailRackTest {
    private fun first(kind:TrailKind,seed:Int,legacy:Boolean=false)=TrailRun().apply{
        if(legacy)start(0,seed) else begin(0,0,seed)
        select(choices.single{it.kind==kind}.lane)
    }

    @Test fun allStoriesHaveAModelAndDoNotDriftFromTheStoryCatalogue(){
        val stories=TrailEvents.modern+TrailEvents.trial+TrailEvents.fittings
        for(story in stories){
            val cast=TableStory.from(story.title)
            assertTrue(story.title,cast.host in 1..12)
            assertNotEquals(story.title,TableStory(1,TablePiece.SCROLL),cast)
            assertEquals(2,story.options.size)
            story.options.forEach{assertTrue(TablePiece.option(it).mesh.startsWith("tt_goods_"))}
        }
    }

    @Test fun cardsAndObjectsResolveTheSameStockExactlyOnce(){
        for(seed in 0..32){
            for(legacy in listOf(true,false)){
                val actual=first(TrailKind.CACHE,seed,legacy)
                val expected=TrailRun(actual.snapshot())
                val before=actual.snapshot()
                val rack=TrailRack(actual)
                assertEquals(before,actual.snapshot())
                assertEquals(expected.offers.map{TablePiece.from(it.slot)},rack.picks.map{it.piece})
                val index=seed%rack.picks.size
                expected.take(index)
                rack.resolve(actual,index)
                assertFalse(rack.matches(actual))
                rack.resolve(actual,index)
                assertEquals(expected.snapshot(),actual.snapshot())
            }
        }
    }

    @Test fun heldEventsCannotResolveTwiceOrAfterReentry(){
        for(seed in 0..31){
            val actual=first(TrailKind.EVENT,seed)
            val expected=TrailRun(actual.snapshot())
            val rack=TrailRack(actual)
            assertFalse(rack.matches(expected))
            assertEquals(requireNotNull(actual.event).options.size,rack.picks.size)
            val i=rack.picks.indexOfFirst{it.available}
            assertTrue(i>=0)
            expected.decide(i)
            rack.resolve(actual,i)
            rack.resolve(actual,1-i)
            assertEquals(expected.snapshot(),actual.snapshot())
        }
    }

    @Test fun staleOrUnaffordableShopGoodsDoNotChargeTwice(){
        val store=(0..255).asSequence().mapNotNull{seed->
            val game=first(TrailKind.EVENT,seed,true)
            game.leave()
            val lane=game.choices.firstOrNull{it.kind==TrailKind.SHOP}?.lane ?: return@mapNotNull null
            game.select(lane)
            game.takeIf{it.offers.any{item->it.price(item)>it.gold} &&
                it.offers.any{item->it.price(item)<=it.gold}}
        }.first()
        val rack=TrailRack(store)
        val before=store.snapshot()
        rack.resolve(store,rack.picks.indexOfFirst{!it.available})
        rack.resolve(store,-1)
        rack.resolve(store,rack.picks.size)
        assertEquals(before,store.snapshot())
        val slot=rack.picks.indexOfFirst{it.available}
        val remaining=store.gold-store.price(store.offers[slot])
        rack.resolve(store,slot)
        assertEquals(remaining,store.gold)
        val after=store.snapshot()
        assertNotEquals(before,after)
        rack.resolve(store,slot)
        assertEquals(after,store.snapshot())
    }
}
