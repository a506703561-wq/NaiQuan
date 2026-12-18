package dev.naiquan

import org.junit.Assert.assertTrue
import org.junit.Test

/** Clock budget for a player who can read the cues, including late-game
 * transformations. Fixed hit cadence, no tracking noise or physical motion. */
class CampaignPaceTest {
    @Test fun mixedPunchesAndTimedDefenseCanFinishAllStagesBeforeTheBell(){
        val idle=Controls()
        val issues=mutableListOf<String>()
        for(level in 1..22)for(seed in listOf(23,77)){
            val f=Fight(level,seed=seed,readRings=true)
            f.step(f.bout.intro,idle)
            var ready=24
            var punches=0
            for(frame in 1..15000){
                if(f.phase!=Phase.FIGHT)break
                val left=punches%2==0
                val input=when{
                    f.follow!=Follow.NONE->when{
                        !f.followReady || frame<ready -> idle
                        f.follow==Follow.RUSH -> Controls(listOf(Strike(Punch.JAB,f.ring,left,ring=f.ringIndex)))
                        f.follow==Follow.SEQUENCE -> Controls(listOf(Strike(requireNotNull(f.nextPunch),Part.CHEST,requireNotNull(f.nextLeft))))
                        f.followLeft<=2.30f -> Controls(listOf(Strike(Punch.CHARGE,f.ring,left,targetHit=true)))
                        else->idle
                    }
                    f.qte>0f -> when{
                        f.readRing==ReadRing.HIT && (frame<ready || f.window-f.qte<.40f)->idle
                        f.readRing!=ReadRing.HIT && f.qte>.22f->idle
                        else->f.defendCurrentCue()
                    }
                    f.flight>0f || f.transforming || frame<ready || !f.canDefend->idle
                    f.domain && f.breach<=0f && f.counter<=0f ->idle
                    else->{
                        val part=f.opening ?: f.weakPhaseTarget ?: f.weak ?: f.bout.base
                        val hit=f.counterPunch ?: when(punches%4){
                            0 -> Punch.CHARGE
                            1 -> Punch.CROSS
                            2 -> Punch.UPPER
                            else -> Punch.HOOK
                        }
                        Controls(listOf(Strike(hit,part,left)))
                    }
                }
                if(input.strikes.isNotEmpty()){
                    punches++
                    ready=frame+when(f.follow){
                        Follow.RUSH -> 11
                        Follow.SEQUENCE -> 19
                        else -> 32
                    }
                }
                f.step(.02f,input)
            }
            val detail="stage=$level seed=$seed left=${f.time}/${f.bout.duration} hits=${f.hits} enemy=${f.enemyHp} result=${f.resultReason}"
            println(detail)
            if(!f.won || f.time<=0f || f.overtime)issues.add(detail)
        }
        assertTrue(issues.joinToString("\n"),issues.isEmpty())
    }
}
