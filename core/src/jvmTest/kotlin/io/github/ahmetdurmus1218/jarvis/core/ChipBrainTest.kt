package io.github.ahmetdurmus1218.jarvis.core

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
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Rick's side of the chip's engine (D169): with an engine made of a few lines, and with the stand-in program where it was built. */
class ChipBrainTest {
    private companion object {
        /** Every byte is a word: enough to go from text to numbers and back. */
        val LIST: ByteArray = (0..255).joinToString("") { "${Base64.getEncoder().encodeToString(byteArrayOf(it.toByte()))} $it\n" }.encodeToByteArray()
        val WORDS = Qwen4Words.parse(LIST)
        const val END = Qwen4Words.IM_END
        const val THOUGHT = Qwen4Words.THINK_END
        fun n(text: String) = WORDS.encode(text).joinToString(" ")
    }

    /** An engine that answers each GEN with the next of [answers]: lines, "wait" (until STOP), or "gone". */
    private class Scripted(vararg answers: List<String>) : ChipHost {
        private val answers = ArrayDeque(answers.toList())
        val asked = mutableListOf<List<Int>>()
        val heads = mutableListOf<List<String>>()
        var starts = 0
        var stops = 0
        var stopsSaid = 0
        var refuse: String? = null
        val memory = mutableListOf<Boolean>()

        override fun words() = LIST
        override fun stop() { stops++ }
        override fun resident(inMemory: Boolean) { memory += inMemory }
        override fun connect(): ChipLink {
            refuse?.let { throw IOException(it) }
            starts++
            val out = LinkedBlockingQueue<String>()
            val stop = LinkedBlockingQueue<Unit>()
            return object : ChipLink {
                override fun close() { out.put("gone") }
                override fun line(): String? = out.take().takeIf { it != "gone" }
                override fun send(line: String) {
                    if (line == "STOP") { stopsSaid++; stop.put(Unit); return }
                    if (!line.startsWith("GEN ")) return
                    val parts = line.split(' ').drop(1)
                    heads += parts.takeWhile { '=' in it }
                    val numbers = parts.dropWhile { '=' in it }.map { it.toInt() }
                    asked += numbers
                    val say = answers.removeFirstOrNull() ?: listOf("DONE stop {}")
                    thread(isDaemon = true) {
                        for (l in say) when (l) {
                            "wait" -> { stop.poll(5, TimeUnit.SECONDS); out.put("DONE stopped {}") }
                            else -> out.put(l)
                        }
                    }
                }
            }
        }
    }

    private fun brain(host: ChipHost, stallMs: Long = 5_000) = ChipBrain("Qwen4 35B", "chip", host, stallMs = stallMs)
    private val quick = GenerationConfig(maxTokens = 300, thinking = false)
    private fun system(s: String) = ChatMessage(Role.SYSTEM, s)
    private fun user(s: String) = ChatMessage(Role.USER, s)
    private fun rick(s: String) = ChatMessage(Role.ASSISTANT, s)

    @Test
    fun theNextQuestionGoesOnFromTheSameNumbers() = runBlocking<Unit> {
        val host = Scripted(
            listOf("LOAD 0 15", "LOAD 1 15", "READ 0 90", "READ 90 90", "WORDS ${n("Mer")}", "WORDS ${n("haba")} $END", "DONE stop {}"),
            listOf("READ 90 120", "WORDS ${n("İyiyim")} $END", "DONE stop {}"),
        )
        val b = brain(host)
        assertEquals("Merhaba", b.stream(listOf(system("Sen Rick'sin"), user("Selam")), quick).toList().joinToString(""))
        assertTrue(b.inMemory)
        assertEquals("İyiyim", b.stream(listOf(system("Sen Rick'sin"), user("Selam"), rick("Merhaba"), user("Nasılsın?")), quick).toList().joinToString(""))
        val (first, second) = host.asked.map { it.drop(2) }
        assertEquals(1, host.starts)
        assertEquals(300, host.asked[0][0])
        // What was read and written before stands unchanged in front of the new question.
        val before = first + WORDS.encode("Merhaba").toList() + END + WORDS.encode("\n").toList()
        assertEquals(before, second.take(before.size))
        assertTrue(second.size > before.size)
        // The fixed instructions are marked as the same in every chat.
        assertTrue(host.asked[0][1] in 30 until first.size)
        assertEquals(listOf("t=0.60", "p=0.8", "k=20"), host.heads[0])
    }

