package dev.naiquan

import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

/** Three beats share one attack's cost. Drive every exchange through public hand poses. */
class VioletTest {
    private val idle = Controls()
    private val cover = Controls(cover = true)
    private val both = Controls(leftGuard = true, rightGuard = true)
    private val lean = Controls(lean = true)
    private val sides = setOf(Guard.LEFT, Guard.RIGHT)
    private fun hand(side: Guard) = when (side) {
        Guard.LEFT -> Controls(leftGuard = true)
        Guard.RIGHT -> Controls(rightGuard = true)
        else -> error("No single-hand direction for $side")
    }

    @Test fun everyVioletVariantUsesBothSidesAndKeepsItsOriginalCostAndFlags() {
        val variants = listOf<(Opponent) -> Threat>(
            { it.attack(11) }, { it.attack(11, domain = true) },
            { it.attack(11, rope = true) }, { it.attack(11, rage = true) }, { it.ultimate() }
        )
        for (create in variants) {
            val starts = mutableSetOf<Guard>()
            var repeatedSide = false
            for (seed in 0 until 64) {
                val ai = Opponent(Random(seed), 21)
                val first = create(ai)
                ai.announced(first)
                val second = ai.nextViolet(first)
                ai.announced(second)
                val third = ai.nextViolet(second)
                val attacks = listOf(first, second, third)
                assertEquals(listOf(1, 2, 3), attacks.map { it.violetBeat })
                assertEquals(sides, attacks.map { it.guard }.toSet())
                starts.add(first.guard)
                if (first.guard == second.guard) {
                    repeatedSide = true
                    assertNotEquals(second.guard, third.guard)
                }
                for (attack in attacks) {
                    assertEquals(first.guard, attack.violetFirst)
                    assertEquals(Dodge.NONE, attack.dodge)
                    assertEquals(first.rope, attack.rope)
                    assertEquals(first.rage, attack.rage)
                    assertEquals(first.ultimate, attack.ultimate)
                    assertEquals(when { first.rope -> 20; first.rage -> 30; else -> 40 }, attack.cost)
                }
            }
            assertEquals(sides, starts)
            assertTrue("Repeated sides must be possible before the last beat", repeatedSide)
        }
        val ai = Opponent(Random(77), 21)
        for (school in listOf(6, 10)) assertEquals(0, ai.attack(school, domain = true).violetBeat)
    }

    private fun Fight.until(input: Controls = idle, done: Fight.() -> Boolean) {
        repeat(1500) {
            if (done()) return
            step(.01f, input)
        }
        assertTrue("level=$level move=$move beat=$violetBeat qte=$qte hp=$hp energy=$domainEnergy", done())
    }

    // Use an actual mixed match to isolate the ordinary technique from the boss's domain.
    private val kit by lazy {
        val rng = Random(77)
        (1..1024).asSequence().map { ChaosRound.roll(null, 0, rng) }
            .first { it.school == 11 && it.bout.id in listOf(5, 11) }
    }

    @Test fun mixedMatchPreviewsMatchTheActualBorrowedOpenerInEachMode() {
        val rng = Random(77)
        val seen = mutableSetOf<Int>()
        for (seed in 0..511) {
            val round = ChaosRound.roll(null, 0, rng)
            if (!seen.add(round.school)) continue
            val move = round.attack(Opponent(Random(seed), round.bout.id), 0, 0)
            val rings = round.brief(readRings = true)
            val classic = round.brief(readRings = false)
            assertFalse(rings.contains("挡"))
            assertFalse(classic.contains("红圈") || classic.contains("黄圈"))
            if (move.violetBeat == 1) {
                assertTrue(rings.contains("红圈一拳打断"))
                assertTrue(classic.contains("格挡三拍"))
            } else {
                assertNotEquals(Dodge.NONE, move.dodge)
                assertTrue(classic.contains(move.dodge.label))
                assertTrue(rings.contains("黄圈" + move.dodge.label))
                assertEquals(!move.hug, rings.contains("红圈"))
            }
            if (seen.size == 9) break
        }
        assertEquals(setOf(2, 3, 4, 5, 6, 9, 10, 11, 12), seen)
    }

