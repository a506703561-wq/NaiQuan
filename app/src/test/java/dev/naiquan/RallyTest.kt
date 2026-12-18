package dev.naiquan

import org.junit.Assert.*
import org.junit.Test

/** Exercises the round through public frame input, including simultaneous events. */
class RallyTest {
    private val still=Controls()
    private val block=Controls(cover=true)
    private val lean=Controls(lean=true)
    private fun bout(level:Int,seed:Int=77,training:Boolean=false)=Fight(level,seed=seed,training=training).apply{
        step(bout.intro,still)
    }
    private fun Fight.until(c:Controls=still,done:Fight.()->Boolean){
        repeat(1050){
            if(done())return
            step(.01f,c)
        }
        fail("Level $level  $phase  $hint  hp=$hp/$enemyHp  gauge=$breakValue  energy=$energy")
    }
    private fun Fight.hit(part:Part?,type:Punch=Punch.JAB,heavy:Boolean=false,left:Boolean=true,
                          ring:Int=-1,dash:Boolean=false,target:Boolean=false,guard:Boolean?=null,dt:Float=.02f){
        step(dt,Controls(listOf(Strike(type,part,left,heavy,ring,dash,guardAtContact=guard,targetHit=target))))
    }
    private fun Fight.perfect(input:Controls=block){
        until{qte>0f && qte<.18f}
        until(input){qte==0f}
        assertTrue(lastPerfect)
    }
    private fun at84():Fight=bout(5).apply{
        assertEquals(Part.HEAD,guardPart)
        // Keep the four contacts inside the initial guard, before its reply.
        repeat(4){
            assertEquals(Part.HEAD,guardPart)
            hit(Part.HEAD,heavy=true,dt=.10f)
            assertTrue(hitBlocked)
        }
        assertEquals(64f,breakValue,0f)
        assertEquals(0,hits)
        hit(Part.LEFT);hit(Part.RIGHT)
        assertEquals(84f,breakValue,0f)
        val savedScore=score
        hit(Part.HEAD)
        assertTrue(hitBlocked)
        assertEquals(savedScore+3,score)
        assertEquals(84f,breakValue,0f)
        assertEquals(2,hits)
        assertEquals(3,armor)
    }
    private fun opportunity(route:Follow)=at84().apply {
        when(route) {
            Follow.RUSH -> hit(Part.LEFT,heavy=true)
            Follow.SEQUENCE -> {
                perfect()
                assertEquals(100f,breakValue,0f)
                assertEquals(Follow.NONE,follow)
                hit(Part.RIGHT)
            }
            Follow.TARGET -> hit(Part.HEAD,heavy=true)
            Follow.NONE -> error("Missing route")
        }
        assertEquals(route,follow)
        assertEquals(0f,flight,0f)
        assertEquals(0,followHits)
        assertEquals(0,launches)
        assertFalse(followReady)
        until{followReady}
    }
    private fun Fight.correct(){
        when(follow){
            Follow.RUSH -> hit(ring,ring=ringIndex,dt=.10f)
            Follow.SEQUENCE -> hit(Part.CHEST,nextPunch!!,left=nextLeft!!,dt=.25f)
            Follow.TARGET -> hit(ring,Punch.CHARGE,target=true,dt=.15f)
            Follow.NONE -> error("No active opportunity")
        }
    }

    @Test fun allRoutesAwardOneLaunchAndNeverRechargeThemselves(){
        repeat(3){
            for(route in listOf(Follow.RUSH,Follow.SEQUENCE,Follow.TARGET)){
                val f=opportunity(route)
                val oldHits=f.hits;val before=f.enemyHp;val points=f.score;val charge=f.energy
                assertEquals(when(route){Follow.RUSH->6;Follow.SEQUENCE->3;else->1},f.followGoal)
                if(route==Follow.TARGET)f.step(.63f,still)
                repeat(f.followGoal){f.correct()}
                if(route==Follow.RUSH){
                    assertTrue(f.rushComplete)
                    assertFalse(f.followReady)
                    assertEquals(6,f.rushLitSegments)
                    assertFalse(f.followWon)
                    f.step(.25f,still)
                }
                assertEquals(Follow.NONE,f.follow)
                assertTrue(f.followWon)
                assertTrue(f.flight>0f)
                assertEquals(oldHits+f.followGoal,f.hits)
                assertEquals(points+if(route==Follow.RUSH)75 else 45,f.score)
                assertEquals(before-(if(route==Follow.RUSH)24f else 18f)*.70f,f.enemyHp,.001f)
                assertEquals(charge,f.energy)
                assertEquals(1,f.launches)
                assertEquals(0f,f.breakValue,0f)
                assertEquals(3,f.armor)
            }
        }
    }

