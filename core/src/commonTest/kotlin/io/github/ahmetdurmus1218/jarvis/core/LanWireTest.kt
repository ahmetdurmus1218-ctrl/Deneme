package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.knowledge.TextStore
import io.github.ahmetdurmus1218.jarvis.core.link.LanWire
import io.github.ahmetdurmus1218.jarvis.core.link.LinkCrypto
import io.github.ahmetdurmus1218.jarvis.core.link.LinkEndpoint
import io.github.ahmetdurmus1218.jarvis.core.link.LinkFrames
import io.github.ahmetdurmus1218.jarvis.core.link.LinkRole
import io.github.ahmetdurmus1218.jarvis.core.link.LinkStateStore
import io.github.ahmetdurmus1218.jarvis.core.link.LinkSync
import io.github.ahmetdurmus1218.jarvis.core.link.SyncedMemoryStore
import io.github.ahmetdurmus1218.jarvis.core.memory.InMemoryMemoryStore
import io.github.ahmetdurmus1218.jarvis.core.todo.TodoList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The phone ↔ PC link over a hotspot / Wi-Fi (D135): what goes through the pipe, and who may be reached. */
class LanWireTest {
    @Test
    fun recordsComeOutWholeHoweverTheBytesArrive() {
        val a = LanWire.record(LanWire.FRAME, ByteArray(300) { it.toByte() })
        val b = LanWire.record(LanWire.PING)
        val c = LanWire.challenge(ByteArray(LanWire.NONCE) { 7 })
        val stream = a + b + c
        // One byte at a time.
        val r1 = LanWire.Reader()
        val got = stream.flatMap { r1.feed(byteArrayOf(it)) }
        assertEquals(listOf(LanWire.FRAME, LanWire.PING, LanWire.CHALLENGE), got.map { it.type })
        assertContentEquals(ByteArray(300) { it.toByte() }, got[0].payload)
        assertEquals(0, got[1].payload.size)
        // All at once.
        assertEquals(3, LanWire.Reader().feed(stream).size)
        // Too long: not Rick.
        assertFailsWith<IllegalArgumentException> { LanWire.Reader().feed(byteArrayOf(3, 0x7f, 0x7f)) }
        assertFailsWith<IllegalArgumentException> { LanWire.record(LanWire.FRAME, ByteArray(LanWire.MAX_PAYLOAD + 1)) }
    }

    @Test
    fun onlyTheHolderOfTheKeyCanAnswerTheChallenge() {
        val key = LinkCrypto.randomBytes(32)
        val nonce = LinkCrypto.randomBytes(LanWire.NONCE)
        val proof = LanWire.Reader().feed(LanWire.proof(key, nonce)).single()
        assertEquals(LanWire.PROOF, proof.type)
        assertTrue(LanWire.proves(key, nonce, proof.payload))
        assertFalse(LanWire.proves(LinkCrypto.randomBytes(32), nonce, proof.payload), "another key")
        assertFalse(LanWire.proves(key, LinkCrypto.randomBytes(LanWire.NONCE), proof.payload), "an old answer to another challenge")
        val stranger = LanWire.Reader().feed(LanWire.proof(LinkCrypto.randomBytes(32), nonce)).single()
        assertFalse(LanWire.proves(key, nonce, stranger.payload))
    }

    @Test
    fun kapiReachesOnlyPrivateAddressesOnThePhonesOwnNetwork() {
        for (ok in listOf("192.168.43.12", "10.0.0.5", "172.16.1.2", "172.31.255.254")) assertNotNull(LanWire.privateIpv4(ok), ok)
        for (bad in listOf("8.8.8.8", "172.32.0.1", "192.169.1.1", "100.64.0.1", "127.0.0.1", "192.168.1.0", "192.168.1.255",
            "192.168.1", "192.168.1.1.1", "192.168.01x.1", "huggingface.co", "", "::1", "192.168.1.256")) {
            assertNull(LanWire.privateIpv4(bad), bad)
        }
        val phone = LanWire.privateIpv4("192.168.43.1")!!
        assertTrue(LanWire.sameNetwork(phone, LanWire.privateIpv4("192.168.43.200")!!, 24))
        assertFalse(LanWire.sameNetwork(phone, LanWire.privateIpv4("192.168.44.2")!!, 24))
        assertTrue(LanWire.sameNetwork(phone, LanWire.privateIpv4("192.168.44.2")!!, 16))
        assertFalse(LanWire.sameNetwork(phone, LanWire.privateIpv4("10.0.0.2")!!, 8))
    }

    @Test
    fun probesCarryNoSecret() {
        assertTrue(LanWire.isProbe(LanWire.PROBE.copyOf()))
        assertTrue(LanWire.isHere(LanWire.HERE.copyOf()))
        assertFalse(LanWire.isProbe(LanWire.HERE))
        assertFalse(LanWire.isHere("RICK".encodeToByteArray()))
    }

    private class Mem : TextStore {
        val m = HashMap<String, String>()
        override fun read(name: String) = m[name]
        override fun write(name: String, text: String) { m[name] = text }
    }

    private class Side {
        val files = Mem()
        val state = LinkStateStore(files)
        val memory = SyncedMemoryStore(InMemoryMemoryStore { 1_000L }, state) { 1_000L }
        val sync = LinkSync(memory, TodoList(files) { 1_000L }, state) { 1_000L }
    }

    @Test
    fun overThePipeAnAnswerGoesWholeInBigFrames() = runTest {
        val key = LinkCrypto.randomBytes(32)
        val pcSide = Side().apply { state.setKey(key, "Telefon", confirmed = true) }
        val phoneSide = Side().apply { state.setKey(key, "PC", confirmed = true) }
        val pc = LinkEndpoint(LinkRole.PC, pcSide.state, pcSide.sync) { "PC" }
        val phone = LinkEndpoint(LinkRole.PHONE, phoneSide.state, phoneSide.sync) { "Telefon" }
        val long = "Uzun bir cevap cümlesi, farklı kelimelerle: ".repeat(1) + (1..400).joinToString(" ") { "kelime$it" }
        assertTrue(long.length > LinkEndpoint.MAX_ANSWER)

        val (id, ask) = phone.ask("Bana uzun anlat", wide = true)!!
        val asked = ask.frames.map { pc.onFrame(it, wide = true) }.mapNotNull { it.event }.single()
        assertIs<LinkEndpoint.Event.Ask>(asked)

        val wide = pc.answer(id, long, null, wide = true)!!
        assertTrue(wide.frames.all { it.size <= LinkFrames.HEADER + LinkFrames.WIDE_DATA })
        assertTrue(wide.frames.all { it.size + 3 <= LanWire.MAX_PAYLOAD + 3 })
        val heard = wide.frames.map { phone.onFrame(it, wide = true) }.mapNotNull { it.event }.filterIsInstance<LinkEndpoint.Event.Answer>().single()
        assertEquals(long, heard.text, "the whole answer, not cut for sound")

        // Over sound the same answer is still kept short.
        val (id2, _) = phone.ask("Kısa anlat")!!
        val short = pc.answer(id2, long, null)!!
        assertTrue(short.frames.size > wide.frames.size, "sound frames are small")
        val heard2 = short.frames.map { phone.onFrame(it) }.mapNotNull { it.event }.filterIsInstance<LinkEndpoint.Event.Answer>().single()
        assertEquals(LinkEndpoint.MAX_ANSWER, heard2.text.length)
        assertContentEquals(key, phone.key())
    }
}
