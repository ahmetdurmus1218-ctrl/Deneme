package io.github.ahmetdurmus1218.jarvis.desktop.link

import io.github.ahmetdurmus1218.jarvis.core.knowledge.TextStore
import io.github.ahmetdurmus1218.jarvis.core.link.LanWire
import io.github.ahmetdurmus1218.jarvis.core.link.LinkCrypto
import io.github.ahmetdurmus1218.jarvis.core.link.LinkEndpoint
import io.github.ahmetdurmus1218.jarvis.core.link.LinkRole
import io.github.ahmetdurmus1218.jarvis.core.link.LinkStateStore
import io.github.ahmetdurmus1218.jarvis.core.link.LinkSync
import io.github.ahmetdurmus1218.jarvis.core.link.SyncedMemoryStore
import io.github.ahmetdurmus1218.jarvis.core.memory.InMemoryMemoryStore
import io.github.ahmetdurmus1218.jarvis.core.netlog.NetworkEvent
import io.github.ahmetdurmus1218.jarvis.core.todo.TodoList
import io.github.ahmetdurmus1218.jarvis.ui.LanDialer
import io.github.ahmetdurmus1218.jarvis.ui.LanPipe
import io.github.ahmetdurmus1218.jarvis.ui.LanProblem
import io.github.ahmetdurmus1218.jarvis.ui.LinkHub
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Collections
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The phone ↔ PC link over a real local connection (D135): the PC's listener, a phone whose "Kapı" is a
 * plain socket to this machine, and the two LinkHubs between them.
 */
class LanLinkTest {
    private class Mem : TextStore {
        val m = HashMap<String, String>()
        override fun read(name: String) = m[name]
        override fun write(name: String, text: String) { m[name] = text }
    }

    private class Side(role: LinkRole, key: ByteArray?) {
        val files = Mem()
        val state = LinkStateStore(files).apply { key?.let { setKey(it, if (role == LinkRole.PC) "Telefon" else "PC", confirmed = true) } }
        val memory = SyncedMemoryStore(InMemoryMemoryStore { 1_000L }, state) { 1_000L }
        val sync = LinkSync(memory, TodoList(files) { 1_000L }, state) { 1_000L }
        val link = LinkEndpoint(role, state, sync) { if (role == LinkRole.PC) "Masaüstü" else "Telefon" }
    }

    /** A plain socket standing in for Kapı's pipe. */
    private class SocketPipe(private val s: Socket) : LanPipe {
        override val peer: String = s.inetAddress.hostAddress
        override suspend fun read(buf: ByteArray): Int = withContext(Dispatchers.IO) { runCatching { s.getInputStream().read(buf) }.getOrDefault(-1) }
        override suspend fun write(bytes: ByteArray) = withContext(Dispatchers.IO) { s.getOutputStream().write(bytes); s.getOutputStream().flush() }
        override fun close() { runCatching { s.close() } }
    }

    private class LoopbackKapi(private val port: () -> Int) : LanDialer {
        override suspend fun problem(): LanProblem? = null
        override suspend fun find(): List<String> = listOf("127.0.0.1")
        override suspend fun open(host: String): LanPipe? = withContext(Dispatchers.IO) {
            runCatching { SocketPipe(Socket().apply { connect(InetSocketAddress(host, port()), 3_000) }) }.getOrNull()
        }
    }

    private suspend fun until(ms: Long = 20_000, what: () -> Boolean) {
        withTimeout(ms) { while (!what()) delay(50) }
    }

