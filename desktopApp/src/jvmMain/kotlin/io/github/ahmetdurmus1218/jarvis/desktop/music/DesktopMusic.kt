package io.github.ahmetdurmus1218.jarvis.desktop.music

import io.github.ahmetdurmus1218.jarvis.core.media.MusicPlan
import io.github.ahmetdurmus1218.jarvis.ui.MadeFile
import io.github.ahmetdurmus1218.jarvis.ui.MusicMaker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Songs on the PC (D111) with acestep.cpp (MIT): `ace-lm` writes the audio codes for the lyrics and
 * style, `ace-synth` turns them into an MP3. Both are plain local programs shipped in the app's
 * `acestep` folder (built in CI at a pinned commit, blocked by Rick's firewall like the other
 * helpers); the four GGUF models come through the approved, hash-checked download.
 *
 * Nothing here reaches the network: the programs read only the request file and the models folder.
 */
class DesktopMusic(
    private val models: File,
    private val engineDir: File?,
    private val outDir: () -> File,
    private val modelsInstalled: () -> Boolean,
    private val log: (String) -> Unit = {},
) : MusicMaker {
    override val group = GROUP

    private fun exe(name: String): File? {
        val dir = engineDir ?: return null
        return listOf("$name.exe", name).map { File(dir, it) }.firstOrNull { it.isFile }
    }

    override fun missing(): String? =
        if (exe("ace-lm") == null || exe("ace-synth") == null) ENGINE_MISSING else null

    override fun ready(): Boolean = missing() == null && modelsInstalled()

    override suspend fun make(song: MusicPlan.Song, progress: (String) -> Unit): MadeFile = withContext(Dispatchers.IO) {
        val lm = exe("ace-lm") ?: error(ENGINE_MISSING)
        val synth = exe("ace-synth") ?: error(ENGINE_MISSING)
        val work = java.nio.file.Files.createTempDirectory("rick-music").toFile()
        try {
            val request = File(work, "request.json")
            request.writeText(MusicPlan.request(song, LM_MODEL, SYNTH_MODEL))
            progress(if (song.instrumental) "Ezgiyi kuruyorum…" else "Ezgiyi sözlere göre kuruyorum…")
            step(lm, listOf("--models", models.absolutePath, "--request", request.absolutePath), work)
            val planned = File(work, "request0.json").takeIf { it.isFile } ?: error("ace-lm bir plan yazmadı")
            progress(if (song.instrumental) "Çalıyorum…" else "Söylüyorum…")
            step(synth, listOf("--models", models.absolutePath, "--request", planned.absolutePath), work)
            val mp3 = File(work, "request00.mp3").takeIf { it.isFile && it.length() > 0 } ?: error("ace-synth ses yazmadı")
            val out = fresh(MusicPlan.fileName(song) + ".mp3")
            mp3.copyTo(out)
            MadeFile(out.name, out.absolutePath)
        } finally {
            work.deleteRecursively()
        }
    }

    /**
     * One step on the best device (the graphics card through Vulkan); when the card cannot (no room
     * next to the chat model, an old driver), the same step again on the processor.
     */
    private suspend fun step(exe: File, args: List<String>, dir: File) {
        try {
            run(exe, args, dir)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            log("${exe.name} on the best device failed (${e.message}); again on the CPU")
            run(exe, args + listOf("--device", "CPU"), dir)
        }
    }

    /** One engine run; the whole run stops when the user stops Rick (the coroutine is cancelled). */
    private suspend fun run(exe: File, args: List<String>, dir: File) {
        val logFile = File(dir, exe.nameWithoutExtension + ".log")
        val p = ProcessBuilder(listOf(exe.absolutePath) + args)
            .directory(dir)
            .redirectErrorStream(true)
            .redirectOutput(logFile)
            .redirectInput(ProcessBuilder.Redirect.from(nullFile()))
            .start().let(io.github.ahmetdurmus1218.jarvis.desktop.proc.ChildProcesses::adopt)
        try {
            val deadline = System.nanoTime() + TimeUnit.MINUTES.toNanos(STEP_MINUTES)
            while (!p.waitFor(300, TimeUnit.MILLISECONDS)) {
                currentCoroutineContext().ensureActive()
                if (System.nanoTime() > deadline) error("${exe.name} çok uzun sürdü")
            }
            if (p.exitValue() != 0) {
                val tail = runCatching { logFile.readLines().takeLast(8).joinToString("\n") }.getOrDefault("")
                log("${exe.name} exit ${p.exitValue()}\n$tail")
                error("${exe.nameWithoutExtension} çalışamadı (kod ${p.exitValue()})")
            }
        } finally {
            if (p.isAlive) {
                p.descendants().forEach { it.destroyForcibly() }
                p.destroyForcibly()
            }
            if (!currentCoroutineContext().isActive) log("${exe.name} stopped")
        }
    }

    private fun nullFile() = File(if (System.getProperty("os.name").lowercase().startsWith("windows")) "NUL" else "/dev/null")

    /** A free name in the output folder. */
    private fun fresh(name: String): File {
        val dir = outDir().apply { mkdirs() }
        val base = name.substringBeforeLast('.')
        var f = File(dir, name)
        var n = 2
        while (f.exists()) {
            f = File(dir, "$base ($n).mp3")
            n++
        }
        return f
    }

    companion object {
        const val GROUP = "music-ace"
        const val LM_MODEL = "acestep-5Hz-lm-1.7B-Q8_0.gguf"
        const val SYNTH_MODEL = "acestep-v15-turbo-Q8_0.gguf"
        const val STEP_MINUTES = 30L
        const val ENGINE_MISSING = "Müzik motoru (ACE-Step) bu kurulumda yok. Rick PC'nin son sürümünü kurun."

        /** The `acestep` folder next to the installed launcher, or RICK_ACESTEP (development and tests). */
        fun engineDir(): File? {
            System.getenv("RICK_ACESTEP")?.let(::File)?.takeIf { it.isDirectory }?.let { return it }
            val app = System.getProperty("jpackage.app-path")?.let(::File)?.takeIf { it.isFile } ?: return null
            return File(app.parentFile, "acestep").takeIf { it.isDirectory }
        }
    }
}
