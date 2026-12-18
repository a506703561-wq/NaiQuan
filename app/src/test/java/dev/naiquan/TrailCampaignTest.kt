package dev.naiquan

import kotlin.math.ceil
import org.junit.Assert.*
import org.junit.Test

/** No setter shortcuts: every encounter, loss, payout and final clear goes
 * through the public fight controls and the run's one-use match ticket. */
class TrailCampaignTest {
    private val idle=Controls()

    internal fun fight(m:TrailMatch,play:Boolean=true):Fight {
        val f=Fight(m.node.level,seed=m.seed,readRings=true,trail=m)
        f.step(f.bout.intro,idle)
        assertEquals(m.hp.toFloat(),f.hp,0f)
        assertEquals(m.build.maxHp,f.maxHp)
        assertEquals(m.maxEnemyHp,f.maxEnemyHp,0f)
        assertEquals(m.maxEnemyHp,f.enemyHp,0f)
        assertEquals(m.foeShield,f.foeShield,0f)
        val startingShield=if(m.rank<0)m.build.startShield else m.stats.totalShield
        assertEquals(startingShield.toFloat(),requireNotNull(f.power).shield,0f)
        assertEquals(m.boss,f.bossLogic?.kind)
        var ready=23
        var blows=0
        var answered:BossSurge?=null
        val kinds=listOf(Punch.CHARGE,Punch.CROSS,Punch.UPPER,Punch.HOOK)
        for(frame in 1..15000){
            if(f.resolved)break
            val left=blows%2==0
            val surge=f.surge
            val input=when{
                !play->idle
                surge!=null->{
                    if(answered==null)answered=surge else assertSame(answered,surge)
                    when{
                        surge.settling || surge.releaseAge<0f->idle
                        surge.kind==TrailBoss.RIFT->Controls(duck=surge.side==0,lean=surge.side!=0,leanSide=surge.side)
                        surge.kind==TrailBoss.ORBIT->Controls(leftGuard=surge.guardSide<=0,rightGuard=surge.guardSide>=0)
                        frame<ready->idle
                        else->Controls(listOf(Strike(if(left)Punch.JAB else Punch.CROSS,Part.CHEST,left)))
                    }
                }
                f.follow!=Follow.NONE->when{
                    !f.followReady || frame<ready->idle
                    f.follow==Follow.RUSH->Controls(listOf(Strike(Punch.JAB,f.ring,left,ring=f.ringIndex)))
                    f.follow==Follow.SEQUENCE->Controls(listOf(Strike(requireNotNull(f.nextPunch),
                        Part.CHEST,requireNotNull(f.nextLeft))))
                    f.followLeft<=2.3f->Controls(listOf(Strike(Punch.CHARGE,f.ring,left,targetHit=true)))
                    else->idle
                }
                f.qte>0f->when{
                    f.readRing==ReadRing.HIT && (frame<ready || f.window-f.qte<.40f)->idle
                    f.readRing!=ReadRing.HIT && f.qte>.21f->idle
                    f.readRing==ReadRing.HIT->Controls(listOf(Strike(Punch.JAB, requireNotNull(f.readPart), left)))
                    else->f.defendCurrentCue()
                }
                frame<ready || f.flight>0f || f.transforming || !f.canDefend->idle
                else->{
                    val part=f.opening ?: f.weakPhaseTarget ?: f.weak ?: f.bout.base
                    val punch=f.counterPunch ?: kinds[blows%kinds.size]
                    Controls(listOf(Strike(punch,part,left)))
                }
            }
            if(input.strikes.isNotEmpty()){
                blows++
                ready=frame+if(surge!=null)14 else when(f.follow){
                    Follow.RUSH->11
                    Follow.SEQUENCE->19
                    else->29
                }
            }
            f.step(.02f,input)
        }
        val detail="node=${m.node} hp=${f.hp} enemy=${f.enemyHp} time=${f.time} result=${f.resultReason}"
        assertTrue(detail,f.resolved)
        assertEquals(detail,play,f.won)
        if(play && m.boss!=null){
            assertEquals(detail,m.boss,answered?.kind)
            assertTrue(detail,answered?.passed==true)
        }else assertNull(detail,answered)
        return f
    }

    private fun first(d:TrailDifficulty)=TrailRun().apply{
        start(0,seed=77,difficulty=d)
        select(choices.single{it.kind==TrailKind.FIGHT}.lane)
    }

