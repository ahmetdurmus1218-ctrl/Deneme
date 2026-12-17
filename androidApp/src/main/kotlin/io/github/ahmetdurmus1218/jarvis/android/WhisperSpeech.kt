package io.github.ahmetdurmus1218.jarvis.android

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import io.github.ahmetdurmus1218.jarvis.core.models.LockedItem
import io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry
import io.github.ahmetdurmus1218.jarvis.core.stt.UtteranceCapture
import io.github.ahmetdurmus1218.jarvis.ui.SpeechInput
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Rick's own speech recognition: the microphone is recorded by this app and decoded on the phone
 * with Whisper small (sherpa-onnx). It does not depend on the phone maker's speech service and works
 * the same on every device once the three hash-verified Whisper files are installed.
 */
class WhisperSpeechInput(
    private val storage: AndroidModelStorage,
    private val registry: ModelRegistry,
    private val ensureMicPermission: suspend () -> Boolean,
) : SpeechInput {
    override val engineName: String
        get() = if (balbal.isInstalled()) "balbal-v2 (Türkçe ses tanıma, cihaz içi)" else "Whisper small (Rick'in kendi ses tanıması, cihaz içi)"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null
    @Volatile private var stopRequested = false
    private val loadLock = Mutex()
    private val decodeLock = Mutex()
    private var transcriber: WhisperTranscriber? = null
    @Volatile private var lastRequest: FloatArray? = null
    private val smartTurn = SmartTurn(storage, registry)
    /** Turkish goes to balbal when it is installed (D123); Whisper for other languages and as the fallback. */
    private val balbal = BalbalOnnx(storage, registry)

    override fun takeLastRequest(): FloatArray? = lastRequest.also { lastRequest = null }

    private fun item(id: String): LockedItem? = registry.lock.items.firstOrNull { it.id == id }

    /** Paths of the three verified Whisper files, or null when not all are installed. */
    fun installedFiles(): Triple<String, String, String>? {
        val enc = item(ENCODER) ?: return null
        val dec = item(DECODER) ?: return null
        val tok = item(TOKENS) ?: return null
        if (!storage.isInstalled(enc) || !storage.isInstalled(dec) || !storage.isInstalled(tok)) return null
        return Triple(storage.pathOf(enc), storage.pathOf(dec), storage.pathOf(tok))
    }

    override fun isAvailable(): Boolean = balbal.isInstalled() || installedFiles() != null

    override fun start(listener: SpeechInput.Listener) {
        if (job?.isActive == true) return
        stopRequested = false
        job = scope.launch {
            try {
                if (!ensureMicPermission()) {
                    listener.onError("Mikrofon izni gerekli. Telefon Ayarları → Uygulamalar → Rick → İzinler → Mikrofon.")
                    return@launch
                }
                if (!isAvailable()) {
                    listener.onError("Ses tanıma dosyaları kurulu değil.")
                    return@launch
                }
                listener.onPartial("Dinliyorum, konuşun…")
                val samples = withContext(Dispatchers.IO) { record(listener) }
                listener.onLevel(0f)
                if (samples == null) {
                    listener.onError("Bir şey duyamadım. Mikrofona dokunup konuşun; susunca kendisi durur.")
                    return@launch
                }
                listener.onRecordingEnd()
                listener.onPartial("Anlamaya çalışıyorum…")
                lastRequest = samples
                val text = transcribeTurkish(samples) ?: ""
                Log.i(TAG, "decoded ${samples.size} samples → ${text.length} chars")
                if (text.isBlank()) listener.onError("Bir şey duyamadım.") else listener.onFinal(text)
            } catch (e: CancellationException) {
                listener.onError("")
                throw e
            } catch (e: Throwable) {
                Log.w(TAG, "whisper failed", e)
                listener.onError("Ses tanıma hatası: ${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

    /** Ends recording; what was said so far is still transcribed. */
    override fun stop() {
        stopRequested = true
    }

    override fun cancel() {
        job?.cancel()
    }

    override suspend fun languagePack(): SpeechInput.LanguagePack = SpeechInput.LanguagePack.READY

    override val canTranscribe: Boolean get() = isAvailable()

    /** Turkish: balbal or Whisper; any other language needs Whisper. */
    override fun canTranscribe(language: String): Boolean = if (language == "tr") isAvailable() else installedFiles() != null

    override suspend fun transcribe(samples: FloatArray): String? {
        return try {
            val t0 = android.os.SystemClock.elapsedRealtime()
            val text = transcribeTurkish(samples) ?: return null
            // How much work standby costs (never what was said: that stays out of the log).
            Log.i(TAG, "standby: ${samples.size / 16} ms of sound decoded in ${android.os.SystemClock.elapsedRealtime() - t0} ms")
            text
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w(TAG, "standby transcription failed", e)
            null
        }
    }

    /** Returns 16 kHz mono samples, or null when nothing was said. */
    @SuppressLint("MissingPermission") // checked by ensureMicPermission() right before
    private suspend fun record(listener: SpeechInput.Listener): FloatArray? {
        val minBuf = AudioRecord.getMinBufferSize(WHISPER_SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION, WHISPER_SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
            // One second of 16-bit audio, in bytes: nothing is lost while Smart Turn decides (D121).
            AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, WHISPER_SAMPLE_RATE * 2),
        )
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release()
            error("Mikrofon açılamadı (başka bir uygulama kullanıyor olabilir)")
        }
        try {
            rec.startRecording()
            if (rec.recordingState != AudioRecord.RECORDSTATE_RECORDING) error("Mikrofon kayda başlamadı (başka bir uygulama kullanıyor olabilir)")
            val ctx = currentCoroutineContext()
            return UtteranceCapture.capture(
                // Non-blocking: a device that delivers no audio must not hang the app (stop must work).
                read = { buf, off, len -> ctx.ensureActive(); rec.read(buf, off, len, AudioRecord.READ_NON_BLOCKING) },
                isStopped = { stopRequested },
                onLevel = listener::onLevel,
                waitForData = { Thread.sleep(10) },
                // Smart Turn (D121): ends a surely finished sentence early, waits longer for an unfinished one.
                turnEnd = smartTurn::chance,
            ).samples
        } finally {
            runCatching { rec.stop() }
            rec.release()
        }
    }

    /** Turkish: balbal first, Whisper when balbal is missing or fails. */
    private suspend fun transcribeTurkish(samples: FloatArray): String? {
        if (balbal.isInstalled()) {
            decodeLock.withLock { withContext(Dispatchers.Default) { balbal.transcribe(samples) } }?.let { return it }
        }
        val paths = installedFiles() ?: return null
        return withContext(Dispatchers.Default) { transcribe(paths, samples) }
    }

    override fun warmUp() {
        if (balbal.isInstalled()) {
            scope.launch(Dispatchers.Default) { balbal.warmUp() }
            return
        }
        val paths = installedFiles() ?: return
        scope.launch(Dispatchers.Default) {
            runCatching {
                loadLock.withLock {
                    if (transcriber?.paths != paths) {
                        transcriber?.close()
                        transcriber = WhisperTranscriber(paths)
                    }
                }
            }
        }
    }

    /** Another language's recognizer (a video to dub), loaded only for that job (D100). */
    private var foreign: WhisperTranscriber? = null

    override suspend fun transcribe(samples: FloatArray, language: String): String? {
        if (language == "tr") return transcribe(samples)
        val paths = installedFiles() ?: return null
        return try {
            val t = loadLock.withLock {
                foreign?.takeIf { it.paths == paths && it.language == language } ?: run {
                    foreign?.close()
                    withContext(Dispatchers.Default) { WhisperTranscriber(paths, language) }.also { foreign = it }
                }
            }
            decodeLock.withLock { withContext(Dispatchers.Default) { t.transcribe(samples) } }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w(TAG, "transcription ($language) failed", e)
            null
        }
    }

    override suspend fun releaseExtra() {
        loadLock.withLock { foreign?.close(); foreign = null }
    }

    private suspend fun transcribe(paths: Triple<String, String, String>, samples: FloatArray): String {
        val t = loadLock.withLock {
            transcriber?.takeIf { it.paths == paths } ?: run {
                transcriber?.close()
                WhisperTranscriber(paths).also { transcriber = it }
            }
        }
        // One decode at a time: standby and the microphone button share the recognizer.
        return decodeLock.withLock { t.transcribe(samples) }
    }

    companion object {
        private const val TAG = "JarvisMic"
        const val ENCODER = "stt-whisper-small-encoder"
        const val DECODER = "stt-whisper-small-decoder"
        const val TOKENS = "stt-whisper-small-tokens"
        const val GROUP = "stt-whisper-small"
    }
}

/**
 * Uses Rick's own recognizer (balbal or Whisper) when its files are installed, otherwise the phone's own on-device recognizer.
 */
class PreferWhisperSpeechInput(
    private val whisper: WhisperSpeechInput,
    private val system: AndroidSpeechInput,
) : SpeechInput {
    private val current: SpeechInput get() = if (whisper.isAvailable()) whisper else system
    private var active: SpeechInput? = null
    override val engineName: String get() = current.engineName
    override fun isAvailable(): Boolean = whisper.isAvailable() || system.isAvailable()
    override fun start(listener: SpeechInput.Listener) {
        val s = current
        active = s
        s.start(listener)
    }
    override fun stop() { (active ?: current).stop() }
    override fun cancel() { (active ?: current).cancel() }
    override val ownModelGroup: String? get() = if (whisper.isAvailable()) null else io.github.ahmetdurmus1218.jarvis.core.stt.Balbal.GROUP
    override fun warmUp() = current.warmUp()
    override val canTranscribe: Boolean get() = whisper.canTranscribe
    override fun canTranscribe(language: String): Boolean = whisper.canTranscribe(language)
    override suspend fun transcribe(samples: FloatArray): String? = whisper.transcribe(samples)
    override suspend fun transcribe(samples: FloatArray, language: String): String? = whisper.transcribe(samples, language)
    override suspend fun releaseExtra() = whisper.releaseExtra()
    override fun takeLastRequest(): FloatArray? = (active ?: current).takeLastRequest()
    override suspend fun languagePack(): SpeechInput.LanguagePack = current.languagePack()
    override suspend fun downloadLanguagePack(): Boolean = current.downloadLanguagePack()
}

const val WHISPER_SAMPLE_RATE = UtteranceCapture.SAMPLE_RATE

/** Whisper small through sherpa-onnx, fully on device. Loading takes a few seconds; keep one instance. */
class WhisperTranscriber(val paths: Triple<String, String, String>, val language: String = "tr") : AutoCloseable {
    private val recognizer = OfflineRecognizer(
        config = OfflineRecognizerConfig(
            featConfig = FeatureConfig(sampleRate = WHISPER_SAMPLE_RATE, featureDim = 80),
            modelConfig = OfflineModelConfig(
                whisper = OfflineWhisperModelConfig(
                    encoder = paths.first,
                    decoder = paths.second,
                    language = language,
                    task = "transcribe",
                ),
                tokens = paths.third,
                numThreads = 4,
                provider = "cpu",
                modelType = "whisper",
                debug = false,
            ),
            decodingMethod = "greedy_search",
        ),
    )

    fun transcribe(samples: FloatArray): String {
        val stream = recognizer.createStream()
        try {
            stream.acceptWaveform(samples, WHISPER_SAMPLE_RATE)
            recognizer.decode(stream)
            return recognizer.getResult(stream).text.trim()
        } finally {
            stream.release()
        }
    }

    override fun close() = recognizer.release()
}
