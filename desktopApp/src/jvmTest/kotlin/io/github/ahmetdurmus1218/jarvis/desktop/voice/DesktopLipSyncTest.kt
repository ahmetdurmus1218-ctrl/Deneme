package io.github.ahmetdurmus1218.jarvis.desktop.voice

import io.github.ahmetdurmus1218.jarvis.core.media.FileTasks
import io.github.ahmetdurmus1218.jarvis.core.media.FileTasks.Job
import io.github.ahmetdurmus1218.jarvis.core.media.MediaClip
import io.github.ahmetdurmus1218.jarvis.core.media.Subtitles
import io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry
import io.github.ahmetdurmus1218.jarvis.desktop.DesktopFileWorks
import io.github.ahmetdurmus1218.jarvis.desktop.DesktopMedia
import io.github.ahmetdurmus1218.jarvis.desktop.DesktopMediaWorks
import io.github.ahmetdurmus1218.jarvis.ui.FileDesk
import io.github.ahmetdurmus1218.jarvis.ui.FileWorks
import io.github.ahmetdurmus1218.jarvis.ui.GivenFile
import io.github.ahmetdurmus1218.jarvis.ui.ImportOutcome
import io.github.ahmetdurmus1218.jarvis.ui.MadeFile
import io.github.ahmetdurmus1218.jarvis.ui.ModelStorage
import io.github.ahmetdurmus1218.jarvis.ui.Recorded
import io.github.ahmetdurmus1218.jarvis.ui.SlideCard
import io.github.ahmetdurmus1218.jarvis.ui.SpeechInput
import io.github.ahmetdurmus1218.jarvis.ui.SpeechOutput
import io.github.ahmetdurmus1218.jarvis.voiceclone.LipSync
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import kotlin.math.sin
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** D110: a face talks only with consent, the model is asked for first, dubs can move the lips, files are marked. */
class DesktopLipSyncTest {
    private val dir = Files.createTempDirectory("rick-lips").toFile()

    @AfterTest fun clean() { dir.deleteRecursively(); DesktopMediaWorks.h264 = listOf("h264_amf", "libopenh264") }

    /** One second of a voice-like tone per line, at 24 kHz. */
    private class Voice : SpeechOutput {
        val said = mutableListOf<String>()
        override val engineName = "test"
        override suspend fun speak(text: String, rate: Float) {}
        override fun stop() {}
        override suspend fun record(text: String, rate: Float, english: Boolean, speaker: Int): Recorded {
            said += text
            return Recorded(FloatArray(24_000) { (sin(it * 2 * Math.PI * (180 + 60 * sin(it / 2000.0)) / 24_000) * 0.4 * (0.5 + 0.5 * sin(it / 900.0))).toFloat() }, 24_000, "test")
        }
    }

    private class Ears : SpeechInput {
        override val engineName = "test"
        override fun isAvailable() = true
        override fun start(listener: SpeechInput.Listener) {}
        override fun stop() {}
        override fun cancel() {}
        override val canTranscribe = true
        override suspend fun transcribe(samples: FloatArray) = transcribe(samples, "en")
        override suspend fun transcribe(samples: FloatArray, language: String) = "Hello there. The weather is lovely today."
    }

    private val brain: suspend (String, String, Int) -> String? = { _, user, _ ->
        user.lines().filter { it.isNotBlank() }.joinToString("\n") { l -> l.substringBefore('.') + ". Merhaba, hava güzel." }
    }

