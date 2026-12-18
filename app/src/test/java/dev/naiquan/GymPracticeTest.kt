package dev.naiquan

import org.junit.Assert.*
import org.junit.Test

/** Synthetic, time-sampled hand paths. Nothing here injects a Strike or sets Fight state. */
class GymPracticeTest {
    private class Replay(val skill:GymSkill,rings:Boolean=skill==GymSkill.READ){
        val habits=IntArray(16)
        val f=Fight(skill.debut,habits,seed=7,training=true,readRings=rings)
        val lesson=SkillPractice(skill,skill.optional)
        val motion=MotionDetector()
        val left=HandPoint(-.08f,-.27f,.30f)
        val right=HandPoint(.08f,-.27f,.30f)
        val trace=mutableListOf<Strike>()
        fun begin(){
            lesson.reset(f)
            motion.clear()
            if(skill==GymSkill.READ){
                // Three 1.4 s demonstrations. Step across the final boundary
                // rather than relying on the sum of 210 float increments.
                repeat(209){assertTrue(lesson.preview(f,.02f))}
                assertTrue(lesson.showing)
                assertTrue(lesson.preview(f,.021f))
            }else {
                var frames=0
                while(lesson.showing && frames++<300)assertTrue(lesson.preview(f,.02f))
            }
            assertFalse(lesson.showing)
            assertEquals(skill.kind,f.drill)
        }
        private fun point(part:Part,z:Float)=HandPoint(part.markerX,-.27f+part.markerY,z)
        private fun spot(t:Float):HandPoint{
            val a=point(f.targetFrom,.21f)
            val b=point(f.targetTo,.21f)
            return HandPoint(a.x+(b.x-a.x)*t,a.y+(b.y-a.y)*t,.21f)
        }
        // Motion supplies sampled headset poses to the detector alongside the gloves.
        fun frame(l:HandPoint?=left,r:HandPoint?=right,duck:Boolean=false,lean:Boolean=false){
            if(lesson.wait>0f)return
            val shield=f.guardPart?.let{1 shl it.ordinal}?:0
            val target=PunchTarget(-.27f,1f+f.distance,1f,f.ring,f.ringIndex,true,
                movingSpot=if(f.follow==Follow.TARGET)spot(f.targetT) else null,blockedMask=shield)
            val input=motion.step(.02f,l,r,target,f.phase,practice=f.follow,stun=f.stun>0f,
                finishOnly=f.follow!=Follow.NONE && !f.followReady,adapt=false,duck=duck,lean=lean,
                allowSingle=f.follow.eitherHand || f.phase==Phase.FINISH)
            trace.addAll(input.strikes)
            f.step(.02f,input)
            lesson.score(f,input,.02f)
        }
        fun strike(kind:Punch= Punch.CROSS,useLeft:Boolean=true,part:Part=Part.CHEST){
            val p=point(part,.20f)
            fun move(hand:HandPoint){if(useLeft)frame(hand,right) else frame(left,hand)}
            val sign=if(useLeft)-1f else 1f
            if(kind==Punch.HOOK || kind==Punch.UPPER){
                val dx=if(kind==Punch.HOOK)sign*.045f else 0f
                val dy=if(kind==Punch.UPPER)-.045f else 0f
                // Bring the hand to the outside of the arc before accelerating
                // inward. A single diagonal jump from rest looks like a jab.
                val home=if(useLeft)left else right
                for(i in 1..12){
                    val t=i/12f
                    move(HandPoint(home.x+(sign*.04f+dx*4-home.x)*t,-.27f+dy*4*t,.30f+.04f*t))
                }
                for(i in 0..5)move(HandPoint(sign*.04f+dx*(4-i),-.27f+dy*(4-i),.34f+.02f*i))
            }else{
                for(i in 0..6)move(p.copy(x=p.x+sign*.025f,z=.20f+.04f*i))
            }
            for(z in listOf(.36f,.29f,.23f))move(p.copy(z=z))
        }
        fun charge(moving:Boolean){
            val p=if(moving)spot(.76f) else point(Part.BELLY,.21f)
            // The other glove may be nearer the headset than a low target.
            // Keep it open so only the intended fist can claim the charge.
            val other=right.copy(closed=false,openPalm=true)
            repeat(34){frame(p,other)}
            assertEquals(1f,motion.leftCharge,.001f)
            assertEquals(0f,motion.rightCharge,.001f)
            for(i in 1..6)frame(p.copy(z=.21f+.04f*i),other)
        }
        fun awaitFollow(){
            var frames=0
            while(!f.followReady && frames++<80)frame()
            assertTrue(f.followReady)
            if(skill==GymSkill.RUSH){
                assertEquals(6,f.followGoal)
                assertEquals(4f,f.followLeft,.001f)
            }
        }
        fun finishRushGlow(){
            assertTrue(f.rushComplete)
            assertFalse(f.followReady)
            assertFalse(lesson.passed)
            assertEquals(6,f.rushLitSegments)
            var frames=0
            while(f.rushComplete && frames++<14)frame()
            assertTrue(f.followWon)
            assertEquals(Follow.NONE,f.follow)
            assertTrue(lesson.passed)
        }
        fun readBeat(step:Int){
            var frames=0
            while(f.readRing==null && !f.readFailed && frames++<150)frame()
            assertEquals(step,f.readCleared)
            val expected=if(step==0)ReadRing.HIT else ReadRing.EVADE
            assertEquals(expected,f.readRing)
            assertTrue(f.readCue().isNotBlank())
            assertEquals(f.readCue(),f.defenseCue())
            assertEquals(f.readCue(),f.opponentGuide())
            when(step){
                0 -> {
                    assertEquals(Part.BELLY,f.opening)
                    strike(part=Part.BELLY)
                    assertNotEquals(Punch.CHARGE,trace.single().type)
                }
                1 -> assertEquals(Dodge.DUCK,f.dodge)
                2 -> assertEquals(Dodge.LEAN,f.dodge)
            }
            frames=0
            while(f.readCleared==step && !f.readFailed && frames++<200){
                when{
                    f.qte>.20f || step==0 -> frame()
                    step==1 -> frame(duck=true)
                    else -> frame(lean=true)
                }
            }
            assertEquals("step=$step ${f.readMistake} $trace",step+1,f.readCleared)
            assertEquals(step==2,lesson.passed)
        }
        fun execute(){
            begin()
            if(f.follow!=Follow.NONE)awaitFollow()
            when(skill){
                GymSkill.HEAVY -> strike(part=Part.BELLY)
                GymSkill.GUARD -> {
                    strike(part=Part.HEAD)
                    assertTrue(f.hitBlocked);assertFalse(lesson.passed)
                    strike(useLeft=false,part=Part.BELLY)
                }
                GymSkill.RUSH -> {
                    repeat(f.followGoal){strike(useLeft=it%2==0,part=f.ring!!)}
                    finishRushGlow()
                }
                GymSkill.CHAIN -> repeat(2){strike(f.nextPunch!!,f.nextLeft!!)}
                GymSkill.TARGET -> charge(true)
                GymSkill.ARMOR -> strike(part=f.opening!!)
                GymSkill.SPRING -> {strike(part=Part.BELLY);strike(Punch.UPPER,false)}
                GymSkill.PRESS -> {strike(Punch.UPPER);strike(Punch.HOOK,false)}
                GymSkill.SHAKE -> {strike(Punch.HOOK);strike(Punch.HOOK,false);strike(Punch.HOOK)}
                GymSkill.ESCAPE -> {
                    repeat(6){frame()}
                    repeat(7){beat->
                        val rise=if(beat%2==0).075f else -.075f
                        repeat(6){i->
                            val y=rise*(i+1)/6f
                            frame(left.copy(y=-.27f+y),right.copy(y=-.27f-y))
                        }
                    }
                }
                GymSkill.BREACH -> {
                    repeat(230){
                        if(f.breach<=0f)frame(left.copy(x=-.15f,y=-.08f,z=.22f),right.copy(x=.15f,y=-.08f,z=.22f))
                    }
                    assertTrue(f.breach>0f)
                    charge(false)
                }
                GymSkill.FINISH -> charge(false)
                GymSkill.READ -> repeat(3){readBeat(it)}
            }
        }
    }

