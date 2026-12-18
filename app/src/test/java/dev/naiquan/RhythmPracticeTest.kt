package dev.naiquan

import org.junit.Assert.*
import org.junit.Test

class RhythmPracticeTest {
    private fun contact(kind:Punch,left:Boolean=true,part:Part?=Part.CHEST)=Strike(kind,part,left)

    @Test fun jabOrHookCanSwitchHandsInEitherDirectionOrRepeatTheLead(){
        for(left in listOf(true,false))for(finish in listOf(true,false))
            for(kind in listOf(Punch.JAB,Punch.CROSS,Punch.HOOK)){
                val chain=Chain()
                assertNull(chain.strike(contact(kind,left,Part.BELLY)))
                chain.tick(1.72f)
                assertEquals(1,chain.progress(0))
                assertEquals(!left,chain.suggestLeft(0))
                assertEquals(Punch.UPPER,chain.suggest(0))
                assertEquals("肚皮弹簧",chain.strike(contact(Punch.UPPER,finish)))
                assertTrue(chain.bonus)
                chain.tick(1.82f)
                assertEquals("奶蛙回旋",chain.strike(contact(Punch.HOOK,!finish,Part.HEAD)))
                assertTrue(chain.bonus)
            }
    }
    @Test fun mirroredHooksStillNeedThreeDifferentStrokes(){
        for(left in listOf(true,false)){
            val chain=Chain()
            chain.strike(contact(Punch.HOOK,left))
            chain.tick(1.7f)
            assertNull(chain.strike(contact(Punch.HOOK,left)))
            assertEquals(1,chain.progress(2))
            assertNull(chain.strike(contact(Punch.HOOK,!left)))
            assertEquals(left,chain.suggestLeft(2))
            assertEquals("摇头晃脑",chain.strike(contact(Punch.HOOK,left)))
        }
    }
    @Test fun backedUpFocusCannotOfferARemovedSkill(){
        assertEquals(listOf("智能推荐","肚皮弹簧","奶蛙回旋","摇头晃脑"),focusNames)
        val chain=Chain()
        repeat(8){
            assertNull(chain.strike(contact(Punch.RAPID,it%2==0)))
            assertEquals(0,chain.progress(3))
            assertNotEquals(3,chain.track(3))
            chain.tick(.2f)
        }
        assertNull(chain.strike(contact(Punch.CHARGE)))
    }
    @Test fun droppingTheGloveDoesNotSupplyAnUppercut(){
        val chain=Chain()
        val hook=contact(Punch.CHARGE,false,Part.BELLY).copy(trajectory=Punch.HOOK,heavy=true)
        chain.strike(hook)
        chain.tick(1.277f)
        assertNull(alternateArc(Punch.CROSS,.02f,-.12f,.20f,.58f))
        assertEquals(1,chain.progress(0))
        chain.tick(.8f)
        assertEquals(0,chain.progress(0))
        chain.strike(hook)
        chain.tick(.533f)
        assertEquals("肚皮弹簧",chain.strike(contact(Punch.UPPER)))
        assertTrue(chain.bonus)
    }
    @Test fun aLateBeatExplainsTheResetButNeverBlocksANewOpener(){
        val drill=SkillPractice(GymSkill.SPRING,manual=true)
        val f=Fight(1,training=true,seed=12)
        drill.reset(f)
        repeat(118){drill.preview(f,.02f)}
        fun play(vararg hits:Strike){
            val input=Controls(hits.toList())
            f.step(.04f,input)
            drill.score(f,input,.04f)
        }
        play(contact(Punch.JAB))
        assertNull(drill.correction)
        repeat(56){play()}
        assertEquals("coach_beat_late",drill.correction)
        play(contact(Punch.JAB,false))
        assertNull(drill.correction)
        repeat(5){play()}
        play(contact(Punch.UPPER))
        assertTrue(drill.passed)
    }
    @Test fun hudShowsActualLeadAndRecommendsOppositeHand(){
        assertEquals("左刺拳",beatName(0,0,0,false,null))
        assertEquals("右上勾",beatName(0,1,1,true,Punch.JAB))
        assertEquals("右摆拳",beatName(0,0,1,false,Punch.HOOK))
        assertEquals("左上勾",beatName(0,1,1,false,Punch.HOOK))
        assertEquals("左摆拳",beatName(2,1,1,false,Punch.HOOK))
        assertEquals("右摆拳",beatName(2,2,2,true,Punch.HOOK))
        assertEquals("左摆拳",beatName(1,1,1,false,Punch.UPPER))
    }
    @Test fun heavyPracticeAcceptsBothPathsEvenOnACritAndRejectsLightOrBlockedHits(){
        for(charged in listOf(true,false)){
            val drill=SkillPractice(GymSkill.HEAVY,manual=true)
            val f=Fight(1,training=true,seed=12)
            drill.reset(f)
            repeat(118){drill.preview(f,.02f)}
            fun play(hit:Strike){
                val c=Controls(listOf(hit))
                f.step(.04f,c)
                drill.score(f,c,.04f)
            }
            play(contact(Punch.JAB))
            assertFalse(f.heavyDrillHit)
            val shot=contact(if(charged)Punch.CHARGE else Punch.RAPID,false,Part.BELLY).copy(heavy=true)
            play(shot.copy(guardAtContact=true))
            assertFalse(f.heavyDrillHit)
            assertFalse(f.hitNaturalHeavy)
            var got=false
            f.onImpact={_,_,_,_->got=true;assertEquals(!charged,f.hitNaturalHeavy)}
            play(shot)
            assertTrue(got)
            assertTrue(drill.passed)
            assertEquals(charged,f.chargedDrillHit)
            assertEquals(if(charged)"蓄力重拳命中" else "自然重拳命中",drill.feedback)
        }
    }
}
