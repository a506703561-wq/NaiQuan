package dev.naiquan

import org.junit.Assert.*
import org.junit.Test

/** Respond to the current tell. Release between beats, use a slip when
 * available, and time a parry only when a costly block could break guard. */
internal fun Fight.defendCurrentCue():Controls {
    if(qte<=0f || qte>.44f)return Controls()
    if(readRing==ReadRing.HIT)
        return Controls(listOf(Strike(Punch.JAB,requireNotNull(readPart),true)))
    if(dodge!=Dodge.NONE)
        return Controls(duck=dodge==Dodge.DUCK,lean=dodge==Dodge.LEAN)
    if(stamina<45f && qte>perfectWindow-.04f)return Controls()
    return when(guard){
        Guard.LEFT -> Controls(leftGuard=true)
        Guard.RIGHT -> Controls(rightGuard=true)
        else -> Controls(cover=true)
    }
}

class PhaseCoverageTest {
    @Test fun aDefensivePlayerCanOpenAndUseAWindowAcrossTheCampaign(){
        for(level in 1..22)for(seed in listOf(23,77)){
            val f=Fight(level,seed=seed)
            val idle=Controls()
            f.step(f.bout.intro,idle)
            val context="level=$level seed=$seed"
            var found=false
            var used=false
            var guarded=false
            var furyAttacks=0
            var returned=false
            for(frame in 1..3600){
                val before=f.mood
                val active=f.qte>0f
                val part=f.moodOpening
                if(before==Mood.WEAK && f.moodVisible && !active){
                    assertNotNull(context,part)
                    assertNotEquals(context,f.guardPart,part)
                    assertNotEquals(context,f.armorPart,part)
                    if(f.guardPart!=null)guarded=true
                    if(!used && f.guardPart!=null && f.canDefend){
                        val old=f.breakValue
                        val hp=f.enemyHp
                        f.step(.02f,Controls(listOf(Strike(Punch.JAB,part,true))))
                        assertFalse(context,f.hitBlocked)
                        assertTrue(context,f.enemyHp<hp)
                        if(old<75f)assertTrue("$context old=$old new=${f.breakValue}",f.breakValue>=old+14.99f)
                        used=true
                        continue
                    }
                }
                f.step(.02f,f.defendCurrentCue())
                if(!active && f.qte>0 && f.mood==Mood.ANGRY)furyAttacks++
                if(f.mood==Mood.WEAK)found=true
                if(found && f.mood==Mood.NORMAL){returned=true;break}
            }
            assertTrue("$context did not attack while angry",furyAttacks>0)
            assertTrue("$context weak=$found guard=$guarded used=$used returned=$returned",
                found && guarded && used && returned)
        }
    }

    @Test fun angryFlurriesFavorSlipsAndOnlyUsePlayableRings(){
        val f=Fight(1,seed=77,readRings=true)
        f.step(f.bout.intro,Controls())
        val calls=mutableListOf<ReadRing>()
        var last=-1
        for(frame in 1..2400){
            f.step(.02f,f.defendCurrentCue())
            if(f.mood==Mood.ANGRY && f.readRing!=null && last!=f.readId){
                val cue=requireNotNull(f.readRing)
                when(cue){
                    ReadRing.EVADE->assertNotEquals(Dodge.NONE,f.dodge)
                    ReadRing.HIT->assertNotNull(f.readPart)
                }
                calls.add(cue)
                last=f.readId
            }
            if(f.mood==Mood.WEAK)break
        }
        assertEquals(Mood.WEAK,f.mood)
        assertTrue(calls.toString(),calls.size>=Temperament[1].flurry)
        assertTrue(calls.toString(),calls.count{it==ReadRing.EVADE}>calls.size/2)
    }

    @Test fun aWeakSpotHeavyDropsTheGuardAndAllowsThreeMoreHitsInReach(){
        val f=Fight(1,seed=23)
        f.step(f.bout.intro,Controls())
        for(frame in 1..2400){
            f.step(.02f,f.defendCurrentCue())
            if(f.mood==Mood.WEAK && f.moodVisible && f.guardPart!=null)break
        }
        assertEquals(Mood.WEAK,f.mood)
        assertNotNull(f.guardPart)
        val exposed=requireNotNull(f.weak)
        val start=f.hits
        val launches=f.launches
        f.step(.02f,Controls(listOf(Strike(Punch.CROSS,exposed,false,heavy=true))))
        assertTrue(f.hitCritical)
        assertNull(f.guardPart)
        repeat(3){i->
            repeat(32){f.step(.02f,Controls())}
            assertEquals(Mood.WEAK,f.mood)
            assertNull(f.guardPart)
            assertEquals(0f,f.qte,0f)
            f.step(.02f,Controls(listOf(Strike(Punch.HOOK,Part.HEAD,i%2==0))))
            assertFalse(f.hitBlocked)
        }
        assertEquals(start+4,f.hits)
        assertEquals(launches,f.launches)
        assertTrue(f.combo.startsWith("摇头晃脑"))
    }
}
