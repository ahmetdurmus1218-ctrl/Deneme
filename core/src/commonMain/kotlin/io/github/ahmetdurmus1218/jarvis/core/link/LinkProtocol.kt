package io.github.ahmetdurmus1218.jarvis.core.link

import io.github.ahmetdurmus1218.jarvis.core.knowledge.TextStore
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/** A to-do item as it crosses the link: matched by its text, the later change wins. */
@Serializable
data class SyncTodo(val text: String, val done: Boolean, val changedAt: Long)

/** A lesson the user taught one device ("hayır, doğrusu …" or 👍), for the other (D59). */
@Serializable
data class SyncLesson(
    val question: String,
    val answer: String,
    val correction: String? = null,
    val at: Long,
    /** A prepared answer (D136): which brain wrote it at night; null for the user's own corrections and likes. */
    val by: String? = null,
)

/** What the phone and the PC say to each other (D58). Always sealed with the pair's key. */
@Serializable
sealed class LinkMessage {
    /** The phone has read the pairing code: "it is me" (proves it holds the key). */
    @Serializable @SerialName("hello")
    data class Hello(val name: String, val mood: String? = null, val level: Int? = null) : LinkMessage()

    /** The other side cut the link. */
    @Serializable @SerialName("bye")
    data object Bye : LinkMessage()

    /** The phone asks the PC's model. */
    @Serializable @SerialName("ask")
    data class Ask(
        val id: Int,
        val question: String,
        val mood: String? = null,
        /** The phone's thinking level (D136: "Düşük" / "Orta" / "Yüksek"), so the PC thinks as much; null: the PC's own. */
        val level: String? = null,
        /** The first sentence the phone already said (D136, relay): the PC goes on from it. */
        val opening: String? = null,
    ) : LinkMessage()

    /** The PC's answer to [Ask] [id]. */
    @Serializable @SerialName("answer")
    data class Answer(val id: Int, val text: String, val detail: String? = null, val mood: String? = null) : LinkMessage()

    /**
     * Receipt for the phone's message [msg]: [missing] frames are sent again; empty = all arrived
     * ([busy]: the PC is now working on it).
     */
    @Serializable @SerialName("got")
    data class Got(val msg: Int, val missing: List<Int> = emptyList(), val busy: Boolean = false) : LinkMessage()

    /**
     * What changed here since the other side last confirmed ([now]: this side's clock, sent back as
     * [ack] next time so only newer changes are sent again).
     */
    @Serializable @SerialName("sync")
    data class Sync(
        val now: Long,
        val ack: Long = 0,
        val facts: List<String> = emptyList(),
        val factsGone: List<String> = emptyList(),
        val todos: List<SyncTodo> = emptyList(),
        val todosGone: List<String> = emptyList(),
        /** More changes are waiting (a sync is kept short over sound): sync again for the rest. */
        val more: Boolean = false,
        /** The sender's mood (a word), so the other can feel with it (Kompişko's DUYGU, D58). */
        val mood: String? = null,
        /** What the user taught the sender (D59). */
        val lessons: List<SyncLesson> = emptyList(),
        /** Titles the sender read by itself: the other reads the same in its own library (D59). */
        val read: List<String> = emptyList(),
        /** The sender's self-improvement level (D59). */
        val level: Int? = null,
    ) : LinkMessage()
}

/** Which end of the link this is. Both speak and both listen (sound both ways). */
enum class LinkRole(internal val tag: String) {
    PHONE("P"), PC("C");

    val other: LinkRole get() = if (this == PHONE) PC else PHONE
}

/**
 * Seals messages with the pair's key: JSON → deflate → AES-GCM. The direction is sealed in too, so a
 * device never takes its own sound (heard back from the room) for the other side's.
 */
class LinkCodec(private val key: ByteArray, private val me: LinkRole) {
    fun encode(m: LinkMessage): ByteArray =
        LinkCrypto.seal(key, LinkCrypto.deflate(JSON.encodeToString(LinkMessage.serializer(), m).encodeToByteArray()), aad(me))

    /** null for anything not sealed by the other side with this pair's key (a stranger, an old pairing, damage, our own echo). */
    fun decode(bytes: ByteArray): LinkMessage? {
        val plain = LinkCrypto.open(key, bytes, aad(me.other)) ?: return null
        val json = LinkCrypto.inflate(plain, MAX_MESSAGE) ?: return null
        return runCatching { JSON.decodeFromString(LinkMessage.serializer(), json.decodeToString()) }.getOrNull()
    }

