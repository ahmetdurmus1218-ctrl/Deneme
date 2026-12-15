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
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.withContext
import javax.swing.JPanel
import javax.swing.JWindow

/**
 * The workshop's closed box on the PC (D90), in the system WebView (WebView2). The page comes from
 * [BoxServer] (127.0.0.1 only) with its CSP as a header; the WebView may go nowhere else, opens no
 * window and gets no camera or microphone. Checks run in a WebView inside a small window kept off the
 * screen, so they go on while Rick's own window is hidden in the tray.
 */
class DesktopBox(private val server: BoxServer, private val supported: Boolean, private val apps: WindowsAppExporter? = null) : WorkshopBoxPlatform {
    override val host: BoxHost = Host()

    override val exportLabel: String? get() = apps?.let { "🪟 Windows uygulaması yap" }

    override suspend fun exportApp(project: io.github.ahmetdurmus1218.jarvis.core.workshop.WorkshopProject): String =
        apps?.export(project) ?: "Bu bilgisayarda uygulama yapılamıyor."

    private inner class Host : BoxHost {
        private var window: JWindow? = null
        private var view: WebViewComponent? = null
        private var id: String? = null

        override fun pythonInstalled(): Boolean = BoxServer::class.java.getResource("/workshop/pyodide/pyodide.asm.wasm") != null

        override suspend fun open(html: String, csp: String, onMessage: (String) -> Unit) {
            if (!supported) throw BoxUnavailable("Bu bilgisayarda WebView2 yok (Windows 10/11 güncellemeleriyle gelir)")
            close()
            val pageId = "c" + BoxRunner.newNonce().take(12)
            val url = server.put(pageId, html, csp)
            withContext(Dispatchers.Swing) {
                val v = runCatching { create(onMessage) }.getOrElse { server.remove(pageId); throw BoxUnavailable("WebView açılamadı: ${it.message}") }
                val w = JWindow().apply {
                    type = java.awt.Window.Type.UTILITY
                    focusableWindowState = false
                    contentPane.add(v)
                    setSize(1000, 1400)
                    // Off every screen: it exists (a WebView needs a window) but is never seen.
                    setLocation(-30000, -30000)
                    isVisible = true
                }
                v.setUrl(url)
                window = w; view = v; id = pageId
            }
        }

        override suspend fun close() = withContext(Dispatchers.Swing) {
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
    }
}
