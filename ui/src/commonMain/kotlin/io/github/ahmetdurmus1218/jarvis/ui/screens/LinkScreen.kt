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
import io.github.ahmetdurmus1218.jarvis.core.link.LinkTalk
import io.github.ahmetdurmus1218.jarvis.core.time.NowProvider
import io.github.ahmetdurmus1218.jarvis.core.kompi.Mood
import io.github.ahmetdurmus1218.jarvis.core.kompi.RickKompi
import io.github.ahmetdurmus1218.jarvis.core.router.Complexity
import io.github.ahmetdurmus1218.jarvis.core.router.ComplexityScorer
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
                Text("📶 Hotspot / Wi-Fi ile bağlan", color = JarvisColors.Text, fontSize = 13.sp, modifier = Modifier.weight(1f))
                Switch(settings.linkLan, { on -> graph.settings.update { it.copy(linkLan = on) }; graph.linkHub.retry() })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("🔊 Konuşmaları sesli söyle", color = JarvisColors.Text, fontSize = 13.sp, modifier = Modifier.weight(1f))
                Switch(settings.linkVoice, { on -> graph.settings.update { it.copy(linkVoice = on) } })
            }
            Text(
                "Eşleşme bir kez kısa bip sesleriyle olur. Sonra iki cihaz aynı hotspot ya da Wi-Fi'deyse mesajlar oradan gider: bip yok, hızlı, " +
                    "bu ekran kapalıyken de çalışır. Bulamazsa bip sesleri taşır. " +
                    (if (phone) "Telefonda yerel ağa yalnız Rick Kapı çıkar, o da yalnız eşleştiğiniz PC'ye; Rick'in kendisinin internet izni yok. " else "") +
                    "Her mesaj eşleşmede iki cihazın birlikte hesapladığı anahtarla şifrelenir; anahtar hiç gönderilmez, başka bir cihaz okuyamaz. " +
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
    val speakerLock = remember { Mutex() }
    // Sound and hotspot frames go into the same endpoint one at a time (D135).
    val hub = graph.linkHub
    val handling = hub.lock
    val lan by hub.state.collectAsState()
    val hubQa by hub.lastQa.collectAsState()

    var paired by remember { mutableStateOf(link.paired) }
    var code by remember { mutableStateOf(if (link.paired) link.checkCode else null) }
    var status by remember { mutableStateOf("") }
    var micOk by remember { mutableStateOf<Boolean?>(null) }
    // Beeps reach the microphone but no message comes through (too far, too quiet, an echoing room):
    // said on the screen, instead of silence (D93).
    var beepsUnclear by remember { mutableStateOf(false) }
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
    // The answer accepted by react(), for voice() to read aloud.
    var heardAnswer by remember { mutableStateOf<LinkEndpoint.Event.Answer?>(null) }
    // Bumped when a mood may have changed, so the faces on the screen follow.
    var moodTick by remember { mutableIntStateOf(0) }

    fun now() = clock.elapsedNow().inWholeMilliseconds
    fun seconds(frames: List<ByteArray>) = (frames.sumOf { SoundModem.durationMs(it.size) + 120 } + 999) / 1000

    /**
     * Plays [frames] as beeps. Quiet first ([gain] below 1: the PC's loudspeakers are loud in a room); a part
     * asked for again, or a call that got no answer, is played louder (D135).
     */
    suspend fun play(frames: List<ByteArray>, gain: Float = if (phone) PHONE_GAIN else PC_GAIN) {
        val sp = speaker ?: return
        if (frames.isEmpty()) return
        speakerLock.withLock {
            mute.on = true
            try {
                for (f in frames) sp.play(SoundModem.encodePcm16(f, sp.rate, gain))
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
    val talk = graph.linkTalk
    fun nowMs() = NowProvider.System.now().epochMillis
    fun me() = graph.kompi.mood
    fun peer() = LinkTalk.moodOf(link.peerMood)
    fun digits(c: String) = c.toList().joinToString(" ")
    suspend fun feel(f: RickKompi.LinkFeel) {
        graph.kompi.feelLink(f, nowMs())
        moodTick++
    }

    /** A word about the other one's mood when it changed, and Rick's own mood moves with it (empathy). */
    suspend fun aboutPeer(): String? {
        val p = peer()
        val line = talk.peerMood(p) ?: return null
        when (p) {
            Mood.UZGUN, Mood.KIRGIN -> feel(RickKompi.LinkFeel.PEER_DOWN)
            Mood.NESELI, Mood.MUTLU -> feel(RickKompi.LinkFeel.PEER_GLAD)
            else -> {}
        }
        return line
    }

    /** What is said aloud when something arrives; the tones that answer it are played after (one at a time). */
    suspend fun voice(ev: LinkEndpoint.Event?) {
        when (ev) {
            // Nothing is said while pairing tones still go back and forth; only once both know.
            LinkEndpoint.Event.Paired -> {
                val (talks, since) = graph.linkState.noteTalk(nowMs())
                feel(if (since != null && since > 86_400_000L) RickKompi.LinkFeel.REUNION else RickKompi.LinkFeel.MET)
                val c = link.checkCode?.let { "Kodumuz ${digits(it)}." }
                speak(listOfNotNull(talk.greet(me(), phone, talks, since), aboutPeer(), talk.levels(graph.learning.level(), link.peerLevel, phone), c).joinToString(" "))
            }
            LinkEndpoint.Event.Unpaired -> {
                feel(RickKompi.LinkFeel.PARTED)
                speak(talk.peerLeft(me(), phone))
            }
            is LinkEndpoint.Event.Ask -> {
                val hard = ComplexityScorer.budget(ev.question).complexity == Complexity.HARD
                speak(listOfNotNull(aboutPeer(), talk.heardQuestion(me(), ev.question, hard)).joinToString(" "))
            }
            is LinkEndpoint.Event.Answer -> if (heardAnswer?.id == ev.id) {
                heardAnswer = null
                if (graph.settings.state.value.linkVoice) {
                    speak(listOfNotNull(aboutPeer(), talk.answerIntro(), ev.text).joinToString(" "))
                    feel(RickKompi.LinkFeel.HELPED)
                    speak(talk.thanks(me()))
                } else {
                    controller.sayAndWait(ev.text)
                }
            }
            is LinkEndpoint.Event.Synced -> {
                if (ev.result.facts >= 5) feel(RickKompi.LinkFeel.HELPED)
                speak(listOfNotNull(aboutPeer(), talk.synced(me(), phone, ev.result.facts, ev.result.todos, ev.more, ev.result.lessons, ev.result.read)).joinToString(" "))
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
                // Paired just now: look for the other one on the hotspot / Wi-Fi at once (D135).
                hub.retry()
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
                    if (hub.up) {
                        // The phone asked with beeps but the hotspot is up now: the whole answer goes there.
                        val wide = handling.withLock { link.answer(ev.id, reply, detail, wide = true) } ?: return@launch
                        if (hub.send(wide.frames)) {
                            status = "✓ Cevap telefona gönderildi (hotspot)."
                            return@launch
                        }
                    }
                    val out = handling.withLock { link.answer(ev.id, reply, detail) } ?: return@launch
                    speak(talk.answerReady(me()))
                    status = "Cevap telefona çalınıyor (≈ ${seconds(out.frames)} sn)…"
                    play(out.frames)
                    status = "✓ Cevap gönderildi. Telefon bir parçayı duyamazsa kendisi tekrar ister."
                }
            }
            is LinkEndpoint.Event.Answer -> if (busy && ev.id == askedId) {
                finishWaiting("✓ PC cevapladı (sohbete de eklendi).")
                heardAnswer = ev
                controller.addLinkAnswer(asked, ev.text, ev.detail, link.peerName.ifBlank { "PC" }, speak = false)
            }
            is LinkEndpoint.Event.Received -> if (phone && busy && ev.busy) status = "PC soruyu aldı, düşünüyor… Telefonu PC'nin yanında tutun."
            is LinkEndpoint.Event.Synced -> {
                val more = if (ev.more) " Daha var: bir kez daha \"Eşitle\"ye basın." else ""
                val line = "✓ Eşitlendi: ${ev.result.facts} bilgi, ${ev.result.todos} yapılacak, ${ev.result.lessons} ders geldi" +
                    (if (ev.result.read > 0) "; ${ev.result.read} konuyu ben de okuyacağım" else "") + ".$more"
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
        var lastDecodedStep = 0L
        micOk = m.startForTones { samples, n ->
            if (mute.on) return@startForTones
            val frames = rx.feed(samples.copyOf(n))
            val stepNow = rx.stepsSoFar
            if (frames.isNotEmpty()) lastDecodedStep = stepNow
            // 5 ms steps: tones in the last 2 s, nothing understood for 10 s.
            val unclear = stepNow - rx.tonesHeardAtStep < 400 && stepNow - lastDecodedStep > 2_000
            if (unclear != beepsUnclear) beepsUnclear = unclear
            if (frames.isNotEmpty()) scope.launch {
                for (f in frames) {
                    lastHeard = now()
                    val r = handling.withLock { link.onFrame(f) }
                    react(r.event)
                    // One at a time, like a conversation: the words first, then the tones that answer.
                    // The other side is quiet meanwhile (it waits for those tones).
                    voice(r.event)
                    // Parts the other side missed go again, louder.
                    play(r.play, if (r.event is LinkEndpoint.Event.Progress) 1f else if (phone) PHONE_GAIN else PC_GAIN)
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
                    play(again, 1f)
                }
            }
        }
    }

    // What comes over the hotspot (D135): the hub already did the work (the PC's answer, the chat); here only
    // the screen follows, and a few words are said.
    LaunchedEffect(Unit) {
        hub.events.collect { ev ->
            when (ev) {
                is LinkEndpoint.Event.Answer -> if (busy) {
                    // Asked with beeps, answered over the hotspot: the hub did not add this one to the chat.
                    if (ev.id == askedId) controller.addLinkAnswer(asked, ev.text, ev.detail, link.peerName.ifBlank { "PC" }, speak = true)
                    finishWaiting("✓ PC cevapladı (hotspot; sohbete de eklendi).")
                }
                is LinkEndpoint.Event.Ask -> {
                    status = "Telefon sordu (hotspot): \"${ev.question.take(80)}\" · düşünüyorum…"
                    val hard = ComplexityScorer.budget(ev.question).complexity == Complexity.HARD
                    speak(talk.heardQuestion(me(), ev.question, hard))
                }
                is LinkEndpoint.Event.Synced -> {
                    val more = if (ev.more) " Daha var: bir kez daha \"Eşitle\"ye basın." else ""
                    val line = "✓ Eşitlendi (hotspot): ${ev.result.facts} bilgi, ${ev.result.todos} yapılacak, ${ev.result.lessons} ders geldi.$more"
                    if (phone) finishWaiting(line) else status = line
                    if (ev.result.facts + ev.result.todos + ev.result.lessons > 0) voice(ev)
                }
                is LinkEndpoint.Event.Received -> if (phone && busy && ev.busy) status = "PC soruyu aldı, düşünüyor…"
                LinkEndpoint.Event.Paired, LinkEndpoint.Event.Unpaired -> { react(ev); voice(ev) }
                else -> {}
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
            if (busy) {
                finishWaiting("PC cevap vermedi. PC'de Rick → ＋ → 📱 Bağlantı ekranı açık mı, sesi açık mı? Tekrar deneyin.")
                feel(RickKompi.LinkFeel.IGNORED)
                speak(talk.noAnswer(me()))
            }
        }
    }

    fun askPc(q: String) {
        if (hub.up) {
            busy = true
            waitJob?.cancel()
            waitJob = scope.launch {
                if (!hub.ask(q)) { busy = false; return@launch }
                status = "Soru PC'ye gitti (hotspot). Cevap gelince sohbete de eklenir."
                delay(ANSWER_TIMEOUT_MS)
                if (busy) finishWaiting("PC cevap vermedi. PC'de Rick açık mı? Tekrar deneyin.")
            }
            return
        }
        val (id, out) = link.ask(q) ?: return
        asked = q
        askedId = id
        waitForReply(talk.asking(me()), "Soru PC'ye çalınıyor", out.frames, "Soru gitti; PC'nin cevabını dinliyorum…")
    }

    fun syncPc() {
        scope.launch {
            if (hub.up) {
                busy = true
                status = "Eşitleniyor (hotspot)…"
                if (hub.sync()) {
                    waitJob?.cancel()
                    waitJob = scope.launch { delay(60_000); if (busy) finishWaiting("PC eşitlemeye cevap vermedi. Tekrar deneyin.") }
                    return@launch
                }
                busy = false
            }
            val out = handling.withLock { link.syncMessage() } ?: return@launch
            waitForReply(talk.syncStart(me()), "Değişiklikler PC'ye çalınıyor", out.frames, "Gitti; PC'nin değişikliklerini dinliyorum…")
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
    // Without a speaker or microphone the beeps cannot work, but an already paired link still runs over the
    // hotspot (D135): its state stays visible.
    val lanOnly: @Composable () -> Unit = {
        if (paired) {
            Text("✓ Bağlı: ${link.peerName.ifBlank { if (phone) "PC" else "telefon" }}.", color = JarvisColors.Green, fontSize = 13.sp)
            LanStatus(lan, phone, onRetry = { hub.retry() }, onPermission = { hub.askPermission() }, onFirewall = { scope.launch { hub.openFirewall() } })
        }
    }
    if (speaker == null) {
        Text(
            if (paired) "Bu cihazda hoparlör yok; bip sesi çalınamaz. Hotspot / Wi-Fi ile bağlantı yine çalışır."
            else "Bu cihazda hoparlör yok; eşleşme bip sesiyle yapıldığı için bağlantı kurulamaz.",
            color = JarvisColors.Amber, fontSize = 13.sp,
        )
        lanOnly()
        return
    }
    if (micOk == false) {
        lanOnly()
        Text(
            (if (paired) "Bip sesleri için " else "") + (
                if (phone) "Mikrofon izni gerekli: PC cevabını sesle verir. Telefon Ayarları → Uygulamalar → Rick → İzinler → Mikrofon."
                else "PC'nin mikrofonu açılamadı. Telefon PC'ye sesle konuşur; bir mikrofon gerekli (Windows Ayarlar → Gizlilik → Mikrofon)."
                ).let { if (paired) it.replaceFirstChar { c -> c.lowercaseChar() } + " Hotspot / Wi-Fi ile bağlantı yine çalışır." else it },
            color = JarvisColors.Amber, fontSize = 13.sp,
        )
        return
    }
    code?.let {
        Text("Eşleşme kodu: $it", color = JarvisColors.Cyan, fontSize = 22.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
        if (!paired || pairingNow) Text("Diğer ekranda da aynı kod görünmeli. Farklıysa \"Bağlantıyı kes\"e basın.", color = JarvisColors.TextDim, fontSize = 12.sp)
    }
    if (paired) {
        Text(
            "✓ Bağlı: ${link.peerName.ifBlank { if (phone) "PC" else "telefon" }}." + if (lan.up) "" else " Bu ekran açıkken bip seslerini de dinliyorum.",
            color = JarvisColors.Green, fontSize = 13.sp,
        )
        LanStatus(lan, phone, onRetry = { hub.retry() }, onPermission = { hub.askPermission() }, onFirewall = { scope.launch { hub.openFirewall() } })
    }
    // How each feels (Kompişko's DUYGU): Rick's own mood and the one the other sent with its last message.
    androidx.compose.runtime.key(moodTick) {
        val mine = me()
        val theirs = peer()
        Text(
            "${LinkTalk.face(mine)} Ben: ${LinkTalk.word(mine)}, seviye ${graph.learning.level()}" +
                if (paired && theirs != null) "   ·   ${LinkTalk.face(theirs)} ${if (phone) "PC" else "Telefon"}: ${LinkTalk.word(theirs)}${link.peerLevel?.let { ", seviye $it" }.orEmpty()}" else "",
            color = JarvisColors.TextDim, fontSize = 13.sp,
        )
    }

    if (phone) {
        if (!paired) {
            Text(
                "1) PC'de Rick → ＋ → 📱 Bağlantı → \"Telefonu bağla\".\n2) Telefonu PC'nin hoparlörüne ve mikrofonuna yakın tutun " +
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
            Text("Telefonu bağlamak için düğmeye basın, sonra telefonda Rick → ＋ → 💻 Bağlantı'yı açın ve telefonu PC'nin yanına koyun.", color = JarvisColors.Text, fontSize = 13.sp)
        }
        OutlinedButton(enabled = !pairingNow, onClick = {
            link.startPairing()
            pairingNow = true
            code = null
            scope.launch {
                status = "Telefonu çağırıyorum (bip sesi)…"
                speak(talk.calling(me()))
                var tries = 0
                while (link.pairing && tries < PAIR_TRIES) {
                    // Never over the phone: wait while it is answering.
                    if (now() - lastHeard > 12_000) {
                        // Quiet at first; louder when the phone did not answer (D135).
                        play(link.pairingOffer(), when { tries < 3 -> PC_GAIN; tries < 6 -> 0.75f; else -> 1f })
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
        (lastQa ?: hubQa)?.let { (q, a) ->
            Text("Telefon sordu: $q", color = JarvisColors.TextDim, fontSize = 12.sp)
            Text(a, color = JarvisColors.Text, fontSize = 13.sp)
        }
    }
    if (status.isNotBlank()) Text(status, color = JarvisColors.Text, fontSize = 13.sp)
    if (beepsUnclear) {
        Text(
            "🎧 Bip sesini duyuyorum ama çözemiyorum. İki cihazı birbirine bir karış yaklaştırın, karşı tarafın sesini " +
                "açın (çok yüksek değil), cihazları kumaş ya da yastık üstüne koymayın.",
            color = JarvisColors.Amber, fontSize = 12.sp,
        )
    }
    if (paired || code != null) {
        OutlinedButton(enabled = !busy, onClick = {
            val bye = link.forget()
            paired = false
            pairingNow = false
            code = null
            status = "Bağlantı kesildi. Karşı tarafa da haber veriliyor (ses); duymazsa orada da \"Bağlantıyı kes\"e basın."
            scope.launch {
                speak(talk.bye(me()))
                feel(RickKompi.LinkFeel.PARTED)
                bye?.let { play(it.frames) }
            }
        }) { Text("Bağlantıyı kes") }
    }
}

/** The hotspot / Wi-Fi side of the link (D135): where it stands and the one thing to press when it is stuck. */
@Composable
private fun LanStatus(lan: io.github.ahmetdurmus1218.jarvis.ui.LanState, phone: Boolean, onRetry: () -> Unit, onPermission: () -> Unit, onFirewall: () -> Unit) {
    if (lan.note.isNotBlank()) Text("📶 ${lan.note}", color = if (lan.up) JarvisColors.Green else JarvisColors.TextDim, fontSize = 12.sp)
    lan.problem?.let { Text("📶 ${it.text}", color = JarvisColors.Amber, fontSize = 12.sp) }
    if (phone && lan.problem == io.github.ahmetdurmus1218.jarvis.ui.LanProblem.NEEDS_PERMISSION) {
        OutlinedButton(onClick = onPermission) { Text("Kapı'ya yerel ağ izni ver") }
    }
    if (phone && !lan.up && lan.problem == null) {
        OutlinedButton(onClick = onRetry) { Text("PC'yi şimdi ara") }
    }
    if (!phone && lan.needsFirewall && !lan.up) {
        Text(
            "📶 Windows güvenlik duvarı telefonun bu PC'ye bağlanmasına henüz izin vermiyor. İzin yalnız aynı yerel ağdan (hotspot / ev Wi-Fi'si) " +
                "ve yalnız Rick'e gelen bağlantılar için; Rick'in internete çıkış engeli aynen kalır.",
            color = JarvisColors.Amber, fontSize = 12.sp,
        )
        OutlinedButton(onClick = onFirewall) { Text("Hotspot için izin ver (bir kez yönetici onayı)") }
    }
}

/** Beep loudness at first (D135); a missed part or an unanswered call is played at full loudness. */
private const val PC_GAIN = 0.45f
private const val PHONE_GAIN = 0.8f

private const val ANSWER_TIMEOUT_MS = 180_000L
private const val QUIET_MS = 1_800L
private const val PAIR_TRIES = 12
/** Between offers: the phone's answer (its key, then its hello) takes ~11 s to play (D93); never talk over it. */
private const val PAIR_PAUSE_MS = 12_000L
