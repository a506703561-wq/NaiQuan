package dev.naiquan

import com.pico.spatial.core.math.Vector3 as V
import dev.naiquan.TrailSceneInput.Hand
import org.junit.Assert.*
import org.junit.Test

class CounterNavigationTest {
    private fun first(kind:TrailKind,seed:Int=1)=TrailRun().apply {
        soul.awaken()
        begin(0,0,seed)
        select(choices.first{it.kind==kind}.lane)
    }

    private fun shop():TrailRun {
        val seed=(0..127).first { n-> TrailMap(n,0,0).choices(2,1).any{it.kind==TrailKind.SHOP} }
        val t=first(TrailKind.CACHE,seed)
        t.leave()
        t.select(1)
        t.finish(TrailCampaignTest().fight(requireNotNull(t.match)))
        t.leave()
        t.select(t.choices.first{it.kind==TrailKind.SHOP}.lane)
        return t
    }

    @Test fun storeSupplyAndPostFightLootUseJustTheCounterUntilAnOverlayIsRequested(){
        val run=first(TrailKind.CACHE)
        assertTrue(run.atCounter)
        assertFalse(first(TrailKind.EVENT).atCounter)
        val gold=run.gold
        run.leave()
        assertEquals(gold+5,run.gold)
        assertFalse(run.atCounter)
        run.select(1)
        assertFalse(run.atCounter)
        run.finish(TrailCampaignTest().fight(requireNotNull(run.match)))
        assertEquals(TrailStage.REWARD,run.stage)
        assertTrue(run.atCounter)
        for(t in listOf(run,shop(),first(TrailKind.CACHE))){
            assertTrue(t.counterVisible("",false))
            assertFalse(t.counterVisible("bag",false))
            assertFalse(t.counterVisible("abandon",false))
            assertTrue(TrailRun(t.snapshot()).counterVisible("",false))
            val rack=TrailRack(t)
            assertEquals(t.offers.size,rack.picks.size)
            for((i,item) in t.offers.withIndex()){
                val label=requireNotNull(merchandiseLabel(t,rack,i,false,false,true))
                assertEquals(item,label.item)
                assertEquals(item.title,label.title)
                assertEquals(item.description(true),label.detail)
                assertEquals(rack.picks[i].available,label.available)
                if(label.available)assertTrue(label.hint.contains("亮盘"))
            }
        }
    }

    @Test fun restTradeDisplaysHpAfterReplacingAnEquippedHealthBoon(){
        val build=TrailBuild(setOf(TrailItem.HEART,TrailItem.BEAT,TrailItem.TURN),RogueLoadout())
        assertEquals(100,build.restTradeHp(117,TrailItem.DAWN))
        assertEquals(105,build.restTradeHp(117,null))
        assertEquals(1,build.restTradeHp(13,TrailItem.DAWN))
    }

    @Test fun refreshRetiresOldTagsAndInputBeforeTheNextPick(){
        val t=first(TrailKind.CACHE)
        val oldRack=TrailRack(t)
        val oldStock=t.offers.toList()
        val balance=t.gold-t.refreshCost
        assertTrue(t.canRefresh)
        t.refresh()
        assertEquals(balance,t.gold)
        assertFalse(t.canRefresh)
        assertTrue(t.offers.none{it in oldStock})
        assertNull(merchandiseLabel(t,oldRack,0,true,true,true))
        val before=t.snapshot()
        oldRack.resolve(t,0)
        assertEquals(before,t.snapshot())
        val item=t.offers.first()
        TrailRack(t).resolve(t,0)
        assertTrue(item in t.active)
        assertEquals(TrailStage.MAP,t.stage)
    }