    /** Only the parts the talking-face flow uses; the lips are recorded, not drawn. */
    private inner class Works(var installed: Boolean) : FileWorks {
        val lipCalls = mutableListOf<Boolean>()
        override suspend fun pick(): GivenFile? = null
        override fun can(job: Job) = true
        override val lipGroup = LipSync.GROUP
        override fun lipsReady() = installed
        override suspend fun lipSync(file: GivenFile, speech: Recorded, keepOriginal: Boolean, progress: (String) -> Unit): MadeFile {
            lipCalls += keepOriginal
            return MadeFile("yuz-konusan.mp4", File(dir, "yuz-konusan.mp4").path)
        }
        override suspend fun read(file: GivenFile, maxSeconds: Int) = MediaClip(file.name, 4_000, emptyList(), FloatArray(16_000 * 4) { sin(it / 20.0).toFloat() * 0.3f })
        override suspend fun bytes(file: GivenFile, max: Long): ByteArray? = null
        override suspend fun text(file: GivenFile): String? = null
        override suspend fun extractAudio(file: GivenFile, format: FileTasks.AudioFormat, progress: (String) -> Unit) = error("unused")
        override suspend fun toMp4(file: GivenFile, progress: (String) -> Unit) = error("unused")
        override suspend fun burn(file: GivenFile, cues: List<Subtitles.Cue>, progress: (String) -> Unit) = error("unused")
        override suspend fun slides(name: String, cards: List<SlideCard>, voice: Recorded?, progress: (String) -> Unit) = error("unused")
        override suspend fun dub(file: GivenFile, voice: Recorded, progress: (String) -> Unit) = error("a dub with lips must not make a plain dub")
        override suspend fun saveText(name: String, text: String) = MadeFile(name, File(dir, name).apply { writeText(text) }.path)
    }

    @Test
    fun aFaceTalksOnlyWithConsent(): Unit = runBlocking {
        val works = Works(installed = false)
        val voice = Voice()
        val desk = FileDesk(works, Ears(), voice, brain, phone = false)
        val photo = GivenFile("yuz.jpg", null, File(dir, "yuz.jpg").path)
        val job = FileTasks.parse("bu fotoğrafı konuştur: Merhaba, ben Rick.", photo.kind)
        assertEquals(Job.LipSync("Merhaba, ben Rick."), job)

        // No model yet: Rick names it and offers the download.
        assertEquals(LipSync.GROUP, assertIs<FileDesk.Outcome.NeedsModel>(desk.run(photo, job!!) {}).group)
        works.installed = true
        // No words: Rick asks what to say.
        assertIs<FileDesk.Outcome.Needs>(desk.run(photo, Job.LipSync()) {})
        // Words, but no consent yet: Rick asks whose face it is, and nothing is made.
        val ask = assertIs<FileDesk.Outcome.Consent>(desk.run(photo, job) {})
        assertEquals(job, ask.job)
        assertTrue(works.lipCalls.isEmpty() && voice.said.isEmpty())
        // With consent: Rick's voice says the words and the face follows them.
        val made = assertIs<FileDesk.Outcome.Made>(desk.run(photo, ask.job, consent = true) {})
        assertEquals(listOf("Merhaba, ben Rick."), voice.said)
        assertEquals(listOf(false), works.lipCalls)
        assertTrue(made.detail!!.contains("yapay"), made.detail)
        // A sound file has no face.
        assertIs<FileDesk.Outcome.Needs>(desk.run(GivenFile("a.mp3", null, "a.mp3"), job, consent = true) {})
    }

    @Test
    fun aDubCanMoveTheLips(): Unit = runBlocking {
        val works = Works(installed = false)
        val desk = FileDesk(works, Ears(), Voice(), brain, phone = false)
        val video = GivenFile("film.mp4", null, File(dir, "film.mp4").path)
        val job = FileTasks.parse("Türkçe dublaj yap, dudakları da uydur", video.kind)
        assertEquals(Job.Dub(true, lips = true), job)
        // The model is asked for before any listening or translating.
        assertIs<FileDesk.Outcome.NeedsModel>(desk.run(video, job!!) {})
        works.installed = true
        val made = assertIs<FileDesk.Outcome.Made>(desk.run(video, job) {})
        assertEquals(listOf(true), works.lipCalls) // the video's own sound stays under the dub
        assertTrue(made.say.contains("Dudaklar"), made.say)
    }

