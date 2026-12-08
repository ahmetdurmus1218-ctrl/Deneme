package io.github.ahmetdurmus1218.jarvis.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisColors
import io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisUi

/** One card of the Araçlar tab. [title] matches the guide's section name (Guide.Place.section). */
data class ToolCard(val emoji: String, val title: String, val note: String, val urgent: Boolean = false, val onClick: () -> Unit)

/** The Araçlar tab: everything that used to hide behind ☰, as a grid of cards. */
@Composable
fun ToolsScreen(cards: List<ToolCard>, highlight: String? = null) {
    val scroll = rememberScrollState()
    PageScrollOf(scroll)
    BoxWithConstraints(Modifier.fillMaxSize().background(JarvisUi.page)) {
        val columns = when {
            maxWidth >= 900.dp -> 4
            maxWidth >= 600.dp -> 3
            else -> 2
        }
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Ne yapmak istersiniz? Bir karta dokunun ya da Rick'e söyleyin.", color = JarvisColors.TextDim, fontSize = 12.sp)
            cards.chunked(columns).forEach { row ->
                // Cards of a row share one height.
                Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { c -> Card(c, c.title == highlight, Modifier.weight(1f).fillMaxHeight()) }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun Card(c: ToolCard, lit: Boolean, modifier: Modifier) {
    val edge = when {
        lit -> JarvisColors.Cyan
        c.urgent -> JarvisColors.Red.copy(alpha = 0.6f)
        else -> JarvisColors.GlassBorder
    }
    Column(
        modifier.heightIn(min = 104.dp)
            .background(if (c.urgent) JarvisColors.Red.copy(alpha = 0.08f) else JarvisColors.Surface, RoundedCornerShape(16.dp))
            .border(if (lit) 2.dp else 1.dp, edge, RoundedCornerShape(16.dp))
            .semantics { role = Role.Button }
            .clickable(onClick = c.onClick).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(c.emoji, fontSize = 24.sp)
        Text(c.title, color = if (c.urgent) JarvisColors.Red else JarvisColors.Text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        Text(c.note, color = JarvisColors.TextDim, fontSize = 11.sp, modifier = Modifier.fillMaxWidth())
    }
}
