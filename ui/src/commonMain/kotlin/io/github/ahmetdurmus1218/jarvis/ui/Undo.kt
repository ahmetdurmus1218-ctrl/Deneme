package io.github.ahmetdurmus1218.jarvis.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.time.TimeSource

/**
 * The last thing deleted, for a few seconds (D156): "Sohbet silindi · Geri al". Whatever is deleted is really deleted at
 * once; [Undo.back] writes it again. Only the newest one can be taken back.
 */
class Undos(val scope: kotlinx.coroutines.CoroutineScope) {
    class Undo(val text: String, val back: () -> Unit)

    private val _now = MutableStateFlow<Undo?>(null)
    val now: StateFlow<Undo?> = _now
    /** The same one a little longer than the bar stands: saying "geri al" takes more time than a tap. */
    private var last: Undo? = null
    private var at = TimeSource.Monotonic.markNow()

    fun offer(text: String, back: () -> Unit) { _now.value = Undo(text, back).also { last = it }; at = TimeSource.Monotonic.markNow() }

    val canSay: Boolean get() = _now.value != null || last != null && at.elapsedNow().inWholeMilliseconds < SAY_MS

    fun takeBack() { sayBack() }

    /** "Geri al" as a tap or in words; what came back, or null when there is nothing (any more). */
    fun sayBack(): String? {
        val u = _now.value ?: last?.takeIf { at.elapsedNow().inWholeMilliseconds < SAY_MS } ?: return null
        _now.value = null; last = null
        u.back()
        return u.text
    }

    fun forget(u: Undo) { if (_now.value === u) _now.value = null }
}

/** Where the open screens put what they deleted; null: nobody shows the bar (a screen drawn alone in a test). */
val LocalUndos = staticCompositionLocalOf<Undos?> { null }

const val UNDO_MS = 7_000L
private const val SAY_MS = 120_000L

@Composable
fun UndoBar(undos: Undos, modifier: Modifier = Modifier) {
    val u by undos.now.collectAsState()
    val shown = u ?: return
    LaunchedEffect(shown) { delay(UNDO_MS); undos.forget(shown) }
    Row(
        modifier.padding(16.dp).widthIn(max = 460.dp)
            .background(JarvisColors.SurfaceHigh, RoundedCornerShape(18.dp))
            .border(1.dp, JarvisColors.Cyan.copy(alpha = 0.55f), RoundedCornerShape(18.dp))
            .semantics { liveRegion = LiveRegionMode.Polite }
            .padding(start = 18.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(shown.text, color = JarvisColors.Text, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        TextButton(onClick = { undos.takeBack() }) { Text("Geri al", color = JarvisColors.CyanBright, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
    }
}
