package dev.naiquan

import org.junit.Assert.assertEquals
import org.junit.Test

class SoulGloveArtTest {
    @Test fun eachFinishHasItsOwnMeshAndImpactColor() {
        val gloves = SoulGlove.entries
        assertEquals(gloves.size, gloves.map { it.modelColor }.distinct().size)
        assertEquals(gloves.size, gloves.map { it.impactTint }.distinct().size)
        assertEquals(listOf(0, 1, 2, 3), listOf(SoulGlove.FIRE, SoulGlove.ICE,
            SoulGlove.PURPLE, SoulGlove.LEGEND).map { it.artId })
        assertEquals("coin", SoulGlove.GOLD.modelColor)
        assertEquals("gold", SoulGlove.LEGEND.modelColor)
    }

    @Test fun merchantDisplayNameSurvivesTheEntrance() {
        val node = TrailNode(2, 0, TrailKind.ELITE, 5, 32)
        val ticket = TrailMatch(node, TrailBuild(emptySet()), 79, 0, rank=0, master=true)
        val fight = Fight(5, seed=32, trail=ticket)
        assertEquals("蛙大师", fight.rivalName())
        fight.step(fight.bout.intro + .01f, Controls())
        assertEquals("蛙大师", fight.rivalName())
    }
}
