package dev.naiquan

import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3 as V
import org.junit.Assert.*
import org.junit.Test

/** Cross the threshold through actual contacts, including pursuit scoring.
 * No health, boss phase, shield or clock is set directly. */
class BossSurgeFightTest {
    private val idle = Controls()
    private fun charge(left: Boolean) = Strike(Punch.CHARGE, Part.BELLY, left, guardAtContact = false)
    private fun guard(side: Int) = Controls(leftGuard = side <= 0, rightGuard = side >= 0)

    private fun ready(kind: TrailBoss, crisis: Boolean = false, rings: Boolean = true,
                      items: Set<TrailItem> = emptySet(), elite: Boolean = false, startingHp: Int = 100): Fight {
        val type = if (elite) TrailKind.ELITE else TrailKind.BOSS
        val node = TrailNode(4, 1, type, kind.level, 77, kind.takeUnless { elite })
        val difficulty = if (crisis) TrailDifficulty.CRISIS else TrailDifficulty.NORMAL
        val match = TrailMatch(node, TrailBuild(items), startingHp, 0, difficulty = difficulty)
        return Fight(kind.level, seed = match.seed, readRings = rings, trail = match).apply {
            step(bout.intro, idle)
        }
    }

    private fun Fight.attackUntil(condition: Fight.() -> Boolean) {
        for (frame in 1..2500) {
            if (condition()) return
            if (resolved || surge != null) break
            when {
                follow != Follow.NONE || flight > 0f -> step(.1f, idle)
                qte > 0f -> step(.02f, defendCurrentCue())
                else -> step(.02f, Controls(listOf(charge(hits % 2 == 0))))
            }
        }
        fail("level=$level hp=$hp enemy=$enemyHp follow=$follow surge=${surge?.kind} phase=$phase")
    }

    private fun Fight.assertLocked(): BossSurge {
        assertEquals(Phase.FIGHT, phase)
        assertFalse(resolved)
        assertEquals(maxEnemyHp * .30f, enemyHp, .001f)
        assertEquals(Follow.NONE, follow)
        assertEquals(0f, flight, 0f)
        assertEquals(0f, qte, 0f)
        assertFalse(canUnleash)
        assertFalse(canDash)
        return requireNotNull(surge).also { assertEquals(trail?.boss ?: freeBoss, it.kind) }
    }

    private fun Fight.trigger(): BossSurge {
        attackUntil { surge != null }
        return assertLocked()
    }

    private fun Fight.waitFor(input: Controls = idle, condition: Fight.() -> Boolean) {
        val window = surge?.let { it.retreatDuration + it.windup + it.span + it.finaleDuration + it.outroDuration + 1f } ?: 0f
        repeat(maxOf(600, (window / .02f).toInt())) {
            if (condition()) return
            step(.02f, input)
        }
        fail("level=$level phase=$phase follow=$follow surge=${surge?.kind} age=${surge?.age}")
    }

    private fun Fight.complete(controls: (BossSurge) -> Controls) {
        val current = assertLocked()
        val clock = time
        repeat(((current.retreatDuration + current.windup + current.span + 4f) / .02f).toInt()) {
            if (surge == null) {
                assertEquals(Phase.FIGHT, phase)
                assertFalse(resolved)
                return
            }
            assertSame(current, assertLocked())
            step(.02f, controls(current))
            assertEquals(clock, time, 0f)
        }
        fail("${current.kind} stuck at ${current.age}s")
    }