    @Test
    fun aQuestionGoesOverThePipeAndTheWholeAnswerComesBack() = runBlocking {
        val key = LinkCrypto.randomBytes(32)
        val pc = Side(LinkRole.PC, key)
        val phone = Side(LinkRole.PHONE, key)
        val lan = DesktopLan(port = 0)
        val long = (1..500).joinToString(" ") { "cevap$it" }
        val pcLog = Collections.synchronizedList(mutableListOf<NetworkEvent>())
        val phoneLog = Collections.synchronizedList(mutableListOf<NetworkEvent>())
        val answer = CompletableDeferred<Pair<String, String>>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val pcHub = LinkHub(pc.link, { true }, null, lan, answerer = { q -> "Soru: $q. $long" to "ayrıntı" }, onAnswer = { _, _, _, _ -> }, log = { pcLog += it })
            pcHub.start(scope)
            until { pcHub.state.value.note.contains("bekliyorum") }
            val phoneHub = LinkHub(phone.link, { true }, LoopbackKapi { lan.boundPort }, null, answerer = { "" to null },
                onAnswer = { q, text, _, from -> answer.complete(q to "$from|$text") }, log = { phoneLog += it })
            phoneHub.start(scope)
            until { phoneHub.up && pcHub.up }
            until { phoneHub.state.value.up && phoneHub.state.value.note.contains("bağlı") }

            assertTrue(phoneHub.ask("Uzayda kaç gezegen var?"))
            val (q, got) = withTimeout(20_000) { answer.await() }
            assertEquals("Uzayda kaç gezegen var?", q)
            assertTrue(got.startsWith("PC|Soru: Uzayda kaç gezegen var?"), got.take(80))
            assertTrue(got.endsWith("cevap500"), "the whole answer, longer than a sound answer may be")
            assertEquals("Uzayda kaç gezegen var?", pcHub.lastQa.value?.first)
            assertTrue(phoneLog.any { it.host == "127.0.0.1" && it.result == "bağlandı" }, "the phone's network log names the PC")
            assertTrue(pcLog.any { it.result == "bağlandı" })
        } finally {
            scope.cancel()
            lan.stop()
        }
    }

    @Test
    fun aPhoneWithAnotherKeyIsNeverLinked() = runBlocking {
        val pc = Side(LinkRole.PC, LinkCrypto.randomBytes(32))
        val stranger = Side(LinkRole.PHONE, LinkCrypto.randomBytes(32))
        val lan = DesktopLan(port = 0)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val pcHub = LinkHub(pc.link, { true }, null, lan, answerer = { error("must not be asked") }, onAnswer = { _, _, _, _ -> }, log = {})
            pcHub.start(scope)
            until { pcHub.state.value.note.contains("bekliyorum") }
            val phoneHub = LinkHub(stranger.link, { true }, LoopbackKapi { lan.boundPort }, null, answerer = { "" to null }, onAnswer = { _, _, _, _ -> }, log = {})
            phoneHub.start(scope)
            until { phoneHub.state.value.note.contains("cevap vermedi") }
            assertFalse(phoneHub.up)
            assertFalse(pcHub.up)
            assertFalse(phoneHub.ask("Şifreleri söyle"), "no pipe: nothing is sent")
        } finally {
            scope.cancel()
            lan.stop()
        }
    }

    @Test
    fun thePcAnswersWhoIsThereOnlyWhilePaired() {
        val lan = DesktopLan(port = 0)
        var paired = false
        try {
            assertTrue(lan.start(answerProbes = { paired }) { it.close() })
            fun ask(): ByteArray? = DatagramSocket().use { s ->
                s.soTimeout = 700
                s.send(DatagramPacket(LanWire.PROBE, LanWire.PROBE.size, InetAddress.getLoopbackAddress(), lan.boundPort))
                val buf = ByteArray(64)
                val p = DatagramPacket(buf, buf.size)
                runCatching { s.receive(p); buf.copyOf(p.length) }.getOrNull()
            }
            assertNull(ask(), "not paired: silent")
            paired = true
            assertTrue(ask()?.let(LanWire::isHere) == true)
            assertTrue(DesktopLan.local(InetAddress.getByName("192.168.43.5")))
            assertFalse(DesktopLan.local(InetAddress.getByName("8.8.8.8")), "the internet is never let in")
        } finally {
            lan.stop()
        }
    }
}
