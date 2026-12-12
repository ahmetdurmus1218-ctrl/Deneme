package io.github.ahmetdurmus1218.jarvis.desktop

import io.github.ahmetdurmus1218.jarvis.core.assistant.Emotion
import io.github.ahmetdurmus1218.jarvis.core.models.LockedItem
import io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry
import io.github.ahmetdurmus1218.jarvis.core.text.Turkish
import io.github.ahmetdurmus1218.jarvis.desktop.stt.JvmWhisperTranscriber
import io.github.ahmetdurmus1218.jarvis.desktop.stt.WhisperFiles
import io.github.ahmetdurmus1218.jarvis.desktop.tts.AudioSink
import io.github.ahmetdurmus1218.jarvis.desktop.tts.CepFiles
import io.github.ahmetdurmus1218.jarvis.desktop.tts.DesktopPiperSpeech
import io.github.ahmetdurmus1218.jarvis.ui.CepGraphs
import io.github.ahmetdurmus1218.jarvis.ui.CepManifest
import io.github.ahmetdurmus1218.jarvis.ui.CepSynth
import io.github.ahmetdurmus1218.jarvis.ui.ImportOutcome
import io.github.ahmetdurmus1218.jarvis.ui.ModelStorage
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Ahenk Cep on the PC (D73): it is chosen over Piper when installed, takes the turn's mood, and the
 * user can still pick Piper. With the real files (JARVIS_CEP_DIR: the five locked files under their
 * lock names) and Whisper (JARVIS_WHISPER_DIR), Rick speaks and Whisper must hear the words.
 */
class DesktopCepTest {
    private class Installed(val files: Map<String, File>) : ModelStorage {
        override fun isInstalled(item: LockedItem) = files[item.id]?.isFile == true
        override fun pathOf(item: LockedItem) = files.getValue(item.id).absolutePath
        override fun commit(item: LockedItem, tempPath: String) {}
        override fun delete(item: LockedItem) {}
        override fun deleteTemp(tempPath: String) {}
        override fun importedUnverifiedFiles() = emptyList<String>()
        override fun keepUnverified(tempPath: String, fileName: String) {}
        override suspend fun pickAndImport(): ImportOutcome = ImportOutcome.Cancelled
    }

    private class Recorder : AudioSink {
        val samples = ArrayList<Float>()
        override fun write(samples: FloatArray, off: Int, len: Int) { for (i in off until off + len) this.samples += samples[i] }
        override fun drain() {}
        override fun abort() {}
        override fun close() {}
    }

    private fun lockedFiles(dir: File): Map<String, File> =
        CepFiles.ALL.associateWith { id -> File(dir, ModelRegistry.bundled.lock.items.first { it.id == id }.fileName) }

    @Test
    fun theFiveFilesAreLockedForBothPlatforms() {
        val items = CepFiles.ALL.map { id -> ModelRegistry.bundled.lock.items.first { it.id == id } }
        items.forEach {
            assertEquals(CepFiles.GROUP, it.group)
            assertTrue("android" in it.platforms && "desktop" in it.platforms)
            assertTrue(it.fileName.endsWith(".onnx") || it.fileName.endsWith(".json"), it.fileName)
        }
        assertEquals(5, items.map { it.fileName }.toSet().size)
    }

    @Test
    fun cepSpeaksWhenInstalledWithTheTurnsMoodAndPiperCanBeChosen() = runBlocking {
        val dir = kotlin.io.path.createTempDirectory("cep").toFile()
        val files = lockedFiles(dir).onEach { it.value.writeText("x") }
        val styles = mutableListOf<Long>()
        val manifest = CepManifest.parse(
            """{"sample_rate":48000,"hop":2,"latent_dim":1,"d":1,"vocab":["<pad>","<unk>"," ",".","a","b"],
               "styles":["neutral","angry","calm","cheerful","empathetic","sad","surprised"],"defaults":{"steps":1}}""",
        )
        val graphs = object : CepGraphs {
            override fun text(ids: LongArray, style: Long): Pair<FloatArray, FloatArray> { styles += style; return FloatArray(ids.size) to FloatArray(ids.size) { 1f } }
            override fun cond(h: FloatArray, durations: FloatArray, word: LongArray, wordStart: LongArray, frameWord: LongArray, framePos: FloatArray) = FloatArray(frameWord.size)
            override fun step(x: FloatArray, cond: FloatArray, frames: Int, t: Float, dt: Float, cfg: Float) = x
            override fun decode(z: FloatArray, frames: Int) = FloatArray(frames * 2) { 0.1f }
            override fun close() {}
        }
        var rate = 0
        val rec = Recorder()
        val tts = DesktopPiperSpeech(Installed(files), ModelRegistry.bundled, null, { r -> rate = r; rec }, openCep = { CepSynth(graphs, manifest) })
        assertEquals(DesktopPiperSpeech.CEP_ID, tts.voices().first().id)
        assertEquals(null, tts.ownModelGroup)
        tts.mood(Emotion.SAD)
        tts.speak("Baba.", 1f)
        assertEquals(48000, rate)
        assertTrue(rec.samples.isNotEmpty())
        assertEquals(listOf(4L), styles) // empathetic
        assertTrue("Ahenk Cep" in tts.engineName, tts.engineName)
    }

