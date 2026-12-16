package io.github.ahmetdurmus1218.jarvis.core.link

/**
 * The phone ↔ PC link over a hotspot or home Wi-Fi (D135). The same sealed link frames as over sound
 * ([LinkEndpoint]), only carried by a byte stream instead of tones: no beeps, no lost parts, ~1000× faster.
 *
 * Nothing here opens a connection. On the phone Kapı (the only part with network access) finds the PC on
 * the local network and hands Rick a local pipe; on the PC Rick listens. This file only says what goes
 * through the pipe:
 *
 * - Records: `type (1) · length (2, big-endian) · payload`.
 * - The phone opens with [challenge] (16 random bytes); the PC answers with [proof]: the bytes sealed with
 *   the pairing key. Only the paired PC can answer, so the phone never talks to a stranger that happens
 *   to listen on the same port. Every frame after that is sealed with the key anyway ([LinkCodec]).
 * - [PING] / [PONG] every few seconds tell both that the other is still there.
 */
object LanWire {
    /** TCP and UDP port on the PC (local network only; the Windows rule allows it from the local subnet). */
    const val PORT = 47313

    const val CHALLENGE: Int = 1
    const val PROOF: Int = 2
    const val FRAME: Int = 3
    const val PING: Int = 4
    const val PONG: Int = 5

    /** No record is longer than this: link frames are small; anything bigger is not Rick and ends the pipe. */
    const val MAX_PAYLOAD = 4096
    const val NONCE = 16

    /** What the phone (Kapı) broadcasts to find the PC, and what the PC answers. No secret in either. */
    val PROBE: ByteArray = "RICK-LAN-PROBE-1".encodeToByteArray()
    val HERE: ByteArray = "RICK-LAN-HERE-1".encodeToByteArray()

    private val AAD = "RICK-LAN-1".encodeToByteArray()

    fun record(type: Int, payload: ByteArray = ByteArray(0)): ByteArray {
        require(payload.size <= MAX_PAYLOAD) { "record too long: ${payload.size}" }
        return byteArrayOf(type.toByte(), (payload.size ushr 8).toByte(), payload.size.toByte()) + payload
    }

    fun challenge(nonce: ByteArray): ByteArray = record(CHALLENGE, nonce)

    /** (PC) The answer to the phone's [nonce]: only the holder of [key] can make it. */
    fun proof(key: ByteArray, nonce: ByteArray): ByteArray = record(PROOF, LinkCrypto.seal(key, nonce, AAD))

    /** (phone) True when [sealed] is the PC's answer to our [nonce] with our [key]. */
    fun proves(key: ByteArray, nonce: ByteArray, sealed: ByteArray): Boolean =
        LinkCrypto.open(key, sealed, AAD)?.contentEquals(nonce) == true

    fun isProbe(datagram: ByteArray): Boolean = datagram.contentEquals(PROBE)
    fun isHere(datagram: ByteArray): Boolean = datagram.contentEquals(HERE)

    /** One record taken from the stream. */
    class Record(val type: Int, val payload: ByteArray)

    /**
     * Cuts the incoming stream into records, however the bytes arrive (one at a time, several records at
     * once). [feed] throws on a record longer than [MAX_PAYLOAD]: whoever sent it is not Rick.
     */
    class Reader {
        private var buf = ByteArray(0)

        fun feed(bytes: ByteArray, n: Int = bytes.size): List<Record> {
            buf += bytes.copyOf(n)
            val out = ArrayList<Record>()
            while (buf.size >= 3) {
                val len = ((buf[1].toInt() and 0xff) shl 8) or (buf[2].toInt() and 0xff)
                if (len > MAX_PAYLOAD) throw IllegalArgumentException("record too long: $len")
                if (buf.size < 3 + len) break
                out += Record(buf[0].toInt() and 0xff, buf.copyOfRange(3, 3 + len))
                buf = buf.copyOfRange(3 + len, buf.size)
            }
            return out
        }
    }

    /**
     * IPv4 addresses Kapı may connect to: private ranges only (10/8, 172.16/12, 192.168/16), never the
     * internet. [text] is a dotted address; null when it is not one.
     */
    fun privateIpv4(text: String): IntArray? {
        val parts = text.trim().split('.')
        if (parts.size != 4) return null
        val b = IntArray(4) { i -> parts[i].toIntOrNull()?.takeIf { it in 0..255 && parts[i].length in 1..3 } ?: return null }
        val ok = b[0] == 10 || (b[0] == 172 && b[1] in 16..31) || (b[0] == 192 && b[1] == 168)
        if (!ok || b[3] == 0 || b[3] == 255) return null
        return b
    }

    /** True when [a] and [b] are in the same network of [prefix] bits (the phone's own network). */
    fun sameNetwork(a: IntArray, b: IntArray, prefix: Int): Boolean {
        val p = prefix.coerceIn(8, 32)
        fun bits(x: IntArray) = (x[0].toLong() shl 24) or (x[1].toLong() shl 16) or (x[2].toLong() shl 8) or x[3].toLong()
        val mask = (0xffffffffL shl (32 - p)) and 0xffffffffL
        return bits(a) and mask == bits(b) and mask
    }
}