    @Test
    fun anotherChatBeginsAnew() = runBlocking<Unit> {
        val host = Scripted(listOf("WORDS ${n("a")} $END", "DONE stop {}"), listOf("WORDS ${n("b")} $END", "DONE stop {}"))
        val b = brain(host)
        b.stream(listOf(system("S"), user("bir")), quick).toList()
        b.stream(listOf(system("S"), user("iki")), quick).toList()
        assertFalse(WORDS.decode(host.asked[1].drop(2).toIntArray()).contains("bir"))
    }

    @Test
    fun thinkingThatTakesTooLongIsEnded() = runBlocking<Unit> {
        val host = Scripted(
            listOf("WORDS ${n("abcdefgh")}", "WORDS ${n("ij")}", "wait"),
            listOf("WORDS ${n("Yanıt")} $END", "DONE stop {}"),
        )
        val text = brain(host).stream(listOf(user("zor")), GenerationConfig(maxTokens = 400, thinking = true, thinkBudget = 8)).toList().joinToString("")
        assertEquals("Yanıt", text)
        assertEquals(1, host.stopsSaid)
        val again = host.asked[1].drop(2)
        assertEquals(host.asked[0].drop(2) + WORDS.encode("abcdefghij").toList() + THOUGHT, again)
        assertTrue(host.asked[1][0] >= 390, "the thoughts count: ${host.asked[1][0]}")
    }

    @Test
    fun aModelThatOnlyThoughtStillAnswers() = runBlocking<Unit> {
        val host = Scripted(listOf("WORDS ${n("abc")}", "DONE length {}"), listOf("WORDS ${n("Son")} $END", "DONE stop {}"))
        assertEquals("Son", brain(host).stream(listOf(user("zor")), GenerationConfig(maxTokens = 3, thinking = true)).toList().joinToString(""))
        assertEquals(ChipBrain.ANSWER_LEAST, host.asked[1][0])
    }

    @Test
    fun stoppingLeavesItReadyForTheNextQuestion() = runBlocking<Unit> {
        val host = Scripted(listOf("WORDS ${n("uzun")}", "wait"), listOf("WORDS ${n("tamam")} $END", "DONE stop {}"))
        val b = brain(host)
        var heard = ""
        val job = launch { b.stream(listOf(user("anlat")), quick).collect { heard += it } }
        while (heard.isEmpty()) delay(5)
        job.cancelAndJoin()
        assertEquals(1, host.stopsSaid)
        assertEquals("tamam", b.stream(listOf(user("kısa")), quick).toList().joinToString(""))
        assertEquals(1, host.starts, "the program was not started again")
    }

    @Test
    fun instructionsAreReadAhead() = runBlocking<Unit> {
        val host = Scripted(listOf("READ 5 50", "WORDS 5", "DONE length {}"), listOf("WORDS ${n("tamam")} $END", "DONE stop {}"))
        val b = brain(host)
        b.prime("Sen Rick'sin", emptyList(), quick)
        withTimeout { host.asked.size == 1 && b.preparing() == null && b.inMemory }
        b.stream(listOf(system("Sen Rick'sin"), user("Selam")), quick).toList()
        val read = host.asked[0].drop(2)
        assertEquals(1, host.asked[0][0])
        assertEquals(read, host.asked[1].drop(2).take(read.size))
    }

    @Test
    fun aLongChatIsCutAtItsBeginning() = runBlocking<Unit> {
        val host = Scripted(listOf("WORDS ${n("a")} $END", "DONE stop {}"))
        val long = (1..40).flatMap { listOf(user("soru $it " + "x".repeat(500)), rick("cevap $it " + "y".repeat(500))) }
        brain(host).stream(listOf(system("Sen Rick'sin")) + long + user("son soru"), quick).toList()
        val ids = host.asked[0].drop(2)
        assertTrue(ids.size + 300 <= ChipBrain.WINDOW)
        val text = WORDS.decode(ids.toIntArray())
        assertTrue("Sen Rick'sin" in text && "cevap 40 " in text && "son soru" in text && "soru 1 " !in text)
    }

