package io.github.ahmetdurmus1218.jarvis.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.ahmetdurmus1218.jarvis.core.assistant.AssistantEvent
import io.github.ahmetdurmus1218.jarvis.core.link.LinkCommand
import io.github.ahmetdurmus1218.jarvis.core.link.PcLink
import io.github.ahmetdurmus1218.jarvis.core.link.PhoneLink
import io.github.ahmetdurmus1218.jarvis.core.link.SoundModem
import io.github.ahmetdurmus1218.jarvis.core.link.SoundReceiver
import io.github.ahmetdurmus1218.jarvis.core.models.Platform
import io.github.ahmetdurmus1218.jarvis.ui.AppGraph
import io.github.ahmetdurmus1218.jarvis.ui.JarvisController
import io.github.ahmetdurmus1218.jarvis.ui.MicUse
import io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisColors
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Phone ↔ PC without a network (D58): the PC's or the phone's side, by platform. */
@Composable
fun LinkPanel(graph: AppGraph, controller: JarvisController, request: LinkCommand?, onClose: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.7f)).clickable(onClick = onClose), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(12.dp)
                .background(JarvisColors.Surface, RoundedCornerShape(18.dp))
                .border(1.dp, JarvisColors.GlassBorder, RoundedCornerShape(18.dp))
                .clickable(enabled = false) {}
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val phone = graph.bridge.platform == Platform.ANDROID
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (phone) "💻 PC BAĞLANTISI" else "📱 TELEFON BAĞLANTISI", color = JarvisColors.Cyan, fontFamily = FontFamily.Monospace, letterSpacing = 3.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = onClose) { Text("KAPAT", color = JarvisColors.TextDim, fontSize = 11.sp) }
            }
            if (phone) PhoneSide(graph, controller, request) else PcSide(graph)
            Text(
                "İnternet yok, kablo yok: PC karekod gösterir, telefon kamerasıyla okur; telefon kısa bip sesleriyle konuşur, PC mikrofonla " +
                    "dinler. Her mesaj eşleşirken paylaşılan anahtarla şifrelenir; başka bir cihaz okuyamaz. \"Bağlantıyı kes\" anahtarı siler.",
                color = JarvisColors.TextDim, fontSize = 11.sp,
            )
        }
    }
}

// ---- PC ----------------------------------------------------------------------------------------

@Composable
private fun PcSide(graph: AppGraph) {
    val pc = graph.pcLink
    val scope = rememberCoroutineScope()
    var screen by remember { mutableStateOf(pc.screen) }
    var paired by remember { mutableStateOf(pc.paired) }
    var micOk by remember { mutableStateOf<Boolean?>(null) }
    var heardTones by remember { mutableStateOf(false) }
    val lock = remember { Mutex() }
    var answering by remember { mutableStateOf<Job?>(null) }

    // The microphone is this panel's while it is open (hands-free standby steps aside).
    DisposableEffect(Unit) {
        MicUse.take()
        onDispose {
            graph.bridge.micStream?.stop()
            MicUse.release()
            answering?.cancel()
        }
    }
    LaunchedEffect(Unit) {
        val mic = graph.bridge.micStream ?: run { micOk = false; return@LaunchedEffect }
        val rx = SoundReceiver(16_000)
        micOk = mic.start { samples, n ->
            val frames = rx.feed(samples.copyOf(n))
            if (frames.isNotEmpty()) scope.launch {
                heardTones = true
                for (f in frames) {
                    val ev = lock.withLock { pc.onFrame(f) }
                    screen = pc.screen
                    paired = pc.paired
                    if (ev is PcLink.Event.Ask) {
                        answering?.cancel()
                        answering = scope.launch {
                            var text = ""
                            var detail: String? = null
                            runCatching {
                                graph.assistant.ask(ev.question).collect { a ->
                                    if (a is AssistantEvent.Completed) {
                                        text = a.reply.scenes.joinToString(" ") { it.sahne.ses }
                                        detail = a.reply.detay
                                    }
                                    if (a is AssistantEvent.Quick) text = a.scene.sahne.ses
                                }
                            }
                            lock.withLock { pc.answer(ev.id, text.ifBlank { "Bunu cevaplayamadım." }, detail) }
                            screen = pc.screen
                        }
                    }
                }
            }
        }
    }

    when {
        micOk == false -> Text("PC'nin mikrofonu açılamadı. Telefon PC'ye sesle konuşur; bir mikrofon gerekli (Windows Ayarlar → Gizlilik → Mikrofon).", color = JarvisColors.Amber, fontSize = 13.sp)
        !paired && screen.qr.isEmpty() -> {
            Text("Telefonu bağlamak için aşağıdaki düğmeye basın; ekrana gelen karekodu telefondaki Rick ile okutun (☰ → 💻 PC bağlantısı).", color = JarvisColors.Text, fontSize = 13.sp)
            OutlinedButton(onClick = { pc.startPairing(graph.bridge.deviceName); screen = pc.screen }) { Text("Telefonu bağla") }
        }
        else -> {
            if (paired) Text("✓ Bağlı: ${graph.linkState.state.peerName.ifBlank { "telefon" }}. Bu ekran açıkken dinliyorum.", color = JarvisColors.Green, fontSize = 13.sp)
            QrCycle(graph, screen.qr)
            if (screen.status.isNotBlank()) Text(screen.status, color = JarvisColors.Text, fontSize = 13.sp)
            if (!heardTones) Text("Telefonu PC'nin mikrofonuna yakın tutun (bir karış yeter) ve telefonun sesini açın.", color = JarvisColors.TextDim, fontSize = 12.sp)
        }
    }
    if (paired || graph.linkState.key() != null) {
        OutlinedButton(onClick = { pc.forget(); screen = pc.screen; paired = false }) { Text("Bağlantıyı kes") }
    }
}