    @Test fun robberyRetiresEveryPurchaseUntilVictoryThenEvenTheEmptyStoreHasAnExit(){
        val t=shop()
        val rack=TrailRack(t)
        repeat(3){t.hitMaster()}
        assertFalse(t.atCounter)
        assertTrue(t.counterVisible("",true)) // warning, no inventory or trade controls
        assertFalse(t.counterVisible("",false))
        assertNull(merchandiseLabel(t,rack,0,true,true,true))
        t.finish(TrailCampaignTest().fight(requireNotNull(t.match)))
        val gold=t.gold
        repeat(t.offers.size){
            val free=TrailRack(t)
            val label=requireNotNull(merchandiseLabel(t,free,0,true,true,true))
            assertEquals("松开领取",label.hint)
            assertEquals("免费",label.price)
            free.resolve(t,0)
        }
        assertEquals(gold,t.gold)
        assertTrue(t.offers.isEmpty())
        assertTrue(t.counterVisible("",false))
        assertFalse(t.canRefresh)
        t.leave()
        assertFalse(t.atCounter)
        assertEquals(gold,t.gold)
    }

    @Test fun everySlotOnTheCenteredShelfIsReachableWithEitherPinchOrTrigger(){
        for(scale in listOf(.76f,1f,1.1f))for(pad in listOf(false,true))for(side in listOf(-1,1)){
            val goods=List(4){i->V((i-1.5f)*.119f,-.195f,-.492f)*scale}
            val tray=V(0f,-.28f,-.335f)*scale
            val ctl=V(side*.08f,-.118f,-.106f)*scale
            val reach=if(pad)1.06f else .58f*scale
            val bar=V(0f,CounterLayout.RISE,-CounterLayout.DEPTH)*reach
            val radius=CounterLayout.WIDTH*reach*.5f
            // More clearance than the actual navigation strip, including its
            // warning row. No implicit panel interception is assumed.
            fun blocked(origin:V,dir:V):Float {
                val normal=bar.normalize()
                val d=V.dot(bar-origin,normal)/V.dot(dir,normal)
                val p=origin+dir*d-bar
                return if(d>0f && kotlin.math.abs(p.x)<radius && kotlin.math.abs(p.y)<radius*.24f)
                    d else Float.POSITIVE_INFINITY
            }
            for((index,start) in goods.withIndex()){
                val input=TrailSceneInput()
                fun sample(at:V,held:Boolean,edge:Boolean=false):Int {
                    val dir=(at-ctl).normalize()
                    val hand=if(pad) Hand(ctl,true,ray=ControllerRay(ctl,dir,held,edge),panel=blocked(ctl,dir))
                        else Hand(at+V(0f,0f,.052f),false,pinch=at to held)
                    return input.step(.02f,goods,goods,tray,null,V.ZERO,
                        if(side<0)hand else null,if(side>0)hand else null,scale=scale)
                }
                repeat(16){sample(start,false)}
                assertEquals(index,input.hoverIndex)
                sample(start,true,true)
                assertEquals(index,input.heldIndex)
                for(i in 1..12)sample(start+(tray-start)*(i/12f),true)
                assertTrue(input.confirmHover)
                assertEquals(index,sample(tray,false))
                assertEquals(-1,sample(tray,false))
            }
        }
    }

    @Test fun lostTriggerSampleOverTheTrayDoesNotCompleteAPurchase(){
        val input=TrailSceneInput()
        val item=V(0f,-.195f,-.492f)
        val tray=V(0f,-.28f,-.335f)
        val base=V(.08f,-.118f,-.106f)
        fun step(target:V,held:Boolean,edge:Boolean=false,neutral:Boolean=!held):Int {
            val ray=ControllerRay(base,(target-base).normalize(),held,edge,neutral)
            return input.step(.02f,1,listOf(item),tray,null,V.ZERO,Hand(base,true,ray=ray),null)
        }
        repeat(16){step(item,false)}
        step(item,true,true)
        repeat(8){step(tray,true)}
        assertTrue(input.confirmHover)
        assertEquals(-1,step(tray,false,neutral=false))
        assertEquals(-1,input.heldIndex)
        repeat(16){assertEquals(-1,step(tray,false))}
    }
}
