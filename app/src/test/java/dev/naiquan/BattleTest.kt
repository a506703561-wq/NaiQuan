package dev.naiquan

import org.junit.Assert.*
import org.junit.Test

/** Frame-driven tests using the public input contract, independent of headset and Android. */
class BattleTest {
    private val still=Controls()
    private val cover=Controls(cover=true)
    private val lost=Controls(tracked=false)
    private val left=Controls(leftGuard=true)
    private val duck=Controls(duck=true)
    private val both=Controls(leftGuard=true,rightGuard=true)
    private fun punch(part:Part?,type:Punch=Punch.JAB,left:Boolean=true,heavy:Boolean=false,ring:Int=-1) =
        Controls(strikes=listOf(Strike(type,part,left,heavy,ring)))
    private fun bout(index:Int=1, training:Boolean=false):Fight =
        Fight(index,seed=77,training=training).also { it.step(it.bout.intro,still) }
    private fun Fight.until(c:Controls=still,max:Int=1000,condition:Fight.()->Boolean) {
        repeat(max){
            if(condition())return
            step(.01f,c)
        }
        assertTrue("level=$level, phase=$phase, hint=$hint, hp=$hp,$enemyHp, time=$time, qte=$qte",condition())
    }
    private fun Fight.palm(c:Controls=cover, late:Boolean=true){
        until{qte>0f}
        if(late)until{qte<=.19f}
        until(c){qte==0f}
    }
    private fun Fight.hit(p:Part?,type:Punch=Punch.JAB,heavy:Boolean=false) = step(.01f,punch(p,type,heavy=heavy))
    private fun Fight.pursue(frame:Int):Controls {
        if(!followReady || frame%14!=0)return still
        return when(follow){
            Follow.RUSH -> punch(ring,Punch.JAB,frame%28==0,ring=ringIndex)
            Follow.SEQUENCE -> punch(Part.CHEST,nextPunch!!,nextLeft!!)
            Follow.TARGET -> if(followLeft<=2.35f)
                Controls(listOf(Strike(Punch.CHARGE,ring,true,targetHit=true))) else still
            Follow.NONE -> still
        }
    }
    private fun Fight.koBoss(){
        repeat(20000){frame->
            if(phase!=Phase.FIGHT)return
            val c=when{
                follow!=Follow.NONE -> pursue(frame)
                breach>0 || !domain && frame%24==0 && flight==0f && qte==0f -> punch(weak ?: opening ?: bout.base,Punch.CHARGE)
                qte>0f && qte<.2f -> cover
                else -> still
            }
            step(.01f,c)
        }
        fail("Unable to finish level $level")
    }

