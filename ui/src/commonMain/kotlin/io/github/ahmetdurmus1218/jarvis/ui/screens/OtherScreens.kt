package io.github.ahmetdurmus1218.jarvis.ui.screens

import io.github.ahmetdurmus1218.jarvis.ui.ModelCheck
import io.github.ahmetdurmus1218.jarvis.ui.FullCheck
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.ahmetdurmus1218.jarvis.core.memory.Fact
import io.github.ahmetdurmus1218.jarvis.core.memory.MemoryStore
import io.github.ahmetdurmus1218.jarvis.core.models.FileBundle
import io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry
import io.github.ahmetdurmus1218.jarvis.core.models.StorageCheck
import io.github.ahmetdurmus1218.jarvis.core.models.formatBytes
import io.github.ahmetdurmus1218.jarvis.core.netlog.NetworkEvent
import io.github.ahmetdurmus1218.jarvis.core.knowledge.DocumentIndex
import io.github.ahmetdurmus1218.jarvis.ui.DocumentPick
import io.github.ahmetdurmus1218.jarvis.ui.DownloadState
import io.github.ahmetdurmus1218.jarvis.ui.ModelInstaller
import io.github.ahmetdurmus1218.jarvis.ui.PlatformBridge
import io.github.ahmetdurmus1218.jarvis.ui.SettingsStore
import io.github.ahmetdurmus1218.jarvis.ui.SpeechInput
import io.github.ahmetdurmus1218.jarvis.ui.VoiceChoice
import io.github.ahmetdurmus1218.jarvis.ui.VoiceGender
import io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisColors
import io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisUi
import io.github.ahmetdurmus1218.jarvis.ui.runsByHand
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
private fun ScreenColumn(title: String?, content: @Composable () -> Unit) {
    val scroll = rememberScrollState()
    PageScrollOf(scroll)
    Column(
        Modifier.fillMaxSize().background(JarvisUi.page).verticalScroll(scroll).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Inside a tab with sections the section bar names the page; no second title.
        if (title != null) Text(title, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = JarvisColors.Cyan)
        content()
    }
}

@Composable
fun ModelsScreen(bridge: PlatformBridge, registry: ModelRegistry, installer: ModelInstaller, titled: Boolean = true) {
    val scope = rememberCoroutineScope()
    val status by installer.status.collectAsState()
    val version by installer.installedVersion.collectAsState()
    var msg by remember { mutableStateOf<String?>(null) }
    // A brain for another phone's chip is never offered (D169).
    val items = registry.forPlatform(bridge.platform).filter { it.kind !in FileBundle.HAND_PICKED || bridge.runsByHand(it) || bridge.models.isInstalled(it) }
    val gate by bridge.downloader.state.collectAsState()
    // Free space, read again after every install or delete.
    val free = remember(version, status.size) { runCatching { bridge.freeStorageBytes() }.getOrDefault(0L) }
    ScreenColumn("Modeller".takeIf { titled }) {
        Text("Her dosyanın SHA-256 özeti models.lock.json ile karşılaştırılır. Kilit: ${registry.lock.generatedAt ?: "boş"}", color = JarvisColors.TextDim, fontSize = 12.sp)
        if (free > 0) {
            val low = StorageCheck.lowWarning(free)
            Text(low?.let { "⚠ $it" } ?: "Boş alan: ${formatBytes(free)}", color = if (low != null) JarvisColors.Red else JarvisColors.TextDim, fontSize = 13.sp)
        }
        when (val g = gate) {
            is DownloadState.Ready -> Text("İndirme yolu: ${g.label}", color = JarvisColors.Green, fontSize = 13.sp)
            DownloadState.Unavailable -> Text(installer.gateMissingText(), color = JarvisColors.Amber, fontSize = 13.sp)
        }
        OutlinedButton(onClick = {
            scope.launch {
                msg = when (val r = installer.importFromFile()) {
                    is ModelInstaller.ImportResult.Installed -> "Eklendi ve doğrulandı: ${r.item.title}"
                    is ModelInstaller.ImportResult.KeptUnverified -> "Doğrulanmadan eklendi: ${r.fileName}"
                    is ModelInstaller.ImportResult.Discarded -> r.reason
                    ModelInstaller.ImportResult.Cancelled -> null
                }
            }
        }) { Text("Dosyadan yükle") }
        OutlinedButton(onClick = {
            scope.launch { msg = foundText(installer.findLocal(items, askFolder = true)) }
        }) { Text("📂 Klasörde bul (indirmeden)") }
        msg?.let { Text(it, color = JarvisColors.Amber) }
        if (items.isEmpty()) Text("Bu sürümün kilit dosyasında model yok.", color = JarvisColors.Amber)
        val queued by installer.queued.collectAsState()
        val firstBook = items.firstOrNull { it.kind == "zim" }?.group
        var asking by remember { mutableStateOf<String?>(null) }
        items.groupBy { it.group }.forEach { (groupId, group) ->
            if (groupId == firstBook) {
                Text("📚 Kitaplar", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 12.dp))
                Text(
                    "İnternetsiz okunur. Rick sorularınızı kurulu kitaplardan kaynak göstererek cevaplar: Wikipedia, sağlık, tamir, afet ve yaşam.",
                    color = JarvisColors.TextDim, fontSize = 12.sp,
                )
            }
            // One button per group: Whisper needs encoder + decoder + tokens together.
            val installedFlags = group.map { item -> remember(version, item.id) { bridge.models.isInstalled(item) } }
            group.forEachIndexed { i, item ->
                val partial = !installedFlags[i] && remember(version, item.id, status[item.id]) { runCatching { bridge.models.partialBytes(item) > 0 }.getOrDefault(false) }
                ItemRow(item, status[item.id], installedFlags[i], partial)
            }
            val groupMissing = group.filterIndexed { i, _ -> !installedFlags[i] }
            // On the PC the program that runs the file (kiwix-tools, llama.cpp) comes along in the same download.
            val missing = if (groupMissing.isEmpty()) emptyList() else registry.withRuntime(group, bridge.platform).filter { !bridge.models.isInstalled(it) }
            // Another download running does not lock this one: it is approved now and waits in the queue.
            val inQueue = group.any { it.id in queued }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (groupMissing.isEmpty()) {
                    TextButton(enabled = !inQueue, onClick = { asking = groupId }) { Text("Sil") }
                    if (asking == groupId) DeleteModelQuestion(group, onNo = { asking = null }) { asking = null; group.forEach { installer.delete(it) } }
                } else {
                    val label = if (missing.size > 1) "İndir (${missing.size} dosya, ${formatBytes(missing.sumOf { it.size })})" else "İndir"
                    TextButton(enabled = !inQueue, onClick = {
                        // Checked before the approval screen: no point in asking for a download that cannot fit.
                        val problem = installer.storageProblem(missing)
                        if (problem != null) {
                            // Shown under the item itself, where the user just tapped.
                            missing.forEach { installer.setStatus(it.id, io.github.ahmetdurmus1218.jarvis.ui.ItemStatus.Failed(problem)) }
                        } else installer.installInBackground(missing, "Kullanıcı isteği: ${group.first().title}")
                    }) { Text(label) }
                }
            }
        }
        if (queued.size > 1) Text("İndirmeler sırayla yapılır: biri bitince sıradaki kendiliğinden başlar.", color = JarvisColors.TextDim, fontSize = 12.sp)
        val unverified = remember(version) { bridge.models.importedUnverifiedFiles() }
        if (unverified.isNotEmpty()) {
            Text("Doğrulanmamış dosyalar", color = JarvisColors.Red, fontWeight = FontWeight.SemiBold)
            unverified.forEach { Text("• $it", color = JarvisColors.Red) }
        }
        // Downloads whose hash did not match: never deleted by Rick (D91), only here, by the user, after a second tap.
        var hataliRefresh by remember { mutableStateOf(0) }
        val hatali = remember(version, hataliRefresh) { bridge.models.quarantinedFiles() }
        if (hatali.isNotEmpty()) {
            var asking by remember { mutableStateOf<String?>(null) }
            Text("Hatalı dosyalar", color = JarvisColors.Red, fontWeight = FontWeight.SemiBold)
            Text(
                "SHA-256 özeti tutmadığı için kullanılmayan indirmeler. Rick bunları kendiliğinden silmez; yer açmak isterseniz siz silin.",
                color = JarvisColors.TextDim, fontSize = 12.sp,
            )
            hatali.forEach { (name, bytes) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(name, color = JarvisColors.Red, fontSize = 13.sp)
                        Text(formatBytes(bytes), color = JarvisColors.TextDim, fontSize = 12.sp)
                    }
                    if (asking == name) {
                        TextButton(onClick = { asking = null }) { Text("Vazgeç") }
                        TextButton(onClick = { bridge.models.deleteQuarantined(name); asking = null; hataliRefresh++ }) {
                            Text("Evet, sil", color = JarvisColors.Red)
                        }
                    } else {
                        TextButton(onClick = { asking = name }) { Text("Sil") }
                    }
                }
            }
        }
    }
}

