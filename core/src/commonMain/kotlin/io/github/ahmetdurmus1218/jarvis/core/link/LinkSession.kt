package io.github.ahmetdurmus1218.jarvis.core.link

/**
 * One end of the phone ↔ PC link (D58). Both ends speak (loudspeaker) and listen (microphone): the
 * screen plays what [onFrame], [onSilence] and the send functions return, and feeds every frame its
 * microphone hears back into [onFrame]. Nothing here uses a network.
 *
 * - Pairing: the PC plays an offer ([pairingOffer]) until a phone answers; the phone answers by itself
 *   while it is not linked yet. Both then show the same 4-digit [checkCode].
 * - The phone asks ([ask]) and syncs ([syncMessage]); the PC answers ([answer]) and syncs back.
 * - A message that arrived in part is asked for again when the room goes quiet ([onSilence]).
 */
class LinkEndpoint(
    val role: LinkRole,
    private val state: LinkStateStore,
    private val sync: LinkSync,
    /** This device's mood as a word (Mood.name), sent with every message; null: none. */
    private val myMood: () -> String? = { null },
    /** This device's self-improvement level, sent when greeting and syncing (D59). */
    private val myLevel: () -> Int? = { null },
    private val myName: () -> String,
) {
    private val assembler = FrameAssembler()

    /** This side's pairing key pair while pairing is under way (never stored). */
    private var pairKeys: Pair<ByteArray, ByteArray>? = null
    /** (phone) The last offer answered and the key pair it was answered with. */
    private var answeredOffer: Pair<ByteArray, Pair<ByteArray, ByteArray>>? = null
    private var lastSent: Outgoing? = null
    private var replays = 0
    private var partial: Int? = null
    private val askedAgain = HashMap<Int, Int>()
    private var syncMore = false

    /** A message cut into sound frames ready to play. */
    data class Outgoing(val msg: Int, val frames: List<ByteArray>)

    sealed interface Event {
        /** A pairing is under way with [peer]: show [code] (the other screen shows the same). */
        data class Code(val code: String, val peer: String) : Event
        /** The other side proved it holds the key. */
        data object Paired : Event
        /** The other side cut the link. */
        data object Unpaired : Event
        /** (PC) The phone asked: run the model, then play [LinkEndpoint.answer]. */
        data class Ask(val id: Int, val question: String, val level: String? = null, val opening: String? = null) : Event
        /** (phone) The PC's answer. */
        data class Answer(val id: Int, val text: String, val detail: String?) : Event
        /** The other side has our message [msg] ([busy]: it is working on it). */
        data class Received(val msg: Int, val busy: Boolean) : Event
        /** A sync came in; [more]: one side still has changes waiting (sync again). */
        data class Synced(val result: SyncResult, val more: Boolean) : Event
        /** Part of a longer message has been heard. */
        data class Progress(val have: Int, val of: Int) : Event
    }

    /** What a heard frame leads to: something to show, and frames to play back. */
    data class Reply(val event: Event? = null, val play: List<ByteArray> = emptyList())

    /** Linked and confirmed by the other side. */
    val paired: Boolean get() = state.key() != null && state.state.confirmed

    val peerName: String get() = state.state.peerName

    /** The pairing key (null: not paired); the local-network pipe proves it holds the same one (D135). */
    fun key(): ByteArray? = state.key()

    /** The 4-digit code of the current key (the same on both screens). */
    val checkCode: String? get() = state.key()?.let(LinkPairing::checkCode)

    /** The other device's mood as it said last (Mood.name), or null. */
    var peerMood: String? = null
        private set

    /** The other device's self-improvement level as it said last, or null. */
    var peerLevel: Int? = null
        private set

    /** True while the PC is offering to pair. */
    val pairing: Boolean get() = pairKeys != null

    /** (PC) Starts pairing (a new key replaces any old link once a phone answers). */
    fun startPairing() {
        pairKeys = LinkCrypto.newKeyPair()
    }

    fun stopPairing() {
        pairKeys = null
    }

    /** (PC) The offer to play, again and again until a phone answers (each with its own number). */
    fun pairingOffer(): List<ByteArray> {
        val keys = pairKeys ?: return emptyList()
        return LinkFrames.split(state.takeMsgId(), LinkPairing.offer(keys.second, myName()), LinkFrames.SOUND_DATA)
    }

    /**
     * [wide]: the frame came over the local-network pipe (D135), so what is sent back may be long (no beeps
     * to sit through) and goes in bigger frames.
     */
    suspend fun onFrame(frame: ByteArray, wide: Boolean = false): Reply {
        if (frame.size < LinkFrames.HEADER) return Reply()
        val id = LinkFrames.msgId(frame)
        val whole = assembler.feed(frame)
        if (whole == null) {
            val (have, of) = assembler.progress(id) ?: return Reply()
            partial = id
            return Reply(Event.Progress(have, of))
        }
        if (partial == id) partial = null
        val bytes = whole.second
        LinkPairing.read(bytes)?.let { return onPairing(it) }
        val key = state.key() ?: return Reply()
        val m = LinkCodec(key, role).decode(bytes) ?: return Reply()
        when (m) {
            is LinkMessage.Hello -> m.mood
            is LinkMessage.Ask -> m.mood
            is LinkMessage.Answer -> m.mood
            is LinkMessage.Sync -> m.mood
            else -> null
        }?.let { peerMood = it }
        when (m) {
            is LinkMessage.Hello -> m.level
            is LinkMessage.Sync -> m.level
            else -> null
        }?.let { peerLevel = it }
        return when (m) {
            is LinkMessage.Hello -> if (role == LinkRole.PC) {
                state.update { it.copy(confirmed = true, peerName = m.name.ifBlank { it.peerName }) }
                pairKeys = null
                Reply(Event.Paired, receipt(id, wide = wide))
            } else Reply()
            is LinkMessage.Got -> onGot(m)
            is LinkMessage.Ask -> if (role == LinkRole.PC) {
                confirm()
                Reply(Event.Ask(m.id, m.question, m.level, m.opening), receipt(id, busy = true, wide = wide))
            } else Reply()
            is LinkMessage.Answer -> if (role == LinkRole.PHONE) Reply(Event.Answer(m.id, m.text, m.detail)) else Reply()
            is LinkMessage.Sync -> {
                confirm()
                val result = sync.apply(m)
                if (role == LinkRole.PC) {
                    // The PC answers a sync with its own changes.
                    val back = sync.outgoing(if (wide) MAX_SYNC_CHARS_WIDE else MAX_SYNC_CHARS).copy(mood = myMood())
                    Reply(Event.Synced(result, m.more || back.more), send(back, wide = wide)?.frames.orEmpty())
                } else {
                    Reply(Event.Synced(result, m.more || syncMore))
                }
            }
            LinkMessage.Bye -> {
                state.forget()
                pairKeys = null
                Reply(Event.Unpaired)
            }
        }
    }

    /**
     * The room went quiet after part of a message: asks the other side for the missing frames (a few
     * times at most). Empty when there is nothing to ask for.
     */
    fun onSilence(): List<ByteArray> {
        val id = partial ?: return emptyList()
        partial = null
        if (state.key() == null) return emptyList()
        val missing = assembler.missing(id)
        val n = askedAgain.getOrElse(id) { 0 }
        if (missing.isEmpty() || n >= MAX_REPLAYS) return emptyList()
        askedAgain[id] = n + 1
        return send(LinkMessage.Got(id, missing), remember = false)?.frames.orEmpty()
    }

    /** True when part of a message is still missing (the screen calls [onSilence] once it is quiet). */
    val waitingForRest: Boolean get() = partial != null

    fun send(m: LinkMessage, remember: Boolean = true, wide: Boolean = false): Outgoing? {
        val key = state.key() ?: return null
        val id = state.takeMsgId()
        val out = Outgoing(id, LinkFrames.split(id, LinkCodec(key, role).encode(m), if (wide) LinkFrames.WIDE_DATA else LinkFrames.SOUND_DATA))
        if (remember) {
            lastSent = out
            replays = 0
        }
        return out
    }

    /** (phone) This side's changes since the PC last confirmed, kept short. */
    suspend fun syncMessage(wide: Boolean = false): Outgoing? {
        if (state.key() == null) return null
        val m = sync.outgoing(if (wide) MAX_SYNC_CHARS_WIDE else MAX_SYNC_CHARS).copy(mood = myMood())
        syncMore = m.more
        return send(m, wide = wide)
    }

    /** (phone) Asks the PC's model; returns the question's id and the frames to play. */
    fun ask(question: String, wide: Boolean = false, level: String? = null, opening: String? = null): Pair<Int, Outgoing>? {
        val id = (state.state.nextMsg * 7 + question.length) and 0x7fff
        return send(LinkMessage.Ask(id, question.take(if (wide) MAX_QUESTION_WIDE else MAX_QUESTION), myMood(), level, opening?.take(MAX_QUESTION)), wide = wide)?.let { id to it }
    }

    /**
     * (PC) The answer to the phone's question [id]: short enough to play in a few seconds over sound, whole
     * (up to [MAX_ANSWER_WIDE]) over the local-network pipe ([wide]).
     */
    fun answer(id: Int, text: String, detail: String?, wide: Boolean = false): Outgoing? = send(
        LinkMessage.Answer(
            id, text.take(if (wide) MAX_ANSWER_WIDE else MAX_ANSWER),
            detail?.takeIf { it.isNotBlank() }?.take(if (wide) MAX_ANSWER_WIDE else MAX_DETAIL), myMood(),
        ),
        wide = wide,
    )

    /** Cuts the link here; play the returned bye first so the other side forgets the key too. */
    fun forget(): Outgoing? {
        val bye = send(LinkMessage.Bye, remember = false)
        state.forget()
        pairKeys = null
        lastSent = null
        return bye
    }

    private fun onPairing(p: LinkPairing.Heard): Reply {
        if (p.offer && role == LinkRole.PHONE) {
            // The PC offers a link: answered even when this phone thinks it is linked already. The PC
            // may have forgotten it (its "Bağlantıyı kes" while the phone did not hear the goodbye, a
            // reinstall, "Başka telefon bağla"); ignoring the offer left the PC beeping into a phone that
            // never answered. Offers are only heard while the link screen is open, and both screens
            // show the new 4-digit code.
            // The same offer again: the PC did not hear the answer. Answered with the same key pair (a new
            // one would change the key under a reply that may still be on its way), in new frames.
            val again = answeredOffer?.takeIf { it.first.contentEquals(p.publicKey) }?.second
            // Answer with our own public key; the key itself is computed on both sides, never played.
            val mine = again ?: LinkCrypto.newKeyPair()
            val secret = LinkCrypto.agree(mine.first, p.publicKey) ?: return Reply()
            val key = LinkPairing.key(secret, p.publicKey, mine.second)
            answeredOffer = p.publicKey to mine
            state.setKey(key, p.name, confirmed = false)
            val reply = LinkFrames.split(state.takeMsgId(), LinkPairing.reply(mine.second, myName()), LinkFrames.SOUND_DATA)
            val hello = send(LinkMessage.Hello(myName(), myMood(), myLevel()), remember = false)?.frames.orEmpty()
            return Reply(Event.Code(LinkPairing.checkCode(key), p.name), reply + hello)
        }
        val keys = pairKeys
        if (!p.offer && role == LinkRole.PC && keys != null) {
            val secret = LinkCrypto.agree(keys.first, p.publicKey) ?: return Reply()
            val key = LinkPairing.key(secret, keys.second, p.publicKey)
            state.setKey(key, p.name, confirmed = false)
            return Reply(Event.Code(LinkPairing.checkCode(key), p.name))
        }
        return Reply()
    }

    private fun onGot(m: LinkMessage.Got): Reply {
        val sent = lastSent
        if (m.missing.isNotEmpty()) {
            if (sent == null || sent.msg != m.msg || replays >= MAX_REPLAYS) return Reply()
            replays++
            return Reply(Event.Progress(sent.frames.size - m.missing.size, sent.frames.size), m.missing.mapNotNull { sent.frames.getOrNull(it) })
        }
        if (role == LinkRole.PHONE && !state.state.confirmed) {
            state.update { it.copy(confirmed = true) }
            return Reply(Event.Paired)
        }
        return Reply(Event.Received(m.msg, m.busy))
    }

    private fun confirm() {
        if (!state.state.confirmed) state.update { it.copy(confirmed = true) }
    }

    private fun receipt(id: Int, busy: Boolean = false, wide: Boolean = false): List<ByteArray> =
        send(LinkMessage.Got(id, busy = busy), remember = false, wide = wide)?.frames.orEmpty()

    companion object {
        const val MAX_QUESTION = 600
        /** Over sound an answer is kept to what can be played in about 20 seconds. */
        const val MAX_ANSWER = 700
        const val MAX_DETAIL = 600
        const val MAX_SYNC_CHARS = 800
        const val MAX_REPLAYS = 3
        /** Over the local-network pipe (D135) nothing has to be played, so answers and syncs go whole. */
        const val MAX_QUESTION_WIDE = 4_000
        const val MAX_ANSWER_WIDE = 12_000
        const val MAX_SYNC_CHARS_WIDE = 40_000
    }
}
