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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.ahmetdurmus1218.jarvis.core.assistant.AssistantEvent
import io.github.ahmetdurmus1218.jarvis.core.link.LinkCommand
import io.github.ahmetdurmus1218.jarvis.core.link.LinkEndpoint
import io.github.ahmetdurmus1218.jarvis.core.link.LinkRole
import io.github.ahmetdurmus1218.jarvis.core.link.SoundModem
import io.github.ahmetdurmus1218.jarvis.core.link.SoundReceiver
import io.github.ahmetdurmus1218.jarvis.ui.AppGraph
import io.github.ahmetdurmus1218.jarvis.ui.JarvisController
import io.github.ahmetdurmus1218.jarvis.ui.MicUse
import io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisColors
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.concurrent.Volatile
import kotlin.time.TimeSource

/**
 * Phone ↔ PC without a network (D58): both sides speak through the loudspeaker and listen with the
 * microphone while this panel is open. The same screen on both, with what only one side does.
 */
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
            val phone = graph.link.role == LinkRole.PHONE
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (phone) "💻 PC BAĞLANTISI" else "📱 TELEFON BAĞLANTISI", color = JarvisColors.Cyan, fontFamily = FontFamily.Monospace, letterSpacing = 3.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = onClose) { Text("KAPAT", color = JarvisColors.TextDim, fontSize = 11.sp) }
            }
            LinkBody(graph, controller, request)
            val settings by graph.settings.state.collectAsState()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("🔊 Konuşmaları sesli söyle", color = JarvisColors.Text, fontSize = 13.sp, modifier = Modifier.weight(1f))
                Switch(settings.linkVoice, { on -> graph.settings.update { it.copy(linkVoice = on) } })
            }
            Text(
                "İnternet, Wi-Fi ya da kablo yok: bilgiyi kısa bip sesleri taşır (hoparlör → mikrofon); ne konuştuklarını Rick sesli de söyler. Her mesaj eşleşmede " +
                    "iki cihazın birlikte hesapladığı anahtarla şifrelenir; anahtar hiç çalınmaz, başka bir cihaz okuyamaz. " +
                    "\"Bağlantıyı kes\" anahtarı siler.",
                color = JarvisColors.TextDim, fontSize = 11.sp,
            )
        }
    }
}

/** Set while this device plays, so its microphone does not decode its own tones. */
private class Mute {
    @Volatile var on = false
}

