package io.github.ahmetdurmus1218.jarvis.desktop.proc

import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.win32.StdCallLibrary
import java.io.File

/**
 * D134: Rick's helper programs (llama-server with the brain, kiwix-serve, the picture and music engines)
 * must never outlive Rick. The user found two llama-server copies holding the memory after Rick had closed.
 *
 * - [adopt]: on Windows every helper is put into one job object that ends its programs when Rick's process
 *   ends in any way (closed, crashed, ended from Task Manager): Windows closes the job's handle and kills them.
 * - [sweepOrphans]: when Rick starts, helpers left by an older version (or a run before this fix) are ended;
 *   only programs whose file lies in Rick's own bin folders, so nothing else on the PC is touched.
 */
object ChildProcesses {
    val isWindows: Boolean get() = System.getProperty("os.name").orEmpty().startsWith("Windows")

    @Suppress("FunctionName")
    private interface Kernel32 : StdCallLibrary {
        fun CreateJobObjectW(attributes: Pointer?, name: WString?): Pointer?
        fun SetInformationJobObject(job: Pointer, infoClass: Int, info: Pointer, length: Int): Boolean
        fun AssignProcessToJobObject(job: Pointer, process: Pointer): Boolean
        fun OpenProcess(access: Int, inherit: Boolean, pid: Int): Pointer?
        fun CloseHandle(handle: Pointer): Boolean
    }

    private const val JOB_OBJECT_EXTENDED_LIMIT_INFORMATION = 9
    private const val JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE = 0x2000
    private const val PROCESS_SET_QUOTA = 0x0100
    private const val PROCESS_TERMINATE = 0x0001

    /** JOBOBJECT_EXTENDED_LIMIT_INFORMATION on 64-bit Windows: 144 bytes, LimitFlags at byte 16. */
    const val EXTENDED_LIMIT_SIZE = 144
    const val LIMIT_FLAGS_OFFSET = 16

    private val kernel: Kernel32? by lazy {
        if (!isWindows) null else runCatching { Native.load("kernel32", Kernel32::class.java) }.getOrNull()
    }

    /** The job, kept open for Rick's whole life; its handle closes only when Rick's process ends. */
    private val job: Pointer? by lazy {
        val k = kernel ?: return@lazy null
        runCatching {
            val h = k.CreateJobObjectW(null, null) ?: return@runCatching null
            val info = Memory(EXTENDED_LIMIT_SIZE.toLong()).apply { clear(); setInt(LIMIT_FLAGS_OFFSET.toLong(), JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE) }
            if (!k.SetInformationJobObject(h, JOB_OBJECT_EXTENDED_LIMIT_INFORMATION, info, EXTENDED_LIMIT_SIZE)) {
                k.CloseHandle(h)
                null
            } else h
        }.getOrNull()
    }

    /** Puts [process] into Rick's job (Windows); elsewhere, or if Windows refuses, the exit hook still ends it. */
    fun adopt(process: Process): Process {
        val k = kernel ?: return process
        val j = job ?: return process
        runCatching {
            val h = k.OpenProcess(PROCESS_SET_QUOTA or PROCESS_TERMINATE, false, process.pid().toInt()) ?: return@runCatching
            try { k.AssignProcessToJobObject(j, h) } finally { k.CloseHandle(h) }
        }
        return process
    }

    /**
     * Ends programs still running from [dirs] (helpers of an earlier Rick that closed without them).
     * Returns how many were ended. Call once at start, when no helper of this Rick runs yet.
     */
    /**
     * Rick's own helper folders: the data `bin` (D131), the older ones inside the program folder
     * (%LOCALAPPDATA%\\Rick\\bin, %LOCALAPPDATA%\\Jarvis\\bin) and the music engine next to the launcher.
     */
    fun helperDirs(dataDir: File, localAppData: File?, engineDir: File?): List<File> = buildList {
        add(File(dataDir, "bin"))
        localAppData?.let { add(File(it, "Rick${File.separator}bin")); add(File(it, "Jarvis${File.separator}bin")) }
        engineDir?.let(::add)
    }.distinctBy { runCatching { it.canonicalPath }.getOrDefault(it.path) }

    private var instanceLock: java.nio.channels.FileLock? = null

    /**
     * True when this is the only Rick running (held until Rick's process ends). A second Rick must not start:
     * it would load a second brain beside the first and fill the memory, and its start-up sweep would end the
     * first Rick's helpers. Answers true if the lock file cannot be made at all, so Rick still opens.
     */
    @Synchronized
    fun holdSingleInstance(dataDir: File): Boolean {
        if (instanceLock != null) return true
        return runCatching {
            dataDir.mkdirs()
            val ch = java.io.RandomAccessFile(File(dataDir, "rick.kilit"), "rw").channel
            val lock = runCatching { ch.tryLock() }.getOrNull()
            if (lock == null) { ch.close(); false } else { instanceLock = lock; true }
        }.getOrDefault(true)
    }

    fun sweepOrphans(dirs: List<File>, all: () -> Sequence<ProcessHandle> = { ProcessHandle.allProcesses().iterator().asSequence() }): Int {
        // Both spellings of each folder: Windows may report a path in its short 8.3 form (RUNNER~1) or in full.
        val roots = dirs.flatMap { d -> listOfNotNull(d.absolutePath, runCatching { d.canonicalPath }.getOrNull()) }
            .map { slashes(it).lowercase().trimEnd('\\') + "\\" }.distinct()
        if (roots.isEmpty()) return 0
        val me = ProcessHandle.current().pid()
        var ended = 0
        for (h in all()) {
            if (h.pid() == me) continue
            val raw = h.info().command().orElse(null) ?: continue
            val forms = listOfNotNull(raw, runCatching { File(raw).canonicalPath }.getOrNull()).map { slashes(it).lowercase() }
            if (forms.none { cmd -> roots.any { cmd.startsWith(it) } }) continue
            h.descendants().forEach { it.destroyForcibly() }
            if (h.destroyForcibly()) ended++
        }
        return ended
    }

    private fun slashes(path: String) = path.replace('/', '\\')
}
