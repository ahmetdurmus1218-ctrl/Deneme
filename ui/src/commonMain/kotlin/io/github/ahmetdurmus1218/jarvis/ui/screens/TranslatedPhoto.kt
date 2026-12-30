package io.github.ahmetdurmus1218.jarvis.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.ahmetdurmus1218.jarvis.core.vision.PhotoTranslate
import io.github.ahmetdurmus1218.jarvis.ui.PhotoTranslation
import io.github.ahmetdurmus1218.jarvis.ui.fx.CubeText
import io.github.ahmetdurmus1218.jarvis.ui.fx.moving
import io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisColors
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The photo with its translation written where the foreign words stand (D152). "Aslını göster" takes the translation
 * off, "Büyüt" (or a tap) opens it over the whole screen, where two fingers bring it closer.
 */
@Composable
fun TranslatedPhoto(photo: PhotoTranslation, fresh: Boolean = false, decode: (ByteArray) -> ImageBitmap?) {
    val picture = remember(photo) { decode(photo.picture) } ?: return
    var original by remember(photo) { mutableStateOf(false) }
    var large by remember(photo) { mutableStateOf(false) }
    // The words turn into Turkish once, the first time the photo is seen (D161); a tap shows the end at once.
    val turning = remember(photo) { androidx.compose.animation.core.Animatable(if (fresh && moving && photo.pairs.any { it.text != null }) 0f else 1f) }
    androidx.compose.runtime.LaunchedEffect(photo) { if (turning.value < 1f) turning.animateTo(1f, androidx.compose.animation.core.tween(CubeText.MILLIS, 250, androidx.compose.animation.core.LinearEasing)) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val ratio = picture.width.toFloat() / picture.height.coerceAtLeast(1)
        Overlay(
            picture, photo.pairs, original,
            Modifier.heightIn(max = 420.dp).aspectRatio(ratio.coerceIn(0.45f, 2.6f), matchHeightConstraintsFirst = ratio < 0.8f)
                .clip(RoundedCornerShape(16.dp)).background(JarvisColors.Surface)
                .border(1.dp, JarvisColors.GlassBorder, RoundedCornerShape(16.dp))
                .clickable(onClickLabel = "Büyüt") { if (turning.value < 1f) scope.launch { turning.snapTo(1f) } else large = true },
            turning = { turning.value },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { original = !original }) { Text(if (original) "Çeviriyi göster" else "Aslını göster") }
            OutlinedButton(onClick = { large = true }) { Text("Büyüt") }
        }
    }
    if (large) Dialog(onDismissRequest = { large = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Large(picture, photo.pairs, original, { original = !original }) { large = false }
    }
}

@Composable
private fun Large(picture: ImageBitmap, pairs: List<PhotoTranslate.Pair>, original: Boolean, onSwitch: () -> Unit, onClose: () -> Unit) {
    var zoom by remember { mutableFloatStateOf(1f) }
    var shift by remember { mutableStateOf(Offset.Zero) }
    Column(Modifier.fillMaxSize().background(Color(0xF2000000)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        BoxWithConstraints(
            Modifier.weight(1f).fillMaxWidth().clipToBounds().pointerInput(picture) {
                detectTransformGestures { centre, pan, by, _ ->
                    val z = (zoom * by).coerceIn(1f, 8f)
                    val middle = Offset(size.width / 2f, size.height / 2f)
                    // What is between the fingers stays there.
                    val moved = (shift - (centre - middle)) * (z / zoom) + (centre - middle) + pan
                    val fit = min(size.width.toFloat() / picture.width, size.height.toFloat() / picture.height)
                    val roomX = max(0f, picture.width * fit * z - size.width) / 2; val roomY = max(0f, picture.height * fit * z - size.height) / 2
                    shift = Offset(moved.x.coerceIn(-roomX, roomX), moved.y.coerceIn(-roomY, roomY))
                    zoom = z
                }
            },
        ) { Overlay(picture, pairs, original, Modifier.fillMaxSize(), zoom, shift) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = onSwitch) { Text(if (original) "Çeviriyi göster" else "Aslını göster", color = Color.White) }
            OutlinedButton(onClick = onClose) { Text("Kapat", color = Color.White) }
            Text("İki parmakla yaklaştırın", color = Color(0xFFB8B8C0), fontSize = 11.sp)
        }
    }
}

