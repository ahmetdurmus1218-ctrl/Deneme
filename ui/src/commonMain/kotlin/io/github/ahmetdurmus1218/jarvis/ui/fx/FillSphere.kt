package io.github.ahmetdurmus1218.jarvis.ui.fx

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisColors
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A download as a ball of light that fills from below to the real part that is on the device (D163). [ready] closes a
 * green ring round it. The number is the download's own.
 */
@Composable
fun FillSphere(part: Float, ready: Boolean = false, size: Dp = 132.dp, modifier: Modifier = Modifier) {
    val level by animateFloatAsState(if (ready) 1f else part.coerceIn(0f, 1f), tween(700))
    val ring by animateFloatAsState(if (ready) 1f else 0f, tween(900))
    val t by rememberSeconds(moving && !ready)
    val lit = remember { ArrayList<Offset>(760) }; val dim = remember { ArrayList<Offset>(760) }; val top = remember { ArrayList<Offset>(200) }
    val m = rememberTextMeasurer(8)
    val said = if (ready) "Hazır" else "Yüzde ${(part.coerceIn(0f, 1f) * 100).toInt()} indi"
    Canvas(modifier.size(size).semantics { contentDescription = said }) {
        val c = center; val r = this.size.minDimension * 0.38f
        val accent = if (ready) JarvisColors.Green else JarvisColors.Cyan
        drawCircle(radial(0f to accent.copy(alpha = 0.10f + 0.20f * level), 1f to Color.Transparent, center = c, radius = r * 1.3f), r * 1.3f, c)
        lit.clear(); dim.clear(); top.clear()
        val golden = PI.toFloat() * (3f - sqrt(5f)); val n = 760
        val line = -1f + 2f * level
        for (i in 0 until n) {
            val y = 1f - 2f * (i + 0.5f) / n; val q = sqrt(1f - y * y); val a = i * golden + t * 0.55f
            val x = q * cos(a); val z = q * sin(a); val p = 3.6f / (3.6f - z)
            val wave = 0.035f * sin(x * 5f + t * 3.1f) + 0.02f * sin(z * 7f - t * 2.2f)
            val o = Offset(c.x + x * r * p, c.y - y * r * p)
            when { y < line + wave - 0.07f -> lit += o; y < line + wave && level < 0.999f -> top += o; y < line + wave -> lit += o; else -> dim += o }
        }
        val dot = density * 1.5f
        drawPoints(dim, PointMode.Points, JarvisColors.TextDim.copy(alpha = 0.32f), dot * 0.8f, StrokeCap.Round)
        drawPoints(lit, PointMode.Points, accent.copy(alpha = 0.16f), dot * 4f, StrokeCap.Round)
        drawPoints(lit, PointMode.Points, accent, dot * 1.1f, StrokeCap.Round)
        drawPoints(top, PointMode.Points, Color.White.copy(alpha = 0.95f), dot * 1.5f, StrokeCap.Round)
        val o = r * 1.2f
        drawArc(JarvisColors.TextDim.copy(alpha = 0.25f), 0f, 360f, false, Offset(c.x - o, c.y - o), Size(o * 2, o * 2), style = Stroke(density * 1.5f))
        drawArc(accent, -90f, 360f * (if (ready) ring else level), false, Offset(c.x - o, c.y - o), Size(o * 2, o * 2), style = Stroke(density * 2.8f, cap = StrokeCap.Round))
        val l = m.measure(if (ready) "✓ Hazır" else "%${(part.coerceIn(0f, 1f) * 100).toInt()}", TextStyle(color = JarvisColors.Text, fontSize = ((if (ready) 17 else 22) * (size / 132.dp)).coerceAtLeast(10f).sp, fontWeight = FontWeight.Bold))
        drawCircle(radial(0f to JarvisColors.Background.copy(alpha = 0.75f), 1f to Color.Transparent, center = c, radius = l.size.width * 0.9f), l.size.width * 0.9f, c)
        drawText(l, topLeft = Offset(c.x - l.size.width / 2, c.y - l.size.height / 2))
    }
}

/**
 * The ball for one item of a list while it is being downloaded, and for a moment after it is complete. [part]: null
 * when nothing is being downloaded.
 */
@Composable
fun DownloadSphere(part: Float?, done: Boolean, size: Dp = 112.dp, modifier: Modifier = Modifier) {
    if (!moving) return
    var seen by remember { mutableStateOf(false) }
    var over by remember { mutableStateOf(false) }
    if (part != null && !seen) seen = true
    if (seen && done) LaunchedEffect(Unit) { delay(3_600); over = true }
    AnimatedVisibility(seen && !over && (part != null || done), modifier) { FillSphere(part ?: 1f, ready = done, size = size) }
}
