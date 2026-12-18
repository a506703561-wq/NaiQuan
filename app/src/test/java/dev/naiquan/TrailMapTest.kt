package dev.naiquan

import org.junit.Assert.*
import org.junit.Test

class TrailMapTest {
    private fun TrailMap.board()=(0 until TrailMap.DEPTHS).flatMap(::row)

    @Test fun aSavedSeedRebuildsTheSameOffersRegardlessOfBrowsingOrder(){
        for(seed in listOf(Int.MIN_VALUE,-1,0,1,Int.MAX_VALUE)){
            val map=TrailMap(seed,0)
            val original=map.board()
            for(depth in 14 downTo 0)for(lane in -1..2)map.choices(depth,lane)
            assertEquals(original,map.board())
            assertEquals(original,TrailMap(seed,0).board())
            assertNotEquals(original,TrailMap(seed,1).board())
            assertTrue(map.row(-1).isEmpty())
            assertTrue(map.choices(15,1).isEmpty())
            assertTrue(map.choices(3,3).isEmpty())
        }
    }

    @Test fun allRoutesPassTwoEliteGatesAndReachTheSameFinalBoss(){
        val map=TrailMap(77,0)
        var paths=mapOf(-1 to 1)
        val bosses=mutableListOf<TrailBoss>()
        for(depth in 0..14){
            val row=map.row(depth)
            assertEquals(if(depth%5==4)listOf(1) else listOf(0,1,2),row.map{it.lane})
            assertTrue(row.all{it.depth==depth})
            val next=mutableMapOf<Int,Int>()
            for((lane,count) in paths){
                val options=map.choices(depth,lane)
                assertEquals(row.filter{depth%5==0 || kotlin.math.abs(it.lane-lane)<=1},options)
                for(node in options)next[node.lane]=next.getOrDefault(node.lane,0)+count
            }
            assertEquals(row.map{it.lane}.toSet(),next.keys)
            if(depth<10)assertNull(map.bossAt(depth))
            else assertEquals(map.finalBoss,map.bossAt(depth))
            if(depth==4 || depth==9){
                val elite=row.single()
                assertEquals(TrailKind.ELITE,elite.kind)
                assertNull(elite.boss)
                assertTrue(Campaign[elite.level].elite)
                assertEquals(depth/5+1,Campaign[elite.level].tier)
            }
            if(depth==14){
                assertEquals(TrailKind.BOSS,row.single().kind)
                assertEquals(map.finalBoss.level,row.single().level)
            }
            bosses.addAll(row.mapNotNull{it.boss})
            paths=next
        }
        assertNull(map.bossAt(15))
        assertEquals(listOf(map.finalBoss),bosses)
        assertEquals(41*41*41,paths.getValue(1))
    }

    @Test fun eachChapterHasOneRequiredBattleAndGivesBothOuterLanesAPreparationChoice(){
        for(seed in 0..95){
            val map=TrailMap(seed,0)
            for(start in listOf(0,5,10)){
                val rows=(start..start+3).map(map::row)
                val chapter=rows.flatten()
                assertEquals(TrailKind.entries.toSet()-TrailKind.BOSS-TrailKind.FORGE,chapter.map{it.kind}.toSet())
                val battle=rows.single{row->row.all{it.isFight}}
                assertEquals(2,battle.count{it.kind==TrailKind.FIGHT})
                assertEquals(1,battle.count{it.kind==TrailKind.ELITE})
                for(lane in 0..2){
                    assertTrue(map.choices(battle.first().depth,lane).any{it.kind==TrailKind.FIGHT})
                    assertTrue(map.choices(start+3,lane).any{it.kind==TrailKind.REST || it.kind==TrailKind.SHOP})
                }
                val enemyForms=(chapter+map.row(start+4)).filter{it.isFight}.map{Campaign[it.level].form}
                assertEquals(enemyForms.size,enemyForms.distinct().size)
            }
        }
    }

    @Test fun eventsDoNotRepeatWithinACycleAndEveryCampaignKitCanAppear(){
        val opponents=mutableSetOf<Int>()
        val bosses=mutableSetOf<TrailBoss>()
        val events=mutableSetOf<Int>()
        for(seed in 0..159){
            val map=TrailMap(seed,0)
            val board=map.board()
            assertEquals(39,board.size)
            assertEquals(listOf(map.finalBoss),board.mapNotNull{it.boss})
            assertEquals(14,board.single{it.kind==TrailKind.BOSS}.depth)
            bosses.add(map.finalBoss)
            val seen=mutableSetOf<Int>()
            for(node in board){
                assertTrue(node.roll>=0)
                if(node.kind==TrailKind.EVENT)assertTrue(seen.add(node.roll%TrailEvents.all.size))
                if(node.kind==TrailKind.BOSS)continue
                assertNull(node.boss)
                if(node.isFight){
                    assertEquals(node.kind==TrailKind.ELITE,Campaign[node.level].elite)
                    opponents.add(node.level)
                }else assertEquals(0,node.level)
            }
            events.addAll(seen)
        }
        assertEquals(TrailBoss.entries.toSet(),bosses)
        assertEquals((1..18).toSet(),opponents)
        assertEquals(TrailEvents.all.indices.toSet(),events)
    }
}
