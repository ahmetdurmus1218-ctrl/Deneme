package io.github.ahmetdurmus1218.jarvis.desktop.tts

import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import io.github.ahmetdurmus1218.jarvis.core.models.LockedItem
import io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry
import io.github.ahmetdurmus1218.jarvis.core.tts.TurkishPhonemizer
import io.github.ahmetdurmus1218.jarvis.ui.ModelStorage
import io.github.ahmetdurmus1218.jarvis.ui.SpeechOutput
import io.github.ahmetdurmus1218.jarvis.ui.CepSynth
import io.github.ahmetdurmus1218.jarvis.ui.YazgiSynth
import io.github.ahmetdurmus1218.jarvis.ui.VoiceChoice
import io.github.ahmetdurmus1218.jarvis.ui.speechSeconds
import io.github.ahmetdurmus1218.jarvis.ui.VoiceGender
import io.github.ahmetdurmus1218.jarvis.core.assistant.Emotion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.SourceDataLine

data class PiperFiles(val model: String, val tokens: String)

/**
 * Takes only the voice model (.onnx) and tokens.txt out of the hash-verified Piper .tar.bz2. Entry
 * paths are reduced to their file name, so nothing in the archive can write outside the folder.
 */
object PiperArchive {
    private fun dirOf(archive: File) = File(archive.parentFile, archive.name + ".d")

    fun unpacked(archive: File, sha256: String): PiperFiles? {
        val dir = dirOf(archive)
        val model = File(dir, "voice.onnx")
        val tokens = File(dir, "tokens.txt")
        val marker = File(dir, "unpacked.sha256")
        return if (marker.isFile && marker.readText() == sha256 && model.isFile && tokens.isFile) PiperFiles(model.path, tokens.path) else null
    }

    fun unpack(archive: File, sha256: String): PiperFiles {
        unpacked(archive, sha256)?.let { return it }
        val dir = dirOf(archive).apply { deleteRecursively(); mkdirs() }
        var gotModel = false
        var gotTokens = false
        TarArchiveInputStream(BZip2CompressorInputStream(BufferedInputStream(FileInputStream(archive), 1 shl 16))).use { tar ->
            while (true) {
                val e = tar.nextEntry ?: break
                if (!e.isFile) continue
                val name = e.name.substringAfterLast('/')
                val target = when {
                    name.endsWith(".onnx") && !gotModel -> File(dir, "voice.onnx").also { gotModel = true }
                    name == "tokens.txt" -> File(dir, "tokens.txt").also { gotTokens = true }
                    else -> continue
                }
                require(e.size <= MAX_ENTRY) { "Ses dosyası beklenenden büyük" }
                target.outputStream().use { tar.copyTo(it) }
            }
        }
        check(gotModel && gotTokens) { "Ses arşivinde model ya da tokens.txt yok" }
        File(dir, "unpacked.sha256").writeText(sha256)
        return PiperFiles(File(dir, "voice.onnx").path, File(dir, "tokens.txt").path)
    }

    private const val MAX_ENTRY = 300L * 1024 * 1024
}

/** Piper through sherpa-onnx, fed with phonemes from [TurkishPhonemizer]. */
class PiperSynth(files: PiperFiles, threads: Int = 2) : AutoCloseable {
    private val tts = OfflineTts(
        OfflineTtsConfig.builder()
            .setModel(
                OfflineTtsModelConfig.builder()
                    .setVits(OfflineTtsVitsModelConfig.builder().setModel(files.model).setTokens(files.tokens).build())
                    .setNumThreads(threads)
                    .build(),
            )
            .build(),
    )
    val sampleRate: Int get() = tts.sampleRate

    /** One sentence of phonemes (code points) → samples. */
    fun sentence(codepoints: IntArray, speed: Float): FloatArray {
        val cfg = GenerationConfig().apply {
            this.speed = speed
            phonemeCodepoints = arrayOf(codepoints)
        }
        return tts.generateWithConfig("x", cfg).samples
    }

