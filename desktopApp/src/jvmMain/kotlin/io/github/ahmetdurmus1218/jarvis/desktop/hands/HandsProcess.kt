package io.github.ahmetdurmus1218.jarvis.desktop.hands

import io.github.ahmetdurmus1218.jarvis.desktop.proc.ChildProcesses
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import java.io.Writer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * The helper program that touches other programs' windows (desktopApp/hands/RickHands.cs), over its standard input and
 * output. Started with the first screen command; a request that is not answered in time ends it, and the next one
 * starts a new one: a program that hangs can never hang Rick.
 */
class HandsProcess(private val exe: () -> File?, private val self: Long = ProcessHandle.current().pid(), private val log: (String) -> Unit = {}) {
    /** [json] null: no answer in time (or the helper cannot be started: [started] false). */
    class Answer(val json: JsonObject?, val started: Boolean = true) {
        fun text(key: String): String? = runCatching { json?.get(key)?.jsonPrimitive?.contentOrNull }.getOrNull()
        val ok: Boolean get() = text("ok") == "true"
    }

    private class Running(val process: Process, val input: Writer, val ready: CompletableDeferred<Unit> = CompletableDeferred())

    private val lock = Mutex()
    private var running: Running? = null
    private val waiting = ConcurrentHashMap<Long, CompletableDeferred<JsonObject>>()
    private val ids = AtomicLong(1)

    val available: Boolean get() = exe() != null

    /** Asks for [op] and waits for the answer, at most [waitMs]. Cancelled: the helper is told to stop at once. */
    suspend fun ask(op: String, waitMs: Long = 8_000, fill: JsonObjectBuilder.() -> Unit = {}): Answer = withContext(Dispatchers.IO) {
        lock.withLock {
            val r = start() ?: return@withLock Answer(null, started = false)
            val id = ids.getAndIncrement()
            val answer = CompletableDeferred<JsonObject>()
            waiting[id] = answer
            val line = buildJsonObject { put("id", id); put("op", op); put("self", self.toInt()); fill() }.toString()
            try {
                send(r, line)
                val got = withTimeoutOrNull(waitMs) { answer.await() }
                if (got == null) { log("no answer to $op in $waitMs ms"); end(r) }
                Answer(got)
            } catch (e: CancellationException) {
                runCatching { send(r, """{"op":"stop"}""") }
                throw e
            } catch (e: java.io.IOException) {
                end(r)
                Answer(null)
            } finally {
                waiting.remove(id)
            }
        }
    }

    /** The user said "dur": what is being typed stops at the next letter. */
    fun stopNow() { running?.let { r -> runCatching { send(r, """{"op":"stop"}""") } } }

    fun close() { running?.let(::end) }

    private fun send(r: Running, line: String) = synchronized(r) { r.input.write(line + "\n"); r.input.flush() }

    private suspend fun start(): Running? {
        running?.takeIf { it.process.isAlive }?.let { return it }
        val file = exe() ?: return null
        val p = runCatching { ProcessBuilder(file.absolutePath).redirectError(ProcessBuilder.Redirect.DISCARD).start() }.onFailure { log("${it.message}") }.getOrNull() ?: return null
        ChildProcesses.adopt(p)
        val r = Running(p, p.outputStream.writer(Charsets.UTF_8))
        running = r
        kotlin.concurrent.thread(isDaemon = true, name = "rick-hands") {
            runCatching {
                p.inputStream.bufferedReader(Charsets.UTF_8).forEachLine { line ->
                    val o = runCatching { Json.parseToJsonElement(line) as? JsonObject }.getOrNull() ?: return@forEachLine
                    val event = o["event"]?.jsonPrimitive?.contentOrNull
                    if (event == "ready") r.ready.complete(Unit)
                    else if (event != null) log("$event ${o["why"]?.jsonPrimitive?.contentOrNull}")
                    else o["id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()?.let { waiting[it]?.complete(o) }
                }
            }
            r.ready.cancel()
        }
        return withTimeoutOrNull(START_MS) { runCatching { r.ready.await() }.isSuccess }.let { if (it == true) r else { end(r); null } }
    }

    private fun end(r: Running) {
        if (running === r) running = null
        runCatching { r.input.close() }
        r.process.destroyForcibly()
    }

    private companion object { const val START_MS = 15_000L }
}
