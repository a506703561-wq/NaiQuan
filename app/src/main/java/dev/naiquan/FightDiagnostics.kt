package dev.naiquan

import android.content.Context
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Game-thread recorder. Only game enums, outcomes, counters and derived flags leave
 * this thread. Never serialize poses, Strike.mark, scene data, audio or device IDs.
 * Cues/impacts happen inside Fight.step, so their frame number joins them to the
 * matching STRIKE and STATE lines emitted immediately afterwards.
 */
internal class FightDiagnostics(private val g: Club) {
    // The local headset's logcat can roll over before a long expedition
    // ends. Keep only discrete UI actions and releases, never tracking data.
    private val menu = if (g.context.packageName == "dev.naiquan.localtest")
        MenuTrace { FightLogWriter.enqueueMenu(g.context.applicationContext, it) } else null
    fun ui(event: String) {
        Log.i("NaiQuan",event)
        menu?.record(System.currentTimeMillis(),event)
    }
    fun flushMenu() { menu?.flush() }
    private var fight: Fight? = null
    private var oldCue: ((Cue) -> Unit)? = null
    private var oldImpact: ((Part, Punch, Int, Int) -> Unit)? = null
    private var id = ""
    private var header = ""
    private var started = 0L
    private var flushed = 0L
    private var sampled = 0L
    private var previousFrame = 0L
    private var tick = 1
    private var urgent = false
    private val buffer = StringBuilder(4096)
    private var dropped = 0
    private var lastHands = -1
    private var lastInput = -1
    private var lastProgress = -1
    private var lastPhase: Phase? = null
    private var lastFollow: Follow? = null
    private var lastLeftReason = ""
    private var lastRightReason = ""
    private var frames = 0
    private var longest = 0L
    private val left = HandStats()
    private val right = HandStats()

    fun page() {
        val f = g.fight
        val keep = g.page == Page.PLAY || g.page == Page.PAUSE ||
            (g.continueFight && (g.page == Page.READY || g.page == Page.SCAN))
        if (fight != null && (!keep || f !== fight)) finish(g.page.name)
        if (g.page == Page.PLAY && f != null && fight == null) begin(f)
        if (fight == null) return
        line("PAGE", g.page.name)
        previousFrame = 0L
        urgent = true
        if (g.page != Page.PLAY) flush()
    }

    private fun begin(f: Fight) {
        lastMood=-1
        fight = f
        id = "fight-${System.currentTimeMillis()}-${serial.incrementAndGet()}"
        header = "NaiQuan fight-log/1 version=${g.version} mode=${g.mode} level=${f.level} " +
            "vr=${g.vr} arena=${g.activeStyle} readRings=${f.readRings} skill=${g.practice?.skill ?: "-"}" +
            (f.trail?.let { t ->
                " trail=${t.difficulty} floor=${t.node.depth+1} lane=${t.node.lane} node=${t.node.kind}" +
                    " boss=${t.boss ?: "-"} seed=${t.seed} entryHp=${t.hp} build=${t.build.items.joinToString(","){it.name}}"
            } ?: "") + "\n"
        started = SystemClock.elapsedRealtime()
        flushed = started
        tick = 1
        resetStats()
        oldCue = f.onCue
        oldImpact = f.onImpact
        f.onCue = { cue ->
            oldCue?.invoke(cue)
            val details = when (cue) {
                Cue.WARNING, Cue.PERFECT_TIME -> "move=${f.move} guard=${f.guard} dodge=${f.dodge} " +
                    "qteMs=${ms(f.qte)} read=${f.readRing} target=${f.readPart} violet=${f.violetBeat}"
                Cue.RING -> "phase=${f.phase} part=${f.hitPart} segments=${f.rushLitSegments} " +
                    "follow=${f.follow}/${f.followHits} airHits=${f.barrageHits}"
                Cue.BLOCK, Cue.PERFECT -> "hands=${f.playerBlockHands} perfect=${f.playerBlockPerfect}"
                Cue.HURT -> "hands=${f.playerHurtHands} hp=${f.hp.toInt()} stunMs=${ms(f.stun)}"
                Cue.DODGE -> "perfect=${f.lastPerfect}"
                Cue.COMBO -> "combo=${f.combo}"
                Cue.MISS -> "whiff=${f.whiffId} correction=${f.readCorrection.ifEmpty { f.readMistake }}"
                Cue.LESSON -> "step=${f.lesson} failures=${f.failures}"
                else -> "phase=${f.phase}"
            }
            line("CUE", "id=${f.cueId} $cue $details")
            urgent = true
        }
        f.onImpact = { part, punch, power, side ->
            oldImpact?.invoke(part, punch, power, side)
            line("IMPACT", "id=${f.hitId} side=$side punch=$punch motion=${f.hitMotion} part=$part power=$power " +
                "blocked=${f.hitBlocked} armor=${f.hitArmor} critical=${f.hitCritical} nova=${f.hitNova} naturalHeavy=${f.hitNaturalHeavy}")
            urgent = true
        }
    }

