package io.github.ahmetdurmus1218.jarvis.desktop.workshop

import ca.weblite.webview.swing.WebViewComponent
import io.github.ahmetdurmus1218.jarvis.core.workshop.WorkshopBox
import java.awt.GraphicsEnvironment
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.swing.JWindow
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.assertFalse

class WindowsWorkshopVisibilityProbeTest {
    private data class Result(val nativeReady: Boolean, val loaded: Boolean, val pong: Boolean, val last: String)

    private fun sample(server: BoxServer, visible: Boolean): Result {
        val id = if (visible) "onscreen" else "offscreen"
        val page = server.put(id, """<!doctype html><html><head><meta charset="utf-8"></head><body><p id="probe">ready</p><script>if(typeof window.rickPost==='function') window.rickPost('probe-ready');</script></body></html>""", WorkshopBox.WEB_CSP)
        val pong = CountDownLatch(1)
        lateinit var view: WebViewComponent
        lateinit var window: JWindow
        SwingUtilities.invokeAndWait {
            view = WebViewComponent.create()
            view.setNavigationHandler { e -> server.allows(e.url()) }
            view.addJavascriptCallback("rickPost") { if ("probe-ready" in it) pong.countDown() }
            window = JWindow().apply {
                focusableWindowState = false
                contentPane.add(view)
                setSize(350, 220)
                val bounds = GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration.bounds
                if (visible) setLocation(bounds.x + 15, bounds.y + 15) else setLocation(-30000, -30000)
                isVisible = true
            }
            view.setUrl(page)
        }
        try {
            var nativeReady = false
            var loaded = false
            var last = "no evaluation"
            val limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(12)
            while (System.nanoTime() < limit && (!loaded || pong.count != 0L)) {
                try {
                    var evaluated: java.util.concurrent.CompletableFuture<String>? = null
                    SwingUtilities.invokeAndWait {
                        evaluated = view.evalAsync("return [document.readyState, !!document.getElementById('probe'), typeof window.rickPost];")
                    }
                    last = evaluated!!.get(800, TimeUnit.MILLISECONDS)
                    nativeReady = true
                    loaded = "true" in last
                } catch (e: Exception) { last = (e.cause ?: e).toString() }
                Thread.sleep(150)
            }
            return Result(nativeReady, loaded, pong.count == 0L, last)
        } finally {
            SwingUtilities.invokeAndWait { view.dispose(); window.dispose() }
            server.remove(id)
        }
    }

    @Test
    fun compareOffscreenAndOnscreenWindowsWebViewBoot() {
        if (!System.getProperty("os.name").startsWith("Windows", ignoreCase = true)) return
        BoxServer(preferredPort = 0).use { server ->
            val offscreen = sample(server, false)
            val onscreen = sample(server, true)
            val observed = "offscreen=$offscreen; onscreen=$onscreen"
            assertTrue(onscreen.nativeReady && onscreen.loaded && onscreen.pong, observed)
            assertFalse(offscreen.nativeReady && offscreen.loaded && offscreen.pong, observed)
        }
    }
}
