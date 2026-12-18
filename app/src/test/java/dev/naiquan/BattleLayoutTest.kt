package dev.naiquan

import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class BattleLayoutTest {
    @Test fun cardsStayOutsideTheCentralAimAndInsideTheViewAcrossQuickTurns() {
        val layout = BattleLayout()
        val half = atan(BattleLayout.WIDTH * .5f)
        for ((index, angle) in listOf(0f,.01f,1f,3.13f,-3.14f,-2.7f,-.8f).withIndex()) {
            layout.update(angle, .31f, 1.2f, .012f * index)
            val diff = layout.yaw - angle
            val offset = abs(atan2(sin(diff),cos(diff)))
            assertTrue(offset <= BattleLayout.LIMIT + .0001f)
            assertTrue(BattleLayout.OFFSET - half - offset > .25f)
            assertTrue(BattleLayout.OFFSET + half + offset < .72f)
            assertEquals(.366f, layout.pitch, .001f)
        }
    }

    @Test fun theIntroUsesTheSamePanelsAsCombatWithoutFollowingEveryRecoil() {
        val layout = BattleLayout()
        layout.update(.9f, .12f, 2.3f, 0f)
        assertEquals(.79f,layout.radius,.001f)
        layout.update(.9f, .12f, .71f, .011f)
        assertTrue(layout.radius in .55f.. .596f)
        layout.reset()
        layout.update(-.9f, -.2f, .51f, .023f)
        assertEquals(.55f,layout.radius,.001f)
        assertEquals(-.9f,layout.yaw,.001f)
        assertTrue(Phase.INTRO.hasSideVitals && Phase.FIGHT.hasSideVitals)
        assertTrue(Phase.BARRAGE.hasSideVitals && Phase.FINISH.hasSideVitals)
        assertFalse(Phase.VICTORY.hasSideVitals || Phase.RESULT.hasSideVitals)
    }
}
