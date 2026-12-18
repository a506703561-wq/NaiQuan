package dev.naiquan

import org.junit.Assert.*
import org.junit.Test

/** Pure JVM checks. No SoundPool, headset or real-time clock. */
class CombatAudioCuesTest {
    @Test fun sixAcceptedChangesClimbOneOctaveWithASingleFinish() {
        val scale=ShakeScale()
        val notes=(1..6).map{requireNotNull(scale.take(it,true))}
        assertTrue(notes.zipWithNext().all{(a,b)->a.rate<b.rate})
        assertEquals(2f,notes.last().rate/notes.first().rate,.0001f)
        assertTrue(notes.all{it.rate in .5f..2f && it.volume(true)>0f && it.volume(true)<it.volume(false)})
        assertEquals(1,notes.count{it.sound==ShakeNote.DONE.sound})
        assertEquals(ShakeNote.DONE,notes.last())
        assertNull(scale.take(7,true))
    }

    @Test fun mutedCountsNeverCatchUpAndResetItselfIsSilent() {
        val scale=ShakeScale()
        assertNull(scale.take(0,true))
        assertEquals(ShakeNote.FIRST,scale.take(1,true))
        assertNull(scale.take(1,true))
        assertNull(scale.take(2,false))
        assertNull(scale.take(2,true))
        assertEquals(ShakeNote.THIRD,scale.take(3,true))
        scale.reset(3)
        assertNull(scale.take(3,true))
        assertEquals(ShakeNote.FOURTH,scale.take(4,true))
        scale.reset()
        assertNull(scale.take(0,true))
        assertEquals(ShakeNote.FIRST,scale.take(1,true))
    }

    @Test fun demonstrationRetryLostHandsAndResumeDoNotProduceCounts() {
        val f=Fight(1,seed=77,training=true)
        val practice=SkillPractice(GymSkill.ESCAPE,manual=true)
        val counts=mutableListOf<Int>()
        f.onShakeCount={counts.add(it)}
        practice.reset(f)
        practice.preview(f,practice.demoLeft+.01f)
        assertTrue(counts.isEmpty())
        f.step(.03f,Controls(shake=1))
        f.step(.03f,Controls(shake=1))
        f.step(.03f,Controls(shake=2))
        f.step(.03f,Controls(shake=-1,tracked=false))
        f.step(.03f,Controls())
        f.resumeInput()
        f.step(.6f,Controls(shake=-1))
        assertEquals(listOf(1),counts)
        f.step(.03f,Controls(shake=-1))
        assertEquals(listOf(1,2),counts)
        practice.reset(f)
        practice.preview(f,practice.demoLeft+.01f)
        assertEquals(listOf(1,2),counts)
        repeat(6){f.step(.04f,Controls(shake=if(it%2==0)-1 else 1))}
        assertEquals(listOf(1,2,1,2,3,4,5,6),counts)
        assertEquals(0f,f.stun,0f)
    }

    @Test fun aTimeoutAfterFiveChangesDoesNotCompleteTheScale() {
        val f=Fight(1,seed=77,training=true)
        val counts=mutableListOf<Int>()
        f.onShakeCount={counts.add(it)}
        f.drill("ESCAPE")
        repeat(5){f.step(.05f,Controls(shake=if(it%2==0)1 else -1))}
        repeat(90){f.step(.05f,Controls())}
        assertEquals(0f,f.stun,0f)
        assertEquals(listOf(1,2,3,4,5),counts)
    }

