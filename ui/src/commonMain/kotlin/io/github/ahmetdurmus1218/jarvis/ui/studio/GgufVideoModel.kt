package io.github.ahmetdurmus1218.jarvis.ui.studio

import io.github.ahmetdurmus1218.jarvis.core.models.LockedItem
import io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry
import io.github.ahmetdurmus1218.jarvis.core.studio.ImageTo3D
import io.github.ahmetdurmus1218.jarvis.core.studio.picture.VideoClip
import io.github.ahmetdurmus1218.jarvis.core.studio.picture.VideoMaker
import io.github.ahmetdurmus1218.jarvis.core.studio.picture.VideoSpec
import io.github.ahmetdurmus1218.jarvis.core.studio.picture.VideoStage
import io.github.ahmetdurmus1218.jarvis.ui.ModelStorage
import io.github.ahmetdurmus1218.jarvis.ui.VideoModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The video model (D76): Self-Forcing (Wan 2.1 T2V 1.3B distilled to 4 steps) as an 8-bit GGUF, with
 * Wan's text encoder (umT5-XXL, 3-bit GGUF), run by stable-diffusion.cpp like the picture model.
 * Frames are decoded by Wan's own decoder when the device has room for it (the sharper, truer colours
 * the user picked), else by TAEHV (22 MB, ~15x faster, a little softer). The platform gives the engine
 * ([run]: the phone's JNI library, the PC's sd-cli) and a JPEG encoder; sizes and steps are shared.
 */
class GgufVideoModel(
    private val storage: ModelStorage,
    private val registry: ModelRegistry,
    /** False on small devices: TAEHV even when Wan's decoder is installed. */
    private val fullDecoder: Boolean,
    /** Decode in tiles: bounded memory for the full decoder at large sizes (the phone). */
    private val tiled: Boolean,
    /** Frame size; the model's own is 832x480. */
    private val width: Int,
    private val height: Int,
    override val maxSeconds: Int,
    private val engineAvailable: () -> Boolean,
    private val run: suspend (Job) -> List<ImageTo3D.Pixels>?,
    private val jpeg: (ImageTo3D.Pixels) -> ByteArray,
    private val log: (String, Throwable) -> Unit = { _, _ -> },
    /** The engine while it works (D82): "Durdur" stops it at its next step. */
    private val watch: EngineWatch? = null,
) : VideoModel {
    /** One clip, everything the engine needs. */
    data class Job(
        val modelPath: String,
        val textEncoderPath: String,
        val decoderPath: String,
        /** True: [decoderPath] is TAEHV (sd.cpp "taesd_path"); false: Wan's full VAE ("vae_path"). */
        val tinyDecoder: Boolean,
        /** Decode the full VAE in tiles. */
        val tiled: Boolean,
        val prompt: String,
        val negative: String,
        val seed: Long,
        val width: Int,
        val height: Int,
        val frames: Int,
        val fps: Int = VideoSpec.FPS,
        val steps: Int = VideoSpec.STEPS,
        val shift: Float = VideoSpec.SHIFT,
        val method: String = VideoSpec.METHOD,
        val cfg: Float = VideoSpec.CFG,
    )

    override val group = GROUP

    private val lock = Mutex()

    private fun item(id: String): LockedItem? = registry.lock.items.firstOrNull { it.id == id }?.takeIf { storage.isInstalled(it) }

    /** Wan's decoder when allowed and installed, else TAEHV; null when neither is there. */
    private fun decoder(): LockedItem? = (if (fullDecoder) item(VAE) else null) ?: item(TAEHV)

    override fun ready(): Boolean =
        item(MODEL) != null && item(TEXT) != null && decoder() != null && runCatching(engineAvailable).getOrDefault(false)

    override val maker = VideoMaker { request, onStage ->
        withContext(Dispatchers.Default) {
            lock.withLock {
                runCatching {
                    onStage(VideoStage.READING)
                    val decoder = decoder() ?: error("no decoder")
                    val job = Job(
                        modelPath = storage.pathOf(item(MODEL) ?: error("$MODEL missing")),
                        textEncoderPath = storage.pathOf(item(TEXT) ?: error("$TEXT missing")),
                        decoderPath = storage.pathOf(decoder),
                        tinyDecoder = decoder.id == TAEHV,
                        tiled = tiled && decoder.id == VAE,
                        prompt = VideoSpec.prompt(request.prompt),
                        negative = VideoSpec.NEGATIVE,
                        seed = request.seed,
                        width = width,
                        height = height,
                        frames = VideoSpec.frames(request.seconds.coerceIn(1, maxSeconds)),
                    )
                    onStage(VideoStage.DRAWING)
                    val frames = watched(watch, {}, jpeg) { run(job) }?.takeIf { it.isNotEmpty() } ?: error("engine returned no frames")
                    onStage(VideoStage.FINISHING)
                    VideoClip(frames.map(jpeg), job.fps, frames[0].width, frames[0].height)
                }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; log("video failed", it) }.getOrNull()
            }
        }
    }

    companion object {
        const val GROUP = "video-wan"
        /** The PC's sd-cli (DesktopPictures.SdCli.LOCK_ID), downloaded with the video model when missing. */
        const val ENGINE_ID = "bin-sd-cpp-vulkan"
        const val MODEL = "video-self-forcing-q8"
        const val TEXT = "video-umt5-q3ks"
        const val TAEHV = "video-taew21"
        const val VAE = "video-wan21-vae"
    }
}
