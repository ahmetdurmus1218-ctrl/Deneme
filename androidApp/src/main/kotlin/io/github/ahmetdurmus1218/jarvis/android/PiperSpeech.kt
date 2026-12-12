package io.github.ahmetdurmus1218.jarvis.android

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import io.github.ahmetdurmus1218.jarvis.core.models.LockedItem
import io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry
import io.github.ahmetdurmus1218.jarvis.core.tts.TurkishPhonemizer
import io.github.ahmetdurmus1218.jarvis.ui.CepSynth
import io.github.ahmetdurmus1218.jarvis.ui.SpeechOutput
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream

/** The model file and token table taken out of the verified Piper archive. */
data class PiperFiles(val model: String, val tokens: String)

/**
 * Unpacks only the voice model (.onnx) and tokens.txt from the hash-verified Piper .tar.bz2 into a
 * folder next to it. Entry names are reduced to their file name (no path from the archive is ever
 * used), and a marker with the archive's SHA-256 makes it happen once per verified archive.
 */
object PiperArchive {
    fun unpacked(archive: File, sha256: String): PiperFiles? {
        val dir = File(archive.parentFile, archive.name + ".d")
        val model = File(dir, "voice.onnx")
        val tokens = File(dir, "tokens.txt")
        val marker = File(dir, "unpacked.sha256")
        return if (marker.isFile && marker.readText() == sha256 && model.isFile && tokens.isFile) PiperFiles(model.path, tokens.path) else null
    }

    fun unpack(archive: File, sha256: String): PiperFiles {
        unpacked(archive, sha256)?.let { return it }
        val dir = File(archive.parentFile, archive.name + ".d").apply { deleteRecursively(); mkdirs() }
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
                if (e.size > MAX_ENTRY) error("Ses dosyası beklenenden büyük")
                target.outputStream().use { tar.copyTo(it) }
            }
        }
        check(gotModel && gotTokens) { "Ses arşivinde model ya da tokens.txt yok" }
        File(dir, "unpacked.sha256").writeText(sha256)
        return PiperFiles(File(dir, "voice.onnx").path, File(dir, "tokens.txt").path)
    }

    private const val MAX_ENTRY = 300L * 1024 * 1024
}

/**
 * Rick's own Turkish voice: Ahenk Cep when it is installed (D73, natural, with speaking styles),
 * else Piper (tr_TR-dfki-medium) through sherpa-onnx with phonemes from [TurkishPhonemizer]. The
 * next sentence is synthesized while the current one plays. Until a voice is installed (or if it
 * fails to load) the phone's offline Turkish voice speaks instead.
 */
