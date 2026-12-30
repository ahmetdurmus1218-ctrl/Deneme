package io.github.ahmetdurmus1218.jarvis.ui.fx

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.withTransform
import io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisColors
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/** The colours of the party. */
internal val PARTY = listOf(Color(0xFFFF3B4E), Color(0xFFFFB02E), Color(0xFF3DDC97), Color(0xFF3D8BFF), Color(0xFFB26BFF), Color(0xFFFFE066))

/** The colour of one square of a finished picture: the party's colours running over it from the corner. */
internal fun partyColour(x: Int, y: Int, side: Int): Color {
    val at = (x + y) / (2f * side) * (PARTY.size - 1); val i = at.toInt().coerceIn(0, PARTY.size - 2)
    return androidx.compose.ui.graphics.lerp(PARTY[i], PARTY[i + 1], at - i)
}

/** Paper falling after a solved puzzle (D163): two bursts from the lower corners, for a few seconds, taking no touches. */
@Composable
fun Confetti(modifier: Modifier = Modifier) {
    if (!moving) return
    val t by rememberSeconds(true, LAST)
    val bits = remember { val r = Random(77); List(150) { FloatArray(7) { r.nextFloat() } } }
    if (t >= LAST) return
    Canvas(modifier) {
        val w = size.width; val h = size.height; val u = density
        bits.forEachIndexed { i, b ->
            val age = t - b[0] * 0.35f
            if (age <= 0f) return@forEachIndexed
            val left = i % 2 == 0
            val up = (0.75f + 0.55f * b[1]) * h * 1.25f; val along = (0.15f + 0.75f * b[2]) * w * (if (left) 1 else -1)
            // Thrown up, slowed by the air, then falling and swinging.
            val slow = 1f - exp(-2.1f * age)
            val x = (if (left) -8 * u else w + 8 * u) + along * slow + sin(age * (2f + 3f * b[3]) + b[4] * TAU) * 16 * u
            val y = h * 0.92f - up * slow * 0.62f + (46 + 40 * b[5]) * u * age * age * 0.62f
            if (y > h + 20 * u) return@forEachIndexed
            val turn = age * (3f + 6f * b[6]) + b[4] * 6f; val flat = cos(turn)
            val side = (6 + 6 * b[3]) * u
            val c = PARTY[i % PARTY.size].let { if (flat < 0) Color(it.red * 0.7f, it.green * 0.7f, it.blue * 0.7f) else it }
            withTransform({ translate(x, y); rotate(turn * 180f / PI.toFloat() * 0.35f, Offset.Zero); scale(1f, abs(flat).coerceAtLeast(0.08f), Offset.Zero) }) {
                drawRect(c.copy(alpha = (1f - ease(t, LAST - 1f, LAST))), Offset(-side / 2, -side * 0.35f), Size(side, side * 0.7f))
            }
        }
        val ring = ease(t, 0f, 0.9f)
        if (ring < 1f) drawCircle(JarvisColors.Cyan.copy(alpha = 0.5f * (1 - ring)), w * 0.9f * ring, Offset(w / 2, h * 0.4f), style = androidx.compose.ui.graphics.drawscope.Stroke(6 * u * (1 - ring) + 0.1f))
    }
}

private const val LAST = 5.2f
