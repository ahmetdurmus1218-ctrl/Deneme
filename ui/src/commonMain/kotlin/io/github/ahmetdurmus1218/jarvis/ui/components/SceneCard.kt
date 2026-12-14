package io.github.ahmetdurmus1218.jarvis.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.ahmetdurmus1218.jarvis.core.health.LabText
import io.github.ahmetdurmus1218.jarvis.core.scene.GorselTip
import io.github.ahmetdurmus1218.jarvis.core.scene.Olcum
import io.github.ahmetdurmus1218.jarvis.core.scene.Kaynak
import io.github.ahmetdurmus1218.jarvis.core.scene.VerifiedScene
import io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisColors

@Composable
fun SceneCard(scene: VerifiedScene, modifier: Modifier = Modifier) {
    val s = scene.sahne
    val g = s.gorsel
    Column(
        modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(listOf(JarvisColors.Glass, JarvisColors.Surface.copy(alpha = 0.55f))),
                RoundedCornerShape(16.dp),
            )
            .border(
                1.dp,
                Brush.linearGradient(listOf(JarvisColors.GlassBorder, JarvisColors.Cyan.copy(alpha = 0.08f), JarvisColors.GlassBorder)),
                RoundedCornerShape(16.dp),
            )
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        when (g?.tip) {
            GorselTip.BASLIK -> Text(io.github.ahmetdurmus1218.jarvis.core.text.Turkish.uppercase(g.baslik.orEmpty()), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = JarvisColors.Cyan, letterSpacing = 2.sp)
            GorselTip.SAYI -> {
                g.etiket?.let { Text(it, color = JarvisColors.TextDim, fontSize = 13.sp) }
                Row(verticalAlignment = Alignment.Bottom) {
                    CountUp(g.deger.orEmpty(), fontSize = 40.sp, color = JarvisColors.CyanBright)
                    g.birim?.let {
                        Spacer(Modifier.width(6.dp))
                        Text(it, fontSize = 18.sp, color = JarvisColors.TextDim)
                    }
                }
            }
            GorselTip.LISTE -> g.ogeler.orEmpty().forEach {
                Row { Text("◆  ", color = JarvisColors.Cyan, fontSize = 12.sp); Text(it) }
            }
            GorselTip.ADIMLAR -> g.ogeler.orEmpty().forEachIndexed { i, it ->
                Row(verticalAlignment = Alignment.Top) {
                    Text("${i + 1}".padStart(2, '0') + "  ", color = JarvisColors.Cyan, fontFamily = FontFamily.Monospace)
                    Text(it)
                }
            }
            GorselTip.ALINTI -> {
                Text("“${g.metin.orEmpty()}”", fontStyle = FontStyle.Italic, fontSize = 17.sp)
                g.kaynak?.let { Text("— $it", color = JarvisColors.TextDim, fontSize = 13.sp) }
            }
            GorselTip.OLCUM -> {
                g.baslik?.let { Text(io.github.ahmetdurmus1218.jarvis.core.text.Turkish.uppercase(it), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = JarvisColors.Cyan, letterSpacing = 1.5.sp) }
                g.olcumler.orEmpty().forEach { MeasureRow(it) }
            }
            GorselTip.KAYNAK_KARTI -> {
                Text(g.baslik.orEmpty(), fontWeight = FontWeight.SemiBold)
                Text(listOfNotNull(g.kaynak, g.konum).joinToString(" · "), color = JarvisColors.TextDim, fontSize = 13.sp)
            }
            else -> {}
        }
        if (s.ses.isNotBlank()) Text(s.ses, style = MaterialTheme.typography.bodyLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (scene.kaynakYok) Badge("kaynaksız", JarvisColors.Amber)
            if (scene.downgraded) Badge("doğrulanamayan değer kaldırıldı", JarvisColors.Red)
        }
    }
}

/**
 * One result against its range (D101): name and value on top, under them a bar whose middle band is the
 * range and whose dot is the value. Low and high are amber, an emergency level red, in range green.
 */
