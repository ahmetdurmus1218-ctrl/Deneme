package io.github.ahmetdurmus1218.jarvis.desktop

import io.github.ahmetdurmus1218.jarvis.core.models.LockedItem
import io.github.ahmetdurmus1218.jarvis.desktop.kapi.DesktopKapi
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** "Bul": model files already on the PC are taken over after a hash check, never downloaded again. */
class DesktopModelStorageTest {
    private val tmp = Files.createTempDirectory("model-search").toFile()

    private fun item(name: String, body: ByteArray, id: String = name) = File(tmp, "probe-$id").let { f ->
        f.writeBytes(body)
        val (sha, size) = DesktopKapi.sha256(f)
        f.delete()
        LockedItem(id, "llm", listOf("desktop"), id, "g", "https://huggingface.co/x/$name", "huggingface.co", name, size, sha, "r", "o")
    }

    @Test
    fun findsLinksAndVerifiesAFileInDownloads() = runBlocking {
        val body = ByteArray(4096) { (it * 7).toByte() }
        val model = item("model.gguf", body)
        val downloads = File(tmp, "Downloads/sub").apply { mkdirs() }
        File(downloads, "Model.GGUF").writeBytes(body) // name case does not matter
        val storage = DesktopModelStorage(File(tmp, "data/models"), File(tmp, "data/partial")) { listOf(File(tmp, "Downloads")) }
        val seen = mutableListOf<String>()
        assertEquals(setOf(model.id), storage.adoptExisting(listOf(model)) { seen += it.id })
        assertEquals(listOf(model.id), seen)
        assertTrue(storage.isInstalled(model))
        assertTrue(File(downloads, "Model.GGUF").isFile, "the user's own copy is left where it was")
        assertEquals(body.toList(), File(storage.pathOf(model)).readBytes().toList())
        // Second run: nothing left to find.
        assertEquals(emptySet(), storage.adoptExisting(listOf(model)))
    }

    @Test
    fun aWrongDownloadIsSetAsideNeverDeleted() {
        val model = item("brain.gguf", ByteArray(64) { 3 })
        val partial = File(tmp, "data/partial").apply { mkdirs() }
        val storage = DesktopModelStorage(File(tmp, "data/models"), partial) { emptyList() }
        repeat(2) {
            File(partial, model.sha256 + ".part").writeBytes(ByteArray(64) { 9 })
            File(partial, model.sha256 + ".prefix").writeText("x")
            storage.quarantine(model, File(partial, model.sha256 + ".part").path)
        }
        val kept = storage.quarantinedFiles()
        assertEquals(listOf("brain-2.gguf" to 64L, "brain.gguf" to 64L), kept, "both kept, nothing overwritten")
        assertFalse(storage.isInstalled(model))
        assertEquals(0L, storage.partialBytes(model), "the next download starts a fresh file")
        assertFalse(File(partial, model.sha256 + ".prefix").exists())
        storage.deleteQuarantined("../models/../../escape")
        storage.deleteQuarantined("brain.gguf")
        assertEquals(listOf("brain-2.gguf" to 64L), storage.quarantinedFiles())
    }

    @Test
    fun aFileWithTheRightNameButOtherContentIsNotTakenOver() = runBlocking {
        val model = item("voice.onnx", ByteArray(100) { 1 })
        val dir = File(tmp, "Desktop").apply { mkdirs() }
        File(dir, "voice.onnx").writeBytes(ByteArray(100) { 2 }) // same size, different bytes
        val storage = DesktopModelStorage(File(tmp, "d/models"), File(tmp, "d/partial")) { listOf(dir) }
        var candidates = 0
        assertEquals(emptySet(), storage.adoptExisting(listOf(model)) { candidates++ })
        assertEquals(1, candidates, "it was looked at")
        assertFalse(storage.isInstalled(model))
        assertTrue(File(tmp, "d/partial").listFiles().orEmpty().isEmpty(), "no leftover temp file")
    }