    private fun opening(seed: Int = 77, rings: Boolean = false) =
        Fight(kit.bout.id, seed = seed, chaos = kit, readRings = rings).apply {
            step(bout.intro, idle)
            until { qte > 0f }
            assertTrue(kit.borrowed(move))
            assertFalse(domain)
            if (rings) {
                assertEquals(ReadRing.HIT, readRing)
                assertEquals(0, violetBeat)
                assertEquals(0, violetCueId)
            } else assertBeat(1)
        }

    @Test fun eitherUnchargedHandInterruptsVioletWithoutStartingASecondBeat() {
        for (seed in 0..15) for (left in listOf(false, true)) {
            val f = opening(seed, rings = true)
            val id = f.readId
            val target = requireNotNull(f.readPart)
            f.step(.01f, Controls(listOf(Strike(Punch.JAB, target, left))))
            assertEquals(ReadRing.HIT, f.readSuccess)
            assertEquals(1, f.interrupts)
            assertEquals(0, f.violetBeat)
            assertEquals(0, f.violetCueId)
            assertEquals(id, f.readId)
            assertNull(f.readRing)
            assertEquals(0f, f.qte, 0f)
        }
    }

    @Test fun coveringInsteadOfHittingTheRedTargetTakesOneFullAttack() {
        val f = opening(rings = true)
        val hp = f.hp
        f.until(cover) { qte == 0f }
        assertEquals(24f * (1f + .04f * f.bout.tier) * .70f, hp - f.hp, .001f)
        assertEquals(0, f.playerBlockId)
        assertEquals(1, f.playerHurtId)
        assertEquals(0, f.violetBeat)
        assertEquals(0, f.violetCueId)
        assertNull(f.readRing)
    }

    private fun Fight.assertBeat(number: Int, ultimate: Boolean = false) {
        assertEquals(number, violetBeat)
        assertEquals(ultimate, ultimateIncoming)
        assertTrue(guard in sides)
        assertEquals(Dodge.NONE, dodge)
        val base = maxOf(bout.window, if (number == 1) 1.1f else .95f)
        assertEquals(base + (if (level == 21) .10f else 0f), window, .0001f)
        assertEquals(.30f, perfectWindow, 0f)
        assertEquals(window, qte, .0001f)
        assertNull(readRing)
        assertNull(readPart)
    }

    /** Once the first beat resolves the next one is already visible, with no idle frame. */
    private fun Fight.respond(input: Controls, perfect: Boolean = false) {
        val current = violetBeat
        assertTrue(current in 1..3)
        val start = if (perfect) .16f else .46f
        until { qte <= start }
        until(input) { violetBeat != current }
    }

    @Test fun matchingHandAndBothFallbackGuardsShareOneAttacksDamageAndStamina() {
        for (fallback in listOf(null, cover, both)) {
            val f = opening()
            val hp = f.hp
            val id = f.readId
            val cue = f.violetCueId
            val blocks = f.playerBlockId
            for (beat in 1..3) {
                f.assertBeat(beat)
                assertEquals(cue + beat - 1, f.violetCueId)
                assertEquals(id, f.readId)
                val input = fallback ?: hand(f.guard)
                f.until { qte <= .46f }
                f.until(input) { qte <= .02f }
                val before = f.stamina
                val last = f.qte
                val success = f.readSuccessId
                val previous = f.hp
                f.step(last, input)
                // Holding a guard costs another 10/s, or 20/s for tight cover,
                // on the half-speed attack clock. Isolate only the impact.
                val heldCost = last * .5f * (if (input.cover) 20f else 10f)
                assertEquals(40f / 3, before - f.stamina - heldCost, .001f)
                assertEquals(24f / 3 * (1f + .04f * f.bout.tier) * .3f * .70f, previous - f.hp, .001f)
                assertEquals(blocks + beat, f.playerBlockId)
                assertFalse(f.lastPerfect)
                assertEquals(success, f.readSuccessId)
            }
            assertEquals(0, f.violetBeat)
            assertEquals(24f * (1f + .04f * f.bout.tier) * .3f * .70f, hp - f.hp, .001f)
        }
    }

