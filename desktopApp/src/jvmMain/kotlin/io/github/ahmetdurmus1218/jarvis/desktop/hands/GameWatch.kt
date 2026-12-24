package io.github.ahmetdurmus1218.jarvis.desktop.hands

import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import com.sun.jna.win32.StdCallLibrary
import io.github.ahmetdurmus1218.jarvis.core.pc.PcGames

/**
 * Notices a game in front (D150), so Rick's brain leaves the graphics card to it. Looks every few seconds at which
 * program has the screen: only its file's place, nothing of what it shows.
 */
class GameWatch(private val path: () -> String? = ::frontProgram, private val everyMs: Long = 5_000, private val onChange: (Boolean) -> Unit) {
    @Volatile var gaming = false
        private set
    @Volatile private var on = true

    fun start(): GameWatch {
        kotlin.concurrent.thread(isDaemon = true, name = "rick-games") {
            while (on) {
                runCatching { check() }
                try { Thread.sleep(everyMs) } catch (_: InterruptedException) { return@thread }
            }
        }
        return this
    }

    internal fun check() {
        val now = PcGames.isGame(path())
        if (now == gaming) return
        gaming = now
        onChange(now)
    }

    fun stop() { on = false }

    @Suppress("FunctionName")
    private interface User32 : StdCallLibrary {
        fun GetForegroundWindow(): Pointer?
        fun GetWindowThreadProcessId(window: Pointer, pid: IntByReference): Int
    }

    companion object {
        private val user by lazy {
            if (!System.getProperty("os.name").orEmpty().startsWith("Windows")) null else runCatching { Native.load("user32", User32::class.java) }.getOrNull()
        }

        /** The file of the program whose window is in front; null when Windows does not say. */
        fun frontProgram(): String? {
            val u = user ?: return null
            val pid = IntByReference()
            u.GetWindowThreadProcessId(u.GetForegroundWindow() ?: return null, pid)
            return ProcessHandle.of(pid.value.toLong()).flatMap { it.info().command() }.orElse(null)
        }
    }
}
