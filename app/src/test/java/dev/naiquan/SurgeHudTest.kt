package dev.naiquan

import org.junit.Assert.*
import org.junit.Test

class SurgeHudTest {
    @Test fun shrinePrecedesTheFirstArrowAndAReactionNeverHidesTheNextOne(){
        for(first in listOf(-1,1)){
            val s=BossSurge(TrailBoss.RIFT,first)
            val start=if(first==-1)"左" else "右"
            val next=if(first==1)"左" else "右"
            assertEquals("宿傩结印",s.surgeAction())
            assertTrue(s.surgeHint().contains("10 次"))
            assertEquals(s.windup,s.surgeDeadline,.001f)
            s.step(RiftTiming.INVOKE,Controls())
            assertEquals("领域展开",s.surgeAction())
            s.step(RiftTiming.NAME-s.age,Controls())
            assertEquals("伏魔御厨子",s.surgeAction())
            s.step(RiftTiming.RISE-s.age,Controls())
            assertEquals("抬头看神坛",s.surgeAction())
            s.step(RiftTiming.ALTAR_READY-s.age,Controls())
            assertEquals("宿傩结印",s.surgeAction())
            s.step(RiftTiming.FIRST_CUT-s.age,Controls())
            assertEquals("准备${start}闪",s.surgeAction())
            assertTrue(s.surgeHint().contains("不用数刀光"))
            assertEquals(0,s.resolved)
            s.step(s.windup-s.age,Controls())
            assertEquals("向${start}闪",s.surgeAction())
            s.step(.05f,Controls(leanSide=first))
            assertEquals("保持${start}倾",s.surgeAction())
            s.step(s.interval-.05f,Controls(leanSide=first))
            assertEquals("向${next}闪",s.surgeAction())
            assertEquals("准备${next}闪",s.surgeAction(preparing=true))
            assertEquals(s.interval,s.surgeDeadline,.001f)
            s.step(s.interval,Controls(leanSide=first))
            assertEquals("下蹲",s.surgeAction())
            assertEquals(1L,s.hitMask)
            assertEquals("闪过  1 / 10",s.surgeTally())
            assertTrue(s.surgeHint().contains("漏闪"))
        }
    }

    @Test fun tenDodgesStayVisibleThroughTheLastBitAndOutro(){
        val s=BossSurge(TrailBoss.RIFT)
        assertTrue(s.kind.surgeWarning.contains("10 次"))
        assertTrue(s.kind.surgeGuide.contains("箭头"))
        assertTrue(s.kind.surgeGuide.contains("下蹲"))
        s.step(s.windup,Controls())
        repeat(10){i->
            val duck=i==2 || i==7
            val pose=Controls(leanSide=s.side,duck=duck)
            assertEquals(duck,s.surgeAction()=="下蹲")
            if(duck)assertEquals("准备下蹲",s.surgeAction(preparing=true))
            s.step(.06f,pose)
            if(duck)assertEquals("保持下蹲",s.surgeAction())
            s.step(s.interval-.06f,pose)
        }
        assertEquals("闪过  10 / 10",s.surgeTally())
        assertEquals(0b1111111111L,s.hitMask)
        assertEquals("空间斩蓄力",s.surgeAction())
        assertTrue(s.surgeHint().contains("无需再闪"))
        s.step(RiftTiming.STRIKE,Controls())
        assertEquals("空间斩 · 解",s.surgeAction())
        s.step(1f,Controls())
        assertEquals("全数化解",s.surgeAction())
    }

    @Test fun chantStripCoversEveryLineAndClearsBeforeTheFirstBlast(){
        val lines=(0..(OrbitTiming.IMPACT*90f).toInt()).map{OrbitTiming.chant(it/90f)}.distinct()
        assertEquals(listOf("","九綱","偏光","烏と声明","表裏の間","200%の","虚式","茈"),lines)
        assertTrue(lines.all { text->text.all { it in ORBIT_LETTERS } })
        assertEquals("茈",OrbitTiming.chant(OrbitTiming.FIRE))
        assertEquals("",OrbitTiming.chant(OrbitTiming.IMPACT))
        assertTrue(TrailBoss.ORBIT.surgeWarning.contains("10 次"))
        assertTrue(TrailBoss.ORBIT.surgeGuide.contains("左手、右手或双手"))
    }

