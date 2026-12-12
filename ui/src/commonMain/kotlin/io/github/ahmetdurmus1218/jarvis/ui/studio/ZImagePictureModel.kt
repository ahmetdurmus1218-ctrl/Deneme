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
 * The best picture model (D80): Z-Image-Turbo (6B, 4-bit GGUF by stable-diffusion.cpp's author), with
 * Qwen3 4B (4-bit GGUF) reading the words and the FLUX decoder making the pixels. Eight steps instead of
 * SD-Turbo's one: minutes on a phone's CPU, seconds on the PC's graphics card, and a far truer picture
 * (hands, faces, light). Run by the same stable-diffusion.cpp as the other models; the platform gives the
 * engine ([draw]) and the JPEG encoder.
 */
class ZImagePictureModel(
    private val storage: ModelStorage,
    private val registry: ModelRegistry,
    /** Picture size: 512 on a phone (time), 1024 on the PC (the model's own). */
    private val size: Int,
    private val engineAvailable: () -> Boolean,
    private val draw: suspend (Job) -> ImageTo3D.Pixels?,
    private val jpeg: (ImageTo3D.Pixels) -> ByteArray,
    private val log: (String, Throwable) -> Unit = { _, _ -> },
    /** The engine seen while it draws (D82): steps, time left, a first look, "Durdur". */
    private val watch: EngineWatch? = null,
    /** True where a picture takes minutes (a phone's CPU): the Studio then also offers the quick model. */
    override val slow: Boolean = false,
) : PictureModel {
    /** One picture, everything the engine needs. */
    data class Job(
        val modelPath: String,
        val textEncoderPath: String,
        val vaePath: String,
        val prompt: String,
        val seed: Long,
        val width: Int,
        val height: Int,
        val steps: Int = STEPS,
        val method: String = METHOD,
        val cfg: Float = 1f,
    )

    override val group = GROUP

    override val offer = PictureOffer(
        text = "En gerçekçi resimler için: Z-Image-Turbo. Yüzler, eller ve ışık çok daha doğal. " +
            "Cihazda çalışır, istekleriniz dışarı çıkmaz. Telefonda bir resim birkaç dakika, PC'de ekran kartıyla yarım dakika kadar sürer.",
        button = "En iyi resim modelini indir",
        reason = "Stüdyo: sözden resim için en iyi resim modeli (Z-Image-Turbo). İstekleriniz ve resimler cihazdan çıkmaz.",
        alsoIds = listOf(GgufVideoModel.ENGINE_ID),
    )

    private val lock = Mutex()

    private fun item(id: String): LockedItem? = registry.lock.items.firstOrNull { it.id == id }?.takeIf { storage.isInstalled(it) }

    override fun ready(): Boolean =
        item(MODEL) != null && item(TEXT) != null && item(VAE) != null && runCatching(engineAvailable).getOrDefault(false)

    override val maker = PictureMaker { prompt, seed, onStage ->
        withContext(Dispatchers.Default) {
            lock.withLock {
                runCatching {
                    onStage(PictureProgress(PicturePipeline.Stage.READING))
                    val job = Job(
                        modelPath = storage.pathOf(item(MODEL) ?: error("$MODEL missing")),
                        textEncoderPath = storage.pathOf(item(TEXT) ?: error("$TEXT missing")),
                        vaePath = storage.pathOf(item(VAE) ?: error("$VAE missing")),
                        prompt = prompt,
                        seed = seed,
                        width = size,
                        height = size,
                    )
                    onStage(PictureProgress(PicturePipeline.Stage.LOADING))
                    val pixels = watched(watch, onStage, jpeg) { draw(job) } ?: error("engine returned no picture")
                    onStage(PictureProgress(PicturePipeline.Stage.FINISHING))
                    jpeg(pixels)
                }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; log("z-image picture failed", it) }.getOrNull()
            }
        }
    }

    companion object {
        const val GROUP = "picture-zimage"
        const val MODEL = "picture-zimage-turbo-q4k"
        const val TEXT = "picture-zimage-qwen3-4b"
        const val VAE = "picture-flux-vae"
        /** The turbo model's own schedule: 8 steps of plain Euler without guidance. */
        const val STEPS = 8
        const val METHOD = "euler"
    }
}
