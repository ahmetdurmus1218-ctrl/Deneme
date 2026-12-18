package io.github.ahmetdurmus1218.jarvis.ui.studio

import io.github.ahmetdurmus1218.jarvis.core.models.LockedItem
import io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry
import io.github.ahmetdurmus1218.jarvis.core.studio.ImageTo3D
import io.github.ahmetdurmus1218.jarvis.core.studio.picture.ClipTokenizer
import io.github.ahmetdurmus1218.jarvis.core.studio.picture.Inpaint
import io.github.ahmetdurmus1218.jarvis.core.studio.picture.Net
import io.github.ahmetdurmus1218.jarvis.core.studio.picture.PicturePipeline
import io.github.ahmetdurmus1218.jarvis.ui.ModelStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Changing a painted part of a photo on the device:
 *  - erase: MI-GAN (~30 MB, optional plugin "Resimden silme"), a few seconds;
 *  - redraw: SD-Turbo (the picture plugin) plus its VAE encoder (optional plugin "Resme ekleme"), slow, a trial.
 * Each model is opened only while it runs and only one at a time (the lock), so the phone never holds two
 * big models together; the chat's language model is not touched.
 */
class PhotoFixer(
    private val storage: ModelStorage,
    private val registry: ModelRegistry,
    private val openNet: (path: String) -> Net,
    private val readText: (path: String) -> String,
) {
    private val lock = Mutex()

    private fun item(id: String): LockedItem? = registry.lock.items.firstOrNull { it.id == id }?.takeIf { storage.isInstalled(it) }

    fun eraseReady(): Boolean = item(MIGAN) != null
    fun redrawReady(): Boolean = (LockedPictureModel.IDS + ENCODER).all { item(it) != null }

    suspend fun erase(image: ImageTo3D.Pixels, hole: BooleanArray): ImageTo3D.Pixels = withContext(Dispatchers.Default) {
        lock.withLock {
            val path = storage.pathOf(item(MIGAN) ?: error("$MIGAN missing"))
            Inpaint { openNet(path) }.erase(image, hole)
        }
    }

    /** [prompt] in English (the picture model's language). The photo is redrawn at 512 on its short side. */
    suspend fun redraw(image: ImageTo3D.Pixels, hole: BooleanArray, prompt: String, seed: Long, onStage: (PicturePipeline.Stage) -> Unit = {}): ImageTo3D.Pixels =
        withContext(Dispatchers.Default) {
            lock.withLock {
                val ids = LockedPictureModel.IDS + ENCODER
                val paths = ids.associateWith { id -> storage.pathOf(item(id) ?: error("$id missing")) }
                val tok = ClipTokenizer(readText(paths.getValue(LockedPictureModel.VOCAB)), readText(paths.getValue(LockedPictureModel.MERGES)))
                val pipeline = PicturePipeline(tok) { part ->
                    openNet(
                        paths.getValue(
                            when (part) {
                                PicturePipeline.Part.TEXT -> LockedPictureModel.TEXT
                                PicturePipeline.Part.UNET -> LockedPictureModel.UNET
                                PicturePipeline.Part.VAE -> LockedPictureModel.VAE
                                PicturePipeline.Part.ENCODER -> ENCODER
                            },
                        ),
                    )
                }
                // SD-Turbo draws best near 512: the photo is scaled so its sides are multiples of 64 around that.
                val (w, h) = workSize(image.width, image.height)
                val small = Inpaint.resize(image, w, h)
                val smallHole = Inpaint.resizeMask(hole, image.width, image.height, w, h)
                val drawn = pipeline.redraw(small, smallHole, prompt, seed, onStage = onStage)
                // Back to the photo's size; only the painted part is taken from the drawing.
                val big = Inpaint.resize(drawn, image.width, image.height)
                val soft = Inpaint.soften(Inpaint.grow(hole, image.width, image.height, 4), image.width, image.height)
                ImageTo3D.Pixels(image.width, image.height, IntArray(image.argb.size) { i -> if (soft[i] > 0f) Inpaint.mix(image.argb[i], big.argb[i], soft[i]) else image.argb[i] })
            }
        }

    companion object {
        const val MIGAN = "photo-erase-migan"
        const val ERASE_GROUP = "photo-erase"
        const val ENCODER = "picture-sd-turbo-encoder"
        const val REDRAW_GROUP = "picture-sd-turbo-edit"

        /** Sides that are multiples of 64, the short side 512 (or the photo's own if smaller), the long side at most 768. */
        fun workSize(width: Int, height: Int): Pair<Int, Int> {
            val short = minOf(width, height)
            val scale = minOf(1.0, 512.0 / short)
            fun fit(v: Int, cap: Int) = ((v * scale / 64).toInt() * 64).coerceIn(64, cap)
            return if (width <= height) fit(width, 512) to fit(height, 768) else fit(width, 768) to fit(height, 512)
        }
    }
}