    @Test fun liveStunCountsTheSameSixAndNeverAddsAnExitNote() {
        val fight=Fight(13,seed=77)
        val notes=mutableListOf<ShakeNote>()
        val scale=ShakeScale()
        fight.onShakeCount={count->
            assertEquals(fight.shakes,count)
            notes.add(requireNotNull(scale.take(count,true)))
        }
        fight.step(fight.bout.intro,Controls())
        var elapsed=0
        while(fight.stun<=0f && elapsed++<1000)fight.step(.01f,Controls())
        assertTrue(fight.stun>0f)
        assertTrue(notes.isEmpty())
        repeat(7){index->
            val pose=Controls(shake=if(index%2==0)1 else -1)
            repeat(2){fight.step(.035f,pose)}
        }
        assertEquals(ShakeNote.entries.toList(),notes)
        assertEquals(0f,fight.stun,0f)
    }

    @Test fun rescueCannotFallBackToTheTwoFistCommand() {
        for(guard in Guard.entries)assertNull(guard.classicCall(rescue=true))
        assertNull(Guard.EITHER.classicCall(false))
        assertNull(Guard.NONE.classicCall(false))
        assertEquals("8",Guard.LEFT.classicCall(false))
        assertEquals("9",Guard.RIGHT.classicCall(false))
        assertNull(Guard.BOTH.classicCall(false))
        assertEquals("10",Guard.FRONT.classicCall(false))
    }

    @Test fun rikaUsesTheDefendersSideOnlyInClassicMode() {
        assertEquals("battle_rika_left",Guard.LEFT.rikaCall(null,Dodge.LEAN))
        assertEquals("battle_rika_right",Guard.RIGHT.rikaCall(null,Dodge.LEAN))
        assertNull(Guard.BOTH.rikaCall(null,Dodge.LEAN))
        for(guard in Guard.entries){
            assertNull(guard.classicCall(rescue=false,rikaAssist=true))
            assertEquals("battle_rika_lean",guard.rikaCall(ReadRing.EVADE,Dodge.LEAN))
            assertNull(guard.rikaCall(ReadRing.EVADE,Dodge.DUCK))
            assertNull(guard.rikaCall(ReadRing.HIT,Dodge.LEAN))
        }
    }

    @Test fun redCallsOnlyNameTheTargetAndYellowCallsOnlyNameTheDodge() {
        for(part in Part.entries){
            val zone=part.name.lowercase()
            assertEquals("battle_hit_$zone",ReadRing.HIT.spokenCall(part,Dodge.DUCK))
            assertEquals("battle_duck",ReadRing.EVADE.spokenCall(part,Dodge.DUCK))
            assertEquals("battle_lean",ReadRing.EVADE.spokenCall(part,Dodge.LEAN))
        }
        assertNull(ReadRing.HIT.spokenCall(null,Dodge.NONE))
        assertNull(ReadRing.EVADE.spokenCall(null,Dodge.NONE))
        val f=Fight(5,training=true,readRings=true)
        f.drill("READ")
        assertEquals(ReadRing.HIT,f.readRing)
        assertFalse(f.chargeCueAllowed)
        assertEquals("battle_hit_belly",f.readRing?.spokenCall(f.readPart,f.dodge))
    }

    @Test fun demoCallsFitTheActiveIllustratedBeatIncludingTheThreeRingLesson() {
        val expected=mapOf(
            GymSkill.SPRING to listOf("battle_move_l_straight","battle_move_r_upper"),
            GymSkill.PRESS to listOf("battle_move_l_upper","battle_move_r_hook"),
            GymSkill.SHAKE to listOf("battle_move_l_hook","battle_move_r_hook","battle_move_l_hook"),
            GymSkill.BREACH to listOf("battle_hit_chest","battle_return","battle_breach"),
            GymSkill.READ to listOf("coach_demo_hit","coach_demo_duck","coach_demo_side")
        )
        for((skill,lines) in expected){
            val f=Fight(5,training=true,readRings=true)
            val p=SkillPractice(skill,manual=true)
            p.reset(f)
            val total=p.demoLeft
            val starts=listOf(0f,.341f,.671f)
            for((i,line) in lines.withIndex()){
                if(i>0)p.preview(f,total*starts[i]-p.time)
                assertEquals(i,p.demoVoiceBeat)
                assertEquals(line,p.demoPrompt())
                assertTrue(line,promptClips.getValue(line).ms<=p.demoVoiceLeft*1240f)
            }
        }
    }

