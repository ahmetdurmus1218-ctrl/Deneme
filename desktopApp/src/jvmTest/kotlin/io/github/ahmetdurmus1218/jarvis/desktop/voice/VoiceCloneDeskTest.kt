package io.github.ahmetdurmus1218.jarvis.desktop.voice

import io.github.ahmetdurmus1218.jarvis.core.media.FileTasks
import io.github.ahmetdurmus1218.jarvis.core.media.FileTasks.Job
import io.github.ahmetdurmus1218.jarvis.core.media.MediaClip
import io.github.ahmetdurmus1218.jarvis.core.media.Subtitles
import io.github.ahmetdurmus1218.jarvis.ui.FileDesk
import io.github.ahmetdurmus1218.jarvis.ui.FileWorks
import io.github.ahmetdurmus1218.jarvis.ui.GivenFile
import io.github.ahmetdurmus1218.jarvis.ui.MadeFile
import io.github.ahmetdurmus1218.jarvis.ui.Recorded
import io.github.ahmetdurmus1218.jarvis.ui.SlideCard
import io.github.ahmetdurmus1218.jarvis.ui.VoiceCloner
import io.github.ahmetdurmus1218.jarvis.voiceclone.LearnedVoice
import io.github.ahmetdurmus1218.jarvis.voiceclone.Wav
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** D109: Rick learns a voice only with consent, asks for the model first, and marks what it makes. */
class VoiceCloneDeskTest {
    private val dir = Files.createTempDirectory("rick-clone").toFile()

    /** Only what voice cloning uses: reading the recording and saving the made file. */
    private inner class Works(private val sound: FloatArray?) : FileWorks {
        val saved = mutableListOf<File>()
        override suspend fun pick(): GivenFile? = null
        override fun can(job: Job) = true
        override suspend fun read(file: GivenFile, maxSeconds: Int) = MediaClip(file.name, 10_000, emptyList(), sound)
        override suspend fun bytes(file: GivenFile, max: Long): ByteArray? = null
        override suspend fun text(file: GivenFile) = "Birinci cümle. İkinci cümle."
        override suspend fun extractAudio(file: GivenFile, format: FileTasks.AudioFormat, progress: (String) -> Unit) = error("unused")
        override suspend fun toMp4(file: GivenFile, progress: (String) -> Unit) = error("unused")
        override suspend fun burn(file: GivenFile, cues: List<Subtitles.Cue>, progress: (String) -> Unit) = error("unused")
        override suspend fun slides(name: String, cards: List<SlideCard>, voice: Recorded?, progress: (String) -> Unit) = error("unused")
        override suspend fun dub(file: GivenFile, voice: Recorded, progress: (String) -> Unit) = error("unused")
        override suspend fun saveText(name: String, text: String) = error("unused")
        override suspend fun saveBytes(name: String, bytes: ByteArray, mime: String): MadeFile {
            val f = File(dir, name).apply { writeBytes(bytes) }
            saved += f
            return MadeFile(name, f.path)
        }
    }

    private class FakeCloner(var installed: Boolean) : VoiceCloner {
        var learned = false
        override val group = LearnedVoice.GROUP
        override fun ready() = installed
        override fun hasVoice() = learned
        override suspend fun learn(wav: ByteArray?, samples16k: FloatArray, progress: (String) -> Unit): Double? =
            if (samples16k.size < 16_000 * 4) null else { learned = true; samples16k.size / 16_000.0 }
        override suspend fun speak(text: String, progress: (String) -> Unit) = if (learned) Recorded(FloatArray(24_000), 24_000, "test") else null
        override fun wav(sound: Recorded) = Wav.write(sound.samples, sound.rate)
        override fun forget(): Boolean { learned = false; return true }
    }

    private val recording = GivenFile("annem.m4a", "audio/mp4", "annem.m4a")
    private fun speechLike(seconds: Int) = FloatArray(16_000 * seconds) { (0.3 * sin(it / 9.0) * (1 + sin(it / 3000.0))).toFloat() }

    @Test
    fun consentModelAndMarking(): Unit = runBlocking {
        val cloner = FakeCloner(installed = false)
        val works = Works(speechLike(12))
        val desk = FileDesk(works, null, null, { _, _, _ -> null }, phone = false, cloner = cloner)

        // No model yet: the chat offers the download, nothing is learned.
        val need = assertIs<FileDesk.Outcome.NeedsModel>(desk.run(recording, Job.CloneVoice) {})
        assertEquals(LearnedVoice.GROUP, need.group)
        cloner.installed = true
        // Without consent Rick asks, and learns nothing.
        assertIs<FileDesk.Outcome.Consent>(desk.run(recording, Job.CloneVoice) {})
        assertTrue(!cloner.learned)
        // With consent: learned, and a sample in the new voice is saved as a WAV that says it is Rick's.
        val made = assertIs<FileDesk.Outcome.Made>(desk.run(recording, Job.CloneVoice, consent = true) {})
        assertTrue(cloner.learned)
        val wav = File(made.files.single().where).readBytes()
        assertTrue(String(wav, Charsets.UTF_8).contains("Yapay ses: Rick"))
        // A document read in the learned voice.
        val doc = GivenFile("mektup.txt", "text/plain", "mektup.txt")
        assertIs<FileDesk.Outcome.Made>(desk.run(doc, Job.ReadInLearnedVoice) {})
        assertIs<FileDesk.Outcome.Made>(desk.sayInLearnedVoice("Merhaba") {})
        // Forgotten: reading asks for a voice again.
        cloner.forget()
        assertIs<FileDesk.Outcome.Needs>(desk.run(doc, Job.ReadInLearnedVoice) {})
    }

    @Test
    fun tooLittleSpeechIsSaid(): Unit = runBlocking {
        val desk = FileDesk(Works(speechLike(2)), null, null, { _, _, _ -> null }, phone = false, cloner = FakeCloner(true))
        val o = assertIs<FileDesk.Outcome.Needs>(desk.run(recording, Job.CloneVoice, consent = true) {})
        assertTrue("yeterince konuşma yok" in o.say)
    }

    /** The real model through the PC's cloner, when its files are given (RICK_CHATTERBOX). */
    @Test
    fun realModelLearnsAndSpeaks(): Unit = runBlocking {
        val models = System.getenv("RICK_CHATTERBOX")?.let(::File)?.takeIf { it.isDirectory } ?: return@runBlocking
        val reference = Wav.read(File(models.parentFile, "default_voice.wav").readBytes())!!
        val cloner = DesktopVoiceCloner(LearnedVoice(models, File(dir, "voice.bin"), seal = { it.reversedArray() }, open = { it.reversedArray() })) { true }
        val seconds = cloner.learn(Wav.write(reference.samples, reference.rate), FloatArray(0)) {}
        assertTrue(seconds != null && seconds >= 4, "learned from $seconds s")
        val said = cloner.speak("Merhaba, bu bir deneme.") {}!!
        assertTrue(said.samples.size > 24_000, "speech of ${said.samples.size} samples")
        File(System.getenv("RICK_CLONE_OUT") ?: File(dir, "out.wav").path).writeBytes(cloner.wav(said))
        assertTrue(cloner.forget() && !cloner.hasVoice())
    }
}
