package dev.naiquan

/** Run with the exact same Fight, SkillPractice and BossSurge as the game.
 * These tests send keyboard poses and mouse releases, never set scores. */
object ControlsTest {
    private const val dt = 1f / 60

    private class Machine(
        val f: Fight = Fight(1, seed = 15, training = true),
        private val practice: SkillPractice? = null
    ) {
        private val pad = PcControls()
        fun tick(keys: String = "", vararg shots: String, aim: String = ""): Controls {
            val input = pad.step(f, dt, keys, aim, shots.toList())
            practice?.score(f, input, dt)
            return input
        }
        fun waitFor(keys: String = "", ready: () -> Boolean) {
            repeat(1200) {
                if (ready()) return
                tick(keys)
            }
            error("Timeout in ${f.phase} / ${f.drill}: ${f.hint} ${practice?.feedback}")
        }
    }

    private fun keyboard() = with(Machine()) {
        f.drill("FREE")
        check(tick("A").leanSide == -1 && tick("D").leanSide == 1)
        check(!tick("AD").lean && tick("AS").let { it.duck && !it.lean })
        check(tick("Q").let { it.leftGuard && !it.rightGuard && !it.cover })
        check(tick("E").let { !it.leftGuard && it.rightGuard && !it.cover })
        check(tick("QE").cover && !tick("QEL").cover)
        check(tick("TQE", "L:40:0:HEAD").let { it.taunt && !it.cover && it.strikes.isEmpty() })
        check(!tick().taunt)
        f.drill("ESCAPE")
        repeat(30) { tick("A") }
        check(f.shakes == 1)
        tick("D")
        repeat(4) { tick("", if (it % 2 == 0) "L:60:0:" else "R:60:0:") }
        check(f.shakes == 6 && f.stun == 0f)
    }

    private fun mouse() = with(Machine()) {
        f.drill("FREE")
        repeat(120) { check(tick("LR").strikes.isEmpty()) }
        check(tick("", "L:90:0:HEAD").strikes.single().type == Punch.JAB)
        check(tick("", "R:45:3:CHEST:-5").strikes.single().type == Punch.CROSS)
        check(tick("", "L:55:0:BELLY").strikes.single().type == Punch.RAPID)
        check(tick("", "R:300:0:BELLY").strikes.single().let {
            it.type == Punch.CHARGE && it.motionType == Punch.CROSS
        })
        val landing = f.swipeTarget
        check(tick("", "R:0:23:LEFT:-24").strikes.single().let {
            it.type == Punch.HOOK && it.heavy && !it.left && it.part == landing && landing != null
        })
        check(tick("", "L:4:24:RIGHT").strikes.single().type == Punch.UPPER)
        check(tick("W", "R:290:0:CHEST").strikes.single().type == Punch.CROSS)
        check(tick("", "L:300:0:HEAD:NaN", "R:300:Infinity:BELLY:0").strikes.isEmpty())
        val before = f.hits
        check(tick("", "L:35:0:", aim = "CHEST").strikes.single().part == null)
        check(f.hits == before)
        check(tick("", "X:0:1:HEAD", "R:NaN:0:BELLY", "L:-5:0:CHEST").strikes.isEmpty())
        check(tick("", "L:40:0:BELLY", "R:40:0:HEAD").strikes.single().type == Punch.DOUBLE)
        check(f.hits == before + 1)
        f.resumeInput()
        check(tick("", "L:300:0:HEAD").strikes.isEmpty())
        check(f.hits == before + 1)
    }

    private fun freeSwipes() {
        for (hand in listOf("L", "R")) for (rise in listOf(0, 80)) for (ms in listOf(0, 1, 30, 179, 300, 950)) {
            val dx = if (rise != 0) 0 else if (hand == "L") 80 else -80
            val expected = if (rise == 0) Punch.HOOK else Punch.UPPER
            val results = listOf("", "LEFT", "BELLY", "HEAD").map { cursor ->
                with(Machine()) {
                    f.drill("FREE")
                    val target = checkNotNull(f.swipeTarget)
                    val strike = tick("", "$hand:$ms:$rise:$cursor:$dx", aim = cursor).strikes.single()
                    check(strike.part == target && strike.left == (hand == "L"))
                    check(strike.motionType == expected && f.hitMotion == expected)
                    check(f.hits == 1 && f.hitPart == target)
                    strike.part
                }
            }
            check(results.distinct().size == 1)
        }
        with(Machine()) {
            f.drill("FREE")
            for (release in listOf("L:300:0::0","R:10:0::65","L:7:23::0","L:240:0::23")) {
                check(tick("", release).strikes.single().part == null)
            }
            check(f.hits == 0)
        }
    }

