package dev.naiquan

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import dev.naiquan.ImpactParticles.Tint
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** An expedition freezes its choice at departure. Outside the run use the wardrobe. */
internal val Club.wornSoulGlove: SoulGlove
    get() {
        // Finishing a match settles its ticket before the knockout sequence ends.
        val ticket = when (page) {
            Page.PLAY, Page.PAUSE, Page.RESULT -> fight?.trail
            Page.READY, Page.CALIBRATE -> trailMatch
            else -> null
        }
        return ticket?.takeIf { it.rank >= 0 }?.glove ?: trail.soul.glove
    }

/** The four classic atlas positions stay stable, independent of unlock order. */
internal val SoulGlove.artId: Int
    get() = when (this) {
        SoulGlove.FIRE -> 0
        SoulGlove.ICE -> 1
        SoulGlove.PURPLE -> 2
        SoulGlove.LEGEND -> 3
        SoulGlove.PRACTICE -> 4
        SoulGlove.DAWN -> 5
        SoulGlove.GOLD -> 6
        SoulGlove.SEEK -> 7
    }

internal val SoulGlove.modelColor: String
    get() = when (this) {
        SoulGlove.FIRE -> "red"
        SoulGlove.ICE -> "aqua"
        SoulGlove.PURPLE -> "violet"
        SoulGlove.LEGEND -> "gold"
        SoulGlove.PRACTICE -> "pearl"
        SoulGlove.DAWN -> "dawn"
        SoulGlove.GOLD -> "coin"
        SoulGlove.SEEK -> "jade"
    }

internal val SoulGlove.impactTint: Tint
    get() = when (this) {
        SoulGlove.FIRE -> Tint.RED
        SoulGlove.ICE -> Tint.AQUA
        SoulGlove.PURPLE -> Tint.VIOLET
        SoulGlove.LEGEND -> Tint.GOLD
        SoulGlove.PRACTICE -> Tint.PEARL
        SoulGlove.DAWN -> Tint.DAWN
        SoulGlove.GOLD -> Tint.COIN
        SoulGlove.SEEK -> Tint.JADE
    }

/** Reuse the painted atlas without making or uploading duplicate bitmaps. */
private fun SoulGlove.leather(): ColorFilter? {
    val rgb = when (this) {
        SoulGlove.PRACTICE -> floatArrayOf(
            .32f,.57f,.23f,0f,0f, .31f,.54f,.22f,0f,0f, .29f,.51f,.21f,0f,0f, 0f,0f,0f,1f,0f)
        SoulGlove.DAWN -> floatArrayOf(
            1.14f,.14f,0f,0f,0f, .40f,.69f,0f,0f,0f, .15f,.16f,.77f,0f,0f, 0f,0f,0f,1f,0f)
        SoulGlove.GOLD -> floatArrayOf(
            1f,0f,0f,0f,0f, .05f,.88f,.05f,0f,0f, .15f,0f,.65f,0f,0f, 0f,0f,0f,1f,0f)
        SoulGlove.SEEK -> floatArrayOf(
            .91f,.10f,0f,0f,0f, .01f,.33f,.65f,0f,0f, .03f,.69f,.25f,0f,0f, 0f,0f,0f,1f,0f)
        else -> return null
    }
    return ColorFilter.colorMatrix(ColorMatrix(rgb))
}

@Composable
internal fun soulGloveIcon(glove: SoulGlove, modifier: Modifier) {
    val tile = when (glove) {
        SoulGlove.SEEK -> 1
        SoulGlove.PRACTICE -> 2
        SoulGlove.DAWN, SoulGlove.GOLD -> 0
        else -> glove.artId
    }
    val tint = remember(glove) { glove.leather() }
    val x = tile % 2 * .5f
    val y = tile / 2 * .5f
    val emblem = if (tint == null || glove == SoulGlove.PRACTICE) modifier else modifier.crest(glove)
    artSlice(R.drawable.ink_gear, x+.005f, y+.005f, x+.495f, y+.495f, emblem, tint)
}

/** Match each baked knuckle inlay even at the smaller combat HUD scale. */
private fun Modifier.crest(glove: SoulGlove) = drawWithCache {
    val c = Offset(size.width*.53f, size.height*.405f)
    val r = size.minDimension*.168f
    val ink = Color(0xff211127)
    val bright = Color(0xffffefb4)
    val metal = Brush.linearGradient(
        listOf(bright, Color(0xffffb532), Color(0xffbe5117), bright),
        c - Offset(r,r), c + Offset(r,r))
    val rays = Path()
    fun point(turn: Double, length: Float): Offset {
        val a = (turn-.25)*2*PI
        return c + Offset(cos(a).toFloat(), sin(a).toFloat())*(r*length)
    }
    for (i in 0..15) {
        val p = point(i/16.0, when (i%4) { 0 -> .96f; 2 -> .63f; else -> .26f })
        if (i==0) rays.moveTo(p.x,p.y) else rays.lineTo(p.x,p.y)
    }
    rays.close()
    val rim = Stroke(r*.08f)
    onDrawWithContent {
        drawContent()
        drawCircle(ink, r*1.07f, c)
        drawCircle(metal, r, c)
        drawCircle(bright, r*.9f, c, style = rim)
        when (glove) {
            SoulGlove.GOLD -> {
                drawCircle(ink, r*.73f,c,style = rim)
                drawRect(bright, c-Offset(r*.36f,r*.36f), Size(r*.72f,r*.72f))
                drawRect(ink, c-Offset(r*.26f,r*.26f), Size(r*.52f,r*.52f))
            }
            SoulGlove.DAWN -> {
                drawCircle(Color(0xff8a2042),r*.78f,c)
                drawPath(rays,metal)
                drawCircle(bright,r*.38f,c)
                drawLine(ink,c-Offset(r*.8f,-r*.22f),c+Offset(r*.8f,r*.22f),r*.17f)
                drawLine(bright,c-Offset(r*.76f,-r*.24f),c+Offset(r*.76f,r*.24f),r*.09f)
            }
            else -> {
                drawCircle(Color(0xff06403b),r*.8f,c)
                drawPath(rays,bright)
                drawCircle(ink,r*.20f,c)
                drawCircle(Color(0xff5bfacf),r*.13f,c)
            }
        }
    }
}