    @Test fun fourSecondRushKeepsItsSixLightsAcrossTargetsAndLocksTheFinalGlow(){
        val f=at84()
        f.hit(Part.LEFT,heavy=true)
        assertEquals(Follow.RUSH,f.follow)
        val preview=requireNotNull(f.rushPreview)
        val score=f.score
        val hp=f.enemyHp
        f.step(1.49f,still)
        assertFalse(f.followReady)
        assertEquals(-1,f.ringIndex)
        assertEquals(4f,f.followLeft,.001f)
        assertEquals(0,f.rushLitSegments)
        f.hit(preview,ring=0,dt=.01f)
        assertTrue(f.followReady)
        assertEquals(0,f.ringIndex)
        assertEquals(preview,f.ring)
        assertNull(f.rushPreview)
        assertEquals(0,f.followHits)
        assertEquals(score,f.score)
        assertEquals(hp,f.enemyHp,0f)
        assertEquals(4f,f.followLeft,.001f)
        assertEquals(1f,f.ringTimeFraction,.001f)
        repeat(3){beat->
            f.hit(preview,ring=0,dt=.25f)
            assertEquals(beat+1,f.rushLitSegments)
        }
        assertEquals(3,f.followHits)
        assertFalse(f.followWon)
        f.step(.25f,still)
        assertEquals(.5f,f.ringTimeFraction,.001f)
        f.step(.99f,still)
        assertEquals(0,f.ringIndex)
        assertEquals(.005f,f.ringTimeFraction,.001f)
        f.step(.01f,still)
        assertEquals(1,f.ringIndex)
        assertEquals(1f,f.ringTimeFraction,.001f)
        assertEquals(3,f.rushLitSegments)
        val second=requireNotNull(f.ring)
        assertNotEquals(preview,second)
        repeat(2){f.correct()}
        f.step(1.74f,still)
        assertEquals(5,f.rushLitSegments)
        assertEquals(.06f,f.followLeft,.001f)
        assertFalse(f.rushComplete)
        val last=Strike(Punch.JAB,second,true,ring=1)
        // A second sample shares the final frame. Only the sixth hit counts.
        f.step(.04f,Controls(listOf(last,last.copy(left=false))))
        assertTrue(f.rushComplete)
        assertFalse(f.followReady)
        assertEquals(second,f.ring)
        assertEquals(0f,f.ringTimeFraction,0f)
        assertEquals(6,f.rushLitSegments)
        assertEquals(6,f.followHits)
        assertEquals(score+60,f.score)
        assertEquals(hp-24f*.70f,f.enemyHp,.001f)
        assertEquals(0,f.launches)
        f.step(2f,Controls(tracked=false))
        assertTrue(f.paused)
        assertTrue(f.rushComplete)
        f.step(.02f,still) // reacquire the hands without spending hold time
        // Crossing the four-second bell cannot erase the glow or score again.
        f.step(.23f,Controls(listOf(last)))
        assertEquals(Follow.RUSH,f.follow)
        assertTrue(f.rushComplete)
        assertFalse(f.followWon)
        assertEquals(6,f.rushLitSegments)
        assertEquals(6,f.followHits)
        assertEquals(score+60,f.score)
        assertEquals(hp-24f*.70f,f.enemyHp,.001f)
        f.step(.01f,still)
        assertFalse(f.rushComplete)
        assertEquals(0,f.rushLitSegments)
        assertTrue(f.followWon)
        assertEquals(Follow.NONE,f.follow)
        assertEquals(6,f.followHits)
        assertEquals(score+75,f.score)
        assertEquals(1,f.launches)
    }

