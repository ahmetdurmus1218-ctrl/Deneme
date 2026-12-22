package io.github.ahmetdurmus1218.jarvis.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.ahmetdurmus1218.jarvis.core.emergency.Emergency
import io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisColors
import kotlinx.coroutines.launch

/**
 * 🆘 Acil durum: emergency numbers and first steps, built into the app. Opens instantly, with no
 * language model, book or network. [dial] opens the phone's dialer with the number (null on the PC).
 */
@Composable
fun EmergencyPanel(dial: (suspend (String) -> String?)?, topic: String? = null, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var info by remember { mutableStateOf<String?>(null) }
    var open by remember { mutableStateOf(setOf(topic ?: Emergency.sections.first().title)) }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.7f)).clickable(onClick = onClose), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(12.dp)
                .background(JarvisColors.Surface, RoundedCornerShape(18.dp))
                .border(1.dp, JarvisColors.Red.copy(alpha = 0.7f), RoundedCornerShape(18.dp))
                .clickable(enabled = false) {}
                .padding(14.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(Emergency.TITLE, color = JarvisColors.Red, fontFamily = FontFamily.Monospace, letterSpacing = 3.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                TextButton(onClick = onClose) { Text("KAPAT", color = JarvisColors.TextDim, fontSize = 11.sp) }
            }
            Text("Hayati tehlike varsa önce 112'yi arayın.", color = JarvisColors.Text, fontWeight = FontWeight.SemiBold)

            Emergency.numbers.forEach { n ->
                Row(
                    Modifier.fillMaxWidth().background(JarvisColors.SurfaceHigh, RoundedCornerShape(10.dp)).padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(n.number, color = JarvisColors.Red, fontSize = 22.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                    Text(n.what, color = JarvisColors.Text, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    if (dial != null) {
                        Button(
                            onClick = { scope.launch { info = dial(n.number) } },
                            colors = ButtonDefaults.buttonColors(containerColor = JarvisColors.Red.copy(alpha = 0.85f)),
                            modifier = Modifier.semantics { contentDescription = "${n.number} numarasını çevir" },
                        ) { Text("📞 Ara") }
                    }
                }
            }
            info?.let { Text(it, color = JarvisColors.Amber, fontSize = 12.sp) }

            Emergency.sections.forEach { sec ->
                val expanded = sec.title in open
                Column(
                    Modifier.fillMaxWidth()
                        .background(JarvisColors.SurfaceHigh, RoundedCornerShape(12.dp))
                        .clickable { open = if (expanded) open - sec.title else open + sec.title }
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${sec.icon}  ${sec.title}", color = JarvisColors.Cyan, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        Text(if (expanded) "▲" else "▼", color = JarvisColors.TextDim, fontSize = 12.sp)
                    }
                    if (expanded) {
                        sec.steps.forEachIndexed { i, step ->
                            Text("${i + 1}. $step", color = JarvisColors.Text, fontSize = 14.sp)
                        }
                    }
                }
            }
            Text(Emergency.DISCLAIMER, color = JarvisColors.TextDim, fontSize = 11.sp)
        }
    }
}