    @Test fun orbitKeepsTheSpecifiedHandVisibleThroughPauseAndAllTenGuards(){
        val s=BossSurge(TrailBoss.ORBIT)
        assertEquals("准备格挡",s.surgeAction())
        s.step(OrbitTiming.FIRE,Controls())
        assertTrue(s.surgeAction().startsWith("准备"))
        s.step(s.windup-s.age,Controls())
        repeat(10){i->
            val side=s.guardAt(i)
            val hand=when(side){-1->"左手";1->"右手";else->"双手"}
            val pose=Controls(leftGuard=side<=0,rightGuard=side>=0)
            assertEquals("${hand}格挡",s.surgeAction())
            assertEquals("准备${hand}挡",s.surgeAction(preparing=true))
            s.step(.05f,pose)
            assertEquals("${hand}保持",s.surgeAction())
            val left=s.surgeDeadline
            s.step(.6f,Controls(tracked=false))
            assertEquals(left,s.surgeDeadline,0f)
            assertEquals(side,s.guardSide)
            s.step(s.interval-.05f,pose)
            assertEquals(i+1,s.successes)
        }
        assertEquals("挡住  10 / 10",s.surgeTally())
        assertEquals("全数化解",s.surgeAction())
        assertEquals(0f,s.surgeDeadline,.001f)
    }

    @Test fun missedExplosionPointsToTheNextHand(){
        val s=BossSurge(TrailBoss.ORBIT)
        s.step(s.windup,Controls())
        repeat(9){
            s.step(s.interval,Controls())
            val hand=when(s.guardSide){-1->"左手";1->"右手";else->"双手"}
            assertEquals("${hand}格挡",s.surgeAction())
            assertTrue(s.surgeHint().contains("漏防"))
            assertTrue(s.surgeHint().contains(hand))
        }
    }

    @Test fun beamUsesRemainingTotalTimeAndActualHitsNotTheBeatIndex(){
        val s=BossSurge(TrailBoss.ECHO)
        val punch=Controls(listOf(Strike(Punch.JAB,Part.CHEST,true)))
        assertEquals("准备连打",s.surgeAction())
        assertTrue(s.kind.surgeGuide.contains("12.0 秒"))
        assertTrue(s.kind.surgeGuide.contains("原地快速出拳"))
        s.step(s.windup,Controls())
        assertEquals("连打 40 拳",s.surgeAction())
        assertEquals("12.0 秒",surgeSeconds(s.surgeDeadline))
        repeat(3){s.step(.12f,punch)}
        assertEquals("还差 37 拳",s.surgeAction())
        assertEquals("11.7 秒",surgeSeconds(s.surgeDeadline))
        assertEquals(s.span-.36f,s.surgeDeadline,.001f)
        repeat(37){s.step(.25f,punch)}
        assertEquals("有效连打  40 / 40",s.surgeTally())
        assertEquals("光束已推回",s.surgeAction())
        assertEquals(1f,s.playerShare,0f)
        assertEquals(0f,s.surgeDeadline,.001f)
    }

    @Test fun beamPressureTracksPunchesEvenWhenTheTimerAdvancesOrTrackingDrops(){
        val s=BossSurge(TrailBoss.ECHO)
        val punch=Controls(listOf(Strike(Punch.JAB,Part.CHEST,true)))
        s.step(s.windup*.5f,punch)
        assertEquals(.5f,s.surgeGaugeAmount,.001f)
        assertTrue(s.surgeHint().contains("紫光发射后"))
        s.step(s.windup*.5f,Controls())
        assertEquals(.25f,s.playerShare,.001f)
        assertEquals(.75f,s.surgeGaugeAmount,.001f)
        assertTrue(s.surgeHint().contains("蓝光"))
        repeat(20){s.step(.25f,punch)}
        assertEquals("连打有效 · 蓝光推进",s.surgeHint())
        s.step(.9f,Controls())
        assertEquals(.625f,s.playerShare,.001f)
        assertEquals(.375f,s.surgeGaugeAmount,.001f)
        val remaining=s.surgeDeadline
        s.step(.5f,Controls(tracked=false))
        assertEquals(remaining,s.surgeDeadline,0f)
        assertEquals(.375f,s.surgeGaugeAmount,.001f)
        repeat(20){s.step(.25f,punch)}
        assertEquals(0f,s.surgeGaugeAmount,0f)
        assertEquals("光束已推回",s.surgeAction())
    }

    @Test fun partialBeamDoesNotDisplayAnExtraHitOrSuccessfulPush(){
        val s=BossSurge(TrailBoss.ECHO)
        s.step(s.windup+.1f,Controls(listOf(Strike(Punch.JAB,Part.BELLY,false))))
        s.step(s.span,Controls())
        assertEquals("有效连打  1 / 40",s.surgeTally())
        assertEquals("对波失败",s.surgeAction())
        assertTrue(s.surgeHint().contains("还差 39 拳"))
        assertEquals("0.0 秒",surgeSeconds(s.surgeDeadline))
        assertEquals(0f,s.playerShare,0f)
        assertEquals(1f,s.surgeGaugeAmount,0f)
    }
}
