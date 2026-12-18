package dev.naiquan

import android.content.Context
import android.os.SystemClock
import android.util.Base64
import com.pico.spatial.core.math.Vector3
import java.security.MessageDigest
import java.util.UUID
import kotlin.math.abs
import kotlin.math.floor

/**
 * Recognise a previously confirmed room, never restore a previous coordinate system.
 * Even a match goes through the normal survey/lock path with live anchors and floor.
 * No image, address, plane ID, mesh, player position or dimensions go into preferences.
 */
internal class RoomReview(context: Context) {
    // Display only. A profile is never reused on the strength of a prompt.
    enum class Progress { GATHERING, COMPARING, UNCONFIRMED, MATCHED }
    var progress = Progress.GATHERING
        private set
    private val prefs = context.getSharedPreferences("ring_review", Context.MODE_PRIVATE)
    private val salt by lazy { prefs.getString("salt", null) ?: UUID.randomUUID().toString() }
    private var sampling = false
    private var next = 0L
    private var deadline = 0L
    private var stableSince = 0L
    private var lastSeen = 0L
    private var source: List<RoomPlane>? = null
    private var support: RoomPlane? = null
    private var current: Set<String> = emptySet()
    private var stable: Set<String> = emptySet()

    fun begin() {
        stop()
        sampling = true
    }

    fun stop() {
        sampling = false
        next = 0L
        deadline = 0L
        resetCandidate()
    }

    private fun resetCandidate() {
        progress = Progress.GATHERING
        source = null
        support = null
        current = emptySet()
        stable = emptySet()
        stableSince = 0L
        lastSeen = 0L
    }

    fun matches(room: RoomSense, head: Vector3, height: Float, accepted: Boolean): Boolean {
        if (!sampling) return false
        val now = SystemClock.elapsedRealtime()
        if (now < next) return false
        next = now + 200L
        // Early manual acceptance must work even before the initial plane batch arrives.
        // Limit learning to the beginning of the session. Walking never changes rooms.
        if (accepted) {
            if (deadline == 0L) deadline = now + 8000L
            if (now >= deadline) { stop(); return false }
        }
        if (!room.snapshotReady || !room.hasPermission) {
            resetCandidate()
            return false
        }
        if (lastSeen != 0L && now - lastSeen > 550L) resetCandidate()
        val planes = room.planes
        val hit = roomFloor(planes, head, height)
        if (hit == null || hit.plane.kind != "FLOOR") {
            resetCandidate()
            return false
        }
        if (planes !== source || hit.plane !== support) {
            source = planes
            support = hit.plane
            current = signature(planes, hit)
        }
        lastSeen = now
        if (current.isEmpty()) {
            progress = Progress.GATHERING
            stable = emptySet()
            return false
        }
        val common = if (stable === current) current else stable.intersect(current)
        if (common.isEmpty()) {
            stable = current
            stableSince = now
            progress = if (!accepted && prefs.contains("verified_v1")) Progress.COMPARING
                       else Progress.GATHERING
            return false
        }
        stable = common
        if (now - stableSince < 600L) return false
        val previous = prefs.getStringSet("verified_v1", emptySet()).orEmpty()
        val match = stable.any { it in previous }
        if (accepted) {
            // A single asynchronous write only on a new stable, confirmed profile.
            if (!match) prefs.edit().putString("salt", salt).putStringSet("verified_v1", stable).apply()
            stop()
            return false
        }
        progress = when {
            match -> Progress.MATCHED
            previous.isNotEmpty() -> Progress.UNCONFIRMED
            else -> Progress.GATHERING
        }
        return match
    }

    private fun signature(planes: List<RoomPlane>, floorHit: RoomHit): Set<String> {
        val ground = floorHit.plane
        if (ground.area !in 1.5f..500f) return emptySet()
        val surfaces = planes.filter { it.kind == "WALL" || it.kind == "DOOR" || it.kind == "OPENING" }
        val edges = roomEdges(surfaces, ground, floorHit.point.y).first
            .filter { it.length in .55f..24f }
        val walls = edges.filter { it.type == LineType.WALL && it.length >= .85f }
        if (walls.size < 3 || edges.size > 20 ||
            walls.none { a -> walls.any { b -> abs(a.tangent.cross(b.tangent)) > .65f } }) return emptySet()

        // Pairwise distances and relative angles survive rotation, relocation and
        // changing scan order. Exclude furniture, people and synthetic gap segments.
        // A plain enclosure without openings is too ambiguous without a second cue.
        val plain = edges.none { it.type == LineType.OPENING }
        if (plain && ground.id == UUID(0L, 0L)) return emptySet()
        val perimeter = ground.outline.sumOf { it.length.toDouble() }.toFloat()
        if (perimeter !in 4f..200f) return emptySet()
        fun digest(phase: Float): String {
            fun bin(n: Float, step: Float) = floor(n / step + phase).toInt()
            val sizes = edges.map { (if (it.type == LineType.WALL) "w" else "o") + bin(it.length, .12f) }.sorted()
            val pairs = ArrayList<String>()
            for (i in edges.indices) for (j in 0 until i) {
                val a = edges[i]
                val b = edges[j]
                val gap = bin((a.center - b.center).length(), .12f)
                val angle = bin(abs(a.tangent.dot(b.tangent)), .07f)
                val openings = (if (a.type == LineType.OPENING) 1 else 0) + (if (b.type == LineType.OPENING) 1 else 0)
                pairs += "$openings/$gap/$angle"
            }
            pairs.sort()
            val fields = buildString {
                append(salt).append('|').append(phase).append('|')
                if (plain) append(ground.id)
                append('|').append(bin(ground.area, .5f)).append('|').append(bin(perimeter, .3f))
                append('|').append(sizes).append('|').append(pairs)
            }
            val hash = MessageDigest.getInstance("SHA-256").digest(fields.toByteArray())
            return Base64.encodeToString(hash, Base64.NO_WRAP)
        }
        // Two staggered quantisations tolerate small drift near a bin boundary.
        return setOf(digest(0f), digest(.5f))
    }
}
