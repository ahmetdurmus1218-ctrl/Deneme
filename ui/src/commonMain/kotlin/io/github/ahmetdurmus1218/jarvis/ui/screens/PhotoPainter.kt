package io.github.ahmetdurmus1218.jarvis.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisColors
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The photo over the chat, to paint with a finger the part to erase or redraw. Points are kept in the
 * photo's own pixels, so the mask fits the picture whatever the screen size. Big buttons: Sil / Çiz,
 * Geri al, Vazgeç.
 */
@Composable
fun PhotoPainter(
    picture: ImageBitmap,
    hint: String,
    action: String,
    onDone: (hole: BooleanArray, width: Int, height: Int) -> Unit,
    onCancel: () -> Unit,
) {
    // Each stroke is a list of points in the photo's pixels.
    val strokes = remember(picture) { mutableStateListOf<List<Offset>>() }
    val brush = (maxOf(picture.width, picture.height) / 28f).coerceAtLeast(6f)
    Column(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.92f)).padding(12.dp)) {
        Text(hint, color = JarvisColors.Text, fontSize = 15.sp, modifier = Modifier.padding(bottom = 8.dp))
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val density = LocalDensity.current
            val boxW = with(density) { maxWidth.toPx() }
            val boxH = with(density) { maxHeight.toPx() }
            val scale = min(boxW / picture.width, boxH / picture.height)
            val shownW = picture.width * scale
            val shownH = picture.height * scale
            val left = (boxW - shownW) / 2
            val top = (boxH - shownH) / 2
            fun toPhoto(o: Offset) = Offset(((o.x - left) / scale).coerceIn(0f, picture.width - 1f), ((o.y - top) / scale).coerceIn(0f, picture.height - 1f))
            Image(picture, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            Canvas(
                Modifier.fillMaxSize()
                    .pointerInput(picture) {
                        detectDragGestures(
                            onDragStart = { strokes.add(listOf(toPhoto(it))) },
                            onDrag = { change, _ ->
                                val last = strokes.removeAt(strokes.lastIndex)
                                strokes.add(last + toPhoto(change.position))
                            },
                        )
                    }
                    .pointerInput(picture) { detectTapGestures { strokes.add(listOf(toPhoto(it))) } },
            ) {
                val paint = Color(0xFFFF3B30).copy(alpha = 0.5f)
                for (s in strokes) for (p in s) {
                    drawCircle(paint, radius = brush * scale, center = Offset(left + p.x * scale, top + p.y * scale))
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = onCancel, modifier = Modifier.weight(1f).height(56.dp)) { Text("Vazgeç", fontSize = 16.sp) }
            OutlinedButton(onClick = { if (strokes.isNotEmpty()) strokes.removeAt(strokes.lastIndex) }, modifier = Modifier.weight(1f).height(56.dp)) {
                Text("Geri al", fontSize = 16.sp)
            }
            Button(
                onClick = { onDone(mask(strokes, brush, picture.width, picture.height), picture.width, picture.height) },
                enabled = strokes.isNotEmpty(),
                modifier = Modifier.weight(1f).height(56.dp),
            ) { Text(action, fontSize = 16.sp) }
        }
    }
}

/** The painted circles as a hole mask in the photo's pixels (row by row). Strokes are filled between points too. */
internal fun mask(strokes: List<List<Offset>>, brush: Float, width: Int, height: Int): BooleanArray {
    val hole = BooleanArray(width * height)
    val r = brush.roundToInt().coerceAtLeast(1)
    fun dot(cx: Int, cy: Int) {
        for (y in (cy - r).coerceAtLeast(0)..(cy + r).coerceAtMost(height - 1)) {
            val dy = y - cy
            for (x in (cx - r).coerceAtLeast(0)..(cx + r).coerceAtMost(width - 1)) {
                val dx = x - cx
                if (dx * dx + dy * dy <= r * r) hole[y * width + x] = true
            }
        }
    }
    for (s in strokes) {
        var prev: Offset? = null
        for (p in s) {
            val a = prev
            if (a == null) dot(p.x.roundToInt(), p.y.roundToInt())
            else {
                val dist = (p - a).getDistance()
                val n = (dist / (r / 2f)).toInt().coerceAtLeast(1)
                for (k in 1..n) {
                    val q = a + (p - a) * (k / n.toFloat())
                    dot(q.x.roundToInt(), q.y.roundToInt())
                }
            }
            prev = p
        }
    }
    return hole
}
