package dev.naiquan

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** World XZ in metres. Always pass the loop captured at pointer down and the
 * total drag from that point. A rejected frame must not move the drag origin. */
internal object RingEdit {
    private const val EPS = .0001f
    private const val SEAM = .0181f // ArenaBoundary.create omits bridges up to 18 mm.
    private const val MIN_EDGE = .05f
    private const val MAP_SNAP = .085f
    private const val GRIP_SNAP = .025f
    private const val WALL_END = .025f

    private fun Footprint.finite() = x.isFinite() && z.isFinite()

    /** Strict interior, for either winding and for concave rooms. Treat each
     * measured join as a single vertex even before the first drag. */
    internal fun contains(edges: List<BoundaryEdge>, point: Footprint): Boolean {
        if (edges.size < 3 || !point.finite()) return false
        var inside = false
        for (i in edges.indices) {
            val edge = edges[i]
            val a = edge.a
            val b = edges[(i + 1) % edges.size].a
            if (!a.finite() || !edge.b.finite() || (edge.b - b).length() > SEAM) return false
            val d = b - a
            val length = d.length()
            if (!length.isFinite() || length <= EPS) return false
            val v = point - a
            val side = d.cross(v)
            val tolerance = EPS * length
            if (abs(side) <= tolerance && d.dot(v) in -tolerance..(d.dot(d) + tolerance)) return false
            if ((a.z > point.z) != (b.z > point.z) && (side > 0f) == (d.z > 0f)) inside = !inside
        }
        return inside
    }

    fun move(
        edges: List<BoundaryEdge>, index: Int, corner: Boolean, delta: Footprint,
        player: Footprint, walls: List<BoundaryEdge>, directGrip: Boolean = false
    ): List<BoundaryEdge>? {
        val n = edges.size
        if (n < 3 || index !in edges.indices || !delta.finite() || !player.finite()) return null
        for (i in edges.indices) {
            val e = edges[i]
            if (!e.a.finite() || !e.b.finite() || !e.length.isFinite() || e.length <= EPS ||
                (e.b - edges[(i + 1) % n].a).length() > SEAM) return null
        }
        val prev = (index + n - 1) % n
        val next = (index + 1) % n
        val a = edges[index].a
        val b = edges[next].a
        val width = (b - a).length()
        val direction = (b - a).unit()
        val shift = direction.turn().dot(delta)
        val area = area2(edges)
        if (!area.isFinite() || abs(area) < .001f) return null

        fun edit(start: Footprint, end: Footprint): List<BoundaryEdge>? {
            if (!start.finite() || !end.finite()) return null
            fun vertex(i: Int) = when (i) {
                index -> start
                next -> end
                else -> edges[i].a
            }
            val out = ArrayList<BoundaryEdge>(n)
            for (i in edges.indices) {
                val old = edges[i]
                val from = vertex(i)
                val to = vertex((i + 1) % n)
                if (old.a == from && old.b == to) {
                    out.add(old)
                    continue
                }
                val span = to - from
                val length = span.length()
                // Keep short joins already present in the scan, but do not
                // create a sliver or let a sliding rail reverse its neighbours.
                val original = (edges[(i + 1) % n].a - old.a).length()
                if (!length.isFinite() || length <= EPS || length + EPS < min(MIN_EDGE, original)) return null
                if (!corner && i == index && span.dot(direction) <= EPS) return null
                if (!corner && (i == next || i == prev) && span.dot(old.tangent) < -.999f * length) return null
                val edge = old.copy(a = from, b = to)
                val moved = i == index || i == prev || !corner && i == next
                out.add(if (moved) classify(edge, old, walls) else edge)
            }
            val newArea = area2(out)
            if (!newArea.isFinite() || abs(newArea) < .001f || (newArea > 0f) != (area > 0f)) return null
            if (!contains(out, player) || !simple(out)) return null
            return out
        }

        // A few centimetres at arm's length already make a deliberate
        // gesture. Keep the wider snap for the scaled-down map only.
        val snap = if (directGrip) GRIP_SNAP else MAP_SNAP
        if (corner) {
            val target = a + delta
            if (delta.length() > EPS) {
                snapCorner(target, walls, snap)?.let { edit(it, b) }?.let { return it }
            }
            return edit(target, b)
        }
        if (abs(shift) <= EPS) return edit(a, b)

        val before = a - edges[prev].a
        val after = edges[(next + 1) % n].a - b
        val line = a + direction.turn() * shift
        val start = slide(a, before, line, direction, width)
        val end = slide(b, after, line, direction, width)
        if (!start.finite() || !end.finite()) return null

        // Test both ends, not just the centre: a short piece of wall must
        // never become a whole wall across a doorway. The raw movement is
        // still available if the snapped result would cut through the player.
        var best = snap
        var snapped: List<BoundaryEdge>? = null
        for (wall in walls) {
            if (!wall.measured() || abs(direction.dot(wall.tangent)) < .99f) continue
            val distance = max(wall.distance(start), wall.distance(end))
            if (distance > best) continue
            val x = slide(a, before, wall.a, wall.tangent, width)
            val y = slide(b, after, wall.a, wall.tangent, width)
            if (!wall.covers(x, y, WALL_END)) continue
            val candidate = edit(x, y) ?: continue
            if (candidate[index].type != LineType.WALL) continue
            snapped = candidate
            best = distance
        }
        return snapped ?: edit(start, end)
    }

