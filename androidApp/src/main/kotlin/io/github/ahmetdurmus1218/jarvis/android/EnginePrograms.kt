package io.github.ahmetdurmus1218.jarvis.android

import java.io.File
import java.nio.file.Files

/** Rick's own programs that run next to the app, as the system lists them. An app sees only its own there. */
internal object EnginePrograms {
    /** The programs that were started from a file with this name. */
    fun running(file: String): Set<Int> = File("/proc").list().orEmpty().mapNotNull { it.toIntOrNull() }.filterTo(mutableSetOf()) { pid ->
        runCatching { Files.readSymbolicLink(File("/proc/$pid/exe").toPath()).fileName.toString() == file }.getOrDefault(false)
    }

    /** Waits until these have left; a program is listed until its memory is given back. Returns the ones that are still there at the end. */
    fun awaitGone(programs: Set<Int>, ms: Long): Set<Int> {
        val until = System.nanoTime() + ms * 1_000_000
        while (true) {
            val left = programs.filterTo(mutableSetOf()) { File("/proc/$it").exists() }
            if (left.isEmpty() || System.nanoTime() > until) return left
            Thread.sleep(20)
        }
    }
}
