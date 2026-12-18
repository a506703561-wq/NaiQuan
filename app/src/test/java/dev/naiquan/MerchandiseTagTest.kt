package dev.naiquan

import com.pico.spatial.core.math.Vector3 as V
import org.junit.Assert.*
import org.junit.Test

class MerchandiseTagTest {
    private val eye=V.ZERO
    private val item=V(0f,-.195f,-.492f)
    private val dish=V(0f,-.28f,-.335f)
    private val stock=listOf(item,item+V(.119f,0f,0f))

    @Test fun pickingUpHasPriorityAndReadingTheCardItselfKeepsItVisible(){
        val f=ShelfFocus()
        fun focus(at:V,h:Int=-1,p:Int=-1)=f.pick(stock,h,p,eye,at.normalize(),1f,.02f)
        assertEquals(0,focus(item))
        val tag=tagPlacement(eye,item)
        repeat(120){assertEquals(0,focus(tag.center))}
        assertEquals(1,focus(item,p=1))
        assertEquals(0,focus(item,h=0,p=1))
        assertEquals(1,focus(stock[1]))
        repeat(26){ focus(V(0f,0f,1f)) }
        assertEquals(-1,focus(V(0f,0f,1f)))
        f.reset()
        assertEquals(-1,focus(tag.center))
    }

    @Test fun elevatedLabelIsOutsideTheItemAndNearPlaneAtAllReachSettings(){
        for(k in listOf(.1f,.76f,1f,1.1f,1.5f)){
            val pos=item*k
            val tag=tagPlacement(eye,pos)
            assertTrue(tag.center.isFinite() && tag.center.length()>=.38f)
            val offset=tag.center-pos.normalize()*V.dot(pos.normalize(),tag.center)
            assertTrue(offset.y>0f)
            assertTrue(offset.length() > .048f + tag.width*.235f)
        }
        assertTrue(tagPlacement(eye,eye).center.isFinite())
    }

    @Test fun priceAndActionFollowTheActualRackAndNeverSpendForPreview(){
        val shop=(0..255).asSequence().mapNotNull{seed->
            val run=TrailRun().apply{start(0,seed)}
            run.select(run.choices.single{it.kind==TrailKind.EVENT}.lane)
            run.leave()
            val lane=run.choices.firstOrNull{it.kind==TrailKind.SHOP}?.lane ?: return@mapNotNull null
            run.select(lane)
            run.takeIf{it.offers.any{v->it.price(v)>it.gold} && it.offers.any{v->it.price(v)<=it.gold}}
        }.first()
        val rack=TrailRack(shop)
        val before=shop.snapshot()
        val sale=CounterSale(requireNotNull(shop.node),shop.offers.toList(),shop.gold)
        assertNull(sale.receipt(shop,true))
        for((i,goods) in shop.offers.withIndex()){
            val cost=shop.price(goods)
            val tag=requireNotNull(merchandiseLabel(shop,rack,i,true,true,true))
            assertEquals(goods.title,tag.title)
            assertTrue(tag.price.startsWith("$cost 金"))
            assertEquals(cost<=shop.gold,tag.ready)
            assertEquals(cost<=shop.gold,tag.hint=="松开购买")
            assertEquals(goods.description(true),tag.detail)
            assertFalse(requireNotNull(merchandiseLabel(shop,rack,i,false,false,false)).ready)
        }
        assertEquals(before,shop.snapshot())
        val index=rack.picks.indexOfFirst{it.available}
        val goods=shop.offers[index]
        val price=shop.price(goods)
        rack.resolve(shop,index)
        val receipt=requireNotNull(sale.receipt(shop,true))
        assertEquals(goods.title,receipt.title)
        assertEquals("−$price 金",receipt.price)
        assertEquals("剩余 ${shop.gold} 金",receipt.effect)
        assertNull(merchandiseLabel(shop,rack,0,true,true,true))
        shop.leave()
        assertNull(sale.receipt(shop,true))
    }

    @Test fun rackAndCardStayInSyncForRewardsAndEvents(){
        repeat(24){seed->
            val run=TrailRun().apply{begin(0,0,seed)}
            val node=run.choices.first{it.kind==TrailKind.CACHE || it.kind==TrailKind.EVENT}
            run.select(node.lane)
            val rack=TrailRack(run)
            val before=run.snapshot()
            for(i in rack.picks.indices){
                val tag=requireNotNull(merchandiseLabel(run,rack,i,true,true,false))
                assertEquals(rack.picks[i].available,tag.ready)
                if(rack.isLoot)assertEquals("免费",tag.price)
            }
            assertEquals(before,run.snapshot())
        }
    }

    @Test fun inspectingAtOriginalHeightDoesNotBuyButAReleaseAtTheTrayRimDoes(){
        val input=TrailSceneInput()
        fun move(p:V,down:Boolean)=input.step(.02f,1,stock,dish,null,eye,
            TrailSceneInput.Hand(p+V(0f,0f,.05f),false,p to down),null)
        repeat(16){move(item,false)}
        move(item,true)
        repeat(8){move(item,true)}
        val inspect=V(0f,item.y,dish.z)
        repeat(6){move(inspect,true)}
        assertFalse(input.confirmHover)
        assertEquals(-1,move(inspect,false))
        repeat(16){move(item,false)}
        move(item,true)
        repeat(8){move(item,true)}
        val edge=dish+V(.097f,0f,0f)
        move(edge,true)
        assertTrue(input.confirmHover)
        assertEquals(dish,input.heldPosition)
        assertEquals(0,move(edge+V(.015f,0f,0f),false))
        assertEquals(-1,move(edge,false))
    }
}