/** A model, a map or a book is gigabytes to download again: asked first, with what it means (D156). */
@Composable
private fun DeleteModelQuestion(group: List<io.github.ahmetdurmus1218.jarvis.core.models.LockedItem>, onNo: () -> Unit, onYes: () -> Unit) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onNo,
        title = { Text("Silinsin mi?") },
        text = { Text("${group.first().title}\n\n${formatBytes(group.sumOf { it.size })} yer açılır. Yeniden kullanmak isterseniz aynı dosyayı tekrar indirmeniz gerekir.") },
        dismissButton = { TextButton(onClick = onNo) { Text("Vazgeç") } },
        confirmButton = { TextButton(onClick = onYes) { Text("Evet, sil", color = JarvisColors.Red) } },
    )
}

@Composable
fun MemoryScreen(
    memory: MemoryStore,
    settings: SettingsStore,
    documents: DocumentIndex,
    bridge: PlatformBridge,
    learning: io.github.ahmetdurmus1218.jarvis.core.learning.Learning? = null,
    /** One section of the Hafıza tab: [MEMORY_FACTS], [MEMORY_LEARNED] or [MEMORY_DOCS]; null: all, titled. */
    section: String? = null,
    /** The night study at once (D112, PC); null where there is none. */
    study: (suspend () -> String)? = null,
) {
    val scope = rememberCoroutineScope()
    var docs by remember { mutableStateOf(documents.list()) }
    var docMsg by remember { mutableStateOf<String?>(null) }
    var importing by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    val undos = io.github.ahmetdurmus1218.jarvis.ui.LocalUndos.current
    // "Geri al" also works after this page was left, when its own scope is gone.
    val undoScope = undos?.scope ?: scope
    var facts by remember { mutableStateOf<List<Fact>>(emptyList()) }
    var enabled by remember { mutableStateOf(true) }
    var refresh by remember { mutableStateOf(0) }
    LaunchedEffect(refresh) {
        facts = memory.list()
        enabled = memory.enabled()
    }
    ScreenColumn("Hafıza".takeIf { section == null }) {
      if (section == null || section == MEMORY_FACTS) {
        Text("Rick'in sizin hakkınızda hatırladıkları. Cihazda şifreli tutulur; istediğinizi silebilir ya da hafızayı kapatabilirsiniz.", color = JarvisColors.TextDim, fontSize = 12.sp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Hafıza açık", modifier = Modifier.weight(1f))
            Switch(checked = enabled, onCheckedChange = { v ->
                scope.launch {
                    memory.setEnabled(v)
                    settings.update { it.copy(memoryEnabled = v) }
                    refresh++
                }
            })
        }
        if (facts.isEmpty()) Text("Kayıt yok.", color = JarvisColors.TextDim)
        facts.forEach { f ->
            Row(
                Modifier.fillMaxWidth().background(JarvisColors.SurfaceHigh, RoundedCornerShape(10.dp)).padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(f.text, modifier = Modifier.weight(1f))
                TextButton(onClick = {
                    scope.launch { memory.remove(f.id); refresh++ }
                    undos?.offer("Hafızadan silindi: ${f.text}") { undoScope.launch { memory.restore(f); refresh++ } }
                }) { Text("Sil") }
            }
        }
        if (facts.isNotEmpty()) {
            OutlinedButton(onClick = { confirmClear = true }) { Text("Tümünü sil") }
            if (confirmClear) androidx.compose.material3.AlertDialog(
                onDismissRequest = { confirmClear = false },
                title = { Text("Hafıza temizlensin mi?") },
                text = { Text("${facts.size} kayıt kalıcı olarak silinecek. Bu işlem geri alınamaz.") },
                dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Vazgeç") } },
                confirmButton = {
                    TextButton(onClick = {
                        confirmClear = false
                        scope.launch { memory.clear(); refresh++ }
                    }) { Text("Tümünü sil", color = JarvisColors.Red) }
                },
            )
        }
      }

      if (section == null || section == MEMORY_LEARNED) {
        learning?.let { LearningSection(it, settings, study) }
            ?: Text("Kendini geliştirme bu cihazda yok.", color = JarvisColors.TextDim)
      }

      if (section == null || section == MEMORY_DOCS) {
        Text("Belgelerim", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 12.dp))
        Text(
            "PDF, Word, Excel, PowerPoint, TXT ve MD dosyalarınızı ekleyin; Rick sorularınızı bunlardan kaynak göstererek cevaplar. Belgeler cihazdan çıkmaz.",
            color = JarvisColors.TextDim, fontSize = 12.sp,
        )
        Button(enabled = !importing, onClick = {
            scope.launch {
                importing = true
                docMsg = when (val r = bridge.pickDocument()) {
                    is DocumentPick.Picked -> runCatching { withContext(Dispatchers.Default) { documents.add(r.name, r.text) } }.fold(
                        onSuccess = { "Eklendi: ${it.title} (${it.chunks} parça)" },
                        onFailure = { it.message ?: "Eklenemedi" },
                    )
                    is DocumentPick.Failed -> r.message
                    DocumentPick.Cancelled -> null
                }
                docs = documents.list()
                importing = false
            }
        }) { Text(if (importing) "Okunuyor…" else "Belge ekle (PDF / TXT / MD)") }
        docMsg?.let { Text(it, color = JarvisColors.Amber, fontSize = 13.sp) }
        if (docs.isEmpty()) Text("Henüz belge yok.", color = JarvisColors.TextDim)
        docs.forEach { d ->
            Row(
                Modifier.fillMaxWidth().background(JarvisColors.SurfaceHigh, RoundedCornerShape(10.dp)).padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(d.title)
                    Text("${d.chunks} parça · ${d.chars} karakter", color = JarvisColors.TextDim, fontSize = 12.sp)
                }
                TextButton(onClick = { scope.launch {
                    withContext(Dispatchers.Default) { documents.remove(d.id) }
                    docs = documents.list()
                } }) { Text("Sil") }
            }
        }
      }
    }
}

