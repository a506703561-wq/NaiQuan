package dev.naiquan

import org.junit.Assert.*
import org.junit.Test

class FreeRosterTest {
    @Test fun eachOrdinaryCardStillLeadsToItsOwnGallerySparringPartner(){
        val partners=Campaign.mainIds.map{sparringBout(Campaign[it].form)}
        assertEquals(12,partners.map{it.form}.distinct().size)
        assertEquals(1,partners.first().id)
        assertEquals(Campaign.mainIds,partners.map{Campaign.mainId(it.id)})
        for(bout in partners)assertNull(Fight(bout.id,training=true).bossLogic)
    }

    @Test fun freeBossKeepsItsIdentityFromIntroThroughCombatInBothModes(){
        for(boss in TrailBoss.entries){
            val ordinary=Fight(boss.level)
            assertEquals(Campaign[boss.level].name,ordinary.rivalName())
            for(mode in listOf(Mode.FREE,Mode.TRAIN)){
                val practice=mode==Mode.TRAIN
                val f=Fight(boss.level,seed=77,training=practice,freeBoss=boss)
                assertEquals(boss.label,f.rivalName())
                assertEquals(if(practice)"陪练" else "首领",f.rivalState(mode,0))
                f.step(f.bout.intro,Controls())
                assertEquals(Phase.FIGHT,f.phase)
                assertEquals(boss.label,f.rivalName())
                assertNotEquals(ordinary.rivalName(),f.rivalName())
                if(practice)assertEquals("不限时",f.vitalClock())
            }
            assertFalse(boss.sparringTip.contains("半血"))
            assertFalse(boss.sparringTip.contains("30%"))
        }
    }
}