    private var lastMood=-1
    fun frame(dt: Float, input: Controls? = null) {
        val f = fight ?: return
        val now = SystemClock.elapsedRealtime()
        val m = g.motion
        if(f.moodVisible && lastMood!=f.moodSerial){
            lastMood=f.moodSerial
            line("MOOD","phase=${f.mood} id=$lastMood form=${f.foe} guard=${f.guardPart}")
        }
        val l = m.diagnosticHand(true)
        val r = m.diagnosticHand(false)
        val updates = m.diagnosticUpdates
        left.count(l, updates and 1 != 0)
        right.count(r, updates and 2 != 0)
        frames++
        if (previousFrame != 0L) longest = maxOf(longest, now - previousFrame)
        previousFrame = now
        val hands = l or (r shl 10) or (if (m.headValid) 1 shl 20 else 0) or
            (m.chargeZoneMask shl 21) or ((m.chargeOwner + 1) shl 23) or (m.returnMask shl 25)
        val flags = if (input == null) -1 else controls(input)
        val progress = bucket(m.leftCharge) + 10 * bucket(m.rightCharge) + 100 * bucket(m.evadeProgress)
        val reasonL = m.chargeReason(true)
        val reasonR = m.chargeReason(false)
        val changed = hands != lastHands || flags != lastInput || progress != lastProgress ||
            reasonL != lastLeftReason || reasonR != lastRightReason || f.phase != lastPhase || f.follow != lastFollow
        if (input != null && input.strikes.isNotEmpty()) {
            for (s in input.strikes) {
                strike(s, false)
                s.partner?.let { strike(it, true) }
            }
            urgent = true
        }
        if (input != null && (input.shake != 0 || input.feint && flags != lastInput)) urgent = true
        if (progress != lastProgress && (m.leftCharge >= .999f || m.rightCharge >= .999f)) urgent = true
        val age = now - sampled
        if (urgent || age >= 1500L || (changed && age >= 120L)) {
            val source = when {
                input != null -> "player"
                f.resuming -> "resume"
                g.practice?.showing == true -> "demo"
                else -> "wait"
            }
            val active = if (input == null) "-" else buildString {
                if (input.tracked) append("tracked,")
                if (input.leftGuard) append("guardL,")
                if (input.rightGuard) append("guardR,")
                if (input.cover) append("cover,")
                if (input.duck) append("duck,")
                if (input.lean) append("lean,")
                if (input.taunt) append("taunt,")
                if (input.pending) append("pending,")
                if (input.feint) append("feint,")
                if (input.shake != 0) append("shake=${input.shake},")
                if (input.dashHand != 0) append("dash=${input.dashHand},")
                if (input.finishingHand != 0) append("finish=${input.finishingHand},")
                if (input.guards.isNotEmpty()) append("subsamples=${input.guards.size},")
            }.trimEnd(',').ifEmpty { "none" }
            line("STATE", "source=$source phase=${f.phase} foe=${f.foe} clockMs=${ms(f.time)} " +
                "frames=$frames maxGapMs=$longest dtMs=${ms(dt)} head=${m.headValid} both=${m.trackedHands} " +
                "paused=${f.paused} canDefend=${f.canDefend} stamina=${f.stamina.toInt()} " +
                "L=${left.describe(l, m.leftCharge, reasonL)} R=${right.describe(r, m.rightCharge, reasonR)} " +
                "zone=${m.chargeZoneMask} owner=${m.chargeOwner} chargeCueAllowed=${input != null && f.chargeCueAllowed} " +
                "return=${m.returnMask} input=$active hint=${m.punchHint.ifEmpty { "-" }} " +
                "evade=${percent(m.evadeProgress)}% cmLeft=${m.evadeCmLeft} " +
                "guard=${f.guard} dodge=${f.dodge} qteMs=${ms(f.qte)} read=${f.readRing} solved=${f.readSuccessId} " +
                "mood=${f.mood} moodMs=${ms(f.moodAge)} opening=${f.weakPhaseTarget} shakes=${f.shakes} " +
                "braced=${f.bracedReturn} posture=${f.guardPart} break=${f.breakValue.toInt()} " +
                "combo=${if (f.comboTime > 0f) f.combo else "-"} next=${f.nextPunch} nextLeft=${f.nextLeft} " +
                "follow=${f.follow}/${f.followHits} lesson=${f.lesson}/${f.failures} correction=${f.followCorrection ?: f.readCorrection}")
            resetStats()
            sampled = now
            lastHands = hands
            lastInput = flags
            lastProgress = progress
            lastPhase = f.phase
            lastFollow = f.follow
            lastLeftReason = reasonL
            lastRightReason = reasonR
            urgent = false
        }
        tick++
        if (now - flushed >= 4000L) flush()
    }