    @Test fun everyThresholdHitLocksAndStepsBackBeforeStartingTheClip(){
        for(kind in TrailBoss.entries){
            val f=ready(kind)
            val s=f.trigger()
            val clock=f.time
            val hp=f.hp
            val hits=f.hits
            assertTrue(s.retreating)
            val spam=Controls(listOf(charge(false),charge(true)))
            f.step(.43f,spam)
            assertSame(s,f.assertLocked())
            assertEquals(.43f,s.retreatAge,.00001f)
            assertEquals(0f,s.age,0f)
            f.step(.48f,spam)
            assertSame(s,f.assertLocked())
            assertFalse(s.retreating)
            assertEquals(.91f-SurgeRetreat.DURATION,s.age,.00001f)
            assertEquals(0,s.resolved)
            assertEquals(hits,f.hits)
            assertEquals(clock,f.time,0f)
            assertEquals(hp,f.hp,0f)
        }
    }

    @Test fun orbitOnlyFallsAfterAnActualPlayerWinAndKeepsItsFeetOnTheMat(){
        val expedition=ready(TrailBoss.ORBIT)
        val spar=Fight(20,seed=requireNotNull(expedition.trail).seed,freeBoss=TrailBoss.ORBIT,readRings=true)
        spar.step(spar.bout.intro,idle)
        for(f in listOf(expedition,spar)){
            f.trigger()
            f.complete{guard(it.guardSide)}
            assertFalse(OrbitDefeat.active(f))
            f.attackUntil{resolved}
            f.waitFor(Controls(listOf(charge(true)))){phase==Phase.VICTORY}
            assertTrue(f.won && OrbitDefeat.active(f))
            val feet=V(0f,.012f,-1.43f)
            val rot=Quat(0f,0f,0f,1f)
            val poses=mutableMapOf<String,V>()
            var face=V.ZERO
            var events=0
            val shot=OrbitDefeat({name,_,p,q,_->
                poses[name]=p
                if(name=="orbit_fallen")face=q.rotateVector(V(0f,0f,1f))
            },{_,_,_,_->events++})
            while(f.phase==Phase.VICTORY){
                poses.clear()
                val here=if(f.phaseTime<.90f)feet else feet+V(.25f,0f,.05f)
                repeat(2){shot.draw(f,here,rot,1f)}
                assertEquals(OrbitDefeat.replaces(f),"orbit_stand" in poses)
                if(f.phaseTime>1.79f){
                    assertEquals(feet+V(0f,0f,.065f),poses["orbit_stand"])
                    val body=poses.getValue("orbit_fallen")
                    assertEquals(.27f,body.y-feet.y,.001f)
                    assertTrue(body.x>.60f && body.z<feet.z && face.y>.999f)
                }
                f.step(.02f,idle)
            }
            assertEquals(2,events)
            assertFalse(OrbitDefeat.active(f))
        }
    }

    @Test fun heavyBreakAndTheOtherGloveCannotSkipOrInterruptTheTenDodges() {
        val f = ready(TrailBoss.RIFT)
        val first = f.enemyHp
        f.step(.02f, Controls(listOf(charge(true))))
        val damage = first - f.enemyHp
        assertTrue(damage > 0f)
        f.attackUntil { enemyHp - maxEnemyHp * .30f <= damage && follow == Follow.NONE }
        assertNull(f.surge)
        val before = f.hits
        val both = listOf(charge(false), charge(true))
        f.step(.02f, Controls(both))
        val s = f.assertLocked()
        assertEquals(before + 1, f.hits)
        val hp = f.hp
        val sides = mutableSetOf<Int>()
        f.complete {
            sides.add(it.side)
            Controls(both, duck = it.side == 0, lean = it.side != 0, leanSide = it.side)
        }
        assertEquals(setOf(-1, 0, 1), sides)
        assertEquals(10, s.successes)
        assertTrue(s.passed)
        assertEquals(hp, f.hp, 0f)
        assertTrue(f.opening!=null && f.opening!=f.armorPart)
        assertEquals(1f,f.openingFraction,.001f)
        repeat(62){ f.step(.02f,Controls()) }
        assertEquals(0f,f.counter,0f)
        assertNull(f.opening)
        f.attackUntil { resolved }
        assertTrue(f.won)
        assertNull(f.surge)
    }

