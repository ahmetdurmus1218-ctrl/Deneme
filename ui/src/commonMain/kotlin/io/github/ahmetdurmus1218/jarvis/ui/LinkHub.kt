package io.github.ahmetdurmus1218.jarvis.ui

import io.github.ahmetdurmus1218.jarvis.core.assistant.AssistantEvent
import io.github.ahmetdurmus1218.jarvis.core.link.LanWire
import io.github.ahmetdurmus1218.jarvis.core.link.LinkCrypto
import io.github.ahmetdurmus1218.jarvis.core.link.LinkEndpoint
import io.github.ahmetdurmus1218.jarvis.core.link.LinkRole
import io.github.ahmetdurmus1218.jarvis.core.netlog.NetworkEvent
import io.github.ahmetdurmus1218.jarvis.core.time.NowProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.concurrent.Volatile

/** A byte pipe to the other device on the local network (D135); either side may close it. */
interface LanPipe {
    /** Where it leads ("192.168.43.12"), for the network log and the screen. */
    val peer: String
    /** Reads into [buf]; -1 at the end of the pipe. May block (called on an IO thread). */
    suspend fun read(buf: ByteArray): Int
    suspend fun write(bytes: ByteArray)
    fun close()
}

/** Why the phone cannot use the local network now; shown on the link screen with what to do. */
enum class LanProblem(val text: String) {
    NO_GATE("Hotspot için Rick Kapı (rick-kapi.apk) kurulu olmalı. Rick'in kendisinin internet izni yok; yerel ağa yalnız Kapı çıkar."),
    OLD_GATE("Rick Kapı eski sürüm: hotspot bağlantısı için Kapı'yı da bu sürüme güncelleyin."),
    NEEDS_PERMISSION("Kapı'nın \"Yakındaki cihazlar / yerel ağ\" izni gerekli. Aşağıdaki düğmeye basıp izin verin."),
}

/** The phone's way onto the local network: only through Kapı (D135). Rick itself has no network access. */
interface LanDialer {
    /** Null when Kapı can reach the local network now; otherwise why not. */
    suspend fun problem(): LanProblem?
    /** Addresses of PCs that answered on this phone's networks (hotspot, Wi-Fi). */
    suspend fun find(): List<String>
    /** A pipe to Rick on [host] (Kapı connects; Rick only gets a local pipe), or null. */
    suspend fun open(host: String): LanPipe?
    /** Opens Kapı's screen, which asks Android for the local network permission. */
    fun askPermission() {}
}

/** The PC's listener on the local network (D135). */
interface LanListener {
    /**
     * Listens on [LanWire.PORT]; every connection from the local network goes to [accept]. "Who is there?"
     * broadcasts are answered only while [answerProbes] is true. False when the port cannot be opened.
     */
    fun start(answerProbes: () -> Boolean, accept: (LanPipe) -> Unit): Boolean
    fun stop()
    /** True when Windows' firewall does not let the phone in yet (one UAC approval fixes it). */
    fun needsFirewall(): Boolean = false
    suspend fun openFirewall(): Boolean = true
}

/** The local-network side of the link as the screen shows it. */
data class LanState(
    val up: Boolean = false,
    val peer: String? = null,
    /** What is going on, in plain Turkish ("PC aranıyor…"); empty when off. */
    val note: String = "",
    val problem: LanProblem? = null,
    val needsFirewall: Boolean = false,
)

/**
 * The phone ↔ PC link over a hotspot or Wi-Fi (D135), running for the whole app, not only while the link
 * screen is open. Pairing stays by sound (the key is agreed over the beeps, never sent); once paired, the
 * phone finds the PC through Kapı and every message goes through the pipe instead of beeps. If there is
 * no pipe, the screen falls back to beeps.
 *
 * The same [LinkEndpoint] handles both ways; [lock] keeps sound and pipe frames one at a time.
 */