    @Test fun finishRejectsPrematureStaleAndDuplicateTickets(){
        val run=first(TrailDifficulty.NORMAL)
        val m=requireNotNull(run.match)
        val before=run.snapshot()
        run.finish(Fight(m.node.level,seed=m.seed,readRings=true,trail=m))
        run.leave()
        assertEquals(before,run.snapshot())
        val completed=fight(m)
        val resumed=TrailRun(before)
        resumed.finish(completed)
        assertEquals(before,resumed.snapshot())
        run.finish(completed)
        assertEquals(TrailStage.REWARD,run.stage)
        assertNull(run.match)
        assertEquals(1,run.wins)
        assertEquals(completed.score,run.score)
        val reward=run.snapshot()
        run.finish(completed)
        assertEquals(reward,run.snapshot())
        val saved=TrailRun(reward)
        assertEquals(run.offers,saved.offers)
        val gold=saved.gold
        saved.leave()
        saved.leave()
        saved.finish(completed)
        assertEquals(gold+5,saved.gold)
        assertEquals(1,saved.depth)
        assertTrue(saved.offers.isEmpty())
    }

    @Test fun lossClosesTheEncounterAndAReopenedRunCannotClaimItsLoot(){
        val run=first(TrailDifficulty.CRISIS)
        val gold=run.gold
        val loss=fight(requireNotNull(run.match),play=false)
        run.finish(loss)
        val saved=TrailRun(run.snapshot())
        saved.finish(loss)
        saved.leave()
        saved.take(0)
        assertEquals(TrailStage.LOST,saved.stage)
        assertNull(saved.match)
        assertEquals(gold,saved.gold)
        assertEquals(0,saved.wins)
        assertTrue(saved.offers.isEmpty())
        assertTrue(TrailBoss.entries.none{saved.cleared(TrailDifficulty.CRISIS,it)})
        assertTrue(TrailBoss.entries.none(saved::unlocked))
        saved.abandon()
        saved.start(1,seed=81,difficulty=TrailDifficulty.NORMAL)
        assertEquals(TrailStage.MAP,saved.stage)
        assertEquals(0,saved.depth)
        assertEquals(saved.build.maxHp,saved.hp)
        assertEquals(TrailKits.kits[1],saved.active)
    }

    @Test fun sameEncounterAppliesTheDifficultyBeforeCombat(){
        val normal=requireNotNull(first(TrailDifficulty.NORMAL).match)
        val crisis=requireNotNull(first(TrailDifficulty.CRISIS).match)
        assertEquals(normal.maxEnemyHp*1.20f,crisis.maxEnemyHp,.51f)
        assertEquals(normal.enemyScale*1.25f,crisis.enemyScale,.001f)
        assertEquals(0f,crisis.foeShield,0f)
    }

    private fun pick(r:TrailRun,family:TrailSet){
        val buying=r.node?.kind==TrailKind.SHOP
        val item=r.offers.filter{!buying || r.price(it)<=r.gold}.maxByOrNull{
            (if(it.set==family)8 else 0)+(if(it.slot==TrailSlot.BOON)4 else 0)+it.rarity.ordinal
        } ?: return
        val old=r.armed(item.slot)
        r.take(r.offers.indexOf(item))
        // Retain the starter synergy when a random offer would replace a
        // matching glove or cuirass with one from a different school.
        if(item.slot!=TrailSlot.BOON && item.set!=family && old!=null && old.set==family)r.equip(old)
    }