    @Test fun aRealmCriticalThatCouldKnockOutTheBossCannotSkipTheSurge() {
        val gear = setOf(TrailItem.BASALT, TrailItem.CORE, TrailItem.HOLLOW, TrailItem.DAWN, TrailItem.FLANK)
        val f = ready(TrailBoss.RIFT, items = gear)
        f.step(.02f, Controls(listOf(charge(true))))
        val damage = f.maxEnemyHp - f.enemyHp
        f.attackUntil { follow == Follow.RUSH }
        f.waitFor { follow == Follow.NONE }
        // Build the realm meter with actual two-stroke combos during the opening.
        repeat(4) {
            f.step(.04f, Controls(listOf(charge(true).copy(type = Punch.CROSS))))
            f.step(.04f, Controls(listOf(charge(false).copy(type = Punch.UPPER))))
        }
        f.attackUntil { enemyHp - maxEnemyHp * .30f <= damage && follow == Follow.NONE }
        assertTrue(f.unleash())
        val before = f.launches
        f.step(.02f, Controls(listOf(charge(true).copy(part = f.bout.base))))
        assertTrue(f.hitNova && f.hitCritical)
        assertEquals(before, f.launches)
        f.assertLocked()
    }

    @Test fun crossingInARedRingCutsOffPursuitBeforeTheSecondContact() {
        val f = ready(TrailBoss.RIFT)
        fun ring(left: Boolean) = Strike(Punch.JAB, requireNotNull(f.ring), left, ring = f.ringIndex)
        // Leave three rushes one punch short to avoid launching the boss.
        // The next red contact then straddles the threshold.
        repeat(4) { round ->
            f.attackUntil { follow == Follow.RUSH }
            f.waitFor { followReady }
            if (round < 3) {
                repeat(f.followGoal - 1) { f.step(.14f, Controls(listOf(ring(it % 2 == 0)))) }
                assertEquals(f.followGoal - 1, f.followHits)
                f.waitFor { follow == Follow.NONE }
            }
        }
        assertTrue(f.enemyHp > f.maxEnemyHp * .30f)
        val before = f.hits
        f.step(.02f, Controls(listOf(ring(true), ring(false))))
        f.assertLocked()
        assertEquals(before + 1, f.hits)
    }

    @Test fun crisisShieldIsSpentFirstAndTrackingLossPausesTheGuardWaves() {
        for (rings in listOf(true, false)) {
            val f = ready(TrailBoss.ORBIT, crisis = true, rings = rings)
            val shield = f.foeShield
            f.step(.02f, Controls(listOf(charge(true))))
            assertTrue(f.foeShield < shield)
            assertEquals(f.maxEnemyHp, f.enemyHp, 0f)
            val s = f.trigger()
            assertEquals(0f, f.foeShield, 0f)
            val hp = f.hp
            f.waitFor(guard(s.guardSide)) { s.resolved >= 1 }
            assertEquals(1, s.resolved)
            val next = s.guardSide
            val age = s.age
            val clock = f.time
            f.step(2f, Controls(tracked = false))
            assertTrue(f.paused)
            f.resumeInput()
            f.step(.2f, idle)
            assertTrue(f.resuming)
            assertEquals(age, s.age, 0f)
            assertEquals(clock, f.time, 0f)
            assertEquals(next, s.guardSide)
            f.complete { guard(it.guardSide) }
            assertEquals(10, s.successes)
            assertEquals(0, s.misses)
            assertEquals(hp, f.hp, 0f)
        }
    }