    @Test fun campaignMatchesRosterAndIntro(){
        val stages=Campaign.mainIds.map{Campaign[it]}
        assertEquals(listOf(1,2,5,3,4,9,8,12,7,6,10,11),stages.map{it.form})
        assertTrue(stages.take(9).all{it.elite && it.armor>0})
        assertEquals(24,Campaign.levels.flatMap{listOf(it.a,it.b)}.count{it.stat!=Stat.NONE})
        Campaign.levels.forEachIndexed { index,b ->
            val f=Fight(index)
            f.step(b.intro-.1f,punch(Part.HEAD))
            assertEquals(Phase.INTRO,f.phase);assertEquals(0,f.score)
            f.step(.11f,still)
            assertEquals(Phase.FIGHT,f.phase)
            assertEquals(b.duration,f.time,0f)
        }
    }
    @Test fun awakeningConsumesOnlyTheHiddenInitialEntrance(){
        val ordinary=Fight(21,seed=77)
        ordinary.acceptAwakening()
        assertEquals(Phase.INTRO,ordinary.phase)
        val hidden=Fight(22,seed=77)
        hidden.acceptAwakening()
        assertEquals(Phase.FIGHT,hidden.phase)
        assertEquals(Cue.BELL,hidden.cue)
        assertEquals(0f,hidden.phaseTime,0f)
        assertEquals(hidden.bout.duration,hidden.time,0f)
        val regular=bout(22)
        repeat(20){regular.step(.02f,still);hidden.step(.02f,still)}
        hidden.acceptAwakening()
        assertEquals(regular.phaseTime,hidden.phaseTime,0f)
        assertEquals(regular.distance,hidden.distance,0f)
        assertEquals(regular.time,hidden.time,0f)
        assertTrue(hidden.distance>0f)
    }
    @Test fun tutorialHasRetrySkipAndSuccess(){
        val f=bout(0)
        repeat(3){f.hit(null)}
        assertTrue(f.canSkip)
        f.retryLesson();assertFalse(f.canSkip)
        f.hit(Part.BELLY)
        repeat(3){f.hit(Part.BELLY)}
        assertTrue(f.canSkip)
        f.skipLesson()
        f.palm(left)
        f.palm(duck)
        f.palm(Controls(lean=true))
        f.hit(Part.HEAD)
        f.hit(Part.BELLY,heavy=true)
        assertTrue(f.won);assertEquals(0,f.stars)
    }
    @Test fun normalWeakDoesNotCritAndHeavyLaunches(){
        val f=bout()
        f.hit(Part.BELLY)
        assertEquals(15,f.score);assertEquals(0,f.crits)
        f.hit(Part.BELLY,heavy=true)
        assertEquals(55,f.score);assertEquals(1,f.crits);assertTrue(f.flight>0)
        assertEquals(15,f.energy);assertEquals(3,f.hitPower)
    }
    @Test fun chainRescueOnceAndOnlyOnce(){
        val ch=Chain()
        fun hit(kind:Punch,part:Part?,left:Boolean=true)=ch.strike(Strike(kind,part,left))
        hit(Punch.JAB,Part.BELLY)
        hit(Punch.UPPER,null)
        assertEquals(Punch.UPPER,ch.next)
        assertEquals("肚皮弹簧",hit(Punch.UPPER,Part.HEAD))
        assertTrue(ch.bonus)
        // The uppercut is also a new opener for the spin. Isolate the
        // alternating hook attempt from that newly available continuation.
        ch.reset()
        hit(Punch.HOOK,null)
        hit(Punch.HOOK,Part.BELLY,false)
        hit(Punch.HOOK,null)
        assertNull(ch.next)
    }
    @Test fun fastStraightsStillLandWithoutAwardingAComboEvenWithAChargedFinish(){
        for(alternate in listOf(false,true)){
            val f=bout()
            val hp=f.enemyHp
            repeat(3){i->
                val hand=!alternate || i%2==0
                val type=if(i==2)Punch.RAPID else if(hand)Punch.JAB else Punch.CROSS
                f.step(.12f,punch(Part.CHEST,type,hand))
                assertEquals(i+1,f.hits)
                assertEquals((i+1)*10,f.score)
                assertTrue(f.combo.isEmpty())
                assertEquals(0,f.energy)
            }
            assertEquals(hp-18f*.70f,f.enemyHp,.001f)
            f.step(.60f,still)
            f.step(.02f,Controls(listOf(Strike(Punch.CHARGE,Part.CHEST,false,trajectory=Punch.CROSS))))
            assertEquals(4,f.hits)
            assertEquals(40,f.score)
            assertEquals(hp-36f*.70f,f.enemyHp,.001f)
            assertTrue(f.combo.isEmpty())
            assertEquals(0,f.energy)
        }
    }
    @Test fun perfectGuardStartsCounterAndAllowsRepeatedCrit(){
        val f=bout()
        f.palm()
        assertEquals(100f,f.hp,0f)
        assertEquals(15,f.score)
        assertEquals(0,f.enemyScore)
        assertEquals(1.2f,f.counter,.001f)
        assertEquals(20,f.energy)
        val focus=f.opening!!
        f.hit(focus);f.hit(focus)
        assertEquals(focus,f.opening)
        assertEquals(2,f.crits);assertEquals(0,f.launches)
        assertEquals(65,f.score)
        assertEquals(50,f.energy)
    }
    @Test fun hugUsesLaterHandForTiming(){
        val f=bout(13)
        f.until {qte>0f}
        assertEquals(Guard.BOTH,f.guard)
        assertEquals(Part.BELLY,f.opening)
        f.until(left){qte<=.18f}
        f.until(both){qte==0f}
        assertTrue(f.lastPerfect)
        assertEquals(15,f.score)
        assertEquals(100f,f.hp,0f)
        assertTrue(f.stamina>94f)
    }
    @Test fun hugOneHandAndLeanAreNotEnough(){
        val f=bout(13)
        f.palm(Controls(leftGuard=true,lean=true))
        assertEquals(100f-17f*1.08f*.70f,f.hp,.001f)
        assertEquals(0,f.score)
        assertTrue(f.taunting)
        repeat(5){f.step(.05f,Controls(shake=1))}
        assertEquals(1,f.shakes)
        repeat(5){f.step(.05f,Controls(shake=if(it%2==0)-1 else 1))}
        assertEquals(0f,f.stun,0f)
        assertTrue(f.taunting)
        f.hit(if(f.opening==Part.BELLY)Part.HEAD else Part.BELLY)
        assertTrue(f.taunting);assertEquals(3,f.score)
        f.hit(f.opening!!)
        assertFalse(f.taunting);assertEquals(28,f.score)
    }
    @Test fun hugPerfectDodgeAwardsGoalEvenOnLoss(){
        val f=bout(17)
        f.palm(duck);f.palm(duck)
        assertEquals(1.5f,f.counter,.001f)
        assertEquals(40,f.score);assertEquals(4,f.stars)
        f.until(max=20000){phase==Phase.RESULT}
        assertFalse(f.won);assertEquals(4,f.stars)
        assertEquals(0,bout(17).stars)
    }
    @Test fun armorPiercingAndArmoredHug(){
        val f=bout(17)
        f.until{qte>0}
        assertTrue(f.opening==Part.LEFT || f.opening==Part.RIGHT)
        assertNull(f.weak)
        f.hit(Part.BELLY,Punch.CHARGE)
        assertEquals(1,f.armor)
        assertTrue(f.qte>0)
        f.hit(Part.BELLY,heavy=true)
        assertEquals(0,f.armor)
        assertEquals(Part.BELLY,f.weak)
        assertEquals(1,f.launches)
        assertEquals(2,f.stars)
        assertEquals(0f,f.qte,0f)
        val g=bout(17)
        g.hit(Part.BELLY,Punch.CHARGE)
        g.hit(Part.BELLY)
        assertEquals(0,g.armor)
        assertEquals(0,g.crits)
        assertEquals(20,g.score)
    }
    @Test fun powerHugEarlyGuardAndHalfPoint(){
        val f=bout(17)
        f.palm(cover,false)
        assertFalse(f.lastPerfect)
        assertEquals(5,f.enemyScore)
        assertEquals(100f-17f*1.08f*.30f*.70f,f.hp,.001f)
        // The second encounter holds its arms open for a variable beat.
        // Cover costs 20 per game second at half speed, plus 20 on contact.
        assertTrue(listOf(.06f,.21f,.38f).any { kotlin.math.abs(f.window-f.bout.window-it)<.001f })
        assertEquals(100f-20f-10f*f.window,f.stamina,.15f)
        assertEquals(0,f.parries)
    }
    @Test fun trackedLossDoesNotProgressFight(){
        val f=bout(21)
        f.until{qte>0f}
        val q=f.qte;val clock=f.time
        f.step(2f,lost)
        assertTrue(f.paused)
        assertEquals(q,f.qte,0f)
        assertEquals(clock,f.time,0f)
        f.step(.3f,still)
        assertEquals(q-.3f,f.qte,.0001f)
        assertEquals(clock-.15f,f.time,.0001f)
    }
    @Test fun guardBreakAndRecovery(){
        val f=bout(1,true)
        f.until(cover){stiff>0f}
        val t=f.stiff
        f.hit(Part.HEAD)
        assertEquals(0,f.hits)
        f.step(.68f,still)
        assertEquals(t-.69f,f.stiff,.01f)
        f.until{stiff==0f}
        assertTrue(f.stamina>=30f)
    }
    @Test fun zeroHealthAllowsOneRescue(){
        // At reduced damage a passive player can outlast the opening bout.
        // Use the long hug round to reach both actual knockdowns.
        val f=bout(13)
        f.until(max=15000){rescue}
        assertEquals(0f,f.hp,0f)
        f.palm()
        assertEquals(35f,f.hp,0f)
        assertTrue(f.stamina>=50f)
        f.until(max=15000){phase==Phase.RESULT}
        assertFalse(f.won);assertFalse(f.rescue)
        assertEquals(0f,f.hp,0f)
    }
    @Test fun threeRingsAndLateHitCountOnlyForScore(){
        val f=bout()
        f.knockOutWithFirstLevelHeavyCrit()
        assertEquals(Phase.BARRAGE,f.phase)
        assertEquals(3,f.finisherRingCount)
        assertEquals(4.5f,f.barrageDuration,0f)
        assertEquals(4.5f,f.barrageLeft,.001f)
        val clock=f.time;val stars=f.stars;val hits=f.hits;val score=f.score
        f.step(.75f,punch(Part.BELLY,ring=0))
        assertEquals(.5f,f.ringTimeFraction,.001f)
        f.step(.74f,punch(Part.CHEST,ring=0))
        assertEquals(0,f.ringIndex)
        assertEquals(1,f.barrageHits)
        // The glove was already on its way when the first 1.5 s target changed.
        f.step(.02f,punch(Part.BELLY,ring=0))
        assertEquals(1,f.ringIndex)
        assertEquals(Part.CHEST,f.ring)
        f.step(.16f,punch(Part.CHEST,ring=1))
        assertEquals(3,f.barrageHits)
        f.step(f.barrageLeft-.02f,still)
        assertEquals(2,f.ringIndex)
        val end=f.ring!!
        f.step(.04f,Controls(pending=true))
        assertEquals(Phase.BARRAGE,f.phase)
        assertNull(f.ring)
        f.step(.12f,punch(end,ring=2))
        assertEquals(Phase.FINISH,f.phase)
        assertEquals(4,f.barrageHits)
        assertTrue(f.allRings)
        assertEquals(clock,f.time,0f);assertEquals(hits,f.hits)
        assertEquals(stars,f.stars);assertEquals(score+40,f.score)
        f.step(4.9f,lost)
        assertFalse(f.allowAuto)
        f.step(.2f,lost)
        assertTrue(f.allowAuto);assertEquals(0f,f.phaseTime,0f)
        f.finishNow()
        assertEquals(Phase.IMPACT,f.phase)
        f.step(2.2f,still);assertEquals(Phase.VICTORY,f.phase)
        f.step(3.1f,still);assertEquals(Phase.RESULT,f.phase)
    }

