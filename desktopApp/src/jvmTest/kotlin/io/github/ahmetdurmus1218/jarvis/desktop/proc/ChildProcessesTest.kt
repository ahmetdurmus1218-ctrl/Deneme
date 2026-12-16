package io.github.ahmetdurmus1218.jarvis.desktop.proc

import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import java.time.Duration
import java.time.Instant
import java.util.Optional
import java.util.concurrent.CompletableFuture
import java.util.stream.Stream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ChildProcessesTest {
    private class FakeProcess(private val pid: Long, private val command: String?) : ProcessHandle {
        var ended = false
        override fun pid() = pid
        override fun parent(): Optional<ProcessHandle> = Optional.empty()
        override fun children(): Stream<ProcessHandle> = Stream.empty()
        override fun descendants(): Stream<ProcessHandle> = Stream.empty()
        override fun info(): ProcessHandle.Info = object : ProcessHandle.Info {
            override fun command(): Optional<String> = Optional.ofNullable(command)
            override fun commandLine(): Optional<String> = Optional.empty()
            override fun arguments(): Optional<Array<String>> = Optional.empty()
            override fun startInstant(): Optional<Instant> = Optional.empty()
            override fun totalCpuDuration(): Optional<Duration> = Optional.empty()
            override fun user(): Optional<String> = Optional.empty()
        }
        override fun onExit(): CompletableFuture<ProcessHandle> = CompletableFuture()
        override fun supportsNormalTermination() = true
        override fun destroy(): Boolean { ended = true; return true }
        override fun destroyForcibly(): Boolean { ended = true; return true }
        override fun isAlive() = !ended
        override fun compareTo(other: ProcessHandle) = pid.compareTo(other.pid())
    }

    @Test
    fun onlyRicksOwnLeftoverHelpersAreEnded() {
        val root = Files.createTempDirectory("rick-procs").toFile()
        val bin = File(root, "RickVeri/bin").apply { mkdirs() }
        val server = FakeProcess(11, File(bin, "llama-b12977/llama-server.exe").path)
        val oldBin = File(root, "Rick/bin").apply { mkdirs() }
        val oldServer = FakeProcess(12, File(oldBin, "llama-server.exe").path)
        val headset = FakeProcess(13, File(root, "SteelSeries/GG/SteelSeriesGG.exe").path)
        val lookalike = FakeProcess(14, File(root, "RickVeri/binary/llama-server.exe").path)
        val unknown = FakeProcess(15, null)
        val me = FakeProcess(ProcessHandle.current().pid(), File(bin, "java.exe").path)
        val all = listOf(server, oldServer, headset, lookalike, unknown, me)

        val ended = ChildProcesses.sweepOrphans(listOf(bin, oldBin)) { all.asSequence() }

        assertEquals(2, ended)
        assertTrue(server.ended && oldServer.ended)
        assertFalse(headset.ended, "other programs on the PC are never touched")
        assertFalse(lookalike.ended, "a folder that only starts with the same name is not Rick's")
        assertFalse(unknown.ended || me.ended)
        assertEquals(0, ChildProcesses.sweepOrphans(emptyList()) { all.asSequence() })
    }

    @Test
    fun helperFoldersCoverTheOldAndNewPlaces() {
        val local = Files.createTempDirectory("rick-local").toFile()
        val dirs = ChildProcesses.helperDirs(File(local, "RickVeri"), local, File(local, "Rick/acestep"))
        assertEquals(
            listOf("RickVeri/bin", "Rick/bin", "Jarvis/bin", "Rick/acestep").map { File(local, it).path },
            dirs.map { it.path },
        )
        assertEquals(listOf(File(local, "RickVeri/bin").path), ChildProcesses.helperDirs(File(local, "RickVeri"), null, null).map { it.path })
    }

    @Test
    fun aSecondRickDoesNotStart() {
        val dir = Files.createTempDirectory("rick-lock").toFile()
        // Another Rick holds the lock (a lock from a second channel stands for another process).
        RandomAccessFile(File(dir, "rick.kilit"), "rw").channel.use { other ->
            other.lock().use { assertFalse(ChildProcesses.holdSingleInstance(dir)) }
        }
        assertTrue(ChildProcesses.holdSingleInstance(dir))
        assertTrue(ChildProcesses.holdSingleInstance(dir), "the same Rick asking again keeps its lock")
    }

    @Test
    fun theJobLayoutMatchesWindows64() {
        assertEquals(144, ChildProcesses.EXTENDED_LIMIT_SIZE)
        assertEquals(16, ChildProcesses.LIMIT_FLAGS_OFFSET)
    }
}
