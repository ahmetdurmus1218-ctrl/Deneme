package io.github.ahmetdurmus1218.jarvis.desktop

import io.github.ahmetdurmus1218.jarvis.core.models.LockedItem
import io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry
import io.github.ahmetdurmus1218.jarvis.core.text.Turkish
import io.github.ahmetdurmus1218.jarvis.desktop.stt.JvmWhisperTranscriber
import io.github.ahmetdurmus1218.jarvis.desktop.stt.WhisperFiles
import io.github.ahmetdurmus1218.jarvis.desktop.tts.AudioSink
import io.github.ahmetdurmus1218.jarvis.desktop.tts.DesktopPiperSpeech
import io.github.ahmetdurmus1218.jarvis.desktop.tts.YazgiFiles
import io.github.ahmetdurmus1218.jarvis.ui.ImportOutcome
import io.github.ahmetdurmus1218.jarvis.ui.ModelStorage
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * yazgı-tts-1 on the PC (D79): the lock holds only byte ranges of the published checkpoints, it is
 * offered when no voice is installed, and with the real weights (JARVIS_YAZGI_DIR: both .tensors files
 * under their lock names) Rick speaks through the app's own graphs and Whisper must hear the words.
 */
class DesktopYazgiTest {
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
        var firstAt = 0L
        override fun write(samples: FloatArray, off: Int, len: Int) {
            if (this.samples.isEmpty()) firstAt = System.nanoTime()
            for (i in off until off + len) this.samples += samples[i]
        }
        override fun drain() {}
        override fun abort() {}
        override fun close() {}
    }

    private val ids = listOf(YazgiFiles.MODEL, YazgiFiles.CODEC)

    @Test
    fun onlyTheTensorBytesOfTheCheckpointsAreLocked() {
        val items = ids.map { id -> ModelRegistry.bundled.byId(id)!! }
        items.forEach {
            assertEquals(YazgiFiles.GROUP, it.group)
            assertTrue("android" in it.platforms && "desktop" in it.platforms)
            assertTrue(it.fileName.endsWith(".tensors"), it.fileName)
            assertTrue(it.url.endsWith(".pt") && "/resolve/87c89ad84556fb3f1c171f7f88a37ddc0f806b04/" in it.url, it.url)
            // the pickled header at the start of the file is never part of the download
            assertTrue(it.offset > 20_000, "${it.offset}")
            assertTrue("#bytes=${it.offset}-${it.offset + it.size - 1}" in it.origin, it.origin)
        }
    }

    @Test
    fun withNoVoiceYazgiIsOffered() {
        val tts = DesktopPiperSpeech(Installed(emptyMap()), ModelRegistry.bundled, null, { error("no sound") })
        assertEquals(YazgiFiles.GROUP, tts.ownModelGroup)
        assertTrue(tts.voices().isEmpty())
    }

    @Test
    fun rickSaysItWithYazgiAndWhisperHearsIt() = runBlocking {
        val dir = System.getenv("JARVIS_YAZGI_DIR")?.let(::File)
        val whisper = System.getenv("JARVIS_WHISPER_DIR")?.let(::File)
        val files = dir?.let { d -> ids.associateWith { File(d, ModelRegistry.bundled.byId(it)!!.fileName) } }
        assumeTrue("yazgı files not available", files != null && files.values.all { it.isFile })
        assumeTrue("Whisper not available", whisper != null && File(whisper, "small-encoder.int8.onnx").isFile)
        val rec = Recorder()
        var rate = 0
        val tts = DesktopPiperSpeech(Installed(files!!), ModelRegistry.bundled, null, { r -> rate = r; rec })
        assertEquals("yazgi:male-01", tts.voices().first().id)
        assertEquals(null, tts.ownModelGroup)
        tts.loadYazgi()
        val text = "Merhaba efendim, ben Rick. Toplantınız yarın saat 14:30'da, ücret 1.250 lira."
        val t0 = System.nanoTime()
        tts.speak(text, 1f)
        val ms = (System.nanoTime() - t0) / 1_000_000
        val firstMs = (rec.firstAt - t0) / 1_000_000
        val speechMs = rec.samples.size * 1000L / rate
        println("yazgı: $speechMs ms of speech in $ms ms (first sound after $firstMs ms); ${tts.engineName}")
        System.getenv("JARVIS_YAZGI_WAV")?.let { writeWav(File(it), rec.samples, rate) }
        assertEquals(24000, rate)
        assertTrue(rec.samples.size > rate * 3, "at least three seconds of speech")
        val n = (rec.samples.size.toLong() * 16000 / rate).toInt()
        val step = rec.samples.size.toDouble() / n
        val pcm = FloatArray(n) { i -> rec.samples[minOf(rec.samples.lastIndex, (i * step).toInt())] }
        val heard = JvmWhisperTranscriber(
            WhisperFiles(File(whisper, "small-encoder.int8.onnx").path, File(whisper, "small-decoder.int8.onnx").path, File(whisper, "small-tokens.txt").path),
        ).use { it.transcribe(pcm) }
        println("Whisper heard: $heard")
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
