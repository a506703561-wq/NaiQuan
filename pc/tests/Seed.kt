package dev.naiquan

import java.io.File
import java.util.Properties

/** Build-time fixture only. The production game never imports a test save. */
object Seed {
    @JvmStatic fun main(args: Array<String>) {
        val dir = File(args.single())
        check(dir.isDirectory || dir.mkdirs())
        val destination = File(dir, "profile.properties")
        require(!destination.exists() && !File(dir, "profile.bak").exists()) {
            "Seed requires a fresh output directory. Refusing to replace an existing profile."
        }
        val data = Properties()
        val run = TrailRun { data.setProperty("trail", it) }
        with(run.soul) {
            for (rank in 0..15) for (boss in TrailBoss.entries) check(clear(rank, boss) > 0)
            awaken()
            unlockBreak()
            SoulGlove.entries.filterNot(::owns).forEach { check(buy(it)) }
            for (branch in 0..2) repeat(3) { check(upgrade(branch)) }
            equip(SoulGlove.PRACTICE)
        }
        run.saveSoul()
        data.setProperty("awoken", "true")
        data.setProperty("tutorial", "true")
        data.setProperty("learned", GymSkill.entries.fold(0) { mask, skill -> mask or skill.mask }.toString())
        for (id in Campaign.mainIds) data.setProperty("star.$id", "7")
        writeProfile(destination, data)
        val restored = Profile(dir)
        check(restored.routeOpen && restored.stars == 36 && restored.awoken && !restored.pending)
        check(restored.warning.isEmpty() && restored.tutorial)
        check(GymSkill.entries.all { restored.learned and it.mask != 0 })
        check(restored.trail.stage == TrailStage.START && restored.trail.match == null && restored.trail.message.isEmpty())
        with(restored.trail.soul) {
            check((0..2).all { level(it) == 3 })
            check(SoulGlove.entries.all(::owns))
            check((0..15).all { rank -> TrailBoss.entries.all { cleared(rank, it) } })
            println("Verified 36 stars, awakening, all 48 boss/rank combinations, full wardrobe and training. Souls: $souls")
        }
    }
}