    private fun strike(s: Strike, partner: Boolean) {
        val side = if (s.left) "L" else "R"
        line("STRIKE", "hand=$side partner=$partner punch=${s.type} motion=${s.motionType} alternate=${s.alternate} " +
            "heavy=${s.heavy} dash=${s.dash} part=${s.part} side=${s.sideContact} guard=${s.guardAtContact} " +
            "targetHit=${s.targetHit} ring=${s.ring} delayMs=${ms(s.contactDelay)} " +
            "travelCm=${(s.travel*100).toInt()} speedCmSec=${(s.speed*100).toInt()} " +
            "dxCm=${(s.dx*100).toInt()} dyCm=${(s.dy*100).toInt()} dzCm=${(s.dz*100).toInt()} " +
            "riseCm=${(s.measuredLift*100).toInt()} inwardCm=${(s.measuredInward*100).toInt()}")
    }

    private fun resetStats() {
        frames = 0
        longest = 0L
        left.reset()
        right.reset()
    }

    private fun finish(reason: String) {
        val f = fight ?: return
        f.onCue = oldCue
        f.onImpact = oldImpact
        oldCue = null
        oldImpact = null
        line("END", "exit=$reason resolved=${f.resolved} win=${f.won} ko=${f.ko} score=${f.score} " +
            "hits=${f.hits} crits=${f.crits} parries=${f.parries} interrupts=${f.interrupts} " +
            "hurt=${f.playerHurtId} whiffs=${f.whiffId} hp=${f.hp.toInt()} enemyHp=${f.enemyHp.toInt()}")
        flush()
        fight = null
    }

    fun close() {
        flushMenu()
        finish("dispose")
    }
    fun powerSound(message:String) {
        if(fight!=null)line("AUDIO",message)
    }

    private fun line(kind: String, fields: String) {
        if (buffer.length >= 48 * 1024 && kind != "END") {
            dropped++
            return
        }
        buffer.append('+').append(SystemClock.elapsedRealtime() - started)
            .append(" f=").append(tick).append(' ').append(kind).append(' ').append(fields).append('\n')
    }

    private fun flush() {
        if (dropped != 0) buffer.append("DROPPED ").append(dropped).append('\n')
        if (buffer.isNotEmpty()) FightLogWriter.enqueue(g.context.applicationContext, id, header, buffer.toString())
        buffer.setLength(0)
        dropped = 0
        flushed = SystemClock.elapsedRealtime()
    }

    private class HandStats {
        private var fresh = 0
        private var held = 0
        private var missing = 0
        private var reacquired = 0
        fun reset() { fresh = 0; held = 0; missing = 0; reacquired = 0 }
        fun count(bits: Int, updated: Boolean) {
            if (updated) fresh++
            if (bits and 4 != 0) held++
            if (bits and 1 == 0) missing++
            if (bits and 512 != 0) reacquired++
        }
        fun describe(bits: Int, charge: Float, reason: String) = buildString {
            append(when { bits and 1 == 0 -> "lost"; bits and 2 != 0 -> "controller"; else -> "hand" })
            if (bits and 4 != 0) append(",cached")
            if (bits and 8 != 0) append(",fist")
            if (bits and 16 != 0) append(",open")
            if (bits and 32 != 0) append(",measuredFist")
            if (bits and 64 != 0) append(",measuredPalm")
            if (bits and 128 != 0) append(",curl")
            if (bits and 256 != 0) append(",uiBlocked")
            append(",charge=${percent(charge)}%,reason=$reason,new=$fresh,cached=$held,lost=$missing,regained=$reacquired")
        }
    }