    @Test fun wrongInputsCanRetryUntilTimeoutThenKeepOnlyEarnedHits(){
        for(route in listOf(Follow.RUSH,Follow.SEQUENCE,Follow.TARGET)){
            val f=opportunity(route)
            val before=f.score
            when(route){
                Follow.SEQUENCE -> f.hit(Part.CHEST,f.nextPunch!!,left=!f.nextLeft!!)
                Follow.RUSH -> f.hit(f.ring,ring=-1)
                else -> f.hit(f.ring,Punch.CHARGE,target=false)
            }
            assertEquals(0,f.followHits)
            if(route!=Follow.TARGET)f.correct()
            f.until{follow==Follow.NONE}
            assertEquals(before+if(route==Follow.TARGET)0 else 10,f.score)
            assertEquals(0,f.launches)
            assertEquals(0f,f.breakValue,0f)
            assertFalse(f.followWon)
            f.step(.59f,still)
            assertEquals(0f,f.qte,0f)
        }
    }

    @Test fun guardAtContactWinsOverLatePoseAndNeverConsumesArmour(){
        val f=bout(5)
        f.hit(Part.BELLY,Punch.CHARGE,guard=true)
        assertEquals(3,f.armor);assertEquals(0,f.hits)
        assertEquals(24f,f.breakValue,0f)
        assertTrue(f.hitBlocked);assertFalse(f.hitArmor)
        f.hit(Part.HEAD,guard=false)
        assertFalse(f.hitBlocked);assertEquals(1,f.hits)
        f.hit(Part.BELLY,Punch.CHARGE,guard=false)
        assertTrue(f.hitArmor)
        assertEquals(0,f.armor);assertEquals(1,f.crits);assertEquals(1,f.launches)
        assertEquals(64f,f.breakValue,0f)
    }

    @Test fun perfectDodgeReservationCannotBeCashedByAnOrdinaryHit(){
        val f=at84()
        f.perfect(lean)
        assertEquals(1.5f,f.counter,.001f)
        assertEquals(100f,f.breakValue,0f)
        f.hit(if(f.opening==Part.CHEST)Part.LEFT else Part.CHEST)
        assertEquals(Follow.NONE,f.follow)
        assertEquals(100f,f.breakValue,0f)
        f.hit(f.opening!!)
        assertEquals(Follow.SEQUENCE,f.follow)
    }

    @Test fun missingTheCounterStartsOneNonStackingRecovery(){
        val f=at84()
        f.perfect()
        f.until{counter<=0f}
        f.step(.50f,still)
        assertEquals(95f,f.breakValue,.01f)
        f.hit(Part.CHEST)
        assertEquals(Follow.RUSH,f.follow)
        val meter=Balance()
        repeat(5){meter.parry(false)}
        meter.expired()
        meter.tick(3f,Campaign[7],Style[2],true)
        assertEquals(70f,meter.value,0f)
        meter.tick(2.5f,Campaign[7],Style[2],true)
        assertEquals(62f,meter.value,0f)
    }

    @Test fun dailyRecoveryMatchesProfilesAndFalseStepsDoNotHeal(){
        for((id,drop) in listOf(1 to 0f,2 to 8f,5 to 5f,7 to 8f,12 to 3f,17 to 3f,20 to 8f)){
            val meter=Balance()
            repeat(4){meter.attack(false,false,false,false,false,false,false)}
            val style=Style[Campaign[id].form]
            if(style.needsRetreat){
                meter.tick(8f,Campaign[id],style,false)
                assertEquals(40f,meter.value,0f)
            }
            val wait=style.delay-if(Campaign[id].elite).5f else 0f
            meter.tick(wait+1f,Campaign[id],style,true)
            assertEquals(40f-drop,meter.value,.01f)
        }
    }

    @Test fun allThreeEarlyRoutesDependOnAnnouncedActions(){
        val combo=bout(1)
        combo.step(1.60f,still)
        combo.hit(Part.BELLY)
        combo.until{qte>0}
        combo.hit(combo.opening!!,Punch.UPPER,left=false)
        assertTrue(combo.combo.endsWith("+"))
        assertEquals(Follow.RUSH,combo.follow)
        val parry=bout(5)
        parry.perfect()
        parry.hit(parry.opening!!,parry.counterPunch!!)
        assertEquals(Follow.SEQUENCE,parry.follow)
        val crack=bout(5)
        crack.until{qte>0}
        crack.hit(crack.crack!!,Punch.CHARGE)
        assertEquals(Follow.TARGET,crack.follow)
        for(f in listOf(combo,parry,crack)){
            assertTrue(f.breakValue<100f)
            assertEquals(0,f.launches)
        }
    }