    @Test fun perfectDefensesDoNotCancelTheFirstTwoBeats() {
        for (seed in listOf(23, 77)) {
            val f = opening(seed)
            val hp = f.hp
            for (beat in 1..3) {
                f.assertBeat(beat)
                f.respond(hand(f.guard), perfect = true)
                assertEquals(beat, f.parries)
                assertEquals(hp, f.hp, 0f)
                if (beat < 3) assertEquals(0f, f.counter, 0f)
            }
            assertEquals(0, f.violetBeat)
            assertTrue(f.counter > 0f)
        }
    }

    @Test fun aWrongHandOnBeatTwoHurtsOnceAndStillAllowsTheLastBlock() {
        for (seed in listOf(23, 77)) {
            val f = opening(seed)
            f.respond(hand(f.guard))
            f.assertBeat(2)
            val hp = f.hp
            val success = f.readSuccessId
            f.respond(hand(sides.single { it != f.guard }))
            f.assertBeat(3)
            assertEquals(success, f.readSuccessId)
            assertEquals(24f / 3 * (1f + .04f * f.bout.tier) * .70f, hp - f.hp, .001f)
            assertEquals(0f, f.stun, 0f)
            f.respond(hand(f.guard))
            assertEquals(1, f.playerHurtId)
            assertEquals(2, f.playerBlockId)
        }
    }

    @Test fun aHeldSingleGuardStillBlocksARepeatedSideWithoutASecondPerfect() {
        for (seed in 0 until 64) {
            val f = opening(seed)
            val first = f.guard
            val pose = hand(first)
            f.respond(pose, perfect = true)
            f.assertBeat(2)
            if (f.guard != first) continue
            f.until(pose) { violetBeat != 2 }
            f.assertBeat(3)
            assertNotEquals(first, f.guard)
            assertEquals(2, f.playerBlockId)
            assertEquals(1, f.parries)
            return
        }
        fail("No consecutive same-side pair")
    }

    private fun charged(part: Part, left: Boolean = true) =
        Controls(listOf(Strike(Punch.CHARGE, part, left, heavy = true)))

    /** Reach the real 25% health transition using only legal frame input. */
    private fun domain(rings: Boolean = false): Fight {
        val f = Fight(21, seed = 77, readRings = rings)
        f.step(f.bout.intro, idle)
        for (frame in 1..15000) {
            if (f.domain) return f
            val input = when {
                f.follow != Follow.NONE || f.flight > 0f || f.transforming -> idle
                f.readRing == ReadRing.HIT -> Controls(listOf(Strike(Punch.JAB, requireNotNull(f.readPart), true)))
                f.qte > .15f -> idle
                f.readRing == ReadRing.EVADE -> if (f.dodge == Dodge.DUCK) Controls(duck = true) else lean
                f.qte > 0f -> cover
                frame % 30 == 0 -> charged(f.weak ?: f.opening ?: Part.CHEST)
                else -> idle
            }
            f.step(.01f, input)
        }
        error("No domain at hp=${f.enemyHp} phase=${f.phase} form=${f.foe}")
    }

    private fun Fight.firstDomainViolet(blockPairs: Boolean = false) {
        for (school in listOf("赫", "赫", "苍", "苍")) {
            until { qte > 0f }
            assertTrue(move.startsWith(school))
            assertEquals(0, violetBeat)
            assertNull(readRing)
            assertEquals(bout.window + .10f, window, .0001f)
            assertEquals(.30f, perfectWindow, 0f)
            until { qte <= .46f }
            until(if (blockPairs) hand(guard) else lean) { qte == 0f }
        }
        until { qte > 0f }
        assertBeat(1)
    }