@Composable
private fun LinkBody(graph: AppGraph, controller: JarvisController, request: LinkCommand?) {
    val link = graph.link
    val phone = link.role == LinkRole.PHONE
    val speaker = graph.bridge.linkSpeaker
    val mic = graph.bridge.micStream
    val scope = rememberCoroutineScope()
    val clock = remember { TimeSource.Monotonic.markNow() }
    val mute = remember { Mute() }
    val talk = remember { Mutex() }
    val handling = remember { Mutex() }

    var paired by remember { mutableStateOf(link.paired) }
    var code by remember { mutableStateOf(if (link.paired) link.checkCode else null) }
    var status by remember { mutableStateOf("") }
    var micOk by remember { mutableStateOf<Boolean?>(null) }
    var pairingNow by remember { mutableStateOf(false) }
    var lastHeard by remember { mutableStateOf(-60_000L) }
    // Phone: the question on its way.
    var question by remember { mutableStateOf((request as? LinkCommand.Ask)?.question.orEmpty()) }
    var busy by remember { mutableStateOf(false) }
    var asked by remember { mutableStateOf("") }
    var askedId by remember { mutableIntStateOf(-1) }
    var waitJob by remember { mutableStateOf<Job?>(null) }
    // PC: the last question and answer, so the PC's screen shows what was said.
    var lastQa by remember { mutableStateOf<Pair<String, String>?>(null) }
    var answering by remember { mutableStateOf<Job?>(null) }

    fun now() = clock.elapsedNow().inWholeMilliseconds
    fun seconds(frames: List<ByteArray>) = (frames.sumOf { SoundModem.durationMs(it.size) + 120 } + 999) / 1000

    suspend fun play(frames: List<ByteArray>) {
        val sp = speaker ?: return
        if (frames.isEmpty()) return
        talk.withLock {
            mute.on = true
            try {
                for (f in frames) sp.play(SoundModem.encodePcm16(f, sp.rate))
            } finally {
                delay(150)
                mute.on = false
            }
        }
    }

    /** Says aloud what is going on between the two (D58), unless the user turned it off. */
    suspend fun speak(text: String) {
        if (graph.settings.state.value.linkVoice) controller.sayAndWait(text)
    }
    val other = if (phone) "PC" else "Telefon"
    fun digits(c: String) = c.toList().joinToString(" ")

    suspend fun voice(ev: LinkEndpoint.Event?) {
        when (ev) {
            // Nothing is said while pairing tones still go back and forth; only once both know.
            LinkEndpoint.Event.Paired -> {
                val c = link.checkCode?.let { " Kod ${digits(it)}." }.orEmpty()
                speak(if (phone) "PC ile bağlandık.$c" else "Telefon bağlandı.$c Artık konuşabiliriz.")
            }
            LinkEndpoint.Event.Unpaired -> speak("$other bağlantıyı kesti.")
            is LinkEndpoint.Event.Ask -> speak("Telefon soruyor: ${ev.question.take(300)}")
            is LinkEndpoint.Event.Synced -> {
                val got = "${ev.result.facts} bilgi ve ${ev.result.todos} yapılacak"
                speak(
                    if (phone) "PC'den $got geldi. Eşitlendik.${if (ev.more) " Daha var, bir kez daha eşitleyelim." else ""}"
                    else "Telefondan $got geldi. Benimkileri gönderiyorum.",
                )
            }
            else -> {}
        }
    }

    fun finishWaiting(line: String) {
        busy = false
        waitJob?.cancel()
        status = line
    }

    fun react(ev: LinkEndpoint.Event?) {
        when (ev) {
            is LinkEndpoint.Event.Code -> {
                code = ev.code
                status = "${ev.peer.ifBlank { if (phone) "PC" else "Telefon" }} ile eşleşiyor…"
            }
            LinkEndpoint.Event.Paired -> {
                paired = true
                pairingNow = false
                code = link.checkCode
                status = "✓ Bağlandı: ${link.peerName.ifBlank { if (phone) "PC" else "telefon" }}."
            }
            LinkEndpoint.Event.Unpaired -> {
                paired = false
                code = null
                finishWaiting("Karşı taraf bağlantıyı kesti.")
            }
            is LinkEndpoint.Event.Ask -> {
                status = "Telefon sordu: \"${ev.question.take(80)}\" · düşünüyorum…"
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
                    val reply = text.ifBlank { "Bunu cevaplayamadım." }
                    lastQa = ev.question to reply
                    val out = handling.withLock { link.answer(ev.id, reply, detail) } ?: return@launch
                    speak("Cevabım hazır, telefona gönderiyorum.")
                    status = "Cevap telefona çalınıyor (≈ ${seconds(out.frames)} sn)…"
                    play(out.frames)
                    status = "✓ Cevap gönderildi. Telefon bir parçayı duyamazsa kendisi tekrar ister."
                }
            }
            is LinkEndpoint.Event.Answer -> if (busy && ev.id == askedId) {
                finishWaiting("✓ PC cevapladı (sohbete de eklendi).")
                controller.addLinkAnswer(asked, ev.text, ev.detail, link.peerName.ifBlank { "PC" })
            }
            is LinkEndpoint.Event.Received -> if (phone && busy && ev.busy) status = "PC soruyu aldı, düşünüyor… Telefonu PC'nin yanında tutun."
            is LinkEndpoint.Event.Synced -> {
                val more = if (ev.more) " Daha var: bir kez daha \"Eşitle\"ye basın." else ""
                val line = "✓ Eşitlendi: ${ev.result.facts} bilgi, ${ev.result.todos} yapılacak geldi.$more"
                if (phone) finishWaiting(line) else status = "$line Değişiklikler telefona çalınıyor…"
            }
            is LinkEndpoint.Event.Progress -> status = "Duyuyorum: ${ev.have}/${ev.of}"
            null -> {}
        }
    }

    // The microphone is this panel's while it is open (hands-free standby steps aside).
    DisposableEffect(Unit) {
        MicUse.take()
        onDispose {
            mic?.stop()
            MicUse.release()
            answering?.cancel()
            waitJob?.cancel()
            link.stopPairing()
        }
    }
    LaunchedEffect(Unit) {
        val m = mic ?: run { micOk = false; return@LaunchedEffect }
        if (!m.permitted && !m.requestPermission()) { micOk = false; return@LaunchedEffect }
        val rx = SoundReceiver(16_000)
        micOk = m.start { samples, n ->
            if (mute.on) return@start
            val frames = rx.feed(samples.copyOf(n))
            if (frames.isNotEmpty()) scope.launch {
                for (f in frames) {
                    lastHeard = now()
                    val r = handling.withLock { link.onFrame(f) }
                    react(r.event)
                    // One at a time, like a conversation: the words first, then the tones that answer.
                    // The other side is quiet meanwhile (it waits for those tones).
                    voice(r.event)
                    play(r.play)
                }
            }
        }
    }
    // A message heard only in part: once the room is quiet, ask for the missing parts.
    LaunchedEffect(Unit) {
        while (true) {
            delay(400)
            if (!mute.on && link.waitingForRest && now() - lastHeard > QUIET_MS) {
                val again = handling.withLock { link.onSilence() }
                if (again.isNotEmpty()) {
                    status = "Birkaç parçayı duyamadım; tekrarını istiyorum."
                    play(again)
                }
            }
        }
    }

    fun waitForReply(intro: String, what: String, frames: List<ByteArray>, then: String) {
        waitJob?.cancel()
        busy = true
        waitJob = scope.launch {
            speak(intro)
            status = "$what (≈ ${seconds(frames)} sn). Telefonu PC'nin yanında tutun."
            play(frames)
            status = then
            delay(ANSWER_TIMEOUT_MS)
            if (busy) finishWaiting("PC cevap vermedi. PC'de Rick → ☰ → 📱 Telefon bağlantısı ekranı açık mı, sesi açık mı? Tekrar deneyin.")
        }
    }

    fun askPc(q: String) {
        val (id, out) = link.ask(q) ?: return
        asked = q
        askedId = id
        waitForReply("PC, sana bir şey soracağım.", "Soru PC'ye çalınıyor", out.frames, "Soru gitti; PC'nin cevabını dinliyorum…")
    }

    fun syncPc() {
        scope.launch {
            val out = handling.withLock { link.syncMessage() } ?: return@launch
            waitForReply("PC, eşitleyelim.", "Değişiklikler PC'ye çalınıyor", out.frames, "Gitti; PC'nin değişikliklerini dinliyorum…")
        }
    }

    // A request from the chat ("PC'ye sor …", "eşitle") starts by itself once linked.
    LaunchedEffect(request, paired) {
        if (!phone || !paired || busy) return@LaunchedEffect
        when (request) {
            is LinkCommand.Ask -> if (request.question.isNotBlank()) askPc(request.question)
            LinkCommand.Sync -> syncPc()
            else -> {}
        }
    }

    // ---- what is shown ----
    if (speaker == null) {
        Text("Bu cihazda hoparlör yok; bağlantı kurulamaz.", color = JarvisColors.Amber, fontSize = 13.sp)
        return
    }
    if (micOk == false) {
        Text(
            if (phone) "Mikrofon izni gerekli: PC cevabını sesle verir. Telefon Ayarları → Uygulamalar → Rick → İzinler → Mikrofon."
            else "PC'nin mikrofonu açılamadı. Telefon PC'ye sesle konuşur; bir mikrofon gerekli (Windows Ayarlar → Gizlilik → Mikrofon).",
            color = JarvisColors.Amber, fontSize = 13.sp,
        )
        return
    }
    code?.let {
        Text("Eşleşme kodu: $it", color = JarvisColors.Cyan, fontSize = 22.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
        if (!paired || pairingNow) Text("Diğer ekranda da aynı kod görünmeli. Farklıysa \"Bağlantıyı kes\"e basın.", color = JarvisColors.TextDim, fontSize = 12.sp)
    }
    if (paired) Text("✓ Bağlı: ${link.peerName.ifBlank { if (phone) "PC" else "telefon" }}. Bu ekran açıkken dinliyorum.", color = JarvisColors.Green, fontSize = 13.sp)

    if (phone) {
        if (!paired) {
            Text(
                "1) PC'de Rick → ☰ → 📱 Telefon bağlantısı → \"Telefonu bağla\".\n2) Telefonu PC'nin hoparlörüne ve mikrofonuna yakın tutun " +
                    "(bir karış), iki cihazın da sesi açık olsun. Eşleşme kendiliğinden olur.",
                color = JarvisColors.Text, fontSize = 13.sp,
            )
            if (status.isBlank()) Text("Dinliyorum…", color = JarvisColors.TextDim, fontSize = 13.sp)
        } else {
            OutlinedTextField(question, { question = it }, label = { Text("PC'ye sorulacak soru") }, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(enabled = !busy && question.isNotBlank(), onClick = { askPc(question.trim()) }) { Text("PC'ye sor") }
                OutlinedButton(enabled = !busy, onClick = { syncPc() }) { Text("Eşitle") }
            }
        }
    } else {
        if (!paired && !pairingNow) {
            Text("Telefonu bağlamak için düğmeye basın, sonra telefonda Rick → ☰ → 💻 PC bağlantısı'nı açın ve telefonu PC'nin yanına koyun.", color = JarvisColors.Text, fontSize = 13.sp)
        }
        OutlinedButton(enabled = !pairingNow, onClick = {
            link.startPairing()
            pairingNow = true
            code = null
            scope.launch {
                status = "Telefonu çağırıyorum (bip sesi)…"
                speak("Telefonu arıyorum.")
                var tries = 0
                while (link.pairing && tries < PAIR_TRIES) {
                    // Never over the phone: wait while it is answering.
                    if (now() - lastHeard > 5_000) {
                        play(link.pairingOffer())
                        tries++
                    }
                    delay(PAIR_PAUSE_MS)
                }
                if (link.pairing) {
                    link.stopPairing()
                    pairingNow = false
                    status = "Telefon cevap vermedi. Telefonda 💻 PC bağlantısı ekranı açık mı, iki cihazın sesi açık mı? Tekrar deneyin."
                }
            }
        }) { Text(if (paired) "Başka telefon bağla" else "Telefonu bağla") }
        lastQa?.let { (q, a) ->
            Text("Telefon sordu: $q", color = JarvisColors.TextDim, fontSize = 12.sp)
            Text(a, color = JarvisColors.Text, fontSize = 13.sp)
        }
    }
    if (status.isNotBlank()) Text(status, color = JarvisColors.Text, fontSize = 13.sp)
    if (paired || code != null) {
        OutlinedButton(enabled = !busy, onClick = {
            val bye = link.forget()
            paired = false
            pairingNow = false
            code = null
            status = "Bağlantı kesildi. Karşı tarafa da haber veriliyor (ses); duymazsa orada da \"Bağlantıyı kes\"e basın."
            scope.launch {
                speak("Görüşürüz, bağlantıyı kesiyorum.")
                bye?.let { play(it.frames) }
            }
        }) { Text("Bağlantıyı kes") }
    }
}

private const val ANSWER_TIMEOUT_MS = 180_000L
private const val QUIET_MS = 1_800L
private const val PAIR_TRIES = 12
private const val PAIR_PAUSE_MS = 5_000L