const val MEMORY_FACTS = "Hakkımda"
const val MEMORY_LEARNED = "Öğrendikleri"
const val MEMORY_DOCS = "Belgeler"

@Composable
fun NetworkLogScreen(events: List<NetworkEvent>, formatTime: (Long) -> String, titled: Boolean = true) {
    ScreenColumn("Ağ kayıt defteri".takeIf { titled }) {
        Text("Rick'in yaptığı her internet isteği burada listelenir: zaman, alan adı, bayt ve onay.", color = JarvisColors.TextDim, fontSize = 12.sp)
        if (events.isEmpty()) Text("Henüz hiçbir ağ isteği yapılmadı.", color = JarvisColors.Green)
        events.asReversed().forEach { e ->
            Column(Modifier.fillMaxWidth().background(JarvisColors.SurfaceHigh, RoundedCornerShape(10.dp)).padding(10.dp)) {
                Text("${formatTime(e.timeMillis)} · ${e.host}", fontWeight = FontWeight.SemiBold)
                Text("${e.what} · ${formatBytes(e.bytes)}", fontSize = 13.sp)
                Text("Onay: ${e.approval} · Sonuç: ${e.result}", fontSize = 12.sp, color = if (e.result == "tamam") JarvisColors.Green else JarvisColors.Amber)
            }
        }
    }
}

/** Under the 35B's switch (D169): what it costs, before it is switched on. */
private const val CHIP_NOTE = "Telefonun yapay zekâ çipinde çalışır, yalnız siz açınca. Belleğin çoğunu alır: arka plandaki uygulamalar kapanabilir, telefon ısınabilir. " +
    "Resim ve ses için yine Gemma kullanılır; çip cevap veremezse soruyu eski beyin cevaplar."

/** Under the 26B's switch (D176). */
private const val STORAGE_NOTE = "En doğru cevabı verir ama yavaştır: saniyede 4-5 parça yazar, zor soruda birkaç dakika düşünebilir. Zor sorular için açın, günlük sohbette Otomatik'e dönün. " +
    "Telefon ısınır; çok ısınırsa soruyu soğuyana kadar normal beyin cevaplar. Resim ve ses için yine Gemma kullanılır."

