package dev.naiquan

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.NonSkippableComposable
import androidx.compose.runtime.key as nodeKey
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

// The art and touch beds share these dimensions. Leave room between rows
// for an index finger and between columns for each fork to be visible.
private val TrailNode.chapterEnd get() = (depth + 1) % TrailMap.CHAPTER_SIZE == 0
private val TrailNode.chartX get() = if (chapterEnd) 710 else 60 + depth % TrailMap.CHAPTER_SIZE * 158
private val TrailNode.chartY get() = 35 + lane * 74
private val TrailNode.halfWidth get() = if (chapterEnd) 76 else 56
private val TrailNode.halfHeight get() = if (chapterEnd) 53 else 31
private enum class Stop { PASSED, PICKED, OPEN, AHEAD, CLOSED }
private class Link(val path: Path, val tone: Color, val weight: Float)

/** Paths come from the same adjacency lists as the selection rules. Only the
 * current column registers touch targets. Preview never commits a move. */
@NonSkippableComposable
@Composable internal fun ControlsUi.trailChart(trail: TrailRun, selected: Int, pick: (Int) -> Unit) {
    val map = trail.map
    val depth = trail.depth
    val start = depth - depth % TrailMap.CHAPTER_SIZE
    val nodes = (start until start + TrailMap.CHAPTER_SIZE).flatMap { map.row(it) }
    val choices = trail.choices
    val history = trail.history.toList()
    val exits = map.choices(depth + 1, selected)
    fun state(node: TrailNode): Stop = when {
        node.depth < depth && history.getOrNull(node.depth) == node.lane -> Stop.PASSED
        node.depth < depth -> Stop.CLOSED
        node.depth == depth && node !in choices -> Stop.CLOSED
        node.depth == depth && node.lane == selected -> Stop.PICKED
        node.depth == depth -> Stop.OPEN
        node.depth == depth + 1 && node !in exits -> Stop.CLOSED
        else -> Stop.AHEAD
    }
    Box(Modifier.size(792.dp, 218.dp).drawWithCache {
        val unit = 1.dp.toPx()
        val links = mutableListOf<Link>()
        for (a in nodes) {
            if (a.chapterEnd) continue
            val from = state(a)
            for (b in map.choices(a.depth + 1, a.lane)) {
                val to = state(b)
                // Stagger the sockets at both ends. A crossing is not a junction.
                val side = b.lane - a.lane
                val x = (a.chartX + a.halfWidth - 6) * unit
                val y = (a.chartY + side * 13) * unit
                val u = (b.chartX - b.halfWidth + 6) * unit
                val v = (b.chartY - side * (if (b.chapterEnd) 26 else 13)) * unit
                val arm = (u - x) * .40f
                val path = Path().apply {
                    moveTo(x, y)
                    cubicTo(x + arm, y, u - arm, v, u, v)
                }
                links += when {
                    from == Stop.PASSED && to == Stop.PASSED -> Link(path, aqua, 4f)
                    from == Stop.PASSED && to == Stop.PICKED -> Link(path, gold, 4.5f)
                    from == Stop.PASSED && to == Stop.OPEN -> Link(path, aqua, 3.2f)
                    from == Stop.PICKED -> Link(path, gold.copy(alpha = .86f), 3f)
                    from == Stop.CLOSED || to == Stop.CLOSED -> Link(path, sub.copy(alpha = .20f), 1.5f)
                    else -> Link(path, sub.copy(alpha = .55f), 2f)
                }
            }
        }
        links.sortBy { it.weight }
        onDrawBehind {
            for (edge in links) {
                drawPath(edge.path, ink, style = Stroke((edge.weight + 3f) * unit))
                drawPath(edge.path, edge.tone, style = Stroke(edge.weight * unit))
            }
        }
    }) {
        for (node in nodes) nodeKey(node.depth, node.lane) {
            val mark = state(node)
            val fitting = node.kind == TrailKind.EVENT && TrailEvents.onMap(map,node,trail.rank).options.first().fit>0
            val lane = when (node.lane) { 0 -> "上路"; 1 -> "中路"; else -> "下路" }
            val detail = when {
                fitting -> "定向补套"
                node.outpost -> "据点 · ${Campaign[node.level].name}"
                node.boss != null -> node.boss.label
                node.isFight -> Campaign[node.level].name
                else -> ""
            }
            val name = "第${node.depth + 1}层 $lane ${node.kind.label} $detail"
            val position = Modifier.offset((node.chartX - node.halfWidth).dp, (node.chartY - node.halfHeight).dp)
                .size((2 * node.halfWidth).dp, (2 * node.halfHeight).dp)
            if (mark == Stop.PICKED || mark == Stop.OPEN) {
                val spoken = if (mark == Stop.PICKED) "已预选 $name" else "预览 $name"
                tile(spoken, position, true, { pick(node.lane) }) { TrailTicket(node, mark, fitting) }
            } else {
                val status = when (mark) { Stop.PASSED -> "已通过"; Stop.CLOSED -> "未选路线"; else -> "后续路线" }
                Box(position.clearAndSetSemantics { contentDescription = "$status $name" }) {
                    TrailTicket(node, mark, fitting)
                }
            }
        }
    }
}

