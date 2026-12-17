package io.github.ahmetdurmus1218.jarvis.desktop

import io.github.ahmetdurmus1218.jarvis.core.media.FileTasks
import io.github.ahmetdurmus1218.jarvis.core.media.FileTasks.Job
import io.github.ahmetdurmus1218.jarvis.core.media.Subtitles
import io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry
import io.github.ahmetdurmus1218.jarvis.ui.FileDesk
import io.github.ahmetdurmus1218.jarvis.ui.FileWorks
import io.github.ahmetdurmus1218.jarvis.ui.GivenFile
import io.github.ahmetdurmus1218.jarvis.ui.ImportOutcome
import io.github.ahmetdurmus1218.jarvis.ui.ModelStorage
import io.github.ahmetdurmus1218.jarvis.ui.Recorded
import io.github.ahmetdurmus1218.jarvis.ui.SpeechInput
import io.github.ahmetdurmus1218.jarvis.ui.SpeechOutput
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Every file job from the user's words to the file on disk (D100): Rick's own planning ([FileDesk]) with
 * the PC's FFmpeg work ([DesktopFileWorks]). The ears, the brain and the voice are stand-ins that answer
 * like the real ones; FFmpeg is real (Linux CI has it; on Windows set JARVIS_FFMPEG to the pinned one).
 */
class DesktopFileDeskTest {
    private val ff = File(System.getenv("JARVIS_FFMPEG") ?: "/usr/bin/ffmpeg")
    private val dir = Files.createTempDirectory("rick-desk").toFile()
    private val out = File(dir, "Rick")

    @AfterTest fun clean() { dir.deleteRecursively(); DesktopMediaWorks.h264 = listOf("h264_amf", "libopenh264") }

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

    /** Hears "merhaba efendim bugün hava güzel" in Turkish and "hello there" in English, for every piece with sound. */
    private class Ears : SpeechInput {
        val languages = mutableListOf<String>()
        override val engineName = "test"
        override fun isAvailable() = true
        override fun start(listener: SpeechInput.Listener) {}
        override fun stop() {}
        override fun cancel() {}
        override val canTranscribe = true
        override suspend fun transcribe(samples: FloatArray) = transcribe(samples, "tr")
        override suspend fun transcribe(samples: FloatArray, language: String): String {
            languages += language
            return if (language == "tr") "Merhaba efendim. Bugün hava çok güzel, dışarı çıkalım mı?" else "Hello there. The weather is lovely today."
        }
    }

    /** One second of a 220 Hz tone per spoken line, at 24 kHz. */
    private class Voice : SpeechOutput {
        val said = mutableListOf<Pair<String, Boolean>>()
        override val engineName = "test"
        override suspend fun speak(text: String, rate: Float) {}
        override fun stop() {}
        override suspend fun record(text: String, rate: Float, english: Boolean, speaker: Int): Recorded {
            said += text to english
            return Recorded(FloatArray(24_000) { (kotlin.math.sin(it * 2 * Math.PI * 220 / 24_000) * 0.3).toFloat() }, 24_000, "test")
        }
    }

    private val brain: suspend (String, String, Int) -> String? = { system, user, _ ->
        when {
            "altyazı çevirmenisin" in system -> user.lines().joinToString("\n") { l -> l.substringBefore('.') + ". [çeviri] " + l.substringAfter(". ") }
            "slayt" in system -> """{"slaytlar":[{"baslik":"Ay","metin":"Dünya'nın uydusu\nÇapı 3474 km","ses":"Ay, Dünya'nın uydusudur."},{"baslik":"Gelgit","metin":"Denizleri çeker","ses":"Ay gelgitlere yol açar."}]}"""
            "intro" in system -> """{"slaytlar":[{"baslik":"Tatil","metin":"Yaz 2026","ses":"Yaz tatilimiz."}]}"""
            "özetle" in system -> "Ay Dünya'nın uydusudur.\n- Çapı 3474 km\n- Gelgitlere yol açar"
            else -> null
        }
    }

    private fun sh(vararg a: String) {
        val p = ProcessBuilder(*a).redirectErrorStream(true).start()
        p.inputStream.readAllBytes()
        check(p.waitFor(2, TimeUnit.MINUTES) && p.exitValue() == 0) { a.toList() }
    }

    private fun probe(f: File, vararg q: String): String {
        val p = ProcessBuilder(listOf(File(ff.parentFile, "ffprobe").path, "-v", "error") + q + f.path).start()
        return p.inputStream.bufferedReader().readText().also { p.waitFor() }
    }
    private fun duration(f: File) = probe(f, "-show_entries", "format=duration", "-of", "csv=p=0").trim().toDouble()
    private fun streams(f: File) = probe(f, "-show_entries", "stream=codec_type", "-of", "csv=p=0").lines().map { it.trim() }.filter { it.isNotEmpty() }

