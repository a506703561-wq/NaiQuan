package dev.naiquan

import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Test

class FootworkTest {
    private val idle=Controls()
    private fun bout(level:Int)=Fight(level,seed=77).apply{
        prepareFinisherFlight()
        step(bout.intro,idle)
    }
    private fun Fight.until(input:Controls=idle,ready:Fight.()->Boolean){
        repeat(600){
            if(ready())return
            step(.01f,input)
        }
        fail("level=$level phase=$phase distance=$distance hint=$hint")
    }
    private fun hit(part:Part?,type:Punch=Punch.JAB,left:Boolean=true,ring:Int=-1)=
        Controls(listOf(Strike(type,part,left,ring=ring)))

    @Test fun firstFightTeachesInRangeThenBacksOutAndClosesBeforeWarning(){
        val f=bout(1)
        repeat(120){
            f.step(.01f,idle)
            assertTrue(f.distance<.05f)
            assertFalse(f.canDash)
        }
        f.until{qte>0f}
        f.until{qte==0f}
        f.until{canDash}
        assertTrue(f.retreating)
        f.until{!retreating && distance<.02f && abs(side)<.02f}
        assertEquals(0f,f.qte,0f)
        f.until{qte>0f}
        assertEquals(0f,f.distance,0f)
        assertEquals(0f,f.side,0f)
    }

    @Test fun feetChangeFlanksAndProbeWithoutLosingChaseRange(){
        val feet=Footwork()
        val style=Style[4]
        feet.back(delay=0f)
        fun move()=feet.step(.01f,style,false,false,roam=true)
        repeat(50){move()}
        assertTrue(feet.recovered && feet.side<-.20f)
        val far=feet.gap
        var near=far
        repeat(105){
            move()
            assertTrue(feet.retreating && feet.gap in .19f.. .35f)
            near=minOf(near,feet.gap)
        }
        assertTrue(far-near>.06f)
        assertTrue(feet.side>.20f)
        feet.plant()
        assertFalse(feet.recovered)
        feet.back(delay=0f)
        repeat(45){move()}
        assertTrue(feet.side>.10f)
        assertTrue(feet.gap<far-.02f)
    }

    @Test fun retreatPausesWithTrackingAndARealContactProtectsTheNextPunch(){
        val f=bout(3)
        f.until{canDash}
        val depth=f.distance
        val side=f.side
        f.step(1.5f,Controls(tracked=false))
        assertEquals(depth,f.distance,0f)
        assertEquals(side,f.side,0f)
        f.step(.02f,Controls(listOf(Strike(Punch.JAB,Part.BELLY,true,dash=true))))
        assertTrue(f.dashLanded)
        repeat(40){f.step(.01f,idle)}
        assertTrue(f.distance<.05f && !f.retreating)
        f.step(.02f,hit(Part.HEAD,Punch.UPPER,false))
        assertTrue(f.hits>=2)
    }

    @Test fun onlyARealStraightContactLightsTheDashingHand(){
        val f=Fight(1,seed=77,training=true)
        f.drill("CHASE")
        f.until{canDash}
        for(input in listOf(
            Controls(dashHand=1),
            Controls(listOf(Strike(Punch.CROSS,null,false,dash=true))),
            Controls(listOf(Strike(Punch.HOOK,Part.HEAD,false,dash=true)))
        )){
            f.step(.02f,input)
            assertFalse(f.dashLanded)
            assertEquals(0,f.dashHand)
            assertEquals(0f,f.dashTime,0f)
            assertTrue(f.canDash)
        }
        f.step(.02f,Controls(listOf(Strike(Punch.CROSS,Part.CHEST,false,dash=true))))
        assertTrue(f.dashLanded)
        assertEquals(1,f.dashHand)
        f.until{dashTime==0f}
        assertEquals(0,f.dashHand)
    }

    @Test fun falseRetreatCountersOnItsOwnScheduleEvenAfterOpenPalmWithdrawal(){
        fun bluff()=Fight(1,seed=77,training=true).apply{drill("FEINT")}
        val untouched=bluff()
        val withdrawn=bluff()
        var visible=false
        for(frame in 0..400){
            if(untouched.qte>0f)break
            val exposed=withdrawn.fakeRetreat && withdrawn.distance>=.18f
            visible=visible || exposed
            untouched.step(.01f,idle)
            withdrawn.step(.01f,if(exposed)Controls(feint=true,dashHand=1) else idle)
            assertFalse(withdrawn.canDash)
            assertEquals(0,withdrawn.dashHand)
            assertEquals(untouched.qte,withdrawn.qte,.0001f)
            assertEquals(untouched.distance,withdrawn.distance,.0001f)
        }
        assertTrue(visible)
        assertTrue(withdrawn.qte>0f)
        assertTrue(withdrawn.armored)
        assertEquals(untouched.move,withdrawn.move)
        assertEquals(untouched.window,withdrawn.window,.0001f)
        val hp=withdrawn.hp
        withdrawn.until{qte>0f && qte<.18f}
        withdrawn.until(Controls(cover=true)){qte==0f}
        assertTrue(withdrawn.lastPerfect)
        assertEquals(hp,withdrawn.hp,0f)
    }