    private class Usual : LlmEngine {
        override val id = "Gemma"
        override val brainId = "gemma"
        var asked = 0
        override fun stream(messages: List<ChatMessage>, config: GenerationConfig): Flow<String> = flowOf("Gemma'dan").also { asked++ }
    }

    @Test
    fun aFailureIsAnsweredByTheUsualBrain() = runBlocking<Unit> {
        val host = Scripted(listOf("LOAD 1 15", "FAIL the engine ended with 11"), listOf("LOAD 1 15", "gone"), listOf("WORDS ${n("ben")} $END", "DONE stop {}"))
        val usual = Usual()
        val gaveUp = mutableListOf<String>()
        val both = ChipWithHelper(brain(host), { usual }, { gaveUp += it })
        assertEquals("chip", both.brainId)
        assertEquals("Gemma'dan", both.stream(listOf(user("a")), quick).toList().joinToString(""))
        assertEquals("gemma", both.brainId) // Rick tells the user that another brain answered
        assertTrue(gaveUp.isEmpty())
        assertEquals("Gemma'dan", both.stream(listOf(user("b")), quick).toList().joinToString(""))
        assertEquals(1, gaveUp.size)
        assertEquals("ben", both.stream(listOf(user("c")), quick).toList().joinToString(""))
        assertEquals("chip", both.brainId)
        assertEquals(3, host.starts)
        // Without another brain the reason is told.
        val alone = ChipWithHelper(brain(Scripted().apply { refuse = "çip yok" }), { null }, {})
        assertEquals("çip yok", assertFailsWith<IOException> { runBlocking { alone.stream(listOf(user("a")), quick).toList() } }.message)
    }

    @Test
    fun anEngineThatFallsSilentIsGivenUp() = runBlocking<Unit> {
        val host = Scripted(listOf("READ 1 5"))
        val e = assertFailsWith<IOException> { brain(host, stallMs = 200).stream(listOf(user("a")), quick).toList() }
        assertTrue("cevap vermiyor" in e.message!!)
        assertTrue(host.stops >= 1)
        assertEquals(listOf(true, false), host.memory)
    }

    @Test
    fun memoryGoesBackOnlyWhenNothingNeedsIt() = runBlocking<Unit> {
        val host = Scripted(listOf("WORDS ${n("a")} $END", "DONE stop {}"))
        val b = brain(host)
        assertFalse(b.releaseIfIdle(0))
        b.stream(listOf(user("a")), quick).toList()
        assertFalse(b.releaseIfIdle(60_000))
        assertTrue(b.releaseIfIdle(0))
        assertFalse(b.inMemory)
        b.close()
        assertFailsWith<IOException> { b.stream(listOf(user("a")), quick).toList() }
    }

    private suspend fun withTimeout(until: () -> Boolean) {
        val end = System.currentTimeMillis() + 5_000
        while (!until()) { check(System.currentTimeMillis() < end) { "waited in vain" }; delay(5) }
    }

    /** With the real channel and keeper and a toy model (androidApp/src/chiptest/toy.cpp); CI builds it and names it in CHIP_TOY. */
    @Test
    fun theStandInProgram() = runBlocking<Unit> {
        val toy = System.getenv("CHIP_TOY")?.let(::File) ?: return@runBlocking
        val dir = kotlin.io.path.createTempDirectory("chip").toFile()
        val own = File(dir, "own").apply { mkdirs() }
        File(dir, "toy.words").writeText("${n("Merhaba")} $END\n${n("bir")} slow slow slow slow slow slow ${n("iki")} $END\n${n("üç")} $END\ncrash\n${n("beş")} $END\n")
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
            val b = brain(host, stallMs = 20_000)
            val chat = mutableListOf(system("Sen Rick'sin"), user("Selam"))
            assertEquals("Merhaba", b.stream(chat, quick).toList().joinToString(""))
            var heard = ""
            val job = launch { b.stream(chat + rick("Merhaba") + user("say"), quick).collect { heard += it } }
            while ("bir" !in heard) delay(5)
            job.cancelAndJoin()
            assertFalse("iki" in heard)
            assertEquals("üç", b.stream(chat + user("devam"), quick).toList().joinToString(""))
            // It falls over: the usual brain answers, and the program answers again after that.
            val both = ChipWithHelper(b, { Usual() }, {})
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
