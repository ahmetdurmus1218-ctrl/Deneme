package io.github.ahmetdurmus1218.jarvis.ui.fx

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisColors
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The foreign words of a photo break into cubes and come together again as Turkish (D161). A light runs over the
 * picture; where it passes, the words fly apart, each cube turns once in the air and lands with its Turkish side up.
 * [k] 0…1 is the whole effect.
 */
internal object CubeText {
    const val MILLIS = 3_000
    private const val MOST = 190

    /** How far the cube at [x] (0…1 of the photo) is on its way: it leaves when the light is there. */
    private fun part(k: Float, x: Float, late: Float): Float = ((k - 0.04f - 0.46f * x - 0.05f * late) / 0.44f).coerceIn(0f, 1f)

    /** The light itself, over everything. */
    fun DrawScope.sweep(k: Float, left: Float, top: Float, w: Float, h: Float) {
        val x = left + w * ((k - 0.04f) / 0.46f)
        if (x < left - w * 0.1f || x > left + w * 1.1f) return
        val wide = w * 0.16f
        drawRect(Brush.horizontalGradient(0f to Color.Transparent, 0.8f to JarvisColors.Cyan.copy(alpha = 0.30f), 1f to Color.White.copy(alpha = 0.85f), startX = x - wide, endX = x), Offset(max(left, x - wide), top), Size((x - max(left, x - wide)).coerceIn(0f, wide), h))
        drawRect(Color.White, Offset(x.coerceIn(left, left + w) - density, top), Size(density * 2, h))
    }

    /** One block: [box] on the screen, [source] the same place in the picture; [label] draws the finished Turkish plate on [plate]. */
    fun DrawScope.block(picture: ImageBitmap, box: Rect, source: Rect, plate: Rect, k: Float, left: Float, wide: Float, count: Int, seed: Int, label: DrawScope.() -> Unit) {
        fun across(x: Float) = ((x - left) / wide).coerceIn(0f, 1f)
        if (part(k, across(plate.left), 0f) <= 0f) return
        if (part(k, across(plate.right), 1f) >= 1f) { label(); return }
        val s = max(sqrt(plate.width * plate.height / (MOST / count.coerceAtLeast(1)).coerceIn(5, 48)), max(plate.height / 3f, 5f))
        val nx = (plate.width / s).roundToInt().coerceIn(1, 24); val ny = (plate.height / s).roundToInt().coerceIn(1, 5)
        val tw = plate.width / nx; val th = plate.height / ny
        // What was under the words, until they are back.
        for (cx in 0 until nx) if (part(k, across(plate.left + (cx + 0.5f) * tw), 0f) > 0f) drawRect(Color(0xFF101116), Offset(plate.left + cx * tw, plate.top), Size(tw + 0.7f, plate.height))
        val order = (0 until nx * ny).sortedBy { hash(seed + it) } // the ones that come closest are drawn last
        for (i in order) {
            val cx = i % nx; val cy = i / nx
            val a = hash(seed + i); val b = hash(seed * 3 + i * 7); val c = hash(seed * 5 + i * 13)
            val own = part(k, across(plate.left + (cx + 0.5f) * tw), b)
            val fly = sin(own * PI.toFloat())
            val home = Offset(plate.left + (cx + 0.5f) * tw, plate.top + (cy + 0.5f) * th)
            val out = Offset((c - 0.5f) * tw * 6f + (home.x - plate.center.x) * 0.18f, -(0.4f + a) * max(plate.height * 1.3f, tw * 2.2f))
            val p = home + out * fly
            val big = 1f + (0.35f + 1.05f * a) * fly
            val angle = ease(own, 0.12f, 0.88f) * PI.toFloat() * (if (b < 0.35f) 3 else 1)
            val turkish = cos(angle) < 0; val flat = abs(cos(angle)).coerceAtLeast(0.04f); val side = sin(angle)
            val w2 = tw * big * flat; val h2 = th * big; val deep = tw.coerceAtMost(th) * big * 0.55f * abs(side)
            // The cube's side, seen while it turns.
            if (deep > 0.6f) {
                val left = if (side > 0) p.x + w2 / 2 else p.x - w2 / 2 - deep
                drawRect(Brush.horizontalGradient(listOf(JarvisColors.Cyan.copy(alpha = 0.95f), JarvisColors.Violet.copy(alpha = 0.75f)), startX = left, endX = left + deep), Offset(left, p.y - h2 / 2 + deep * 0.10f), Size(deep, h2 - deep * 0.20f))
            }
            withTransform({ translate(p.x, p.y); rotate((c - 0.5f) * 70f * fly, Offset.Zero); scale(big * flat, big, Offset.Zero) }) {
                val half = Offset(-tw / 2, -th / 2)
                if (!turkish) {
                    val sx = source.left + ((home.x - tw / 2 - box.left) / box.width) * source.width; val sy = source.top + ((home.y - th / 2 - box.top) / box.height) * source.height
                    val sw = tw / box.width * source.width; val sh = th / box.height * source.height
                    val ox = sx.roundToInt().coerceIn(0, picture.width - 1); val oy = sy.roundToInt().coerceIn(0, picture.height - 1)
                    drawImage(
                        picture, IntOffset(ox, oy), IntSize(sw.roundToInt().coerceIn(1, picture.width - ox), sh.roundToInt().coerceIn(1, picture.height - oy)),
                        IntOffset(half.x.roundToInt(), half.y.roundToInt()), IntSize(tw.roundToInt() + 1, th.roundToInt() + 1),
                    )
                } else {
                    clip(half, tw, th) { withTransform({ translate(-home.x, -home.y) }) { label() } }
                }
                drawRect(Color.White.copy(alpha = 0.10f * fly), half, Size(tw + 0.5f, th + 0.5f))
            }
        }
    }

    private inline fun DrawScope.clip(at: Offset, w: Float, h: Float, crossinline what: DrawScope.() -> Unit) = withTransform({ clipRect(at.x, at.y, at.x + w + 0.6f, at.y + h + 0.6f) }) { what() }

    private fun hash(i: Int): Float { var x = i * 374_761_393 + 668_265_263; x = (x xor (x ushr 13)) * 1_274_126_177; return ((x xor (x ushr 16)) and 0xFFFF) / 65_536f }
}
