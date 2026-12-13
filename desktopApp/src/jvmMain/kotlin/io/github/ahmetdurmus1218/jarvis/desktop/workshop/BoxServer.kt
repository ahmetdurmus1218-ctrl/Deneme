package io.github.ahmetdurmus1218.jarvis.desktop.workshop

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.github.ahmetdurmus1218.jarvis.core.workshop.BoxRunner
import io.github.ahmetdurmus1218.jarvis.core.workshop.WorkshopBox
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Serves the workshop's closed box to the PC's WebView (D90): only on 127.0.0.1, only under a random
 * path known to this Rick, and only two kinds of file: a page Rick put here ([put]) and Python's bundled
 * runtime files (an allowlist). The page goes out with its CSP as a real header. Requests with any other
 * Host header are refused (no DNS-rebinding tricks), and so is any other method or path.
 *
 * It tries the same port every time, so a program's saved data (localStorage belongs to the address)
 * is still there the next day; if that port is taken, any free one.
 */
class BoxServer(
    private val runtime: (String) -> InputStream? = { name -> BoxServer::class.java.getResourceAsStream("/workshop/pyodide/$name") },
    preferredPort: Int = PREFERRED_PORT,
) : AutoCloseable {
    private class Page(val html: ByteArray, val csp: String)

    private val token = BoxRunner.newNonce()
    private val pages = ConcurrentHashMap<String, Page>()
    private val server: HttpServer = (runCatching { bind(preferredPort) }.getOrNull() ?: bind(0)).apply {
        createContext("/") { ex -> ex.use { handle(it) } }
        executor = Executors.newFixedThreadPool(4) { r -> Thread(r, "rick-box").apply { isDaemon = true } }
        start()
    }

    private fun bind(port: Int) = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), port), 32)

    val port: Int get() = server.address.port
    val origin: String get() = "http://127.0.0.1:$port"

    /** Puts a page here; returns its address. */
    fun put(id: String, html: String, csp: String): String {
        require(id.isNotEmpty() && id.all { it.isLetterOrDigit() || it == '-' })
        pages[id] = Page(html.toByteArray(Charsets.UTF_8), csp)
        return "$origin/$token/$id/${WorkshopBox.PAGE}"
    }

    fun remove(id: String) { pages.remove(id) }

    /** Whether the WebView may go to [url] (the box's own pages only). */
    fun allows(url: String?): Boolean = url != null && (url.startsWith("$origin/$token/") || url == "about:blank")

    private fun handle(ex: HttpExchange) {
        fun send(code: Int, type: String, body: ByteArray?, stream: InputStream? = null, csp: String? = null) {
            ex.responseHeaders.apply {
                add("Content-Type", type)
                add("Cache-Control", "no-store")
                add("X-Content-Type-Options", "nosniff")
                add("Cross-Origin-Resource-Policy", "same-origin")
                if (csp != null) add("Content-Security-Policy", csp)
            }
            when {
                stream != null -> { ex.sendResponseHeaders(code, 0); stream.use { it.copyTo(ex.responseBody) } }
                body != null -> { ex.sendResponseHeaders(code, body.size.toLong().takeIf { it > 0 } ?: -1); if (body.isNotEmpty()) ex.responseBody.write(body) }
            }
        }
        val host = ex.requestHeaders.getFirst("Host")
        if (ex.requestMethod != "GET" || (host != "127.0.0.1:$port" && host != "localhost:$port")) return send(403, "text/plain", ByteArray(0))
        val parts = ex.requestURI.rawPath.split('/')
        // "", token, id, rest...
        if (parts.size < 4 || parts[1] != token) return send(404, "text/plain", ByteArray(0))
        val page = pages[parts[2]] ?: return send(404, "text/plain", ByteArray(0))
        val rest = parts.drop(3)
        when {
            rest == listOf(WorkshopBox.PAGE) -> send(200, "text/html; charset=utf-8", page.html, csp = page.csp)
            rest.size == 2 && rest[0] + "/" == WorkshopBox.PYODIDE && rest[1] in WorkshopBox.pyodideFiles -> {
                val s = runtime(rest[1]) ?: return send(404, "text/plain", ByteArray(0))
                send(200, WorkshopBox.mime(rest[1]), null, s)
            }
            else -> send(404, "text/plain", ByteArray(0))
        }
    }

    override fun close() { server.stop(0) }

    companion object {
        const val PREFERRED_PORT = 47613
    }
}
