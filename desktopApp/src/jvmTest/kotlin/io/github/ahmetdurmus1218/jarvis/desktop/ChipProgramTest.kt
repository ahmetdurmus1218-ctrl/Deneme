package io.github.ahmetdurmus1218.jarvis.desktop

import io.github.ahmetdurmus1218.jarvis.core.llm.ChatMessage
import io.github.ahmetdurmus1218.jarvis.core.llm.ChipBrain
import io.github.ahmetdurmus1218.jarvis.core.llm.ChipHost
import io.github.ahmetdurmus1218.jarvis.core.llm.ChipLink
import io.github.ahmetdurmus1218.jarvis.core.llm.ChipWithHelper
import io.github.ahmetdurmus1218.jarvis.core.llm.GenerationConfig
import io.github.ahmetdurmus1218.jarvis.core.llm.LlmEngine
import io.github.ahmetdurmus1218.jarvis.core.llm.Qwen4Words
import io.github.ahmetdurmus1218.jarvis.core.llm.Role
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.IOException
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.channels.Channels
import java.nio.channels.SocketChannel
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The phone's chip brain (D169) with a real program at the other end of a socket file. It lives here because :core may not name a socket, even in a test. */
class ChipProgramTest {
    private companion object {
        /** Every byte is a word: enough to go from text to numbers and back. */
        val LIST: ByteArray = (0..255).joinToString("") { "${Base64.getEncoder().encodeToString(byteArrayOf(it.toByte()))} $it\n" }.encodeToByteArray()
        val WORDS = Qwen4Words.parse(LIST)
        const val END = Qwen4Words.IM_END
        fun n(text: String) = WORDS.encode(text).joinToString(" ")
    }

    private val quick = GenerationConfig(maxTokens = 300, thinking = false)
    private fun system(s: String) = ChatMessage(Role.SYSTEM, s)
    private fun user(s: String) = ChatMessage(Role.USER, s)
    private fun rick(s: String) = ChatMessage(Role.ASSISTANT, s)

    private object Usual : LlmEngine {
        override val id = "Gemma"
        override val brainId = "gemma"
        override fun stream(messages: List<ChatMessage>, config: GenerationConfig): Flow<String> = flowOf("Gemma'dan")
    }

    /** With the real channel and keeper and a toy model (androidApp/src/chiptest/toy.cpp); CI builds it and names it in CHIP_TOY. */
    @Test
    fun theStandInProgram() = runBlocking<Unit> {
        val toy = System.getenv("CHIP_TOY")?.let(::File) ?: return@runBlocking
        val dir = kotlin.io.path.createTempDirectory("chip").toFile()
        val own = File(dir, "own").apply { mkdirs() }
        File(dir, "toy.words").writeText("${n("Merhaba")} $END\n${n("bir ")} slow slow slow slow slow slow ${n("iki")} $END\n${n("üç")} $END\ncrash\n${n("beş")} $END\n")
        val host = object : ChipHost {
            var program: Process? = null
            override fun words() = LIST
            override fun stop() { program?.let { it.outputStream.close(); if (!it.waitFor(3, TimeUnit.SECONDS)) it.destroyForcibly() }; program = null }
            override fun connect(): ChipLink {
                val door = File(own, "door")
                if (program?.isAlive != true) {
                    program = ProcessBuilder(toy.path, "g", "256", "1250", "serve", door.path).directory(dir).redirectErrorStream(true)
                        .redirectOutput(File(dir, "log")).apply { environment().putAll(mapOf("KEEP" to "1", "IDLE" to "600", "CONTEXT" to "16384", "SECRET" to "s", "OWN" to own.path, "LIFE" to "0")) }.start()
                }
                var channel: SocketChannel? = null
                for (i in 0 until 200) {
                    channel = runCatching { SocketChannel.open(StandardProtocolFamily.UNIX).also { c -> runCatching { c.connect(UnixDomainSocketAddress.of(door.path)) }.onFailure { c.close(); throw it } } }.getOrNull()
                    if (channel != null) break
                    Thread.sleep(25)
                }
                val c = channel ?: throw IOException("no door")
                val input = Channels.newInputStream(c).bufferedReader()
                val output = Channels.newOutputStream(c)
                output.write("ENGINE1 s\n".toByteArray())
                check(input.readLine().startsWith("HELLO"))
                return object : ChipLink {
                    override fun send(line: String) { output.write("$line\n".toByteArray()) }
                    override fun line(): String? = input.readLine()
                    override fun close() = c.close()
                }
            }
        }
        try {
            val b = ChipBrain("Qwen4 35B", "chip", host, stallMs = 20_000)
            val chat = mutableListOf(system("Sen Rick'sin"), user("Selam"))
            assertEquals("Merhaba", b.stream(chat, quick).toList().joinToString(""))
            var heard = ""
            val job = launch { b.stream(chat + rick("Merhaba") + user("say"), quick).collect { heard += it } }
            while ("bir " !in heard) delay(5)
            job.cancelAndJoin()
            assertFalse("iki" in heard)
            assertEquals("üç", b.stream(chat + user("devam"), quick).toList().joinToString(""))
            // It falls over: the usual brain answers, and the program answers again after that.
            val both = ChipWithHelper(b, { Usual }, {})
            assertEquals("Gemma'dan", both.stream(chat + user("çök"), quick).toList().joinToString(""))
            assertEquals("beş", both.stream(chat + user("yine"), quick).toList().joinToString(""))
            assertTrue(b.releaseIfIdle(0))
            assertEquals(null, host.program)
        } finally {
            host.stop()
            dir.deleteRecursively()
        }
    }
}