@Composable
fun SettingsScreen(
    bridge: PlatformBridge,
    settings: SettingsStore,
    registry: ModelRegistry,
    installer: ModelInstaller,
    speed: io.github.ahmetdurmus1218.jarvis.core.assistant.SpeedLog? = null,
    titled: Boolean = true,
    /** One page of the Ayarlar tab (D87); null: every block, one after another. */
    page: SettingsPage? = null,
    /** The owner's learned voice (D118); null: the "only my voice" switch is not shown. */
    ownerVoices: io.github.ahmetdurmus1218.jarvis.ui.OwnerVoiceStore? = null,
    onBenchmark: (() -> Unit)? = null,
    checkGraph: io.github.ahmetdurmus1218.jarvis.ui.AppGraph? = null,
    checkController: io.github.ahmetdurmus1218.jarvis.ui.JarvisController? = null,
    onRunWizard: () -> Unit,
) {
    val s by settings.state.collectAsState()
    val scope = rememberCoroutineScope()
    var pack by remember { mutableStateOf<SpeechInput.LanguagePack?>(null) }
    var packNote by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { pack = bridge.speechInput?.languagePack() }
    ScreenColumn("Ayarlar".takeIf { titled }) {
        if (page.shows(SettingsPage.BRAIN)) {
            Text("Model", fontWeight = FontWeight.SemiBold)
            if (bridge.platform == io.github.ahmetdurmus1218.jarvis.core.models.Platform.ANDROID) {
                if (bridge.storageBrain) Toggle("Otomatik’te E4B ile devam et, 12B’yi elle seç (E4B ve 26B kurulu, en az 12 GB RAM)", s.dailyPair) { v ->
                    settings.update { it.copy(dailyPair = v) }
                    checkGraph?.brains?.drop()
                }
                if (bridge.storageBrain) Toggle("Zor sorularda kurulu 26B’ye geç (ilk yanıt gecikebilir)", s.autoExpert) { v ->
                    settings.update { it.copy(autoExpert = v) }
                }
                Toggle("Şarjdayken, serinken ve boştayken kendini ayarlamasına izin ver", s.tuneOnCharge) { v ->
                    settings.update { it.copy(tuneOnCharge = v, testedIdleSeconds = 180) }
                }
                Text(
                    "Modelin bellekte bekleme süresini (şimdi ${s.testedIdleSeconds} sn)" +
                        (if (bridge.storageBrain) " ve kurulu 26B'nin çalışma biçimini" else "") + " dener. " +
                        "Cevaplar değişmez. Kapatırsanız her şey normal ayarla çalışır.",
                    color = JarvisColors.TextDim, fontSize = 12.sp,
                )
                if (bridge.storageBrain && checkGraph != null) {
                    var profile by remember { mutableStateOf(io.github.ahmetdurmus1218.jarvis.core.llm.DeviceProfile.decode(checkGraph.files.read(io.github.ahmetdurmus1218.jarvis.core.llm.DeviceProfile.FILE))) }
                    Text("Bu telefonda 26B: " + (profile ?: io.github.ahmetdurmus1218.jarvis.core.llm.DeviceProfile()).describe(), fontSize = 12.sp)
                    if (profile != null) OutlinedButton(onClick = {
                        checkGraph.files.write(io.github.ahmetdurmus1218.jarvis.core.llm.DeviceProfile.FILE, "")
                        profile = null
                    }) { Text("26B ayarını sıfırla") }
                }
                Toggle("Belleğe ve ısınmaya göre beklemeyi ayarla", s.adaptiveIdle) { v ->
                    settings.update { it.copy(adaptiveIdle = v) }
                }
            }
            if (bridge.platform == io.github.ahmetdurmus1218.jarvis.core.models.Platform.DESKTOP) {
                Toggle("Uzmanlı beyinlerde hız ayarlarını bu bilgisayarda denesin", s.pcTrials) { v -> settings.update { it.copy(pcTrials = v) } }
            }
            val llms = registry.forPlatform(bridge.platform).filter { it.kind == "llm" || bridge.runsByHand(it) }
            Text("Hiçbiri seçilmezse \"Otomatik\": ${io.github.ahmetdurmus1218.jarvis.core.AssistantName.SHORT} bu cihazda ölçtüğü normal beyni kullanır, zor soruda bir üst beyne geçer ve 3 dakika boşta kalınca geri iner. Aynı seçim sohbetteki mesaj kutusunun altındaki 🧠 düğmesindedir. Dil modeli kurulu değilse yalnızca hazır komutlar ve kaynaklı Wikipedia / belge cevapları çalışır.", color = JarvisColors.TextDim, fontSize = 12.sp)
            llms.forEach { m ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(m.title)
                        val installed = remember(m.id) { bridge.models.isInstalled(m) }
                        Text(
                            (if (installed) "✓ Kurulu" else "Kurulu değil · Modeller'den indirilir") + " · ${formatBytes(m.size)}",
                            color = if (installed) JarvisColors.Green else JarvisColors.TextDim, fontSize = 12.sp,
                        )
                        if (m.kind == FileBundle.CHIP_BRAIN) Text(CHIP_NOTE, color = JarvisColors.TextDim, fontSize = 12.sp)
                        if (m.kind == FileBundle.STORAGE_BRAIN) Text(STORAGE_NOTE, color = JarvisColors.TextDim, fontSize = 12.sp)
                    }
                    Switch(checked = s.llmId == m.id, onCheckedChange = { on -> settings.update { it.copy(llmId = if (on) m.id else null) } })
                }
            }
            if (bridge.platform == io.github.ahmetdurmus1218.jarvis.core.models.Platform.ANDROID) {
                Toggle("Evde PC'nin beynini kullan (telefon PC'ye bağlıyken soruları PC cevaplar; bağlı değilken telefonun beyni)", s.usePcBrain) { v -> settings.update { it.copy(usePcBrain = v) } }
            }
            Toggle("İç meclis: zor sorularda önce kendi içimde öneri ve eleştiriyle tartışayım (daha iyi cevap; telefonda çok daha uzun sürer)", io.github.ahmetdurmus1218.jarvis.ui.councilDefault(s.council, bridge.platform)) { v -> settings.update { it.copy(council = v) } }
            Toggle("Kütüphanede yoksa kendi bilgimle cevap ver (\"kaynaksız\" diye işaretlenir, yanlış olabilir)", s.generalKnowledge) { v -> settings.update { it.copy(generalKnowledge = v) } }
            if (bridge.pcHands?.phone == false) Toggle("Oyun açılınca ekran kartını oyuna bırak (beyin bellekten çıkar; soru sorunca birkaç saniyede geri gelir)", s.gameMode) { v -> settings.update { it.copy(gameMode = v) } }
            Toggle("Uzun belgeler için geniş bağlam (bir kitabın büyük kısmını aynı anda okur; daha çok bellek kullanır, model yeniden yüklenir)", s.wideContext) { v -> settings.update { it.copy(wideContext = v) } }
        }
        if (page.shows(SettingsPage.VOICE)) {
            Toggle("Sesli yanıt (mikrofonla sorduğunuz sorulara sesli cevap)", s.voiceEnabled) { v -> settings.update { it.copy(voiceEnabled = v) } }
            Toggle("Yazdığım sorulara da sesli cevap ver (kapalıyken yazılı soruya yalnız yazılı cevap gelir)", s.speakTyped) { v -> settings.update { it.copy(speakTyped = v) } }
            Toggle("Sürekli dinleme: “Rick, saat kaç” deyince ya da iki alkışla dinler (mikrofon yalnızca cihazda dinler, kayıt tutulmaz)", s.handsFree) { v -> settings.update { it.copy(handsFree = v) } }
            Toggle("Açılınca hemen dinle (uygulama açılınca ya da Rick ekranda belirince söylemeye başlayabilirsiniz)", s.listenOnOpen) { v -> settings.update { it.copy(listenOnOpen = v) } }
            Toggle("Sohbet modu (cevaptan sonra adını söylemeden yeniden dinler)", s.conversationMode) { v -> settings.update { it.copy(conversationMode = v) } }
            val ear = bridge.voiceEar
            if (ownerVoices != null && ear != null) OnlyMyVoice(s.onlyMyVoice, ear, ownerVoices, installer, registry.forPlatform(bridge.platform).filter { it.group == io.github.ahmetdurmus1218.jarvis.ui.VoiceEar.GROUP }) { v -> settings.update { it.copy(onlyMyVoice = v) } }
            Text("Konuşma hızı: ${(s.speechRate * 100).toInt()}%")
            Slider(value = s.speechRate, onValueChange = { v -> settings.update { it.copy(speechRate = v) } }, valueRange = 0.6f..1.6f)
        }
        if (page.shows(SettingsPage.PRIVACY)) {
            Toggle("Kütüphanede yoksa internette bakmayı teklif et (her aramada onayınız istenir)", s.webOffer) { v -> settings.update { it.copy(webOffer = v) } }
            Toggle("Tam offline mod (tüm indirmeler kapalı)", s.fullOffline) { v -> settings.update { it.copy(fullOffline = v) } }
            bridge.screenAccess?.let { ScreenAccessSettings(it, s.pcControl) { v -> settings.update { it.copy(pcControl = v) } } }
            if (bridge.pcHands?.phone == false) Toggle("Ekran kontrolü: söyleyince açık programlarda basar, yazar, kaydırır (şifreye dokunmaz; gönderme ve kurmada sorar, ödeme ve silmede düğmeyle onay ister; Esc durdurur)", s.pcControl) { v -> settings.update { it.copy(pcControl = v) } }
            Toggle("Sohbetleri kaydet (şifreli, yalnız bu cihazda; ☰ menüsünde listelenir)", s.saveChats) { v -> settings.update { it.copy(saveChats = v) } }
        }
        if (page.shows(SettingsPage.VOICE)) {
            Text("Ses tanıma: ${bridge.speechInput?.engineName ?: "yok"}", color = JarvisColors.TextDim, fontSize = 12.sp)
            when (pack) {
                SpeechInput.LanguagePack.READY -> Text("✓ Türkçe ses paketi telefonda yüklü", color = JarvisColors.Green, fontSize = 12.sp)
                SpeechInput.LanguagePack.DOWNLOADABLE -> {
                    Text("Türkçe ses paketi yüklü değil: mikrofon bu yüzden çalışmıyor.", color = JarvisColors.Amber, fontSize = 12.sp)
                    OutlinedButton(onClick = {
                        scope.launch {
                            packNote = installer.downloadSpeechPack()
                            pack = bridge.speechInput?.languagePack()
                        }
                    }) { Text("Türkçe ses paketini indir") }
                }
                SpeechInput.LanguagePack.UNSUPPORTED ->
                    Text("Telefonun cihaz içi ses tanıması Türkçe'yi desteklemiyor. Modeller ekranından Rick'in kendi ses tanımasını (Whisper) indirin; o zamana kadar yazarak kullanabilirsiniz.", color = JarvisColors.Amber, fontSize = 12.sp)
                else -> {}
            }
            packNote?.let { Text(it, fontSize = 12.sp) }
        }
        if (page.shows(SettingsPage.LOOK)) FloatingSettings(bridge, settings)
        if (page.shows(SettingsPage.VOICE)) {
            VoicePicker(bridge, settings)
            Text("Ses sentezi: ${bridge.speechOutput?.engineName ?: "yok"}", color = JarvisColors.TextDim, fontSize = 12.sp)
            VoiceTest(bridge, s.speechRate)
        }
        if (page.shows(SettingsPage.LOOK)) DisplaySettings(settings)
        if (page.shows(SettingsPage.WAKE)) WakeSettings(bridge, settings)
        if (page.shows(SettingsPage.PRIVACY)) FirewallSettings(bridge)
        if (page.shows(SettingsPage.ABOUT)) {
            speed?.let { SpeedHistory(it) }
            if (checkGraph != null && checkController != null) CheckPanel(checkGraph, checkController)
            onBenchmark?.let { open -> OutlinedButton(onClick = open) { Text("Not tarama ölçümü") } }
            ExitHistory(bridge)
            Button(onClick = onRunWizard) { Text("Kurulum sihirbazını aç") }
            Text("Rick ${bridge.appVersion}", color = JarvisColors.TextDim, fontSize = 12.sp)
        }
    }
}

