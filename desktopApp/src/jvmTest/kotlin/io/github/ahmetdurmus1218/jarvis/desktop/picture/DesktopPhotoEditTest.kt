package io.github.ahmetdurmus1218.jarvis.desktop.picture

import io.github.ahmetdurmus1218.jarvis.core.media.FileTasks.Job
import io.github.ahmetdurmus1218.jarvis.core.media.PhotoEdit
import io.github.ahmetdurmus1218.jarvis.core.models.LockedItem
import io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry
import io.github.ahmetdurmus1218.jarvis.core.models.Platform
import io.github.ahmetdurmus1218.jarvis.desktop.DesktopFileWorks
import io.github.ahmetdurmus1218.jarvis.desktop.DesktopMedia
import io.github.ahmetdurmus1218.jarvis.ui.FileDesk
import io.github.ahmetdurmus1218.jarvis.ui.GivenFile
import io.github.ahmetdurmus1218.jarvis.ui.ImportOutcome
import io.github.ahmetdurmus1218.jarvis.ui.ModelStorage
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeFalse
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Photo editing on the PC (D125) from the user's sentence to the PNG on disk. sd-cli is a stand-in script that
 * writes down its arguments and returns the reference photo; the real program was run by hand (FLUX.2 klein:
 * "make the car blue" changed only the car's colour).
 */
class DesktopPhotoEditTest {
    private val dir = Files.createTempDirectory("rick-edit").toFile()
    private val models = File(dir, "models").apply { mkdirs() }
    private val bin = File(dir, "bin").apply { mkdirs() }
    private val out = File(dir, "Rick")
    private val registry = ModelRegistry.bundled

    @AfterTest fun clean() { dir.deleteRecursively() }

    private inner class Storage(private val installed: Boolean) : ModelStorage {
        override fun isInstalled(item: LockedItem) = installed && File(models, item.fileName).isFile
        override fun pathOf(item: LockedItem) = File(models, item.fileName).absolutePath
        override fun commit(item: LockedItem, tempPath: String) {}
        override fun delete(item: LockedItem) {}
        override fun deleteTemp(tempPath: String) {}
        override fun importedUnverifiedFiles() = emptyList<String>()
        override fun keepUnverified(tempPath: String, fileName: String) {}
        override suspend fun pickAndImport(): ImportOutcome = ImportOutcome.Cancelled
    }

    private fun items() = registry.forPlatform(Platform.DESKTOP).filter { it.group == DesktopPhotoEdit.GROUP }

    /** The four files; sd-cli is a zip with a script that copies the `-r` photo to `-o` and keeps its arguments. */
    private fun install() {
        val script = listOf(
            "#!/bin/sh",
            "echo \"\$@\" > \"\$(dirname \"\$0\")/args.txt\"",
            "while [ \$# -gt 0 ]; do",
            "  case \"\$1\" in -r) r=\"\$2\"; shift ;; -o) o=\"\$2\"; shift ;; esac",
            "  shift",
            "done",
            "cp \"\$r\" \"\$o\"",
        ).joinToString("\n", postfix = "\n")
        for (it in items()) {
            val f = File(models, it.fileName)
            if (it.id == DesktopPhotoEdit.CLI) {
                ZipOutputStream(f.outputStream()).use { z ->
                    z.putNextEntry(ZipEntry("sd-cli"))
                    z.write(script.toByteArray())
                    z.closeEntry()
                }
            } else {
                f.writeText("stand-in")
            }
        }
    }

    private fun photo(w: Int, h: Int): GivenFile {
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.color = java.awt.Color.RED
        g.fillRect(w / 4, h / 4, w / 2, h / 2)
        g.dispose()
        val f = File(dir, "araba.jpg")
        ImageIO.write(img, "jpg", f)
        return GivenFile(f.name, "image/jpeg", f.absolutePath, f.length())
    }

    private fun desk(installed: Boolean, answer: String? = "Make the car blue."): Pair<FileDesk, MutableList<String>> {
        val asked = mutableListOf<String>()
        val works = DesktopFileWorks(
            DesktopMedia(Storage(installed), bin), { null }, { out },
            photoEdit = DesktopPhotoEdit(Storage(installed), bin, registry),
        )
        val desk = FileDesk(works, null, null, { system, user, _ -> asked += user; if (system == PhotoEdit.SYSTEM) answer else null }, phone = false)
        return desk to asked
    }

    @Test
    fun theLockHasEveryPartAndSharesTheBigFiles() {
        assertEquals(DesktopPhotoEdit.IDS, items().map { it.id }.toSet())
        val all = registry.lock.items
        fun same(a: String, b: String): Boolean {
            val x = all.first { it.id == a }
            val y = all.first { it.id == b }
            return x.fileName == y.fileName && x.sha256 == y.sha256 && x.size == y.size
        }
        assertTrue(same(DesktopPhotoEdit.TEXT, "picture-zimage-qwen3-4b"), "the text encoder is Z-Image's file")
        assertTrue(same(DesktopPhotoEdit.CLI, "bin-sd-cpp-vulkan"), "sd-cli is the Studio's program")
        assertTrue(items().none { Platform.ANDROID.key in it.platforms })
    }

    @Test
    fun withoutTheModelRickOffersTheDownload(): Unit = runBlocking {
        val (desk, _) = desk(installed = false)
        val r = desk.run(photo(640, 480), Job.EditPhoto("arabayı mavi yap")) {}
        assertIs<FileDesk.Outcome.NeedsModel>(r)
        assertEquals(DesktopPhotoEdit.GROUP, r.group)
        assertIs<FileDesk.Outcome.Needs>(desk.run(photo(640, 480), Job.EditPhoto()) {})
    }

    @Test
    fun aNaturalPhraseReachesTheEditorInBothLanguages(): Unit = runBlocking {
        assumeFalse(System.getProperty("os.name").lowercase().startsWith("windows"))
        install()
        val request = "Gökyüzüne çıplak gözle görülen yıldızları ekle"
        val translated = "Add stars visible to the naked eye."
        val (desk, asked) = desk(installed = true, answer = translated)
        val result = desk.run(photo(640, 480), Job.EditPhoto(request)) {}
        assertIs<FileDesk.Outcome.Made>(result)
        assertEquals(listOf(request), asked)
        assertTrue(translated in result.detail.orEmpty())
    }

    @Test
    fun theEditIsANewPictureAndTheUsersPhotoStays(): Unit = runBlocking {
        assumeFalse(System.getProperty("os.name").lowercase().startsWith("windows"))
        install()
        val given = photo(1600, 1200)
        val before = File(given.ref).readBytes()
        val (desk, asked) = desk(installed = true)
        val r = desk.run(given, Job.EditPhoto("arabayı mavi yap")) {}
        assertIs<FileDesk.Outcome.Made>(r, r.toString())
        val made = File(r.files.single().where)
        assertEquals("araba-duzenlendi.png", made.name)
        assertEquals(out.canonicalFile, made.parentFile.canonicalFile)
        val img = ImageIO.read(made)
        assertEquals(1024 to 768, img.width to img.height)
        assertTrue(before.contentEquals(File(given.ref).readBytes()), "the user's photo is unchanged")
        assertEquals(listOf("arabayı mavi yap"), asked)
        assertTrue("Modele giden: Make the car blue." in r.detail.orEmpty(), r.detail)
        val args = bin.walkTopDown().first { it.name == "args.txt" }.readText()
        for (a in listOf("--diffusion-model", "--llm", "--vae", "-r ", "--cfg-scale 1.0", "--steps 4", "-W 1024", "-H 768", "--backend te=cpu")) {
            assertTrue(a in args, "$a in $args")
        }
        // The instruction travels in a file, never on the command line.
        assertTrue("Make the car blue" !in args && Regex("--prompt-file \\S+prompt\\.txt").containsMatchIn(args), args)
    }

    @Test
    fun aTurkishAnswerFallsBackToTheUsersWords(): Unit = runBlocking {
        assumeFalse(System.getProperty("os.name").lowercase().startsWith("windows"))
        install()
        val (desk, _) = desk(installed = true, answer = "Arabayı maviye boya.")
        val r = desk.run(photo(320, 240), Job.EditPhoto("arabayı mavi yap")) {}
        assertIs<FileDesk.Outcome.Made>(r, r.toString())
        assertTrue("Modele giden: arabayı mavi yap" in r.detail.orEmpty(), r.detail)
    }
}
