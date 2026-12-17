package io.github.ahmetdurmus1218.jarvis.android

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Build
import android.util.Log
import android.speech.RecognitionListener
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import androidx.annotation.RequiresApi
import io.github.ahmetdurmus1218.jarvis.ui.SpeechInput
import io.github.ahmetdurmus1218.jarvis.ui.SpeechOutput
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume

private val TURKISH: Locale = Locale.forLanguageTag("tr-TR")

/**
 * Speech-to-text with Android's ON-DEVICE recognizer only (createOnDeviceSpeechRecognizer, API 31+),
 * so audio never leaves the phone. Whisper via sherpa-onnx replaces it in v0.4.
 */
class AndroidSpeechInput(
    private val context: Context,
    private val ensureMicPermission: suspend () -> Boolean,
    private val launch: (suspend () -> Unit) -> Unit,
) : SpeechInput {
    override val engineName = "Android cihaz içi tanıma (tr-TR)"
    private var recognizer: SpeechRecognizer? = null
    /** Set while we cancel on purpose, so the resulting ERROR_CLIENT is not shown as a failure. */
    @Volatile private var cancelling = false
    /** Increments per start(); callbacks and the watchdog of an older session are ignored. */
    private var session = 0

    override fun isAvailable(): Boolean = SpeechRecognizer.isOnDeviceRecognitionAvailable(context)

    private fun recognizerIntent() = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "tr-TR")
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        // Wait for a thinking pause before deciding the sentence is over (the service may ignore these).
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1_600L)
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1_600L)
    }

    /** Must run on the main thread. */
    private fun obtainRecognizer(): SpeechRecognizer =
        recognizer ?: SpeechRecognizer.createOnDeviceSpeechRecognizer(context).also { recognizer = it }

    private fun dropRecognizer() {
        runCatching { recognizer?.destroy() }
        recognizer = null
    }

    override fun start(listener: SpeechInput.Listener) {
        launch { startOnMain(listener, retryIfBusy = true) }
    }

    private suspend fun startOnMain(listener: SpeechInput.Listener, retryIfBusy: Boolean) {
        val mine = ++session
        Log.i(TAG, "start: onDeviceAvailable=${isAvailable()} sdk=${Build.VERSION.SDK_INT}")
        listener.onPartial("Mikrofon açılıyor…")
        if (!ensureMicPermission()) {
            Log.i(TAG, "mic permission denied")
            listener.onError("Mikrofon izni gerekli. Telefon Ayarları → Uygulamalar → Rick → İzinler → Mikrofon.")
            return
        }
        val pack = languagePack()
        Log.i(TAG, "turkish pack: $pack")
        if (pack == SpeechInput.LanguagePack.DOWNLOADABLE) {
            listener.onError(PACK_MISSING)
            return
        }
        // Seen on the emulator and on phones: the service exists but has no Turkish model, and it
        // disconnects (error 11) the moment listening starts. Say so instead of failing cryptically.
        if (pack == SpeechInput.LanguagePack.UNSUPPORTED) {
            listener.onError(TURKISH_UNSUPPORTED)
            return
        }
        if (mine != session) return
        val r = try {
            obtainRecognizer()
        } catch (e: Exception) {
            Log.w(TAG, "createOnDeviceSpeechRecognizer failed", e)
            listener.onError("Telefonun cihaz içi ses tanıması açılamadı: ${e.message ?: e.javaClass.simpleName}")
            return
        }
        cancelling = false
        var ready = false
        var finished = false
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                Log.i(TAG, "ready for speech")
                ready = true
                if (mine == session) listener.onPartial("Dinliyorum, konuşun…")
            }
            override fun onBeginningOfSpeech() { Log.i(TAG, "speech began") }
            override fun onRmsChanged(rmsdB: Float) = listener.onLevel(((rmsdB + 2f) / 12f).coerceIn(0f, 1f))
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() { if (mine == session) listener.onRecordingEnd() }
            override fun onError(error: Int) {
                Log.i(TAG, "error $error (cancelling=$cancelling)")
                finished = true
                if (mine != session) return
                when {
                    cancelling && error == SpeechRecognizer.ERROR_CLIENT -> listener.onError("")
                    error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY && retryIfBusy -> {
                        // A previous session was still closing: start over with a fresh recognizer once.
                        dropRecognizer()
                        launch {
                            kotlinx.coroutines.delay(300)
                            startOnMain(listener, retryIfBusy = false)
                        }
                    }
                    else -> {
                        if (error == SpeechRecognizer.ERROR_SERVER_DISCONNECTED || error == SpeechRecognizer.ERROR_CLIENT ||
                            error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY
                        ) dropRecognizer()
                        listener.onError(errorText(error))
                    }
                }
            }
            override fun onResults(results: Bundle?) {
                finished = true
                Log.i(TAG, "results: ${results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.size ?: 0} candidates")
                if (mine != session) return
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                if (text.isBlank()) listener.onError(NOTHING_HEARD) else listener.onFinal(text)
            }
            override fun onPartialResults(partialResults: Bundle?) {
                partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let(listener::onPartial)
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        try {
            r.startListening(recognizerIntent())
            Log.i(TAG, "startListening sent")
        } catch (e: Exception) {
            Log.w(TAG, "startListening failed", e)
            dropRecognizer()
            listener.onError("Ses tanıma başlatılamadı: ${e.message ?: e.javaClass.simpleName}")
            return
        }
        // Some phones accept the request and then never answer: never leave the user waiting silently.
        launch {
            kotlinx.coroutines.delay(READY_TIMEOUT_MS)
            if (mine == session && !ready && !finished) {
                Log.w(TAG, "no onReadyForSpeech after ${READY_TIMEOUT_MS} ms")
                finished = true
                cancelling = true
                runCatching { r.cancel() }
                dropRecognizer()
                listener.onError(NOT_STARTING)
            }
        }
    }

    override fun stop() {
        launch { recognizer?.stopListening() }
    }

    override fun cancel() {
        launch {
            cancelling = true
            recognizer?.cancel()
        }
    }

    override suspend fun languagePack(): SpeechInput.LanguagePack = withContext(Dispatchers.Main) {
        if (Build.VERSION.SDK_INT < 33 || !isAvailable()) {
            SpeechInput.LanguagePack.UNKNOWN
        } else {
            // Some vendors never answer the support query: do not let that block the mic.
            withTimeoutOrNull(2_500) { checkSupport33() } ?: SpeechInput.LanguagePack.UNKNOWN
        }
    }

    /** Uses its own short-lived recognizer so the listening one is never disturbed. */
    @RequiresApi(33)
    private suspend fun checkSupport33(): SpeechInput.LanguagePack {
        val probe = runCatching { SpeechRecognizer.createOnDeviceSpeechRecognizer(context) }.getOrNull()
            ?: return SpeechInput.LanguagePack.UNKNOWN
        return try {
            suspendCancellableCoroutine { cont ->
                fun isTurkish(tag: String) = tag.lowercase(Locale.ROOT).let { it == "tr" || it.startsWith("tr-") || it.startsWith("tr_") }
                try {
                    probe.checkRecognitionSupport(recognizerIntent(), context.mainExecutor, object : RecognitionSupportCallback {
                        override fun onSupportResult(support: RecognitionSupport) {
                            val result = when {
                                support.installedOnDeviceLanguages.any(::isTurkish) -> SpeechInput.LanguagePack.READY
                                support.supportedOnDeviceLanguages.any(::isTurkish) -> SpeechInput.LanguagePack.DOWNLOADABLE
                                else -> SpeechInput.LanguagePack.UNSUPPORTED
                            }
                            if (cont.isActive) cont.resume(result)
                        }
                        override fun onError(error: Int) {
                            if (cont.isActive) cont.resume(SpeechInput.LanguagePack.UNKNOWN)
                        }
                    })
                } catch (e: Exception) {
                    if (cont.isActive) cont.resume(SpeechInput.LanguagePack.UNKNOWN)
                }
            }
        } finally {
            runCatching { probe.destroy() }
        }
    }

    override suspend fun downloadLanguagePack(): Boolean = withContext(Dispatchers.Main) {
        if (Build.VERSION.SDK_INT < 33) return@withContext false
        val r = runCatching { SpeechRecognizer.createOnDeviceSpeechRecognizer(context) }.getOrNull() ?: return@withContext false
        // The system service downloads its own language model; this app sends nothing.
        runCatching { r.triggerModelDownload(recognizerIntent()) }.isSuccess.also {
            kotlinx.coroutines.delay(1_000)
            runCatching { r.destroy() }
        }
    }

    private fun errorText(code: Int): String = when (code) {
        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> NOTHING_HEARD
        SpeechRecognizer.ERROR_AUDIO -> "Mikrofon açılamadı (başka bir uygulama kullanıyor olabilir)."
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Mikrofon izni gerekli. Telefon Ayarları → Uygulamalar → Rick → İzinler → Mikrofon."
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Ses tanıma meşgul, bir saniye sonra tekrar deneyin."
        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED -> "Telefonun cihaz içi ses tanıması Türkçe'yi desteklemiyor. $WHISPER_HINT"
        SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> PACK_MISSING
        SpeechRecognizer.ERROR_SERVER_DISCONNECTED -> "Telefonun ses tanıma servisi Türkçe dinlemeyi başlatamadı. $WHISPER_HINT"
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER ->
            "Telefonun ses tanıması internet istedi; Rick yalnızca cihaz içi tanıma kullanır. Türkçe ses paketini indirin (Ayarlar)."
        else -> "Ses tanıma hatası (kod $code). $WHISPER_HINT"
    }

    private companion object {
        const val TAG = "JarvisMic"
        const val READY_TIMEOUT_MS = 6_000L
        const val WHISPER_HINT = "Aşağıdaki düğmeyle Rick'in kendi Türkçe ses tanımasını indirin (yaklaşık 200 MB); her telefonda internetsiz çalışır."
        const val TURKISH_UNSUPPORTED = "Bu telefonun kendi ses tanıması Türkçe'yi internetsiz desteklemiyor. $WHISPER_HINT"
        const val NOT_STARTING = "Telefonun cihaz içi ses tanıma servisi cevap vermedi. $WHISPER_HINT"
        const val NOTHING_HEARD = "Bir şey duyamadım. Mikrofona dokunun ve konuşun; susunca kendisi durur."
        const val PACK_MISSING = "Telefonun kendi Türkçe ses paketi yüklü değil. $WHISPER_HINT"
    }
}