/** How long the last answers took on this device, to report slowness with real numbers. */
@Composable
private fun SpeedHistory(speed: io.github.ahmetdurmus1218.jarvis.core.assistant.SpeedLog) {
    var lines by remember { mutableStateOf(speed.recent().map { it.line() }) }
    @Suppress("DEPRECATION")
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    Text("Rick ne kadar hızlı?", fontWeight = FontWeight.SemiBold)
    Text(
        "Süreler, transkript hazır olduğunda veya yazı gönderildiğinde başlar. Modelin ilk çıktısı, ilk doğrulanmış yanıt ve ses başlangıcı ayrı gösterilir. " +
            "Rapor süreleri, modeli ve tamamlanma durumunu içerir; sohbet metni ve kişi bilgisi yoktur.",
        color = JarvisColors.TextDim, fontSize = 12.sp,
    )
    if (lines.isEmpty()) Text("Henüz ölçüm yok: Rick'e bir soru sorun.", fontSize = 12.sp)
    lines.take(5).forEach { Text(it, fontSize = 11.sp, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace) }
    OutlinedButton(onClick = { lines = speed.recent().map { it.line() } }) { Text("Yenile") }
    OutlinedButton(
        onClick = { clipboard.setText(androidx.compose.ui.text.AnnotatedString(speed.report())) },
        enabled = lines.isNotEmpty(),
    ) { Text("Hız raporunu kopyala") }
}

/** Why Rick closed the last few times, from the phone's own record (nothing leaves the device). */
@Composable
private fun ExitHistory(bridge: PlatformBridge) {
    var lines by remember { mutableStateOf(bridge.lastExits()) }
    if (lines.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    Text("Rick neden kapandı?", fontWeight = FontWeight.SemiBold)
    Text(
        "Telefonun kendi kaydı: Rick kendiliğinden kapandıysa sebebi burada görünür. Sorun bildirirken bu satırları paylaşabilirsiniz.",
        color = JarvisColors.TextDim, fontSize = 12.sp,
    )
    (if (open) lines else lines.take(3)).forEach { Text(it, fontSize = 11.sp, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (lines.size > 3) OutlinedButton(onClick = { open = !open }) { Text(if (open) "Daha az" else "Tümünü göster") }
        OutlinedButton(onClick = { bridge.clearExits(); lines = bridge.lastExits() }) { Text("Hata kaydını sil") }
    }
}

@Composable
private fun Toggle(label: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = value, onCheckedChange = onChange)
    }
}

/** Result line of "Klasörde bul" (-1: cancelled). */
fun foundText(n: Int): String? = when {
    n < 0 -> null
    n == 0 -> "Eşleşen model dosyası bulunamadı (dosya adı, boyutu ve SHA-256 özeti kilit dosyasıyla aynı olmalı)."
    else -> "$n dosya bu cihazda bulundu ve doğrulandı; indirilmeyecek."
}

/**
 * "Ekranda Rick": the living face floating over every app. Tap it to talk, hold to open Rick;
 * asleep, two claps wake it. It cannot act inside other apps (no messages, no banking).
 */
