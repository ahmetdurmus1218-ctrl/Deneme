package io.github.ahmetdurmus1218.jarvis.desktop.measure

import io.github.ahmetdurmus1218.jarvis.core.models.LockedItem
import io.github.ahmetdurmus1218.jarvis.core.workshop.BoxHost
import io.github.ahmetdurmus1218.jarvis.desktop.llm.LlamaServerEngine
import io.github.ahmetdurmus1218.jarvis.desktop.workshop.BoxServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Rick's quality in numbers (D143): the real brain, the real Wikipedia and a real browser, run by
 * .github/workflows/measure.yml only. An ordinary build has no RICK_MEASURE, and these tests are not part of it.
 */
object Measuring {
    fun env(name: String): String? = System.getenv(name)?.takeIf { it.isNotBlank() }

    fun wants(what: String): Boolean = env("RICK_MEASURE") == what

    /** "2/7": the second of seven equal shares of the list. */
    fun <T> share(all: List<T>): List<T> {
        val (n, of) = (env("RICK_SHARE") ?: return all).split('/').map { it.toInt() }
        return all.filterIndexed { i, _ -> i % of == n - 1 }
    }

    fun engine(): LlamaServerEngine {
        val model = File(env("RICK_MODEL") ?: error("RICK_MODEL is not set"))
        val item = LockedItem(
            id = model.nameWithoutExtension, kind = "llm", platforms = listOf("desktop"), title = model.nameWithoutExtension,
            group = "measure", url = "", host = "", fileName = model.name, size = model.length(), sha256 = "", revision = "", origin = "",
        )
        return LlamaServerEngine(item, model.absolutePath, File(env("RICK_LLAMA_ZIP") ?: error("RICK_LLAMA_ZIP is not set")), File(env("RICK_WORK") ?: "build/measure", "bin").apply { mkdirs() })
    }

    /** One result line; the workflow collects the lines that start with MEASURE. */
    fun record(o: JsonObject) {
        val line = "MEASURE $o"
        println(line)
        File(env("RICK_WORK") ?: "build/measure").apply { mkdirs() }.resolve("results.txt").appendText(line + "\n")
    }

    fun note(text: String) {
        println(text)
        File(env("RICK_WORK") ?: "build/measure").apply { mkdirs() }.resolve("notes.txt").appendText(text + "\n")
    }
}

/** The Workshop's closed box in a real Chromium (tools/box-browser.cjs), with the page and the server the app uses. */
class ChromiumBox(private val server: BoxServer) : BoxHost {
    private val process: Process = ProcessBuilder(Measuring.env("RICK_NODE") ?: "node", Measuring.env("RICK_BOX_BROWSER") ?: "../tools/box-browser.cjs")
        .redirectError(ProcessBuilder.Redirect.INHERIT).start()
    private val replies = LinkedBlockingQueue<JsonObject>()
    @Volatile private var onMessage: ((String) -> Unit)? = null
    private var pageId: String? = null
    private var pages = 0

    init {
        Thread {
            process.inputStream.bufferedReader().forEachLine { line ->
                val o = runCatching { Json.parseToJsonElement(line).jsonObject }.getOrNull() ?: return@forEachLine
                val m = o["message"]?.jsonPrimitive?.contentOrNull
                if (m != null) onMessage?.invoke(m) else replies += o
            }
        }.apply { isDaemon = true }.start()
    }

    private fun send(o: JsonObject) = synchronized(process) {
        process.outputStream.write((o.toString() + "\n").toByteArray())
        process.outputStream.flush()
    }

    override fun pythonInstalled(): Boolean = BoxServer::class.java.getResource("/workshop/pyodide/pyodide.asm.wasm") != null

    override suspend fun open(html: String, csp: String, onMessage: (String) -> Unit) = openForChecks(html, csp, "", onMessage)

    override suspend fun openForChecks(html: String, csp: String, token: String, onMessage: (String) -> Unit) = withContext(Dispatchers.IO) {
        this@ChromiumBox.onMessage = onMessage
        val id = "m${pages++}"
        pageId = id
        send(buildJsonObject { put("cmd", "open"); put("url", server.put(id, html, csp)); put("token", token) })
    }

    override suspend fun close(): Unit = withContext(Dispatchers.IO) {
        onMessage = null
        replies.clear()
        send(buildJsonObject { put("cmd", "close") })
        replies.poll(20, TimeUnit.SECONDS)
        pageId?.let(server::remove)
        pageId = null
    }

    /** A picture of the running program, started with its start button. */
    fun picture(html: String, csp: String, to: File): Boolean {
        val id = "p${pages++}"
        replies.clear()
        send(buildJsonObject { put("cmd", "shot"); put("url", server.put(id, html, csp)); put("file", to.absolutePath) })
        val r = replies.poll(40, TimeUnit.SECONDS)
        server.remove(id)
        return (r?.get("shot") as? JsonPrimitive)?.contentOrNull != null && to.isFile
    }

    fun shutDown() {
        runCatching { process.outputStream.close() }
        if (!process.waitFor(10, TimeUnit.SECONDS)) process.destroyForcibly()
    }
}
