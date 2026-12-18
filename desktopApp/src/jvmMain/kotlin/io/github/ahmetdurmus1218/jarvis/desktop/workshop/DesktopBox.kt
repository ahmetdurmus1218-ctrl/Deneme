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
import java.awt.BorderLayout
import java.awt.GraphicsEnvironment
import javax.swing.BorderFactory
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.JWindow

/**
 * The workshop's closed box on the PC (D90), in the system WebView (WebView2). The page comes from
 * [BoxServer] (127.0.0.1 only) with its CSP as a header; the WebView may go nowhere else, opens no
 * window and gets no camera or microphone. The Windows test WebView needs a first on-screen paint
 * to initialize. The short-lived test window does not take the user's input focus.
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
            id = pageId
            withContext(Dispatchers.Swing) {
                val v = runCatching { create(onMessage) }.getOrElse { server.remove(pageId); throw BoxUnavailable("WebView açılamadı: ${it.message}") }
                view = v
                val w = JWindow()
                window = w
                w.type = java.awt.Window.Type.UTILITY
                w.focusableWindowState = false
                w.isAutoRequestFocus = false
                val bounds = GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration.bounds
                val width = minOf(680, (bounds.width - 40).coerceAtLeast(240))
                val height = minOf(560, (bounds.height - 80).coerceAtLeast(200))
                w.contentPane.add(JLabel("Rick Atölye · Program test ediliyor").apply {
                    border = BorderFactory.createEmptyBorder(6, 10, 6, 10)
                }, BorderLayout.NORTH)
                w.contentPane.add(v, BorderLayout.CENTER)
                w.setSize(width, height)
                w.setLocation(bounds.x + (bounds.width - width - 20).coerceAtLeast(0), bounds.y + 20)
                v.setUrl(url)
                w.isVisible = true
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