    @Test
    fun withNoVoiceTheNewVoiceIsOffered() {
        val tts = DesktopPiperSpeech(Installed(emptyMap()), ModelRegistry.bundled, null, { error("no sound") })
        // yazgı-tts-1 (D79) is the voice offered now; Ahenk Cep stays a choice for those who have it.
        assertEquals(io.github.ahmetdurmus1218.jarvis.desktop.tts.YazgiFiles.GROUP, tts.ownModelGroup)
    }

    @Test
    fun rickSaysItWithTheRealVoiceAndWhisperHearsIt() = runBlocking {
        val dir = System.getenv("JARVIS_CEP_DIR")?.let(::File)
        val whisper = System.getenv("JARVIS_WHISPER_DIR")?.let(::File)
        assumeTrue("Ahenk Cep files not available", dir != null && lockedFiles(dir).values.all { it.isFile })
        assumeTrue("Whisper not available", whisper != null && File(whisper, "small-encoder.int8.onnx").isFile)
        val rec = Recorder()
        var rate = 0
        val tts = DesktopPiperSpeech(Installed(lockedFiles(dir!!)), ModelRegistry.bundled, null, { r -> rate = r; rec })
        val t0 = System.nanoTime()
        tts.speak("Merhaba efendim, ben Rick. Toplantınız saat 14:30'da, ücret 1.250 lira.", 1f)
        val ms = (System.nanoTime() - t0) / 1_000_000
        println("Ahenk Cep: ${rec.samples.size} samples at $rate Hz (${rec.samples.size * 1000L / rate} ms of speech) in $ms ms; ${tts.engineName}")
        System.getenv("JARVIS_CEP_WAV")?.let { writeWav(File(it), rec.samples, rate) }
        assertEquals(48000, rate)
        assertTrue(rec.samples.size > rate * 3, "at least three seconds of speech")
        val n = (rec.samples.size.toLong() * 16000 / rate).toInt()
        val step = rec.samples.size.toDouble() / n
        val pcm = FloatArray(n) { i -> rec.samples[minOf(rec.samples.lastIndex, (i * step).toInt())] }
        val heard = JvmWhisperTranscriber(
            WhisperFiles(
                File(whisper, "small-encoder.int8.onnx").path,
                File(whisper, "small-decoder.int8.onnx").path,
                File(whisper, "small-tokens.txt").path,
            ),
        ).use { it.transcribe(pcm) }
        println("Whisper heard: $heard")
        // "ben Rick" is often written as one word ("Benrik") by Whisper; Rick's name still has to be there.
        val norm = Turkish.normalize(heard).replace("ck", "k")
        listOf("merhaba", "rik", "toplanti", "ucret").forEach { assertTrue(it in norm, "'$it' in: $heard") }
    }

    private fun writeWav(f: File, s: List<Float>, rate: Int) {
        val data = java.nio.ByteBuffer.allocate(44 + s.size * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        data.put("RIFF".toByteArray()).putInt(36 + s.size * 2).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
            .putInt(rate).putInt(rate * 2).putShort(2).putShort(16).put("data".toByteArray()).putInt(s.size * 2)
        s.forEach { data.putShort((it.coerceIn(-1f, 1f) * 32767).toInt().toShort()) }
        f.writeBytes(data.array())
    }
}
