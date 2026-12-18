package io.github.ahmetdurmus1218.jarvis.ui.studio

import io.github.ahmetdurmus1218.jarvis.core.models.LockedItem
import io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry
import io.github.ahmetdurmus1218.jarvis.core.studio.ImageTo3D
import io.github.ahmetdurmus1218.jarvis.core.studio.picture.ClipTokenizer
import io.github.ahmetdurmus1218.jarvis.core.studio.picture.Net
import io.github.ahmetdurmus1218.jarvis.core.studio.picture.PictureMaker
import io.github.ahmetdurmus1218.jarvis.core.studio.picture.PicturePipeline
import io.github.ahmetdurmus1218.jarvis.ui.ModelStorage
import io.github.ahmetdurmus1218.jarvis.ui.PictureModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The picture model (D69) from the lock: SD-Turbo's text encoder, UNet and VAE decoder plus the CLIP
 * vocabulary, each file hash-checked in the app's own storage. The platform gives the runtime
 * ([openNet], ONNX Runtime), a file reader and a JPEG encoder; everything else is shared.
 */
class LockedPictureModel(
    private val storage: ModelStorage,
    private val registry: ModelRegistry,
    private val openNet: (path: String) -> Net,
    private val readText: (path: String) -> String,
    private val jpeg: (ImageTo3D.Pixels) -> ByteArray,
    /** Logs a failure (the platform's log); the user sees a plain sentence. */
    private val log: (String, Throwable) -> Unit = { _, _ -> },
) : PictureModel {
    override val group = GROUP

    private val lock = Mutex()
    private var tokenizer: ClipTokenizer? = null

    private fun item(id: String): LockedItem? = registry.lock.items.firstOrNull { it.id == id }?.takeIf { storage.isInstalled(it) }

    override fun ready(): Boolean = IDS.all { item(it) != null }

    override val maker = PictureMaker { prompt, seed, onStage ->
        withContext(Dispatchers.Default) {
            lock.withLock {
                runCatching {
                    val paths = IDS.associateWith { id -> storage.pathOf(item(id) ?: error("$id missing")) }
                    val tok = tokenizer ?: ClipTokenizer(readText(paths.getValue(VOCAB)), readText(paths.getValue(MERGES))).also { tokenizer = it }
                    val pipeline = PicturePipeline(tok) { part ->
                        openNet(
                            paths.getValue(
                                when (part) {
                                    PicturePipeline.Part.TEXT -> TEXT
                                    PicturePipeline.Part.UNET -> UNET
                                    PicturePipeline.Part.VAE -> VAE
                                    PicturePipeline.Part.ENCODER -> error("the encoder is not used to make a picture")
                                },
                            ),
                        )
                    }
                    jpeg(pipeline.make(prompt, seed, onStage = { onStage(io.github.ahmetdurmus1218.jarvis.core.studio.picture.PictureProgress(it)) }))
                }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; log("picture failed", it) }.getOrNull()
            }
        }
    }

    companion object {
        const val GROUP = "picture-sd-turbo"
        const val TEXT = "picture-sd-turbo-text"
        const val UNET = "picture-sd-turbo-unet"
        const val VAE = "picture-sd-turbo-vae"
        const val VOCAB = "picture-sd-turbo-vocab"
        const val MERGES = "picture-sd-turbo-merges"
        val IDS = listOf(TEXT, UNET, VAE, VOCAB, MERGES)
    }
}