    @Test fun fiveBossTargetsEachLastOneAndAHalfSecondsEvenWhenTheHandsDropOut(){
        val f=bout(19)
        f.koBoss()
        assertEquals(Phase.BARRAGE,f.phase)
        assertEquals(5,f.finisherRingCount)
        assertEquals(7.5f,f.barrageDuration,0f)
        val before=f.barrageHits
        val points=f.score
        repeat(5){index->
            assertEquals(index,f.ringIndex)
            assertEquals(f.finisherRing(index),f.ring)
            assertEquals(7.5f-1.5f*index,f.barrageLeft,.001f)
            assertEquals(1f,f.ringTimeFraction,.001f)
            f.step(.75f,lost)
            assertEquals(index,f.ringIndex)
            assertEquals(.5f,f.ringTimeFraction,.001f)
            assertEquals(before+index,f.barrageHits)
            f.step(.25f,punch(f.ring,ring=index))
            assertEquals(before+index+1,f.barrageHits)
            f.step(.50f,still)
        }
        assertEquals(Phase.FINISH,f.phase)
        assertTrue(f.allRings)
        assertEquals(points+50,f.score)
    }
    @Test fun noBarrageWithoutHeavyCritOrFullGauge(){
        val f=bout()
        repeat(8){f.hit(Part.HEAD)}
        f.palm(cover,false)
        repeat(2){f.hit(Part.HEAD)}
        assertEquals(Follow.RUSH,f.follow)
        f.until{followReady}
        repeat(5){f.step(.10f,punch(f.ring,ring=f.ringIndex))}
        f.until{follow==Follow.NONE}
        assertFalse(f.followWon)
        assertEquals(54f,f.enemyHp,.001f)
        repeat(4){f.hit(Part.HEAD,heavy=true)}
        f.hit(Part.HEAD,Punch.CHARGE)
        assertEquals(7.8f,f.enemyHp,.001f)
        f.hit(Part.HEAD,heavy=true)
        assertEquals(0,f.energy)
        assertEquals(0,f.crits)
        assertTrue(f.won);assertEquals(Phase.FINISH,f.phase)
        f.step(10.1f,still)
        assertEquals(Phase.IMPACT,f.phase)
        assertFalse(f.allRings)
    }
    @Test fun suddenDeathIgnoresBlockedHitsAndResetsClashes(){
        // Exact score tie on the bell. A simultaneous clean hit restores the one-hit duel.
        val f=bout(1)
        f.step(f.bout.duration,still)
        assertTrue(f.overtime)
        f.palm(cover,false)
        assertTrue(f.overtime);assertEquals(1f,f.hp,.001f)
        f.until{qte>0f && qte<=.02f}
        val p=Part.entries.first{it!=f.opening && it!=f.weak}
        f.step(.03f,punch(p))
        assertEquals(Phase.FIGHT,f.phase)
        assertTrue(f.overtime);assertEquals(1f,f.hp,.001f);assertEquals(1f,f.enemyHp,.001f)
        f.hit(Part.BELLY)
        assertTrue(f.won);assertFalse(f.ko)
    }
    @Test fun tauntUsesTwoFourEightAndCannotGuard(){
        val f=bout(1)
        val boast=Controls(taunt=true,cover=true)
        f.step(1f,boast);assertEquals(2,f.score)
        f.step(1f,boast);assertEquals(6,f.score)
        f.step(1f,boast);assertEquals(10,f.score)
        f.step(.25f,boast)
        assertTrue(f.stun>0f)
        assertEquals(10,f.score)
    }
    @Test fun finisherOnFillingGaugeWithLastNormalHit(){
        val f=bout(12)
        // Four ordinary critical interrupts earn 60%, a perfect parry and counter reach 95%.
        repeat(4){
            f.until{qte>0}
            f.hit(f.opening!!)
        }
        assertEquals(60,f.energy)
        f.palm()
        assertEquals(80,f.energy)
        f.hit(f.opening!!)
        assertEquals(95,f.energy)
        // Lower HP without charging the gauge. A new perfect defense is unnecessary.
        for(frame in 0..12000){
            if(f.enemyHp<=9.3f*.70f)break
            val control=when {
                f.follow!=Follow.NONE || f.flight>0f || f.counter>0 -> still
                f.qte>0 -> cover
                frame%24!=0 -> still
                else -> punch(if(f.blocks(Part.RIGHT))Part.LEFT else Part.RIGHT,Punch.HOOK)
            }
            f.step(.01f,control)
        }
        assertEquals(95,f.energy)
        assertTrue(f.enemyHp>0f && f.enemyHp<=9.3f*.70f)
        f.until{qte>0}
        f.hit(f.opening!!)
        assertTrue(f.ko);assertEquals(100,f.energy)
        assertEquals(Phase.BARRAGE,f.phase)
    }
    @Test fun domainInterruptsOnlyOneAttackForNonCrit(){
        val f=domainFight()
        f.until{qte>0f}
        assertTrue(f.move.startsWith("赫"))
        f.hit(f.weak!!)
        assertEquals(1,f.domainEnergy)
        f.until{qte>0f}
        assertTrue(f.move.startsWith("赫"))
        f.hit(f.opening!!)
        assertEquals(3,f.domainEnergy)
        f.until{qte>0f}
        assertTrue(f.move.startsWith("苍"))
        f.palm()
        assertEquals(5,f.domainEnergy)
        f.palm()
        assertEquals(6,f.domainEnergy);assertEquals(3f,f.breach,.001f)
        val hp=f.enemyHp
        f.step(2.8f,punch(null,Punch.CHARGE));assertEquals(.2f,f.breach,.001f)
        f.step(.21f,still);assertFalse(f.domain)
        assertEquals(hp,f.enemyHp,0f)
    }
    @Test fun domainDodgeChargesOnlyFirstCriticalAndPerfectParryCancelsPair(){
        val f=domainFight()
        f.palm(Controls(lean=true))
        assertEquals(1,f.domainEnergy)
        f.hit(f.opening!!)
        f.hit(f.opening!!)
        assertEquals(2,f.domainEnergy)
        f.until{qte>0}
        assertTrue(f.move.startsWith("苍"))
        f.palm()
        f.until{qte>0}
        assertTrue(f.move.startsWith("茈"))
        f.palm()
        assertEquals(6,f.domainEnergy)
        assertTrue(f.breach>0f)
        f.hit(Part.HEAD)
        assertTrue(f.breach>0f)
        val hp=f.enemyHp
        f.hit(Part.RIGHT,heavy=true)
        assertFalse(f.domain)
        assertEquals(2,f.stars and 2)
        assertEquals(hp-(12f+f.bout.health*.05f)*.70f,f.enemyHp,.001f)
    }
    @Test fun domainUltimateCannotBeDodged(){
        val f=domainFight()
        val initial=f.hp
        // Early slips through both pairs earn no energy. The three ordinary
        // blocks on the first violet attack leave the ultimate available.
        for(school in listOf("赫","赫","苍","苍")){
            f.until{qte>0f}
            assertTrue(f.move.startsWith(school))
            f.palm(Controls(lean=true),false)
        }
        assertEquals(0,f.domainEnergy)
        f.until{qte>0f}
        for(beat in 1..3){
            assertTrue(f.move.startsWith("茈"))
            assertEquals(beat,f.violetBeat)
            assertFalse(f.ultimateIncoming)
            f.until(cover){violetBeat!=beat}
            assertEquals(beat,f.domainEnergy)
        }
        f.until{qte>0f}
        val before=f.hp
        for(beat in 1..3){
            assertTrue(f.ultimateIncoming)
            assertEquals(beat,f.violetBeat)
            assertTrue(f.move.contains("终极"))
            assertEquals(Dodge.NONE,f.dodge)
            f.until(Controls(duck=true,lean=true)){violetBeat!=beat}
            assertEquals(beat<3,f.domain)
        }
        assertFalse(f.domain)
        val scale=(1f+.04f*f.bout.tier)*.70f
        assertEquals(24f*.30f*scale,initial-before,.001f)
        assertEquals(56f*scale,before-f.hp,.001f)
        assertFalse(f.rescue)
        assertEquals(0f,f.stun,0f)
    }

