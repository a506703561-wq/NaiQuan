package dev.naiquan

import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.hypot
import org.junit.Assert.*
import org.junit.Test

class CoachPanelTest {
    @Test fun lessonsAndDrillsUseFrontPanelButRegularMatchesKeepTheirHud(){
        assertTrue(Fight(0).usesCoachPanel)
        for(skill in GymSkill.entries)assertTrue(Fight(skill.debut,training=true).usesCoachPanel)
        for(level in 1..22)assertFalse(Fight(level).usesCoachPanel)
    }

    @Test fun viewSizeAndElevationStayBoundedWhileDucking(){
        for(cm in 35..85)for(drop in listOf(-.12f,0f,.04f,.30f,.52f)){
            val reach=cm/100f
            val z=CoachPanel.depth(reach)
            val y=CoachPanel.rise(z,reach,drop)
            val distance=hypot(z,y)
            assertTrue(distance in .48f.. .78f)
            val elevation=Math.toDegrees(atan2(y,z).toDouble())
            assertTrue(elevation in 23.0..29.0)
            val span=2*Math.toDegrees(atan(CoachPanel.width(z,y)/distance/2).toDouble())
            assertTrue(span in 35.0..36.0)
        }
    }

    @Test fun lowerEdgeClearsTheForegroundAtShortAndTypicalReach(){
        // 720dp wide. 84dp strip + 31dp cue + 10dp timer + 46dp gaps and margins.
        // Reference elevations for the foremost part of the lunging egg model
        // (standing eye height 1.77 m, 8.5 cm lunge).
        for((reach,obstacle) in listOf(.35f to 23.1,.40f to 15.9,.58f to 1.1)){
            val z=CoachPanel.depth(reach)
            val y=CoachPanel.rise(z,reach,0f)
            val halfHeight=CoachPanel.width(z,y)*171f/720f/2f
            val lowerEdge=atan2(y,z)-atan2(halfHeight,hypot(z,y))
            assertTrue(Math.toDegrees(lowerEdge.toDouble())>maxOf(18.0,obstacle))
        }
    }
}