/** Shows the codes one after another (a long answer takes several); the phone collects them in any order. */
@Composable
private fun QrCycle(graph: AppGraph, codes: List<String>) {
    if (codes.isEmpty()) return
    var i by remember(codes) { mutableIntStateOf(0) }
    LaunchedEffect(codes) {
        while (codes.size > 1) { delay(QR_MS); i = (i + 1) % codes.size }
    }
    val matrix = remember(codes, i) { graph.bridge.qrMatrix(codes[i % codes.size]) }
    if (matrix == null) {
        Text("Bu cihaz karekod çizemiyor.", color = JarvisColors.Amber, fontSize = 12.sp)
        return
    }
    Box(Modifier.fillMaxWidth().aspectRatio(1f).background(Color.White, RoundedCornerShape(8.dp)).padding(18.dp)) {
        Canvas(Modifier.fillMaxSize()) {
            val n = matrix.size
            val cell = size.minDimension / n
            for (y in 0 until n) for (x in 0 until n) {
                if (matrix[y][x]) drawRect(Color.Black, Offset(x * cell, y * cell), Size(cell + 0.5f, cell + 0.5f))
            }
        }
    }
    if (codes.size > 1) Text("Karekod ${i % codes.size + 1}/${codes.size}", color = JarvisColors.TextDim, fontSize = 11.sp)
}

private const val QR_MS = 450L

// ---- Phone -------------------------------------------------------------------------------------