    @Test fun glovesCanRestThroughTheChantButCannotClearASafetyPauseOrSkipABlast() {
        val f = ready(TrailBoss.ORBIT)
        val absent = Controls(tracked = false)
        assertSame(absent, absent.forOrbit(f, stableHead = true))
        val s = f.trigger()
        val resting = absent.forOrbit(f, stableHead = true)
        assertEquals(idle, resting)
        f.step(s.retreatDuration+.2f, resting)
        assertFalse(f.paused)
        val before = s.age
        assertTrue(before > 0f)
        f.step(.1f, guard(s.guardSide).forOrbit(f, stableHead = false))
        assertTrue(f.paused)
        f.step(.2f, absent.forOrbit(f, stableHead = true))
        assertTrue(f.paused)
        assertEquals(before, s.age, 0f)
        f.resumeInput()
        f.step(.6f, idle)
        assertTrue(f.restoringGuard)
        f.step(.1f, absent.forOrbit(f, stableHead = true))
        assertTrue(f.paused)
        assertEquals(before, s.age, 0f)
        f.step(.02f, guard(s.guardSide).forOrbit(f, stableHead = true))
        assertFalse(f.paused || f.restoringGuard)
        repeat((s.windup / .02f).toInt() + 1) {
            if (s.releaseAge < 0f) f.step(.02f, absent.forOrbit(f, stableHead = true))
        }
        assertTrue(s.releaseAge >= 0f && !f.paused)
        assertEquals(0, s.resolved)
        val impact = s.age
        f.step(s.interval, absent.forOrbit(f, stableHead = true))
        assertTrue(f.paused)
        assertEquals(impact, s.age, 0f)
        assertEquals(0, s.resolved)
        f.complete { guard(it.guardSide).forOrbit(f, stableHead = true) }
        assertEquals(10, s.successes)
    }

    @Test fun eachOrbitalBurstReportsItsOwnHandAndOnlyMissesSpendTheSharedDamageBudget() {
        for (defended in listOf(0, 5, 10)) {
            val f = ready(TrailBoss.ORBIT)
            val s = f.trigger()
            val budget = 36f * requireNotNull(f.trail).enemyScale
            val hp = f.hp
            val blocks = f.playerBlockId
            val hurts = f.playerHurtId
            f.complete {
                assertEquals(blocks + it.successes, f.playerBlockId)
                assertEquals(hurts + it.misses, f.playerHurtId)
                if (it.resolved > 0) {
                    val hands = when (it.guardAt(it.resolved - 1)) {
                        -1 -> 1
                        1 -> 2
                        else -> 3
                    }
                    assertEquals(hands, if (it.lastSuccess) f.playerBlockHands else f.playerHurtHands)
                }
                assertEquals(hp - budget * it.misses / 10f, f.hp, .001f)
                if (it.index < defended) guard(it.guardSide) else idle
            }
            assertEquals(10, s.resolved)
            assertEquals(defended, s.successes)
            assertEquals(hp - budget * (10 - defended) / 10f, f.hp, .001f)
            assertEquals(defended == 10, s.passed)
        }
    }

    @Test fun stayingOnOneSideMissesAlternatingArrowsAndSpendsThePlayersShield() {
        val f = ready(TrailBoss.RIFT, items = setOf(TrailItem.RAMPART, TrailItem.BASTION))
        val s = f.trigger()
        val shield = requireNotNull(f.power).shield
        val side = s.side
        f.complete { Controls(lean = true, leanSide = side) }
        assertEquals(6, s.misses)
        assertEquals(4, s.successes)
        assertFalse(s.passed)
        assertTrue(requireNotNull(f.power).shield < shield)
    }

    @Test fun onlyMissedDodgeWindowsHurtAndAllTenStillShareOneDamageBudget() {
        val f = ready(TrailBoss.RIFT)
        val s = f.trigger()
        val hp = f.hp
        val hurt = f.playerHurtId
        val budget = 36f * requireNotNull(f.trail).enemyScale
        f.waitFor { s.age >= RiftTiming.FIRST_CUT + 5 * RiftTiming.CUT_STEP }
        assertTrue(s.age < s.windup)
        assertEquals(0, s.resolved)
        assertEquals(hurt, f.playerHurtId)
        assertEquals(hp, f.hp, 0f)
        f.complete {
            assertEquals(hurt + it.misses, f.playerHurtId)
            assertEquals((hp - budget * it.misses / 10f).coerceAtLeast(0f), f.hp, .001f)
            idle
        }
        assertEquals(10, s.misses)
        assertEquals(hurt + 10, f.playerHurtId)
        assertFalse(s.passed)
    }

