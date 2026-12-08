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

/** What the phone and the PC say to each other (D58). Always sealed with the pair's key. */
@Serializable
sealed class LinkMessage {
    /** The phone has read the pairing code: "it is me" (proves it holds the key). */
    @Serializable @SerialName("hello")
    data class Hello(val name: String) : LinkMessage()

    /** The other side cut the link. */
    @Serializable @SerialName("bye")
    data object Bye : LinkMessage()

    /** The phone asks the PC's model. */
    @Serializable @SerialName("ask")
    data class Ask(val id: Int, val question: String) : LinkMessage()

    /** The PC's answer to [Ask] [id]. */
    @Serializable @SerialName("answer")
    data class Answer(val id: Int, val text: String, val detail: String? = null) : LinkMessage()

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
    ) : LinkMessage()
}

/** Seals messages with the pair's key: JSON → deflate → AES-GCM. */
class LinkCodec(private val key: ByteArray) {
    fun encode(m: LinkMessage): ByteArray =
        LinkCrypto.seal(key, LinkCrypto.deflate(JSON.encodeToString(LinkMessage.serializer(), m).encodeToByteArray()), AAD)

    /** null for anything not sealed with this pair's key (another phone, a stranger's code, damage). */
    fun decode(bytes: ByteArray): LinkMessage? {
        val plain = LinkCrypto.open(key, bytes, AAD) ?: return null
        val json = LinkCrypto.inflate(plain, MAX_MESSAGE) ?: return null
        return runCatching { JSON.decodeFromString(LinkMessage.serializer(), json.decodeToString()) }.getOrNull()
    }

    companion object {
        private val AAD = "RICK-LINK-1".encodeToByteArray()
        const val MAX_MESSAGE = 512 * 1024
        val JSON = Json { ignoreUnknownKeys = true; classDiscriminator = "t" }
    }
}

/**
 * A message cut into frames that fit one sound burst or one QR code: [msg id (2)][index][count][data].
 * Frames may arrive in any order and more than once.
 */
object LinkFrames {
    const val HEADER = 4
    const val SOUND_DATA = SoundModem.MAX_FRAME - HEADER
    const val QR_DATA = 400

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

/** QR codes carry text: frames and the pairing code are written in Base64 behind a short tag. */
@OptIn(ExperimentalEncodingApi::class)
object LinkQr {
    private const val FRAME = "RK1:"
    private const val PAIR = "RICKPAIR1:"

    fun frame(bytes: ByteArray): String = FRAME + Base64.encode(bytes)
    fun readFrame(text: String): ByteArray? =
        text.takeIf { it.startsWith(FRAME) }?.let { runCatching { Base64.decode(it.removePrefix(FRAME)) }.getOrNull() }

    /** The pairing code the PC shows: the new key and the PC's name. */
    fun pairing(key: ByteArray, name: String): String = PAIR + Base64.encode(key + name.take(40).encodeToByteArray())
    fun readPairing(text: String): Pair<ByteArray, String>? {
        if (!text.startsWith(PAIR)) return null
        val b = runCatching { Base64.decode(text.removePrefix(PAIR)) }.getOrNull() ?: return null
        if (b.size < KEY_BYTES) return null
        return b.copyOf(KEY_BYTES) to b.copyOfRange(KEY_BYTES, b.size).decodeToString()
    }

    const val KEY_BYTES = 32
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
    fun key(): ByteArray? = state.key?.let { runCatching { Base64.decode(it) }.getOrNull() }?.takeIf { it.size == LinkQr.KEY_BYTES }

    @OptIn(ExperimentalEncodingApi::class)
    fun setKey(key: ByteArray, peer: String, confirmed: Boolean) =
        update { LinkState(key = Base64.encode(key), confirmed = confirmed, peerName = peer, factsGone = it.factsGone, nextMsg = it.nextMsg) }

    /** Cuts the link: the key is gone, nothing from the other side is accepted any more. */
    fun forget() = update { LinkState(factsGone = it.factsGone, nextMsg = it.nextMsg) }

    fun takeMsgId(): Int {
        val id = state.nextMsg
        update { it.copy(nextMsg = if (id >= 65_000) 1 else id + 1) }
        return id
    }

    fun factGone(key: String, at: Long) = update { s ->
        val m = (s.factsGone + (key to at)).entries.sortedByDescending { it.value }.take(MAX_GONE).associate { it.key to it.value }
        s.copy(factsGone = m)
    }

    companion object {
        const val FILE = "link.json"
        const val MAX_GONE = 500
    }
}
