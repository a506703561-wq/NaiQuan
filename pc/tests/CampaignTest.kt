package dev.naiquan

import java.io.File
import java.nio.file.Files

/** Exercises the playable menu and the persisted unlocks without a GPU or headset. */
object CampaignTest {
    private fun Game.cards(): List<Map<*, *>> =
        ((state()["menu"] as Map<*, *>)["items"] as List<*>).filterIsInstance<Map<*, *>>()
    private fun Game.enabled(id: String) = cards().any { it["id"] == id && it["enabled"] == true }
    private fun Game.choose(vararg ids: String) = ids.forEach { id ->
        check(enabled(id)) { "Disabled: $id in ${cards().map { it["id"] }}" }
        act(id)
    }
    private fun Game.tick(event: String? = null) = step(1f / 60, "", "BELLY", listOfNotNull(event))

    private fun cleanStart(dir: File) {
        val g = Game(dir)
        check(!g.enabled("trail"))
        g.choose("free")
        for (id in Campaign.mainIds + 22) check(!g.enabled("free_$id"))
        for (boss in TrailBoss.entries) check(!g.enabled("boss_$boss"))
        g.act("boss_RIFT")
        g.act("fight")
        check(g.state()["page"] == "MENU")
        g.choose("story")
        check(!g.enabled("story_7") && !g.enabled("secret"))
        g.choose("story_5", "fight")
        g.act("skip")
        check(g.state()["phase"] == Phase.FIGHT)
        g.tick("L:35:0:BELLY")
        val before = g.state()
        g.act("pause")
        repeat(100) { g.tick("R:350:0:BELLY") }
        check(g.state()["time"] == before["time"] && g.state()["hitId"] == before["hitId"])
        g.choose("resume")
        g.tick("L:40:0:BELLY")
        check(g.state()["resuming"] == true && g.state()["hitId"] == before["hitId"])
        g.act("back")
        g.choose("retry")
        check(g.state()["phase"] == Phase.INTRO && g.state()["score"] == 0)
        g.act("back")
        g.choose("home", "gym", "drill_HEAVY")
        g.act("skip")
        g.tick("R:340:0:BELLY")
        check(g.state()["practicePassed"] == true)
        repeat(75) { g.tick() }
        g.choose("spar")
        check(!g.enabled("sparBoss_RIFT"))
        g.choose("spar_5")
        g.act("skip")
        repeat(120) { g.tick("R:350:0:BELLY") }
        g.act("back")
        g.choose("home", "free")
        check(!g.enabled("free_5"))
        g.close()
        val p = Profile(dir)
        check(p.learned and GymSkill.HEAVY.mask != 0 && p.stars == 0 && p.played == 0)
    }

