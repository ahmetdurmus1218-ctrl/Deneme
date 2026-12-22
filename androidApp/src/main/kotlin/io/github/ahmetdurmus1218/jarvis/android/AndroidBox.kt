package io.github.ahmetdurmus1218.jarvis.android

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import io.github.ahmetdurmus1218.jarvis.core.workshop.BoxHost
import io.github.ahmetdurmus1218.jarvis.core.workshop.BoxUnavailable
import io.github.ahmetdurmus1218.jarvis.core.workshop.WorkshopBox
import io.github.ahmetdurmus1218.jarvis.ui.workshop.WorkshopBoxPlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The workshop's closed box on the phone (D90). Rick has no INTERNET permission, so nothing here can
 * reach the network at all; on top of that every WebView here blocks network loads and answers only two
 * kinds of request itself: the page (run.html, with its CSP as a real header) and Python's runtime files
 * bundled in the APK (assets/workshop/pyodide, an allowlist). The address is https://rick.invalid/, a
 * name that can never exist (RFC 2606). Everything else gets a 403; navigation away and new windows are refused.
 */
class AndroidBox(private val context: Context) : WorkshopBoxPlatform {
    override val host: BoxHost = Host()

    override val exportLabel: String get() = "📦 APK yap"

    override suspend fun exportApp(project: io.github.ahmetdurmus1218.jarvis.core.workshop.WorkshopProject): String =
        AppExporter(context.applicationContext).export(project)

    private inner class Host : BoxHost {
        private var view: WebView? = null

        /** The page gave its result, so it is not stuck. */
        @Volatile private var reported = false

        override fun pythonInstalled(): Boolean = runCatching {
            context.assets.list(ASSETS.trimEnd('/'))?.toSet()?.containsAll(WorkshopBox.pyodideFiles) == true
        }.getOrDefault(false)

        override suspend fun open(html: String, csp: String, onMessage: (String) -> Unit) = withContext(Dispatchers.Main) {
            view?.destroy()
            reported = false
            val w = runCatching {
                create(context.applicationContext, html, csp, onGone = {}) { text ->
                    if ("\"type\":\"report\"" in text) reported = true
                    onMessage(text)
                }
            }
                .getOrElse { throw BoxUnavailable("WebView açılamadı: ${it.message}") }
            // Not on screen: give it a phone-sized page so layouts and innerText behave as for the user.
            w.measure(
                android.view.View.MeasureSpec.makeMeasureSpec(WIDTH, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(HEIGHT, android.view.View.MeasureSpec.EXACTLY),
            )
            w.layout(0, 0, WIDTH, HEIGHT)
            w.loadUrl(PAGE_URL)
            view = w
        }

        override suspend fun close() = withContext(Dispatchers.Main) {
            view?.let {
                it.stopLoading()
                it.removeJavascriptInterface(BRIDGE)
                // All pages of an app share one process: a program stuck in an endless loop would hold up the next
                // test (and the Studio) too, so that process is ended. Every WebView of Rick's survives that (D142).
                if (!reported) runCatching { it.webViewRenderProcess?.terminate() }
                it.destroy()
            }
            view = null
        }
    }

    @Composable
    override fun ProgramView(html: String, csp: String, onMessage: (String) -> Unit, modifier: Modifier) {
        // The program's process was ended (a loop, or memory): it starts again, but not for ever.
        var lost by remember { mutableStateOf(0) }
        key(lost) {
            AndroidView(
                factory = { ctx -> create(ctx, html, csp, onGone = { if (lost < MAX_RESTARTS) lost++ }, onMessage).also { it.loadUrl(PAGE_URL) } },
                modifier = modifier,
                onRelease = { it.stopLoading(); it.removeJavascriptInterface(BRIDGE); it.destroy() },
            )
        }
    }

    /** The page's bridge: one method, it only hands the message over (the runner checks its nonce). */
    private class Bridge(private val onMessage: (String) -> Unit) {
        @JavascriptInterface
        fun post(text: String) { if (text.length <= MAX_MESSAGE) onMessage(text) }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun create(ctx: Context, html: String, csp: String, onGone: () -> Unit, onMessage: (String) -> Unit): WebView = WebView(ctx).apply {
        setBackgroundColor(android.graphics.Color.rgb(0x0E, 0x0F, 0x11))
        settings.apply {
            javaScriptEnabled = true
            blockNetworkLoads = true
            allowFileAccess = false
            allowContentAccess = false
            // Programs may keep their state (a list, a score) in localStorage; it stays inside this app.
            domStorageEnabled = true
            setGeolocationEnabled(false)
            setSupportMultipleWindows(false)
            javaScriptCanOpenWindowsAutomatically = false
            mediaPlaybackRequiresUserGesture = true
            safeBrowsingEnabled = false
        }
        webChromeClient = object : WebChromeClient() {
            // No camera, microphone or anything else for a program.
            override fun onPermissionRequest(request: PermissionRequest) = request.deny()
        }
        webViewClient = object : WebViewClient() {
            /** Without this answer Android closes Rick together with the page's process. */
            override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean { onGone(); return true }
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = request.url.toString() != PAGE_URL
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse =
                serve(request.url.toString(), html, csp)
        }
        addJavascriptInterface(Bridge(onMessage), BRIDGE)
    }

    private fun serve(url: String, html: String, csp: String): WebResourceResponse {
        val headers = mapOf("Cache-Control" to "no-store", "X-Content-Type-Options" to "nosniff")
        if (url == PAGE_URL) {
            return WebResourceResponse("text/html", "utf-8", 200, "OK", headers + ("Content-Security-Policy" to csp), html.byteInputStream())
        }
        val name = url.removePrefix(ORIGIN + WorkshopBox.PYODIDE).takeIf { url.startsWith(ORIGIN + WorkshopBox.PYODIDE) }
        if (name != null && name in WorkshopBox.pyodideFiles) {
            val stream = runCatching { context.assets.open(ASSETS + name) }.getOrNull()
            if (stream != null) return WebResourceResponse(WorkshopBox.mime(name), null, 200, "OK", headers, stream)
        }
        return WebResourceResponse("text/plain", "utf-8", 403, "Forbidden", headers, "".byteInputStream())
    }

    companion object {
        const val ORIGIN = "https://rick.invalid/"
        const val PAGE_URL = ORIGIN + WorkshopBox.PAGE
        const val ASSETS = "workshop/pyodide/"
        const val BRIDGE = "RickWorkshop"
        const val MAX_MESSAGE = 200_000
        private const val MAX_RESTARTS = 2
        private const val WIDTH = 1080
        private const val HEIGHT = 2200
    }
}
