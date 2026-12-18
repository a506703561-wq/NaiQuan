package dev.naiquan

import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3 as V
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.tan

class SurgePromptTest {
    @Test fun noActiveMarkerDuringRetreatWindupOrAfterKnockout(){
        for(kind in TrailBoss.entries){
            val s=BossSurge(kind,withRetreat=true)
            assertTrue(s.retreating)
            assertNull(s.activePrompt)
            assertEquals("后撤蓄势",s.surgeAction())
            assertEquals(s.windup+s.retreatDuration,s.surgeDeadline,.001f)
            s.step(s.retreatDuration+s.windup-.04f,Controls())
            assertFalse(s.retreating)
            assertNull(s.activePrompt)
            s.step(.06f,Controls())
            assertNotNull(s.activePrompt)
            s.depleted=true
            assertNull(s.activePrompt)
        }
    }

    @Test fun eachDodgeIsOneDirectionAndOnlyTheTenScoredWindowsHaveMarkers(){
        for(first in listOf(-1,1))for(perfect in listOf(false,true)){
            val s=BossSurge(TrailBoss.RIFT,first)
            s.step(RiftTiming.FIRST_CUT,Controls())
            assertNull(s.activePrompt)
            s.step(s.windup-s.age+.002f,Controls())
            repeat(10){i->
                val prompt=requireNotNull(s.activePrompt)
                val side=s.dodgeAt(i)
                assertEquals(side,prompt.side)
                assertEquals(i==2 || i==7,prompt==SurgePrompt.DUCK)
                assertFalse(prompt.shieldAt(-1) || prompt.shieldAt(1))
                s.step(s.interval,if(perfect)Controls(leanSide=side,duck=side==0) else Controls())
            }
            assertEquals(perfect,s.passed)
            assertNull(s.activePrompt)
            assertFalse(s.clearCenter)
            s.step(RiftTiming.STRIKE,Controls())
            assertTrue(s.clearCenter)
            assertNull(s.activePrompt)
        }
    }

    @Test fun randomGuardLightsExactlyTheScoredHandsEvenAfterAMiss(){
        for(seed in 0..15){
            val s=BossSurge(TrailBoss.ORBIT,seed=seed)
            s.step(s.windup,Controls())
            repeat(10){i->
                val prompt=requireNotNull(s.activePrompt)
                val mask=(if(prompt.shieldAt(-1))1 else 0) or (if(prompt.shieldAt(1))2 else 0)
                assertEquals(s.guardHands(i),mask)
                s.step(.2f,Controls(tracked=false))
                assertEquals(prompt,s.activePrompt)
                s.step(s.interval,Controls())
            }
            assertEquals(10,s.misses)
            assertNull(s.activePrompt)
        }
    }

    @Test fun rapidStaysOnForTheWholeDuelWithoutAimingOrIntroducingABlock(){
        val s=BossSurge(TrailBoss.ECHO)
        s.step(s.windup,Controls())
        for(i in 0 until s.beats){
            assertEquals(SurgePrompt.RAPID,s.activePrompt)
            assertEquals(Guard.NONE,s.activePrompt?.guard)
            val hand=i%2==0
            s.step(EchoTiming.DRIVE,Controls(listOf(Strike(Punch.JAB,Part.CHEST,hand))))
            assertEquals(i+1,s.successes)
        }
        assertTrue(s.passed)
        assertNull(s.activePrompt)
    }

    private data class Mark(val mesh:String,val slot:String,val at:V,val turn:Quat,val size:Float)
    private val marks=mutableListOf<Mark>()
    private var bursts=0
    private val artist=BattleMarkers(
        {mesh,name,at,turn,k->marks.add(Mark(mesh,name,at,turn,k))},
        {_,_,_,_->bursts++}
    )

    private fun render(s:BossSurge){
        marks.clear()
        artist.cast(s,V(0f,0f,0f),Quat(0f,0f,0f,1f),.30f,1f)
    }

