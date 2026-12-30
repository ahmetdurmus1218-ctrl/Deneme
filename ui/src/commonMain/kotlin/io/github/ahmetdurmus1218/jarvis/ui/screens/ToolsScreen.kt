package io.github.ahmetdurmus1218.jarvis.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.ahmetdurmus1218.jarvis.ui.fx.ToolWheel
import io.github.ahmetdurmus1218.jarvis.ui.fx.WheelTool
import io.github.ahmetdurmus1218.jarvis.ui.fx.moving
import io.github.ahmetdurmus1218.jarvis.ui.fx.toolArt
import io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisColors

/**
 * One tool under ＋ (D87). [title] matches the guide's section name (Guide.Place.section).
 * [favourite] tools are the big tiles at the top; the rest are rows under "Diğer".
 */
data class ToolCard(
    val emoji: String,
    val title: String,
    val note: String,
    val urgent: Boolean = false,
    val favourite: Boolean = false,
    val onClick: () -> Unit,
)

/**
 * The ＋ sheet of the Rick tab (D87): the tools used most as large tiles, everything else as a
 * plain list. It replaces the Araçlar tab, so the bottom bar keeps only three tabs.
 */
@Composable
fun ToolsSheet(cards: List<ToolCard>, highlight: String? = null, onClose: () -> Unit) {
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f))
            .clickable(interactionSource = null, indication = null, onClick = onClose),
    ) {
        Column(
            Modifier.align(Alignment.BottomCenter).widthIn(max = 620.dp).fillMaxWidth()
                .background(JarvisColors.Surface, RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                // Taps inside the sheet do not close it.
                .clickable(interactionSource = null, indication = null) {}
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(Modifier.align(Alignment.CenterHorizontally).size(40.dp, 4.dp).background(JarvisColors.TextDim.copy(alpha = 0.4f), RoundedCornerShape(50)))
            // The glass wheel (D160); the tiles below stay as they were.
            if (moving) {
                val wheel = cards.mapNotNull { c -> toolArt(c.title)?.let { art -> WheelTool(c.title, art) { onClose(); c.onClick() } } }
                ToolWheel(wheel, wheel.indexOfFirst { it.title == highlight }.coerceAtLeast(0))
            }
            val tiles = cards.filter { it.favourite }
            tiles.chunked(3).forEach { row ->
                Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { c -> Tile(c, c.title == highlight, Modifier.weight(1f).fillMaxHeight()) { onClose(); c.onClick() } }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            val rest = cards.filterNot { it.favourite }
            if (rest.isNotEmpty()) {
                Text("Diğer", color = JarvisColors.TextDim, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp, top = 6.dp))
                Column(Modifier.fillMaxWidth().background(JarvisColors.SurfaceHigh, RoundedCornerShape(16.dp))) {
                    rest.forEachIndexed { i, c ->
                        ToolRow(c, c.title == highlight) { onClose(); c.onClick() }
                        if (i < rest.lastIndex) Box(Modifier.fillMaxWidth().padding(start = 52.dp).height(1.dp).background(JarvisColors.Background.copy(alpha = 0.6f)))
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable
private fun Tile(c: ToolCard, lit: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.heightIn(min = 92.dp)
            .background(if (lit) JarvisColors.Cyan.copy(alpha = 0.16f) else JarvisColors.SurfaceHigh, RoundedCornerShape(18.dp))
            .then(if (lit) Modifier.border(2.dp, JarvisColors.Cyan, RoundedCornerShape(18.dp)) else Modifier)
            .semantics { role = Role.Button }
            .clickable(onClick = onClick).padding(vertical = 14.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
    ) {
        Text(c.emoji, fontSize = 28.sp)
        Text(c.title, color = JarvisColors.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center, maxLines = 2)
    }
}

@Composable
private fun ToolRow(c: ToolCard, lit: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .background(if (lit) JarvisColors.Cyan.copy(alpha = 0.16f) else Color.Transparent, RoundedCornerShape(16.dp))
            .semantics { role = Role.Button }
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(c.emoji, fontSize = 20.sp, modifier = Modifier.width(38.dp))
        Column(Modifier.weight(1f)) {
            Text(c.title, color = if (c.urgent) JarvisColors.Red else JarvisColors.Text, fontSize = 15.sp, fontWeight = if (c.urgent) FontWeight.SemiBold else FontWeight.Normal)
            Text(c.note, color = JarvisColors.TextDim, fontSize = 12.sp)
        }
        Text("›", color = JarvisColors.TextDim, fontSize = 20.sp)
    }
}
