package io.github.ahmetdurmus1218.jarvis.ui.workshop

import kotlinx.coroutines.launch
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.ahmetdurmus1218.jarvis.core.workshop.BoxRunner
import io.github.ahmetdurmus1218.jarvis.core.workshop.CodeLanguage
import io.github.ahmetdurmus1218.jarvis.core.workshop.RunReport
import io.github.ahmetdurmus1218.jarvis.core.workshop.Stage
import io.github.ahmetdurmus1218.jarvis.core.workshop.WorkshopBox
import io.github.ahmetdurmus1218.jarvis.core.workshop.WorkshopProject
import io.github.ahmetdurmus1218.jarvis.core.workshop.WorkshopSummary
import io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisColors
import io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisUi

/** Words and colours for a stage, as the list and the project page show them. */
fun Stage.label(): String = when (this) {
    Stage.WRITING -> "Yazıyor…"
    Stage.CHECKING -> "Deniyor…"
    Stage.FIXING -> "Düzeltiyor…"
    Stage.READY -> "Hazır"
    Stage.NEEDS_WORK -> "Eksikleri var"
    Stage.PAUSED -> "Durduruldu"
    Stage.FAILED -> "Olmadı"
}

fun Stage.tint(): Color = when (this) {
    Stage.READY -> JarvisColors.Green
    Stage.FAILED -> JarvisColors.Red
    Stage.PAUSED -> JarvisColors.TextDim
    else -> JarvisColors.Amber
}

/**
 * The code workshop (D90): say what program you want; Rick writes it, tries it in the closed box,
 * fixes what fails and hands it over to use. The code itself is under "Ayrıntılar", for whoever wants it.
 */
@Composable
fun WorkshopPanel(model: WorkshopModel, box: WorkshopBoxPlatform?, phone: Boolean, formatTime: (Long) -> String, onClose: () -> Unit) {
    val open by model.open.collectAsState()
    Box(Modifier.fillMaxSize().background(JarvisUi.page).clickable(interactionSource = null, indication = null) {}) {
        val p = open
        if (p == null) WorkshopHome(model, phone, formatTime, onClose)
        else ProjectPage(model, p, box, formatTime) { model.hide() }
    }
}

@Composable
private fun Header(title: String, right: String? = null, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            "‹", color = JarvisColors.Text, fontSize = 30.sp,
            modifier = Modifier.semantics { role = Role.Button; contentDescription = "Geri" }.clickable(onClick = onBack).padding(horizontal = 12.dp),
        )
        Text(title, color = JarvisColors.Text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (right != null) Text(right, color = JarvisColors.TextDim, fontSize = 13.sp, maxLines = 1, modifier = Modifier.padding(start = 10.dp, end = 12.dp))
    }
}

@Composable
private fun Chip(text: String, on: Boolean, onClick: () -> Unit) {
    Text(
        text, fontSize = 14.sp,
        color = if (on) JarvisColors.Background else JarvisColors.Text,
        modifier = Modifier.clip(RoundedCornerShape(50))
            .background(if (on) JarvisColors.Text else JarvisColors.SurfaceHigh)
            .semantics { role = Role.Button }
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
    )
}

@Composable
private fun Button(text: String, primary: Boolean = true, enabled: Boolean = true, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Text(
        text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
        color = when { !enabled -> JarvisColors.TextDim; primary -> Color.White; else -> JarvisColors.Text },
        modifier = modifier.clip(RoundedCornerShape(12.dp))
            .background(if (primary && enabled) JarvisColors.Cyan else JarvisColors.SurfaceHigh)
            .semantics { role = Role.Button }
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 18.dp, vertical = 11.dp),
    )
}

@Composable
private fun Field(value: String, hint: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, minLines: Int = 1) {
    Box(modifier.background(JarvisColors.SurfaceHigh, RoundedCornerShape(14.dp)).padding(horizontal = 14.dp, vertical = 12.dp)) {
        if (value.isEmpty()) Text(hint, color = JarvisColors.TextDim, fontSize = 15.sp)
        BasicTextField(
            value, onChange, minLines = minLines,
            textStyle = TextStyle(color = JarvisColors.Text, fontSize = 15.sp),
            cursorBrush = SolidColor(JarvisColors.Cyan),
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = hint },
        )
    }
}

