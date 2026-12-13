package io.github.ahmetdurmus1218.jarvis.desktop.workshop

import io.github.ahmetdurmus1218.jarvis.core.workshop.CodeFile
import io.github.ahmetdurmus1218.jarvis.core.workshop.CodeLanguage
import io.github.ahmetdurmus1218.jarvis.core.workshop.WorkshopBox
import io.github.ahmetdurmus1218.jarvis.core.workshop.WorkshopProject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BoxServerTest {
    private val runtimeDir = File("../build/generated/pyodide/workshop/pyodide")

    private fun get(url: String, host: String? = null): Pair<Int, HttpURLConnection> {
        val c = URI(url).toURL().openConnection(Proxy.NO_PROXY) as HttpURLConnection
        if (host != null) c.setRequestProperty("Host", host)
        return c.responseCode to c
    }

    @Test
    fun servesOnlyItsPagesAndTheRuntime() {
        System.setProperty("sun.net.http.allowRestrictedHeaders", "true")
        BoxServer(runtime = { name -> "rt:$name".byteInputStream() }, preferredPort = 0).use { s ->
            val url = s.put("p1", "<p>merhaba</p>", "default-src 'none'")
            assertTrue(url.startsWith("http://127.0.0.1:${s.port}/"))
            val (code, c) = get(url)
            assertEquals(200, code)
            assertEquals("default-src 'none'", c.getHeaderField("Content-Security-Policy"))
            assertEquals("<p>merhaba</p>", c.inputStream.readBytes().decodeToString())
            val rt = get(url.replace(WorkshopBox.PAGE, "pyodide/pyodide.asm.wasm"))
            assertEquals(200, rt.first)
            assertEquals("application/wasm", rt.second.getHeaderField("Content-Type"))
            // Outside the allowlist, another page id, no token, a foreign Host header: nothing.
            assertEquals(404, get(url.replace(WorkshopBox.PAGE, "pyodide/python.exe")).first)
            assertEquals(404, get(url.replace("/p1/", "/p2/")).first)
            assertEquals(404, get("${s.origin}/p1/${WorkshopBox.PAGE}").first)
            assertEquals(403, get(url, host = "evil.example:${s.port}").first)
            assertTrue(s.allows(url))
            assertTrue(!s.allows("https://example.com/"))
            s.remove("p1")
            assertEquals(404, get(url).first)
        }
    }

    /** The real pages in Chromium through this server (skipped where node / Playwright or the runtime are missing). */
    @Test
    fun samplesPassInChromiumThroughTheServer() {
        val samples = File("../core/build/workshop-box/samples.json")
        val script = File("../tools/workshop-box-check.cjs")
        if (!runtimeDir.isDirectory || !samples.isFile || !hasPlaywright()) { println("skipped: no runtime, samples or Playwright"); return }
        val parsed = kotlinx.serialization.json.Json.parseToJsonElement(samples.readText()) as kotlinx.serialization.json.JsonArray
        BoxServer(runtime = { name -> File(runtimeDir, name).takeIf { it.isFile }?.inputStream() }, preferredPort = 0).use { s ->
            val served = buildJsonArray {
                for (e in parsed) {
                    val o = e as kotlinx.serialization.json.JsonObject
                    fun str(k: String) = (o[k] as kotlinx.serialization.json.JsonPrimitive).content
                    add(buildJsonObject {
                        put("name", str("name")); put("nonce", str("nonce"))
                        put("url", s.put(str("name"), str("html"), str("csp")))
                    })
                }
            }
            val file = File.createTempFile("served", ".json").apply { writeText(served.toString()); deleteOnExit() }
            val p = ProcessBuilder("node", script.absolutePath, "--served", file.absolutePath).redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText()
            println(out)
            assertEquals(0, p.waitFor(), out)
        }
    }

    private fun hasPlaywright(): Boolean = runCatching {
        ProcessBuilder("node", "-e", "require('playwright')").redirectErrorStream(true).start().waitFor() == 0
    }.getOrDefault(false)

    @Suppress("unused")
    private fun sample() = WorkshopProject("x", "x", "x", CodeLanguage.WEB, listOf(CodeFile("index.html", "<html></html>")))
}