    private fun gestures() {
        for (hand in listOf("L", "R")) with(Machine()) {
            f.drill("FREE")
            val straight = if (hand == "L") Punch.JAB else Punch.CROSS
            fun stroke(ms: Int, inward: Int, rise: Int, expected: Punch) {
                val dx = if (hand == "L") inward else -inward
                val hit = tick("", "$hand:$ms:$rise:HEAD:$dx").strikes.single()
                check(hit.left == (hand == "L") && hit.motionType == expected)
                check(hit.type == if (ms >= 300) Punch.CHARGE else expected)
                check(hit.heavy == (ms >= 300 || !expected.isStraight))
            }
            // Button-down and release can arrive on the very same frame.
            for (age in listOf(0, 1, 16, 40, 179, 180, 301, 1000)) {
                stroke(age, 80, 0, Punch.HOOK)
                stroke(age, 0, 80, Punch.UPPER)
                stroke(age, 23, 23, straight)
                stroke(age, 24, 23, Punch.HOOK)
                stroke(age, 23, 24, Punch.UPPER)
                stroke(age, 24, 24, Punch.UPPER)
                stroke(age, 24, -24, straight)
                stroke(age, -24, 0, straight)
            }
            stroke(299, 0, 0, straight)
            stroke(300, 0, 0, straight)
            stroke(300, 70, 45, Punch.HOOK)
            stroke(300, 45, 70, Punch.UPPER)
            stroke(450, -80, 42, straight)
        }
    }

    // A charged hit must preserve both its hand and its original arc. Exercise
    // every possible order, including a wrong hand and a wrong arc first.
    private fun sequence() {
        val covered = mutableSetOf<Pair<Boolean, Punch>>()
        for (seed in 1..8) {
            val follow = FollowUp()
            follow.begin(Follow.SEQUENCE, 5, false, null, Punch.entries.toSet(), kotlin.random.Random(seed))
            follow.tick(.4f)
            repeat(3) {
                follow.tick(.1f)
                val motion = checkNotNull(follow.punch)
                val left = checkNotNull(follow.hand)
                val strike = Strike(Punch.CHARGE, Part.CHEST, left, heavy = true, trajectory = motion)
                check(!follow.accept(strike.copy(left = !left), emptyList()))
                val other = if (motion == Punch.HOOK) Punch.UPPER else Punch.HOOK
                check(!follow.accept(strike.copy(trajectory = other), emptyList()))
                check(follow.accept(strike, emptyList()))
                covered += left to motion
            }
        }
        check(covered.size == 6)
    }

    private fun lesson() = with(Machine(Fight(0, seed = 4, readRings = true))) {
        waitFor { f.phase == Phase.FIGHT }
        tick("", "L:30:0:HEAD")
        tick("", "R:300:0:CHEST")
        check(f.lesson == 2)
        for (key in listOf("Q", "S", "D")) {
            waitFor { f.qte > 0 }
            waitFor(key) { f.qte == 0f }
        }
        check(f.lesson == 5)
        tick("", "R:80:0:HEAD")
        tick("", "R:300:0:BELLY")
        check(f.won && f.lesson == f.lessonCount)
    }

    private fun practice(skill: GymSkill) {
        val coach = SkillPractice(skill, manual = true)
        with(Machine(Fight(1, seed = 41, training = true, readRings = true), coach)) {
            coach.reset(f)
            repeat(360) { if (coach.showing) coach.preview(f, dt) }
            check(!coach.showing)
            when (skill) {
                GymSkill.HEAVY -> tick("", "L:0:0::24")
                GymSkill.GUARD -> {
                    tick("", "L:40:0:HEAD")
                    check(f.hitBlocked && !coach.passed)
                    tick("", "R:40:0:BELLY")
                }
                GymSkill.RUSH -> {
                    waitFor { f.followReady }
                    tick("", "R:60:0:HEAD")
                    check(f.followHits == 0)
                    repeat(6) {
                        if (it == 3) waitFor { f.ringIndex == 1 }
                        tick("", "L:60:0:${f.ring}")
                        repeat(10) { tick() }
                    }
                    waitFor { f.follow == Follow.NONE }
                }
                GymSkill.SPRING -> {
                    tick("", "L:70:0:BELLY")
                    tick("", "R:12:70::0")
                }
                GymSkill.CHAIN -> {
                    waitFor { f.followReady }
                    repeat(2) {
                        val hand = if (f.nextLeft == true) "L" else "R"
                        val ms = if (f.nextPunch == Punch.CROSS) 50 else 8
                        val rise = if (f.nextPunch == Punch.UPPER) 75 else 0
                        val dx = if (f.nextPunch != Punch.HOOK) 0 else if (hand == "L") 70 else -70
                        tick("", "$hand:$ms:$rise:${if (f.nextPunch == Punch.CROSS) "BELLY" else ""}:$dx")
                    }
                }
                GymSkill.PRESS -> {
                    tick("", "L:8:60::0")
                    tick("", "R:16:0::-65")
                }
                GymSkill.SHAKE -> for (hand in "LRL")
                    tick("", "${hand}:14:0::${if (hand == 'L') 65 else -65}")
                GymSkill.ARMOR -> tick("", "L:310:0::70")
                GymSkill.TARGET -> {
                    waitFor { f.followReady }
                    tick("", "L:290:0:${f.ring}")
                    check(!coach.passed)
                    tick("", "R:330:60::0")
                }
                GymSkill.ESCAPE -> for (key in "ADADAD") tick(key.toString())
                GymSkill.BREACH -> {
                    waitFor { f.readPart != null }
                    tick("", "L:50:0:${f.readPart}")
                    waitFor { f.breach > 0f }
                    tick("", "R:310:0:HEAD")
                }
                GymSkill.FINISH -> {
                    tick("", "R:299:0:BELLY")
                    check(!coach.passed)
                    tick("", "R:300:0:BELLY")
                }
                GymSkill.READ -> {
                    tick("", "R:50:0:HEAD")
                    check(f.readCleared == 0)
                    tick("", "L:5:0::70")
                    waitFor { f.dodge == Dodge.DUCK }
                    waitFor("S") { f.readCleared == 2 }
                    waitFor { f.dodge == Dodge.LEAN }
                    waitFor("A") { f.readCleared == 3 }
                }
            }
            check(coach.passed) { "$skill failed: ${coach.feedback} ${f.hint}" }
        }
    }

