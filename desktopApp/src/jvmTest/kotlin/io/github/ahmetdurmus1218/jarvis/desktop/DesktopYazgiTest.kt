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

    /**
     * yazgı breaks while speaking (the user heard nothing on ▶, 2026-12-14): Rick says it with another
     * voice instead of staying silent, and the voice screen and the chat say why.
     */
    @Test
    fun aYazgiFailureFallsBackAndSaysWhy(): Unit = runBlocking {
        val dir = kotlin.io.path.createTempDirectory("yazgi-fake").toFile()
        val files = ids.associateWith { File(dir, ModelRegistry.bundled.byId(it)!!.fileName).apply { writeText("x") } }
        val recipe = io.github.ahmetdurmus1218.jarvis.ui.YazgiRecipe.parse(
            DesktopYazgiTest::class.java.classLoader.getResourceAsStream("yazgi/yazgi-tts-1.json")!!.use { it.readBytes() }.decodeToString(),
        )
        val broken = object : io.github.ahmetdurmus1218.jarvis.ui.YazgiGraphs {
            override fun prefill(voice: FloatArray, idsWithSep: LongArray) = error("ORT: bozuk grafik")
            override fun frame(codes: LongArray, cache: io.github.ahmetdurmus1218.jarvis.ui.YazgiGraphs.Cache) = error("-")
            override fun levels(h: FloatArray, first: Int, u: FloatArray, temperature: Float) = error("-")
            override fun decode(codes: LongArray, frames: Int) = error("-")
            override fun close() {}
        }
        val said = ArrayList<String>()
        val system = object : io.github.ahmetdurmus1218.jarvis.ui.SpeechOutput {
            override val engineName = "Windows konuşma (SAPI, tr-TR)"
            override suspend fun speak(text: String, rate: Float) { said += text }
            override fun stop() {}
        }
        val tts = DesktopPiperSpeech(
            Installed(files), ModelRegistry.bundled, system, { Recorder() },
            openYazgi = { io.github.ahmetdurmus1218.jarvis.ui.YazgiSynth(broken, recipe) },
        )
        tts.choose("yazgi:female-02")
        tts.speak("Merhaba, ben Rick.", 1f)
        assertEquals(listOf("Merhaba, ben Rick."), said, "another voice said it")
        val report = tts.lastReport ?: ""
        assertTrue("yazgı konuşurken hata: ORT: bozuk grafik" in report && "SAPI" in report, report)
        assertTrue(tts.takeNotice()?.contains("başka bir sesle") == true)
        dir.deleteRecursively()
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

    /**
     * Every voice in Settings → Ses ve dinleme speaks when it is chosen (the ▶ / Seç path: choose, then
     * speak), with sound that is not silence, and the women's voices are higher than the men's.
     */
    @Test
    fun everyVoiceInTheListSpeaks(): Unit = runBlocking {
        val dir = System.getenv("JARVIS_YAZGI_DIR")?.let(::File)
        val files = dir?.let { d -> ids.associateWith { File(d, ModelRegistry.bundled.byId(it)!!.fileName) } }
        assumeTrue("yazgı files not available", files != null && files.values.all { it.isFile })
        // As in the app: Whisper (sherpa-onnx, with its own ONNX Runtime) is usually open before the voice.
        System.getenv("JARVIS_WHISPER_DIR")?.let(::File)?.takeIf { File(it, "small-encoder.int8.onnx").isFile }?.let { w ->
            JvmWhisperTranscriber(WhisperFiles(File(w, "small-encoder.int8.onnx").path, File(w, "small-decoder.int8.onnx").path, File(w, "small-tokens.txt").path))
                .use { println("Whisper first: '${it.transcribe(FloatArray(16000))}'") }
        }
        var rec = Recorder()
        var rate = 0
        val tts = DesktopPiperSpeech(Installed(files!!), ModelRegistry.bundled, null, { r -> rate = r; rec })
        val voices = tts.voices()
        assertEquals(8, voices.size, voices.toString())
        val pitch = HashMap<String, Double>()
        for (v in voices) {
            rec = Recorder()
            tts.choose(v.id)
            tts.speak("Merhaba, ben Rick. Sesim böyle.", 1f)
            val s = rec.samples.toFloatArray()
            val rms = kotlin.math.sqrt(s.fold(0.0) { a, x -> a + x * x } / maxOf(1, s.size))
            pitch[v.id] = medianPitch(s, rate)
            println("${v.id} (${v.label}): ${s.size * 1000L / maxOf(1, rate)} ms, rms ${"%.3f".format(rms)}, pitch ${"%.0f".format(pitch[v.id])} Hz")
            System.getenv("JARVIS_YAZGI_WAV")?.let { writeWav(File(it.removeSuffix(".wav") + "-" + v.id.substringAfter(':') + ".wav"), rec.samples, rate) }
            assertTrue(s.size > rate, "${v.id}: at least a second of speech")
            assertTrue(rms > 0.01, "${v.id}: not silence (rms $rms)")
            val report = tts.lastReport ?: ""
            assertTrue(report.startsWith("yazgı · ${v.label.removePrefix("yazgı · ")}") && "sn ses çalındı" in report, report)
        }
        val men = voices.filter { it.gender == io.github.ahmetdurmus1218.jarvis.ui.VoiceGender.ERKEK }.map { pitch.getValue(it.id) }
        val women = voices.filter { it.gender == io.github.ahmetdurmus1218.jarvis.ui.VoiceGender.KADIN }.map { pitch.getValue(it.id) }
        assertTrue(women.average() > men.average() * 1.3, "women $women vs men $men")
    }

    /** The median of per-frame pitch estimates (autocorrelation, 70–400 Hz) over voiced frames. */
    private fun medianPitch(s: FloatArray, rate: Int): Double {
        val frame = rate / 25
        val found = ArrayList<Double>()
        var at = 0
        while (at + frame * 2 < s.size) {
            val e = (at until at + frame).sumOf { (s[it] * s[it]).toDouble() }
            if (e / frame > 1e-4) {
                var best = 0.0
                var lag = 0
                for (l in rate / 400..rate / 70) {
                    var c = 0.0
                    for (i in at until at + frame) c += s[i] * s[i + l]
                    if (c > best) { best = c; lag = l }
                }
                if (lag > 0 && best > e * 0.3) found += rate.toDouble() / lag
            }
            at += frame
        }
        return found.sorted().let { if (it.isEmpty()) 0.0 else it[it.size / 2] }
    }

    private fun writeWav(f: File, s: List<Float>, rate: Int) {
        val data = java.nio.ByteBuffer.allocate(44 + s.size * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        data.put("RIFF".toByteArray()).putInt(36 + s.size * 2).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
            .putInt(rate).putInt(rate * 2).putShort(2).putShort(16).put("data".toByteArray()).putInt(s.size * 2)
        s.forEach { data.putShort((it.coerceIn(-1f, 1f) * 32767).toInt().toShort()) }
        f.writeBytes(data.array())
    }
}