@Composable private fun TrailTicket(node: TrailNode, mark: Stop, fitting: Boolean) {
    val picked = mark == Stop.PICKED
    val passed = mark == Stop.PASSED
    val boss = node.boss
    val edge = when {
        picked -> cloud
        passed || mark == Stop.OPEN -> aqua
        node.outpost -> gold
        boss != null || node.kind == TrailKind.ELITE -> red
        else -> sub.copy(alpha = .62f)
    }
    val text = when {
        picked -> ink
        passed -> aqua
        boss != null || node.outpost || fitting -> gold
        else -> cloud
    }
    Box(Modifier.size((2 * node.halfWidth).dp, (2 * node.halfHeight).dp)
        .alpha(if (mark == Stop.CLOSED) .43f else 1f).drawWithCache {
            val unit = 1.dp.toPx()
            val w = size.width
            val h = size.height
            val d = 3f * unit
            val notch = if (node.chapterEnd) 18f * unit else 11f * unit
            val outline = Path().apply {
                moveTo(d + notch, d)
                lineTo(w - d, d)
                lineTo(w - d, h - d - notch)
                lineTo(w - d - notch, h - d)
                lineTo(d, h - d)
                lineTo(d, d + notch)
                close()
            }
            val heavy = picked || mark == Stop.OPEN || node.chapterEnd
            onDrawBehind {
                drawPath(outline, if (picked) gold else ink)
                if (!picked) drawPath(outline, edge.copy(alpha = if (heavy) .18f else .06f))
                drawPath(outline, edge, style = Stroke(unit * (if (heavy) 2.8f else 1.5f)))
                // Two racing ticks, like the cuts on the boxing ticket.
                repeat(2) { i ->
                    val x = w - (9 + 6 * i) * unit
                    drawLine(if (picked) ink else edge, Offset(x, d), Offset(x - 5 * unit, d + 7 * unit), 3 * unit)
                }
            }
        }, contentAlignment = Alignment.Center) {
        if (node.chapterEnd) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (boss != null) badge(10, 44) else portrait(Campaign[node.level].form, 52)
                label(boss?.label ?: "守关精英", 22, text, FontWeight.Black)
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                if (passed) Canvas(Modifier.size(29.dp)) {
                    val u = size.width
                    val joint = Offset(.39f * u, .76f * u)
                    drawLine(aqua, Offset(.10f * u, .47f * u), joint, .14f * u, StrokeCap.Round)
                    drawLine(aqua, joint, Offset(.92f * u, .20f * u), .14f * u, StrokeCap.Round)
                } else when (node.kind) {
                    TrailKind.ELITE, TrailKind.FIGHT -> if(node.outpost)badge(14,33) else portrait(Campaign[node.level].form, 38)
                    TrailKind.FORGE -> badge(4,28)
                    TrailKind.EVENT -> badge(5, 33)
                    TrailKind.REST -> badge(13, 32)
                    TrailKind.SHOP, TrailKind.CACHE -> TrailGoods(node.kind == TrailKind.SHOP)
                    TrailKind.BOSS -> Unit
                }
                label(if(fitting)"补套" else if(node.outpost)"据点" else node.kind.label, if (picked) 21 else 19, text, FontWeight.Black)
            }
        }
    }
}

/** Draw the two symbols missing from the lobby atlas at the same scale. */
@Composable private fun TrailGoods(coin: Boolean) {
    Canvas(Modifier.size(34.dp)) {
        val u = size.width / 34f
        fun bar(c: Color, x: Int, y: Int, w: Int, h: Int) = drawRoundRect(c, Offset(x * u, y * u),
            Size(w * u, h * u), CornerRadius(2f * u))
        if (coin) {
            drawCircle(ink, 17 * u)
            drawCircle(gold, 15 * u)
            drawCircle(ink, 11 * u, style = Stroke(1.6f * u))
            bar(ink, 13, 13, 8, 8)
            drawLine(cloud, Offset(7 * u, 9 * u), Offset(11 * u, 6 * u), 2.5f * u, StrokeCap.Round)
        } else {
            bar(ink, 0, 3, 34, 28)
            bar(aqua, 2, 5, 30, 9)
            bar(aqua, 3, 16, 28, 13)
            bar(ink, 6, 16, 2, 13)
            bar(ink, 26, 16, 2, 13)
            bar(ink, 11, 10, 12, 12)
            bar(gold, 13, 12, 8, 8)
        }
    }
}
