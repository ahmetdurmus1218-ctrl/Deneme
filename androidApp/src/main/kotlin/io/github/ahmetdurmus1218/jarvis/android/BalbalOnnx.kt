package io.github.ahmetdurmus1218.jarvis.android

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import io.github.ahmetdurmus1218.jarvis.core.models.LockedItem
import io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry
import io.github.ahmetdurmus1218.jarvis.core.stt.Balbal
import io.github.ahmetdurmus1218.jarvis.ui.ModelStorage
import java.io.File
import java.nio.FloatBuffer

/**
 * balbal-v2 (D123) on ONNX Runtime: Turkish speech to text on the phone. Used for Turkish when its three files
 * are installed; Whisper otherwise and for other languages.
 */
class BalbalOnnx(private val files: () -> Files?) {
    constructor(storage: ModelStorage, registry: ModelRegistry) : this({ installed(storage, registry) })

    data class Files(val graph: String, val weights: String, val vocab: String)

    private var session: OrtSession? = null
    private var loaded: Files? = null
    private var pieces: List<String> = emptyList()

    fun isInstalled(): Boolean = files() != null

    /** Loads the model ahead of the first sentence (about half a second). */
    @Synchronized
    fun warmUp() {
        runCatching { files()?.let(::open) }
    }

    /** The text, or null when balbal is not installed or failed (the caller then uses Whisper). */
    @Synchronized
    fun transcribe(samples: FloatArray): String? {
        val f = files() ?: return null
        return runCatching {
            val s = open(f)
            val env = OrtEnvironment.getEnvironment()
            Balbal.transcribe(samples, pieces) { wave ->
                OnnxTensor.createTensor(env, FloatBuffer.wrap(wave), longArrayOf(1, wave.size.toLong())).use { input ->
                    s.run(mapOf(s.inputNames.first() to input)).use { out ->
                        val t = out[0] as OnnxTensor
                        val shape = t.info.shape
                        val fb = t.floatBuffer
                        Balbal.Rows(FloatArray(fb.remaining()).also { fb.get(it) }, shape.last().toInt())
                    }
                }
            }
        }.onFailure { android.util.Log.w("RickBalbal", "transcribe failed, Whisper takes over", it) }.getOrNull()
    }

    private fun open(f: Files): OrtSession {
        session?.takeIf { loaded == f }?.let { return it }
        session?.close()
        session = null
        val weights = File(f.weights)
        require(weights.name == Balbal.STORED_WEIGHTS) { "balbal weights must be saved as ${Balbal.STORED_WEIGHTS}" }
        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(1, 4))
            // The graph is loaded from memory (its weights name changed), so ONNX Runtime is told where the weights are.
            addConfigEntry("session.model_external_initializers_file_folder_path", weights.parentFile.absolutePath)
        }
        val graph = Balbal.renamedGraph(File(f.graph).readBytes())
        pieces = Balbal.pieces(File(f.vocab).readText())
        return OrtEnvironment.getEnvironment().createSession(graph, opts).also { session = it; loaded = f }
    }

    @Synchronized
    fun close() {
        session?.close()
        session = null
        loaded = null
    }

    companion object {
        fun installed(storage: ModelStorage, registry: ModelRegistry): Files? {
            fun item(id: String): LockedItem? = registry.lock.items.firstOrNull { it.id == id }?.takeIf(storage::isInstalled)
            val g = item(Balbal.MODEL) ?: return null
            val w = item(Balbal.WEIGHTS) ?: return null
            val v = item(Balbal.VOCAB) ?: return null
            val files = Files(storage.pathOf(g), storage.pathOf(w), storage.pathOf(v))
            // The weights must sit next to each other under their locked names.
            return files.takeIf { File(it.weights).parentFile == File(it.graph).parentFile }
        }
    }
}
