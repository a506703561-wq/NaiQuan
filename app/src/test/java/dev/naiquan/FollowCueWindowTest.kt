package dev.naiquan

import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class FollowCueWindowTest {
    @Test fun eachNewArrowGetsTwoSecondsButTheSameArrowDoesNotRefresh() {
        val run=FollowUp()
        run.begin(Follow.SEQUENCE,21,false,null,setOf(Punch.CROSS),Random(4))
        run.tick(.35f)
        for(i in 0..2) {
            val side=requireNotNull(run.hand)
            run.tick(run.left-.15f)
            val hit=Strike(if(side)Punch.JAB else Punch.CROSS,Part.CHEST,side)
            assertFalse(run.accept(hit.copy(left=!side),emptyList()))
            assertEquals(.15f,run.left,.001f)
            assertTrue(run.accept(hit,emptyList()))
            assertEquals(i+1,run.hits)
            if(i<2)assertEquals(2f,run.left,.001f)
        }
        run.begin(Follow.SEQUENCE,21,false,null,setOf(Punch.CROSS),Random(4))
        run.tick(.35f)
        assertEquals(3f,run.left,.001f)
        run.tick(.2f)
        assertTrue(run.accept(Strike(Punch.RAPID,Part.CHEST,requireNotNull(run.hand)),emptyList()))
        assertEquals(2.8f,run.left,.001f)
        run.tick(2.8f)
        assertTrue(run.expired(false))
    }

    @Test fun oppositeHandInTheSameFrameCannotHideOrDoubleScoreTheNamedGlove() {
        for(pair in listOf(false,true)){
            val f=Fight(21,seed=14,training=true)
            f.drill("SEQUENCE")
            f.step(.35f,Controls())
            val hit=Strike(requireNotNull(f.nextPunch),Part.CHEST,requireNotNull(f.nextLeft))
            val wrong=hit.copy(left=!hit.left,heavy=true)
            val contacts=if(pair)listOf(wrong.pairedWith(hit)) else listOf(wrong,hit)
            val before=f.whiffId
            f.step(.02f,Controls(contacts))
            assertEquals(before,f.whiffId)
            assertEquals(1,f.followHits)
            assertEquals(10,f.score)
            assertEquals(hit.left,f.punchLeft)
            assertEquals(!hit.left,f.nextLeft)
        }
    }
}
