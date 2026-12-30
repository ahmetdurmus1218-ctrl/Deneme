package io.github.ahmetdurmus1218.jarvis.ui.fx

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.VertexMode
import androidx.compose.ui.graphics.Vertices
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import io.github.ahmetdurmus1218.jarvis.core.scene.SkyTopic
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** A turning world: its flat picture laid on a ball, lit from the upper left. */
internal class PlanetBall(private val skin: ImageBitmap) {
    private val rings = 11; private val parts = 40
    // Three corners for each triangle; the place on the ball (x, y, z) never changes, only where it is on the picture.
    private val count = (rings - 1) * parts * 6 + parts * 3
    private val bx = FloatArray(count); private val by = FloatArray(count); private val bz = FloatArray(count)
    private val at = FloatArray(count * 2); private val on = FloatArray(count * 2)
    private val white = LongArray(count) { Color.White.value.toLong() }
    private val order = IntArray(count) { it }
    private val paint = Paint().apply { shader = ImageShader(skin, TileMode.Repeated, TileMode.Clamp); isAntiAlias = true }

    init {
        var n = 0
        fun put(ring: Int, part: Int) {
            val d = sin(ring.toFloat() / rings * PI.toFloat() / 2); val a = part * TAU / parts
            bx[n] = d * cos(a); by[n] = d * sin(a); bz[n] = sqrt((1 - d * d).coerceAtLeast(0f)); n++
        }
        for (r in 0 until rings) for (p in 0 until parts) {
            put(r, p); put(r + 1, p); put(r + 1, p + 1)
            if (r > 0) { put(r, p); put(r + 1, p + 1); put(r, p + 1) }
        }
    }

    /** [spin]: turned so far, in turns; [tilt]: how far its axis leans, in degrees. */
    fun draw(s: DrawScope, c: Offset, r: Float, spin: Float, tilt: Float, alpha: Float = 1f, glow: Color, own: Boolean = false) = with(s) {
        if (alpha <= 0.004f || r < 2f) return@with
        drawCircle(radial(0f to glow.copy(alpha = 0.5f * alpha), 0.55f to glow.copy(alpha = 0.30f * alpha), 1f to Color.Transparent, center = c, radius = r * 1.75f), r * 1.75f, c)
        val lean = 0.32f; val cl = cos(lean); val sl = sin(lean) // seen a little from above
        val w = skin.width.toFloat(); val h = skin.height.toFloat()
        for (i in 0 until count) {
            at[i * 2] = c.x + bx[i] * r; at[i * 2 + 1] = c.y - by[i] * r
            val y = by[i] * cl + bz[i] * sl; val z = bz[i] * cl - by[i] * sl
            val lat = asin(y.coerceIn(-1f, 1f)); var lon = atan2(bx[i], z) / TAU
            // The three corners of a triangle must not lie on two sides of the seam.
            if (i % 3 != 0) { val first = on[(i - i % 3) * 2] / w - spin; if (lon - first > 0.5f) lon -= 1f else if (first - lon > 0.5f) lon += 1f }
            on[i * 2] = (lon + spin) * w; on[i * 2 + 1] = (0.5f - lat / PI.toFloat()) * h
        }
        paint.alpha = alpha
        rotate(tilt, c) {
            drawContext.canvas.drawVertices(Vertices(VertexMode.Triangles, Points(at, count), Points(on, count), Tints(white, count), Order(order, count)), BlendMode.Modulate, paint)
        }
        val sun = Offset(c.x - r * 0.42f, c.y - r * 0.40f)
        if (!own) {
            // The night side, and the thin air at the edge.
            drawCircle(radial(0f to Color.Transparent, 0.45f to Color.Black.copy(alpha = 0.10f * alpha), 0.78f to Color.Black.copy(alpha = 0.66f * alpha), 1f to Color.Black.copy(alpha = 0.90f * alpha), center = sun, radius = r * 1.62f), r * 1.004f, c)
            drawCircle(radial(0f to Color.White.copy(alpha = 0.22f * alpha), 1f to Color.Transparent, center = sun, radius = r * 0.8f), r, c)
        } else drawCircle(radial(0f to Color.White.copy(alpha = 0.35f * alpha), 0.6f to Color.Transparent, 1f to Color(0xFFFF6A00).copy(alpha = 0.55f * alpha), center = c, radius = r), r, c)
        drawCircle(Brush.sweepGradient(0f to glow.copy(alpha = 0f), 0.35f to glow.copy(alpha = 0f), 0.62f to lift(glow).copy(alpha = 0.95f * alpha), 0.9f to glow.copy(alpha = 0f), center = c), r, c, style = Stroke(r * 0.035f))
    }

    private fun lift(c: Color) = Color((c.red + 1f) / 2, (c.green + 1f) / 2, (c.blue + 1f) / 2)
}

internal fun SkyTopic.glow(): Color = when (this) {
    SkyTopic.MARS -> Color(0xFFFF5A36); SkyTopic.EARTH -> Color(0xFF4DA3FF); SkyTopic.SUN -> Color(0xFFFF9A1F); SkyTopic.VENUS -> Color(0xFFFFC46B)
    SkyTopic.JUPITER -> Color(0xFFFFB27A); SkyTopic.SATURN -> Color(0xFFFFD79A); SkyTopic.URANUS -> Color(0xFF8CEBF2); SkyTopic.NEPTUNE -> Color(0xFF4F78FF)
    SkyTopic.MOON -> Color(0xFFCDD6E8); SkyTopic.MERCURY -> Color(0xFFD8C2AE)
}

internal fun SkyTopic.tilt(): Float = when (this) { SkyTopic.URANUS -> 78f; SkyTopic.SATURN, SkyTopic.NEPTUNE, SkyTopic.MARS, SkyTopic.EARTH -> 24f; else -> 5f }

/** Half of Saturn's rings: the far half before the ball is drawn, the near half after it. */
internal fun DrawScope.saturnRings(c: Offset, r: Float, alpha: Float, near: Boolean) {
    rotate(-16f, c) {
        for ((d, w, k) in listOf(Triple(1.34f, 0.10f, 0.45f), Triple(1.52f, 0.20f, 0.85f), Triple(1.74f, 0.05f, 0.25f), Triple(1.88f, 0.16f, 0.65f), Triple(2.03f, 0.03f, 0.4f))) {
            val a = r * d; val b = a * 0.30f
            drawArc(Color(0xFFE9D3A6).copy(alpha = k * alpha * (if (near) 1f else 0.7f)), if (near) 0f else 180f, 180f, false, Offset(c.x - a, c.y - b), Size(a * 2, b * 2), style = Stroke(r * w * 0.62f))
        }
    }
}