    @Test
    fun partialAudioIsMarkedInBothTheAnswerAndTheFileCard(): Unit = runBlocking {
        val media = DesktopMedia(NoStorage, File(dir, "bin"), ModelRegistry.bundled)
        val works = object : FileWorks by DesktopFileWorks(media, { null }, { out }) {
            override fun can(job: Job) = true
            override suspend fun read(file: GivenFile, maxSeconds: Int) =
                io.github.ahmetdurmus1218.jarvis.core.media.MediaClip(
                    file.name, 1_200_000, emptyList(), FloatArray(48_000) { 0.2f }, audioCut = true,
                )
        }
        val file = GivenFile("long.wav", "audio/wav", "test")
        val result = FileDesk(works, Ears(), Voice(), brain, phone = true).run(file, Job.Subtitles) {}
        val made = assertIs<FileDesk.Outcome.Made>(result)
        assertTrue("Yalnızca ilk" in made.say)
        assertTrue("Yalnızca ilk" in made.detail.orEmpty())
    }

    @Test
    fun everyJobMakesItsFile(): Unit = runBlocking {
        assumeTrue(ff.canExecute())
        DesktopMediaWorks.h264 = listOf(System.getenv("JARVIS_H264") ?: "libx264")
        val tools = DesktopMedia.Tools(ff, File(ff.parentFile, "ffprobe"))
        val media = DesktopMedia(NoStorage, File(dir, "bin"), ModelRegistry.bundled)
        val works = object : FileWorks by DesktopFileWorks(media, { tools }, { out }) {
            override fun ready() = true
            override fun can(job: Job) = job != Job.CloneVoice && job !is Job.LipSync
        }
        val ears = Ears()
        val voice = Voice()
        val desk = FileDesk(works, ears, voice, brain, phone = false)
        val steps = mutableListOf<String>()

        // A 6-second "video" with a voice-like tone, as a user would give it.
        val clip = File(dir, "tatil videosu.mp4")
        sh(ff.path, "-loglevel", "error", "-f", "lavfi", "-i", "testsrc=s=640x360:r=25:d=6", "-f", "lavfi", "-i", "sine=f=300:d=6",
            "-c:v", "libx264", "-pix_fmt", "yuv420p", "-c:a", "aac", "-shortest", "-y", clip.path)
        val video = DesktopFileWorks.given(clip)
        assertEquals(FileTasks.Kind.VIDEO, video.kind)
        val before = clip.readBytes().contentHashCode()

        suspend fun job(f: GivenFile, said: String): FileDesk.Outcome.Made {
            val j = FileTasks.parse(said, f.kind) ?: error("no job in '$said'")
            val o = desk.run(f, j) { steps += it }
            return assertIs<FileDesk.Outcome.Made>(o, "$said → $o")
        }

        val mp3 = File(job(video, "sesini çıkar mp3 yap").files.single().where)
        assertEquals("tatil videosu-ses.mp3", mp3.name)
        assertTrue(duration(mp3) in 5.5..6.5)

        val srtMade = job(video, "altyazı çıkar")
        val srt = File(srtMade.files.single().where)
        val cues = Subtitles.parse(srt.readText())
        assertTrue(cues.isNotEmpty() && cues.all { it.endMs <= 6_100 }, cues.toString())
        assertTrue(cues.joinToString(" ") { it.text }.contains("Merhaba efendim"))

        val burned = job(video, "altyazıyı videoya göm")
        val burnedVideo = File(burned.files.first().where)
        assertEquals("tatil videosu-altyazili.mp4", burnedVideo.name)
        assertTrue(duration(burnedVideo) in 5.5..6.5)

        val dub = job(video, "Türkçe dublaj yap")
        val dubbed = File(dub.files.first().where)
        assertTrue(streams(dubbed).containsAll(listOf("video", "audio")), streams(dubbed).toString())
        assertTrue(duration(dubbed) >= 5.5)
        assertTrue("en" in ears.languages, "an English video is heard in English")
        assertTrue(voice.said.isNotEmpty() && voice.said.all { (t, en) -> t.startsWith("[çeviri]") && !en }, voice.said.toString())

        val english = job(video, "ingilizce dublaj yap")
        assertTrue(File(english.files.first().where).isFile)
        assertTrue(voice.said.any { it.second }, "dubbing into English asks for an English voice")

        // The subtitle file Rick made, given back and translated.
        val translated = job(DesktopFileWorks.given(srt), "ingilizceye çevir")
        assertTrue(File(translated.files.single().where).readText().contains("[çeviri]"))

        // A document → slides with narration; a picture → an intro.
        val doc = File(dir, "ay.txt").apply { writeText("Ay Dünya'nın tek doğal uydusudur. Çapı 3474 km'dir. Gelgitlere yol açar.") }
        val slides = File(job(DesktopFileWorks.given(doc), "bundan slayt videosu yap").files.single().where)
        assertEquals("ay-slayt.mp4", slides.name)
        assertTrue(streams(slides).containsAll(listOf("video", "audio")))
        assertTrue(duration(slides) in 5.5..9.0, "two cards of at least 3 s: ${duration(slides)}")

        val photo = File(dir, "tatil.jpg")
        sh(ff.path, "-loglevel", "error", "-f", "lavfi", "-i", "testsrc2=s=1024x768", "-frames:v", "1", "-y", photo.path)
        val intro = File(job(DesktopFileWorks.given(photo), "bununla bir intro yap").files.single().where)
        assertEquals("tatil-intro.mp4", intro.name)
        assertTrue(duration(intro) >= 2.4)

        // A summary is an answer, not a file; a voice clone says what it needs.
        val summary = desk.run(DesktopFileWorks.given(doc), Job.Summarize) {}
        assertIs<FileDesk.Outcome.Answer>(summary)
        assertTrue("3474" in summary.detail)
        assertIs<FileDesk.Outcome.Needs>(desk.run(video, Job.CloneVoice) {})

        // The user's file is untouched and nothing was written next to it.
        assertEquals(before, clip.readBytes().contentHashCode())
        assertTrue(out.listFiles()!!.all { it.parentFile == out })
        assertTrue(steps.any { it.startsWith("Dinliyorum") } && steps.any { it.startsWith("Seslendiriyorum") }, steps.toString())

        // A card for the gallery.
        System.getenv("JARVIS_CARD_PNG")?.let { path ->
            ImageIO.write(DesktopFileWorks.card(io.github.ahmetdurmus1218.jarvis.ui.SlideCard("Ay", "Dünya'nın uydusu\nÇapı 3474 km", null, 3.0)), "png", File(path))
        }
    }