    // Full offline replay, from entrance through the 30% threshold and KO.
    // Driving the real Fight also exercises the input gates around each cast.
    private fun boss(kind: TrailBoss) = with(Machine(
        Fight(kind.level, seed = 94, freeBoss = kind, readRings = true)
    )) {
        var cast: BossSurge? = null
        var usedRealm = false
        var resumed = false
        for (frame in 0 until 18000) {
            if (f.phase == Phase.RESULT) break
            val active = f.surge
            if (active != null) {
                cast = active
                if (!resumed && active.resolved >= 3) {
                    val done = active.resolved
                    f.resumeInput()
                    waitFor { !f.resuming }
                    check(active.resolved == done)
                    resumed = true
                }
                val pose = when (active.activePrompt) {
                    SurgePrompt.LEFT -> "A"
                    SurgePrompt.RIGHT -> "D"
                    SurgePrompt.DUCK -> "S"
                    SurgePrompt.BLOCK_LEFT -> "Q"
                    SurgePrompt.BLOCK_RIGHT -> "E"
                    SurgePrompt.BLOCK_BOTH -> "QE"
                    else -> ""
                }
                if (active.activePrompt == SurgePrompt.RAPID && frame % 15 == 0)
                    tick("", if (frame % 30 == 0) "R:75:0:CHEST" else "L:75:0:CHEST")
                else tick(pose)
                continue
            }
            when {
                f.phase == Phase.FINISH && f.phaseTime >= .32f -> tick("", "L:320:0:BELLY")
                f.phase == Phase.BARRAGE && frame % 15 == 0 -> tick("", "L:65:0:${f.ring}")
                f.phase != Phase.FIGHT -> tick()
                f.readRing == ReadRing.EVADE -> tick(if (f.dodge == Dodge.DUCK) "S" else "A")
                f.canUnleash -> {
                    tick(" ")
                    check(f.aura > 0)
                    usedRealm = true
                }
                frame % 20 != 0 || f.flight > 0f -> tick()
                f.readPart != null -> tick("", "R:70:0:${f.readPart}")
                f.follow == Follow.RUSH -> tick("", "R:60:0:${f.ring}")
                f.follow == Follow.TARGET -> tick("", "R:315:0:${f.ring}")
                f.follow == Follow.SEQUENCE -> {
                    val hand = if (f.nextLeft == true) "L" else "R"
                    val ms = if (f.nextPunch == Punch.CROSS) 65 else 220
                    val rise = if (f.nextPunch == Punch.UPPER) 66 else 0
                    val dx = if (f.nextPunch != Punch.HOOK) 0 else if (hand == "L") 70 else -70
                    tick("", "$hand:$ms:$rise:HEAD:$dx")
                }
                else -> {
                    val target = f.opening ?: f.armorPart ?: f.weak ?: Part.CHEST
                    val ms = if (f.canDash) 70 else 310
                    tick("", "L:$ms:0:$target")
                }
            }
        }
        val final = checkNotNull(cast) { "$kind: ${f.phase} ${f.resultReason}" }
        check(final.done && final.passed && resumed) { "$kind: ${final.successes} / ${final.beats}" }
        check(f.phase == Phase.RESULT && f.won && f.ko && !f.autoFinisher && usedRealm)
    }

    @JvmStatic fun main(args: Array<String>) {
        keyboard()
        mouse()
        gestures()
        freeSwipes()
        sequence()
        lesson()
        GymSkill.entries.forEach(::practice)
        TrailBoss.entries.forEach(::boss)
        println("PC controls passed: keyboard, mouse, tutorial, ${GymSkill.entries.size} drills and ${TrailBoss.entries.size} full boss bouts")
    }
}