@Composable
private fun Overlay(picture: ImageBitmap, pairs: List<PhotoTranslate.Pair>, original: Boolean, modifier: Modifier, zoom: Float = 1f, shift: Offset = Offset.Zero, turning: () -> Float = { 1f }) {
    val measurer = rememberTextMeasurer(64)
    val said = if (original) "Fotoğrafın aslı" else "Çevrilmiş fotoğraf: " + pairs.mapNotNull { it.text }.joinToString(". ")
    Box(modifier.semantics { contentDescription = said }) {
        Canvas(Modifier.fillMaxSize()) {
            val fit = min(size.width / picture.width, size.height / picture.height) * zoom
            val w = picture.width * fit; val h = picture.height * fit
            val left = (size.width - w) / 2 + shift.x; val top = (size.height - h) / 2 + shift.y
            drawImage(picture, dstOffset = androidx.compose.ui.unit.IntOffset(left.roundToInt(), top.roundToInt()), dstSize = IntSize(w.roundToInt(), h.roundToInt()))
            val k = turning()
            if (!original && k >= 1f) for (p in pairs) label(measurer, p, left, top, w, h)
            if (!original && k < 1f) with(CubeText) {
                val shown = pairs.filter { it.text != null }
                shown.forEachIndexed { i, p ->
                    val pad = max(2f, p.block.h * h / p.block.lines * 0.12f); val bw = p.block.w * w; val bh = p.block.h * h
                    if (bw < 6f || bh < 4f) return@forEachIndexed
                    val box = Rect(Offset(left + p.block.x * w, top + p.block.y * h), Size(bw, bh))
                    block(
                        picture, box, Rect(p.block.x * picture.width, p.block.y * picture.height, (p.block.x + p.block.w) * picture.width, (p.block.y + p.block.h) * picture.height),
                        box.inflate(pad), k, left, w, shown.size, i * 101,
                    ) { label(measurer, p, left, top, w, h) }
                }
                sweep(k, left, top, w, h)
            }
        }
    }
}

/** A dark plate over the foreign words with the translation as large as it fits. */
private fun DrawScope.label(measurer: TextMeasurer, p: PhotoTranslate.Pair, left: Float, top: Float, w: Float, h: Float) {
    val text = p.text ?: return
    val b = p.block
    val pad = max(2f, b.h * h / b.lines * 0.12f)
    val boxW = b.w * w + pad * 2; val boxH = b.h * h + pad * 2
    if (boxW < 6f || boxH < 4f) return
    val perPx = 1f / (density * fontScale)
    fun lay(px: Float): TextLayoutResult = measurer.measure(
        text, TextStyle(color = Color.White, fontSize = (px * perPx).sp, lineHeight = (px * 1.18f * perPx).sp, fontWeight = FontWeight.Medium),
        constraints = Constraints(maxWidth = boxW.toInt().coerceAtLeast(1)),
    )
    var px = (b.h * h / b.lines * 0.86f).coerceIn(5f, 400f)
    var t = lay(px)
    // Turkish is often longer than what it stands for: smaller letters, down to half, then a taller plate.
    val least = max(4f, px * 0.5f)
    while ((t.size.height > boxH || t.hasVisualOverflow) && px > least) { px *= 0.92f; t = lay(px) }
    val tall = max(boxH, t.size.height.toFloat())
    val at = Offset(left + b.x * w - pad, top + b.y * h - pad)
    drawRoundRect(Color(0xFF141519), at, Size(boxW, tall), CornerRadius(pad))
    if (p.lostNumber) drawRoundRect(Color(0xFFFFB547), at, Size(boxW, tall), CornerRadius(pad), style = androidx.compose.ui.graphics.drawscope.Stroke(max(1f, pad / 3)))
    drawText(t, topLeft = Offset(at.x + (boxW - t.size.width) / 2, at.y + (tall - t.size.height) / 2))
}
