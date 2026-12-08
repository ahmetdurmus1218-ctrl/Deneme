package io.github.ahmetdurmus1218.jarvis.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisColors

/** The section bar at the top of a tab ("3D · Şema · Grafik · Görselden"). */
@Composable
fun Segments(labels: List<String>, selected: Int, modifier: Modifier = Modifier, onSelect: (Int) -> Unit) {
    Row(
        modifier.horizontalScroll(rememberScrollState())
            .background(JarvisColors.Surface, RoundedCornerShape(50))
            .border(1.dp, JarvisColors.GlassBorder, RoundedCornerShape(50)).padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        labels.forEachIndexed { i, label ->
            val on = i == selected
            Text(
                label, fontSize = 13.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                color = if (on) JarvisColors.Background else JarvisColors.TextDim,
                modifier = Modifier
                    .background(if (on) JarvisColors.Cyan else androidx.compose.ui.graphics.Color.Transparent, RoundedCornerShape(50))
                    .semantics { role = Role.Tab; this.selected = on }
                    .clickable { onSelect(i) }.padding(horizontal = 14.dp, vertical = 7.dp),
            )
        }
    }
}

/** "● Çevrimdışı": everything runs on this device (the dot breathes). */
@Composable
fun OfflinePill(modifier: Modifier = Modifier, text: String = "Çevrimdışı") {
    val t = rememberInfiniteTransition()
    val a by t.animateFloat(0.45f, 1f, infiniteRepeatable(tween(1_600, easing = LinearEasing), RepeatMode.Reverse))
    Row(
        modifier.background(JarvisColors.Green.copy(alpha = 0.12f), RoundedCornerShape(50))
            .border(1.dp, JarvisColors.Green.copy(alpha = 0.45f), RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(7.dp).background(JarvisColors.Green.copy(alpha = a), RoundedCornerShape(50)))
        Spacer(Modifier.width(6.dp))
        Text(text, color = JarvisColors.Green, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
    }
}

/** Rick's level as a ring: the part filled is the way to the next level. */
@Composable
fun LevelRing(level: Int, progress: Float, modifier: Modifier = Modifier, size: Dp = 64.dp) {
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            val w = this.size.minDimension * 0.09f
            val inset = w / 2
            val arc = Size(this.size.width - w, this.size.height - w)
            drawArc(JarvisColors.SurfaceHigh, 0f, 360f, false, Offset(inset, inset), arc, style = Stroke(w))
            drawArc(JarvisColors.Cyan, -90f, 360f * progress.coerceIn(0.02f, 1f), false, Offset(inset, inset), arc, style = Stroke(w, cap = StrokeCap.Round))
        }
        Text("$level", color = JarvisColors.Text, fontSize = (size.value * 0.32f).sp, fontWeight = FontWeight.Bold)
    }
}

/** True inside the wide shell, whose sidebar already shows the name and the offline pill. */
val LocalSidebar = androidx.compose.runtime.staticCompositionLocalOf { false }