    @Test fun optionalSituationsStayOutOfTheCampaign(){
        val required=GymSkill.entries.filterNot{it.optional}.fold(0){bits,skill->bits or skill.mask}
        assertNull(GymSkill.first(21,required))
        assertEquals(0,GymSkill.pending(21,required))
        val optional=GymSkill.entries.filter{it.optional}
        assertEquals(listOf(GymSkill.ESCAPE,GymSkill.BREACH,GymSkill.FINISH,GymSkill.READ),optional)
        assertEquals(1 shl 15,GymSkill.READ.mask)
        for(skill in optional){
            val sim=Replay(skill)
            sim.execute()
            assertTrue("$skill  ${sim.f.hint}",sim.lesson.passed)
            assertEquals(0,sim.f.stars)
            assertTrue(sim.habits.all{it==0})
        }
    }

    @Test fun readPausesWithTrackingAndRetriesAtTheFirstRing(){
        val sim=Replay(GymSkill.READ)
        sim.begin()
        val first=sim.f.qte
        assertTrue(first>0f)
        repeat(420){sim.frame(null)}
        assertEquals(first,sim.f.qte,0f)
        assertEquals(0f,sim.lesson.time,0f)
        assertEquals(0,sim.lesson.failures)
        sim.readBeat(0)
        // Standing still through the duck cue should restart the exercise.
        repeat(300){sim.frame()}
        assertTrue(sim.f.readFailed)
        assertEquals(1,sim.f.readCleared)
        assertFalse(sim.lesson.passed)
        assertEquals(1,sim.lesson.failures)
        assertTrue(sim.lesson.feedback.isNotBlank())
        assertEquals(sim.f.readMistake,sim.lesson.feedback)
        sim.begin()
        assertEquals(0,sim.f.readCleared)
        assertFalse(sim.f.readFailed)
        assertEquals(ReadRing.HIT,sim.f.readRing)
        assertTrue(sim.lesson.feedback.isEmpty())
    }

