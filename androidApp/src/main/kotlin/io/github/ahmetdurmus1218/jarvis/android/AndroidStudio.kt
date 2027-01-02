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
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.viewinterop.AndroidView
import io.github.ahmetdurmus1218.jarvis.ui.studio.StudioEvent
import io.github.ahmetdurmus1218.jarvis.ui.studio.WebStudioSurface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The Studio's Three.js page in a WebView. The app has no INTERNET permission, and on top of that the
 * view blocks network loads, refuses every navigation and answers any request outside the bundled
 * page with nothing; the page's own CSP forbids fetches too.
 *
 * D67: the drawing on screen is not the WebView's own output. On some phones a WebView never shows its
 * WebGL canvas (the screen stays black although the page draws: a saved PNG is fine). So the app asks the
 * page for each frame (window.Studio.frame), gets it as a JPEG and shows it itself, on top of the WebView.
 * D106: the app takes the touches itself and passes them to the page (window.Studio.touch): one finger turns,
 * two fingers zoom and move the drawing. The WebView underneath did not get them on every phone (on the
 * emulator a drag over the picture turned nothing).
 */
class AndroidStudioSurface : WebStudioSurface() {
    private val main = Handler(Looper.getMainLooper())
    private var web: WebView? = null

    override fun evalJs(script: String) { main.post { web?.evaluateJavascript(script, null) } }

    /**
     * One answer to window.Studio.frame: a new picture, "same" (nothing changed) or nothing (failed / empty).
     * [req] is the request it answers and [id] the page's number for the picture (D105).
     */
    private class Frame(val req: Int, val id: Int, val bitmap: Bitmap?, val same: Boolean)
    private val frames = Channel<Frame>(Channel.CONFLATED)

    /** The request being answered now: answers to older ones are not even decoded (D105). */
    @Volatile private var wanted = 0
    private var requests = 0

    /** The page's number for the picture on screen (0: none); the page says "same" only when it matches. */
    @Volatile private var have = 0
    // Two pictures in turn: one on screen, the next decoded into the other (no new 8 MB bitmap per frame).
    private val spare = arrayOfNulls<Bitmap>(2)
    private var turn = 0

