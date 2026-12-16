package io.github.ahmetdurmus1218.jarvis.desktop

import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Drain output concurrently so a hung encoder cannot prevent the timeout from firing. */
internal fun runMediaProcess(args: List<String>, timeout: Long, unit: TimeUnit): String {
    val process = ProcessBuilder(args).redirectErrorStream(true).start().let(io.github.ahmetdurmus1218.jarvis.desktop.proc.ChildProcesses::adopt)
    try {
        val output = FutureTask {
            process.inputStream.bufferedReader().use { reader ->
                val buffer = CharArray(4096)
                val log = StringBuilder()
                while (true) {
                    val count = reader.read(buffer)
                    if (count < 0) break
                    log.append(buffer, 0, count)
                    if (log.length > 32768) log.delete(0, log.length - 32768)
                }
                log.toString()
            }
        }
        thread(isDaemon = true, name = "rick-media-output") { output.run() }
        if (!process.waitFor(timeout, unit)) error("ffmpeg timed out")
        val text = output.get(2, TimeUnit.SECONDS)
        check(process.exitValue() == 0) { "ffmpeg failed (${process.exitValue()}): ${text.takeLast(400)}" }
        return text
    } finally {
        if (process.isAlive) process.destroyForcibly()
    }
}