    @Test fun protectedStartupRejectsLightSpamThenTheRequiredHeavyReleasesIt(){
        val f=bout(5)
        repeat(5){f.hit(if(it%2==0)Part.LEFT else Part.RIGHT)}
        f.until{armored}
        assertTrue(f.answerHeavy)
        val left=f.qte
        val lockedPart=f.opening!!
        repeat(5){f.hit(lockedPart,dt=.10f)}
        assertEquals(left-.5f,f.qte,.001f)
        assertEquals(99f,f.breakValue,0f)
        assertTrue(f.breakLocked);assertEquals(0,f.interrupts)
        assertEquals(lockedPart,f.opening)
        f.hit(lockedPart,heavy=true)
        assertEquals(1,f.interrupts);assertFalse(f.armored)
        assertEquals(Follow.RUSH,f.follow)
        assertEquals(0,f.launches)
    }

    @Test fun armouredHugOnlyBreaksToHeavySideNotExposedBelly(){
        val f=bout(17)
        repeat(5){f.hit(if(it%2==0)Part.LEFT else Part.RIGHT)}
        f.until{armored}
        assertEquals(Guard.BOTH,f.guard)
        assertEquals(Dodge.DUCK,f.dodge)
        f.hit(Part.BELLY,Punch.CHARGE)
        f.hit(Part.BELLY,heavy=true)
        assertEquals(0,f.armor);assertEquals(1,f.crits)
        assertEquals(0,f.launches)
        assertTrue(f.armored)
        f.hit(f.opening!!)
        assertTrue(f.armored)
        f.hit(f.opening!!,heavy=true)
        assertEquals(1,f.interrupts);assertFalse(f.armored)
        assertEquals(Follow.RUSH,f.follow)
    }

    @Test fun sustainedOffTargetHitsCannotFreezeTheAttackOrPreventDamage(){
        val f=bout(1)
        repeat(8){f.hit(Part.CHEST,dt=.08f)}
        f.until{armored}
        val seconds=f.qte
        repeat(8){f.hit(Part.CHEST,dt=.08f)}
        assertEquals(seconds-.64f,f.qte,.001f)
        f.until{qte==0f}
        assertTrue(f.hp<100f);assertFalse(f.armored)
        assertEquals(Follow.NONE,f.follow)
    }

    @Test fun repeatedRealRetreatsCanBeChasedWithOrdinaryStraightsAtZeroEnergy(){
        val f=bout(3)
        for(left in listOf(true,false)){
            f.until{canDash}
            assertFalse(f.fakeRetreat)
            assertEquals(0,f.energy)
            assertEquals(0,f.dashHand)
            assertTrue(f.dashGap>0f)
            f.hit(Part.BELLY,if(left)Punch.JAB else Punch.CROSS,left=left,dash=true)
            assertTrue(f.dashLanded)
            assertEquals(if(left)-1 else 1,f.dashHand)
            assertTrue(f.dashTime>0f)
            assertEquals(0,f.energy)
            f.until{dashTime<=0f}
            assertEquals(0,f.dashHand)
        }
    }

    @Test fun catchingUpDoesNotSpendEnergyAlreadyEarnedFromAnUppercut(){
        val f=bout(3)
        f.until{canDash}
        f.hit(Part.BELLY,dash=true)
        f.hit(Part.HEAD,Punch.UPPER,left=false)
        assertEquals(25,f.energy)
        f.until{canDash}
        f.hit(Part.RIGHT,Punch.CROSS,left=false,dash=true)
        assertTrue(f.dashLanded)
        assertEquals(25,f.energy)
    }

    @Test fun aFalseRetreatRejectsBothLegacyPalmInputAndAnOutdatedDashContact(){
        val f=bout(3,training=true)
        f.drill("FEINT")
        f.until{fakeRetreat && distance>=.18f}
        val hits=f.hits
        val points=f.score
        assertFalse(f.canDash)
        assertEquals(0f,f.dashGap,0f)
        f.step(.02f,Controls(feint=true,dashHand=-1))
        assertEquals(0,f.dashHand)
        assertEquals(0f,f.qte,0f)
        f.hit(Part.BELLY,dash=true)
        assertFalse(f.dashLanded)
        assertEquals(0f,f.dashTime,0f)
        assertEquals(hits,f.hits)
        assertEquals(points,f.score)
        assertEquals(0,f.energy)
    }

