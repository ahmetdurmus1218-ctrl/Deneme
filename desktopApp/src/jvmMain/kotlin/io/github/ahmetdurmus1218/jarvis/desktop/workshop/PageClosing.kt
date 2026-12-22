package io.github.ahmetdurmus1218.jarvis.desktop.workshop

import ca.weblite.webview.EmbeddedWebView
import ca.weblite.webview.swing.WebViewComponent
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.win32.StdCallLibrary
import java.awt.BorderLayout
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import javax.swing.JPanel

/**
 * Closes a page of the system WebView without bringing Rick down (D143). webview.dll (1.14.1, and 1.16.0 too) tells the
 * page's own Windows thread to end and frees the page's memory at once, without waiting for that thread, which is still
 * closing the page with that memory. When something else got the memory in between, the whole of Rick ended with
 * 0xC0000005 (caught with a debugger on Windows, three times at the same instruction).
 *
 * So the thread is ended first, in the way Windows offers for it (WM_QUIT makes its message loop end and it closes the page
 * itself), and only when it is gone the library may free the page. A thread that does not end in time keeps its page: a
 * little memory stays used until Rick closes, which is better than a crash.
 */
object PageClosing {
    @Suppress("FunctionName")
    private interface Kernel32 : StdCallLibrary {
        fun GetCurrentThreadId(): Int
        fun OpenThread(access: Int, inherit: Boolean, id: Int): Pointer?
        fun WaitForSingleObject(handle: Pointer, millis: Int): Int
        fun CloseHandle(handle: Pointer): Boolean
    }

    @Suppress("FunctionName")
    private interface User32 : StdCallLibrary {
        fun PostQuitMessage(code: Int)
    }

    private const val SYNCHRONIZE = 0x00100000
    const val WAIT_MS = 5_000L

    /** On the Swing thread the screen stands still meanwhile, so it waits less. */
    private const val SCREEN_WAIT_MS = 2_000L

    /** Pages whose thread did not end in time and that were left alone. */
    @Volatile var leftAlone = 0
        private set

    private val onWindows = System.getProperty("os.name").orEmpty().startsWith("Windows")
    private val kernel by lazy { Native.load("kernel32", Kernel32::class.java) }
    private val user by lazy { Native.load("user32", User32::class.java) }

    /** The component's native page; null when it was never shown, is closed already, or the library changed its insides. */
    private val inside = runCatching {
        Class.forName("ca.weblite.webview.swing.WebViewHeavyweightComponent").getDeclaredField("embedded").apply { isAccessible = true }
    }.getOrNull()

    /** Ends the page's thread and waits for it, at most [waitMs]. May be called on any thread; the page is closed with [dispose] after. */
    fun endThread(view: WebViewComponent, waitMs: Long = WAIT_MS) {
        if (!onWindows) return
        val field = inside?.takeIf { it.declaringClass.isInstance(view) } ?: return
        val page = field.get(view) as? EmbeddedWebView ?: return
        val until = System.nanoTime() + waitMs * 1_000_000
        fun left() = ((until - System.nanoTime()) / 1_000_000).coerceAtLeast(0)
        val ended = runCatching {
            val thread = CompletableFuture<Pointer?>()
            page.dispatch {
                // Now on the page's own thread.
                thread.complete(runCatching { kernel.OpenThread(SYNCHRONIZE, false, kernel.GetCurrentThreadId()) }.getOrNull())
                user.PostQuitMessage(0)
            }
            val handle = thread.get(left(), TimeUnit.MILLISECONDS) ?: return@runCatching false
            try { kernel.WaitForSingleObject(handle, left().toInt()) == 0 } finally { kernel.CloseHandle(handle) }
        }.getOrDefault(false)
        if (!ended) {
            leftAlone++
            System.err.println("WebView thread did not end in $waitMs ms; its page is left alone")
            field.set(view, null)
        }
    }

    /** Ends the page's thread, then lets the library free the page. On the Swing thread. */
    fun close(view: WebViewComponent) {
        runCatching { endThread(view, SCREEN_WAIT_MS) }
        runCatching { view.dispose() }
    }
}

/** Holds a page in a screen. Taking a page out of a window makes the library free it, so its thread is ended before that. */
class PageHolder(private val page: WebViewComponent) : JPanel(BorderLayout()) {
    init { add(page, BorderLayout.CENTER) }

    override fun removeNotify() {
        PageClosing.close(page)
        super.removeNotify()
    }
}
