package io.github.ahmetdurmus1218.jarvis.android

import android.content.Context
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.os.Build
import android.util.Log
import io.github.ahmetdurmus1218.jarvis.core.llm.ChipFailure
import io.github.ahmetdurmus1218.jarvis.core.llm.ChipHost
import io.github.ahmetdurmus1218.jarvis.core.llm.ChipLines
import io.github.ahmetdurmus1218.jarvis.core.llm.ChipLink
import io.github.ahmetdurmus1218.jarvis.core.models.BundleFolder
import io.github.ahmetdurmus1218.jarvis.core.models.FileBundle
import io.github.ahmetdurmus1218.jarvis.core.models.LockedItem
import java.io.File
import java.io.IOException
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Runs the 35B's engine (D169) as a program of its own next to Rick: if it falls over, Rick stays up. The two speak over a
 * socket file in Rick's private folder; Rick has no network permission and needs none. The program ends when Rick does,
 * because it holds the other end of a pipe.
 */
class ChipPhone(
    private val context: Context,
    private val item: LockedItem,
    private val folder: File,
    /** The other brain leaves memory first. */
    private val beforeLoad: () -> Unit,
    private val onResident: (Boolean) -> Unit,
) : ChipHost {
    private val own = File(context.noBackupFilesDir, "chip").apply { mkdirs() }
    private val door = File(own, "door")
    private val secret = ByteArray(24).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
    @Volatile private var program: Process? = null

    /** The program's last lines (numbers and file names, nothing of the chat), for the reason when it ends. */
    private val log = ArrayDeque<String>()

    override fun words(): ByteArray = File(folder, WORDS).readBytes()

    override fun resident(inMemory: Boolean) = onResident(inMemory)

    @Synchronized
    override fun connect(): ChipLink {
        val exe = engine(context) ?: throw ChipFailure("Bu telefon için çip motoru yok")
        if (FileBundle.of(item)?.let { BundleFolder(it, folder).looksWhole() } != true) throw ChipFailure("Model dosyaları eksik; Ayarlar → Modeller'den dosyaları denetleyin")
        beforeLoad()
        val running = program?.takeIf { it.isAlive } ?: start(exe)
        val until = System.nanoTime() + CONNECT_MS * 1_000_000
        while (true) {
            val socket = LocalSocket()
            try {
                socket.connect(LocalSocketAddress(door.path, LocalSocketAddress.Namespace.FILESYSTEM))
                return greet(socket)
            } catch (e: IOException) {
                runCatching { socket.close() }
                if (!running.isAlive) throw ChipFailure(why("Çipin motoru açılmadı"))
                if (System.nanoTime() > until) { stop(); throw ChipFailure("Çipin motoru cevap vermedi: ${e.message}") }
                Thread.sleep(30)
            }
        }
    }

    private fun greet(socket: LocalSocket): ChipLink {
        val input = socket.inputStream.bufferedReader()
        val output = socket.outputStream
        output.write("ENGINE1 $secret\n".toByteArray())
        if (input.readLine()?.startsWith("HELLO") != true) throw IOException("no greeting")
        return object : ChipLink {
            override fun send(line: String) = synchronized(output) { output.write("$line\n".toByteArray()); output.flush() }
            override fun line(): String? = input.readLine()
            override fun close() {
                // shutdown wakes the thread that waits for the next line; close alone does not.
                runCatching { socket.shutdownInput() }
                runCatching { socket.shutdownOutput() }
                runCatching { socket.close() }
            }
        }
    }

    private fun start(exe: File): Process {
        door.delete()
        synchronized(log) { log.clear() }
        // 256 places for the experts of a layer at most; 1,250 MiB stay free for other apps until Rick says how much.
        val p = ProcessBuilder(exe.path, "grams.records", "256", "1250", "serve", door.path).directory(folder).redirectErrorStream(true).apply {
            environment().putAll(
                mapOf(
                    "KEEP" to "1", "IDLE" to "$IDLE_S", "CONTEXT" to "${io.github.ahmetdurmus1218.jarvis.core.llm.ChipBrain.WINDOW}",
                    "MAIN" to "64", "LEFT" to "1000", "SECRET" to secret, "OWN" to own.path, "LIFE" to "0",
                ),
            )
        }.start()
        program = p
        thread(name = "rick-chip-log", isDaemon = true) {
            runCatching {
                p.inputStream.bufferedReader().forEachLine { l ->
                    synchronized(log) { log += l; while (log.size > 60) log.removeFirst() }
                    Log.i(TAG, l)
                }
            }
        }
        return p
    }

    private fun why(what: String): String {
        val last = synchronized(log) { log.lastOrNull { "FAIL" in it } ?: log.lastOrNull() } ?: return what
        return if ("FAIL" in last) ChipLines.turkish(last.substringAfter("FAIL ")) else "$what: $last"
    }

    @Synchronized
    override fun stop() {
        val p = program ?: return
        program = null
        val both = EnginePrograms.running(ENGINE)
        runCatching { p.outputStream.close() } // the end of the pipe: both programs leave
        if (!runCatching { p.waitFor(3, TimeUnit.SECONDS) }.getOrDefault(false)) p.destroyForcibly()
        // The one that holds the model leaves a moment after the one that keeps the door. The next brain loads when this returns,
        // so the memory has to be back by then.
        EnginePrograms.awaitGone(both + EnginePrograms.running(ENGINE), LEAVE_MS).forEach { Log.w(TAG, "$it did not leave"); android.os.Process.killProcess(it) }
        door.delete()
    }

    companion object {
        private const val TAG = "RickChip"
        private const val LEAVE_MS = 5_000L
        const val WORDS = "tiktoken.model"
        const val ENGINE = "librickchip.so"
        private const val CONNECT_MS = 10_000L
        /** The engine gives its memory back by itself after so many seconds without a question. */
        private const val IDLE_S = 600

        /** The engine's program in this build; Android lets an app run only what was installed with it. */
        fun engine(context: Context): File? = File(context.applicationInfo.nativeLibraryDir, ENGINE).takeIf { it.canExecute() }

        /**
         * The files were made for one chip, the Dimensity 9500 (MT6993), and run on no other. The stand-in engine of the
         * emulator tests is the only one that is built for x86_64, and no release has it.
         */
        fun supported(context: Context): Boolean =
            engine(context) != null && (Build.SOC_MODEL.substringBefore('-').trim() == "MT6993" || Build.SUPPORTED_ABIS.firstOrNull() == "x86_64")
    }
}