    @Test fun breachAtTheExposedTargetScalesBothTheCriticalAndTenPercentBonus(){
        val f=domainFight()
        repeat(3){f.palm()}
        assertEquals(6,f.domainEnergy)
        assertTrue(f.breach>0f)
        assertEquals(Part.HEAD,f.opening)
        val hp=f.enemyHp
        f.hit(Part.HEAD,Punch.CHARGE)
        assertTrue(f.hitCritical && f.breached)
        assertFalse(f.domain)
        assertEquals((18f*1.55f+f.bout.health*.10f)*.70f,hp-f.enemyHp,.001f)
    }
    private fun domainFight():Fight {
        val f=bout(21)
        val seen=mutableSetOf<Int>()
        for(frame in 1..15000){
            seen.add(f.foe)
            if(f.domain)break
            val c=when{
                    f.follow!=Follow.NONE -> f.pursue(frame)
                f.qte>0 && f.qte<=.15f -> cover
                f.qte==0f && f.flight==0f && frame%30==0 -> punch(f.weak,Punch.CHARGE)
                else -> still
            }
            f.step(.01f,c)
        }
        assertTrue(f.domain);assertEquals(setOf(6,10,11),seen)
        return f
    }
    @Test fun allCampaignStarsCanBeEarnedWithoutModifyingState() {
        // Fresh round per objective; each test only submits tracked gestures.
        var stars=0
        for(id in Campaign.mainIds){
            val stage=Campaign[id]
            for((index,goal) in listOf(stage.a,stage.b).withIndex()){
                val f=bout(id)
                val bit=2 shl index
                when(goal.stat){
                    Stat.FAST,Stat.DOMAIN -> f.koBoss()
                    Stat.HUG_DODGE -> repeat(goal.count){ f.palm(duck) }
                    Stat.DODGE,Stat.EVADE -> repeat(goal.count){
                        f.until{qte>0}
                        f.palm(if(f.dodge==Dodge.DUCK)duck else Controls(lean=true))
                    }
                    Stat.RETURN -> repeat(goal.count){ f.palm();f.hit(f.opening!!) }
                    Stat.INTERRUPT -> repeat(goal.count){
                        f.until{qte>0}
                        f.step(.01f,punch(f.opening!!,left=f.answerHand?:true,heavy=f.answerHeavy))
                    }
                    Stat.COMBO -> repeat(goal.count){
                        f.hit(Part.BELLY);f.step(.18f,still)
                        f.hit(if(f.blocks(Part.HEAD))Part.CHEST else Part.HEAD,Punch.UPPER)
                    }
                    else -> for(frame in 0..12000){
                        if(f.phase!=Phase.FIGHT || f.stars and bit!=0)break
                        val c=when{
                            f.follow!=Follow.NONE -> f.pursue(frame)
                            f.breach>0 -> punch(Part.HEAD,Punch.CHARGE)
                            f.qte>0 && f.qte<=.18f -> cover
                            f.qte>0 || f.flight>0 || frame%32!=0 -> still
                            else->when(goal.stat){
                                Stat.HIT,Stat.BELLY -> punch(Part.BELLY)
                                Stat.SCORE -> punch(Part.CHEST)
                                Stat.HEAD -> punch(Part.HEAD)
                                Stat.HEAVY,Stat.CHARGE,Stat.BREAK,Stat.LAUNCH -> punch(stage.base,Punch.CHARGE)
                                Stat.CRIT -> punch(f.opening ?: stage.base,heavy=true)
                                Stat.FOCUS -> punch(stage.base)
                                else -> error("Test driver missing ${goal.stat}")
                            }
                        }
                        f.step(.01f,c)
                    }
                }
                assertTrue("stage $id: ${goal.label}, ${f.goalText(goal)}", f.stars and bit!=0)
                stars++
            }
            val win=bout(id)
            win.koBoss();stars+=win.stars and 1
        }
        assertEquals(Campaign.totalStars,stars)
    }
    @Test fun allLevelsCanEndAndAwardNoOutOfRangeStars(){
        for(i in 1..22){
            val f=bout(i)
            f.koBoss()
            assertTrue("level $i, ${f.resultReason}",f.won)
            if(i in Campaign.mainIds)assertEquals(1,f.stars and 1) else assertEquals(0,f.stars)
            if(i>=19 && f.ko)assertEquals(Phase.BARRAGE,f.phase)
            if(i==21)assertTrue("Domain star", f.stars and 2 != 0)
            f.step(f.barrageDuration+.1f,lost);f.step(10f,still)
            f.step(3f,still);f.step(5f,still)
            assertEquals(Phase.RESULT,f.phase)
        }
    }
}
