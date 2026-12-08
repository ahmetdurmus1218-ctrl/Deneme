package io.github.ahmetdurmus1218.jarvis.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.SwingPanel
import ca.weblite.webview.swing.WebViewComponent
import io.github.ahmetdurmus1218.jarvis.ui.studio.StudioEvent
import io.github.ahmetdurmus1218.jarvis.ui.studio.WebStudioSurface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.swing.JPanel
import javax.swing.SwingUtilities

/**
 * The Studio's Three.js page on the PC, in the system WebView (WebView2 on Windows 10/11).
 * The page is a local file; its CSP forbids every fetch, and any navigation away from local
 * files is refused here as well. If the WebView cannot start, the Studio falls back to its
 * plain Compose sketch (it hears [StudioEvent.Error] with [NO_WEBVIEW]).
 */
class DesktopStudioSurface(private val page: File) : WebStudioSurface() {
    private var view: WebViewComponent? = null

    override fun evalJs(script: String) { view?.eval(script) }

    private fun create(): javax.swing.JComponent = runCatching {
        WebViewComponent.create().apply {
            setNavigationHandler { e -> local(e.url()) }
            addJavascriptCallback("rickPost") { arg ->
                val event = StudioEvent.parseEnvelope(arg)
                SwingUtilities.invokeLater { receive(event) }
            }
            pageStarting()
            setUrl(page.toURI().toString())
        }.also { view = it }
    }.getOrElse { e ->
        System.err.println("Studio WebView unavailable: ${e.message}")
        SwingUtilities.invokeLater { receive(StudioEvent.Error(NO_WEBVIEW)) }
        JPanel().apply { background = java.awt.Color(0x0B, 0x10, 0x18) }
    }

    @Composable
    override fun Content(modifier: Modifier) {
        SwingPanel(factory = { create() }, modifier = modifier)
        DisposableEffect(Unit) { onDispose { dispose() } }
    }

    override fun dispose() { runCatching { view?.dispose() }; view = null }

    companion object {
        const val NO_WEBVIEW = "no-webview"

        fun local(url: String?): Boolean =
            url == null || url.startsWith("file:") || url.startsWith("about:") || url.startsWith("data:")

        /** Windows only: the bundled webview.dll needs WebView2 (built into Windows 11, and 10 with updates). */
        fun supported(): Boolean = System.getProperty("os.name").orEmpty().startsWith("Windows")

        /** Writes the bundled page next to the app's data (WebView2 loads it as a local file). */
        fun pageFile(root: File, html: String?): File? = html?.let {
            runCatching {
                File(root, "studio").apply { mkdirs() }.resolve("studio.html").also { f ->
                    if (!f.isFile || f.readText() != it) f.writeText(it)
                }
            }.getOrNull()
        }

        /** Saves into Documents\Rick (or the home folder); returns the full path. */
        suspend fun save(name: String, bytes: ByteArray): String? = withContext(Dispatchers.IO) {
            runCatching {
                val home = File(System.getProperty("user.home"))
                val dir = File(home, "Documents").takeIf { it.isDirectory }?.let { File(it, "Rick") } ?: File(home, "Rick")
                dir.mkdirs()
                File(dir, name).apply { writeBytes(bytes) }.absolutePath
            }.getOrNull()
        }
    }
}
