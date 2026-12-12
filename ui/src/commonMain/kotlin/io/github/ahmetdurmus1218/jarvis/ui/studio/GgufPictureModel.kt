package io.github.ahmetdurmus1218.jarvis.ui.studio

import io.github.ahmetdurmus1218.jarvis.core.models.LockedItem
import io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry
import io.github.ahmetdurmus1218.jarvis.core.studio.ImageTo3D
import io.github.ahmetdurmus1218.jarvis.core.studio.picture.PictureMaker
import io.github.ahmetdurmus1218.jarvis.core.studio.picture.PicturePipeline
import io.github.ahmetdurmus1218.jarvis.core.studio.picture.PictureProgress
import io.github.ahmetdurmus1218.jarvis.ui.ModelStorage
import io.github.ahmetdurmus1218.jarvis.ui.PictureModel
import io.github.ahmetdurmus1218.jarvis.ui.PictureOffer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The compressed picture model (D71): SD-Turbo as one 8-bit GGUF file, run by stable-diffusion.cpp
 * (ggml, the same family as llama.cpp). The weights stay 8-bit while drawing and are read straight from
 * the file (mmap), so the phone keeps ~0.65 GB of its own memory busy instead of the ~5 GB the ONNX model
 * (D69) needed. With [tinyDecoder] the last step uses TAESD (10 MB): ~10x faster on a CPU, nearly the same
 * picture. The platform gives the engine ([draw]: the phone's JNI library, the PC's sd-cli with Vulkan)
 * and a JPEG encoder; everything else is shared.
 */
class GgufPictureModel(
    private val storage: ModelStorage,
    private val registry: ModelRegistry,
    /** True on the phone: decode with TAESD (a lock item of its own) instead of the full VAE. */
    private val tinyDecoder: Boolean,
    /** False when the platform has no engine (for example the emulator's x86_64 build). */
    private val engineAvailable: () -> Boolean,
    private val draw: suspend (request: Request) -> ImageTo3D.Pixels?,
    private val jpeg: (ImageTo3D.Pixels) -> ByteArray,
    private val log: (String, Throwable) -> Unit = { _, _ -> },
    /** The engine seen while it draws (D82): steps, a first look, "Durdur". */
    private val watch: EngineWatch? = null,
) : PictureModel {
    /** One picture: SD-Turbo draws in one step without guidance (cfg 1). */
    data class Request(
        val modelPath: String,
        val prompt: String,
        val seed: Long,
        val tinyDecoderPath: String? = null,
        val steps: Int = 1,
        val width: Int = 512,
        val height: Int = 512,
    )

    override val group = GROUP

    override val offer = PictureOffer(
        text = "Ne derseniz gerçek bir resim olarak çizmem için resim modeli gerekiyor (SD-Turbo). Hızlıdır: PC'de birkaç saniye, telefonda yarım dakika kadar. Cihazda çalışır, istekleriniz dışarı çıkmaz.",
        button = "Hızlı resim modelini indir",
        reason = "Stüdyo: sözden resim için hızlı resim modeli (SD-Turbo). İstekleriniz ve resimler cihazdan çıkmaz.",
        alsoIds = listOf(GgufVideoModel.ENGINE_ID),
    )

    private val lock = Mutex()

    private fun item(id: String): LockedItem? = registry.lock.items.firstOrNull { it.id == id }?.takeIf { storage.isInstalled(it) }

    override fun ready(): Boolean =
        item(ID) != null && (!tinyDecoder || item(TAESD) != null) && runCatching(engineAvailable).getOrDefault(false)

    override val maker = PictureMaker { prompt, seed, onStage ->
        withContext(Dispatchers.Default) {
            lock.withLock {
                runCatching {
                    val path = storage.pathOf(item(ID) ?: error("$ID missing"))
                    val tiny = if (tinyDecoder) storage.pathOf(item(TAESD) ?: error("$TAESD missing")) else null
                    onStage(PictureProgress(PicturePipeline.Stage.READING))
                    onStage(PictureProgress(PicturePipeline.Stage.DRAWING))
                    val pixels = watched(watch, onStage, jpeg) { draw(Request(path, prompt, seed, tiny)) } ?: error("engine returned no picture")
                    onStage(PictureProgress(PicturePipeline.Stage.FINISHING))
                    jpeg(pixels)
                }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; log("gguf picture failed", it) }.getOrNull()
            }
        }
    }

    companion object {
        const val GROUP = "picture-sd-gguf"
        const val ID = "picture-sd-turbo-gguf"
        const val TAESD = "picture-taesd"

        /** Packed RGB (row by row, 3 bytes a pixel) → ARGB pixels. */
        fun pixelsFromRgb(rgb: ByteArray, width: Int, height: Int, channels: Int = 3): ImageTo3D.Pixels {
            require(rgb.size >= width * height * channels) { "short image: ${rgb.size} < ${width * height * channels}" }
            val argb = IntArray(width * height) { i ->
                val o = i * channels
                val r = rgb[o].toInt() and 0xFF
                val g = rgb[o + 1].toInt() and 0xFF
                val b = rgb[o + 2].toInt() and 0xFF
                (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
            return ImageTo3D.Pixels(width, height, argb)
        }
    }
}

/**
 * The picture model the Studio uses: the first of [models] that is ready (best first: Z-Image-Turbo,
 * SD-Turbo GGUF, then the ONNX model for those who already downloaded it). Each can be offered for download.
 */
class PreferredPictureModel(private val models: List<PictureModel>) : PictureModel {
    constructor(primary: PictureModel, fallback: PictureModel?) : this(listOfNotNull(primary, fallback))

    init { require(models.isNotEmpty()) }

    override val group: String get() = models.first().group
    override val choices: List<PictureModel> get() = models.flatMap { it.choices }
    override fun ready(): Boolean = models.any { it.ready() }
    override val quickChoice: Boolean
        get() = models.filter { it.ready() }.let { r -> r.any { it.slow } && r.any { !it.slow } }
    override var quick: Boolean = false

    /** The model that draws now: the best ready one, or with [quick] the best ready one that is not slow. */
    fun current(): PictureModel? {
        val ready = models.filter { it.ready() }
        return (if (quick) ready.firstOrNull { !it.slow } else null) ?: ready.firstOrNull()
    }

    override val maker = PictureMaker { prompt, seed, onStage ->
        current()?.maker?.make(prompt, seed, onStage)
    }
}
