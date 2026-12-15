package io.github.ahmetdurmus1218.jarvis.desktop.stt

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry
import io.github.ahmetdurmus1218.jarvis.core.stt.TurnEnd
import java.nio.FloatBuffer

/**
 * Smart Turn v3.2 (D121) on ONNX Runtime: the chance that the speaker has finished. Used only when its model is
 * installed; any failure answers null and the pause decides as before.
 */
class SmartTurn(private val storage: io.github.ahmetdurmus1218.jarvis.ui.ModelStorage, private val registry: ModelRegistry) {
    private var session: OrtSession? = null
    private var loadedPath: String? = null

    @Synchronized
    fun chance(samples: FloatArray, size: Int): Float? = runCatching {
        val item = registry.lock.items.firstOrNull { it.id == MODEL } ?: return null
        if (!storage.isInstalled(item)) return null
        val path = storage.pathOf(item)
        val s = session?.takeIf { loadedPath == path } ?: run {
            session?.close()
            val opts = OrtSession.SessionOptions().apply {
                setIntraOpNumThreads(1)
                setInterOpNumThreads(1)
            }
            OrtEnvironment.getEnvironment().createSession(path, opts).also { session = it; loadedPath = path }
        }
        val features = TurnEnd.input(samples, size)
        OnnxTensor.createTensor(OrtEnvironment.getEnvironment(), FloatBuffer.wrap(features), longArrayOf(1, 80, features.size / 80L)).use { t ->
            s.run(mapOf(s.inputNames.first() to t)).use { r ->
                @Suppress("UNCHECKED_CAST")
                (r[0].value as Array<FloatArray>)[0][0]
            }
        }
    }.getOrNull()

    companion object {
        const val MODEL = "voice-turn"
    }
}