    @Test
    fun ollamaBlobsAreFoundByTheirHashName() = runBlocking {
        val body = ByteArray(2048) { (it % 13).toByte() }
        val model = item("qwen.gguf", body)
        val blobs = File(tmp, "ollama/blobs").apply { mkdirs() }
        File(blobs, "sha256-${model.sha256}").writeBytes(body)
        val storage = DesktopModelStorage(File(tmp, "o/models"), File(tmp, "o/partial")) { listOf(blobs) }
        assertEquals(setOf(model.id), storage.adoptExisting(listOf(model)))
    }

    @Test
    fun aFolderTheUserAddedIsSearchedToo() = runBlocking {
        val body = ByteArray(512) { 9 }
        val model = item("wiki.zim", body)
        val usb = File(tmp, "E-drive/Modeller").apply { mkdirs() }
        File(usb, "wiki.zim").writeBytes(body)
        val storage = DesktopModelStorage(File(tmp, "u/models"), File(tmp, "u/partial")) { emptyList() }
        assertEquals(emptySet(), storage.adoptExisting(listOf(model)))
        storage.addSearchFolder(usb)
        assertEquals(setOf(model.id), storage.adoptExisting(listOf(model)))
    }

    @Test
    fun theOldJarvisFolderIsMovedOnceSoNothingIsDownloadedAgain() {
        val base = File(tmp, "LocalAppData")
        val legacy = File(base, "Jarvis/models").apply { mkdirs() }
        File(legacy, "m.gguf").writeText("x")
        val dir = dataDirIn(base)
        assertEquals(DATA_FOLDER, dir.name)
        assertTrue(File(dir, "models/m.gguf").isFile)
        assertFalse(File(base, "Jarvis/models").exists())
        // Later starts leave an existing data folder alone.
        File(base, "Jarvis/models").mkdirs()
        assertEquals(dir, dataDirIn(base))
        assertTrue(File(base, "Jarvis/models").exists())
    }

    /** D131: the MSI's uninstall (every update) removes its install folder; data must live elsewhere. */
    @Test
    fun dataLeavesTheProgramFolderAndTheProgramStays() {
        val base = File(tmp, "LocalAppData2")
        val program = File(base, "Rick")
        File(program, "app").mkdirs(); File(program, "runtime").mkdirs()
        File(program, "Rick.exe").writeText("exe"); File(program, "rick-kapi.exe").writeText("exe")
        File(program, "models/.partial").mkdirs()
        File(program, "models/brain.gguf").writeText("model")
        File(program, "models/.partial/abc.part").writeText("half")
        File(program, "bin").mkdirs(); File(program, "bin/llama-server.exe").writeText("server")
        File(program, "settings.json").writeText("{}")
        val dir = dataDirIn(base)
        assertFalse(dir.canonicalPath.startsWith(program.canonicalPath + File.separator))
        assertTrue(File(dir, "models/brain.gguf").isFile)
        assertTrue(File(dir, "models/.partial/abc.part").isFile)
        assertTrue(File(dir, "bin/llama-server.exe").isFile)
        assertTrue(File(dir, "settings.json").isFile)
        // The program's own files stay where the installer put them.
        assertTrue(File(program, "Rick.exe").isFile && File(program, "app").isDirectory && File(program, "runtime").isDirectory)
        assertFalse(File(dir, "Rick.exe").exists()); assertFalse(File(dir, "app").exists())
    }

    /** The install folder name in build.gradle.kts and the data folder must never be the same. */
    @Test
    fun theInstallFolderIsNotTheDataFolder() {
        val gradle = generateSequence(File("").absoluteFile) { it.parentFile }
            .map { File(it, "desktopApp/build.gradle.kts") }.firstOrNull { it.isFile }
            ?: File("build.gradle.kts").takeIf { it.isFile }
        val text = gradle!!.readText()
        val pkg = Regex("packageName\\s*=\\s*\"([^\"]+)\"").find(text)!!.groupValues[1]
        val installDir = Regex("installationPath\\s*=\\s*\"([^\"]+)\"").find(text)?.groupValues?.get(1) ?: pkg
        assertTrue(installDir.lowercase() != DATA_FOLDER.lowercase(), "MSI install folder $installDir is the data folder")
        assertFalse(DATA_FOLDER.lowercase().startsWith(installDir.lowercase() + "\\"))
    }
}