    companion object {
        private fun aad(from: LinkRole) = "RICK-LINK-1:${from.tag}".encodeToByteArray()
        const val MAX_MESSAGE = 512 * 1024
        val JSON = Json { ignoreUnknownKeys = true; classDiscriminator = "t" }
    }
}

/**
 * A message cut into frames that fit one sound burst: [msg id (2)][index][count][data].
 * Frames may arrive in any order and more than once.
 */
object LinkFrames {
    const val HEADER = 4
    const val SOUND_DATA = SoundModem.MAX_FRAME - HEADER
    /** Frame data over the local-network pipe (D135): up to 255 frames of this, well under [LanWire.MAX_PAYLOAD]. */
    const val WIDE_DATA = 2000

    fun split(msgId: Int, bytes: ByteArray, maxData: Int): List<ByteArray> {
        val count = maxOf(1, (bytes.size + maxData - 1) / maxData)
        require(count <= 255) { "message too long for the link: ${bytes.size} bytes" }
        return List(count) { i ->
            val part = bytes.copyOfRange(i * maxData, minOf(bytes.size, (i + 1) * maxData))
            byteArrayOf((msgId ushr 8).toByte(), msgId.toByte(), i.toByte(), count.toByte()) + part
        }
    }

    fun msgId(frame: ByteArray): Int = ((frame[0].toInt() and 0xff) shl 8) or (frame[1].toInt() and 0xff)
}

/**
 * Collects frames until a message is whole. A message is handed over once: a code still on the other
 * screen, or a burst heard twice, is not taken again.
 */
class FrameAssembler {
    private val parts = HashMap<Int, Array<ByteArray?>>()
    private val order = ArrayDeque<Int>()
    private val done = ArrayDeque<Int>()

    /** The whole message (id to bytes) once its last missing frame arrives; null otherwise. */
    fun feed(frame: ByteArray): Pair<Int, ByteArray>? {
        if (frame.size < LinkFrames.HEADER) return null
        val id = LinkFrames.msgId(frame)
        if (id in done) return null
        val idx = frame[2].toInt() and 0xff
        val count = frame[3].toInt() and 0xff
        if (count == 0 || idx >= count) return null
        val slots = parts.getOrPut(id) {
            order.addLast(id)
            if (order.size > 8) parts.remove(order.removeFirst())
            arrayOfNulls(count)
        }
        if (slots.size != count) return null
        slots[idx] = frame.copyOfRange(LinkFrames.HEADER, frame.size)
        if (slots.any { it == null }) return null
        parts.remove(id); order.remove(id)
        done.addLast(id)
        if (done.size > 32) done.removeFirst()
        return id to slots.fold(ByteArray(0)) { acc, b -> acc + b!! }
    }

    /** Frame numbers of [msgId] still missing (empty when unknown or complete). */
    fun missing(msgId: Int): List<Int> = parts[msgId]?.withIndex()?.filter { it.value == null }?.map { it.index }.orEmpty()

    /** How many frames of [msgId] are here and how many there are (null when none arrived yet). */
    fun progress(msgId: Int): Pair<Int, Int>? = parts[msgId]?.let { s -> s.count { it != null } to s.size }
}

/**
 * Pairing by sound (D58). The key is never played: the PC plays its public key, the phone answers with
 * its own, and each computes the same secret (ECDH P-256). Someone listening in the room learns nothing
 * useful; both screens show the same 4-digit check code, so a third device answering instead would show.
 */
object LinkPairing {
    private val MAGIC = "RKP1".encodeToByteArray()
    private const val OFFER: Byte = 1
    private const val REPLY: Byte = 2
    const val KEY_BYTES = 32

    class Heard(val offer: Boolean, val publicKey: ByteArray, val name: String)

    fun offer(publicKey: ByteArray, name: String) = pack(OFFER, publicKey, name)
    fun reply(publicKey: ByteArray, name: String) = pack(REPLY, publicKey, name)

    private fun pack(type: Byte, pub: ByteArray, name: String): ByteArray {
        require(pub.size < 256)
        return MAGIC + byteArrayOf(type, pub.size.toByte()) + pub + name.take(24).encodeToByteArray()
    }

