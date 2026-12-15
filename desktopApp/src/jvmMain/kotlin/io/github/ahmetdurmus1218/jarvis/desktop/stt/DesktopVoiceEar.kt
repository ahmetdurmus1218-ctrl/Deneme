package io.github.ahmetdurmus1218.jarvis.desktop.stt

import com.k2fsa.sherpa.onnx.OfflineSpeechDenoiser
import com.k2fsa.sherpa.onnx.OfflineSpeechDenoiserConfig
import com.k2fsa.sherpa.onnx.OfflineSpeechDenoiserGtcrnModelConfig
import com.k2fsa.sherpa.onnx.OfflineSpeechDenoiserModelConfig
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractor
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractorConfig
import io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry
import io.github.ahmetdurmus1218.jarvis.core.stt.VoicePrint
import io.github.ahmetdurmus1218.jarvis.ui.ModelStorage
import io.github.ahmetdurmus1218.jarvis.ui.VoiceEar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The GTCRN denoiser and the CAM++ speaker model through sherpa-onnx, on this computer (D118). */
class JvmVoiceTools(private val denoiserPath: String?, private val speakerPath: String?) : AutoCloseable {
    private val threads = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)

    private val denoiser: OfflineSpeechDenoiser? by lazy {
        denoiserPath?.let {
            OfflineSpeechDenoiser(
                OfflineSpeechDenoiserConfig.builder().setModel(
                    OfflineSpeechDenoiserModelConfig.builder()
                        .setGtcrn(OfflineSpeechDenoiserGtcrnModelConfig.builder().setModel(it).build())
                        .setNumThreads(threads).setProvider("cpu").setDebug(false).build(),
                ).build(),
            )
        }
    }

    private val speaker: SpeakerEmbeddingExtractor? by lazy {
        speakerPath?.let {
            SpeakerEmbeddingExtractor(
                SpeakerEmbeddingExtractorConfig.builder().setModel(it).setNumThreads(threads).setProvider("cpu").setDebug(false).build(),
            )
        }
    }

    /** 16 kHz in, 16 kHz out (the denoiser's own rate is resampled back if it differs). */
    fun clean(samples: FloatArray): FloatArray? {
        val d = denoiser ?: return null
        val out = d.run(samples, RATE)
        return if (out.sampleRate == RATE) out.samples else resample(out.samples, out.sampleRate, RATE)
    }

    fun print(samples: FloatArray): FloatArray? {
        val s = speaker ?: return null
        if (samples.size < VoicePrint.MIN_SECONDS * RATE) return null
        val stream = s.createStream()
        try {
            stream.acceptWaveform(samples, RATE)
            stream.inputFinished()
            if (!s.isReady(stream)) return null
            return s.compute(stream)
        } finally {
            stream.release()
        }
    }

    override fun close() {
        if (denoiserPath != null) runCatching { denoiser?.release() }
        if (speakerPath != null) runCatching { speaker?.release() }
    }

    companion object {
        const val RATE = 16_000

        fun resample(x: FloatArray, from: Int, to: Int): FloatArray {
            if (from == to || x.isEmpty()) return x
            val n = (x.size.toLong() * to / from).toInt()
            return FloatArray(n) { i ->
                val p = i.toDouble() * from / to
                val a = p.toInt().coerceAtMost(x.lastIndex)
                val b = (a + 1).coerceAtMost(x.lastIndex)
                val f = (p - a).toFloat()
                x[a] * (1 - f) + x[b] * f
            }
        }
    }
}

/** [VoiceEar] on the PC: models from Rick's model folder, loaded on first use, one call at a time. */
class DesktopVoiceEar(private val storage: ModelStorage, private val registry: ModelRegistry) : VoiceEar {
    private val lock = Mutex()
    private var tools: JvmVoiceTools? = null
    private var loadedFor: Pair<String?, String?>? = null

    private fun path(id: String): String? =
        registry.lock.items.firstOrNull { it.id == id }?.takeIf { storage.isInstalled(it) }?.let { storage.pathOf(it) }

    override fun cleans(): Boolean = path(VoiceEar.DENOISER) != null
    override fun knowsVoices(): Boolean = path(VoiceEar.SPEAKER) != null
    override val speakerModel: String get() = VoiceEar.SPEAKER

    private suspend fun <T> use(block: (JvmVoiceTools) -> T?): T? = lock.withLock {
        withContext(Dispatchers.Default) {
            val want = path(VoiceEar.DENOISER) to path(VoiceEar.SPEAKER)
            if (want.first == null && want.second == null) return@withContext null
            val t = tools?.takeIf { loadedFor == want } ?: run {
                tools?.close()
                JvmVoiceTools(want.first, want.second).also { tools = it; loadedFor = want }
            }
            runCatching { block(t) }.getOrNull()
        }
    }

    override suspend fun clean(samples: FloatArray): FloatArray? = if (!cleans()) null else use { it.clean(samples) }
    override suspend fun print(samples: FloatArray): FloatArray? = if (!knowsVoices()) null else use { it.print(samples) }
}