    private fun decode(base64: String): Bitmap? = runCatching {
        val bytes = android.util.Base64.decode(base64, android.util.Base64.DEFAULT)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        turn = 1 - turn
        val reuse = spare[turn]?.takeIf { it.width == bounds.outWidth && it.height == bounds.outHeight && !it.isRecycled }
        val opts = BitmapFactory.Options().apply { inMutable = true; inBitmap = reuse; inPreferredConfig = Bitmap.Config.ARGB_8888 }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)?.also { spare[turn] = it }
    }.getOrNull()

    private inner class Host {
        @JavascriptInterface
        fun post(type: String, data: String) {
            // Frames are decoded here, on the bridge's own thread, never on the main thread.
            if (type == "framed") {
                val parts = data.split(' ', limit = 3)
                val req = parts[0].toIntOrNull() ?: return
                if (req != wanted) return // a late answer to an earlier request (the view changed size meanwhile)
                val id = parts.getOrNull(1)?.toIntOrNull() ?: 0
                val d = parts.getOrNull(2).orEmpty()
                frames.trySend(if (d == "same") Frame(req, id, null, true) else Frame(req, id, d.takeIf { it.isNotEmpty() }?.let(::decode), false))
                return
            }
            // A (re)loaded page numbers its pictures from 1 again: nothing it drew is on screen yet.
            if (type == "ready") have = 0
            // What the page says (never the drawing itself): one line each in the log, for the emulator test.
            if (type !in setOf("clip","proof","png","glb")) android.util.Log.i(TAG, "page $type ${data.take(160)}")
            val event = StudioEvent.parse(type, data)
            main.post { receive(event) }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Composable
    override fun Content(modifier: Modifier) {
        var size by remember { mutableStateOf(IntSize.Zero) }
        var shown by remember { mutableStateOf<ImageBitmap?>(null) }
        Box(modifier.onSizeChanged { size = it }) {
            WebPage(Modifier.fillMaxSize())
            shown?.let { Image(it, contentDescription = null, contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize()) }
            Box(Modifier.fillMaxSize().pointerInput(Unit) { touches { fx, fy, zoom, px, py -> evalJs("window.Studio.touch($fx,$fy,$zoom,$px,$py)") } })
        }
        LaunchedEffect(size) {
            if (size.width < 16 || size.height < 16) return@LaunchedEffect
            // At most ~1600 px on the long side: sharp on a phone, and a frame stays small (JPEG, ~100 KB).
            val k = minOf(1.0, 1600.0 / maxOf(size.width, size.height))
            val w = (size.width * k).toInt()
            val h = (size.height * k).toInt()
            var waiting = 0L
            var got = false
            var count = 0
            var since = System.currentTimeMillis()
            while (isActive) {
                if (!pageReady) { delay(100); continue }
                val t0 = System.currentTimeMillis()
                while (frames.tryReceive().isSuccess) Unit // a late answer to an earlier request
                val req = ++requests
                wanted = req
                evalJs("window.Studio.frame($w,$h,$req,$have)")
                val f = withTimeoutOrNull(4_000) {
                    var a = frames.receive()
                    while (a.req != req) a = frames.receive()
                    a
                }
                if (f == null) {
                    // A page that answers no frame at all is a page that cannot draw here: the plain sketch.
                    waiting += 4_000
                    if (!got && waiting >= 12_000) { receive(StudioEvent.Error("webgl-blank")); return@LaunchedEffect }
                    continue
                }
                when {
                    f.bitmap != null -> { shown = f.bitmap.asImageBitmap(); have = f.id; got = true; count++ }
                    !f.same -> { shown = null; have = 0 } // nothing drawn (cleared)
                }
                val now = System.currentTimeMillis()
                if (now - since >= 2_000) {
                    // How much of the last frame is drawing (not background), for the emulator test.
                    android.util.Log.i(TAG, "frames ${w}x$h got=$got last=${f.bitmap?.let { "${it.width}x${it.height} drawn=${drawnShare(it)}" } ?: if (f.same) "same" else "none"} count=$count")
                    if (count >= 10) receive(StudioEvent.Stats((count * 1000 / (now - since)).toInt(), 0))
                    count = 0; since = now
                }
                // ~30 frames a second while it moves; a still drawing is only checked now and then.
                delay(if (f.same || f.bitmap == null) 80 else maxOf(0L, 33 - (now - t0)))
            }
        }
    }

    /**
     * Fingers over the drawing as moves for the page (D106), each a share of the view's height: one finger
     * turns ([onMove] fx, fy), two or more zoom (ratio of their spread) and pan (their middle's move).
     * Every touch is taken here, so the WebView underneath never turns the drawing a second time.
     */
    private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.touches(
        onMove: (fx: Float, fy: Float, zoom: Float, px: Float, py: Float) -> Unit,
    ) = awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false).consume()
        var moved = 0f
        var gestures = 0
        while (true) {
            val ev = awaitPointerEvent()
            val down = ev.changes.filter { it.pressed && it.previousPressed }
            val h = size.height.coerceAtLeast(1).toFloat()
            if (down.size == 1) {
                val d = down[0].position - down[0].previousPosition
                if (d.x != 0f || d.y != 0f) { onMove(d.x / h, d.y / h, 0f, 0f, 0f); moved += d.getDistance(); gestures++ }
            } else if (down.size >= 2) {
                val a = down[0]; val b = down[1]
                val before = (a.previousPosition - b.previousPosition).getDistance()
                val now = (a.position - b.position).getDistance()
                val mid = (a.position + b.position) / 2f - (a.previousPosition + b.previousPosition) / 2f
                val zoom = if (before > 1f && now > 1f) now / before else 1f
                if (zoom != 1f || mid.x != 0f || mid.y != 0f) { onMove(0f, 0f, zoom, mid.x / h, mid.y / h); moved += mid.getDistance(); gestures++ }
            }
            ev.changes.forEach { it.consume() }
            if (ev.changes.none { it.pressed }) break
        }
        if (gestures > 0) android.util.Log.i(TAG, "touch moves=$gestures distance=${moved.toInt()}")
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Composable
    private fun WebPage(modifier: Modifier) {
        // Android may end the page's own process for memory; without an answer to that it closes Rick too (D142).
        // The page is opened again (its drawing comes back with "ready"); after a few times the plain sketch is used.
        var lost by remember { mutableStateOf(0) }
        key(lost) { AndroidView(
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
                        override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                            android.util.Log.w(TAG, "page process ended (crashed=${detail.didCrash()})")
                            if (web === view) { web = null; pageStarting(); have = 0 }
                            if (lost < MAX_LOST_PAGES) lost++ else receive(StudioEvent.Error("webgl-blank"))
                            return true
                        }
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
        ) }
    }

    override fun dispose() { main.post { web?.destroy(); web = null } }

    companion object {
        private const val TAG = "RickStudio"

        /** How often a page whose process Android ended is opened again. */
        private const val MAX_LOST_PAGES = 3

        /** The share of a frame that differs from its corner colour, in percent (a coarse 32×32 look). */
        private fun drawnShare(b: Bitmap): Int = runCatching {
            val bg = b.getPixel(1, 1)
            var n = 0
            for (j in 0 until 32) for (i in 0 until 32) {
                val c = b.getPixel(i * (b.width - 1) / 31, j * (b.height - 1) / 31)
                val d = kotlin.math.abs(((c shr 16) and 0xFF) - ((bg shr 16) and 0xFF)) + kotlin.math.abs(((c shr 8) and 0xFF) - ((bg shr 8) and 0xFF)) + kotlin.math.abs((c and 0xFF) - (bg and 0xFF))
                if (d > 60) n++
            }
            n * 100 / 1024
        }.getOrDefault(-1)

        const val PAGE_URL = "file:///android_asset/${WebStudioSurface.PAGE}"

        /** A JPEG / PNG as a small pixel copy for the Studio's photo to 3D (D64); the photo's own rotation is applied. */
        fun decode(bytes: ByteArray, maxSide: Int): io.github.ahmetdurmus1218.jarvis.core.studio.ImageTo3D.Pixels? = runCatching {
            val src = android.graphics.ImageDecoder.createSource(java.nio.ByteBuffer.wrap(bytes))
            val bmp = android.graphics.ImageDecoder.decodeBitmap(src) { d, info, _ ->
                val k = minOf(1.0, maxSide.toDouble() / maxOf(info.size.width, info.size.height))
                d.setTargetSize(maxOf(1, (info.size.width * k).toInt()), maxOf(1, (info.size.height * k).toInt()))
                d.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
            }
            val px = IntArray(bmp.width * bmp.height)
            bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
            bmp.recycle()
            io.github.ahmetdurmus1218.jarvis.core.studio.ImageTo3D.Pixels(bmp.width, bmp.height, px)
        }.getOrNull()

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
