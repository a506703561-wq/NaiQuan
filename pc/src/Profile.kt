package dev.naiquan

import dev.naiquan.data.LevelRecords
import dev.naiquan.data.RunRecord
import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.*
import java.util.Properties
import java.util.zip.CRC32

internal enum class Mode { STORY, SECRET, FREE, LESSON, TRAIN, ENDLESS, CHAOS, EXPEDITION }

/**
 * One PC save for the profile, wallet and route. An atomic rename is the
 * commit point. Never overwrite the backup with a damaged primary file.
 * The controller calls save at decisions and phase boundaries, not per frame.
 */
internal class Profile(private val dir: File) {
    private val file = File(dir, "profile.properties")
    private val backup = File(dir, "profile.bak")
    private fun read(src: File): Properties? = runCatching {
        if (src.length() !in 1..1_048_576) return null
        val data = src.readBytes()
        val end = data.indexOf(10.toByte())
        require(end in 1..40)
        val expected = String(data, 0, end, Charsets.US_ASCII).removePrefix("# PC1 ").toLong(16)
        val body = data.copyOfRange(end + 1, data.size)
        require(CRC32().apply { update(body) }.value == expected)
        Properties().apply { body.inputStream().use { load(it) } }
    }.getOrNull()

    private val primary = read(file)
    private var validPrimary = primary != null
    private val values = primary ?: read(backup) ?: Properties()
    private var committed = Properties().apply { putAll(this@Profile.values) }
    var warning = when {
        validPrimary || !file.exists() && !backup.exists() -> ""
        values.isNotEmpty() -> "存档损坏，已恢复上一次备份"
        else -> "存档无法读取，本次从头开始"
    }
        private set

    private fun number(key: String, default: Int = 0, max: Int = Int.MAX_VALUE) =
        values.getProperty(key)?.toIntOrNull()?.takeIf { it in 0..max } ?: default
    private fun flag(key: String, default: Boolean = false) =
        values.getProperty(key)?.toBooleanStrictOrNull() ?: default
    private fun put(key: String, value: Any) { values.setProperty(key, value.toString()) }
    private fun runRecord(key: String): RunRecord? {
        val fields = values.getProperty(key)?.split(',')?.takeIf { it.size == 3 } ?: return null
        val cs = fields[0].toIntOrNull()?.takeIf { it >= 0 } ?: return null
        val score = fields[1].toIntOrNull()?.takeIf { it >= 0 } ?: return null
        return RunRecord(cs, score, fields[2].toBooleanStrictOrNull() ?: return null)
    }

    val medals = IntArray(23) { number("star.$it", max = 7) }
    val records = Array(23) { LevelRecords(runRecord("fast.$it")?.takeIf { r -> r.won }, runRecord("best.$it")) }
    val habits = IntArray(16) { number("habit.$it") }
    val stars get() = FinalRoute.stars(medals)
    val routeOpen get() = FinalRoute.open(medals)
    val last get() = FinalRoute.firstUncleared(medals)
    val awoken get() = flag("awoken")
    val pending get() = flag("ending")
    val played get() = number("played")
    val won get() = number("won")
    val high get() = number("high")
    val record get() = number("record")
    val hits get() = number("hits")
    val perfect get() = flag("perfect")
    val flurry get() = flag("flurry")
    val tutorial get() = flag("tutorial")
    var readRings = flag("rings", true)
    var arena = number("arena", max = ArenaChoice.labels.lastIndex)
    var focus = number("focus", max = focusNames.lastIndex)
    var volume = number("volume", 8, 10)
    var music = number("music", 4, 10)
    var learned = number("learned", max = 0xffff)
    val trail = TrailRun(values.getProperty("trail")) {
        put("trail", it)
        save()
    }

    init {
        val dawn = awoken && trail.soul.awaken()
        val legend = TrailBoss.entries.all(trail::unlocked) && trail.soul.unlockLegend()
        if (dawn || legend) trail.saveSoul()
    }

    fun outcome(level: Int) = values.getProperty("outcome.$level")?.toBooleanStrictOrNull()

    fun finishEnding() {
        if (!pending) return
        put("ending", false)
        put("awoken", true)
        trail.soul.awaken()
        trail.saveSoul()
    }

    // Grade once on declaration. A subsequent knockout sequence may increase
    // this bout's final score but must never award another star or victory.
    private var counted: Fight? = null
    private var previous = LevelRecords()
    fun record(f: Fight, mode: Mode, streak: Int) {
        if (!f.resolved || f.training || f.trail != null) return
        if (mode == Mode.LESSON) {
            put("tutorial", true)
            save()
            return
        }
        val id = f.level
        val ranked = mode == Mode.STORY || mode == Mode.SECRET
        if (f !== counted) {
            counted = f
            previous = records[id]
            if (mode == Mode.STORY && id in Campaign.mainIds) medals[id] = medals[id] or f.stars
            if (FinalRoute.ending(mode == Mode.SECRET, f.won, awoken)) put("ending", true)
            put("played", played + 1)
            if (f.won) put("won", won + 1)
            put("hits", hits + f.hits)
            put("record", maxOf(record, streak))
            if (f.freeBoss == null) put("outcome.$id", f.won)
            if (f.earnedPerfect) put("perfect", true)
        }
        if (f.allRings) put("flurry", true)
        put("high", maxOf(high, f.score))
        if (ranked) {
            val row = previous.including(RunRecord(f.clearCentis, f.score, f.won))
            records[id] = row
            row.fastest?.let { put("fast.$id", "${it.centis},${it.score},${it.won}") }
            row.best?.let { put("best.$id", "${it.centis},${it.score},${it.won}") }
        }
        save()
    }

    private fun install(src: File, dst: File) {
        try {
            Files.move(src.toPath(), dst.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(src.toPath(), dst.toPath(), REPLACE_EXISTING)
        }
    }

    fun save() {
        put("rings", readRings)
        put("arena", arena)
        put("focus", focus)
        put("volume", volume)
        put("music", music)
        put("learned", learned)
        habits.forEachIndexed { i, v -> put("habit.$i", v) }
        Campaign.mainIds.forEach { put("star.$it", medals[it]) }
        if (committed == values) return
        try {
            if (!dir.isDirectory && !dir.mkdirs()) throw IOException("Save directory unavailable")
            val tmp = File(dir, "profile.new")
            writeProfile(tmp, values)
            if (validPrimary && file.isFile) {
                val prev = File(dir, "backup.new")
                file.copyTo(prev, overwrite = true)
                install(prev, backup)
            }
            install(tmp, file)
            validPrimary = true
            committed = Properties().apply { putAll(this@Profile.values) }
            warning = ""
        } catch (failure: IOException) {
            warning = "存档写入失败，请检查磁盘空间或权限"
            System.err.println("Save failed: ${failure.message}")
        }
    }
}

internal fun writeProfile(file: File, values: Properties) {
    val body = java.io.ByteArrayOutputStream().apply { values.store(this, null) }.toByteArray()
    val checksum = CRC32().apply { update(body) }.value.toString(16)
    file.outputStream().use {
        it.write("# PC1 $checksum\n".toByteArray(Charsets.US_ASCII))
        it.write(body)
    }
}