    /** A pairing message, or null for anything else. */
    fun read(bytes: ByteArray): Heard? {
        if (bytes.size < MAGIC.size + 2 || !bytes.copyOf(MAGIC.size).contentEquals(MAGIC)) return null
        val type = bytes[MAGIC.size]
        if (type != OFFER && type != REPLY) return null
        val n = bytes[MAGIC.size + 1].toInt() and 0xff
        val start = MAGIC.size + 2
        if (n == 0 || bytes.size < start + n) return null
        return Heard(type == OFFER, bytes.copyOfRange(start, start + n), bytes.copyOfRange(start + n, bytes.size).decodeToString())
    }

    /** The pair's key from the agreed secret and both public keys (offer first). */
    fun key(secret: ByteArray, offerKey: ByteArray, replyKey: ByteArray): ByteArray =
        LinkCrypto.sha256("RICK-LINK-PAIR-1".encodeToByteArray() + secret + offerKey + replyKey)

    /** The 4-digit code both screens show. */
    fun checkCode(key: ByteArray): String {
        val h = LinkCrypto.sha256("RICK-LINK-CODE".encodeToByteArray() + key)
        val n = ((h[0].toInt() and 0xff) shl 8 or (h[1].toInt() and 0xff)) % 10_000
        return n.toString().padStart(4, '0')
    }
}

/** This device's side of the pair, kept with the encrypted files. */
@Serializable
data class LinkState(
    /** The shared key (Base64); null = not linked. */
    val key: String? = null,
    /** True once the other side proved it holds the key (the PC heard the phone's hello). */
    val confirmed: Boolean = false,
    val peerName: String = "",
    /** This side's clock at the last sync the other side confirmed: changes after it are sent next time. */
    val sentUpTo: Long = 0,
    /** The other side's clock in its last sync, sent back as its confirmation. */
    val peerNow: Long = 0,
    /** Memory facts deleted here (normalized text → when), so a sync does not bring them back. */
    val factsGone: Map<String, Long> = emptyMap(),
    val nextMsg: Int = 1,
    /** How many times the two have talked, and when last (the greeting depends on it). */
    val talks: Int = 0,
    val lastTalkAt: Long = 0,
)

class LinkStateStore(private val store: TextStore) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    var state: LinkState = store.read(FILE)?.let { runCatching { json.decodeFromString(LinkState.serializer(), it) }.getOrNull() } ?: LinkState()
        private set

    fun update(f: (LinkState) -> LinkState): LinkState {
        state = f(state)
        store.write(FILE, json.encodeToString(LinkState.serializer(), state))
        return state
    }

    @OptIn(ExperimentalEncodingApi::class)
    fun key(): ByteArray? = state.key?.let { runCatching { Base64.decode(it) }.getOrNull() }?.takeIf { it.size == LinkPairing.KEY_BYTES }

    @OptIn(ExperimentalEncodingApi::class)
    fun setKey(key: ByteArray, peer: String, confirmed: Boolean) =
        update { LinkState(key = Base64.encode(key), confirmed = confirmed, peerName = peer, factsGone = it.factsGone, nextMsg = it.nextMsg) }

    /** Cuts the link: the key is gone, nothing from the other side is accepted any more. */
    fun forget() = update { LinkState(factsGone = it.factsGone, nextMsg = it.nextMsg) }

    /** A talk began at [now]: how many there were before, and how long since the last (null: the first). */
    fun noteTalk(now: Long): Pair<Int, Long?> {
        val before = state
        update { it.copy(talks = it.talks + 1, lastTalkAt = now) }
        return before.talks to (if (before.lastTalkAt > 0) now - before.lastTalkAt else null)
    }

    fun takeMsgId(): Int {
        val id = state.nextMsg
        update { it.copy(nextMsg = if (id >= 65_000) 1 else id + 1) }
        return id
    }

    fun factGone(key: String, at: Long) = update { s ->
        val m = (s.factsGone + (key to at)).entries.sortedByDescending { it.value }.take(MAX_GONE).associate { it.key to it.value }
        s.copy(factsGone = m)
    }

    /** "Geri al": the fact is here again, so the other device must not be told to delete it. */
    fun factBack(key: String) = update { s -> s.copy(factsGone = s.factsGone - key) }

    companion object {
        const val FILE = "link.json"
        const val MAX_GONE = 500
    }
}