    private fun story(dir: File) {
        val p = Profile(dir)
        // Breaking the first plate on a losing attempt awards exactly the
        // challenge star. It cannot unlock the next level or a free rematch.
        val lose = Fight(5, seed = 77)
        lose.step(lose.bout.intro, Controls())
        lose.step(.01f, Controls(listOf(Strike(Punch.CHARGE, Part.BELLY, true))))
        repeat(4000) { if (!lose.resolved) lose.step(.04f, Controls()) }
        check(lose.resolved && !lose.won && lose.stars == 2) { "loss: ${lose.stars} / ${lose.phase}" }
        p.record(lose, Mode.STORY, 0)
        p.record(lose, Mode.STORY, 0)
        check(p.played == 1 && p.stars == 1 && p.last == 5)
        Game(dir).apply {
            choose("free")
            check(!enabled("free_5"))
            close()
        }
        val win = Fight(5, seed = 77)
        win.step(win.bout.intro, Controls())
        repeat(15000) { frame ->
            if (!win.resolved) {
                val input = with(win) {
                    when {
                        follow != Follow.NONE && (!followReady || frame % 14 != 0) -> Controls()
                        follow == Follow.RUSH -> Controls(listOf(Strike(Punch.JAB, ring, true, ring = ringIndex)))
                        follow == Follow.SEQUENCE -> Controls(listOf(Strike(nextPunch!!, Part.CHEST, nextLeft!!)))
                        follow == Follow.TARGET -> Controls(listOf(Strike(Punch.CHARGE, ring, true, targetHit = true)))
                        qte > 0f && qte < .2f -> Controls(cover = true)
                        qte == 0f && flight == 0f && frame % 24 == 0 -> Controls(listOf(Strike(Punch.CHARGE, weak ?: bout.base, true)))
                        else -> Controls()
                    }
                }
                win.step(.01f, input)
            }
        }
        check(win.resolved && win.won)
        p.record(win, Mode.STORY, 0)
        p.record(win, Mode.STORY, 0)
        val saved = Profile(dir)
        check(saved.played == 2 && saved.won == 1 && saved.last == 7 && saved.medals[5] == (2 or win.stars))
        check(saved.records[5].fastest?.centis == win.clearCentis)
        Game(dir).apply {
            choose("free")
            check(enabled("free_5") && !enabled("free_7") && !enabled("free_22"))
            choose("free_5", "fight")
            act("back")
            choose("home", "story")
            check(enabled("story_7") && !enabled("story_9"))
            close()
        }
    }

    private fun seed(dir: File) {
        Seed.main(arrayOf(dir.absolutePath))
        check(runCatching { Seed.main(arrayOf(dir.absolutePath)) }.isFailure)
        val g = Game(dir)
        check(g.enabled("trail"))
        for (boss in TrailBoss.entries) {
            g.choose("free")
            check((Campaign.mainIds + 22).all { g.enabled("free_$it") })
            g.choose("boss_$boss", "fight")
            g.act("skip")
            check(g.state()["boss"] == boss && g.state()["phase"] == Phase.FIGHT)
            g.act("back")
            g.choose("home")
        }
        g.choose("trail")
        val ranks = g.cards().filter { it["id"].toString().substringAfterLast('_').startsWith("rank") }
        check(ranks.size == 16 && ranks.all { it["enabled"] == true })
        g.choose(ranks.first()["id"].toString())
        val kit = g.cards().first { it["id"].toString().endsWith("_kit0") }["id"].toString()
        g.choose(kit)
        g.act(kit)
        g.close()
        val p = Profile(dir)
        check(p.trail.stage == TrailStage.MAP && p.trail.rank == 15)
        check(p.trail.soul.souls == 1028 && p.trail.wins == 0 && p.played == 0)
    }

    private fun backup(dir: File) {
        val p = Profile(dir)
        p.volume = 2
        p.save()
        p.volume = 3
        p.save()
        val file = File(dir, "profile.properties")
        val bytes = file.readBytes()
        repeat(10) { p.save() }
        check(bytes.contentEquals(file.readBytes()))
        file.writeBytes(bytes.copyOf(10))
        val restored = Profile(dir)
        check(restored.warning.isNotBlank() && restored.volume == 2)
        restored.volume = 4
        restored.save()
        check(Profile(dir).volume == 4)
    }

    @JvmStatic fun main(args: Array<String>) {
        val dir = Files.createTempDirectory("naiquan-pc-tests").toFile()
        val fresh = File(dir, "fresh")
        val fixture = File(dir, "seed")
        val recovery = File(dir, "recovery")
        try {
            cleanStart(fresh)
            story(fresh)
            seed(fixture)
            backup(recovery)
            println("CampaignTest passed: locks, training, pause/retry, independent stars, rematches, seed, expedition and backup")
        } finally {
            for (slot in listOf(fresh, fixture, recovery)) {
                for (name in listOf("profile.properties", "profile.bak", "profile.new", "backup.new"))
                    File(slot, name).delete()
                slot.delete()
            }
            dir.delete()
        }
    }
}