class PiperSpeechOutput(
    private val storage: AndroidModelStorage,
    private val registry: ModelRegistry,
    private val fallback: SpeechOutput,
    /** True when the media volume is all the way down (nothing can be heard). */
    private val mediaMuted: () -> Boolean = { false },
    /** Raises a media volume that is all the way down; returns a note for the user when it did. */
    private val ensureAudible: () -> String? = { null },
    /** Takes (true) / gives back (false) audio focus, so music is lowered while Rick speaks. */
    private val audioFocus: (Boolean) -> Unit = {},
    private val openCep: (Map<String, String>) -> CepSynth = { CepFiles.open(it) },
) : SpeechOutput {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /**
     * The voice is made on its own high-priority thread. While the language model is still writing
     * the rest of an answer it uses every core; at normal priority the voice then came out many
     * seconds late or not at all. The model's threads are created from this thread too, so they
     * inherit its priority.
     */
    private val voiceThread = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread({
            runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO) }
                .recoverCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_DISPLAY) }
            r.run()
        }, "rick-voice")
    }
    private val voice = voiceThread.asCoroutineDispatcher()
    @Volatile private var notice: String? = null

    override fun takeNotice(): String? = notice.also { notice = null }
    private val loadLock = Mutex()
    @Volatile private var tts: OfflineTts? = null
    @Volatile private var failed = false
    @Volatile private var failure: String? = null
    @Volatile private var track: AudioTrack? = null
    @Volatile private var generation = 0
    @Volatile private var cep: CepSynth? = null
    @Volatile private var cepFailed: String? = null
    @Volatile private var style = "neutral"

    private fun item(): LockedItem? = registry.lock.items.firstOrNull { it.id == VOICE }?.takeIf { storage.isInstalled(it) }

    fun installed(): Boolean = item() != null

    fun cepInstalled(): Boolean = CepFiles.paths(storage, registry) != null

    /** Ahenk Cep speaks unless the user picked another voice (Piper or a phone voice) or it failed to open. */
    private fun useCep(): Boolean = cepInstalled() && cepFailed == null && !phoneVoiceChosen() && !(preferred == PIPER_ID && installed())

    override fun mood(emotion: io.github.ahmetdurmus1218.jarvis.core.assistant.Emotion) {
        style = CepSynth.styleOf(emotion)
    }

    /** The voice chosen in Settings: null / [PIPER_ID] = Piper, "system:…" = one of the phone's voices. */
    @Volatile private var preferred: String? = null

    /** True when the user picked one of the phone's own voices and it is (still) there. */
    private fun phoneVoiceChosen(): Boolean = preferred?.let { p -> p != PIPER_ID && p != CEP_ID && fallback.voices().any { it.id == p } } == true

    override fun voices(): List<io.github.ahmetdurmus1218.jarvis.ui.VoiceChoice> = buildList {
        if (cepInstalled()) add(io.github.ahmetdurmus1218.jarvis.ui.VoiceChoice(CEP_ID, "Rick'in yeni sesi (Ahenk Cep)", io.github.ahmetdurmus1218.jarvis.ui.VoiceGender.KADIN, "doğal, duygulu; internetsiz, telefonda üretilir"))
        if (installed()) add(io.github.ahmetdurmus1218.jarvis.ui.VoiceChoice(PIPER_ID, "Rick'in kendi sesi (Piper)", io.github.ahmetdurmus1218.jarvis.ui.VoiceGender.ERKEK, "internetsiz, telefonda üretilir"))
        addAll(fallback.voices())
    }

    override fun choose(id: String?) {
        preferred = id
        fallback.choose(id?.takeIf { it != PIPER_ID && it != CEP_ID })
    }

    override fun openVoiceSettings(): Boolean = fallback.openVoiceSettings()

    override val engineName: String
        get() = when {
            phoneVoiceChosen() -> fallback.engineName
            useCep() && cep != null -> "Ahenk Cep (Rick'in yeni sesi, cihaz içi)"
            useCep() -> "Ahenk Cep (hazırlanıyor)"
            tts != null -> "Piper tr_TR-dfki-medium (Rick'in kendi sesi, cihaz içi)"
            installed() && !failed -> "Piper (hazırlanıyor) · şimdilik: " + fallback.engineName
            else -> fallback.engineName
        }

    override val silentReason: String?
        get() = when {
            mediaMuted() -> "Telefonun medya sesi kapalı; yan taraftaki ses tuşuyla açın."
            phoneVoiceChosen() -> fallback.silentReason
            useCep() -> null
            tts != null -> null
            installed() && !failed -> null // still loading: speak() waits for it
            failed -> "Rick'in sesi açılamadı (${failure ?: "bilinmeyen hata"}). Modeller ekranından Piper'ı silip yeniden indirin."
            else -> fallback.silentReason
        }

    /** The voice to offer when none is installed: the new, more natural one (D73). */
    override val ownModelGroup: String? get() = if (installed() || cepInstalled()) null else CepFiles.GROUP

    /** Loads the voice in the background so the first answer does not wait for unpacking. */
    fun warmUp() {
        if (useCep()) scope.launch { loadCep() }
        else if (tts == null && !failed && installed()) scope.launch { load() }
    }

    private suspend fun loadCep(): CepSynth? = loadLock.withLock {
        cep?.let { return it }
        if (cepFailed != null) return null
        val paths = CepFiles.paths(storage, registry) ?: return null
        try {
            withContext(voice) { openCep(paths) }.also { cep = it }
        } catch (e: Throwable) {
            Log.w(TAG, "Ahenk Cep voice failed to load", e)
            cepFailed = e.message ?: e.javaClass.simpleName
            null
        }
    }

    private suspend fun load(): OfflineTts? = loadLock.withLock {
        tts?.let { return it }
        if (failed) return null
        val it = item() ?: return null
        try {
            val files = withContext(Dispatchers.IO) { PiperArchive.unpack(File(storage.pathOf(it)), it.sha256) }
            withContext(voice) { createTts(files) }
        } catch (e: Throwable) {
            Log.w(TAG, "Piper voice failed to load", e)
            failed = true
            failure = e.message ?: e.javaClass.simpleName
            null
        }
    }

    private fun createTts(files: PiperFiles): OfflineTts {
        val cfg = OfflineTtsConfig(
            model = OfflineTtsModelConfig(
                vits = OfflineTtsVitsModelConfig(model = files.model, tokens = files.tokens),
                numThreads = 2,
            ),
        )
        return OfflineTts(null, cfg).also { tts = it }
    }

    /** Synthesizes [text] without playing it (samples, sample rate); null when the voice is not available. */
    suspend fun render(text: String, rate: Float = 1f): Pair<FloatArray, Int>? {
        val engine = load() ?: return null
        val parts = TurkishPhonemizer.codepoints(text).map { row ->
            withContext(voice) { engine.generateWithConfig("x", GenerationConfig(speed = rate, phonemeCodepoints = arrayOf(row))).samples }
        }
        val all = FloatArray(parts.sumOf { it.size })
        var p = 0
        for (a in parts) { a.copyInto(all, p); p += a.size }
        return all to engine.sampleRate()
    }

    override suspend fun speak(text: String, rate: Float) {
        // A media volume at zero would make every answer silent: turn it up (the user asked for a
        // spoken answer; "Sesli yanıt" in Settings turns speaking off altogether).
        ensureAudible()?.let { notice = it }
        // Installed but still unpacking (first answer after start): wait for it rather than fall back to
        // a system voice that many phones do not have offline, which would leave the answer silent.
        if (useCep()) {
            val v = loadCep()
            if (v != null) {
                val pieces = v.pieces(text, rate)
                if (pieces.isEmpty()) return
                val mood = style
                return play(v.sampleRate, pieces.size) { i -> v.render(pieces[i], mood, rate, seed = i.toLong()) }
            }
        }
        val engine = if (installed() && !phoneVoiceChosen()) load() else null
        if (engine == null) {
            audioFocus(true)
            try { return fallback.speak(text, rate) } finally { audioFocus(false) }
        }
        val rows = TurkishPhonemizer.codepoints(text)
        if (rows.isEmpty()) return
        play(engine.sampleRate(), rows.size) { i ->
            engine.generateWithConfig("x", GenerationConfig(speed = rate, phonemeCodepoints = arrayOf(rows[i]))).samples
        }
    }

    /** Plays [count] parts in order on the voice thread; part i + 1 is made while part i plays. */
    private suspend fun play(sampleRate: Int, count: Int, render: (Int) -> FloatArray) {
        val gen = ++generation
        withContext(Dispatchers.IO) {
            val out = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setSampleRate(sampleRate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT) * 4)
                .build()
            track = out
            audioFocus(true)
            try {
                out.play()
                fun synth(i: Int) = async(voice) { render(i) }
                var next = synth(0)
                var written = 0L
                for (i in 0 until count) {
                    val samples = next.await()
                    if (i + 1 < count) next = synth(i + 1)
                    if (gen != generation) break
                    var off = 0
                    while (off < samples.size && gen == generation) {
                        val n = out.write(samples, off, minOf(4096, samples.size - off), AudioTrack.WRITE_BLOCKING)
                        if (n <= 0) break
                        off += n
                        written += n
                    }
                }
                // The tail is still in the track's buffer: wait until it has actually been heard.
                val deadline = System.currentTimeMillis() + 2_000 + written * 1000 / sampleRate
                while (gen == generation && (out.playbackHeadPosition.toLong() and 0xffffffffL) < written &&
                    System.currentTimeMillis() < deadline
                ) Thread.sleep(15)
            } finally {
                track = null
                runCatching { out.pause(); out.flush() }
                out.release()
                audioFocus(false)
            }
        }
    }

    override fun stop() {
        generation++
        runCatching { track?.pause(); track?.flush() }
        fallback.stop()
    }

    companion object {
        private const val TAG = "JarvisPiper"
        const val VOICE = "tts-piper-tr-dfki-medium"
        const val GROUP = "tts-piper-tr"
        const val PIPER_ID = "piper"
        const val CEP_ID = "ahenk-cep"
    }
}
