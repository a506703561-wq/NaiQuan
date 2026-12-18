package dev.naiquan

import org.junit.Assert.*
import org.junit.Test

class BattleVitalsTest {
    @Test fun preparationUsesVisibleRoundNumbersAndTheActualIntroDuration(){
        Campaign.mainIds.forEachIndexed { index,id ->
            val f=Fight(id,seed=77)
            assertEquals("第"+(index+1).toString().padStart(2,'0')+"关",f.rivalState(Mode.TOUR,0))
            assertEquals("准备 "+f.bout.intro.toInt(),f.vitalClock())
            f.step(f.bout.intro-.1f,Controls())
            assertEquals("准备 1",f.vitalClock())
            f.step(.11f,Controls())
            assertEquals(when(f.bout.duration){90f->"1:30";120f->"2:00";else->"3:00"},f.vitalClock())
        }
    }

    @Test fun practiceAndFinisherUseTheirOwnClocks(){
        val f=Fight(5,seed=77,training=true)
        f.step(f.bout.intro,Controls())
        assertEquals("不限时",f.vitalClock())
        f.drill("FINISH")
        assertEquals("0:10",f.vitalClock())
        f.step(.92f,Controls())
        assertEquals("0:10",f.vitalClock())
        f.step(.10f,Controls())
        assertEquals("0:09",f.vitalClock())
    }

    @Test fun shieldAndPlateLossAreIndependentFromRemainingHealth(){
        val node=TrailNode(14,0,TrailKind.BOSS,20,7,TrailBoss.ORBIT)
        val ticket=TrailMatch(node,TrailBuild(emptySet()),93,1,difficulty=TrailDifficulty.CRISIS)
        val f=Fight(20,seed=77,trail=ticket)
        assertEquals("第15层",f.rivalState(Mode.EXPEDITION,0))
        f.step(f.bout.intro,Controls())
        val readout=FightReadout(f)
        f.step(.02f,Controls(listOf(Strike(Punch.JAB,f.bout.base,true,guardAtContact=false))))
        readout.sample(f,.02f)
        assertEquals("−1",readout.plateLost)
        assertTrue(readout.foeShieldLost.startsWith("−"))
        assertEquals("",readout.enemyLost)
        readout.sample(f,1f)
        assertEquals("",readout.foeShieldLost)
        assertEquals("",readout.plateLost)
    }

    @Test fun fractionalLossAndNearFullPressureNeverRoundUpToTheNextState(){
        assertEquals("生命 87.5/145" to "盾 20",vitalHealth(87.5f,145f,"",20f,""))
        assertEquals("生命 10" to "盾 −6",vitalHealth(10f,100f,"−1",0f,"−6"))
        assertEquals("生命 <0.1" to "",vitalHealth(.01f,100f,"−1",0f,""))
        assertEquals("<1",vitalPoints(.05f))
        assertEquals("99",vitalPoints(99.99f))
        assertEquals("100",vitalPoints(100f))
    }
}