    @Test fun bothLeadsAndOffRoutePunchesKeepTheSelectedArrowAndSpokenHandTogether() {
        for(left in listOf(true,false)){
            val next=if(left)"r" else "l"
            val cases=listOf(
                Triple(GymSkill.SPRING,Punch.JAB,"battle_move_${next}_upper"),
                Triple(GymSkill.PRESS,Punch.UPPER,"battle_move_${next}_hook"),
                Triple(GymSkill.SHAKE,Punch.HOOK,"battle_move_${next}_hook")
            )
            for((skill,lead,call) in cases){
                val f=Fight(5,training=true,seed=7)
                val p=SkillPractice(skill,manual=true)
                p.reset(f)
                p.preview(f,p.demoLeft+.01f)
                val opener=f.moveLine()
                fun strike(kind:Punch,side:Boolean){
                    val input=Controls(listOf(Strike(kind,Part.BELLY,side)))
                    f.step(.08f,input)
                    p.score(f,input,.08f)
                }
                strike(lead,left)
                assertEquals(1,f.comboStep)
                assertEquals(!left,f.nextLeft)
                assertEquals(call,f.moveLine())
                if(skill==GymSkill.SHAKE){
                    strike(lead,!left)
                    assertEquals(2,f.comboStep)
                    assertEquals(if(left)"battle_move_l_hook" else "battle_move_r_hook",f.moveLine())
                }
                // Reset and deliberately open another route. Its live prefix
                // must never replace the selected drill's on-screen first beat.
                p.reset(f)
                p.preview(f,p.demoLeft+.01f)
                strike(if(skill==GymSkill.SPRING)Punch.UPPER else Punch.CROSS,true)
                assertEquals(0,f.comboStep)
                assertEquals(opener,f.moveLine())
                assertEquals(true,f.nextLeft)
            }
        }
    }

    @Test fun randomFollowSpeechSwitchesImmediatelyAfterAnAcceptedHandOnly() {
        val heard=mutableSetOf<String>()
        repeat(32){seed->
            val f=Fight(5,seed=seed,training=true)
            f.drill("SEQUENCE")
            f.step(.35f,Controls())
            repeat(2){
                val hand=requireNotNull(f.nextLeft)
                val punch=requireNotNull(f.nextPunch)
                val direction=if(hand)"l" else "r"
                val kind=when(punch){
                    Punch.CROSS -> "straight"
                    Punch.HOOK -> "hook"
                    Punch.UPPER -> "upper"
                    else -> error("Unexpected sequence move $punch")
                }
                val key="battle_move_${direction}_$kind"
                heard+=key
                assertEquals(key,f.moveLine())
                f.step(.02f,Controls(listOf(Strike(punch,Part.CHEST,!hand))))
                assertEquals(key,f.moveLine())
                f.step(.02f,Controls(listOf(Strike(punch,Part.CHEST,hand))))
                assertNotEquals(key,f.moveLine())
            }
        }
        assertEquals(6,heard.size)
    }

    @Test fun trialCorrectionsRetainTheCurrentHandAndHeavyStage(){
        assertEquals("menu_trial_left",trialPunchCall(true,false))
        assertEquals("menu_trial_right",trialPunchCall(false,false))
        assertEquals("menu_heavy_left",trialPunchCall(true,true))
        assertEquals("menu_heavy_right",trialPunchCall(false,true))
    }

    @Test fun chargeCallsMatchTheHudWhenBothGlovesLightTogether(){
        assertNull(chargedHandCall(.95f,.98f))
        assertEquals("battle_full_l",chargedHandCall(1f,.999f))
        assertEquals("battle_full_r",chargedHandCall(.999f,1f))
        assertEquals("battle_full_r",chargedHandCall(1f,1f))
    }
}
