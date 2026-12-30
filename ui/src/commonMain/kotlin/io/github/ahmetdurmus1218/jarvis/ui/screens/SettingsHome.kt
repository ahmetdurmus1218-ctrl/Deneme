package io.github.ahmetdurmus1218.jarvis.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisColors
import io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisUi

/**
 * The rows of the Ayarlar tab (D87), in groups. A row's [title] is the guide's section name
 * (Guide.Place.section), so "Ayarlar → Görünüm" names exactly what is on the screen.
 */
enum class SettingsPage(val title: String, val note: String, val emoji: String, val group: String) {
    BRAIN("Beyin", "Hangi dil modeli, ne kadar düşünsün", "🧠", "RICK"),
    MODELS("Modeller", "İndir, doğrula, sil", "📦", "RICK"),
    VOICE("Ses ve dinleme", "Rick'in sesi, konuşma hızı, mikrofon", "🔊", "RICK"),
    LOOK("Görünüm", "Tema, Rick'in yüzü, ekranda Rick", "🎨", "RICK"),
    WAKE("Uyanış", "Uyku, alkış ve uyanma", "🌙", "RICK"),
    FACTS("Hakkımda", "Rick'in sizin hakkınızda hatırladıkları", "👤", "SİZ"),
    LEARNED("Öğrendikleri", "Seviyesi ve dersleri", "⭐", "SİZ"),
    DOCS("Belgeler", "PDF, Word, Excel ve diğer belgeleriniz", "📄", "SİZ"),
    NETLOG("Ağ kaydı", "Rick'in her internet isteği", "🛡", "GİZLİLİK"),
    PRIVACY("İnternet ve güvenlik", "İnternet teklifleri, güvenlik duvarı", "🔒", "GİZLİLİK"),
    ABOUT("Rick hakkında", "Hız, kapanma nedenleri, sürüm", "ℹ", "DİĞER"),
    ;

    companion object {
        fun byTitle(title: String?): SettingsPage? = entries.firstOrNull { it.title == title }
    }
}

/**
 * The Ayarlar tab: a plain grouped list; a row opens its page, with "‹ Ayarlar" to come back.
 * [fullOffline] is the one switch kept on the list itself (the privacy promise in one glance).
 */
@Composable
fun SettingsHome(
    page: SettingsPage?,
    onPage: (SettingsPage?) -> Unit,
    fullOffline: Boolean,
    onFullOffline: (Boolean) -> Unit,
    version: String,
    /** Where the list stands; held outside so it is the same after a page was open (D158). */
    scroll: androidx.compose.foundation.ScrollState = rememberScrollState(),
    content: @Composable (SettingsPage) -> Unit,
) {
    Column(Modifier.fillMaxSize().background(JarvisUi.page)) {
        if (page != null) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "‹ Ayarlar", color = JarvisColors.Cyan, fontSize = 16.sp,
                    modifier = Modifier.semantics { role = Role.Button; contentDescription = "Geri: Ayarlar" }
                        .clickable { onPage(null) }.padding(horizontal = 10.dp, vertical = 8.dp),
                )
                Text(page.title, color = JarvisColors.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 6.dp))
            }
            Box(Modifier.weight(1f).fillMaxWidth()) { content(page) }
            return@Column
        }
        PageScrollOf(scroll)
        Column(
            Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Ayarlar", color = JarvisColors.Text, fontSize = 26.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 4.dp, bottom = 4.dp))
            SettingsPage.entries.groupBy { it.group }.forEach { (group, rows) ->
                Text(group, color = JarvisColors.TextDim, fontSize = 12.sp, letterSpacing = 1.sp, modifier = Modifier.padding(start = 4.dp, top = 10.dp))
                Column(Modifier.widthIn(max = 720.dp).fillMaxWidth().background(JarvisColors.Surface, RoundedCornerShape(16.dp))) {
                    rows.forEachIndexed { i, p ->
                        PageRow(p) { onPage(p) }
                        if (i < rows.lastIndex || group == "GİZLİLİK") Divider()
                    }
                    if (group == "GİZLİLİK") {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("✈", fontSize = 20.sp, modifier = Modifier.width(38.dp))
                            Column(Modifier.weight(1f)) {
                                Text("Tam offline mod", color = JarvisColors.Text, fontSize = 15.sp)
                                Text("Tüm indirmeler ve internet teklifleri kapalı", color = JarvisColors.TextDim, fontSize = 12.sp)
                            }
                            Switch(checked = fullOffline, onCheckedChange = onFullOffline)
                        }
                    }
                }
            }
            Text("Rick $version · her şey bu cihazda", color = JarvisColors.TextDim, fontSize = 12.sp, modifier = Modifier.padding(start = 4.dp, top = 10.dp))
        }
    }
}

@Composable
private fun PageRow(p: SettingsPage, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().semantics { role = Role.Button }.clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(p.emoji, fontSize = 20.sp, modifier = Modifier.width(38.dp))
        Column(Modifier.weight(1f)) {
            Text(p.title, color = JarvisColors.Text, fontSize = 15.sp)
            Text(p.note, color = JarvisColors.TextDim, fontSize = 12.sp)
        }
        Text("›", color = JarvisColors.TextDim, fontSize = 20.sp)
    }
}

@Composable
private fun Divider() {
    Box(Modifier.fillMaxWidth().padding(start = 52.dp).height(1.dp).background(JarvisColors.Background.copy(alpha = 0.6f)))
}

/** Which blocks of the settings page belong to [page] (null: all of them, as before D87). */
internal fun SettingsPage?.shows(p: SettingsPage): Boolean = this == null || this == p