/**
 * Text-to-speech through the system engine, restricted to Turkish voices that do NOT require a
 * network connection. Piper via sherpa-onnx replaces it in v0.4.
 */
class AndroidSpeechOutput(context: Context) : SpeechOutput {
    private val appContext = context.applicationContext
    override val engineName: String get() = "Telefonun sesi (${voice?.name ?: "tr-TR"}, yalnızca cihaz içi)" + if (ready && voice == null) " — Türkçe ses bulunamadı" else ""
    @Volatile private var ready = false
    @Volatile private var voice: Voice? = null
    /** The voice name the user chose (applied once the engine is up). */
    @Volatile private var wanted: String? = null

    override val silentReason: String?
        get() = when {
            !initDone.isCompleted -> null
            !ready -> "Telefonun ses motoru açılamadı."
            voice == null -> "Telefonda internetsiz çalışan bir Türkçe ses yok."
            else -> null
        }
    private val pending = ConcurrentHashMap<String, CompletableDeferred<Unit>>()
    private val ids = AtomicLong()
    private val initDone = CompletableDeferred<Boolean>()
    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { status ->
        if (status == TextToSpeech.SUCCESS) {
            ready = true
            voice = offlineTurkishVoices().firstOrNull { it.name == wanted } ?: pickOfflineTurkishVoice()
            val v = voice
            if (v != null) tts.setVoice(v) else tts.setLanguage(TURKISH)
        }
        initDone.complete(status == TextToSpeech.SUCCESS)
    }