    @Test fun flightDoesNotSpendTheFirstRingOrAcceptAnInvisibleHit(){
        val f=bout(1)
        f.knockOutWithFirstLevelHeavyCrit()
        assertEquals(Phase.BARRAGE,f.phase)
        assertTrue(f.barrageRising)
        assertEquals(0f,f.barrageRise,0f)
        val left=f.barrageLeft
        assertEquals(4.5f,left,0f)
        val strike=hit(f.finisherRing(0),ring=0)
        f.step(.75f,strike)
        assertEquals(.5f,f.barrageRise,.001f)
        assertEquals(left,f.barrageLeft,0f)
        assertEquals(-1,f.ringIndex)
        assertNull(f.ring)
        f.step(.77f,strike)
        assertEquals(0,f.barrageHits)
        assertEquals(left-.02f,f.barrageLeft,.001f)
        assertEquals(0,f.ringIndex)
        f.step(.01f,strike)
        assertEquals(1,f.barrageHits)
    }

    @Test fun airborneFinisherKeepsExistingHitsButGivesTheFullClockAfterArrival(){
        val f=bout(1)
        repeat(4){
            f.step(.02f,hit(Part.BELLY))
            f.step(.02f,hit(Part.HEAD,Punch.UPPER,false))
        }
        f.until{qte>0f}
        f.prepareThirdRushHitKnockout()
        f.until(Controls(cover=true)){qte<=0f}
        f.step(.02f,hit(Part.CHEST,Punch.CHARGE))
        f.until{followReady}
        repeat(3){f.step(.10f,hit(f.ring,ring=f.ringIndex))}
        assertTrue(f.barrageRising)
        assertEquals(0f,f.phaseTime,.001f)
        assertEquals(f.finisherRing(0),f.barragePreview)
        f.step(1.49f,hit(f.finisherRing(0),ring=0))
        assertTrue(f.barrageRising)
        assertEquals(0f,f.phaseTime,.001f)
        assertEquals(3,f.barrageHits)
        f.step(.01f,idle)
        assertFalse(f.barrageRising)
        assertEquals(0f,f.phaseTime,.001f)
        assertEquals(4.5f,f.barrageLeft,.001f)
        assertEquals(0,f.ringIndex)
        assertEquals(3,f.barrageHits)
        assertEquals(3,f.rushLitSegments)
        f.step(.02f,hit(f.ring,ring=f.ringIndex))
        assertEquals(4,f.barrageHits)
        assertEquals(4,f.rushLitSegments)
    }

    @Test fun airborneLightsWrapOnlyOnTheNextScoredHitAndNotOnTargetChange(){
        val f=bout(1)
        f.knockOutWithFirstLevelHeavyCrit()
        assertTrue(f.barrageRising)
        f.step(1.5f,idle)
        assertEquals(0,f.rushLitSegments)
        val score=f.score
        repeat(2){round->
            assertEquals(round,f.ringIndex)
            assertEquals(1f,f.ringTimeFraction,.001f)
            repeat(6){beat->
                f.step(.125f,hit(f.ring,ring=round))
                assertEquals(beat+1,f.rushLitSegments)
                assertEquals(6*round+beat+1,f.barrageHits)
            }
            assertEquals(.5f,f.ringTimeFraction,.001f)
            f.step(.125f,hit(null,ring=round))
            assertEquals(6,f.rushLitSegments)
            // A future target, then a stale target past the late-contact window.
            val wrong=1-round
            f.step(.125f,hit(f.finisherRing(wrong),ring=wrong))
            assertEquals(6*(round+1),f.barrageHits)
            f.step(.50f,idle)
            assertEquals(round+1,f.ringIndex)
            assertEquals(6,f.rushLitSegments)
        }
        f.step(.125f,hit(f.ring,ring=2))
        assertEquals(13,f.barrageHits)
        assertEquals(1,f.rushLitSegments)
        assertEquals(score+130,f.score)
        assertTrue(f.allRings)
    }
}