    /** Real FFmpeg and the real models: RICK_LIPS=<dir with the ONNX files>, RICK_LIPS_FACE=<a photo of a face>. */
    @Test
    fun realModelsMakeTalkingVideos(): Unit = runBlocking {
        val models = System.getenv("RICK_LIPS")?.let(::File)
        val face = System.getenv("RICK_LIPS_FACE")?.let(::File)
        val ff = File(System.getenv("JARVIS_FFMPEG") ?: "/usr/bin/ffmpeg")
        assumeTrue(models != null && face != null && ff.canExecute())
        DesktopMediaWorks.h264 = listOf(System.getenv("JARVIS_H264") ?: "libx264")
        val tools = DesktopMedia.Tools(ff, File(ff.parentFile, "ffprobe"))
        val out = File(dir, "Rick")
        val engine = DesktopLipSync(models!!) { println("RickLips: $it") }
        val works = DesktopFileWorks(DesktopMedia(NoStorage, File(dir, "bin"), ModelRegistry.bundled), { tools }, { out }, engine)
        val desk = FileDesk(object : FileWorks by works { override fun ready() = true; override fun can(job: Job) = true }, Ears(), Voice(), brain, phone = false)
        assertTrue(works.lipsReady())

        val photo = DesktopFileWorks.given(face!!)
        val talk = assertIs<FileDesk.Outcome.Made>(desk.run(photo, Job.LipSync("Merhaba, ben Rick. Bugün hava çok güzel."), consent = true) { println(it) })
        val talking = File(talk.files.single().where)
        println("made $talking")
        assertEquals(listOf("video", "audio"), streams(ff, talking))
        assertTrue(probe(ff, talking, "-show_entries", "format_tags=comment", "-of", "default=nw=1:nk=1").contains("Rick"))
        assertTrue(duration(ff, talking) in 1.0..2.0, "one second of speech and a short rest: ${duration(ff, talking)}")

        // A video of the same face with its own sound, dubbed with moving lips.
        val clip = File(dir, "yuz videosu.mp4")
        sh(ff.path, "-loglevel", "error", "-loop", "1", "-t", "3", "-i", face.path, "-f", "lavfi", "-i", "sine=f=300:d=3",
            "-vf", "scale=trunc(iw/4)*2:trunc(ih/4)*2,fps=30", "-c:v", "libx264", "-pix_fmt", "yuv420p", "-c:a", "aac", "-shortest", "-y", clip.path)
        val dubbing = desk.run(DesktopFileWorks.given(clip), Job.Dub(true, lips = true)) { println(it) }
        val dub = assertIs<FileDesk.Outcome.Made>(dubbing, dubbing.toString())
        val dubbed = File(dub.files.first().where)
        println("made $dubbed")
        assertEquals(listOf("video", "audio"), streams(ff, dubbed))
        assertTrue(duration(ff, dubbed) in 2.5..3.6, "as long as the video: ${duration(ff, dubbed)}")
        System.getenv("RICK_LIPS_KEEP")?.let { keep -> listOf(talking, dubbed).forEach { it.copyTo(File(keep, it.name), overwrite = true) } }
    }

    private object NoStorage : ModelStorage {
        override fun isInstalled(item: io.github.ahmetdurmus1218.jarvis.core.models.LockedItem) = false
        override fun pathOf(item: io.github.ahmetdurmus1218.jarvis.core.models.LockedItem) = ""
        override fun commit(item: io.github.ahmetdurmus1218.jarvis.core.models.LockedItem, tempPath: String) {}
        override fun delete(item: io.github.ahmetdurmus1218.jarvis.core.models.LockedItem) {}
        override fun deleteTemp(tempPath: String) {}
        override fun importedUnverifiedFiles() = emptyList<String>()
        override fun keepUnverified(tempPath: String, fileName: String) {}
        override suspend fun pickAndImport(): ImportOutcome = ImportOutcome.Cancelled
    }

    private fun sh(vararg a: String) {
        val p = ProcessBuilder(*a).redirectErrorStream(true).start()
        val text = p.inputStream.bufferedReader().readText()
        check(p.waitFor(2, TimeUnit.MINUTES) && p.exitValue() == 0) { "${a.toList()}: $text" }
    }

    private fun probe(ff: File, f: File, vararg q: String): String {
        val p = ProcessBuilder(listOf(File(ff.parentFile, "ffprobe").path, "-v", "error") + q + f.path).start()
        return p.inputStream.bufferedReader().readText().also { p.waitFor() }
    }

    private fun duration(ff: File, f: File) = probe(ff, f, "-show_entries", "format=duration", "-of", "csv=p=0").trim().toDouble()
    private fun streams(ff: File, f: File) = probe(ff, f, "-show_entries", "stream=codec_type", "-of", "csv=p=0").lines().map { it.trim() }.filter { it.isNotEmpty() }
}