    @Test
    fun labReportsAreReadAndExplained(): Unit = runBlocking {
        val media = DesktopMedia(NoStorage, File(dir, "bin"), ModelRegistry.bundled)
        val works = DesktopFileWorks(media, { null }, { out })
        val report = "HEMOGLOBİN (HGB) 11,2 g/dL 12 - 15,5 L\nFerritin 8 ng/mL 13 - 150\nTSH 5,8 µIU/mL 0,27 - 4,2\nPotasyum 4,2 mmol/L 3,5 - 5,1\n"
        val txt = File(dir, "tahlil.txt").apply { writeText(report) }
        val doc = DesktopFileWorks.given(txt)
        assertEquals(Job.LabResults, FileTasks.parse("tahlilimi yorumla", doc.kind))
        val desk = FileDesk(works, null, null, { _, _, _ -> "özet" }, phone = false)
        val labs = assertIs<FileDesk.Outcome.Labs>(desk.run(doc, Job.LabResults) {})
        assertEquals(4, labs.values.size)
        assertEquals("tahlil.txt", labs.source)
        // "Özetle" on a lab report gives the results, not the model's words.
        assertIs<FileDesk.Outcome.Labs>(desk.run(doc, Job.Summarize) {})

        // A lab image needs literal OCR evidence; the generative model must not supply numbers.
        val photo = File(dir, "tahlil.jpg").apply { writeBytes(byteArrayOf(-1, -40, -1, -32, 0, 16)) }
        val picture = DesktopFileWorks.given(photo)
        assertIs<FileDesk.Outcome.Needs>(desk.run(picture, Job.LabResults) {})
        val seeing = FileDesk(works, null, null, { _, _, _ -> null }, phone = false, see = { _, _ -> error("Generative vision cannot transcribe tahlil values") })
        assertIs<FileDesk.Outcome.Needs>(seeing.run(picture, Job.LabResults) {})
        val ocr = FileDesk(works, null, null, { _, _, _ -> null }, phone = false, readImageText = {
            io.github.ahmetdurmus1218.jarvis.core.vision.PhotoText.Reading(report, 96)
        })
        val imageLabs = assertIs<FileDesk.Outcome.Labs>(ocr.run(picture, Job.LabResults) {})
        assertEquals(4, imageLabs.values.size)
        assertTrue(imageLabs.fromImage)
        // Something that is not a report.
        val note = DesktopFileWorks.given(File(dir, "not.txt").apply { writeText("Market: süt, ekmek, yumurta") })
        assertIs<FileDesk.Outcome.Needs>(desk.run(note, Job.LabResults) {})
    }
}