    /** Intersect with the neighbour's supporting line. Fade the tangential
     * component for nearly parallel segments so a small drag cannot send
     * their shared endpoint metres away. The normal displacement stays exact. */
    private fun slide(p: Footprint, side: Footprint, line: Footprint, axis: Footprint, width: Float): Footprint {
        val neighbour = side.unit()
        val normal = axis.turn()
        val distance = (line - p).dot(normal)
        val k = neighbour.dot(normal)
        var along = distance * neighbour.dot(axis) * k / max(k * k, .09f)
        if (abs(k) < .65f) {
            val limit = min(width, side.length()) * .35f
            along = along.coerceIn(-limit, limit)
        }
        return p + normal * distance + axis * along
    }

    private fun BoundaryEdge.measured() = type == LineType.WALL && length.isFinite() && length >= MIN_EDGE

    private fun snapCorner(p: Footprint, walls: List<BoundaryEdge>, snap: Float): Footprint? {
        var best = snap
        var corner = snap * .65f
        var onLine: Footprint? = null
        var end: Footprint? = null
        for (wall in walls) {
            if (!wall.measured()) continue
            val near = wall.nearest(p)
            val d = (near - p).length()
            if (d < best) { best = d; onLine = near }
            val da = (wall.a - p).length()
            val db = (wall.b - p).length()
            if (da < corner) { corner = da; end = wall.a }
            if (db < corner) { corner = db; end = wall.b }
        }
        return end ?: onLine
    }

    private fun BoundaryEdge.covers(from: Footprint, to: Footprint, tolerance: Float): Boolean {
        fun on(p: Footprint): Boolean {
            val v = p - a
            return abs(v.cross(tangent)) <= .001f && v.dot(tangent) in -tolerance..(length + tolerance)
        }
        return on(from) && on(to)
    }

    private fun classify(edge: BoundaryEdge, old: BoundaryEdge, walls: List<BoundaryEdge>): BoundaryEdge {
        if (old.type == LineType.OPENING && old.covers(edge.a, edge.b, EPS)) return edge
        var wall = old.takeIf { it.type == LineType.WALL && it.covers(edge.a, edge.b, EPS) }
        for (w in walls) {
            if (!w.length.isFinite() || w.length <= EPS) continue
            if (w.type == LineType.OPENING && abs(w.tangent.dot(edge.tangent)) >= .99f) {
                val a = w.a - edge.a
                val b = w.b - edge.a
                if (abs(a.cross(edge.tangent)) > .045f || abs(b.cross(edge.tangent)) > .045f) continue
                val x = a.dot(edge.tangent)
                val y = b.dot(edge.tangent)
                if (min(edge.length, max(x, y)) - max(0f, min(x, y)) > EPS)
                    return edge.copy(type = if (w.covers(edge.a, edge.b, WALL_END)) LineType.OPENING else LineType.GAP)
            } else if (w.measured() && w.covers(edge.a, edge.b, WALL_END)) wall = w
        }
        return if (wall == null) edge.copy(type = LineType.GAP)
            else edge.copy(type = LineType.WALL, height = wall.height)
    }

    private fun area2(edges: List<BoundaryEdge>): Float {
        val origin = edges.first().a
        var area = 0f
        for (i in 1 until edges.lastIndex)
            area += (edges[i].a - origin).cross(edges[i + 1].a - origin)
        return area
    }

    private fun simple(edges: List<BoundaryEdge>): Boolean {
        for (i in edges.indices) {
            val a = edges[i]
            val next = edges[(i + 1) % edges.size]
            if (a.tangent.dot(next.tangent) < -.9999f) return false
            for (j in i + 2 until edges.size) {
                if (i == 0 && j == edges.lastIndex) continue
                if (intersects(a, edges[j])) return false
            }
        }
        return true
    }

    /** Closed segments, including grazing an unrelated vertex and collinear overlap. */
    private fun intersects(a: BoundaryEdge, b: BoundaryEdge): Boolean {
        fun separate(x: Float, y: Float, u: Float, v: Float) =
            max(x, y) + EPS < min(u, v) || max(u, v) + EPS < min(x, y)
        if (separate(a.a.x, a.b.x, b.a.x, b.b.x) || separate(a.a.z, a.b.z, b.a.z, b.b.z)) return false
        fun oneSide(e: BoundaryEdge, other: BoundaryEdge): Boolean {
            val x = (other.a - e.a).cross(e.tangent)
            val y = (other.b - e.a).cross(e.tangent)
            return x > EPS && y > EPS || x < -EPS && y < -EPS
        }
        return !oneSide(a, b) && !oneSide(b, a)
    }
}
