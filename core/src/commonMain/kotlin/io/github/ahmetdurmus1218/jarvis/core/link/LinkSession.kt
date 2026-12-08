package io.github.ahmetdurmus1218.jarvis.core.link

/**
 * The PC's side of the link (D58). The PC shows QR codes (the phone reads them with its camera) and
 * listens with its microphone (the phone plays its messages as sound). It never starts anything: it
 * only answers a phone that holds the pair's key.
 */
class PcLink(private val state: LinkStateStore, private val sync: LinkSync) {
    private val assembler = FrameAssembler()

    /** What the screen should show now: the QR codes to cycle through, and a line for the user. */
    data class Screen(val qr: List<String>, val status: String)

    sealed interface Event {
        /** The phone asked: run the model, then call [PcLink.answer]. */
        data class Ask(val id: Int, val question: String) : Event
        data class Synced(val result: SyncResult) : Event
        data object Paired : Event
        data object Unpaired : Event
    }

    var screen = Screen(emptyList(), "")
        private set

    val paired: Boolean get() = state.key() != null && state.state.confirmed

    /** Starts pairing: a new key, shown as a QR code until the phone's hello is heard. */
    fun startPairing(name: String): String {
        val key = LinkCrypto.randomBytes(LinkQr.KEY_BYTES)
        state.setKey(key, peer = "", confirmed = false)
        val qr = LinkQr.pairing(key, name)
        screen = Screen(listOf(qr), "Telefonda Rick → ☰ → 💻 PC bağlantısı ekranını açıp bu karekodu kameraya gösterin.")
        return qr
    }

    fun forget() {
        state.forget()
        screen = Screen(emptyList(), "Bağlantı kesildi.")
    }

    /** A frame heard from the phone. Returns what happened (null: nothing yet). */
    suspend fun onFrame(frame: ByteArray): Event? {
        val key = state.key() ?: return null
        val codec = LinkCodec(key)
        val msgId = LinkFrames.msgId(frame)
        val whole = assembler.feed(frame)
        if (whole == null) {
            val (have, all) = assembler.progress(msgId) ?: return null
            // Tell the phone what is still missing, so it repeats only that.
            show(codec, LinkMessage.Got(msgId, assembler.missing(msgId)), "Telefondan alınıyor: $have/$all")
            return null
        }
        val message = codec.decode(whole.second) ?: return null
        return when (message) {
            is LinkMessage.Hello -> {
                state.update { it.copy(confirmed = true, peerName = message.name) }
                show(codec, LinkMessage.Got(msgId), "✓ ${message.name} bağlandı.")
                Event.Paired
            }
            is LinkMessage.Bye -> {
                state.forget()
                screen = Screen(emptyList(), "Telefon bağlantıyı kesti.")
                Event.Unpaired
            }
            is LinkMessage.Ask -> {
                if (!state.state.confirmed) state.update { it.copy(confirmed = true) }
                show(codec, LinkMessage.Got(msgId, busy = true), "Telefon sordu: \"${message.question.take(80)}\" · düşünüyorum…")
                Event.Ask(message.id, message.question)
            }
            is LinkMessage.Sync -> {
                val result = sync.apply(message)
                show(codec, sync.outgoing(), "✓ Eşitlendi: ${result.facts} bilgi, ${result.todos} yapılacak geldi. Telefon şimdi PC'nin değişikliklerini okuyor.")
                Event.Synced(result)
            }
            else -> null
        }
    }

    /** The model's answer to the phone's question [id], shown as QR codes until the next message. */
    fun answer(id: Int, text: String, detail: String?) {
        val key = state.key() ?: return
        show(LinkCodec(key), LinkMessage.Answer(id, text.take(MAX_ANSWER), detail?.take(MAX_DETAIL)), "Cevap hazır: telefonu ekrana tutun.")
    }

    private fun show(codec: LinkCodec, m: LinkMessage, status: String) {
        val bytes = codec.encode(m)
        val frames = LinkFrames.split(state.takeMsgId(), bytes, LinkFrames.QR_DATA)
        screen = Screen(frames.map(LinkQr::frame), status)
    }

    companion object {
        const val MAX_ANSWER = 4_000
        const val MAX_DETAIL = 8_000
    }
}

/**
 * The phone's side (D58): reads the PC's QR codes with the camera and plays its own messages as
 * sound. Kale still has no internet permission; nothing here uses a network.
 */
class PhoneLink(private val state: LinkStateStore, private val sync: LinkSync) {
    private val assembler = FrameAssembler()

    val paired: Boolean get() = state.key() != null

    sealed interface Event {
        /** Paired with the PC: play [sound] (the hello) so the PC knows. */
        data class Paired(val pcName: String, val sound: List<ByteArray>) : Event
        /** The PC has the message [msg] but [missing] frames: play them again. */
        data class Missing(val msg: Int, val missing: List<Int>) : Event
        /** The PC has the whole message [msg] ([busy]: it is working on an answer). */
        data class Received(val msg: Int, val busy: Boolean) : Event
        data class Answer(val id: Int, val text: String, val detail: String?) : Event
        data class Synced(val result: SyncResult) : Event
        /** Part of a longer code was read. */
        data class Reading(val have: Int, val of: Int) : Event
    }

    /** A message cut into sound frames ready to play. */
    data class Outgoing(val msg: Int, val frames: List<ByteArray>)

    /** A QR code the camera read. */
    suspend fun onQr(text: String, phoneName: String): Event? {
        LinkQr.readPairing(text)?.let { (key, pcName) ->
            state.setKey(key, pcName, confirmed = true)
            val hello = send(LinkMessage.Hello(phoneName)) ?: return null
            return Event.Paired(pcName, hello.frames)
        }
        val key = state.key() ?: return null
        val frame = LinkQr.readFrame(text) ?: return null
        val id = LinkFrames.msgId(frame)
        val whole = assembler.feed(frame) ?: return assembler.progress(id)?.let { Event.Reading(it.first, it.second) }
        return when (val m = LinkCodec(key).decode(whole.second)) {
            is LinkMessage.Got -> if (m.missing.isNotEmpty()) Event.Missing(m.msg, m.missing) else Event.Received(m.msg, m.busy)
            is LinkMessage.Answer -> Event.Answer(m.id, m.text, m.detail)
            is LinkMessage.Sync -> Event.Synced(sync.apply(m))
            else -> null
        }
    }

    fun send(m: LinkMessage): Outgoing? {
        val key = state.key() ?: return null
        val id = state.takeMsgId()
        return Outgoing(id, LinkFrames.split(id, LinkCodec(key).encode(m), LinkFrames.SOUND_DATA))
    }

    suspend fun syncMessage(): Outgoing? = send(sync.outgoing())

    fun ask(question: String): Pair<Int, Outgoing>? {
        val id = (state.state.nextMsg * 7 + question.length) and 0x7fff
        return send(LinkMessage.Ask(id, question.take(MAX_QUESTION)))?.let { id to it }
    }

    /** Cuts the link here; [bye] is played first so the PC forgets the key too (if it is listening). */
    fun forget(): Outgoing? {
        val bye = send(LinkMessage.Bye)
        state.forget()
        return bye
    }

    companion object {
        const val MAX_QUESTION = 1_000
    }
}
