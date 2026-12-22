package io.github.ahmetdurmus1218.jarvis.desktop.workshop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.SwingPanel
import ca.weblite.webview.PopupDisposition
import ca.weblite.webview.WebViewPopupEvent
import ca.weblite.webview.WebViewPopupHandler
import ca.weblite.webview.swing.WebViewComponent
import io.github.ahmetdurmus1218.jarvis.core.workshop.BoxHost
import io.github.ahmetdurmus1218.jarvis.core.workshop.BoxRunner
import io.github.ahmetdurmus1218.jarvis.core.workshop.BoxUnavailable
import io.github.ahmetdurmus1218.jarvis.ui.workshop.WorkshopBoxPlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.withContext
import java.awt.BorderLayout
import java.awt.GraphicsEnvironment
import javax.swing.BorderFactory
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.JWindow
import javax.swing.Timer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive

/**
 * The workshop's closed box on the PC (D90), in the system WebView (WebView2). The page comes from
 * [BoxServer] (127.0.0.1 only) with its CSP as a header; the WebView may go nowhere else, opens no
 * window and gets no camera or microphone. The Windows test WebView needs a first on-screen paint
 * to initialize. The short-lived test window does not take the user's input focus.
 */
class DesktopBox(private val server: BoxServer, private val supported: Boolean, private val apps: WindowsAppExporter? = null) : WorkshopBoxPlatform {
    override val host: BoxHost = Host()
    @Volatile internal var checkDiagnostic: String = "not opened"
        private set

    override val exportLabel: String? get() = apps?.let { "🪟 Windows uygulaması yap" }

    override suspend fun exportApp(project: io.github.ahmetdurmus1218.jarvis.core.workshop.WorkshopProject): String =
        apps?.export(project) ?: "Bu bilgisayarda uygulama yapılamıyor."

    private inner class Host : BoxHost {
        private var window: JWindow? = null
        private var view: WebViewComponent? = null
        private var id: String? = null
        private var deliveryPoll: Timer? = null

        /** A question to the page is on its way and not answered yet. */
        private var asking = false

        override fun pythonInstalled(): Boolean = BoxServer::class.java.getResource("/workshop/pyodide/pyodide.asm.wasm") != null

        override suspend fun open(html: String, csp: String, onMessage: (String) -> Unit) =
            openCheck(html, csp, null, onMessage)

        override suspend fun openForChecks(html: String, csp: String, token: String, onMessage: (String) -> Unit) =
            openCheck(html, csp, token, onMessage)

        private suspend fun openCheck(html: String, csp: String, token: String?, onMessage: (String) -> Unit) {
            if (!supported) throw BoxUnavailable("Bu bilgisayarda WebView2 yok (Windows 10/11 güncellemeleriyle gelir)")
            close()
            checkDiagnostic = "creating window"
            asking = false
            val pageId = "c" + BoxRunner.newNonce().take(12)
            val url = server.put(pageId, html, csp)
            id = pageId
            withContext(Dispatchers.Swing) {
                val v = runCatching { create { reply -> onMessage(reply) } }.getOrElse { server.remove(pageId); throw BoxUnavailable("WebView açılamadı: ${it.message}") }
                view = v
                val w = JWindow()
                window = w
                w.focusableWindowState = false
                val bounds = GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration.bounds
                val width = minOf(680, (bounds.width - 40).coerceAtLeast(240))
                val height = minOf(560, (bounds.height - 80).coerceAtLeast(200))
                w.contentPane.add(JLabel("Rick Atölye · Program test ediliyor").apply {
                    border = BorderFactory.createEmptyBorder(6, 10, 6, 10)
                }, BorderLayout.NORTH)
                w.contentPane.add(v, BorderLayout.CENTER)
                w.setSize(width, height)
                w.setLocation(bounds.x + 15, bounds.y + 15)
                w.isVisible = true
                v.setUrl(url)
                // Pull the same messages through the native evaluator as well as through push.
                // The one-run token and the runner's nonce check still protect the result.
                val tokenJs = JsonPrimitive(token ?: "").toString()
                val pageJs = JsonPrimitive(url).toString()
                val js = "return [location.href === $pageJs, document.readyState, typeof window.rickPost, typeof window.__rickDrain, typeof window.__rickDrain === 'function' ? window.__rickDrain($tokenJs) : []];"
                deliveryPoll = Timer(250) {
                    if (!asking && view === v) {
                        asking = true
                        v.evalAsync(js)
                            .whenComplete { data, error ->
                                javax.swing.SwingUtilities.invokeLater {
                                    if (view === v) {
                                        asking = false
                                        val state = if (error == null && data != null) runCatching { Json.parseToJsonElement(data) as? JsonArray }.getOrNull() else null
                                        val messages = state?.getOrNull(4) as? JsonArray
                                        checkDiagnostic = if (state != null) "page=${state.getOrNull(0)}; dom=${state.getOrNull(1)}; push=${state.getOrNull(2)}; pull=${state.getOrNull(3)}; reports=${messages?.size ?: 0}"
                                            else "native eval: ${error?.cause?.javaClass?.simpleName ?: error?.javaClass?.simpleName ?: "no result"}"
                                        messages?.forEach { element ->
                                            val msg = (element as? JsonPrimitive)?.content
                                            if (msg != null && msg.length <= MAX_MESSAGE) onMessage(msg)
                                        }
                                    }
                                }
                            }
                    }
                }.apply { start() }
            }
        }

        private suspend fun closeStuck() {
            when (System.getenv("RICK_CLOSE")) {
                "asis" -> {}
                "hide0" -> window?.isVisible = false
                "wait" -> delay(STUCK_MS)
                else -> { window?.isVisible = false; delay(STUCK_MS) }
            }
        }

        override suspend fun close() = withContext(Dispatchers.Swing + NonCancellable) {
            deliveryPoll?.stop()
            deliveryPoll = null
            // The page still owes an answer: normally it comes at once. A page stuck in an endless loop never gives it,
            // and closing it right then brought Rick down with it (an access violation inside the WebView library,
            // seen on Windows, D142): it is hidden first and closed a little later.
            if (view != null) {
                var waited = 0L
                while (asking && waited < ANSWER_MS) { delay(50); waited += 50 }
                if (asking) closeStuck()
            }
            runCatching { view?.dispose() }
            runCatching { window?.dispose() }
            id?.let(server::remove)
            view = null; window = null; id = null
        }
    }

