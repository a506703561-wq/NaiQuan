package dev.naiquan

import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class SharedHugTest {
    @Test fun allSchoolsKeepTheirFirstMoveAndMixSpacedTwoSidedCalls(){
        for(form in 1..11){
            val level=Campaign.levels.first{it.id>0 && it.form==form}.id
            val firstHugs=mutableSetOf<Int>()
            repeat(12){seed->
                val ai=Opponent(Random(seed),level,hugSeed=seed)
                val calls=RingSequence(seed)
                val original=RingSequence(seed)
                var ordinary=0
                var gap=0
                var hugs=0
                repeat(40){
                    val t=ai.attack(form)
                    ai.announced(t)
                    val color=calls.choose(level,t,domain=false,canHit=true)
                    if(t.randomHug){
                        if(hugs++==0){
                            firstHugs.add(ordinary)
                            assertTrue(ordinary >= (if(level==1)4 else 2))
                        }
                        assertTrue("form=$form gap=$gap",gap in 2..9)
                        gap=0
                        assertEquals(Guard.BOTH,t.guard)
                        assertEquals(Dodge.DUCK,t.dodge)
                        assertEquals(ReadRing.EVADE,color)
                        assertEquals(0,t.violetBeat)
                        assertTrue(t.label.contains("抱"))
                    }else{
                        // The normal ring sequence and school pattern both resume.
                        assertEquals(original.choose(level,t,false,true),color)
                        assertNotEquals(Guard.BOTH,t.guard)
                        if(form==7)assertEquals(ordinary%2==0,t.guard==Guard.FRONT)
                        if(form==11){
                            assertEquals(1,t.violetBeat)
                            val second=ai.nextViolet(t)
                            ai.announced(second)
                            ai.announced(ai.nextViolet(second))
                        }
                        gap++
                        ordinary++
                    }
                }
                assertTrue("form=$form hugs=$hugs",hugs>0)
            }
            assertTrue("form=$form fixed first hug",firstHugs.size>1)
        }
    }

    @Test fun theOriginalHugsKeepTheirGoalsAndFlankRules(){
        for(level in listOf(13,17)){
            val ai=Opponent(Random(17),level)
            val calls=RingSequence(17)
            repeat(16){
                val t=ai.attack(12)
                ai.announced(t)
                assertTrue(t.hug && !t.randomHug)
                if(level==17)assertTrue(t.open==Part.LEFT || t.open==Part.RIGHT)
                else assertEquals(Part.BELLY,t.open)
                val color=calls.choose(level,t,false,true)
                assertEquals(ReadRing.EVADE,color)
            }
        }
    }

    @Test fun coiledFormAndItsImitationNeverAskForTightFrontalCover(){
        for(level in listOf(4,11,22)){
            val ai=Opponent(Random(42),level,hugSeed=42)
            val seen=mutableSetOf<Guard>()
            repeat(40){
                val ordinary=ai.attack(3)
                ai.announced(ordinary)
                seen.add(ordinary.guard)
                assertNotEquals(Guard.FRONT,ordinary.guard)
                for(t in listOf(ai.attack(3,rope=true),ai.attack(3,rage=true),ai.attack(3,domain=true))){
                    assertTrue(t.guard==Guard.LEFT || t.guard==Guard.RIGHT)
                    assertEquals(Dodge.LEAN,t.dodge)
                    assertFalse(t.randomHug)
                }
            }
            assertEquals(setOf(Guard.LEFT,Guard.RIGHT,Guard.BOTH),seen)
        }
    }

    @Test fun practiceAndScriptedVolleysNeverRollAnExtraHug(){
        val practice=Opponent(Random(23),4,allowHugs=false)
        val ai=Opponent(Random(77),21,hugSeed=77)
        repeat(40){
            assertFalse(practice.attack(3).randomHug)
            val ordinary=ai.attack(6)
            ai.announced(ordinary)
            for(form in listOf(6,10,11)){
                val t=ai.attack(form,domain=true)
                assertFalse(t.randomHug)
                assertEquals(if(form==11)1 else 0,t.violetBeat)
            }
            assertTrue(ai.ultimate().ultimate)
        }
    }

    @Test fun learnedOpenersStillShowTheChosenTechnique(){
        val ai=Opponent(Random(91),22,hugSeed=91)
        val habits=IntArray(16).apply{this[Punch.JAB.habitSlot]=30;this[8]=25}
        var coiled=false
        repeat(80){
            val form=ai.learn(habits)
            val first=ai.attack(form)
            ai.announced(first)
            assertFalse(first.randomHug)
            if(form==3){
                coiled=true
                assertTrue(first.guard==Guard.LEFT || first.guard==Guard.RIGHT)
            }
            ai.announced(ai.attack(form))
        }
        assertTrue(coiled)
    }

    private fun incomingHug(rings:Boolean):Fight{
        val f=Fight(2,seed=77,readRings=rings)
        f.step(f.bout.intro,Controls())
        repeat(3000){
            if(f.guard==Guard.BOTH && f.qte>0f)return f
            f.step(.02f,f.defendCurrentCue())
        }
        error("No shared hug in level 2, rings=$rings")
    }

    @Test fun sharedHugsAskForADuckAndOnlyClassicAllowsGuardingInstead(){
        for(rings in listOf(false,true)){
            for(input in listOf(Controls(leftGuard=true),Controls(rightGuard=true),
                Controls(leftGuard=true,rightGuard=true),Controls(duck=true))){
                val f=incomingHug(rings)
                assertEquals(if(rings)ReadRing.EVADE else null,f.readRing)
                assertEquals(Dodge.DUCK,f.dodge)
                if(rings)assertTrue(f.readCommand.startsWith("黄圈"))
                val before=f.playerHurtId
                val blocks=f.playerBlockId
                f.step(f.qte-.15f,Controls())
                f.step(f.qte,input)
                val both=input.leftGuard && input.rightGuard
                val defended=input.duck || !rings && both
                assertEquals(if(defended)before else before+1,f.playerHurtId)
                assertEquals(if(!rings && both)blocks+1 else blocks,f.playerBlockId)
                assertEquals(defended,f.lastPerfect)
            }
        }
    }
}
