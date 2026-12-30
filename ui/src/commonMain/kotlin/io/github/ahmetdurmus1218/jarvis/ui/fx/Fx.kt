package io.github.ahmetdurmus1218.jarvis.ui.fx

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisColors
import io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisUi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The three-dimensional effects (D159–D163). Everything is drawn by Compose on a plain canvas: no shader language, so
 * the phone and the PC show the same. Hard things (glass, plasma, metal) are small pictures made beforehand
 * (assets/fx); points, cards, the city and the cubes are computed. "Hareketi azalt" turns every one of them off, and
 * a tap ends the one that is running.
 */

/** Loads a picture of assets/fx by its name; given once by the app. */
val LocalFxArt = staticCompositionLocalOf<(String) -> ImageBitmap?> { { null } }

internal const val TAU = (2 * PI).toFloat()

/** 0 before [a], 1 after [b], smooth between. */
internal fun ease(t: Float, a: Float, b: Float): Float { val x = ((t - a) / (b - a)).coerceIn(0f, 1f); return x * x * x * (x * (6 * x - 15) + 10) }
internal fun mix(a: Float, b: Float, k: Float) = a + (b - a) * k

/** A little past the goal and back. */
internal fun overshoot(x: Float): Float { val v = x.coerceIn(0f, 1f) - 1f; return 1f + 2.4f * v * v * v + 1.4f * v * v }

/** The picture [name], loaded away from the screen's thread while it is needed; null until then or if it is missing. */
@Composable
internal fun rememberArt(name: String?): ImageBitmap? {
    val load = LocalFxArt.current
    var art by remember(name) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(name) { if (name != null) art = withContext(Dispatchers.Default) { runCatching { load("fx/$name.webp") }.getOrNull() } }
    return art
}

/** Seconds since it was first shown; stands still while [running] is false and after [until]. */
@Composable
internal fun rememberSeconds(running: Boolean, until: Float = Float.MAX_VALUE): State<Float> {
    val t = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(running, until) {
        if (!running) return@LaunchedEffect
        var last = 0L
        while (t.floatValue < until) {
            // One without an end is told apart: a screen with it still counts as at rest (tests wait for that).
            val n = if (until == Float.MAX_VALUE) withInfiniteAnimationFrameNanos { it } else withFrameNanos { it }
            // A long pause (another app in front) is not made up for.
            if (last != 0L) t.floatValue += min(0.05f, (n - last) / 1e9f)
            last = n
        }
    }
    return t
}

/** Whether effects move at all. */
internal val moving: Boolean get() = !JarvisUi.reduceMotion

/** A round light. A radius of nothing would stop the app on Android, so there is always a little. */
internal fun radial(vararg stops: Pair<Float, Color>, center: Offset, radius: Float): Brush = Brush.radialGradient(*stops, center = center, radius = if (radius > 0.1f) radius else 0.1f)

/** One frame of a picture that holds [columns] × [rows] of them. */
internal fun DrawScope.frame(sheet: ImageBitmap, columns: Int, rows: Int, index: Int, center: Offset, size: Float, alpha: Float = 1f, filter: ColorFilter? = null, flip: Boolean = false) {
    if (alpha <= 0.004f || size < 1f) return
    val w = sheet.width / columns; val h = sheet.height / rows
    val i = ((index % (columns * rows)) + columns * rows) % (columns * rows)
    val px = size.roundToInt()
    fun put() = drawImage(sheet, IntOffset(i % columns * w, i / columns * h), IntSize(w, h), IntOffset((center.x - size / 2).roundToInt(), (center.y - size / 2).roundToInt()), IntSize(px, px), alpha.coerceIn(0f, 1f), colorFilter = filter, filterQuality = FilterQuality.Low)
    if (flip) { drawContext.canvas.save(); drawContext.canvas.translate(0f, center.y * 2); drawContext.canvas.scale(1f, -1f); put(); drawContext.canvas.restore() } else put()
}

/** The core is made in the default theme's red; other themes turn its colours to their own. */
internal fun themeTurn(): ColorFilter? {
    val to = hue(JarvisColors.Cyan) ?: return ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0.35f) })
    val by = (to - 356f + 720f) % 360f
    if (by < 14f || by > 346f) return null
    val a = by * PI.toFloat() / 180f; val c = cos(a); val s = sin(a)
    return ColorFilter.colorMatrix(
        ColorMatrix(
            floatArrayOf(
                0.213f + c * 0.787f - s * 0.213f, 0.715f - c * 0.715f - s * 0.715f, 0.072f - c * 0.072f + s * 0.928f, 0f, 0f,
                0.213f - c * 0.213f + s * 0.143f, 0.715f + c * 0.285f + s * 0.140f, 0.072f - c * 0.072f - s * 0.283f, 0f, 0f,
                0.213f - c * 0.213f - s * 0.787f, 0.715f - c * 0.715f + s * 0.715f, 0.072f + c * 0.928f + s * 0.072f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f,
            ),
        ),
    )
}

/** The hue of a colour in degrees; null for greys. */
internal fun hue(c: Color): Float? {
    val hi = max(c.red, max(c.green, c.blue)); val lo = min(c.red, min(c.green, c.blue)); val d = hi - lo
    if (d < 0.18f) return null
    val h = when (hi) { c.red -> (c.green - c.blue) / d % 6f; c.green -> (c.blue - c.red) / d + 2f; else -> (c.red - c.green) / d + 4f }
    return (h * 60f + 360f) % 360f
}

/** Reads a float array as a list of points without copying, for the canvas calls that want lists. */
internal class Points(val xy: FloatArray, override val size: Int) : AbstractList<Offset>() {
    override fun get(index: Int): Offset = Offset(xy[index * 2], xy[index * 2 + 1])
}
internal class Tints(val argb: LongArray, override val size: Int) : AbstractList<Color>() {
    override fun get(index: Int): Color = Color(argb[index].toULong())
}
internal class Order(val at: IntArray, override val size: Int) : AbstractList<Int>() {
    override fun get(index: Int): Int = at[index]
}