    @Test fun sidewaysMotionCannotClearTheDownwardYellowRing(){
        val sim=Replay(GymSkill.READ)
        sim.begin()
        sim.readBeat(0)
        repeat(200){sim.frame(lean=true)}
        assertTrue(sim.f.readFailed)
        assertEquals(1,sim.f.readCleared)
        assertEquals(1,sim.lesson.failures)
        assertFalse(sim.lesson.passed)
    }

    @Test fun readPreviewMatchesEachLiveActionAndHasNoExtraBeat(){
        val sim=Replay(GymSkill.READ)
        sim.lesson.reset(sim.f)
        assertEquals(4.2f,sim.lesson.demoLeft,.001f)
        val moves=listOf(Dodge.NONE,Dodge.DUCK,Dodge.LEAN)
        assertEquals(moves,readLessonMoves.map{it.dodge})
        val hints=listOf("直接打","屈膝","侧移")
        for((index,dodge) in moves.withIndex()){
            sim.lesson.preview(sim.f,if(index==0).7f else 1.4f)
            assertEquals(dodge,readDemoDodge(sim.lesson.progress))
            assertTrue(sim.lesson.demoHint.contains(hints[index]))
        }
        sim.lesson.preview(sim.f,.71f)
        assertFalse(sim.lesson.showing)
        assertEquals(ReadRing.HIT,sim.f.readRing)
    }

    @Test fun breachInRingModeStartsWithADirectChestHitThenOpensTheHeavyWindow(){
        val sim=Replay(GymSkill.BREACH,rings=true)
        sim.lesson.reset(sim.f)
        assertTrue(sim.lesson.demoHint.contains("胸口红圈"))
        sim.begin()
        var frames=0
        while(sim.f.readRing==null && frames++<100)sim.frame()
        assertEquals(ReadRing.HIT,sim.f.readRing)
        assertEquals(Part.CHEST,sim.f.readPart)
        assertEquals(sim.f.readCue(),sim.lesson.liveHint(sim.f))
        sim.strike(part=Part.CHEST,useLeft=false)
        assertNotEquals(Punch.CHARGE,sim.trace.single().type)
        assertEquals(6,sim.f.domainEnergy)
        assertTrue(sim.f.breach>0f)
        assertTrue(sim.lesson.liveHint(sim.f).orEmpty().contains("重拳"))
        sim.charge(false)
        assertTrue(sim.lesson.passed)
    }

    @Test fun allNineCoreDrillsPassWithRecognizedMotionAndKeepTheRealProfileClean(){
        val failed=mutableListOf<String>()
        for(skill in GymSkill.entries.filterNot{it.optional}){
            val sim=Replay(skill)
            sim.execute()
            if(!sim.lesson.passed)failed.add("$skill  ${sim.f.hint} ${sim.trace}")
            assertEquals(0,sim.f.stars)
            assertEquals(sim.f.bout.duration,sim.f.time,0f)
            assertTrue(sim.habits.all{it==0})
        }
        assertEquals(9,GymSkill.entries.count{!it.optional})
        assertTrue(failed.joinToString("\n"),failed.isEmpty())
    }

    @Test fun realTimedGuardCanClearArmourExerciseAndEarlyGuardFails(){
        for(late in listOf(false,true)){
            val sim=Replay(GymSkill.ARMOR)
            sim.begin()
            repeat(90){
                if(late && sim.f.qte>.19f)sim.frame()
                else sim.frame(sim.left.copy(x=-.15f,y=-.08f,z=.24f))
            }
            assertEquals(late,sim.lesson.passed)
            assertEquals(if(late)0 else 1,sim.lesson.failures)
        }
    }

