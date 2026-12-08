package io.github.ahmetdurmus1218.jarvis.android

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import io.github.ahmetdurmus1218.jarvis.ui.studio.StudioEvent
import io.github.ahmetdurmus1218.jarvis.ui.studio.WebStudioSurface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The Studio's Three.js page in a WebView. The app has no INTERNET permission, and on top of that the
 * view blocks network loads, refuses every navigation and answers any request outside the bundled
 * page with nothing; the page's own CSP forbids fetches too.
 */
class AndroidStudioSurface : WebStudioSurface() {
    private val main = Handler(Looper.getMainLooper())
    private var web: WebView? = null

    override fun evalJs(script: String) { main.post { web?.evaluateJavascript(script, null) } }

    private inner class Host {
        @JavascriptInterface
        fun post(type: String, data: String) {
            val event = StudioEvent.parse(type, data)
            main.post { receive(event) }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Composable
    override fun Content(modifier: Modifier) {
        AndroidView(
            factory = { ctx ->
                WebView(ctx).apply {
                    setBackgroundColor(android.graphics.Color.TRANSPARENT)
                    settings.apply {
                        javaScriptEnabled = true
                        blockNetworkLoads = true
                        allowFileAccess = false
                        allowContentAccess = false
                        domStorageEnabled = false
                        setGeolocationEnabled(false)
                        setSupportMultipleWindows(false)
                        javaScriptCanOpenWindowsAutomatically = false
                    }
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
                        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                            if (request.url.toString() == PAGE_URL) null
                            else WebResourceResponse("text/plain", "utf-8", 403, "Forbidden", emptyMap(), "".byteInputStream())
                    }
                    addJavascriptInterface(Host(), "RickHost")
                    pageStarting()
                    loadUrl(PAGE_URL)
                    web = this
                }
            },
            modifier = modifier,
            onRelease = { it.removeJavascriptInterface("RickHost"); it.destroy(); if (web === it) web = null },
        )
    }

    override fun dispose() { main.post { web?.destroy(); web = null } }

    companion object {
        const val PAGE_URL = "file:///android_asset/${WebStudioSurface.PAGE}"

        /** Saves into Downloads/Rick (no storage permission needed on Android 10+). */
        suspend fun save(context: Context, name: String, mime: String, bytes: ByteArray): String? = withContext(Dispatchers.IO) {
            runCatching {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, name)
                    put(MediaStore.Downloads.MIME_TYPE, mime)
                    put(MediaStore.Downloads.RELATIVE_PATH, "Download/Rick")
                }
                val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return@runCatching null
                context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) } ?: return@runCatching null
                "İndirilenler/Rick/$name"
            }.getOrNull()
        }
    }
}
