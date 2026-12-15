package io.github.ahmetdurmus1218.jarvis.android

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

/**
 * Rick's extra ear on the phone (D118): sherpa-onnx's GTCRN denoiser and the CAM++ speaker model, from the
 * verified model folder. Loaded on first use, one call at a time; nothing leaves the phone.
 */
class AndroidVoiceEar(private val storage: ModelStorage, private val registry: ModelRegistry) : VoiceEar {
    private val lock = Mutex()
    private var denoiser: Pair<String, OfflineSpeechDenoiser>? = null
    private var speaker: Pair<String, SpeakerEmbeddingExtractor>? = null

    private fun path(id: String): String? =
        registry.lock.items.firstOrNull { it.id == id }?.takeIf { storage.isInstalled(it) }?.let { storage.pathOf(it) }

    override fun cleans(): Boolean = path(VoiceEar.DENOISER) != null
    override fun knowsVoices(): Boolean = path(VoiceEar.SPEAKER) != null
    override val speakerModel: String get() = VoiceEar.SPEAKER

    override suspend fun clean(samples: FloatArray): FloatArray? {
        val p = path(VoiceEar.DENOISER) ?: return null
        return lock.withLock {
            withContext(Dispatchers.Default) {
                runCatching {
                    val d = denoiser?.takeIf { it.first == p }?.second ?: run {
                        denoiser?.second?.release()
                        OfflineSpeechDenoiser(
                            config = OfflineSpeechDenoiserConfig(
                                model = OfflineSpeechDenoiserModelConfig(
                                    gtcrn = OfflineSpeechDenoiserGtcrnModelConfig(model = p),
                                    numThreads = 2,
                                    debug = false,
                                    provider = "cpu",
                                ),
                            ),
                        ).also { denoiser = p to it }
                    }
                    val out = d.run(samples, RATE)
                    if (out.sampleRate == RATE) out.samples else resample(out.samples, out.sampleRate)
                }.getOrNull()
            }
        }
    }

    override suspend fun print(samples: FloatArray): FloatArray? {
        val p = path(VoiceEar.SPEAKER) ?: return null
        if (samples.size < VoicePrint.MIN_SECONDS * RATE) return null
        return lock.withLock {
            withContext(Dispatchers.Default) {
                runCatching {
                    val s = speaker?.takeIf { it.first == p }?.second ?: run {
                        speaker?.second?.release()
                        SpeakerEmbeddingExtractor(config = SpeakerEmbeddingExtractorConfig(model = p, numThreads = 2, debug = false, provider = "cpu"))
                            .also { speaker = p to it }
                    }
                    val stream = s.createStream()
                    try {
                        stream.acceptWaveform(samples, RATE)
                        stream.inputFinished()
                        if (s.isReady(stream)) s.compute(stream) else null
                    } finally {
                        stream.release()
                    }
                }.getOrNull()
            }
        }
    }

    private fun resample(x: FloatArray, from: Int): FloatArray {
        val n = (x.size.toLong() * RATE / from).toInt()
        return FloatArray(n) { i ->
            val pos = i.toDouble() * from / RATE
            val a = pos.toInt().coerceAtMost(x.lastIndex)
            val b = (a + 1).coerceAtMost(x.lastIndex)
            val f = (pos - a).toFloat()
            x[a] * (1 - f) + x[b] * f
        }
    }

    private companion object {
        const val RATE = 16_000
    }
}
