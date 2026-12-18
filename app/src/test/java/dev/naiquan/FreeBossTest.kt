package dev.naiquan

import org.junit.Assert.*
import org.junit.Test

class FreeBossTest {
    private val idle=Controls()

    @Test fun localRosterOnlyOpensRematchesOnTheGrantedProfile(){
        val run=TrailRun()
        val before=run.snapshot()
        val grants=setOf("ORBIT","RIFT","ECHO")
        val roster=FreeBossRoster("dev.naiquan.localtest",grants)
        val fresh=FreeBossRoster("dev.naiquan.localtest",emptySet())
        val official=FreeBossRoster("dev.naiquan",grants)
        for(boss in TrailBoss.entries){
            assertTrue(roster.allows(run,boss))
            assertFalse(fresh.allows(run,boss))
            assertFalse(official.allows(run,boss))
            assertFalse(run.unlocked(boss))
        }
        assertFalse(run.soul.owns(SoulGlove.LEGEND))
        assertEquals(before,run.snapshot())
    }

    @Test fun existingTrophyBitsUnlockOnlyTheirOwnRivalAcrossDifficulties(){
        // Existing v1 snapshots after abandoning a completed route.
        for(d in TrailDifficulty.entries)for(boss in TrailBoss.entries){
            val medal=1 shl (d.ordinal*TrailBoss.entries.size+boss.ordinal)
            val old="v1|START|0|NORMAL|0|100|0|0|0|8|$medal||-1||||"
            val run=TrailRun(old)
            assertEquals(old,run.snapshot())
            assertEquals(listOf(boss),TrailBoss.entries.filter(run::unlocked))
            run.start(0,42)
            assertEquals(listOf(boss),TrailBoss.entries.filter(TrailRun(run.snapshot())::unlocked))
        }
        assertTrue(TrailBoss.entries.none(TrailRun()::unlocked))
    }

    @Test fun anOrdinaryBoutNeverBorrowsTheBossForItsBaseLevel(){
        for(boss in TrailBoss.entries){
            for(training in listOf(false,true)){
                assertNull(Fight(boss.level,training=training).bossLogic)
            }
            assertThrows(IllegalArgumentException::class.java){Fight(1,freeBoss=boss)}
            val node=TrailNode(4,1,TrailKind.BOSS,boss.level,99,boss)
            val ticket=TrailMatch(node,TrailBuild(emptySet()),100,0)
            assertThrows(IllegalArgumentException::class.java){Fight(boss.level,trail=ticket,freeBoss=boss)}
        }
    }

    private fun rematch(boss:TrailBoss,training:Boolean):Fight =
        Fight(boss.level,seed=77,training=training,readRings=true,freeBoss=boss).apply{
            step(bout.intro,idle)
            assertEquals(boss,bossLogic?.kind)
            assertNull(trail)
            assertNull(power)
            assertEquals(0f,foeShield,0f)
        }

    @Test fun practiceUsesTheBossVolleyButLeavesHealthAndTimeUntouched(){
        for(boss in TrailBoss.entries){
            val f=rematch(boss,true)
            val hp=f.enemyHp
            val clock=f.time
            var shown=false
            for(i in 0 until 900){
                f.step(.02f,if(i<16)Controls(listOf(Strike(Punch.CHARGE,Part.BELLY,true))) else idle)
                if(f.qte>0f && f.bossLogic?.signal!=null)shown=true
            }
            assertTrue("$boss missing opening",shown)
            assertTrue(f.hits>0)
            assertEquals(hp,f.enemyHp,0f)
            assertEquals(100f,f.hp,0f)
            assertEquals(clock,f.time,0f)
            assertFalse(f.resolved)
        }
    }

    @Test fun forcedSurgeAndMissDamageWorkWithoutARunTicket(){
        val run=TrailRun().apply{start(0,42);select(choices.first().lane)}
        val initial=run.snapshot()
        for(boss in TrailBoss.entries){
            val f=rematch(boss,false)
            var ultimate:BossSurge?=null
            var before=0f
            for(frame in 1..5000){
                if(f.resolved)break
                val surge=f.surge
                when{
                    surge!=null -> {
                        if(ultimate==null){
                            assertEquals(boss,surge.kind)
                            assertEquals(f.maxEnemyHp*.30f,f.enemyHp,.001f)
                            before=f.hp
                            ultimate=surge
                        }
                        assertSame(ultimate,surge)
                        f.step(.02f,idle)
                        if(f.surge==null)assertEquals(before-36f,f.hp,.001f)
                    }
                    f.follow!=Follow.NONE || f.flight>0f -> f.step(.1f,idle)
                    f.qte>0f -> f.step(.02f,f.defendCurrentCue())
                    else -> f.step(.02f,Controls(listOf(Strike(Punch.CHARGE,Part.BELLY,
                        f.hits%2==0,guardAtContact=false))))
                }
            }
            assertTrue("$boss hp=${f.hp} enemy=${f.enemyHp}",f.resolved && f.won)
            assertTrue(requireNotNull(ultimate).done)
            assertEquals(0,f.stars)
            run.finish(f)
            run.creditFinalHits(f)
            assertEquals(initial,run.snapshot())
            assertFalse(run.unlocked(boss))
        }
    }
}