    override fun close() = tts.release()
}

/** Where synthesized audio goes: the sound card, or a recorder in tests. */
interface AudioSink : AutoCloseable {
    /** Blocks until the samples are queued. */
    fun write(samples: FloatArray, off: Int, len: Int)
    /** Blocks until everything written has been played. */
    fun drain()
    fun abort()
}

class SpeakerSink(rate: Int) : AudioSink {
    private val format = AudioFormat(rate.toFloat(), 16, 1, true, false)
    private val line: SourceDataLine = AudioSystem.getSourceDataLine(format).apply { open(format, rate); start() }

    override fun write(samples: FloatArray, off: Int, len: Int) {
        val buf = ByteBuffer.allocate(len * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (i in off until off + len) buf.putShort((samples[i].coerceIn(-1f, 1f) * 32767f).toInt().toShort())
        line.write(buf.array(), 0, buf.position())
    }
    override fun drain() = line.drain()
    override fun abort() { line.stop(); line.flush() }
    override fun close() = line.close()
}

/**
 * Rick's own Turkish voice on the PC (the same files as the phone): yazgı-tts-1 when it is installed
 * (D79, the user's choice), else Ahenk Cep (D73), else Piper. yazgı streams: speech starts after about
 * half a second of audio is made. Until a voice is installed, [fallback] speaks.
 */
class DesktopPiperSpeech(
    private val storage: ModelStorage,
    private val registry: ModelRegistry,
    private val fallback: SpeechOutput?,
    private val openSink: (Int) -> AudioSink = ::SpeakerSink,
    private val openCep: (Map<String, String>) -> CepSynth = { CepFiles.open(it) },
    private val openYazgi: (File) -> YazgiSynth = { YazgiFiles.open(it, threads = YAZGI_THREADS) },
) : SpeechOutput {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val loadLock = Mutex()
    @Volatile private var synth: PiperSynth? = null
    @Volatile private var failed: String? = null
    @Volatile private var cep: CepSynth? = null
    @Volatile private var cepFailed: String? = null
    @Volatile private var sink: AudioSink? = null
    @Volatile private var generation = 0
    @Volatile private var preferred: String? = null
    @Volatile private var style = "neutral"
    @Volatile private var yazgi: YazgiSynth? = null
    @Volatile private var yazgiFailed: String? = null
    @Volatile private var report: String? = null
    @Volatile private var notice: String? = null

    override val lastReport: String? get() = report

    override fun takeNotice(): String? = notice.also { notice = null }

    private fun item(): LockedItem? = registry.lock.items.firstOrNull { it.id == VOICE }?.takeIf { storage.isInstalled(it) }

    fun installed() = item() != null

    fun cepInstalled() = CepFiles.paths(storage, registry) != null

    fun yazgiInstalled() = YazgiFiles.folder(storage, registry) != null

    /** yazgı speaks unless the user picked another voice that is there, or it failed to open. */
    private fun useYazgi() = yazgiInstalled() && yazgiFailed == null &&
        !(preferred == PIPER_ID && installed()) && !(preferred == CEP_ID && cepInstalled())

    /** The yazgı voice: the one picked in Settings, else the first male voice. */
    private fun yazgiVoice(): String = preferred?.takeIf { it.startsWith(YAZGI_PREFIX) }?.removePrefix(YAZGI_PREFIX) ?: YazgiSynth.DEFAULT_VOICE

    /** Ahenk Cep speaks unless the user picked Piper (and Piper is there) or it failed to open. */
    private fun useCep() = !useYazgi() && cepInstalled() && cepFailed == null && !(preferred == PIPER_ID && installed())

    override fun voices(): List<VoiceChoice> = buildList {
        if (yazgiInstalled()) YAZGI_VOICES.forEach { v ->
            add(VoiceChoice(YAZGI_PREFIX + v, "yazgı · ${YazgiSynth.label(v)}", if (v.startsWith("female")) VoiceGender.KADIN else VoiceGender.ERKEK, "en doğal ses; internetsiz"))
        }
        if (cepInstalled()) add(VoiceChoice(CEP_ID, "Rick'in yeni sesi (Ahenk Cep)", VoiceGender.KADIN, "doğal, duygulu; internetsiz"))
        if (installed()) add(VoiceChoice(PIPER_ID, "Rick'in eski sesi (Piper)", VoiceGender.ERKEK, "internetsiz"))
        fallback?.let { addAll(it.voices()) }
    }

    override fun choose(id: String?) {
        preferred = id
        fallback?.choose(id?.takeIf { it != PIPER_ID && it != CEP_ID && !it.startsWith(YAZGI_PREFIX) })
    }

    override fun mood(emotion: Emotion) {
        style = CepSynth.styleOf(emotion)
    }

    override val engineName: String
        get() = when {
            useYazgi() && yazgi != null -> "yazgı-tts-1 (Rick'in sesi, bilgisayarda)"
            useYazgi() -> "yazgı-tts-1 (hazırlanıyor)"
            useCep() && cep != null -> "Ahenk Cep (Rick'in yeni sesi, bilgisayarda)"
            useCep() -> "Ahenk Cep (hazırlanıyor)"
            synth != null -> "Piper tr_TR-dfki-medium (Rick'in kendi sesi, bilgisayarda)"
            failed != null -> "Piper açılamadı ($failed)" + (fallback?.let { " · " + it.engineName } ?: "")
            installed() -> "Piper (hazırlanıyor)"
            else -> fallback?.engineName ?: "Ses yok: Modeller ekranından Rick'in Türkçe sesini indirin"
        }

    override val silentReason: String?
        get() = when {
            preferred?.startsWith(YAZGI_PREFIX) == true && yazgiFailed != null && !useCep() && !installed() && fallback == null ->
                "yazgı sesi açılamadı ($yazgiFailed)."
            useYazgi() || useCep() -> null
            synth != null || (installed() && failed == null) -> null
            fallback != null -> fallback.silentReason
            else -> "Bilgisayarda Türkçe ses yok."
        }

    /** The voice to offer when none is installed: the new, more natural one. */
    override val ownModelGroup: String? get() = if (installed() || cepInstalled() || yazgiInstalled()) null else YazgiFiles.GROUP

    fun warmUp() {
        scope.launch {
            when {
                useYazgi() -> loadYazgi()
                useCep() -> loadCep()
                synth == null && failed == null && installed() -> load()
            }
        }
    }

    suspend fun loadYazgi(): YazgiSynth? = loadLock.withLock {
        yazgi?.let { return it }
        if (yazgiFailed != null) return null
        val folder = YazgiFiles.folder(storage, registry) ?: return null
        try {
            withContext(Dispatchers.IO) { openYazgi(folder) }.also { yazgi = it }
        } catch (e: Throwable) {
            yazgiFailed = e.message ?: e.javaClass.simpleName
            null
        }
    }

    suspend fun load(): PiperSynth? = loadLock.withLock {
        synth?.let { return it }
        if (failed != null) return null
        val it = item() ?: return null
        try {
            val files = withContext(Dispatchers.IO) { PiperArchive.unpack(File(storage.pathOf(it)), it.sha256) }
            PiperSynth(files).also { synth = it }
        } catch (e: Throwable) {
            failed = e.message ?: e.javaClass.simpleName
            null
        }
    }

    suspend fun loadCep(): CepSynth? = loadLock.withLock {
        cep?.let { return it }
        if (cepFailed != null) return null
        val paths = CepFiles.paths(storage, registry) ?: return null
        try {
            withContext(Dispatchers.IO) { openCep(paths) }.also { cep = it }
        } catch (e: Throwable) {
            cepFailed = e.message ?: e.javaClass.simpleName
            null
        }
    }

    private val playing = java.util.concurrent.atomic.AtomicInteger(0)
    @Volatile private var quietSince = 0L

    /** Rick's own voice is not taken for a request by the always-on microphone (D130). */
    override fun soundingWithin(ms: Long): Boolean =
        playing.get() > 0 || System.nanoTime() / 1_000_000 - quietSince < ms

    override suspend fun speak(text: String, rate: Float) {
        playing.incrementAndGet()
        try {
            speakNow(text, rate)
        } finally {
            quietSince = System.nanoTime() / 1_000_000
            playing.decrementAndGet()
        }
    }

    private suspend fun speakNow(text: String, rate: Float) {
        report = null
        if (useYazgi()) {
            val voice = loadYazgi()
            val who = yazgiVoice()
            if (voice == null) {
                report = "yazgı açılamadı: ${yazgiFailed ?: "dosyalar bulunamadı"}"
            } else {
                val t0 = System.nanoTime()
                try {
                    val (played, firstMs) = stream(voice.sampleRate) { gen, write ->
                        voice.stream(text, who, seed = text.hashCode().toLong()) { write(it); gen == generation }
                    }
                    report = "yazgı · ${YazgiSynth.label(who)}: ${speechSeconds(played * 1000 / voice.sampleRate)} sn ses çalındı" +
                        (firstMs?.let { " (ilk ses ${speechSeconds(it)} sn sonra)" } ?: "") +
                        " · toplam ${speechSeconds((System.nanoTime() - t0) / 1_000_000)} sn"
                    return
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    // Say it with another voice rather than stay silent, and say why.
                    val why = e.message ?: e.javaClass.simpleName
                    report = "yazgı konuşurken hata: $why"
                    notice = "🔇 yazgı sesi çalışmadı ($why); başka bir sesle söyledim."
                }
            }
        }
        if (useCep() || (cepInstalled() && cepFailed == null && preferred?.startsWith(YAZGI_PREFIX) == true)) {
            val voice = loadCep()
            if (voice != null) {
                val pieces = voice.pieces(text, rate)
                if (pieces.isEmpty()) return
                val mood = style
                val played = play(voice.sampleRate, pieces.size) { i -> voice.render(pieces[i], mood, rate, seed = i.toLong()) }
                report = listOfNotNull(report, "Ahenk Cep: ${speechSeconds(played * 1000 / voice.sampleRate)} sn ses çalındı").joinToString(" → ")
                return
            }
        }
        val engine = if (installed()) load() else null
        if (engine == null) {
            val f = fallback
            report = listOfNotNull(report, f?.let { "${it.engineName} ile söylendi" } ?: "bilgisayarda çalışan başka Türkçe ses yok").joinToString(" → ")
            return f?.speak(text, rate) ?: Unit
        }
        val rows = TurkishPhonemizer.codepoints(text)
        if (rows.isEmpty()) return
        val played = play(engine.sampleRate, rows.size) { i -> engine.sentence(rows[i], rate) }
        report = listOfNotNull(report, "Piper: ${speechSeconds(played * 1000 / engine.sampleRate)} sn ses çalındı").joinToString(" → ")
    }

    /** Speech into samples (D100): the same voices in the same order as [speak], English from Windows. */
    override suspend fun record(text: String, rate: Float, english: Boolean, speaker: Int): io.github.ahmetdurmus1218.jarvis.ui.Recorded? {
        if (english) return fallback?.record(text, rate, true, speaker)
        if (useYazgi()) {
            val voice = loadYazgi()
            if (voice != null) {
                val who = YazgiSynth.voiceFor(speaker, yazgiVoice(), voice.voiceIds())
                val parts = ArrayList<FloatArray>()
                val ok = runCatching { withContext(Dispatchers.Default) { voice.stream(text, who, seed = text.hashCode().toLong()) { parts += it; true } } }.isSuccess
                if (ok && parts.isNotEmpty()) return io.github.ahmetdurmus1218.jarvis.ui.Recorded(join(parts), voice.sampleRate, "yazgı · ${YazgiSynth.label(who)}")
            }
        }
        if (cepInstalled() && cepFailed == null && preferred != PIPER_ID) {
            val voice = loadCep()
            if (voice != null) {
                val pieces = voice.pieces(text, rate)
                val mood = style
                val parts = withContext(Dispatchers.Default) { pieces.indices.map { voice.render(pieces[it], mood, rate, seed = it.toLong()) } }
                if (parts.isNotEmpty()) return io.github.ahmetdurmus1218.jarvis.ui.Recorded(join(parts), voice.sampleRate, "Ahenk Cep")
            }
        }
        val engine = if (installed()) load() else null
        if (engine != null) {
            val rows = TurkishPhonemizer.codepoints(text)
            val parts = withContext(Dispatchers.Default) { rows.map { engine.sentence(it, rate) } }
            if (parts.isNotEmpty()) return io.github.ahmetdurmus1218.jarvis.ui.Recorded(join(parts), engine.sampleRate, "Piper")
        }
        return fallback?.record(text, rate, false)
    }

    private fun join(parts: List<FloatArray>): FloatArray {
        val out = FloatArray(parts.sumOf { it.size })
        var at = 0
        for (p in parts) { p.copyInto(out, at); at += p.size }
        return out
    }

    /** Plays audio as [produce] makes it (on one thread; writing blocks while the speaker is full). */
    private suspend fun stream(sampleRate: Int, produce: (Int, (FloatArray) -> Unit) -> Unit): Pair<Long, Long?> {
        val gen = ++generation
        val t0 = System.nanoTime()
        return withContext(Dispatchers.IO) {
            val out = openSink(sampleRate)
            sink = out
            var written = 0L
            var first: Long? = null
            try {
                produce(gen) { samples ->
                    if (first == null && samples.isNotEmpty()) first = (System.nanoTime() - t0) / 1_000_000
                    var off = 0
                    while (off < samples.size && gen == generation) {
                        val n = minOf(2048, samples.size - off)
                        out.write(samples, off, n)
                        off += n
                        written += n
                    }
                }
                if (gen == generation) out.drain()
            } finally {
                sink = null
                out.close()
            }
            written to first
        }
    }

    /** Plays [count] parts in order; part i + 1 is made while part i plays. */
    private suspend fun play(sampleRate: Int, count: Int, render: (Int) -> FloatArray): Long {
        val gen = ++generation
        return withContext(Dispatchers.IO) {
            val out = openSink(sampleRate)
            sink = out
            var written = 0L
            try {
                fun next(i: Int) = async(Dispatchers.Default) { render(i) }
                var pending = next(0)
                for (i in 0 until count) {
                    val samples = pending.await()
                    if (i + 1 < count) pending = next(i + 1)
                    if (gen != generation) break
                    var off = 0
                    while (off < samples.size && gen == generation) {
                        val n = minOf(2048, samples.size - off)
                        out.write(samples, off, n)
                        off += n
                        written += n
                    }
                }
                if (gen == generation) out.drain()
            } finally {
                sink = null
                out.close()
            }
            written
        }
    }

    override fun stop() {
        generation++
        runCatching { sink?.abort() }
        fallback?.stop()
    }

    companion object {
        const val VOICE = "tts-piper-tr-dfki-medium"
        const val PIPER_ID = "piper"
        const val CEP_ID = "ahenk-cep"
        const val YAZGI_PREFIX = "yazgi:"
        val YAZGI_VOICES = listOf("male-01", "male-02", "male-03", "male-04", "female-01", "female-02", "female-03", "female-04")
        /** The PC has cores to spare; yazgı's talker runs faster on four. */
        const val YAZGI_THREADS = 4
    }
}