class LinkHub(
    private val link: LinkEndpoint,
    private val enabled: () -> Boolean,
    private val dialer: LanDialer?,
    private val listener: LanListener?,
    /** (PC) Answers the phone's question: the reply's spoken text and its detail. */
    private val answerer: suspend (String) -> Pair<String, String?>,
    /** (phone) The PC's answer to a question asked here, for the chat. */
    private val onAnswer: (question: String, text: String, detail: String?, from: String) -> Unit,
    private val log: (NetworkEvent) -> Unit,
    private val now: () -> Long = { NowProvider.System.now().epochMillis },
    /** (PC) Like [answerer], with the phone's thinking level and the relay's first sentence (D136). */
    private val answererAsk: (suspend (LinkEndpoint.Event.Ask) -> Pair<String, String?>)? = null,
) {
    val phone: Boolean get() = link.role == LinkRole.PHONE

    /** Sound and pipe frames go into the endpoint one at a time. */
    val lock = Mutex()

    private val _state = MutableStateFlow(LanState())
    val state: StateFlow<LanState> = _state

    private val _events = MutableSharedFlow<LinkEndpoint.Event>(extraBufferCapacity = 16)
    /** What came over the pipe, for the link screen when it is open. */
    val events: SharedFlow<LinkEndpoint.Event> = _events

    private val _lastQa = MutableStateFlow<Pair<String, String>?>(null)
    /** (PC) The phone's last question and the answer sent back. */
    val lastQa: StateFlow<Pair<String, String>?> = _lastQa

    @Volatile private var pipe: LanPipe? = null
    private val writeLock = Mutex()
    private var job: Job? = null
    private var scope: CoroutineScope? = null
    /** (phone) Questions sent over the pipe, by id, until answered. */
    private val asked = HashMap<Int, String>()
    /** (PC) An answer that could not be sent (the pipe broke while the model thought): sent on reconnect. */
    private var pending: List<ByteArray>? = null
    @Volatile private var lastHeard = 0L
    /** Bumped to make the phone look again at once (the screen was opened, the user pressed "Ara"). */
    private val wake = MutableStateFlow(0)

    val up: Boolean get() = pipe != null

    /** Starts once for the app's life; later calls do nothing. */
    fun start(scope: CoroutineScope) {
        if (job != null) return
        this.scope = scope
        job = if (phone) scope.launch(Dispatchers.Default) { phoneLoop() } else scope.launch(Dispatchers.Default) { pcLoop() }
    }

    /** (phone) Look for the PC now instead of at the next retry. */
    fun retry() { wake.value++ }

    fun askPermission() { dialer?.askPermission() }

    suspend fun openFirewall(): Boolean {
        val ok = listener?.openFirewall() ?: false
        _state.value = _state.value.copy(needsFirewall = listener?.needsFirewall() ?: false)
        wake.value++
        return ok
    }

    // ---- phone ----

    private suspend fun phoneLoop() {
        val d = dialer ?: run { _state.value = LanState(problem = LanProblem.NO_GATE); return }
        var waitMs = RETRY_MIN_MS
        while (currentCoroutineContextActive()) {
            if (!enabled() || !link.paired) {
                _state.value = LanState(note = if (enabled()) "" else "Hotspot bağlantısı kapalı.")
                waitFor(5_000)
                continue
            }
            val problem = runCatching { d.problem() }.getOrElse { LanProblem.NO_GATE }
            if (problem != null) {
                _state.value = LanState(problem = problem)
                waitFor(15_000)
                continue
            }
            _state.value = LanState(note = "PC aranıyor (hotspot / Wi-Fi)…")
            val hosts = runCatching { d.find() }.getOrDefault(emptyList())
            var served = false
            for (h in hosts) {
                val p = runCatching { d.open(h) }.getOrNull() ?: continue
                if (handshakePhone(p)) {
                    served = true
                    waitMs = RETRY_MIN_MS
                    serve(p)
                    break
                }
                p.close()
            }
            if (!served) {
                _state.value = LanState(
                    note = if (hosts.isEmpty()) "PC bulunamadı. İki cihaz aynı hotspot ya da Wi-Fi'de mi? PC'de Rick açık mı? Şimdilik bip kullanılır."
                    else "PC bulundu ama cevap vermedi (eşleşme kodu farklı olabilir). Şimdilik bip kullanılır.",
                )
                waitFor(waitMs)
                waitMs = (waitMs * 2).coerceAtMost(RETRY_MAX_MS)
            }
        }
    }

    /** The phone checks that the other end holds the pairing key before it sends anything. */
    private suspend fun handshakePhone(p: LanPipe): Boolean {
        val key = link.key() ?: return false
        val nonce = LinkCrypto.randomBytes(LanWire.NONCE)
        return guarded(p) {
            p.write(LanWire.challenge(nonce))
            val r = firstRecord(p) ?: return@guarded false
            r.type == LanWire.PROOF && LanWire.proves(key, nonce, r.payload)
        }
    }

    /**
     * Runs [block] on a new pipe; a pipe that says nothing for [HANDSHAKE_MS] is closed (a blocked read
     * only ends when its pipe closes). False on any failure.
     */
    private suspend fun guarded(p: LanPipe, block: suspend () -> Boolean): Boolean {
        val guard = scope?.launch { delay(HANDSHAKE_MS); p.close() }
        return try {
            runCatching { block() }.getOrDefault(false)
        } finally {
            guard?.cancel()
        }
    }

    /** The first whole record on [p], or null when it ends first. */
    private suspend fun firstRecord(p: LanPipe): LanWire.Record? {
        val reader = LanWire.Reader()
        val buf = ByteArray(1)
        // One byte at a time: nothing after the first record is taken from the pipe here.
        while (true) {
            val n = p.read(buf)
            if (n < 0) return null
            if (n == 0) continue
            reader.feed(buf, n).firstOrNull()?.let { return it }
        }
    }

    /** (phone) Sends the question over the pipe; false when there is no pipe (use beeps). */
    suspend fun ask(question: String, level: String? = null, opening: String? = null): Boolean {
        if (pipe == null) return false
        val out = lock.withLock { link.ask(question, wide = true, level = level, opening = opening)?.also { asked[it.first] = question } } ?: return false
        return send(out.second.frames)
    }

    /** (phone) Sends this side's changes; false when there is no pipe. */
    suspend fun sync(): Boolean {
        if (pipe == null) return false
        val out = lock.withLock { link.syncMessage(wide = true) } ?: return false
        return send(out.frames)
    }

    // ---- PC ----

    private suspend fun pcLoop() {
        val l = listener ?: return
        var started = false
        while (currentCoroutineContextActive()) {
            // Listening starts only when paired and the firewall lets the phone in: on Windows an earlier
            // start would make Windows ask its own "allow access?" question.
            if (!started && enabled() && link.paired) {
                val nf = l.needsFirewall()
                if (!nf) {
                    started = l.start(answerProbes = { enabled() && link.paired }) { p ->
                        scope?.launch(Dispatchers.Default) { if (handshakePc(p)) serve(p) else p.close() }
                    }
                    _state.value = LanState(
                        note = if (started) "Telefonu bekliyorum (aynı hotspot ya da Wi-Fi)." else "Hotspot bağlantısı açılamadı (bağlantı noktası ${LanWire.PORT} kullanımda). Bip kullanılır.",
                    )
                } else {
                    _state.value = LanState(needsFirewall = true)
                }
            }
            waitFor(if (started) 60_000 else 20_000)
        }
    }

    /** The PC proves it holds the key; a stranger on the network gets nothing and is cut off. */
    private suspend fun handshakePc(p: LanPipe): Boolean {
        if (!enabled()) return false
        val key = link.key() ?: return false
        return guarded(p) {
            val r = firstRecord(p) ?: return@guarded false
            if (r.type != LanWire.CHALLENGE || r.payload.size != LanWire.NONCE) return@guarded false
            p.write(LanWire.proof(key, r.payload))
            true
        }
    }

    // ---- both ----

    /** Carries frames until the pipe ends; one pipe at a time (a newer one replaces the older). */
    private suspend fun serve(p: LanPipe) {
        pipe?.close()
        pipe = p
        lastHeard = now()
        val started = now()
        var bytes = 0L
        _state.value = LanState(up = true, peer = p.peer, note = "✓ Hotspot / Wi-Fi ile bağlı (${p.peer}). Bip gerekmez.")
        log(NetworkEvent(started, p.peer, 0, "telefon ↔ PC bağlantısı (yerel ağ)", "eşleşme anahtarı", "bağlandı"))
        val s = scope ?: return
        val pinger = s.launch(Dispatchers.Default) {
            while (isActive && pipe === p) {
                delay(PING_MS)
                if (now() - lastHeard > DEAD_MS) { p.close(); break }
                write(p, LanWire.record(LanWire.PING))
            }
        }
        // What waited for the pipe (an answer finished while it was down) goes first.
        pending?.let { if (sendOn(p, it)) pending = null }
        // The phone brings both up to date as soon as they meet.
        if (phone) s.launch { runCatching { sync() } }
        try {
            val reader = LanWire.Reader()
            val buf = ByteArray(8192)
            while (true) {
                val n = p.read(buf)
                if (n < 0) break
                bytes += n
                lastHeard = now()
                for (r in reader.feed(buf, n)) {
                    when (r.type) {
                        LanWire.PING -> write(p, LanWire.record(LanWire.PONG))
                        LanWire.FRAME -> onFrame(p, r.payload)
                        else -> {}
                    }
                }
            }
        } catch (_: Throwable) {
        } finally {
            pinger.cancel()
            p.close()
            if (pipe === p) {
                pipe = null
                _state.value = LanState(note = "Hotspot bağlantısı koptu; yeniden aranıyor. Bu arada bip kullanılır.")
                wake.value++
            }
            log(NetworkEvent(now(), p.peer, bytes, "telefon ↔ PC bağlantısı (yerel ağ)", "eşleşme anahtarı", "kapandı"))
        }
    }

    private suspend fun onFrame(p: LanPipe, frame: ByteArray) {
        val (r, question) = lock.withLock {
            val r = link.onFrame(frame, wide = true)
            r to (r.event as? LinkEndpoint.Event.Answer)?.let { asked.remove(it.id) }
        }
        if (r.play.isNotEmpty()) sendOn(p, r.play)
        val ev = r.event ?: return
        when (ev) {
            is LinkEndpoint.Event.Ask -> if (!phone) scope?.launch(Dispatchers.Default) { answer(ev) }
            is LinkEndpoint.Event.Answer -> question?.let { q -> onAnswer(q, ev.text, ev.detail, link.peerName.ifBlank { "PC" }) }
            else -> {}
        }
        _events.tryEmit(ev)
    }

    /** (PC) Runs the model for the phone's question and sends the answer back over the pipe. */
    private suspend fun answer(ev: LinkEndpoint.Event.Ask) {
        val (text, detail) = runCatching { answererAsk?.invoke(ev) ?: answerer(ev.question) }.getOrDefault("Bunu cevaplayamadım." to null)
        _lastQa.value = ev.question to text
        val out = lock.withLock { link.answer(ev.id, text, detail, wide = true) } ?: return
        if (!send(out.frames)) pending = out.frames
    }

    /** Sends [frames] over the pipe; false when there is none (the caller uses beeps). */
    suspend fun send(frames: List<ByteArray>): Boolean {
        val p = pipe ?: return false
        return sendOn(p, frames)
    }

    private suspend fun sendOn(p: LanPipe, frames: List<ByteArray>): Boolean =
        runCatching { for (f in frames) write(p, LanWire.record(LanWire.FRAME, f)) }.isSuccess

    private suspend fun write(p: LanPipe, bytes: ByteArray) {
        writeLock.withLock { p.write(bytes) }
    }

    private suspend fun waitFor(ms: Long) {
        val seen = wake.value
        withTimeoutOrNull(ms) { while (wake.value == seen) delay(250) }
    }

    private suspend fun currentCoroutineContextActive(): Boolean = kotlinx.coroutines.currentCoroutineContext().isActive

    companion object {
        const val HANDSHAKE_MS = 5_000L
        const val PING_MS = 10_000L
        const val DEAD_MS = 35_000L
        const val RETRY_MIN_MS = 10_000L
        const val RETRY_MAX_MS = 60_000L

        /** (PC) The spoken text and detail of the assistant's answer to [question]. */
        suspend fun assistantAnswer(graph: AppGraph, question: String, level: String? = null, opening: String? = null): Pair<String, String?> {
            var text = ""
            var detail: String? = null
            // The phone already said [opening] (D136, relay): the answer goes on from it instead of starting again.
            val said = opening?.let {
                "Telefondaki hızlı beyin bu soruya şu cümleyle başladı ve kullanıcıya söyledi: \"$it\". Bu cümleyi tekrarlama; " +
                    "doğruysa oradan devam et, yanlışsa kısaca düzelt."
            }
            val think = level?.let { io.github.ahmetdurmus1218.jarvis.core.llm.ThinkLevel.of(it) }
            graph.assistant.ask(question, recall = said, level = think).collect { a ->
                if (a is AssistantEvent.Completed) {
                    text = a.reply.scenes.joinToString(" ") { it.sahne.ses }
                    detail = a.reply.detay
                }
                if (a is AssistantEvent.Quick) text = a.scene.sahne.ses
            }
            return text.ifBlank { "Bunu cevaplayamadım." } to detail
        }
    }
}