    @Test fun shrineUsesTheOrdinaryDodgeRingWithOnlyTheScoredDirectionLit(){
        val s=BossSurge(TrailBoss.RIFT)
        render(s)
        assertTrue(marks.isEmpty())
        s.step(s.windup,Controls())
        repeat(10){i->
            val side=s.dodgeAt(i)
            val start=bursts
            render(s)
            assertEquals(listOf("read_duck","read_evade_outer"),marks.map{it.mesh})
            assertEquals(start+2,bursts)
            val rim=marks[1].size
            val arrow=marks.first().turn.rotateVector(V(0f,-1f,0f))
            if(side==0)assertTrue(arrow.y<-.95f) else assertTrue(arrow.x*side>.95f)
            render(s)
            assertEquals(start+2,bursts)
            s.step(.70f,Controls(leanSide=side,duck=side==0))
            render(s)
            assertTrue(marks[1].size<rim)
            assertTrue(marks.single{it.mesh=="read_ready"}.at.y>marks.first().at.y)
            assertEquals(start+4,bursts)
            s.step(s.surgeDeadline,Controls())
        }
        render(s)
        assertTrue(marks.isEmpty())
    }

    @Test fun everyOrbitGuardHasTheSameShieldHeldAndParryMeshesAsCombat(){
        val s=BossSurge(TrailBoss.ORBIT)
        s.step(s.windup,Controls())
        repeat(10){i->
            val side=s.guardAt(i)
            val sides=listOf(-1,1).filter{side==0 || side==it}
            render(s)
            assertEquals(sides.map{"shield$it"},marks.filter{it.mesh=="shield"}.map{it.slot})
            assertEquals(sides.size,marks.count{it.mesh=="aqua"})
            val pose=Controls(leftGuard=side<=0,rightGuard=side>=0)
            s.step(.13f,pose)
            render(s)
            assertEquals(sides.size,marks.count{it.mesh=="pearl"})
            assertEquals(sides.size,marks.count{it.slot.startsWith("guardReady")})
            s.step(.51f,pose)
            render(s)
            assertEquals(sides.size,marks.count{it.mesh=="gold"})
            assertEquals(sides.size*2,marks.count{it.slot.startsWith("parry")})
            s.step(s.surgeDeadline,pose)
        }
        assertTrue(s.passed)
        render(s)
        assertTrue(marks.isEmpty())
    }

    @Test fun echoCyclesTheOrdinarySixWedgesOnlyForAcceptedHitsAndStopsOnTheLast(){
        val s=BossSurge(TrailBoss.ECHO)
        s.step(s.windup,Controls())
        render(s)
        assertEquals(6,marks.count{it.mesh=="rush_slice_red"})
        val strike=Controls(listOf(Strike(Punch.JAB,Part.CHEST,true)))
        repeat(s.beats-1){i->
            s.step(EchoTiming.DRIVE-.13f,strike)
            render(s)
            assertEquals(1,marks.count{it.mesh=="rush_slice_flash"})
            assertEquals(1,marks.count{it.mesh=="rush_orbit"})
            assertFalse(marks.any{it.mesh=="rush_lock"})
            s.step(.13f,Controls())
            render(s)
            assertEquals(1+i%6,marks.count{it.mesh=="rush_slice_gold"})
            assertEquals(5-i%6,marks.count{it.mesh=="rush_slice_red"})
        }
        s.step(EchoTiming.DRIVE,strike)
        assertTrue(s.passed)
        render(s)
        assertTrue(marks.isEmpty())
    }

    @Test fun nearMarkersFitBetweenTheStatusRailsAndBelowTheCountdown(){
        val edge=tan(BattleLayout.OFFSET-BattleLayout.WIDTH*.5f)
        // Bounds include the raised facets in the actual arena meshes.
        val evade=(.111f+.099f)*1.057f
        val shield=.110f*SurgeGuideLayout.SHIELD_SCALE*1.225f
        val rush=(.097f+.035f+.029f)*SurgeGuideLayout.RUSH_SCALE*1.046f
        assertTrue(evade<edge)
        assertTrue(SurgeGuideLayout.SHIELD_X+shield<edge)
        assertTrue(maxOf(rush,SurgeGuideLayout.WIDTH*.5f)<edge)
        assertTrue(SurgeGuideLayout.DEPTH+.04f<SurgeGuideLayout.FX_NEAR)
        for(kind in TrailBoss.entries){
            val radius=when(kind){
                TrailBoss.RIFT->maxOf(evade,.111f*(2.48f+.48f*.684f))
                TrailBoss.ORBIT->shield
                TrailBoss.ECHO->rush
            }
            val halfHeight=SurgeGuideLayout.WIDTH*170/720*.5f
            assertTrue(SurgeGuideLayout.symbolDrop(kind)+SurgeGuideLayout.RISE>radius+halfHeight)
        }
    }
}