    private fun encounter(r:TrailRun,d:TrailDifficulty,family:TrailSet) {
        val m=requireNotNull(r.match)
        val context="difficulty=$d node=${m.node}"
        val extra=d==TrailDifficulty.CRISIS
        assertEquals(context,extra && m.node.kind!=TrailKind.FIGHT,m.foeShield>0f)
        val gold=r.gold
        val wins=r.wins
        assertTrue(context,m.build.count(family)>=2)
        val f=fight(m)
        r.finish(f)
        if(f.phase==Phase.BARRAGE){
            val before=r.score
            val coins=r.gold
            val drops=r.offers.toList()
            f.step(.018f,Controls(listOf(Strike(Punch.JAB,f.ring,true,ring=f.ringIndex))))
            r.creditFinalHits(f)
            r.creditFinalHits(f)
            assertEquals(context,before+10,r.score)
            assertEquals(context,r.score,TrailRun(r.snapshot()).score)
            assertEquals(context,coins,r.gold)
            assertEquals(context,drops,r.offers)
        }
        assertEquals(context,wins+1,r.wins)
        val remaining=ceil(f.hp).toInt()
        if(m.boss!=null){
            assertEquals(TrailStage.CLEAR,r.stage)
            assertEquals(context,gold,r.gold)
            assertEquals(context,remaining,r.hp)
            assertTrue(r.offers.isEmpty())
            val end=r.snapshot()
            r.finish(f)
            r.leave()
            assertEquals(end,r.snapshot())
        }else{
            val payout=(if(m.node.kind==TrailKind.ELITE)12 else 7)+m.build.goldAfter+(if(extra)3 else 0)
            val heal=6+m.build.healAfter
            assertEquals(context,gold+payout,r.gold)
            assertEquals(context,(remaining+heal).coerceAtMost(m.build.maxHp),r.hp)
            assertEquals(TrailStage.REWARD,r.stage)
            assertEquals(3,r.offers.distinct().size)
            assertTrue(r.offers.none{it in r.bag})
            pick(r,family)
        }
    }

    @Test fun allSixClearsAreIndependentAndOnlyTheCollectionSurvivesANewRoute(){
        val clears=mutableSetOf<Pair<TrailDifficulty,TrailBoss>>()
        val priority=listOf(TrailKind.CACHE,TrailKind.ELITE,TrailKind.SHOP,TrailKind.REST,
            TrailKind.FIGHT,TrailKind.EVENT,TrailKind.BOSS)
        var run=TrailRun()
        for(d in listOf(TrailDifficulty.NORMAL,TrailDifficulty.CRISIS))for(boss in TrailBoss.entries){
            val kit=boss.ordinal
            val family=TrailKits.kits[kit].first().set
            val seed=(0..127).first{candidate->
                TrailRun().apply{start(kit,candidate,difficulty=d)}.map.finalBoss==boss
            }
            run.start(kit,seed,difficulty=d)
            assertEquals(TrailKits.kits[kit],run.active)
            assertEquals(0,run.wins)
            assertEquals(0,run.score)
            assertFalse(run.cleared(d,boss))
            for(depth in 0 until TrailMap.DEPTHS){
                assertEquals(TrailStage.MAP,run.stage)
                assertEquals(depth,run.depth)
                val n=run.choices.minBy{priority.indexOf(it.kind)}
                if(depth==4 || depth==9)assertEquals(TrailKind.ELITE,n.kind)
                if(depth==14)assertEquals(boss,n.boss) else assertNull(n.boss)
                run.select(n.lane)
                if(n.boss!=null)assertEquals(clears.any{it.second==boss},run.unlocked(boss))
                val pending=run.snapshot()
                run=TrailRun(pending)
                assertEquals(pending,run.snapshot())
                assertEquals(n,run.node)
                when(n.kind){
                    TrailKind.EVENT->run.decide(requireNotNull(run.event).options.indexOfFirst{it.available(run.hp,run.gold)})
                    TrailKind.REST->run.decide(0)
                    TrailKind.SHOP->{pick(run,family);run.leave()}
                    TrailKind.CACHE->pick(run,family)
                    else->encounter(run,d,family)
                }
                assertEquals(depth+1,run.history.size)
                assertEquals(depth==14,run.cleared(d,boss))
            }
            assertTrue(run.wins>=6)
            assertTrue(run.score>0)
            assertTrue(run.bag.size>TrailKits.kits[kit].size)
            assertTrue(run.unlocked(boss))
            assertEquals(TrailStage.CLEAR,TrailRun(run.snapshot()).stage)
            println("difficulty=$d boss=$boss seed=$seed wins=${run.wins} hp=${run.hp} build=${run.build.synergy}")
            clears.add(d to boss)
            run.abandon()
            run=TrailRun(run.snapshot())
            assertTrue(run.bag.isEmpty())
            for(mode in listOf(TrailDifficulty.NORMAL,TrailDifficulty.CRISIS))for(kind in TrailBoss.entries){
                assertEquals("$mode/$kind",(mode to kind) in clears,run.cleared(mode,kind))
                assertEquals(clears.any{it.second==kind},run.unlocked(kind))
            }
        }
        assertEquals(6,clears.size)
    }
}