@Composable
private fun WorkshopHome(model: WorkshopModel, phone: Boolean, formatTime: (Long) -> String, onClose: () -> Unit) {
    val projects by model.projects.collectAsState()
    var request by remember { mutableStateOf("") }
    var language by remember { mutableStateOf<CodeLanguage?>(null) }
    Column(Modifier.fillMaxSize()) {
        Header("Atölye", "${projects.size} program", onClose)
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                Modifier.widthIn(max = 720.dp).fillMaxWidth().background(JarvisColors.Surface, RoundedCornerShape(18.dp)).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Ne yapalım?", color = JarvisColors.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Field(request, "Örn: market listesi, KDV hesaplayıcı, çarpım tablosu oyunu", { request = it }, minLines = 2)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Chip("Rick seçsin", language == null) { language = null }
                    Chip("Uygulama", language == CodeLanguage.WEB) { language = CodeLanguage.WEB }
                    Chip("Python", language == CodeLanguage.PYTHON) { language = CodeLanguage.PYTHON }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Rick yazar, internetsiz kapalı kutuda dener, hataları kendisi düzeltir. " +
                            if (phone) "Uygulamadan çıksanız da iş sürer." else "Pencereyi kapatsanız da iş sürer.",
                        color = JarvisColors.TextDim, fontSize = 13.sp, modifier = Modifier.weight(1f).padding(end = 10.dp),
                    )
                    Button("Yaz", enabled = request.isNotBlank()) { model.create(request.trim(), language); request = "" }
                }
            }
            if (projects.isEmpty()) {
                Text("Henüz program yok. Yukarıya ne istediğinizi yazın; gerisini Rick yapar.", color = JarvisColors.TextDim, fontSize = 14.sp, modifier = Modifier.padding(4.dp))
            }
            for (s in projects) ProjectRow(s, formatTime) { model.show(s.id) }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun ProjectRow(s: WorkshopSummary, formatTime: (Long) -> String, onClick: () -> Unit) {
    Row(
        Modifier.widthIn(max = 720.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(JarvisColors.Surface)
            .semantics { role = Role.Button }.clickable(onClick = onClick).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(if (s.language == CodeLanguage.PYTHON) "🐍" else "🧩", fontSize = 24.sp, modifier = Modifier.padding(end = 12.dp))
        Column(Modifier.weight(1f)) {
            Text(s.title, color = JarvisColors.Text, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOf(s.language.label, s.summary.ifBlank { null }, formatTime(s.updatedAt)).filterNotNull().joinToString(" · "),
                color = JarvisColors.TextDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Text(s.stage.label(), color = s.stage.tint(), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

private enum class View(val title: String) { PROGRAM("Program"), DETAILS("Ayrıntılar") }

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ProjectPage(model: WorkshopModel, p: WorkshopProject, box: WorkshopBoxPlatform?, formatTime: (Long) -> String, onBack: () -> Unit) {
    // While the keyboard is up the whole window is shorter by its height. The status card, the app
    // button and the view chips step aside then, so the program keeps its room instead of being
    // squeezed to a strip (the "screen suddenly narrows" report); they come back with the keyboard down.
    val typing = androidx.compose.foundation.layout.WindowInsets.isImeVisible
    var view by remember(p.id) { mutableStateOf(View.PROGRAM) }
    var change by remember(p.id) { mutableStateOf("") }
    var reloads by remember(p.id) { mutableStateOf(0) }
    val written by model.written.collectAsState()
    val active by model.working.collectAsState()
    var exported by remember(p.id) { mutableStateOf<String?>(null) }
    var exporting by remember(p.id) { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    Column(Modifier.fillMaxSize()) {
        Header(p.title, p.language.label, onBack)
        if (!typing) StatusCard(model, p, if (active?.id == p.id) written else 0, active?.id != p.id && p.stage.working)
        // v1.23: the finished program as an app of its own (APK on the phone, Windows app on the PC).
        val exportLabel = box?.exportLabel
        if (exportLabel != null && p.playable && !typing) {
            Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Chip(if (exporting) "Uygulama yapılıyor…" else exportLabel, false) {
                    if (exporting) return@Chip
                    val why = io.github.ahmetdurmus1218.jarvis.core.workshop.WorkshopExport.problem(p)
                    if (why != null) { exported = why; return@Chip }
                    exporting = true
                    scope.launch {
                        exported = runCatching { box.exportApp(p) }.getOrElse { "Uygulama yapılamadı: ${it.message}" }
                        exporting = false
                    }
                }
            }
            exported?.let { Text(it, color = JarvisColors.TextDim, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
        }
        if (!typing) Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            View.entries.forEach { v -> Chip(v.title, view == v) { view = v } }
            Spacer(Modifier.weight(1f))
            if (view == View.PROGRAM && p.playable) Chip("↻ Yeniden başlat", false) { reloads++ }
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp)) {
            when (view) {
                View.PROGRAM -> ProgramArea(p, box, reloads)
                View.DETAILS -> Details(model, p, formatTime)
            }
        }
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val hint = when {
                p.files.isEmpty() && p.stage.working -> "Program yazılıyor…"
                p.files.isEmpty() -> "İsteğinizi biraz açıp yeniden yazın…"
                p.language == CodeLanguage.PYTHON -> "Bir değişiklik isteyin: “sonuçları tablo olarak yaz”"
                else -> "Bir değişiklik isteyin: “düğmeler daha büyük olsun”"
            }
            Field(change, hint, { change = it }, Modifier.weight(1f))
            Button("Gönder", enabled = change.isNotBlank() && !p.stage.working) { model.change(p.id, change.trim()); change = "" }
        }
    }
}

@Composable
private fun StatusCard(model: WorkshopModel, p: WorkshopProject, written: Int, queued: Boolean) {
    Column(
        Modifier.padding(horizontal = 16.dp).fillMaxWidth().background(JarvisColors.Surface, RoundedCornerShape(16.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).background(p.stage.tint(), CircleShape))
            Text(
                (if (queued) "Sırada" else p.stage.label()) + (if (!queued && p.stage.working && p.round > 0) "  ·  tur ${p.round}" else "") +
                    (if (p.stage == Stage.WRITING || p.stage == Stage.FIXING) (if (written > 0) "  ·  ${chars(written)}" else "") else ""),
                color = JarvisColors.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 10.dp).weight(1f),
            )
            when {
                p.stage.working -> Button("Durdur", primary = false) { model.stop(p.id) }
                p.stage == Stage.PAUSED -> Button("Devam et") { model.resume(p.id) }
                p.stage == Stage.NEEDS_WORK || p.stage == Stage.FAILED -> Button("Tekrar dene", primary = false) { model.resume(p.id) }
            }
        }
        p.report?.let { r ->
            Text(r.summary(), color = if (r.ok) JarvisColors.Green else JarvisColors.TextDim, fontSize = 13.sp)
        }
        // Once it is ready the program gets the room; what happened stays under Ayrıntılar.
        if (p.stage != Stage.READY) p.steps.takeLast(3).forEach { s ->
            Text("• " + s.text, color = JarvisColors.TextDim, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (p.stage.working) Text(
            if (queued) "Bu proje sırada; aynı anda yalnızca bir Atölye işi çalışır."
            else "Kapatabilirsiniz; proje ve son adım kaydedilir. Sohbet için gerekirse bu işi durdurup sonra sürdürebilirsiniz.",
            color = JarvisColors.TextDim, fontSize = 11.sp,
        )
    }
}

private fun chars(n: Int) = if (n < 1000) "$n karakter yazıldı" else "${n / 1000},${(n % 1000) / 100} bin karakter yazıldı"

@Composable
private fun ProgramArea(p: WorkshopProject, box: WorkshopBoxPlatform?, reloads: Int) {
    val frame = Modifier.fillMaxSize().clip(RoundedCornerShape(16.dp)).border(1.dp, JarvisColors.GlassBorder, RoundedCornerShape(16.dp))
    val report = p.report
    when {
        p.files.isEmpty() -> Message(frame, if (p.stage.working) "Program yazılıyor. Hazır olunca burada açılacak." else "Henüz program yok.")
        report != null && report.leaves -> Message(frame, "Bu program internete çıkmaya çalıştı; güvenlik için açılmıyor. Ayrıntılar'da ne yaptığı yazıyor. “Tekrar dene” ile Rick düzeltebilir.", JarvisColors.Red)
        !p.playable -> Message(frame, if (p.stage.working) "Program testten geçince burada açılacak." else "Program tamamlanamadı. Kod ve hata bilgisi Ayrıntılar'da.")
        box == null -> Message(frame, "Bu cihazda programı gösterecek WebView yok.")
        else -> key(p.files, reloads) {
            val nonce = remember { BoxRunner.newNonce() }
            val html = remember { WorkshopBox.page(p, WorkshopBox.Mode.USE, nonce) }
            box.ProgramView(html, WorkshopBox.csp(p.language), {}, frame)
        }
    }
}

@Composable
private fun Message(modifier: Modifier, text: String, color: Color = JarvisColors.TextDim) {
    Box(modifier.background(JarvisColors.Surface).padding(24.dp), contentAlignment = Alignment.Center) {
        Text(text, color = color, fontSize = 15.sp)
    }
}

@Composable
private fun Details(model: WorkshopModel, p: WorkshopProject, formatTime: (Long) -> String) {
    var openFile by remember(p.id) { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Section("İstek") {
            Text(p.request, color = JarvisColors.Text, fontSize = 14.sp)
            p.changes.forEach { Text("↳ $it", color = JarvisColors.TextDim, fontSize = 13.sp) }
        }
        p.report?.let { Checks(it) }
        Section("Dosyalar") {
            if (p.files.isEmpty()) Text("Henüz dosya yok.", color = JarvisColors.TextDim, fontSize = 13.sp)
            p.files.forEach { f ->
                val lines = f.text.lines()
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { openFile = if (openFile == f.path) null else f.path }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(if (openFile == f.path) "▾" else "▸", color = JarvisColors.TextDim, modifier = Modifier.padding(end = 8.dp))
                    Text(f.path, color = JarvisColors.Text, fontFamily = FontFamily.Monospace, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Text("${lines.size} satır", color = JarvisColors.TextDim, fontSize = 12.sp)
                }
                if (openFile == f.path) {
                    val shown = lines.take(MAX_LINES).mapIndexed { i, l -> "${(i + 1).toString().padStart(4)}  $l" }.joinToString("\n") +
                        if (lines.size > MAX_LINES) "\n      … ${lines.size - MAX_LINES} satır daha" else ""
                    Box(Modifier.fillMaxWidth().background(JarvisColors.Background, RoundedCornerShape(10.dp)).horizontalScroll(rememberScrollState()).padding(10.dp)) {
                        Text(shown, color = JarvisColors.Text, fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 16.sp, softWrap = false)
                    }
                }
            }
        }
        if (p.versions.isNotEmpty()) Section("Sürümler") {
            p.versions.reversed().forEach { v ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text("Sürüm ${v.number} · ${v.note}", color = JarvisColors.Text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(v.report?.summary().orEmpty(), color = JarvisColors.TextDim, fontSize = 12.sp)
                    }
                    if (v.files != p.files && !p.stage.working) Chip("Geri al", false) { model.restore(p.id, v.number) }
                }
            }
        }
        Section("Neler oldu") {
            p.steps.reversed().take(40).forEach { s ->
                Text(formatTime(s.at) + "  " + s.text, color = JarvisColors.TextDim, fontSize = 12.sp)
            }
        }
        Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
            Button("Programı sil", primary = false) { model.delete(p.id) }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun Checks(r: RunReport) {
    Section("Kontroller") {
        Text(r.summary(), color = if (r.ok) JarvisColors.Green else JarvisColors.Amber, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        r.tests.forEach { t ->
            Row {
                Text(if (t.passed) "✓" else "✗", color = if (t.passed) JarvisColors.Green else JarvisColors.Red, modifier = Modifier.padding(end = 8.dp))
                Column {
                    Text(t.name, color = JarvisColors.Text, fontSize = 13.sp)
                    if (!t.passed && t.message.isNotBlank()) Text(t.message, color = JarvisColors.TextDim, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                }
            }
        }
        r.problems().filterNot { it.startsWith("Test kaldı") }.forEach { Text("• $it", color = JarvisColors.Amber, fontSize = 12.sp) }
        if (r.output.isNotBlank()) {
            Text("Çıktı", color = JarvisColors.TextDim, fontSize = 12.sp)
            Text(r.output.takeLast(1500), color = JarvisColors.Text, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(JarvisColors.Surface, RoundedCornerShape(16.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(title, color = JarvisColors.TextDim, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        content()
    }
}

private const val MAX_LINES = 400