    private companion object {
        val serial = AtomicInteger()
        fun ms(seconds: Float) = (seconds * 1000f).toInt()
        fun percent(p: Float) = if (p >= .999f) 100 else (p.coerceAtLeast(0f) * 100f).toInt()
        fun bucket(p: Float) = if (p <= 0f) 0 else 1 + percent(p) / 25
        fun controls(c: Controls) = (if (c.tracked) 1 else 0) or (if (c.leftGuard) 2 else 0) or
            (if (c.rightGuard) 4 else 0) or (if (c.cover) 8 else 0) or (if (c.lean) 16 else 0) or
            (if (c.duck) 32 else 0) or (if (c.pending) 64 else 0) or (if (c.taunt) 128 else 0) or
            (if (c.feint) 256 else 0) or ((c.shake + 1) shl 9) or ((c.dashHand + 1) shl 11)
    }
}

/** One bounded queue across activity recreation. An unavailable disk must never stall a fight. */
private object FightLogWriter {
    private val files = FightLogFiles()
    private val worker = ThreadPoolExecutor(0, 1, 10L, TimeUnit.SECONDS, ArrayBlockingQueue<Runnable>(6),
        { run -> Thread(run, "NaiQuan-FightLog") }, ThreadPoolExecutor.DiscardOldestPolicy())
    private var warned = false

    fun enqueueMenu(context: Context, body: String) {
        worker.execute {
            try {
                val dir = context.getExternalFilesDir(null) ?: return@execute
                MenuTrace.append(dir,body)
            } catch (e: Exception) {
                Log.w("NaiQuan","Menu log unavailable (${e.javaClass.simpleName})")
            }
        }
    }

    fun enqueue(context: Context, id: String, header: String, body: String) {
        worker.execute {
            try {
                val root = context.getExternalFilesDir(null) ?: throw IOException()
                files.append(File(root, "fight-logs"), id, header, body)
                warned = false
            } catch (e: Exception) {
                if (!warned) Log.w("NaiQuan", "Fight log unavailable (${e.javaClass.simpleName})")
                warned = true
            }
        }
    }
}

internal class MenuTrace(private val dispatch: (String) -> Unit) {
    private val pending = StringBuilder()
    private var lines = 0
    fun record(now: Long, event: String) {
        pending.append(now).append(' ').append(event).append('\n')
        if (++lines >= 16) flush()
    }
    fun flush() {
        if (lines == 0) return
        dispatch(pending.toString())
        pending.clear()
        lines = 0
    }
    companion object {
        fun append(dir: File, body: String) {
            val file = File(dir, "menu.log")
            val bytes = body.toByteArray()
            if (file.length() + bytes.size > 65536 && file.exists())
                Files.move(file.toPath(),File(dir,"menu.previous.log").toPath(),StandardCopyOption.REPLACE_EXISTING)
            file.appendBytes(bytes)
        }
    }
}

/** Called by the single writer. Six fight IDs, each with at most two UTF-8 segments. */
internal class FightLogFiles(private val limit: Int = 256 * 1024) {
    private val pattern = Regex("""fight-\d+-\d+(?:\.previous)?\.log""")
    private val validId = Regex("""fight-\d+-\d+""")
    private var current = ""

    fun append(dir: File, id: String, header: String, body: String) {
        val title = header.toByteArray()
        val bytes = body.toByteArray()
        require(validId.matches(id) && title.size + bytes.size <= limit)
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException()
        if (current != id) {
            prune(dir, id)
            current = id
        }
        val file = File(dir, "$id.log")
        if (file.length() + bytes.size > limit) {
            Files.move(file.toPath(), File(dir, "$id.previous.log").toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
        val fresh = file.length() == 0L
        FileOutputStream(file, true).use {
            if (fresh) it.write(title)
            it.write(bytes)
        }
    }

    private fun prune(dir: File, id: String) {
        val logs = (dir.listFiles() ?: throw IOException()).filter { it.isFile && pattern.matches(it.name) }
            .groupBy { it.name.substringBefore('.') }
        for (entry in logs.filterKeys { it != id }.values.sortedByDescending { files ->
            files.maxOf { it.lastModified() }
        }.drop(5)) {
            for (file in entry) if (!file.delete() && file.exists()) throw IOException()
        }
    }
}