@Composable
private fun PhoneSide(graph: AppGraph, controller: JarvisController, request: LinkCommand?) {
    val link = graph.phoneLink
    val scope = rememberCoroutineScope()
    val speaker = graph.bridge.linkSpeaker
    val scanner = graph.bridge.qrScanner
    var paired by remember { mutableStateOf(link.paired) }
    var status by remember { mutableStateOf("") }
    var scanning by remember { mutableStateOf(!link.paired) }
    var question by remember { mutableStateOf((request as? LinkCommand.Ask)?.question.orEmpty()) }
    var busy by remember { mutableStateOf(false) }
    var asked by remember { mutableStateOf("") }
    var askedId by remember { mutableIntStateOf(-1) }
    // What was last played, so missing frames can be played again.
    var lastFrames by remember { mutableStateOf<List<ByteArray>>(emptyList()) }
    var lastMsg by remember { mutableIntStateOf(-1) }
    var repeats by remember { mutableIntStateOf(0) }
    var job by remember { mutableStateOf<Job?>(null) }

    suspend fun playFrames(frames: List<ByteArray>) {
        val sp = speaker ?: return
        for (f in frames) sp.play(SoundModem.encodePcm16(f, sp.rate))
    }

    fun sendOut(out: PhoneLink.Outgoing?, what: String, then: String) {
        out ?: return
        job?.cancel()
        job = scope.launch {
            busy = true
            scanning = false
            lastFrames = out.frames; lastMsg = out.msg; repeats = 0
            val secs = (out.frames.sumOf { SoundModem.durationMs(it.size) } + 999) / 1000
            status = "$what (≈ $secs sn). Telefonu PC'nin mikrofonuna yakın tutun."
            playFrames(out.frames)
            status = then
            scanning = true
            // The PC answers on its screen; give up after a while so the screen never hangs.
            delay(ANSWER_TIMEOUT_MS)
            if (busy) {
                busy = false
                scanning = false
                status = "PC cevap vermedi. PC'de Rick → ☰ → 📱 Telefon bağlantısı ekranı açık mı, mikrofon çalışıyor mu? Tekrar deneyin."
            }
        }
    }

    fun askPc(q: String) {
        val (id, out) = link.ask(q) ?: return
        asked = q
        askedId = id
        sendOut(out, "Soru PC'ye sesle gidiyor", "Şimdi kamerayı PC ekranındaki karekoda tutun.")
    }

    // A request from the chat ("PC'ye sor …", "eşitle") starts by itself once linked.
    LaunchedEffect(request, paired) {
        if (!paired) return@LaunchedEffect
        when (request) {
            is LinkCommand.Ask -> if (request.question.isNotBlank()) askPc(request.question)
            LinkCommand.Sync -> sendOut(link.syncMessage(), "Değişiklikler PC'ye gidiyor", "Şimdi kamerayı PC ekranındaki karekoda tutun.")
            else -> {}
        }
    }

    if (speaker == null || scanner == null) {
        Text("Bu cihazda hoparlör ya da kamera yok; bağlantı kurulamaz.", color = JarvisColors.Amber, fontSize = 13.sp)
        return
    }
    if (!paired) {
        Text(
            "1) PC'de Rick → ☰ → 📱 Telefon bağlantısı → \"Telefonu bağla\".\n2) PC ekranındaki karekodu aşağıdaki kameraya gösterin.",
            color = JarvisColors.Text, fontSize = 13.sp,
        )
    } else {
        Text("✓ Bağlı: ${graph.linkState.state.peerName.ifBlank { "PC" }}", color = JarvisColors.Green, fontSize = 13.sp)
        OutlinedTextField(question, { question = it }, label = { Text("PC'ye sorulacak soru") }, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(enabled = !busy && question.isNotBlank(), onClick = { askPc(question.trim()) }) { Text("PC'ye sor") }
            OutlinedButton(enabled = !busy, onClick = {
                scope.launch { sendOut(link.syncMessage(), "Değişiklikler PC'ye gidiyor", "Şimdi kamerayı PC ekranındaki karekoda tutun.") }
            }) { Text("Eşitle") }
        }
    }
    if (status.isNotBlank()) Text(status, color = JarvisColors.Text, fontSize = 13.sp)
    if (scanning) {
        scanner.Scanner(Modifier.fillMaxWidth().height(300.dp)) { text ->
            scope.launch {
                when (val ev = link.onQr(text, graph.bridge.deviceName)) {
                    is PhoneLink.Event.Paired -> {
                        paired = true
                        scanning = false
                        status = "${ev.pcName} bulundu. Şimdi PC'ye haber veriyorum (ses)…"
                        playFrames(ev.sound)
                        status = "✓ Bağlandı. PC ekranında \"bağlandı\" yazısını görmelisiniz; görmezseniz telefonu mikrofona yaklaştırıp \"Bağlantıyı kes\" ve yeniden deneyin."
                    }
                    is PhoneLink.Event.Missing -> if (ev.msg == lastMsg && repeats < MAX_REPEATS && busy) {
                        repeats++
                        scanning = false
                        status = "PC birkaç parçayı duyamadı; tekrar çalıyorum (${ev.missing.size} parça)."
                        playFrames(ev.missing.mapNotNull { lastFrames.getOrNull(it) })
                        status = "Şimdi kamerayı yine PC ekranındaki karekoda tutun."
                        scanning = true
                    }
                    is PhoneLink.Event.Received -> if (ev.busy) status = "PC soruyu aldı, düşünüyor… Kamerayı ekranda tutun."
                    is PhoneLink.Event.Reading -> status = "PC'nin cevabı okunuyor: ${ev.have}/${ev.of}"
                    is PhoneLink.Event.Answer -> if (busy && ev.id == askedId) {
                        busy = false
                        scanning = false
                        job?.cancel()
                        status = "✓ PC cevapladı (sohbete de eklendi)."
                        controller.addLinkAnswer(asked.ifBlank { question }, ev.text, ev.detail, graph.linkState.state.peerName.ifBlank { "PC" })
                    }
                    is PhoneLink.Event.Synced -> if (busy) {
                        busy = false
                        scanning = false
                        job?.cancel()
                        status = "✓ Eşitlendi: PC'den ${ev.result.facts} bilgi ve ${ev.result.todos} yapılacak geldi."
                    }
                    null -> {}
                }
            }
        }
    }
    if (paired) {
        OutlinedButton(enabled = !busy, onClick = {
            val bye = link.forget()
            paired = false
            scanning = true
            status = "Bağlantı kesildi. PC'ye de haber veriliyor (ses); PC'de de \"Bağlantıyı kes\"e basabilirsiniz."
            scope.launch { bye?.let { playFrames(it.frames) } }
        }) { Text("Bağlantıyı kes") }
    }
}

private const val ANSWER_TIMEOUT_MS = 180_000L
private const val MAX_REPEATS = 3
