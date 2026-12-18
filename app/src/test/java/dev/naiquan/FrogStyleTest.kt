package dev.naiquan

import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class FrogStyleTest {
    private val idle=Controls()
    private val jab=Strike(Punch.JAB,Part.CHEST,true)
    private val lean=Threat("侧闪",Guard.LEFT,Dodge.LEAN,10,Part.BELLY)
    private val hug=Threat("合抱",Guard.BOTH,Dodge.DUCK,20,Part.BELLY)

    private fun round(level:Int,rings:Boolean=false,training:Boolean=false)=
        Fight(level,seed=77,training=training,readRings=rings).apply{step(bout.intro,idle)}

    private fun Fight.warning(){
        repeat(800){
            if(qte>0f)return
            step(.01f,idle)
        }
        fail("找不到第 $level 关预告")
    }

    private fun FrogStyle.hit(s:Strike,blocked:Boolean=false)=
        bonus(s,blocked,false,s.heavy || s.type==Punch.CHARGE)

    @Test fun everySchoolHasADistinctCardAndKeepsItsFirstTelegraph(){
        for(rings in listOf(false,true)){
            val cards=(1..12).map{FrogStyle.card(it,readRings=rings)}+FrogStyle.card(1,true,rings)
            assertEquals(13,cards.map{it.title}.distinct().size)
            for(card in cards){
                assertTrue(card.extra in 12..24)
                assertTrue(card.tactic.length in 1..22)
                if(rings)assertFalse(card.tactic.contains("挡"))
            }
            assertEquals(cards.last(),round(22,rings).school.card)
        }
        for(level in 1..21){
            val f=round(level)
            val ai=Opponent(Random(17),level)
            val control=Opponent(Random(17),level)
            val first=f.school.plan(ai,0,1).first()
            assertEquals(control.attack(f.foe),first)
            assertEquals(0f,f.school.announce(first),0f)
        }
    }

    @Test fun ordinaryPhrasesChangeSidesTargetsAndRhythmWithoutShrinkingAWarning(){
        fun phrase(level:Int,group:Int=0):List<Threat>{
            val style=round(level).school
            val moves=style.plan(Opponent(Random(17),level,allowHugs=false),group,1)
            for((i,t) in moves.withIndex()){
                assertTrue(style.announce(t)>=0f)
                assertEquals(i+1,style.beat)
                assertEquals(moves.size,style.length)
            }
            return moves
        }
        assertEquals(1,phrase(1).size)
        assertEquals(2,phrase(1,1).size)
        val bounce=phrase(2)
        assertEquals(bounce[0].guard,bounce[1].guard)
        assertEquals(listOf(Part.CHEST,Part.BELLY),bounce.map{it.open})
        assertEquals(1,phrase(2,1).size)
        for(level in listOf(6,19)){
            val cross=phrase(level)
            assertNotEquals(cross[0].guard,cross[1].guard)
        }
        val pats=phrase(8)
        assertEquals(pats[0].guard,pats[1].guard)
        assertNotEquals(pats[1].guard,pats[2].guard)
        assertEquals(listOf(10,5,10),pats.map{it.cost})
        assertEquals(listOf(Dodge.DUCK,Dodge.LEAN),phrase(10).map{it.dodge})
        assertEquals(listOf(Dodge.NONE,Dodge.DUCK),phrase(12).map{it.dodge})
        assertEquals(1,phrase(20).map{it.guard}.distinct().size)
        assertTrue(phrase(4,2).all{it.guard==Guard.LEFT || it.guard==Guard.RIGHT})
        assertTrue(phrase(13).single().hug)
        val style=round(3).school
        val delayed=style.plan(Opponent(Random(12),3,allowHugs=false),1,1)
        assertTrue(style.announce(delayed[1])>.3f)
        assertTrue(style.rest(.12f,true)>.3f)
        assertEquals(0f,style.announce(lean),0f)
        assertEquals(.12f,style.rest(.12f,true),0f)
    }

    @Test fun randomTwoSideGuardsKeepTheirExactSlotEvenInACancelledPhrase(){
        val f=round(8)
        val ai=Opponent(Random(18),f.level,hugSeed=77)
        val control=Opponent(Random(18),f.level,hugSeed=77)
        var hugs=0
        repeat(24){group->
            val moves=f.school.plan(ai,group,3)
            val original=List(3){control.attack(f.foe)}
            for(i in moves.indices){
                assertEquals(original[i].hug,moves[i].hug)
                if(moves[i].hug){
                    assertEquals(original[i],moves[i])
                    hugs++
                }
            }
            val exposed=if(group%2==0)1 else 3
            repeat(exposed){
                ai.announced(moves[it])
                control.announced(original[it])
            }
        }
        assertTrue(hugs>0)
    }

    @Test fun trainingAndBossesKeepOriginalMovesAndFinalesKeepTheirOwnClock(){
        for(f in listOf(round(2,training=true),round(2),round(21),round(22))){
            val style=if(f.level==2 && !f.training)FrogStyle(f,disabled=true) else f.school
            val ai=Opponent(Random(9),f.level)
            val control=Opponent(Random(9),f.level)
            for(i in 0..2){
                val t=style.plan(ai,i,1).single()
                assertEquals(control.attack(f.foe),t)
                assertEquals(0f,style.announce(t),0f)
                assertEquals(.12f,style.rest(.12f,true),0f)
            }
            if(f.level==2){
                style.defended(lean,false,true,true)
                assertEquals(0,style.hit(jab))
                assertEquals("",style.hint)
            }
        }
    }

    @Test fun cleanLinksRequireTheRightHandZoneWeightAndTrajectory(){
        val first=round(1).school
        first.defended(lean,true,false,false)
        assertEquals(0,first.hit(jab))
        assertEquals(0,first.hit(jab))
        assertEquals(14,first.hit(jab.copy(left=false)))
        assertEquals(0,first.hit(jab))

        val flank=round(6).school
        assertEquals(0,flank.hit(jab.copy(part=Part.LEFT)))
        assertEquals(0,flank.hit(jab.copy(part=Part.LEFT)))
        assertEquals(16,flank.hit(jab.copy(part=Part.RIGHT)))

        val eclipse=round(12).school
        assertEquals(0,eclipse.hit(jab.copy(heavy=true)))
        assertEquals(0,eclipse.hit(jab))
        assertEquals(14,eclipse.hit(jab.copy(heavy=true)))

        val wings=round(10).school
        assertEquals(0,wings.hit(jab))
        assertEquals(14,wings.hit(jab.copy(part=Part.BELLY)))

        val awakened=round(22).school
        assertEquals(0,awakened.hit(jab))
        assertEquals(0,awakened.hit(jab.copy(type=Punch.CROSS)))
        assertEquals(12,awakened.hit(jab.copy(type=Punch.HOOK)))
    }

    @Test fun blockedWrongOrExpiredPunchesBreakThreeJabProgress(){
        val f=round(8)
        val style=f.school
        assertEquals(0,style.hit(jab))
        assertEquals(0,style.hit(jab))
        assertEquals(0,style.hit(jab,blocked=true))
        assertEquals(0,style.hit(jab))
        assertEquals(0,style.hit(jab.copy(type=Punch.UPPER)))
        assertEquals(0,style.hit(jab))
        assertEquals(0,style.hit(jab))
        f.step(ComboTiming.ARC+.05f,idle)
        assertEquals(0,style.hit(jab))
        assertEquals(0,style.hit(jab.copy(type=Punch.CROSS)))
        assertEquals(18,style.hit(jab.copy(type=Punch.RAPID)))
        assertEquals(0,style.hit(jab))
        assertEquals(1,style.awardId)
    }

    @Test fun counterRewardsExpireAndOnlyMatchTheActualDefense(){
        val egg=round(2).school
        val opening=egg.plan(Opponent(Random(4),2),0,1).first()
        egg.announce(opening)
        assertTrue(egg.rest(.12f,true)<.2f)
        egg.defended(opening,false,true,false)
        assertTrue(egg.rest(.12f,true)>=.8f)
        assertEquals(14,egg.hit(jab))

        val blue=round(20).school
        val hook=jab.copy(type=Punch.HOOK)
        blue.defended(lean,true,false,true)
        assertEquals(0,blue.hit(hook))
        blue.defended(lean,false,true,false)
        assertEquals(18,blue.hit(hook))
        assertEquals(0,blue.hit(hook))
        assertEquals(18,blue.hit(jab.copy(dash=true)))
        val green=round(13)
        val upper=jab.copy(type=Punch.UPPER)
        green.school.defended(lean,false,true,true)
        assertEquals(0,green.school.hit(upper))
        green.school.defended(hug,true,false,false)
        assertEquals(18,green.school.hit(upper))
        green.school.defended(hug,false,true,true)
        green.step(1.95f,idle)
        assertEquals(0,green.school.hit(upper))
        green.school.defended(hug,false,true,true)
        assertEquals(18,green.school.hit(jab.copy(heavy=true)))
    }

    @Test fun realDodgeAndPerfectBlockPayTheExtraPressureOnlyOnTheReturn(){
        for(level in listOf(2,3)){
            val dodging=level==2
            val f=round(level,rings=dodging)
            f.warning()
            assertEquals(if(dodging)ReadRing.EVADE else null,f.readRing)
            f.step(f.qte-.15f,idle)
            f.step(f.qte,if(dodging)Controls(lean=true) else Controls(cover=true))
            assertTrue(f.counter>0f)
            assertEquals(0,f.school.awardId)
            val before=f.breakValue
            val target=if(dodging)Part.entries.first{it!=f.opening && it!=f.weak} else requireNotNull(f.opening)
            f.step(.01f,Controls(listOf(jab.copy(part=target))))
            assertEquals(1,f.school.awardId)
            val normal=if(dodging)10f else 14f
            assertEquals(before+normal+f.school.card.extra,f.breakValue,.01f)
        }
    }

    @Test fun yellowDodgesEnableBothReturnStylesWithoutAGuard(){
        for(level in listOf(5,9)){
            val f=(0..31).asSequence().map{seed->
                Fight(level,seed=seed,readRings=true).apply{step(bout.intro,idle);warning()}
            }.first{it.readRing==ReadRing.EVADE}
            assertTrue(f.school.card.tactic.contains("闪避"))
            val needsPerfect=level==9
            val dodge=Controls(duck=f.dodge==Dodge.DUCK,lean=f.dodge==Dodge.LEAN)
            // A pose is timestamped at the end of the submitted frame.
            // Register the ordinary dodge early and hold through impact.
            if(needsPerfect)f.step(f.qte-.15f,idle) else f.step(.01f,dodge)
            f.step(f.qte,dodge)
            assertEquals(needsPerfect,f.lastPerfect)
            assertEquals(0,f.playerBlockId)
            assertEquals(0,f.school.awardId)
            if(needsPerfect){
                f.step(.01f,Controls(listOf(jab.copy(part=requireNotNull(f.opening)))))
            }else{
                f.step(.01f,Controls(listOf(jab)))
                assertEquals(0,f.school.awardId)
                f.step(.12f,Controls(listOf(jab.copy(left=false))))
            }
            assertEquals("level=$level",1,f.school.awardId)
        }
    }

    @Test fun realHeavyAndFlankInterruptsPayOnceAndNeverOnSimultaneousContact(){
        for(level in listOf(4,19)){
            val f=round(level,rings=level==19)
            f.warning()
            val hit=Strike(Punch.CROSS,requireNotNull(f.opening),f.answerHand ?: true,heavy=level==4 || f.answerHeavy)
            assertEquals(0,f.school.bonus(hit,false,true,hit.heavy,interrupt=false))
            f.step(.01f,Controls(listOf(hit)))
            assertEquals(1,f.school.awardId)
            assertEquals(0f,f.qte,0f)
        }
    }

    private fun thirdStance(rings:Boolean):Fight{
        val f=round(21,rings)
        // Finish the break sequences: repeatedly stunning the first body
        // without finishing its rush can kill it before a stance change.
        fun hit(strike:Strike,dt:Float=.10f)=f.step(dt,Controls(listOf(strike)))
        for(frame in 0..15000){
            if(f.foe==11)break
            when{
                f.follow!=Follow.NONE && !f.followReady -> f.step(.02f,idle)
                f.follow==Follow.RUSH -> hit(jab.copy(part=f.ring,ring=f.ringIndex))
                f.follow==Follow.SEQUENCE -> hit(jab.copy(type=requireNotNull(f.nextPunch),
                    left=requireNotNull(f.nextLeft)),.25f)
                f.follow==Follow.TARGET -> hit(jab.copy(type=Punch.CHARGE,part=f.ring,targetHit=true),.15f)
                f.flight>0f || f.transforming || f.stiff>0f -> f.step(.02f,idle)
                f.qte>0f -> f.step(.02f,if(rings)f.defendCurrentCue() else Controls(cover=true))
                else -> {
                    val target=if(f.blocks(Part.CHEST))Part.HEAD else Part.CHEST
                    hit(jab.copy(type=Punch.CHARGE,part=target))
                }
            }
        }
        assertEquals("phase=${f.phase} hp=${f.enemyHp} follow=${f.follow}",11,f.foe)
        assertFalse(f.domain)
        return f
    }

    @Test fun thirdStanceInTheFinaleRewardsAllThreeGuardsNeverJustTheLast(){
        val f=thirdStance(rings=false)
        val ai=Opponent(Random(63),f.level,allowHugs=false)
        fun volley(skip:Int):Int{
            var beat=ai.attack(11)
            for(i in 1..3){
                f.school.announce(beat)
                f.school.defended(beat,block=i!=skip,dodged=false,perfect=false)
                if(i<3)beat=ai.nextViolet(beat)
            }
            return f.school.hit(jab)
        }
        assertEquals(0,volley(2))
        assertEquals(24,volley(0))
        assertEquals(0,f.school.hit(jab))
    }

    @Test fun thirdStancePaysTheSameBonusOnDirectRedContactInRingMode(){
        val f=thirdStance(rings=true)
        assertTrue(f.school.card.tactic.contains("红圈"))
        assertEquals(24,f.school.card.extra)
        f.warning()
        assertEquals(ReadRing.HIT,f.readRing)
        val before=f.school.awardId
        val interrupts=f.interrupts
        f.step(.01f,Controls(listOf(jab.copy(part=requireNotNull(f.readPart)))))
        assertEquals(interrupts+1,f.interrupts)
        assertEquals(before+1,f.school.awardId)
    }
}
