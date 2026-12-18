package dev.naiquan

import com.pico.spatial.core.math.Vector3 as V
import dev.naiquan.TrailSceneInput.Hand
import org.junit.Assert.*
import org.junit.Test

class MasterContactTest {
    private val shop=TrailNode(2,1,TrailKind.SHOP,0,33)
    private val face=V(0f,.015f,-.578f)
    private val dish=V(0f,-.28f,-.335f)
    private val goods=listOf(V(.059f,-.195f,-.492f))
    private val input=TrailSceneInput()

    @Test fun visitedCounterStaysPutAcrossWalkingTurningAndInputChanges(){
        val anchor=TrailTablePlacement()
        val start=V(.1f,1.56f,-.2f)
        val moved=V(1.5f,1.35f,.7f)
        anchor.place(shop,start,stageYaw(.2f),stageYaw(-.425f),.58f)
        val facing=anchor.facing
        repeat(5){
            anchor.place(shop,moved,stageYaw(2.6f),stageYaw(-.55f),.43f)
            assertEquals(start,anchor.origin)
            assertEquals(facing,anchor.facing)
            assertEquals(1f,anchor.scale,1e-5f)
        }
        // A separate visit can have identical roll, lane and depth.
        val next=shop.copy()
        anchor.place(next,moved,stageYaw(2.6f),stageYaw(-.55f),.43f)
        assertEquals(moved,anchor.origin)
        assertEquals(.76f,anchor.scale,1e-5f)
        anchor.invalidateOrigin()
        anchor.place(next,start,stageYaw(.2f),stageYaw(-.425f),.58f)
        assertEquals(start,anchor.origin)
    }

    private fun step(hand:Hand?,side:Int=1,head:V=V.ZERO,scale:Float=1f,ready:Boolean=true):Int =
        input.step(.02f,shop,goods,dish,face*scale,head,
            if(side==-1)hand else null,if(side==1)hand else null,ready,scale)

    @Test fun highAndWideStrikesLandOnBothSidesForHandsAndControllers(){
        for(scale in listOf(.76f,1f,1.1f))for(side in listOf(1,-1))for(pad in listOf(false,true)){
            input.reset()
            fun glove(z:Float):Hand{
                val p=(face+V(side*.12f,.112f,z))*scale
                return if(pad)Hand(p,true,ray=ControllerRay(p,(face*scale-p).normalize(),false,false))
                    else Hand(p,true)
            }
            repeat(15){assertEquals(-1,step(glove(.29f),side,scale=scale))}
            assertEquals(-2,step(glove(.096f),side,scale=scale))
            assertEquals(side,input.strikeSide)
            repeat(20){assertEquals(-1,step(glove(.096f),side,scale=scale))}
            assertEquals(-1,input.heldIndex)
        }
    }

    @Test fun shortRightJabAfterSlowWindupDoesNotRequireReturningToTheChest(){
        repeat(30){i->assertEquals(-1,step(Hand(face+V(0f,0f,.31f-.004f*i),true)))}
        assertEquals(-2,step(Hand(face+V(0f,0f,.11f),true)))
        repeat(14){assertEquals(-1,step(Hand(face+V(0f,0f,.105f),true)))}
        assertEquals(-1,step(Hand(face+V(0f,0f,.02f),true)))
        assertEquals(-1,step(Hand(face+V(0f,0f,.218f),true)))
        assertEquals(-2,step(Hand(face+V(0f,0f,.11f),true)))
    }

    @Test fun bodyMotionClickingAndLookingAtGoodsNeverMakeAWarnedPunch(){
        val guard=face+V(0f,0f,.32f)
        repeat(15){step(Hand(guard,true))}
        for(i in 1..6){
            val walk=V(0f,0f,-.04f*i)
            assertEquals(-1,step(Hand(guard+walk,true),head=walk))
        }
        input.reset()
        repeat(15){step(Hand(guard,true))}
        assertEquals(-1,step(Hand(face+V(0f,0f,.13f),true),ready=false))
        assertEquals(-1,step(Hand(face+V(0f,0f,.13f),true)))
        val keyPoint=V(0f,0f,-1f)
        fun press(p:V)=Hand(p,true,ray=ControllerRay(p,keyPoint,true,false))
        repeat(15){step(press(guard))}
        assertEquals(-1,step(press(face+V(0f,0f,.13f))))
        repeat(15){step(Hand(goods[0]+V(0f,0f,.18f),true))}
        assertEquals(-1,step(Hand(goods[0],true)))
    }

    @Test fun eitherHandCanGrabAndWalkAwayWithoutHittingTheMerchant(){
        for(side in listOf(1,-1)){
            input.reset()
            fun hold(p:V,down:Boolean)=Hand(p+V(0f,0f,.055f),false,p to down)
            repeat(14){step(hold(goods[0],false),side)}
            step(hold(goods[0],true),side)
            assertEquals(0,input.heldIndex)
            for(i in 1..15){
                val offset=V(0f,0f,.048f*i)
                assertEquals(if(i==15)-3 else -1,step(hold(goods[0]+offset,true),side,offset))
            }
        }
    }

    @Test fun withdrawingRightFistCannotGrabGoodsOnTheFirstPinchLikeSample(){
        val palm=goods[0]+V(0f,0f,.06f)
        fun bare(down:Boolean)=Hand(palm,false,goods[0] to down)
        repeat(14){step(bare(false))}
        step(Hand(palm,true))
        step(bare(true))
        assertEquals(-1,input.heldIndex)
        step(bare(false))
        step(bare(true))
        assertEquals(0,input.heldIndex)
    }
}
