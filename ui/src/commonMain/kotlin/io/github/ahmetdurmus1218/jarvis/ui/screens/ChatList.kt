package io.github.ahmetdurmus1218.jarvis.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.ahmetdurmus1218.jarvis.core.AssistantName
import io.github.ahmetdurmus1218.jarvis.core.chat.ChatEntry
import io.github.ahmetdurmus1218.jarvis.core.chat.Chats
import io.github.ahmetdurmus1218.jarvis.core.time.NowProvider
import io.github.ahmetdurmus1218.jarvis.ui.JarvisController
import io.github.ahmetdurmus1218.jarvis.ui.components.RickIcon
import io.github.ahmetdurmus1218.jarvis.ui.components.RickIconView
import io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisColors

/** Where the menu's rows are, for the guide's "Yerini göster". */
enum class MenuSpot { STUDIO, SETTINGS }

/**
 * The menu of the one chat screen (D103), like the sidebar of ChatGPT or Claude: "Yeni sohbet", a search, the
 * saved chats by day, the Studio, and Ayarlar at the bottom. On the PC it stays on the left; on a phone it
 * slides in from ☰.
 */
@Composable
fun ChatListPanel(
    controller: JarvisController,
    /** What is open next to it ("Stüdyo" / "Ayarlar" lit), null for the chat. */
    open: MenuSpot?,
    onNewChat: () -> Unit,
    onOpenChat: (String) -> Unit,
    onStudio: () -> Unit,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
    onSpot: (MenuSpot, Rect) -> Unit = { _, _ -> },
) {
    val entries by controller.chatList.collectAsState()
    val current by controller.chatId.collectAsState()
    // Kept with the controller (D158): the phone's drawer closes when a chat is opened, and the search must still be there.
    var query by controller.chatSearch
    val undos = io.github.ahmetdurmus1218.jarvis.ui.LocalUndos.current
    var results by remember(query, entries) { mutableStateOf<List<ChatEntry>?>(null) }
    var searchError by remember(query, entries) { mutableStateOf(false) }
    LaunchedEffect(query, entries) {
        if (query.isBlank()) return@LaunchedEffect
        delay(220)
        try {
            results = withContext(Dispatchers.Default) { controller.searchChats(query) { ensureActive() } }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            searchError = true
        }
    }
    val shown = if (query.isBlank()) entries else results.orEmpty()
    var menuFor by remember { mutableStateOf<String?>(null) }
    var renaming by remember { mutableStateOf<String?>(null) }
    var askDeleteAll by remember { mutableStateOf(false) }
    Column(modifier.fillMaxHeight().background(JarvisColors.Surface).padding(horizontal = 10.dp, vertical = 12.dp)) {
        Text(
            AssistantName.DOTTED, color = JarvisColors.Cyan, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold,
            letterSpacing = 3.sp, fontSize = 15.sp, modifier = Modifier.padding(start = 8.dp, top = 4.dp, bottom = 4.dp),
        )
        io.github.ahmetdurmus1218.jarvis.ui.components.OfflinePill(Modifier.padding(start = 6.dp, bottom = 12.dp))
        MenuRow(RickIcon.CHAT, "Yeni sohbet", lit = false, bold = true, onClick = onNewChat)
        MenuRow(RickIcon.CUBE, "Stüdyo", lit = open == MenuSpot.STUDIO, modifier = Modifier.onGloballyPositioned { onSpot(MenuSpot.STUDIO, it.boundsInRoot()) }, onClick = onStudio)
        Spacer(Modifier.height(8.dp))
        // The search box.
        Row(
            Modifier.fillMaxWidth().background(JarvisColors.SurfaceHigh, RoundedCornerShape(14.dp))
                .border(1.dp, if (query.isBlank()) JarvisColors.GlassBorder else JarvisColors.Cyan, RoundedCornerShape(14.dp))
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f).padding(vertical = 14.dp)) {
                if (query.isEmpty()) Text("🔍 Sohbetlerde ara", color = JarvisColors.TextDim, fontSize = 13.sp)
                BasicTextField(
                    query, { query = it }, singleLine = true,
                    textStyle = TextStyle(color = JarvisColors.Text, fontSize = 13.sp),
                    cursorBrush = SolidColor(JarvisColors.Cyan),
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Sohbetlerde ara" },
                )
            }
            if (query.isNotEmpty()) TextButton(onClick = { query = "" }) { Text("Temizle", fontSize = 12.sp) }
        }
        Spacer(Modifier.height(6.dp))
        val now = NowProvider.System.now()
        val dayStart = now.epochMillis - ((now.hour * 60L + now.minute) * 60_000L)
        val groups = shown.map { Chats.group(it.updated, now.epochMillis, dayStart) }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = controller.chatListState) {
            item {
                if (!controller.keepsChats || !controller.settings.state.value.saveChats) {
                    Text("Sohbetler kaydedilmiyor (Ayarlar → Gizlilik).", color = JarvisColors.TextDim, fontSize = 12.sp, modifier = Modifier.padding(8.dp))
                } else if (searchError) {
                    Text("Arama tamamlanamadı. Tekrar deneyin.", color = JarvisColors.Amber)
                } else if (query.isNotBlank() && results == null) {
                    Text("Sohbetler aranıyor…", color = JarvisColors.TextDim, modifier = Modifier.padding(8.dp))
                } else if (shown.isEmpty()) {
                    Text(
                        if (query.isBlank()) "Henüz kayıtlı sohbet yok. Konuştuklarınız burada sohbet sohbet durur." else "Bulunamadı.",
                        color = JarvisColors.TextDim, fontSize = 12.sp, modifier = Modifier.padding(8.dp),
                    )
                } else if (query.isNotBlank()) {
                    Text("${shown.size} sohbet bulundu", color = JarvisColors.TextDim, fontSize = 12.sp, modifier = Modifier.padding(8.dp))
                }
            }
            itemsIndexed(shown, key = { _, e -> e.id }) { i, e ->
                val g = groups[i]
                if (g != groups.getOrNull(i - 1)) {
                    Text(g, color = JarvisColors.TextDim, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 8.dp, top = 12.dp, bottom = 4.dp))
                }
                ChatRow(
                    e, selected = e.id == current && open == null,
                    menuOpen = menuFor == e.id,
                    renaming = renaming == e.id,
                    onOpen = { menuFor = null; onOpenChat(e.id) },
                    onMenu = { menuFor = if (menuFor == e.id) null else e.id },
                    onRename = { renaming = e.id; menuFor = null },
                    onRenamed = { t -> controller.renameChat(e.id, t); renaming = null },
                    onDelete = {
                        controller.deleteChat(e.id)?.let { back -> undos?.offer("Sohbet silindi: ${e.title}", back) }
                        menuFor = null
                    },
                )
            }
            if (entries.isNotEmpty() && query.isBlank()) item {
                Spacer(Modifier.height(10.dp))
                if (askDeleteAll) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Hepsi silinsin mi?", color = JarvisColors.Amber, fontSize = 12.sp, modifier = Modifier.weight(1f).padding(start = 8.dp))
                        TextButton(onClick = { controller.deleteAllChats(); askDeleteAll = false }) { Text("Evet, sil", color = JarvisColors.Red, fontSize = 12.sp) }
                        TextButton(onClick = { askDeleteAll = false }) { Text("Vazgeç", fontSize = 12.sp) }
                    }
                } else {
                    TextButton(onClick = { askDeleteAll = true }) { Text("Tüm sohbetleri sil", color = JarvisColors.TextDim, fontSize = 12.sp) }
                }
            }
        }
        MenuRow(RickIcon.GEAR, "Ayarlar", lit = open == MenuSpot.SETTINGS, modifier = Modifier.onGloballyPositioned { onSpot(MenuSpot.SETTINGS, it.boundsInRoot()) }, onClick = onSettings)
    }
}