    @Test fun eitherHandCanSaveTheLastUltimateAndOpenTheBreach() {
        for (rings in listOf(false, true)) {
            val f = domain(rings)
            // The two pairs and the first violet cannot consume a full life.
            // Let the ultimate take the last HP to exercise the domain-specific rescue.
            f.until { rescue }
            assertTrue(f.domainRescue)
            assertEquals(Guard.EITHER, f.guard)
            assertNull(f.readRing)
            assertEquals(1.30f, f.window, .0001f)
            assertEquals(.30f, f.perfectWindow, 0f)
            val late = rings
            if (late) f.until { qte <= .18f }
            f.until(hand(if (rings) Guard.RIGHT else Guard.LEFT)) { !rescue }
            assertEquals(late, f.lastPerfect)
            assertEquals(if (late) 35f else 20f, f.hp, 0f)
            assertEquals(6, f.domainEnergy)
            assertEquals(3f, f.breach, .001f)
            f.step(.01f, charged(Part.HEAD))
            assertTrue(f.breached)
            assertFalse(f.domain)
        }
    }

    @Test fun theSixthPointCanEndTheThreeBeatsEarly() {
        for (perfect in listOf(false, true)) {
            val f = domain()
            f.firstDomainViolet(blockPairs = true)
            assertEquals(4, f.domainEnergy)
            if (!perfect) {
                f.respond(hand(f.guard))
                assertEquals(5, f.domainEnergy)
                f.assertBeat(2)
            }
            val lastCue = f.violetCueId
            f.respond(hand(f.guard), perfect)
            assertEquals(6, f.domainEnergy)
            assertEquals(3f, f.breach, .001f)
            assertEquals(0, f.violetBeat)
            assertEquals(lastCue, f.violetCueId)
            assertEquals(0f, f.qte, 0f)
            f.step(.01f, charged(Part.HEAD))
            assertFalse(f.domain)
            assertTrue(f.breached)
        }
    }

    @Test fun ultimatePerfectBlocksGiveTwoPointsUntilTheLastBeat() {
        val f = domain()
        f.firstDomainViolet()
        assertEquals(0, f.domainEnergy)
        for (beat in 1..3) {
            f.assertBeat(beat)
            f.respond(idle)
        }
        f.until { qte > 0f }
        for (beat in 1..2) {
            f.assertBeat(beat, ultimate = true)
            f.respond(hand(f.guard), perfect = true)
            assertEquals(2 * beat, f.domainEnergy)
            assertEquals(0f, f.breach, 0f)
        }
        f.assertBeat(3, ultimate = true)
        f.respond(cover)
        assertFalse(f.domain)
        assertEquals(0f, f.breach, 0f)
    }

    @Test fun finalUltimateParryFillsTheMeterEvenWhenTwoPointsWouldNotSuffice() {
        for (response in listOf(idle, cover)) {
            val f = domain()
            f.firstDomainViolet()
            for (beat in 1..3) {
                f.assertBeat(beat)
                f.respond(response)
            }
            assertTrue(f.domainEnergy < 4)
            val before = f.domainEnergy
            f.until { qte > 0f }
            for (beat in 1..2) {
                f.assertBeat(beat, ultimate = true)
                f.respond(idle)
                assertEquals(before, f.domainEnergy)
                assertTrue(f.domain)
            }
            f.assertBeat(3, ultimate = true)
            f.respond(hand(f.guard), perfect = true)
            assertEquals(6, f.domainEnergy)
            assertEquals(3f, f.breach, .001f)
            assertEquals(0, f.violetBeat)
        }
    }

    @Test fun ordinaryPunchStopsTheRingUltimateAndOpensTheBreach() {
        val f = domain(rings = true)
        f.until { ultimateIncoming || rescue }
        assertTrue(f.ultimateIncoming)
        assertEquals(ReadRing.HIT, f.readRing)
        assertEquals(0, f.violetBeat)
        assertEquals(0, f.domainEnergy)
        val before = f.interrupts
        f.step(.01f, Controls(listOf(Strike(Punch.CROSS, requireNotNull(f.readPart), false))))
        assertEquals(ReadRing.HIT, f.readSuccess)
        assertEquals(before + 1, f.interrupts)
        assertEquals(6, f.domainEnergy)
        assertEquals(3f, f.breach, .001f)
        assertEquals(0, f.violetBeat)
    }
}
