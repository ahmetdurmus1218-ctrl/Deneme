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
 * Rick's own Turkish voice: yazgı-tts-1 when it is installed (D79, the user's choice; streamed, speech
 * starts after about half a second of audio is made), else Ahenk Cep (D73, with speaking styles), else Piper (tr_TR-dfki-medium) through sherpa-onnx with phonemes from [TurkishPhonemizer]. The
 * next sentence is synthesized while the current one plays. Until a voice is installed (or if it
 * fails to load) the phone's offline Turkish voice speaks instead.
 */
class PiperSpeechOutput(
    private val storage: io.github.ahmetdurmus1218.jarvis.ui.ModelStorage,
    private val registry: ModelRegistry,
    private val fallback: SpeechOutput,
    /** True when the media volume is all the way down (nothing can be heard). */
    private val mediaMuted: () -> Boolean = { false },
    /** Raises a media volume that is all the way down; returns a note for the user when it did. */
    private val ensureAudible: () -> String? = { null },
    /** Takes (true) / gives back (false) audio focus, so music is lowered while Rick speaks. */
    private val audioFocus: (Boolean) -> Unit = {},
    private val openCep: (Map<String, String>) -> CepSynth = { CepFiles.open(it) },
    /** Opens yazgı from the folder that holds its two weight files (the graphs come from the app's assets). */
    private val openYazgi: ((File) -> io.github.ahmetdurmus1218.jarvis.ui.YazgiSynth)? = null,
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
    @Volatile private var yazgi: io.github.ahmetdurmus1218.jarvis.ui.YazgiSynth? = null
    @Volatile private var yazgiFailed: String? = null
    @Volatile private var report: String? = null
    /** Samples the speaker actually played in the last streamed answer (AudioTrack's playback head). */
    @Volatile private var heard = 0L

    override val lastReport: String? get() = report

    private fun item(): LockedItem? = registry.lock.items.firstOrNull { it.id == VOICE }?.takeIf { storage.isInstalled(it) }

    fun installed(): Boolean = item() != null

    fun cepInstalled(): Boolean = CepFiles.paths(storage, registry) != null

    fun yazgiInstalled(): Boolean = openYazgi != null && YazgiFiles.folder(storage, registry) != null

    /** yazgı speaks unless the user picked another voice that is there, or it failed to open. */
    private fun useYazgi(): Boolean = yazgiInstalled() && yazgiFailed == null && !phoneVoiceChosen() &&
        !(preferred == PIPER_ID && installed()) && !(preferred == CEP_ID && cepInstalled())

    private fun yazgiVoice(): String =
        preferred?.takeIf { it.startsWith(YAZGI_PREFIX) }?.removePrefix(YAZGI_PREFIX) ?: io.github.ahmetdurmus1218.jarvis.ui.YazgiSynth.DEFAULT_VOICE

    /** Ahenk Cep speaks unless the user picked another voice (Piper or a phone voice) or it failed to open. */
    private fun useCep(): Boolean = !useYazgi() && cepInstalled() && cepFailed == null && !phoneVoiceChosen() && !(preferred == PIPER_ID && installed())

    override fun mood(emotion: io.github.ahmetdurmus1218.jarvis.core.assistant.Emotion) {
        style = CepSynth.styleOf(emotion)
    }

    /** The voice chosen in Settings: null / [PIPER_ID] = Piper, "system:…" = one of the phone's voices. */
    @Volatile private var preferred: String? = null

    /** True when the user picked one of the phone's own voices and it is (still) there. */
    private fun phoneVoiceChosen(): Boolean = preferred?.let { p -> p != PIPER_ID && p != CEP_ID && !p.startsWith(YAZGI_PREFIX) && fallback.voices().any { it.id == p } } == true

    override fun voices(): List<io.github.ahmetdurmus1218.jarvis.ui.VoiceChoice> = buildList {
        if (yazgiInstalled()) YAZGI_VOICES.forEach { v ->
            add(
                io.github.ahmetdurmus1218.jarvis.ui.VoiceChoice(
                    YAZGI_PREFIX + v, "yazgı · ${io.github.ahmetdurmus1218.jarvis.ui.YazgiSynth.label(v)}",
                    if (v.startsWith("female")) io.github.ahmetdurmus1218.jarvis.ui.VoiceGender.KADIN else io.github.ahmetdurmus1218.jarvis.ui.VoiceGender.ERKEK,
                    "en doğal ses; internetsiz, telefonda üretilir",
                ),
            )
        }
        if (cepInstalled()) add(io.github.ahmetdurmus1218.jarvis.ui.VoiceChoice(CEP_ID, "Rick'in yeni sesi (Ahenk Cep)", io.github.ahmetdurmus1218.jarvis.ui.VoiceGender.KADIN, "doğal, duygulu; internetsiz, telefonda üretilir"))
        if (installed()) add(io.github.ahmetdurmus1218.jarvis.ui.VoiceChoice(PIPER_ID, "Rick'in kendi sesi (Piper)", io.github.ahmetdurmus1218.jarvis.ui.VoiceGender.ERKEK, "internetsiz, telefonda üretilir"))
        addAll(fallback.voices())
    }

    override fun choose(id: String?) {
        preferred = id
        fallback.choose(id?.takeIf { it != PIPER_ID && it != CEP_ID && !it.startsWith(YAZGI_PREFIX) })
    }

    override fun openVoiceSettings(): Boolean = fallback.openVoiceSettings()

    override val engineName: String
        get() = when {
            phoneVoiceChosen() -> fallback.engineName
            useYazgi() && yazgi != null -> "yazgı-tts-1 (Rick'in sesi, cihaz içi)"
            useYazgi() -> "yazgı-tts-1 (hazırlanıyor)"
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
            preferred?.startsWith(YAZGI_PREFIX) == true && yazgiFailed != null && !useCep() && !installed() && fallback.silentReason != null ->
                "yazgı sesi açılamadı ($yazgiFailed)."
            useYazgi() || useCep() -> null
            tts != null -> null
            installed() && !failed -> null // still loading: speak() waits for it
            failed -> "Rick'in sesi açılamadı (${failure ?: "bilinmeyen hata"}). Modeller ekranından Piper'ı silip yeniden indirin."
            else -> fallback.silentReason
        }

    /** The voice to offer when none is installed: the new, more natural one (D73). */
    override val ownModelGroup: String? get() =
        if (installed() || cepInstalled() || yazgiInstalled()) null else if (openYazgi != null) YazgiFiles.GROUP else CepFiles.GROUP

    /** Loads the voice in the background so the first answer does not wait for unpacking. */
    fun warmUp() {
        if (useYazgi()) scope.launch { loadYazgi() }
        else if (useCep()) scope.launch { loadCep() }
        else if (tts == null && !failed && installed()) scope.launch { load() }
    }

    private suspend fun loadYazgi(): io.github.ahmetdurmus1218.jarvis.ui.YazgiSynth? = loadLock.withLock {
        yazgi?.let { return it }
        if (yazgiFailed != null) return null
        val open = openYazgi ?: return null
        val folder = YazgiFiles.folder(storage, registry) ?: return null
        try {
            withContext(voice) { open(folder) }.also { yazgi = it }
        } catch (e: Throwable) {
            Log.w(TAG, "yazgı voice failed to load", e)
            yazgiFailed = e.message ?: e.javaClass.simpleName
            null
        }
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

    private val playing = java.util.concurrent.atomic.AtomicInteger(0)
    @Volatile private var quietSince = 0L

    override fun soundingWithin(ms: Long): Boolean =
        playing.get() > 0 || android.os.SystemClock.uptimeMillis() - quietSince < ms

    // The playback head advances only after frames have played. Enqueue time is not playback.
    override suspend fun speakMeasured(text: String, rate: Float, onPlayback: () -> Unit) = kotlinx.coroutines.coroutineScope {
        val previous = track
        val monitor = launch {
            while (true) {
                kotlinx.coroutines.delay(20)
                val current = track ?: continue
                if (current !== previous && runCatching { current.playbackHeadPosition > 0 }.getOrDefault(false)) {
                    onPlayback()
                    break
                }
            }
        }
        try { speak(text, rate) } finally { monitor.cancel() }
    }

    override suspend fun speak(text: String, rate: Float) {
        playing.incrementAndGet()
        try {
            speakNow(text, rate)
        } finally {
            quietSince = android.os.SystemClock.uptimeMillis()
            playing.decrementAndGet()
        }
    }

    private suspend fun speakNow(text: String, rate: Float) {
        report = null
        // A media volume at zero would make every answer silent: turn it up (the user asked for a
        // spoken answer; "Sesli yanıt" in Settings turns speaking off altogether).
        ensureAudible()?.let { notice = it }
        // Installed but still unpacking (first answer after start): wait for it rather than fall back to
        // a system voice that many phones do not have offline, which would leave the answer silent.
        if (useYazgi()) {
            val v = loadYazgi()
            val who = yazgiVoice()
            if (v == null) {
                report = "yazgı açılamadı: ${yazgiFailed ?: "dosyalar bulunamadı"}"
            } else {
                val t0 = System.nanoTime()
                heard = 0L
                try {
                    val (played, firstMs) = stream(v.sampleRate) { gen, write -> v.stream(text, who, seed = text.hashCode().toLong()) { write(it); gen == generation } }
                    report = "yazgı · ${io.github.ahmetdurmus1218.jarvis.ui.YazgiSynth.label(who)}: " +
                        "${io.github.ahmetdurmus1218.jarvis.ui.speechSeconds(played * 1000 / v.sampleRate)} sn ses yapıldı, " +
                        "${io.github.ahmetdurmus1218.jarvis.ui.speechSeconds(minOf(heard, played) * 1000 / v.sampleRate)} sn hoparlörden çaldı" +
                        (firstMs?.let { " (ilk ses ${io.github.ahmetdurmus1218.jarvis.ui.speechSeconds(it)} sn sonra)" } ?: "") +
                        " · toplam ${io.github.ahmetdurmus1218.jarvis.ui.speechSeconds((System.nanoTime() - t0) / 1_000_000)} sn"
                    return
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    // Say it with another voice rather than stay silent, and say why.
                    Log.w(TAG, "yazgı failed while speaking", e)
                    val why = e.message ?: e.javaClass.simpleName
                    report = "yazgı konuşurken hata: $why"
                    notice = "🔇 yazgı sesi çalışmadı ($why); başka bir sesle söyledim."
                }
            }
        }
        if (useCep() || (cepInstalled() && cepFailed == null && preferred?.startsWith(YAZGI_PREFIX) == true)) {
            val v = loadCep()
            if (v != null) {
                val pieces = v.pieces(text, rate)
                if (pieces.isEmpty()) return
                val mood = style
                val played = play(v.sampleRate, pieces.size) { i -> v.render(pieces[i], mood, rate, seed = i.toLong()) }
                report = listOfNotNull(report, "Ahenk Cep: ${io.github.ahmetdurmus1218.jarvis.ui.speechSeconds(played * 1000 / v.sampleRate)} sn ses çalındı").joinToString(" → ")
                return
            }
        }
        val engine = if (installed() && !phoneVoiceChosen()) load() else null
        if (engine == null) {
            report = listOfNotNull(report, fallback.silentReason ?: "${fallback.engineName} ile söylendi").joinToString(" → ")
            audioFocus(true)
            try { return fallback.speak(text, rate) } finally { audioFocus(false) }
        }
        val rows = TurkishPhonemizer.codepoints(text)
        if (rows.isEmpty()) return
        val played = play(engine.sampleRate(), rows.size) { i ->
            engine.generateWithConfig("x", GenerationConfig(speed = rate, phonemeCodepoints = arrayOf(rows[i]))).samples
        }
        report = listOfNotNull(report, "Piper: ${io.github.ahmetdurmus1218.jarvis.ui.speechSeconds(played * 1000 / engine.sampleRate())} sn ses çalındı").joinToString(" → ")
    }

    /** Speech into samples (D100): the same voices in the same order as [speak], English from the phone's voices. */
    override suspend fun record(text: String, rate: Float, english: Boolean, speaker: Int): io.github.ahmetdurmus1218.jarvis.ui.Recorded? {
        if (english) return fallback.record(text, rate, true, speaker)
        fun join(parts: List<FloatArray>): FloatArray {
            val out = FloatArray(parts.sumOf { it.size }); var at = 0
            for (p in parts) { p.copyInto(out, at); at += p.size }
            return out
        }
        if (useYazgi()) {
            val v = loadYazgi()
            if (v != null) {
                val who = io.github.ahmetdurmus1218.jarvis.ui.YazgiSynth.voiceFor(speaker, yazgiVoice(), v.voiceIds())
                val parts = ArrayList<FloatArray>()
                val ok = runCatching { withContext(Dispatchers.Default) { v.stream(text, who, seed = text.hashCode().toLong()) { parts += it; true } } }
                    .onFailure { Log.w(TAG, "yazgı failed while recording", it) }.isSuccess
                if (ok && parts.isNotEmpty()) return io.github.ahmetdurmus1218.jarvis.ui.Recorded(join(parts), v.sampleRate, "yazgı · ${io.github.ahmetdurmus1218.jarvis.ui.YazgiSynth.label(who)}")
            }
        }
        if (cepInstalled() && cepFailed == null && preferred != PIPER_ID && !phoneVoiceChosen()) {
            val v = loadCep()
            if (v != null) {
                val pieces = v.pieces(text, rate)
                val mood = style
                val parts = withContext(Dispatchers.Default) { pieces.indices.map { v.render(pieces[it], mood, rate, seed = it.toLong()) } }
                if (parts.isNotEmpty()) return io.github.ahmetdurmus1218.jarvis.ui.Recorded(join(parts), v.sampleRate, "Ahenk Cep")
            }
        }
        val engine = if (installed() && !phoneVoiceChosen()) load() else null
        if (engine != null) {
            val rows = TurkishPhonemizer.codepoints(text)
            val parts = withContext(Dispatchers.Default) { rows.map { engine.generateWithConfig("x", GenerationConfig(speed = rate, phonemeCodepoints = arrayOf(it))).samples } }
            if (parts.isNotEmpty()) return io.github.ahmetdurmus1218.jarvis.ui.Recorded(join(parts), engine.sampleRate(), "Piper")
        }
        return fallback.record(text, rate, false)
    }

    private fun openTrack(sampleRate: Int): AudioTrack = AudioTrack.Builder()
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setSampleRate(sampleRate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
        .setTransferMode(AudioTrack.MODE_STREAM)
        // A larger buffer for streamed speech: the next pieces are still being made while it plays.
        .setBufferSizeInBytes(maxOf(AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT) * 4, sampleRate * 4 * 4))
        .build().also { startEarly(it, sampleRate) }

    /**
     * A streamed track starts playing only once its whole buffer is full (Android's default start threshold).
     * The buffer holds 4 s, so a short sentence like "Merhaba, ben Rick. Sesim böyle." never started: it was
     * made and thrown away in silence (D130). Start after a quarter of a second instead.
     */
    private fun startEarly(track: AudioTrack, sampleRate: Int) {
        runCatching { track.setStartThresholdInFrames(minOf(track.bufferSizeInFrames, sampleRate / 4)) }
            .onFailure { Log.w(TAG, "start threshold not set", it) }
    }

    /**
     * Everything is written: let the track play what is left ([AudioTrack.stop] drains a streamed track, also one
     * that never reached its start threshold) and wait until it has been heard. Returns the frames played.
     */
    private fun finish(out: AudioTrack, written: Long, sampleRate: Int, gen: Int): Long {
        if (gen == generation && written > 0) runCatching { out.stop() }
        val deadline = System.currentTimeMillis() + 2_000 + written * 1000 / sampleRate
        var played = 0L
        while (gen == generation && System.currentTimeMillis() < deadline) {
            val head = out.playbackHeadPosition.toLong() and 0xffffffffL
            if (head > played) played = head
            if (played >= written) break
            // Some phones reset the position once a stopped track has drained.
            if (played > 0 && head == 0L && out.playState == AudioTrack.PLAYSTATE_STOPPED) { played = written; break }
            Thread.sleep(15)
        }
        return played
    }

    /** Plays audio as [produce] makes it, on the voice thread (writing blocks while the track is full). */
    private suspend fun stream(sampleRate: Int, produce: (Int, (FloatArray) -> Unit) -> Unit): Pair<Long, Long?> {
        val gen = ++generation
        val t0 = System.nanoTime()
        return withContext(voice) {
            val out = openTrack(sampleRate)
            track = out
            audioFocus(true)
            var written = 0L
            var first: Long? = null
            try {
                out.play()
                produce(gen) { samples ->
                    if (first == null && samples.isNotEmpty()) first = (System.nanoTime() - t0) / 1_000_000
                    var off = 0
                    while (off < samples.size && gen == generation) {
                        val n = out.write(samples, off, minOf(4096, samples.size - off), AudioTrack.WRITE_BLOCKING)
                        if (n <= 0) break
                        off += n
                        written += n
                    }
                }
                heard = finish(out, written, sampleRate, gen)
            } finally {
                track = null
                runCatching { out.pause(); out.flush() }
                out.release()
                audioFocus(false)
            }
            written to first
        }
    }

    /** Plays [count] parts in order on the voice thread; part i + 1 is made while part i plays. */
    private suspend fun play(sampleRate: Int, count: Int, render: (Int) -> FloatArray): Long {
        val gen = ++generation
        return withContext(Dispatchers.IO) {
            val out = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setSampleRate(sampleRate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT) * 4)
                .build().also { startEarly(it, sampleRate) }
            track = out
            audioFocus(true)
            var written = 0L
            try {
                out.play()
                fun synth(i: Int) = async(voice) { render(i) }
                var next = synth(0)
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
                finish(out, written, sampleRate, gen)
            } finally {
                track = null
                runCatching { out.pause(); out.flush() }
                out.release()
                audioFocus(false)
            }
            written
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
        const val YAZGI_PREFIX = "yazgi:"
        val YAZGI_VOICES = listOf("male-01", "male-02", "male-03", "male-04", "female-01", "female-02", "female-03", "female-04")
    }
}