    @Composable
    override fun ProgramView(html: String, csp: String, onMessage: (String) -> Unit, modifier: Modifier) {
        val pageId = remember { "u" + BoxRunner.newNonce().take(12) }
        val url = remember { server.put(pageId, html, csp) }
        var shown: WebViewComponent? = null
        SwingPanel(
            factory = {
                if (!supported) JPanel().apply { background = java.awt.Color(0x0E, 0x0F, 0x11) }
                else runCatching { create(onMessage).also { it.setUrl(url); shown = it } }
                    .getOrElse { JPanel().apply { background = java.awt.Color(0x0E, 0x0F, 0x11) } }
            },
            modifier = modifier,
        )
        DisposableEffect(pageId) { onDispose { runCatching { shown?.dispose() }; server.remove(pageId) } }
    }

    internal fun openForProbe(html: String): WebViewComponent =
        create {}.also { it.setUrl(server.put("p" + BoxRunner.newNonce().take(12), html, "default-src 'self' 'unsafe-inline'")) }

    private fun create(onMessage: (String) -> Unit): WebViewComponent = WebViewComponent.create().apply {
        setNavigationHandler { e -> server.allows(e.url()) }
        setPopupHandler(object : WebViewPopupHandler {
            override fun popupRequested(event: WebViewPopupEvent) = false
            override fun popupDisposition(event: WebViewPopupEvent) = PopupDisposition.BLOCK
        })
        if (WebViewComponent.isPermissionHandlerSupported()) setPermissionHandler { it.deny() }
        addJavascriptCallback("rickPost") { arg -> if (arg.length <= MAX_MESSAGE) onMessage(arg) }
    }

    companion object {
        const val MAX_MESSAGE = 200_000
        private const val ANSWER_MS = 1_000L
        private const val STUCK_MS = 4_000L
    }
}