@Composable
private fun MenuRow(icon: RickIcon, label: String, lit: Boolean, bold: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(if (lit) JarvisColors.Cyan.copy(alpha = 0.14f) else androidx.compose.ui.graphics.Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RickIconView(icon, if (bold || lit) JarvisColors.CyanBright else JarvisColors.TextDim, size = 18.dp)
        Spacer(Modifier.width(10.dp))
        Text(label, color = JarvisColors.Text, fontSize = 14.sp, fontWeight = if (bold || lit) FontWeight.SemiBold else FontWeight.Normal)
    }
}

@Composable
private fun ChatRow(
    e: ChatEntry,
    selected: Boolean,
    menuOpen: Boolean,
    renaming: Boolean,
    onOpen: () -> Unit,
    onMenu: () -> Unit,
    onRename: () -> Unit,
    onRenamed: (String) -> Unit,
    onDelete: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                .background(if (selected) JarvisColors.Cyan.copy(alpha = 0.13f) else androidx.compose.ui.graphics.Color.Transparent)
                .clickable(onClick = onOpen).padding(start = 10.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (renaming) {
                // The old name, the cursor at its end, ready to be typed over.
                var t by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(e.title, androidx.compose.ui.text.TextRange(e.title.length))) }
                val focus = remember { androidx.compose.ui.focus.FocusRequester() }
                BasicTextField(
                    t, { t = it }, singleLine = true,
                    textStyle = TextStyle(color = JarvisColors.Text, fontSize = 13.sp),
                    cursorBrush = SolidColor(JarvisColors.Cyan),
                    modifier = Modifier.weight(1f).focusRequester(focus).semantics { contentDescription = "Sohbetin yeni adı" },
                )
                androidx.compose.runtime.LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
                TextButton(onClick = { onRenamed(t.text) }) { Text("Tamam", fontSize = 12.sp) }
            } else {
                Text(
                    e.title, color = if (selected) JarvisColors.Text else JarvisColors.Text.copy(alpha = 0.85f), fontSize = 13.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                Text(
                    "⋯", color = JarvisColors.TextDim, fontSize = 16.sp,
                    modifier = Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onMenu)
                        .semantics { contentDescription = "Sohbet seçenekleri: ${e.title}" }.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
        if (menuOpen) {
            Row(Modifier.padding(start = 6.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                TextButton(onClick = onRename) { Text("Yeniden adlandır", color = JarvisColors.Text, fontSize = 12.sp) }
                TextButton(onClick = onDelete) { Text("Sil", color = JarvisColors.Red, fontSize = 12.sp) }
            }
        }
    }
}

/** The phone's ☰ menu: the same list sliding in over the chat; a tap beside it closes it. */
@Composable
fun ChatDrawer(onClose: () -> Unit, content: @Composable (Modifier) -> Unit) {
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.5f))
                .clickable(interactionSource = null, indication = null, onClick = onClose)
                .semantics { contentDescription = "Menüyü kapat" },
        )
        content(Modifier.fillMaxWidth(0.84f).align(Alignment.CenterStart))
    }
}