@Composable
fun MeasureRow(o: Olcum) {
    val color = when (o.durum) {
        "kritik" -> JarvisColors.Red
        "dusuk", "yuksek" -> JarvisColors.Amber
        "normal" -> JarvisColors.Green
        else -> JarvisColors.TextDim
    }
    val mark = when (o.durum) {
        "kritik" -> "⚠"
        "dusuk" -> "↓"
        "yuksek" -> "↑"
        "normal" -> "✓"
        else -> ""
    }
    val lo = o.alt?.let(LabText::parse)
    val hi = o.ust?.let(LabText::parse)
    val v = LabText.fit(o.deger.trimStart('<', '>', '≤', '≥'), lo, hi)
    Column(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(o.ad, modifier = Modifier.weight(1f), fontSize = 14.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            Text("$mark ${o.deger}", color = color, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, fontSize = 15.sp)
            o.birim?.let { Text(" $it", color = JarvisColors.TextDim, fontSize = 12.sp) }
        }
        if (v != null && (lo != null || hi != null)) {
            // The scale: the range in the middle half, stretched to show the value wherever it is.
            val span = when {
                lo != null && hi != null -> (hi - lo).coerceAtLeast(1e-6)
                else -> ((lo ?: hi)!!).coerceAtLeast(1e-6)
            }
            var start = (lo ?: 0.0) - span * 0.5
            var end = (hi ?: (lo!! + span)) + span * 0.5
            if (lo != null && lo >= 0 && start < 0) start = 0.0
            if (hi != null && lo == null) start = 0.0
            if (v < start) start = v - span * 0.1
            if (v > end) end = v + span * 0.1
            val width = (end - start).coerceAtLeast(1e-6)
            val bandFrom = (((lo ?: start) - start) / width).toFloat()
            val bandTo = (((hi ?: end) - start) / width).toFloat()
            val at = ((v - start) / width).toFloat().coerceIn(0f, 1f)
            val track = JarvisColors.TextDim.copy(alpha = 0.25f)
            val band = JarvisColors.Green.copy(alpha = 0.45f)
            androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(14.dp).padding(vertical = 3.dp)) {
                val h = size.height
                val r = androidx.compose.ui.geometry.CornerRadius(h / 2, h / 2)
                drawRoundRect(track, cornerRadius = r)
                drawRoundRect(
                    band,
                    topLeft = androidx.compose.ui.geometry.Offset(size.width * bandFrom, 0f),
                    size = androidx.compose.ui.geometry.Size(size.width * (bandTo - bandFrom), h),
                    cornerRadius = r,
                )
                drawCircle(color, radius = h * 0.9f, center = androidx.compose.ui.geometry.Offset(size.width * at, h / 2))
            }
        }
        val range = when {
            o.alt != null && o.ust != null -> "${o.alt} – ${o.ust}"
            o.ust != null -> "< ${o.ust}"
            o.alt != null -> "> ${o.alt}"
            else -> null
        }
        range?.let { Text("Aralık: $it" + if (o.genel) " (genel)" else "", color = JarvisColors.TextDim, fontSize = 11.sp) }
    }
}

/**
 * Shows a number counting up to its final value (plain integers only). Formatted values such as
 * "5.910.320" or "8.848,86" are shown exactly as given: the verified text never changes.
 */
@Composable
fun CountUp(value: String, fontSize: androidx.compose.ui.unit.TextUnit, color: androidx.compose.ui.graphics.Color) {
    val target = value.takeIf { Regex("^\\d{1,9}$").matches(it) }?.toLong()
    val progress = remember(value) { Animatable(if (target == null) 1f else 0f) }
    LaunchedEffect(value) { if (target != null) progress.animateTo(1f, tween(900)) }
    val shown = if (target == null || progress.value >= 1f) value else (target * progress.value).toLong().toString()
    Text(shown, fontSize = fontSize, fontWeight = FontWeight.Bold, color = color, fontFamily = FontFamily.Monospace)
}

@Composable
fun Badge(text: String, color: androidx.compose.ui.graphics.Color) {
    Text(
        text,
        color = color,
        fontSize = 11.sp,
        maxLines = 1,
        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        modifier = Modifier
            .border(1.dp, color, RoundedCornerShape(50))
            .padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

@Composable
fun SourceChips(sources: List<Kaynak>) {
    if (sources.isEmpty()) return
    // One source per line, each cut to a single line. Side by side, long titles (news headlines)
    // squeezed the last ones into a column one letter wide and hundreds of lines tall, which pushed
    // the answer's cards far off the screen.
    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
        sources.take(4).forEach { k ->
            val label = listOfNotNull(k.tur?.let { tur -> tur.replaceFirstChar { it.uppercase() } }, k.baslik.ifBlank { k.konum }).joinToString(": ")
            Badge(label, JarvisColors.Cyan)
        }
    }
}