@Composable
private fun FloatingSettings(bridge: PlatformBridge, settings: SettingsStore) {
    val floating = bridge.floating ?: return
    val s by settings.state.collectAsState()
    val running by floating.running.collectAsState()
    val scope = rememberCoroutineScope()
    var note by remember { mutableStateOf<String?>(null) }
    var allowed by remember { mutableStateOf(floating.allowed()) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(1_500); allowed = floating.allowed() } }
    Text("Ekranda Rick", fontWeight = FontWeight.SemiBold)
    Text(
        "Rick'in canlı simgesi her uygulamanın üstünde durur: dokunun konuşun, basılı tutun Rick açılsın, sürükleyip taşıyın. " +
            "Bir süre konuşmazsanız uyur; iki alkışla uyanır, günaydın der, haberleri sorar. Başka uygulamaların içinde işlem yapmaz (mesaj göndermez, bankaya girmez).",
        color = JarvisColors.TextDim, fontSize = 12.sp,
    )
    if (!allowed) {
        OutlinedButton(onClick = { floating.askPermission() }) { Text("İzin ver: diğer uygulamaların üzerinde göster") }
    }
    Toggle(if (running) "Ekranda Rick açık" else "Ekranda Rick'i göster", s.bubble && running) { on ->
        settings.update { it.copy(bubble = on) }
        scope.launch {
            note = if (on) floating.start(s.bubbleHands) else { floating.stop(); null }
            if (note != null) settings.update { it.copy(bubble = false) }
        }
    }
    Toggle("İki alkış: Rick dinlemeye başlar, uyuyorsa uyanır (mikrofon yalnızca telefonda dinler)", s.bubbleClapWake) { v -> settings.update { it.copy(bubbleClapWake = v) } }
    if (bridge.camera != null) {
        Toggle("El hareketleri: başka uygulamadayken de (kamera açık kalır)", s.bubbleHands) { v ->
            settings.update { it.copy(bubbleHands = v) }
            if (running) scope.launch { note = floating.start(v) }
        }
        Text(
            "✋ sola/sağa savur: sonraki/önceki şarkı · ✋ beklet: durdur/devam · 🤏 çevir: ses · 👍 beklet: konuş · ✊ beklet: sus. " +
                "Rick'in penceresinde ☰ → El ile yönet ile sayfaları da elinizle kaydırır, havada tıklarsınız.",
            color = JarvisColors.TextDim, fontSize = 11.sp,
        )
        if (s.bubbleHands) AppControlSettings(floating, s.handApps) { apps -> settings.update { it.copy(handApps = apps) } }
    }
    note?.let { Text(it, color = JarvisColors.Amber, fontSize = 12.sp) }
}

/** "Ekran kontrolü" on the phone (D151): Android's permission, which only the user can give, and the folders Rick may look in. */
@Composable
internal fun ScreenAccessSettings(access: io.github.ahmetdurmus1218.jarvis.ui.ScreenAccess, allowed: Boolean, onAllowed: (Boolean) -> Unit) {
    val scope = rememberCoroutineScope()
    var on by remember { mutableStateOf(access.on()) }
    var folders by remember { mutableStateOf(access.folders()) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(1_500); on = access.on(); folders = access.folders() } }
    Toggle("Ekran kontrolü: söyleyince açık uygulamada basar, yazar, kaydırır, sayfayı özetler (gönderme ve aramada sorar, ödeme ve silmede düğmeyle onay ister; “Dur” durdurur)", allowed, onAllowed)
    if (allowed && !on) {
        Text(
            "Android bu izni yalnız sizin elinizle verir: Erişilebilirlik → (Yüklü uygulamalar) → “Rick ekran kontrolü” → Aç. Rick yalnız siz isteyince bakar; okuduğu telefondan çıkmaz. Banka, ödeme, şifre, e-Devlet ve ayar ekranlarına hiç bakmaz.",
            color = JarvisColors.Amber, fontSize = 11.sp,
        )
        OutlinedButton(onClick = { access.openSettings() }) { Text("Ekran kontrolü iznini aç") }
        Text("“Kısıtlanmış ayar” uyarısı çıkarsa: aşağıdaki düğme → sağ üstteki ⋮ → “Kısıtlanmış ayarlara izin ver”, sonra yukarıdaki düğme.", color = JarvisColors.TextDim, fontSize = 11.sp)
        OutlinedButton(onClick = { access.openAppInfo() }) { Text("Rick'in uygulama sayfası") }
    } else if (allowed) Text("✓ İzin açık. Deneyin: “yorumlara in”, “reklamı geç”, “bu sayfayı özetle”, “Ayarlar düğmesi nerede göster”.", color = JarvisColors.Cyan, fontSize = 12.sp)
    Text("Dosya klasörleri: “kira sözleşmesini aç” deyince yalnız buralara bakar", fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
    folders.forEachIndexed { i, name ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("📁 $name", color = JarvisColors.TextDim, fontSize = 13.sp, modifier = Modifier.weight(1f))
            TextButton(onClick = { access.removeFolder(i); folders = access.folders() }) { Text("Kaldır") }
        }
    }
    OutlinedButton(onClick = { scope.launch { access.addFolder(); folders = access.folders() } }) { Text("Dosya klasörü ekle") }
}

/**
 * "Diğer uygulamalarda el kontrolü": the hands tap, scroll and go back in the apps chosen here while
 * Rick is in the background. Banks, payment, messaging, password and settings apps are never listed.
 */
@Composable
private fun AppControlSettings(floating: io.github.ahmetdurmus1218.jarvis.ui.FloatingRick, chosen: Set<String>, onChange: (Set<String>) -> Unit) {
    var on by remember { mutableStateOf(floating.appControlOn()) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(1_500); on = floating.appControlOn() } }
    val apps = remember { floating.appChoices() }
    Text("DİĞER UYGULAMALARDA EL KONTROLÜ", color = JarvisColors.Cyan, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
    Text(
        "Seçtiğiniz uygulamalarda (ör. YouTube): 🤏 dokundur = dokun · 🤏 çek = kaydır · ✋ yukarı/aşağı savur = sayfa · " +
            "✌️ beklet = geri · ✋✋ = ana ekran. El kontrolü ekrandaki yazıları okumaz; telefon kilitliyken çalışmaz. " +
            "Banka, ödeme, mesajlaşma (WhatsApp dahil), şifre ve ayar uygulamaları listede hiç yer almaz.",
        color = JarvisColors.TextDim, fontSize = 11.sp,
    )
    if (!on) {
        Text(
            "Açmak için: Erişilebilirlik → Rick el kontrolü → Aç. Seçenek gri ise önce Ayarlar → Uygulamalar → Rick → ⋮ → " +
                "\"Kısıtlanmış ayarlara izin ver\".",
            color = JarvisColors.Amber, fontSize = 11.sp,
        )
        OutlinedButton(onClick = { floating.openAppControlSettings() }) { Text("Erişilebilirlik ayarını aç") }
    } else {
        Text("✓ Açık", color = JarvisColors.Cyan, fontSize = 12.sp)
    }
    apps.forEach { (pkg, label) ->
        Toggle(label, pkg in chosen) { v -> onChange(if (v) chosen + pkg else chosen - pkg) }
    }
}

/**
 * "Rick'in sesi": a man's or a woman's voice. Rick's own Piper voice is a man's; the phone's own
 * offline Turkish voices (Google / Samsung) are often more natural and include women's voices.
 * Each one can be heard before it is chosen.
 */