    @Test fun echoCountsOnlyContactsAfterReleaseAndTakesTenSecondsAtNormalPace() {
        val f = ready(TrailBoss.ECHO)
        val s = f.trigger()
        val hp = f.hp
        val clock = f.time
        val left = Strike(Punch.JAB, Part.CHEST, true)
        val right = Strike(Punch.CROSS, Part.BELLY, false)
        f.step(.2f, Controls(listOf(left)))
        f.waitFor { s.releaseAge >= 0f }
        f.step(.2f, Controls(listOf(left.copy(part = null))))
        assertEquals(0, s.successes)
        f.step(.2f, Controls(listOf(left, right)))
        assertEquals(1, s.successes)
        assertEquals(40, s.beats)
        assertEquals(12f, s.span, .001f)
        for (count in 2..s.beats) {
            assertFalse(s.settling)
            f.step(.25f, Controls(listOf(if (count % 2 == 0) right else left)))
            assertEquals(count, s.successes)
        }
        assertTrue(s.passed && s.settling)
        assertTrue(s.releaseAge in 10f..10.3f)
        assertEquals(clock, f.time, 0f)
        f.complete { idle }
        assertEquals(hp, f.hp, 0f)
        f.attackUntil { enemyHp < maxEnemyHp * .30f && time < clock }
        assertNull(f.surge)
    }

    @Test fun partialEchoReturnOnlyPaysForTheUnansweredHits() {
        fun damage(count: Int, lastAtDeadline: Boolean = false): Float {
            val f = ready(TrailBoss.ECHO)
            val s = f.trigger()
            val hp = f.hp
            val jab = Strike(Punch.JAB, Part.CHEST, true)
            f.waitFor { s.releaseAge >= 0f }
            repeat(count) {
                if (lastAtDeadline && it == count - 1) {
                    // The hand touched before the deadline, but the sample
                    // arrives in the same tick as the residual beam damage.
                    f.waitFor { s.releaseAge >= s.span - .04f }
                    f.step(.05f, Controls(listOf(jab.copy(contactDelay = .04f))))
                } else f.step(.25f, Controls(listOf(jab)))
            }
            f.complete { idle }
            assertEquals(count, s.successes)
            assertFalse(s.passed)
            return hp - f.hp
        }
        val full = damage(0)
        assertTrue(full > 0f)
        assertEquals(full / 2f, damage(20), .001f)
        assertEquals(full / 2f, damage(20, lastAtDeadline = true), .001f)
        assertEquals(full / 40f, damage(39), .001f)
    }

