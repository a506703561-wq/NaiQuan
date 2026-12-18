package dev.naiquan

import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class ComboInputTest {
    private fun hit(type:Punch, left:Boolean=true, part:Part?=Part.CHEST) = Strike(type,part,left)
    private fun charged(path:Punch, left:Boolean=true, part:Part=Part.CHEST) =
        Strike(Punch.CHARGE,part,left,heavy=true,trajectory=path)

    @Test fun aBufferedUppercutCanCloseOneMoveAndStartTheNext() {
        val f=Fight(1,seed=77,training=true,readRings=true)
        f.drill("FREE")
        f.taught=emptySet()
        f.step(.02f,Controls(listOf(hit(Punch.JAB,part=Part.BELLY),hit(Punch.UPPER,false))))
        assertEquals("肚皮弹簧 +",f.combo)
        assertEquals(25,f.energy)
        f.step(.15f,Controls(listOf(hit(Punch.HOOK,part=Part.HEAD))))
        assertEquals("奶蛙回旋 +",f.combo)
        assertEquals(50,f.energy)
        assertEquals(3,f.hits)
    }

    @Test fun ordinaryFastStraightsStayFreeAndCanPivotToAnUppercut(){
        for(left in listOf(false,true)){
            val ch=Chain()
            repeat(6){
                assertNull(ch.strike(hit(Punch.CROSS,left || it%2==0,Part.BELLY)))
                assertNull(ch.suggest(-1))
                assertEquals(Punch.UPPER,ch.suggest(0))
                ch.tick(.16f)
            }
            assertEquals(0,ch.progress(3))
            assertEquals("肚皮弹簧",ch.strike(charged(Punch.UPPER,left)))
            assertTrue(ch.bonus)
        }
    }

    @Test fun chargedArcsKeepTheirDirectionAndHand() {
        val ch=Chain()
        ch.strike(charged(Punch.HOOK))
        assertEquals(false,ch.left)
        ch.strike(charged(Punch.HOOK,false))
        assertEquals(true,ch.left)
        assertEquals("摇头晃脑",ch.strike(charged(Punch.HOOK,part=Part.HEAD)))
        assertTrue(ch.bonus)
        ch.strike(charged(Punch.UPPER,false))
        assertEquals("奶蛙回旋",ch.strike(charged(Punch.HOOK)))
        assertFalse(ch.bonus)
        ch.strike(charged(Punch.HOOK,false,Part.BELLY))
        assertEquals("肚皮弹簧",ch.strike(charged(Punch.UPPER)))
        assertTrue(ch.bonus)
    }

    @Test fun simultaneousHandsKeepOnePathAndNeverSupplyTwoSteps() {
        val ch=Chain()
        ch.strike(hit(Punch.JAB))
        val pair=hit(Punch.CROSS,false).pairedWith(hit(Punch.UPPER).copy(heavy=true))
        assertEquals(Punch.DOUBLE,pair.type)
        assertEquals(Punch.UPPER,pair.motionType)
        assertEquals("肚皮弹簧",ch.strike(pair))
        ch.reset()
        ch.strike(hit(Punch.JAB).pairedWith(hit(Punch.CROSS,false)))
        ch.strike(hit(Punch.CROSS,false))
        assertNull(ch.strike(hit(Punch.CHARGE)))
    }

    @Test fun aMeasuredDiagonalRiseCanCompleteAnUppercutButWristDriftCannot() {
        val detector=MotionDetector()
        val target=PunchTarget(-.27f,1f,1f)
        val right=HandPoint(.10f,-.29f,.30f)
        val stroke=(0..8).flatMap { i ->
            val left=HandPoint(-.04f,-.39f+i*.018f,.20f+i*.032f)
            detector.step(.02f,left,right,target,reactNow=true,allowCharge=false,adapt=false).strikes
        }.single()
        assertNotNull(stroke.part)
        assertTrue(stroke.follows(Punch.UPPER))
        val ch=Chain()
        ch.strike(hit(Punch.CROSS,false))
        ch.tick(.22f)
        assertEquals("肚皮弹簧",ch.strike(stroke))
        assertNull(alternateArc(Punch.JAB,.018f,.03f,.19f,.58f))
        assertNull(alternateArc(Punch.JAB,-.12f,.02f,.20f,.58f))
        assertEquals(Punch.HOOK,alternateArc(Punch.JAB,.11f,.02f,.20f,.58f))
        assertNull(alternateArc(Punch.JAB,.02f,-.12f,.20f,.58f))
    }

    @Test fun twoAmbiguousDirectionsCannotCreateAComboOnTheirOwn() {
        val ch=Chain()
        ch.strike(hit(Punch.JAB).copy(alternate=Punch.UPPER))
        ch.tick(.45f)
        assertNull(ch.strike(hit(Punch.JAB).copy(alternate=Punch.HOOK)))
        ch.reset()
        repeat(8) {
            ch.tick(.18f)
            val combo=ch.strike(hit(Punch.CROSS,it%2==0).copy(alternate=Punch.UPPER))
            assertNull(combo)
        }
        assertEquals(Punch.UPPER,ch.next)
        ch.reset()
        repeat(4){ch.strike(hit(Punch.JAB))}
        assertNull(ch.strike(hit(Punch.CHARGE)))
    }

    @Test fun actualContactTimeCountsButLateOrCancelledStrokesDoNot() {
        val ch=Chain()
        val buffered=hit(Punch.UPPER,false).copy(contactDelay=.024f)
        ch.strike(hit(Punch.CROSS))
        ch.tick(ComboTiming.ARC+.015f)
        assertNull(ch.next)
        assertEquals("肚皮弹簧",ch.strike(buffered))
        ch.tick(ComboTiming.ARC-.01f)
        assertNull(ch.strike(hit(Punch.HOOK)))
        ch.strike(hit(Punch.CROSS))
        ch.tick(ComboTiming.ARC+.03f)
        assertNull(ch.strike(buffered))
        ch.strike(hit(Punch.JAB))
        ch.reset()
        assertNull(ch.strike(buffered))
        ch.reset()
        ch.strike(hit(Punch.JAB))
        ch.tick(.65f)
        assertEquals(0,ch.progress(3))
        assertEquals(1,ch.progress(0))
        ch.strike(hit(Punch.CROSS,false))
        ch.strike(hit(Punch.RAPID))
        assertNull(ch.strike(hit(Punch.CHARGE)))
    }

    @Test fun aMissedFinisherCanOnlyBeRepeatedOnce() {
        val ch=Chain()
        ch.strike(hit(Punch.UPPER))
        assertNull(ch.strike(hit(Punch.HOOK,part=null)))
        assertEquals(Punch.HOOK,ch.next)
        assertEquals("奶蛙回旋",ch.strike(charged(Punch.HOOK)))
        ch.strike(hit(Punch.UPPER))
        repeat(2){assertNull(ch.strike(hit(Punch.HOOK,part=null)))}
        assertNull(ch.next)
        assertNull(ch.strike(charged(Punch.HOOK)))
    }

    @Test fun directedFollowUpStillRequiresTheCorrectHandAndRealContact() {
        val follow=FollowUp()
        follow.begin(Follow.SEQUENCE,5,false,null,setOf(Punch.UPPER),Random(9))
        follow.tick(.35f)
        follow.tick(.02f)
        val left=requireNotNull(follow.hand)
        assertFalse(follow.accept(charged(Punch.UPPER,!left),emptyList()))
        assertFalse(follow.accept(hit(Punch.UPPER,left,null),emptyList()))
        assertFalse(follow.accept(hit(Punch.CROSS,left),emptyList()))
        assertTrue(follow.accept(hit(Punch.CROSS,left).copy(alternate=Punch.UPPER),emptyList()))
        assertEquals(1,follow.hits)
    }
}