@Composable
private fun VoicePicker(bridge: PlatformBridge, settings: SettingsStore) {
    val tts = bridge.speechOutput ?: return
    val s by settings.state.collectAsState()
    val scope = rememberCoroutineScope()
    var voices by remember { mutableStateOf(tts.voices()) }
    var note by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        // The phone's voice engine starts in the background: look again shortly.
        repeat(3) { kotlinx.coroutines.delay(1_000); voices = tts.voices() }
    }
    Text("Rick'in sesi", fontWeight = FontWeight.SemiBold)
    if (voices.size <= 1) {
        Text(
            if (bridge.platform == io.github.ahmetdurmus1218.jarvis.core.models.Platform.ANDROID) {
                "Şu an yalnızca bir ses var. Kadın sesi ve daha doğal sesler için telefona internetsiz Türkçe ses ekleyin."
            } else {
                "Bilgisayarda şimdilik Rick'in kendi (erkek) sesi var; açık kaynakta internetsiz Türkçe kadın sesi bulunmuyor."
            },
            color = JarvisColors.TextDim, fontSize = 12.sp,
        )
    }
    // What the last ▶ / Seç did: which voice spoke and how much sound came out, or why none (never silent without a word).
    var status by remember { mutableStateOf<String?>(null) }
    suspend fun say(v: VoiceChoice, sentence: String) {
        status = "▶ ${v.label}: hazırlanıyor…"
        val failure = runCatching { tts.speak(sentence, s.speechRate) }.exceptionOrNull()
        status = listOfNotNull(
            failure?.let { "🔇 ${v.label}: hata — ${it.message ?: it::class.simpleName}" } ?: tts.lastReport?.let { "${v.label} → $it" },
            tts.takeNotice(),
            tts.silentReason?.let { "🔇 $it" },
        ).joinToString("\n").ifBlank { "${v.label}: söylendi. Duymadıysanız medya sesini açın." }
    }
    fun pick(v: VoiceChoice) {
        settings.update { it.copy(voiceId = v.id) }
        tts.choose(v.id)
        scope.launch { say(v, "Merhaba, artık bu sesle konuşacağım.") }
    }
    Row {
        listOf(VoiceGender.KADIN, VoiceGender.ERKEK).forEach { g ->
            OutlinedButton(onClick = {
                val v = voices.firstOrNull { it.gender == g && it.id == s.voiceId } ?: voices.firstOrNull { it.gender == g }
                if (v != null) { note = null; pick(v) } else {
                    note = "Hangisinin ${g.label.lowercase()} sesi olduğunu telefon söylemiyor: aşağıdaki sesleri ▶ ile dinleyip beğendiğinizi seçin." +
                        if (voices.size <= 1) " Liste boşsa önce \"Telefona ses ekle\"." else ""
                }
            }, modifier = Modifier.padding(end = 8.dp)) { Text("${g.label} sesi") }
        }
    }
    voices.forEach { v ->
        val selected = (s.voiceId ?: voices.firstOrNull()?.id) == v.id
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text((if (selected) "● " else "○ ") + v.label + (v.gender?.let { " · ${it.label}" } ?: ""), fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
                if (v.note.isNotBlank()) Text(v.note, color = JarvisColors.TextDim, fontSize = 11.sp)
            }
            OutlinedButton(onClick = {
                val before = s.voiceId
                tts.choose(v.id)
                scope.launch {
                    say(v, "Merhaba, ben Rick. Sesim böyle.")
                    if (settings.state.value.voiceId != v.id) tts.choose(before)
                }
            }, modifier = Modifier.padding(end = 6.dp)) { Text("▶") }
            if (!selected) OutlinedButton(onClick = { pick(v) }) { Text("Seç") }
        }
    }
    if (bridge.platform == io.github.ahmetdurmus1218.jarvis.core.models.Platform.ANDROID) {
        OutlinedButton(onClick = {
            note = if (tts.openVoiceSettings()) {
                "Açılan ekranda: Tercih edilen motor → (Google) ayarlar → Ses verilerini yükle → Türkçe. İndirince buraya dönün; yeni sesler listede çıkar."
            } else {
                "Telefonun ses ayarları açılamadı: Ayarlar → Erişilebilirlik → Metin okuma çıkışı'ndan Türkçe ses ekleyebilirsiniz."
            }
            scope.launch { repeat(30) { kotlinx.coroutines.delay(2_000); voices = tts.voices() } }
        }) { Text("Telefona ses ekle") }
    }
    status?.let { Text(it, color = if (it.startsWith("🔇")) JarvisColors.Amber else JarvisColors.TextDim, fontSize = 12.sp) }
    note?.let { Text(it, color = JarvisColors.Amber, fontSize = 12.sp) }
}

/** "🔊 Sesi dene": speaks the test sentence and says plainly why nothing was heard, if so. */
@Composable
private fun VoiceTest(bridge: PlatformBridge, rate: Float) {
    val scope = rememberCoroutineScope()
    var note by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val tts = bridge.speechOutput
    OutlinedButton(enabled = tts != null && !busy, onClick = {
        scope.launch {
            busy = true
            note = "Konuşuyor…"
            val failure = runCatching { tts?.speak(TEST_SENTENCE, rate) }.exceptionOrNull()
            note = listOfNotNull(
                failure?.let { "🔇 Hata: ${it.message ?: it::class.simpleName}" } ?: tts?.lastReport,
                tts?.silentReason?.let { "🔇 $it" } ?: "Duymadıysanız telefonun medya sesini açın (yan ses tuşu, müzik sesi).",
            ).joinToString("\n")
            busy = false
        }
    }) { Text("🔊 Sesi dene") }
    note?.let { Text(it, color = JarvisColors.Amber, fontSize = 12.sp) }
}

/**
 * "Only my voice" (D118): the switch, how far Rick has learned the voice, the model download when it is
 * missing, and forgetting the print.
 */
@Composable
private fun OnlyMyVoice(
    on: Boolean,
    ear: io.github.ahmetdurmus1218.jarvis.ui.VoiceEar,
    store: io.github.ahmetdurmus1218.jarvis.ui.OwnerVoiceStore,
    installer: ModelInstaller,
    items: List<io.github.ahmetdurmus1218.jarvis.core.models.LockedItem>,
    onChange: (Boolean) -> Unit,
) {
    val voice by store.state.collectAsState()
    var installed by remember { mutableStateOf(ear.knowsVoices()) }
    var note by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    Toggle("Yalnız benim sesime cevap ver (sürekli dinlemede televizyon ya da başkası \u201cRick\u201d dese de cevap vermez)", on, onChange)
    if (!on) return
    val learned = voice?.samples ?: 0
    when {
        !installed -> {
            Text(
                "Bunun için Rick'in ek kulağı gerekiyor: ses tanıma ve gürültü temizleme (yaklaşık 30 MB, onaylı indirme; sonra internetsiz çalışır).",
                color = JarvisColors.Amber, fontSize = 12.sp,
            )
            OutlinedButton(onClick = {
                scope.launch {
                    val ok = installer.install(items, "Rick'in ek kulağı: ses tanıma ve gürültü temizleme. Sesleriniz cihazdan çıkmaz.")
                    installed = ear.knowsVoices()
                    note = if (ok && installed) null else "İndirme tamamlanmadı."
                }
            }) { Text("Ek kulağı indir (30 MB)") }
        }
        learned < io.github.ahmetdurmus1218.jarvis.core.stt.VoicePrint.LEARN -> Text(
            "Sesinizi öğreniyorum: mikrofon düğmesiyle ${io.github.ahmetdurmus1218.jarvis.core.stt.VoicePrint.LEARN - learned} istek daha söyleyin " +
                "($learned/${io.github.ahmetdurmus1218.jarvis.core.stt.VoicePrint.LEARN}). Öğrenene kadar herkese cevap veririm.",
            color = JarvisColors.Amber, fontSize = 12.sp,
        )
        else -> Text("✓ Sesinizi tanıyorum. Ses iziniz şifreli, yalnız bu cihazda.", color = JarvisColors.Green, fontSize = 12.sp)
    }
    if (learned > 0) OutlinedButton(onClick = { store.forget() }) { Text("Ses izimi sil") }
    note?.let { Text(it, fontSize = 12.sp) }
}

