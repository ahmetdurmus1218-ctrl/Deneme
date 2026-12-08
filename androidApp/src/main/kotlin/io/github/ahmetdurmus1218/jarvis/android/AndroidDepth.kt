package io.github.ahmetdurmus1218.jarvis.android

import android.util.Log
import com.google.ai.edge.litert.Accelerator
import com.google.ai.edge.litert.CompiledModel
import io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry
import io.github.ahmetdurmus1218.jarvis.core.studio.DepthInput
import io.github.ahmetdurmus1218.jarvis.core.studio.ImageTo3D
import io.github.ahmetdurmus1218.jarvis.ui.DepthEstimator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The Studio's depth model on the phone (D65): Depth Anything 3 Small on LiteRT, on the GPU when the
 * phone has a usable one, else on the CPU. The model file comes from the lock (hash-checked, the
 * app's own storage); the photo never leaves the phone. Loaded on first use, kept while the app runs.
 */
class AndroidDepth(
    private val storage: AndroidModelStorage,
    private val registry: ModelRegistry,
) : DepthEstimator {
    override val group = GROUP

    private val lock = Mutex()
    private var model: CompiledModel? = null
    private var loadedFrom: String? = null

    private fun modelPath(): String? =
        registry.lock.items.firstOrNull { it.id == MODEL }?.takeIf { storage.isInstalled(it) }?.let(storage::pathOf)

    override fun ready(): Boolean = modelPath() != null

    override suspend fun estimate(jpeg: ByteArray): ImageTo3D.DepthMap? = withContext(Dispatchers.Default) {
        val path = modelPath() ?: return@withContext null
        // The photo at the model's own size (its longer side fills the input), letterboxed, never stretched.
        val pixels = AndroidStudioSurface.decode(jpeg, DepthInput.HEIGHT) ?: return@withContext null
        val box = DepthInput.fit(pixels.width, pixels.height)
        val input = DepthInput.chw(pixels, box)
        lock.withLock {
            runCatching {
                val m = load(path)
                val inputs = m.createInputBuffers(0)
                val outputs = m.createOutputBuffers(0)
                try {
                    inputs[0].writeFloat(input)
                    m.run(inputs, outputs, 0)
                    DepthInput.toDepthMap(outputs[0].readFloat(), box, largerIsFarther = true)
                } finally {
                    inputs.forEach { it.close() }
                    outputs.forEach { it.close() }
                }
            }.onFailure { Log.w(TAG, "depth failed", it); close() }.getOrNull()
        }
    }

    private fun load(path: String): CompiledModel {
        model?.takeIf { loadedFrom == path }?.let { return it }
        close()
        // The GPU first (about a second on a recent phone); LiteRT falls back to the CPU by itself,
        // and a GPU that refuses the model outright gets a plain CPU try.
        val m = runCatching { CompiledModel.create(path, CompiledModel.Options(Accelerator.GPU, Accelerator.CPU)) }
            .onFailure { Log.w(TAG, "GPU load failed, using the CPU", it) }
            .getOrElse { CompiledModel.create(path, CompiledModel.Options(Accelerator.CPU)) }
        model = m
        loadedFrom = path
        return m
    }

    private fun close() {
        runCatching { model?.close() }
        model = null
        loadedFrom = null
    }

    companion object {
        private const val TAG = "RickDepth"
        const val GROUP = "vision-depth"
        const val MODEL = "vision-depth-da3-small"
    }
}