    init {
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) { utteranceId?.let { pending.remove(it)?.complete(Unit) } }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) { utteranceId?.let { pending.remove(it)?.complete(Unit) } }
            override fun onError(utteranceId: String?, errorCode: Int) { utteranceId?.let { pending.remove(it)?.complete(Unit) } }
            override fun onStop(utteranceId: String?, interrupted: Boolean) { utteranceId?.let { pending.remove(it)?.complete(Unit) } }
        })
    }

    private fun pickOfflineTurkishVoice(): Voice? = offlineTurkishVoices().firstOrNull()

    /** Turkish voices that work without a network, best first. */
    fun offlineTurkishVoices(): List<Voice> = if (!ready) emptyList() else runCatching {
        tts.voices.orEmpty()
            .filter { it.locale.language == "tr" && !it.isNetworkConnectionRequired }
            .filterNot { TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED in it.features.orEmpty() }
            .sortedWith(compareByDescending<Voice> { it.quality }.thenBy { it.name })
    }.getOrDefault(emptyList())

    override fun voices(): List<io.github.ahmetdurmus1218.jarvis.ui.VoiceChoice> = offlineTurkishVoices().mapIndexed { i, v ->
        io.github.ahmetdurmus1218.jarvis.ui.VoiceChoice(
            SYSTEM_PREFIX + v.name,
            "Telefonun sesi ${i + 1}",
            io.github.ahmetdurmus1218.jarvis.ui.VoiceGender.guess(v.name + " " + v.features.orEmpty().joinToString(" ")),
            "internetsiz · ${v.name}",
        )
    }

    override fun choose(id: String?) {
        val name = id?.takeIf { it.startsWith(SYSTEM_PREFIX) }?.removePrefix(SYSTEM_PREFIX)
        wanted = name
        if (!ready) return
        val v = offlineTurkishVoices().firstOrNull { it.name == name } ?: pickOfflineTurkishVoice()
        voice = v
        v?.let { runCatching { tts.setVoice(it) } }
    }

    /** The phone's text-to-speech settings, where offline Turkish voices are added. */
    override fun openVoiceSettings(): Boolean = listOf(
        Intent("com.android.settings.TTS_SETTINGS"),
        Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA),
    ).any { i ->
        runCatching { appContext.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true }.getOrDefault(false)
    }

    companion object {
        const val SYSTEM_PREFIX = "system:"
    }

    override suspend fun speak(text: String, rate: Float) {
        if (!initDone.await()) return
        // Refuse to use a network voice: if no offline Turkish voice exists, stay silent rather than leak text.
        if (voice == null) return
        tts.setSpeechRate(rate)
        val id = "u" + ids.incrementAndGet()
        val done = CompletableDeferred<Unit>()
        pending[id] = done
        val params = Bundle().apply { putString(TextToSpeech.Engine.KEY_FEATURE_EMBEDDED_SYNTHESIS, "true") }
        if (tts.speak(io.github.ahmetdurmus1218.jarvis.core.tts.SpokenTurkish.of(text), TextToSpeech.QUEUE_ADD, params, id) != TextToSpeech.SUCCESS) {
            pending.remove(id)
            return
        }
        suspendCancellableCoroutine { cont ->
            done.invokeOnCompletion { if (cont.isActive) cont.resume(Unit) }
            cont.invokeOnCancellation { tts.stop() }
        }
    }

    override fun stop() {
        tts.stop()
        pending.values.forEach { it.complete(Unit) }
        pending.clear()
    }

    /**
     * Speech into samples (D100): the phone's own offline voice writes a WAV in the app's cache, read
     * back. [english]: an offline English voice (dubbing into English); none → null, never a network voice.
     */
    override suspend fun record(text: String, rate: Float, english: Boolean, speaker: Int): io.github.ahmetdurmus1218.jarvis.ui.Recorded? {
        if (!initDone.await()) return null
        val v = if (english) runCatching {
            tts.voices.orEmpty().filter { it.locale.language == "en" && !it.isNetworkConnectionRequired }
                .filterNot { TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED in it.features.orEmpty() }
                .sortedWith(compareByDescending<Voice> { it.locale.country == "US" }.thenByDescending { it.quality })
                // Another person in a dub (D118) gets the next English voice, where the phone has more than one.
                .let { all -> all.getOrNull((speaker - 1).coerceAtLeast(0) % all.size.coerceAtLeast(1)) }
        }.getOrNull() else voice
        v ?: return null
        val file = java.io.File.createTempFile("rick-tts", ".wav", appContext.cacheDir)
        try {
            val id = "r" + ids.incrementAndGet()
            val done = CompletableDeferred<Unit>()
            pending[id] = done
            runCatching { tts.setVoice(v) }
            tts.setSpeechRate(rate)
            val params = Bundle().apply { putString(TextToSpeech.Engine.KEY_FEATURE_EMBEDDED_SYNTHESIS, "true") }
            val ok = tts.synthesizeToFile(text, params, file, id) == TextToSpeech.SUCCESS
            if (ok) withTimeoutOrNull(120_000) { done.await() } else pending.remove(id)
            if (english) voice?.let { runCatching { tts.setVoice(it) } }
            val (samples, sr) = withContext(Dispatchers.IO) { io.github.ahmetdurmus1218.jarvis.core.media.Wav16.read(file.readBytes()) } ?: return null
            return io.github.ahmetdurmus1218.jarvis.ui.Recorded(samples, sr, "Telefonun sesi · ${v.name}")
        } finally {
            file.delete()
        }
    }

    fun shutdown() = tts.shutdown()
}