@Composable
private fun CheckPanel(g: io.github.ahmetdurmus1218.jarvis.ui.AppGraph, c: io.github.ahmetdurmus1218.jarvis.ui.JarvisController) {
    val scope = rememberCoroutineScope()
    var job by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var status by remember { mutableStateOf("") }
    var last by remember { mutableStateOf(g.files.read("model-check.txt").orEmpty()) }
    var previous by remember { mutableStateOf(g.files.read("model-check-prev.txt").orEmpty()) }
    var older by remember { mutableStateOf(false) }
    val load = g.bridge.deviceLoad()
    Text("Performans ve doğruluk", fontWeight = FontWeight.Bold)
    val recent = g.assistant.speed.summary()
    if (recent.isNotEmpty()) Text("Son sohbet cevapları (orta değer)\n$recent", fontSize = 12.sp)
    Text("Kurulu her model sırayla ${ModelCheck.quiz.size} kısa soruyu yanıtlar (hesap, Türkçe, mantık, komut). Isınırsa durur. Sohbet metni okunmaz ve kaydedilmez.", fontSize = 12.sp)
    Text("Uygulama ${g.bridge.memoryUsedMb() ?: "—"} MB · Boş RAM ${load.freeMb ?: "—"} MB · Isı düzeyi ${load.heat ?: "—"} · Pil ${g.bridge.batteryPercent() ?: "—"}% · ${load.batteryC ?: "—"} °C", fontSize = 12.sp)
    if (g.bridge.platform == io.github.ahmetdurmus1218.jarvis.core.models.Platform.ANDROID) {
        var full by remember { mutableStateOf(g.files.read(FullCheck.FILE).orEmpty()) }
        Text("Tam test · Kurulu modeller, uzun Türkçe, kod, hafıza, geçişler, 26B ayarları ve 10 dk dayanıklılık. Toplam süre 30 dakikayı aşabilir. Bu ekranda kalın. Isınırsa durur. Sadece test yanıtları ve teknik ölçümler İndirilenler/Rick’e yazılır.", fontSize = 12.sp)
        suspend fun exportFull(): String {
            val dest = g.bridge.saveExport(FullCheck.EXPORT, "text/plain", full.encodeToByteArray())
            return dest?.let { "Kaydedildi · $it" } ?: "Dışa aktarılamadı. Tekrar kaydedin."
        }
        if (job == null) {
            Button(onClick = {
                job = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
                    if (!g.measurement.tryLock()) { status = "Başka bir ölçüm sürüyor."; job = null; return@launch }
                    try {
                        val end = FullCheck(g, c) { status = it }.run()
                        full = g.files.read(FullCheck.FILE).orEmpty()
                        status = if (full.isNotEmpty() && "SON durum=$end " in full) "$end · ${exportFull()}" else end
                    } catch (ex: kotlinx.coroutines.CancellationException) {
                        status = "Durduruldu. Kısmi raporu kaydedebilirsiniz."
                        throw ex
                    } catch (_: Exception) { status = "Tam test kesildi. Son kaydı kontrol edin." }
                    finally {
                        g.measurement.unlock()
                        job = null
                        full = g.files.read(FullCheck.FILE).orEmpty()
                    }
                }
                job?.start()
            }) { Text("Tam testi başlat ve raporu kaydet") }
            if (full.isNotBlank()) {
                Text(full.trimEnd().substringAfterLast('\n'), fontSize = 12.sp)
                OutlinedButton(onClick = { scope.launch { status = exportFull() } }) { Text("Son tam veya kısmi raporu kaydet") }
            }
        }
    }
    if (job == null) Button(onClick = {
        job = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            if (!g.measurement.tryLock()) { status = "Başka bir ölçüm sürüyor."; job = null; return@launch }
            try {
                val report = ModelCheck.run(g, c) { status = it }
                if (report.startsWith("Rick ·")) {
                    previous = last
                    last = report
                    if (previous.isNotEmpty()) g.files.write("model-check-prev.txt", previous)
                    g.files.write("model-check.txt", last)
                    older = false
                    status = "Sınama sona erdi."
                } else status = report
            } catch (e: kotlinx.coroutines.CancellationException) {
                status = "Durduruldu."
                throw e
            } catch (_: Exception) { status = "Ölçüm kaydedilemedi." }
            finally { g.measurement.unlock(); job = null }
        }
        job?.start()
    }) { Text("Ölçümü başlat") }
    else OutlinedButton(onClick = { job?.cancel() }) { Text("Durdur") }
    if (status.isNotEmpty()) Text(status)
    if (previous.isNotBlank()) TextButton(onClick = { older = !older }) { Text(if (older) "Son ölçüm" else "Önceki ölçüm") }
    if (last.isNotBlank()) Text(if (older) previous else last, fontSize = 12.sp)
    OutlinedButton(onClick = {
        scope.launch {
            val report = listOf(
                "Rick ${g.bridge.appVersion} · performans raporu (sohbet içeriği yoktur)",
                "Son sohbet cevapları (orta değer)\n" + g.assistant.speed.summary().ifEmpty { "ölçüm yok" },
                g.assistant.speed.recent().joinToString("\n") { it.copy(fallback = null).line() },
                "Son sınav\n" + last.ifEmpty { "yapılmadı" },
                "Önceki sınav\n" + previous.ifEmpty { "yok" },
            ).joinToString("\n\n")
            status = runCatching { g.bridge.saveExport("Rick-olcum.txt", "text/plain", report.encodeToByteArray()) }.getOrNull()
                ?.let { "Kaydedildi · $it" } ?: "Kaydedilemedi."
        }
    }) { Text("Ölçümleri dosyaya kaydet") }
}
