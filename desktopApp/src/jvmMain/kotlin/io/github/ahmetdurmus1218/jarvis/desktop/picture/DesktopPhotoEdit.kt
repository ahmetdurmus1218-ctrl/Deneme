package io.github.ahmetdurmus1218.jarvis.desktop.picture

import io.github.ahmetdurmus1218.jarvis.core.media.PhotoEdit
import io.github.ahmetdurmus1218.jarvis.core.models.LockedItem
import io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry
import io.github.ahmetdurmus1218.jarvis.core.models.Platform
import io.github.ahmetdurmus1218.jarvis.ui.ModelStorage
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/**
 * Photo editing on the PC (D125): FLUX.2 klein 4B on stable-diffusion.cpp's sd-cli, the same program as the
 * Studio's pictures. The user's photo is scaled to the edit size into Rick's own work folder and given to the
 * model as its reference; the result is written as a new PNG. Nothing goes on the network.
 */
class DesktopPhotoEdit(
    private val storage: ModelStorage,
    private val binDir: File,
    private val registry: ModelRegistry = ModelRegistry.bundled,
) {
    private fun items(): List<LockedItem> = registry.forPlatform(Platform.DESKTOP).filter { it.group == GROUP }
    private fun item(id: String): LockedItem? = items().firstOrNull { it.id == id }?.takeIf { storage.isInstalled(it) }

    fun ready(): Boolean = items().let { all -> all.size == IDS.size && all.all(storage::isInstalled) }

    /** [src] changed as [instruction] says, written to [out] (PNG). False when the user stopped it. */
    fun edit(src: File, instruction: String, out: File, seed: Long = System.nanoTime() and 0x7fffffff): Boolean {
        val model = item(MODEL) ?: error("FLUX.2 klein kurulu değil")
        val vae = item(VAE) ?: error("FLUX.2 VAE kurulu değil")
        val words = item(TEXT) ?: error("Qwen3 metin kodlayıcısı kurulu değil")
        val cli = item(CLI) ?: error("sd-cli kurulu değil")
        val photo = ImageIO.read(src) ?: error("Bu fotoğraf okunamadı (JPG, PNG, BMP ya da GIF verin).")
        val (w, h) = PhotoEdit.size(photo.width, photo.height)
        val work = File(binDir, "sd-edit").apply { mkdirs() }
        val input = File(work, "input.png")
        try {
            ImageIO.write(scaled(photo, w, h), "png", input)
            val job = SdCli.EditJob(
                storage.pathOf(model), storage.pathOf(vae), storage.pathOf(words),
                input.absolutePath, instruction, w, h, seed,
            )
            val pixels = SdCli.edit(File(storage.pathOf(cli)), binDir, job) ?: return false
            val img = BufferedImage(pixels.width, pixels.height, BufferedImage.TYPE_INT_RGB)
            img.setRGB(0, 0, pixels.width, pixels.height, pixels.argb, 0, pixels.width)
            if (!ImageIO.write(img, "png", out)) error("PNG yazılamadı")
            return true
        } finally {
            input.delete()
        }
    }

    private fun scaled(src: BufferedImage, w: Int, h: Int): BufferedImage {
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
        g.drawImage(src, 0, 0, w, h, null)
        g.dispose()
        return img
    }

    companion object {
        const val GROUP = "picture-klein"
        const val MODEL = "picture-klein-4b-q4"
        const val VAE = "picture-klein-vae"
        const val TEXT = "picture-klein-qwen3-4b"
        const val CLI = "picture-klein-cli"
        val IDS = setOf(MODEL, VAE, TEXT, CLI)
    }
}
