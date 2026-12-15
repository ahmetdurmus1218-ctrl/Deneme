package io.github.ahmetdurmus1218.jarvis.desktop

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import io.github.ahmetdurmus1218.jarvis.core.knowledge.EmbeddingGemma
import io.github.ahmetdurmus1218.jarvis.core.knowledge.GemmaTokenizer
import io.github.ahmetdurmus1218.jarvis.core.knowledge.MeaningVectors
import io.github.ahmetdurmus1218.jarvis.core.knowledge.TextEmbedder
import io.github.ahmetdurmus1218.jarvis.core.models.LockedItem
import io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry
import io.github.ahmetdurmus1218.jarvis.core.models.OnnxWeights
import io.github.ahmetdurmus1218.jarvis.ui.ModelStorage
import java.io.File
import java.nio.FloatBuffer
import java.nio.LongBuffer
import java.util.Timer
import kotlin.concurrent.schedule

/**
 * EmbeddingGemma 2 (D124) on ONNX Runtime: meaning vectors for document search, on this computer. The model is
 * loaded on first use and let go after two idle minutes, so it costs no memory while nobody searches.
 */
class GemmaEmbedder(private val files: () -> Files?) : TextEmbedder {
    constructor(storage: ModelStorage, registry: ModelRegistry) : this({ installed(storage, registry) })

    data class Files(val graph: String, val weights: String, val tokenizer: String)

    private var session: OrtSession? = null
    private var tokenizer: GemmaTokenizer? = null
    private var loaded: Files? = null
    private var lastUse = 0L
    private val timer by lazy { Timer("embedder-idle", true).also { it.schedule(IDLE_MS, IDLE_MS / 4) { releaseIfIdle() } } }

    override val model: String? get() = if (files() != null) EmbeddingGemma.VECTORS else null

    @Synchronized
    override fun embed(text: String, query: Boolean): FloatArray? {
        val f = files() ?: return null
        return runCatching {
            val s = open(f)
            val ids = tokenizer!!.encode(text, EmbeddingGemma.MAX_TOKENS).map { it.toLong() }.toLongArray()
            val env = OrtEnvironment.getEnvironment()
            val feeds = LinkedHashMap<String, OnnxTensor>()
            try {
                for (name in s.inputNames) {
                    feeds[name] = when (name) {
                        "input_ids" -> OnnxTensor.createTensor(env, LongBuffer.wrap(ids), longArrayOf(1, ids.size.toLong()))
                        "attention_mask" -> OnnxTensor.createTensor(env, LongBuffer.wrap(LongArray(ids.size) { 1 }), longArrayOf(1, ids.size.toLong()))
                        // Picture, video and sound inputs of the graph: empty for text.
                        else -> OnnxTensor.createTensor(env, FloatBuffer.allocate(0), longArrayOf(0, 512))
                    }
                }
                s.run(feeds, setOf("sentence_embedding")).use { r ->
                    val t = r.get("sentence_embedding").get() as OnnxTensor
                    val fb = t.floatBuffer
                    MeaningVectors.shorten(FloatArray(fb.remaining()).also { fb.get(it) })
                }
            } finally {
                feeds.values.forEach { it.close() }
                lastUse = System.currentTimeMillis()
            }
        }.getOrNull()
    }

    private fun open(f: Files): OrtSession {
        session?.takeIf { loaded == f }?.let { return it }
        release()
        val weights = File(f.weights)
        require(weights.name == EmbeddingGemma.STORED_WEIGHTS) { "weights must be saved as ${EmbeddingGemma.STORED_WEIGHTS}" }
        val opts = OrtSession.SessionOptions().apply {
            // Background work: leave most cores to the conversation.
            setIntraOpNumThreads(2)
            addConfigEntry("session.model_external_initializers_file_folder_path", weights.parentFile.absolutePath)
        }
        val graph = OnnxWeights.renamed(File(f.graph).readBytes(), EmbeddingGemma.ORIGINAL_WEIGHTS, EmbeddingGemma.STORED_WEIGHTS)
        tokenizer = GemmaTokenizer.fromJson(File(f.tokenizer).readBytes())
        val s = OrtEnvironment.getEnvironment().createSession(graph, opts)
        session = s
        loaded = f
        timer // starts the idle check
        return s
    }

    @Synchronized
    private fun releaseIfIdle() {
        if (session != null && System.currentTimeMillis() - lastUse >= IDLE_MS) release()
    }

    private fun release() {
        session?.close()
        session = null
        tokenizer = null
        loaded = null
    }

    companion object {
        private const val IDLE_MS = 120_000L

        fun installed(storage: ModelStorage, registry: ModelRegistry): Files? {
            fun item(id: String): LockedItem? = registry.lock.items.firstOrNull { it.id == id }?.takeIf(storage::isInstalled)
            val g = item(EmbeddingGemma.MODEL) ?: return null
            val w = item(EmbeddingGemma.WEIGHTS) ?: return null
            val t = item(EmbeddingGemma.TOKENIZER) ?: return null
            val files = Files(storage.pathOf(g), storage.pathOf(w), storage.pathOf(t))
            return files.takeIf { File(it.weights).parentFile == File(it.graph).parentFile }
        }
    }
}
