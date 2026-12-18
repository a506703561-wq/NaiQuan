package dev.naiquan

import org.junit.Assert.*
import org.junit.Test

class TrailEventsTest {
    @Test fun everyEncounterOffersTwoDistinctReadableChoicesAndASafeExit(){
        val events=TrailEvents.modern+TrailEvents.trial+TrailEvents.fittings
        assertTrue(events.size>=20)
        assertEquals(events.size,events.map{it.title}.distinct().size)
        for(event in events){
            assertTrue(event.title,event.story.isNotBlank() && event.story.length<=38)
            assertEquals(event.title,2,event.options.size)
            assertEquals(event.title,2,event.options.map{it.name}.distinct().size)
            assertEquals(event.title,2,event.options.map{it.detail}.distinct().size)
            assertTrue(event.title,event.options.any{it.available(hp=1,gold=0)})
            for(choice in event.options){
                assertTrue(event.title,choice.name.length in 1..8)
                assertTrue(event.title,choice.detail.isNotBlank())
                assertTrue(event.title,choice.coins>0 || choice.health>0 || choice.random || choice.gift!=null || choice.fit>0)
                assertFalse(event.title,choice.random && choice.gift!=null)
            }
        }
    }

    @Test fun pricesAreInclusiveButLastPointOfHealthIsReserved(){
        val choices=(TrailEvents.modern+TrailEvents.trial+TrailEvents.fittings).flatMap{it.options}
        assertTrue(choices.any{it.health<0})
        assertTrue(choices.any{it.coins<0})
        for(choice in choices){
            val hp=1-minOf(choice.health,0)
            val gold=-minOf(choice.coins,0)
            assertTrue(choice.name,choice.available(hp,gold))
            if(choice.health<0)assertFalse(choice.name,choice.available(hp-1,gold))
            if(choice.coins<0)assertFalse(choice.name,choice.available(hp,gold-1))
        }
    }

    @Test fun displayedRewardsMatchTheActualSlotOrUnrestrictedDraw(){
        val choices=(TrailEvents.modern+TrailEvents.trial).flatMap{it.options}
        assertEquals(TrailSlot.entries.toSet(),choices.mapNotNull{it.gift}.toSet())
        assertTrue(choices.any{it.random})
        for(choice in choices){
            val text=choice.detail
            assertEquals(choice.name,choice.coins!=0,text.contains("金币"))
            assertEquals(choice.name,choice.health!=0,text.contains("生命"))
            choice.gift?.let{assertTrue(choice.name,text.contains(it.label))}
            if(choice.random)assertTrue(choice.name,text.contains("装备或祝福"))
        }
        assertEquals("生命-9 · 金币+13",TrailOption("值夜",coins=13,health=-9).detail)
        assertEquals("金币-6 · 生命+37",TrailOption("包炉",coins=-6,health=37).detail)
    }

    @Test fun revisitingOrReopeningACardKeepsBothOptions(){
        val cards=TrailEvents.all
        assertEquals(30,cards.size)
        assertEquals(cards,TrailEvents.modern.take(cards.size))
        assertTrue(TrailEvents.modern.size>=42)
        for(i in cards.indices){
            assertSame(cards[i],TrailEvents[i])
            assertSame(cards[i],TrailEvents[i+cards.size*63])
            assertSame(cards[i],TrailEvents[i-cards.size])
        }
        assertSame(cards.last(),TrailEvents[-1])
        assertTrue(TrailEvents[Int.MIN_VALUE] in cards)
        assertTrue(TrailEvents[Int.MAX_VALUE] in cards)
    }
}