    @Test fun ordinaryFastStraightsStayPlayableWithoutCreatingASpecialCombo(){
        for(alternate in listOf(false,true)){
            val sim=Replay(GymSkill.PRESS)
            sim.begin()
            repeat(3){sim.strike(useLeft=!alternate || it%2==0)}
            assertEquals(3,sim.trace.size)
            assertTrue(sim.trace.all{it.part!=null && it.motionType.isStraight && it.type!=Punch.CHARGE})
            assertTrue(sim.f.combo.isEmpty())
            assertFalse(sim.lesson.passed)
        }
    }

    @Test fun rushDemoShowsTheGoldWarningAndTwoFullTwoSecondTargets(){
        val sim=Replay(GymSkill.RUSH)
        val lesson=sim.lesson
        lesson.reset(sim.f)
        assertEquals(5.5f,lesson.demoLeft,.001f)
        fun preview(dt:Float,beat:Int){
            assertTrue(lesson.preview(sim.f,dt))
            assertTrue(lesson.showing)
            assertEquals(beat,rushDemoBeat(lesson.progress))
            assertEquals(Follow.NONE,sim.f.follow)
        }
        preview(1.49f,0)
        preview(.02f,1)
        preview(1.98f,1)
        preview(.02f,2)
        preview(1.98f,2)
        assertTrue(lesson.preview(sim.f,.02f))
        assertFalse(lesson.showing)
        assertEquals(Follow.RUSH,sim.f.follow)
        assertFalse(sim.f.followReady)
        assertEquals(4f,sim.f.followLeft,.001f)
    }

    @Test fun losingTrackingDoesNotUseARushAttemptAndTimeoutCanStillBeSkipped(){
        val sim=Replay(GymSkill.RUSH)
        repeat(3){attempt->
            sim.begin()
            repeat(90){sim.frame(null,null)}
            assertEquals(0f,sim.lesson.time,0f)
            assertEquals(attempt,sim.lesson.failures)
            sim.awaitFollow()
            repeat(199){sim.frame()}
            assertTrue(sim.f.followReady)
            assertEquals(.02f,sim.f.followLeft,.001f)
            assertEquals(attempt,sim.lesson.failures)
            sim.frame()
            assertFalse(sim.lesson.passed)
            assertEquals(attempt+1,sim.lesson.failures)
            assertEquals(attempt==2,sim.lesson.canSkip)
        }
    }

    @Test fun rushIgnoresEarlyMotionThenScoresSixSameHandHitsAcrossBothTargets(){
        val sim=Replay(GymSkill.RUSH)
        sim.begin()
        sim.strike(part=Part.BELLY)
        repeat(64){sim.frame()}
        assertFalse(sim.f.followReady)
        assertNull(sim.f.ring)
        assertEquals(-1,sim.f.ringIndex)
        assertEquals(0,sim.f.followHits)
        assertTrue(sim.trace.isEmpty())
        sim.frame()
        assertTrue(sim.f.followReady)
        assertEquals(Part.BELLY,sim.f.ring)
        assertEquals(4f,sim.f.followLeft,.001f)
        repeat(6){beat->
            if(beat==3){
                // Three ten-frame strokes and seventy idle frames fill the first 2 s.
                repeat(70){sim.frame()}
                assertEquals(1,sim.f.ringIndex)
                assertEquals(3,sim.f.rushLitSegments)
                assertEquals(Part.CHEST,sim.f.ring)
            }
            sim.strike(useLeft=true,part=requireNotNull(sim.f.ring))
            assertEquals(beat+1,sim.f.followHits)
            assertEquals(beat+1,sim.f.rushLitSegments)
            assertFalse(sim.lesson.passed)
        }
        assertEquals(listOf(0,0,0,1,1,1),sim.trace.map{it.ring})
        sim.finishRushGlow()
    }

    @Test fun uppercutNeedsAHookToFinishThePressDrill(){
        val sim=Replay(GymSkill.PRESS)
        sim.begin()
        sim.strike(Punch.UPPER)
        assertFalse(sim.lesson.passed)
        sim.strike(Punch.CROSS,false)
        assertFalse(sim.lesson.passed)
        sim.execute()
        assertTrue(sim.lesson.passed)
        assertEquals(Punch.HOOK,sim.trace.last().motionType)
    }

    @Test fun thirteenDrillsPreserveExistingProgressAndIgnoreRetiredBits(){
        assertEquals(13,GymSkill.entries.size)
        assertEquals((0..8).toList()+(12..15).toList(),GymSkill.entries.map{it.id}.sorted())
        val retired=(1 shl 9) or (1 shl 10) or (1 shl 11)
        assertTrue(GymSkill.entries.all{it.mask and retired==0})
        assertEquals(GymSkill.pending(21,0),GymSkill.pending(21,retired))
        assertEquals(GymSkill.first(21,0),GymSkill.first(21,retired))
    }
}
