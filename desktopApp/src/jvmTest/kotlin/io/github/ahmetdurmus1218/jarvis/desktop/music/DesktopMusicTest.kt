package io.github.ahmetdurmus1218.jarvis.desktop.music

import io.github.ahmetdurmus1218.jarvis.core.media.MusicPlan
import io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry
import io.github.ahmetdurmus1218.jarvis.core.models.Platform
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** D111: the music engine says what is missing, the four models are locked, and (with the engine) a song is made. */
class DesktopMusicTest {
    private val dir = Files.createTempDirectory("rick-music-test").toFile()

    @AfterTest fun clean() { dir.deleteRecursively() }

    @Test
    fun withoutTheEngineItSaysSo() {
        val m = DesktopMusic(File(dir, "models"), null, { File(dir, "out") }, { true })
        assertNotNull(m.missing())
        assertFalse(m.ready())
        val empty = File(dir, "acestep").apply { mkdirs() }
        assertNotNull(DesktopMusic(File(dir, "models"), empty, { File(dir, "out") }, { true }).missing())
    }

    @Test
    fun theEngineWithoutModelsIsNotReady() {
        val eng = File(dir, "acestep").apply { mkdirs() }
        File(eng, "ace-lm.exe").writeText("x")
        File(eng, "ace-synth.exe").writeText("x")
        val m = DesktopMusic(File(dir, "models"), eng, { File(dir, "out") }, { false })
        assertNull(m.missing())
        assertFalse(m.ready())
    }

    @Test
    fun theFourModelsAreLockedForThePc() {
        val items = ModelRegistry.bundled.forPlatform(Platform.DESKTOP).filter { it.group == DesktopMusic.GROUP }
        assertEquals(4, items.size)
        val names = items.map { it.fileName }.toSet()
        assertTrue(DesktopMusic.LM_MODEL in names && DesktopMusic.SYNTH_MODEL in names)
        assertTrue(items.all { it.fileName.endsWith(".gguf") && it.host == "huggingface.co" })
        assertTrue(ModelRegistry.bundled.forPlatform(Platform.ANDROID).none { it.group == DesktopMusic.GROUP })
    }

    /** Needs RICK_ACESTEP (folder with ace-lm and ace-synth) and RICK_ACE_MODELS (the four GGUF files); minutes on a CPU. */
    @Test
    fun realEngineSingsATurkishSong() {
        val engine = System.getenv("RICK_ACESTEP")?.let(::File)?.takeIf { it.isDirectory }
        val models = System.getenv("RICK_ACE_MODELS")?.let(::File)?.takeIf { it.isDirectory }
        assumeTrue(engine != null && models != null)
        val out = File(dir, "out")
        val m = DesktopMusic(models!!, engine, { out }, { true }) { println("music: $it") }
        assertTrue(m.ready())
        val song = MusicPlan.Song(
            "Deniz", "turkish pop, acoustic guitar, warm female vocals",
            "[Verse]\nDalgalar vurur kıyıya\nGüneş doğar maviye", 100, 10,
        )
        val steps = mutableListOf<String>()
        val made = runBlocking { m.make(song) { steps += it } }
        val f = File(made.where)
        assertTrue(f.isFile && f.length() > 20_000, "mp3 ${f.length()}")
        assertEquals("Deniz.mp3", f.name)
        assertEquals(2, steps.size)
        // A second song never overwrites the first.
        val again = runBlocking { m.make(song.copy(seconds = 10)) {} }
        assertEquals("Deniz (2).mp3", again.name)
        System.getenv("RICK_ACE_KEEP")?.let { f.copyTo(File(it), overwrite = true) }
    }
}