    @Test fun trackingPausesAllOpportunitiesAndRingChangesRespectStartTime(){
        val f=opportunity(Follow.RUSH)
        val ring=f.ring!!
        val clock=f.time
        f.step(3f,Controls(tracked=false))
        assertEquals(clock,f.time,0f);assertTrue(f.paused)
        f.step(.02f,still);f.step(2.02f,still)
        assertNotEquals(ring,f.ring)
        f.hit(ring,ring=0)
        assertEquals(1,f.followHits)
    }

    @Test fun bellWaitsOnlyForAnAlreadyStartedOpportunity(){
        val f=bout(5)
        f.step(f.bout.duration-.50f,still)
        f.hit(f.crack!!,Punch.CHARGE)
        f.until{followReady}
        f.step(.40f,still)
        assertEquals(0f,f.time,0f)
        assertEquals(Phase.FIGHT,f.phase)
        f.correct()
        assertTrue(f.won);assertFalse(f.ko)
        assertEquals(Phase.VICTORY,f.phase)
        assertEquals(1,f.launches)
    }

    private fun nextGroundHitKnocksOut():Fight{
        val f=bout(1)
        repeat(4){
            f.hit(Part.BELLY)
            f.hit(Part.HEAD,Punch.UPPER,left=false)
        }
        assertEquals(100,f.energy);assertEquals(96f,f.breakValue,.001f)
        f.until{qte>0f}
        f.prepareThirdRushHitKnockout()
        f.until(block){qte<=0f}
        f.hit(Part.CHEST,Punch.CHARGE)
        assertEquals(Follow.RUSH,f.follow)
        assertEquals(6.68f,f.enemyHp,.001f)
        f.until{followReady}
        repeat(2){f.correct()}
        f.step(1.81f,still)
        assertEquals(1,f.ringIndex)
        assertEquals(2,f.followHits)
        return f
    }

    @Test fun rushKnockoutKeepsBothScoredTargetsButStartsAFreshAirborneClock(){
        val f=nextGroundHitKnocksOut()
        f.correct()
        assertEquals(Phase.BARRAGE,f.phase)
        assertEquals(0f,f.phaseTime,.001f)
        assertEquals(4.5f,f.barrageDuration,.001f)
        assertEquals(4.5f,f.barrageLeft,.001f)
        assertEquals(0,f.ringIndex)
        assertEquals(3,f.rushLitSegments)
        assertEquals(3,f.barrageHits);assertEquals(0,f.launches)
        assertFalse(f.allRings)
        val hits=f.hits;val score=f.score
        // Skip both airborne targets credited on the ground. Only target 2 is missing.
        f.step(3f,still)
        assertEquals(2,f.ringIndex)
        assertEquals(3,f.rushLitSegments)
        f.hit(f.ring!!,ring=f.ringIndex)
        assertTrue(f.allRings)
        assertEquals(4,f.barrageHits)
        assertEquals(hits,f.hits);assertEquals(score+10,f.score)
    }

    @Test fun theOtherGloveAtGroundKnockoutGetsOneScoreOnlyOnItsOriginalTarget(){
        for(onTarget in listOf(true,false)){
            val f=nextGroundHitKnocksOut()
            val before=f.score
            val hits=f.hits
            val knockout=Strike(Punch.JAB,requireNotNull(f.ring),true,ring=f.ringIndex)
            val other=knockout.copy(left=false,part=if(onTarget)knockout.part else null)
            f.step(.02f,Controls(listOf(knockout,other)))
            assertEquals(Phase.BARRAGE,f.phase)
            assertEquals(4.5f,f.barrageLeft,.001f)
            assertEquals(hits+1,f.hits)
            assertEquals(before+if(onTarget)20 else 10,f.score)
            assertEquals(if(onTarget)4 else 3,f.barrageHits)
            assertEquals(f.barrageHits,f.rushLitSegments)
        }
    }