    @Test fun lethalSurgesFinishEveryBeatAndTheFailedFinaleBeforeTheFirstKo() {
        for (kind in TrailBoss.entries) {
            val f = ready(kind, startingHp = 6)
            val s = f.trigger()
            val clock = f.time
            val hurts = f.playerHurtId
            if (kind == TrailBoss.ECHO) {
                f.waitFor { s.releaseAge >= 0f }
                repeat(11) { f.step(.35f, Controls(listOf(charge(it % 2 == 0)))) }
                assertEquals(11, s.successes)
                assertEquals(6f, f.hp, 0f)
            }
            f.waitFor { hp == 0f }
            assertTrue(s.depleted)
            assertEquals(if (kind == TrailBoss.ECHO) s.beats else 2, s.resolved)
            assertEquals(hurts + if (kind == TrailBoss.ECHO) 1 else 2, f.playerHurtId)
            val accepted = s.successes
            val scores = listOf(f.score, f.enemyScore, f.energy, f.playerHurtId, f.playerBlockId)
            // Correct responses after the lethal hit cannot grant a counter
            // or perks. A missing headset must still freeze the cast clock.
            val frozen = s.age
            f.step(.5f, Controls(tracked = false))
            assertTrue(f.paused)
            assertEquals(frozen, s.age, 0f)
            for (frame in 1..500) {
                assertSame(s, f.assertLocked())
                assertFalse(f.rescue)
                if (s.settling) break
                val pose = if (kind == TrailBoss.ORBIT) guard(s.guardSide)
                    else Controls(duck = s.side == 0, lean = s.side != 0, leanSide = s.side)
                f.step(.02f, pose)
            }
            assertTrue(s.settling)
            assertEquals(s.beats, s.resolved)
            assertFalse(s.passed)
            assertEquals(accepted, s.successes)
            if (kind != TrailBoss.RIFT) assertEquals(2.05f, s.outroDuration, .001f)
            val remaining = s.finaleDuration + s.outroDuration - s.finaleAge
            f.step(remaining - .01f, idle)
            assertSame(s, f.assertLocked())
            assertFalse(f.rescue || s.done)
            assertEquals(clock, f.time, 0f)
            f.step(.02f, idle)
            assertTrue(s.done && f.resolved && !f.won)
            assertFalse(OrbitDefeat.active(f))
            assertNull(f.surge)
            assertFalse(f.rescue)
            assertEquals("被 KO", f.resultReason)
            assertEquals(0f, f.hp, 0f)
            assertEquals(scores, listOf(f.score, f.enemyScore, f.energy, f.playerHurtId, f.playerBlockId))
        }
    }

    @Test fun oneSlowFrameCannotApplyDamagePastTheFirstLethalBeat() {
        val f = ready(TrailBoss.ORBIT, startingHp = 1)
        val s = f.trigger()
        val hurt = f.playerHurtId
        val points = f.enemyScore
        f.step(s.retreatDuration + s.windup + 4f * s.interval, idle)
        assertTrue(s.depleted)
        assertEquals(4, s.resolved)
        assertEquals(hurt + 1, f.playerHurtId)
        assertEquals(points + 6, f.enemyScore)
        assertSame(s, f.assertLocked())
    }

    @Test fun anAbsorbedMissShowsTheFailedFinaleButNeverForcesAKo() {
        val f = ready(TrailBoss.ORBIT, startingHp = 1, items = setOf(TrailItem.RAMPART))
        val s = f.trigger()
        val shield = requireNotNull(f.power).shield
        f.complete { if (it.index == 0) idle else guard(it.guardSide) }
        assertEquals(1, s.misses)
        assertFalse(s.passed || s.depleted || f.resolved || f.rescue)
        assertEquals(2.05f, s.outroDuration, .001f)
        assertTrue(requireNotNull(f.power).shield < shield)
        assertEquals(1f, f.hp, 0f)
    }

    @Test fun eliteAndOrdinaryFightsAtTheSameLevelHaveNoHealthGate() {
        val kind = TrailBoss.RIFT
        val story = Fight(kind.level, seed = 77).apply { step(bout.intro, idle) }
        for (f in listOf(story, ready(kind, elite = true))) {
            f.attackUntil { enemyHp < maxEnemyHp * .30f }
            assertNull(f.surge)
        }
    }

    @Test fun overtimeHealthResetIsNotAThresholdHit() {
        // The long bell step can immediately queue a dodge. Use free combat
        // so that the next contact is a legal hit even during that cue.
        val f = ready(TrailBoss.RIFT, crisis = true, rings = false)
        f.step(f.bout.duration + .1f, idle)
        assertTrue(f.overtime)
        assertEquals(1f, f.enemyHp, 0f)
        assertEquals(0f, f.foeShield, 0f)
        assertNull(f.surge)
        f.step(.02f, Controls(listOf(charge(true))))
        assertTrue("hits=${f.hits} qte=${f.qte} enemy=${f.enemyHp}", f.resolved && f.won)
        assertNull(f.surge)
    }
}
