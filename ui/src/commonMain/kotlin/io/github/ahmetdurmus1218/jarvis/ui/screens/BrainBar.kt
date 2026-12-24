package io.github.ahmetdurmus1218.jarvis.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.ahmetdurmus1218.jarvis.core.llm.BrainLadder
import io.github.ahmetdurmus1218.jarvis.core.llm.ThinkLevel
import io.github.ahmetdurmus1218.jarvis.core.models.Platform
import io.github.ahmetdurmus1218.jarvis.ui.BrainChoice
import io.github.ahmetdurmus1218.jarvis.ui.JarvisController
import io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisColors

/**
 * Under the message box (D136), like the big chat apps: which brain answers, by name, and how much it thinks.
 * "Otomatik" leaves the brain to Rick (the one it measured as normal on this device, one rung up for a hard question);
 * a brain picked by name stays until the user changes it. Brains that are not installed are shown grey.
 */
@Composable
fun BrainBar(controller: JarvisController, accent: Color, modifier: Modifier = Modifier) {
    val b = controller.brains ?: return
    val s by controller.settings.state.collectAsState()
    val speeds by b.speeds.collectAsState()
    val raised by b.raisedId.collectAsState()
    var brainOpen by remember { mutableStateOf(false) }
    var thinkOpen by remember { mutableStateOf(false) }
    val all = remember(s, brainOpen) { b.allBrains() }
    val phone = remember { b.platform == Platform.ANDROID }
    // The brain answering now: the one picked by name (whatever this device's memory), else Rick's own choice.
    val active = remember(s, speeds, raised, brainOpen) { all.firstOrNull { it.id == b.activeId() } }
    val instead by b.standIn.collectAsState()
    val level = ThinkLevel.of(s.thinkLevel)
    val brainLabel = when {
        s.llmId == BrainChoice.PC_BRAIN -> "PC'nin beyni"
        s.llmId == null -> "Otomatik" + (active?.let { " · ${BrainLadder.shortName(it)}" } ?: "")
        instead != null -> "${BrainLadder.shortName(instead!!)} (${active?.let(BrainLadder::shortName)} açılamadı)"
        else -> active?.let(BrainLadder::shortName) ?: "Otomatik"
    }
    Row(
        modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, top = 2.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The brain's name may be long: it gives way, the thinking chip always shows whole.
        Box(Modifier.weight(1f, fill = false)) {
            Pill("🧠 $brainLabel ▾", accent, Modifier.testTag("brain-picker")) { brainOpen = true }
            DropdownMenu(expanded = brainOpen, onDismissRequest = { brainOpen = false }) {
                Choice(
                    "Otomatik", "Rick seçer: bu cihazda ölçtüğü normal beyin, zor soruda bir üstü",
                    selected = s.llmId == null, enabled = true,
                ) {
                    b.pick(null)
                    controller.switchBrainNow()
                    brainOpen = false
                }
                if (phone) {
                    Choice(
                        "PC'nin beyni", "Evde, hotspot bağlıyken PC cevaplar; bağlı değilken telefonun beyni",
                        selected = s.llmId == BrainChoice.PC_BRAIN, enabled = true,
                    ) {
                        b.pick(BrainChoice.PC_BRAIN)
                        brainOpen = false
                    }
                }
                all.forEach { item ->
                    // Every installed brain can be picked; one Rick finds heavy for this phone is marked, not hidden.
                    val usable = b.isInstalled(item)
                    Choice(BrainLadder.shortName(item), b.describe(item), selected = s.llmId == item.id, enabled = usable) {
                        brainOpen = false
                        if (usable) {
                            b.pick(item.id)
                            controller.switchBrainNow()
                        } else {
                            controller.showNotice("${BrainLadder.shortName(item)} bu cihazda kurulu değil. Ayarlar → Modeller'den indirebilirsiniz.")
                        }
                    }
                }
            }
        }
        Box {
            Pill("Düşünme: ${level.label} ▾", accent, Modifier.testTag("think-picker")) { thinkOpen = true }
            DropdownMenu(expanded = thinkOpen, onDismissRequest = { thinkOpen = false }) {
                ThinkLevel.entries.forEach { l ->
                    Choice(l.label, thinkText(l, s.llmId == null), selected = l == level, enabled = true) {
                        b.setLevel(l)
                        thinkOpen = false
                        if (s.llmId == null) controller.switchBrainNow()
                    }
                }
            }
        }
    }
}

/** What a thinking level does, in plain words; on "Otomatik" it also chooses the brain. */
fun thinkText(level: ThinkLevel, auto: Boolean): String = when (level) {
    ThinkLevel.LOW -> "Düşünmeden, kısa ve hızlı" + if (auto) "; en hızlı beyin" else ""
    ThinkLevel.MEDIUM -> "Kolay soruya kısa, zor soruya düşünerek (önerilen)"
    ThinkLevel.HIGH -> "Her soruda uzun düşünür; daha yavaş, daha dikkatli" + if (auto) "; en güçlü beyin" else ""
}

@Composable
private fun Pill(text: String, accent: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Text(
        text,
        color = accent,
        fontSize = 12.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(JarvisColors.SurfaceHigh)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
    )
}

@Composable
private fun Choice(title: String, detail: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    DropdownMenuItem(
        text = {
            Column {
                Text((if (selected) "✓ " else "") + title, color = if (enabled) JarvisColors.Text else JarvisColors.TextDim, fontSize = 14.sp)
                Text(detail, color = JarvisColors.TextDim, fontSize = 11.sp)
            }
        },
        onClick = onClick,
    )
}