    @Test fun aBreakThatCrossesABossThresholdFinishesBeforeNextFormAndDomain(){
        // Vary the starting HP so a six-hit rush can cross a form threshold.
        // The pending transition must wait through the full completion glow.
        val crossed=mutableSetOf<Int>()
        for(opening in 0..3){
            val f=bout(21)
            val seen=mutableSetOf<Int>()
            repeat(opening){ f.hit(Part.CHEST,dt=.10f) }
            for(frame in 0..15000){
                seen.add(f.foe)
                if(f.domain)break
                when{
                    f.follow!=Follow.NONE -> {
                        val threshold=when(f.foe){6->.70f;10->.40f;else->.25f}
                        val form=f.foe
                        if(f.followReady)f.correct() else f.step(.02f,still)
                        if(f.enemyHp<=threshold*f.bout.health)crossed.add(form)
                        assertEquals(form,f.foe)
                        assertFalse(f.transforming || f.domain || f.armored)
                    }
                    f.flight>0f || f.transforming || f.stiff>0f -> f.step(.02f,still)
                    f.qte>0f -> f.step(.02f,block)
                    else -> f.hit(if(f.blocks(Part.CHEST))Part.HEAD else Part.CHEST,Punch.CHARGE,dt=.10f)
                }
            }
            assertEquals(setOf(6,10,11),seen)
            assertTrue(f.domain)
            assertEquals(Follow.NONE,f.follow)
        }
        assertTrue("No break crossed a stage threshold",crossed.isNotEmpty())
    }

    private fun pairedRebound():Fight{
        fun prepared(seed:Int):Fight?{
            val f=bout(18,seed)
            val boast=Controls(taunt=true)
            f.step(.69f,boast)
            fun blow(type:Punch){
                f.step(.11f,boast.copy(strikes=listOf(Strike(type,Part.BELLY,true,true))))
            }
            blow(Punch.CHARGE);blow(Punch.CHARGE)
            if(f.willRebound)return null
            f.until(boast){flight==0f}
            blow(Punch.CROSS)
            return f.takeIf{it.willRebound}
        }
        val f=(1..30).firstNotNullOf{prepared(it)}
        f.until(Controls(taunt=true)){flight==0f}
        assertEquals("围绳反扑",f.move)
        assertEquals(1f,f.rage,0f)
        return f
    }

    @Test fun ropeParryOrCriticalInterruptCancelsThePairedRage(){
        val parry=pairedRebound()
        parry.perfect()
        assertEquals(0f,parry.rage,0f)
        parry.until{qte>0f}
        assertFalse(parry.move.contains("反扑"))

        val strike=pairedRebound()
        strike.hit(strike.opening!!)
        assertTrue(strike.hitCritical)
        assertEquals(0f,strike.rage,0f)
        strike.until{qte>0f}
        assertFalse(strike.move.contains("反扑"))
    }

    @Test fun perfectRopeDodgeNeedsACriticalCounterToCancelRage(){
        val dodge=pairedRebound()
        dodge.perfect(lean)
        dodge.until{qte>0f}
        assertEquals("暴怒反扑",dodge.move)

        val answered=pairedRebound()
        answered.perfect(lean)
        answered.hit(answered.opening!!)
        assertTrue(answered.hitCritical)
        assertEquals(0f,answered.rage,0f)
    }

    @Test fun ordinaryRopeBlockKeepsTheRageButDoesNotProduceAThirdAttack(){
        val f=pairedRebound()
        f.until(block){qte==0f}
        assertFalse(f.lastPerfect)
        f.until{qte>0f}
        assertEquals("暴怒反扑",f.move)
        f.perfect()
        assertEquals(0f,f.rage,0f)
        f.until{qte>0f}
        assertFalse(f.move.contains("反扑"))
    }

    @Test fun evenAWeakPointDoesNotEraseTheOtherContactOnAnOvertimeTie(){
        val f=bout(1)
        f.step(f.bout.duration,still)
        f.until{qte>0 && qte<.02f}
        f.hit(f.opening!!,dt=.03f)
        assertTrue(f.overtime);assertEquals(Phase.FIGHT,f.phase)
        assertEquals(1f,f.hp,0f);assertEquals(1f,f.enemyHp,0f)
        assertEquals(Cue.CLASH,f.cue)
    }

    @Test fun pinningAComboDoesNotOverwriteRecognitionAndDefencePreservesTheChain(){
        for(guard in listOf(true,false)){
            val f=bout(1)
            f.step(1.57f,still)
            // Both the spring and the alternating hooks can start here.
            // Pin the hooks, then deliberately finish the other combination.
            f.hit(Part.BELLY,Punch.HOOK)
            f.focus=2
            assertEquals(Punch.HOOK,f.nextPunch)
            f.until{qte>0f}
            assertNull(f.nextPunch)
            f.until(if(guard)block else still){qte==0f}
            assertEquals(1,f.hits)
            f.hit(Part.CHEST,Punch.UPPER,left=false)
            assertEquals(guard,f.combo.startsWith("肚皮弹簧"))
        }
    }
}
