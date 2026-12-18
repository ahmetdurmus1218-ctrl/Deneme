package io.github.ahmetdurmus1218.jarvis.desktop

import io.github.ahmetdurmus1218.jarvis.core.vision.CodeAsk
import io.github.ahmetdurmus1218.jarvis.ui.CodeReader
import java.awt.image.BufferedImage

/** QR codes and barcodes in a photo, read on the computer with ZXing (no network, no model). */
object DesktopCodes : CodeReader {
    override fun read(jpeg: ByteArray): List<CodeAsk.Code> {
        val img = javax.imageio.ImageIO.read(java.io.ByteArrayInputStream(jpeg)) ?: return emptyList()
        val scale = minOf(1.0, MAX_SIDE.toDouble() / maxOf(img.width, img.height))
        val w = maxOf(1, (img.width * scale).toInt())
        val h = maxOf(1, (img.height * scale).toInt())
        val pic = if (scale < 1.0) {
            BufferedImage(w, h, BufferedImage.TYPE_INT_RGB).also { out ->
                val g = out.createGraphics()
                g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR)
                g.drawImage(img, 0, 0, w, h, null)
                g.dispose()
            }
        } else img
        return decode(w, h, pic.getRGB(0, 0, w, h, null, 0, w))
    }

    /** Every code in the picture: several at once, then one with another binarizer, then light-on-dark. */
    internal fun decode(width: Int, height: Int, argb: IntArray): List<CodeAsk.Code> {
        val source = com.google.zxing.RGBLuminanceSource(width, height, argb)
        val hints = mapOf<com.google.zxing.DecodeHintType, Any>(
            com.google.zxing.DecodeHintType.TRY_HARDER to true,
            com.google.zxing.DecodeHintType.CHARACTER_SET to "UTF-8",
        )
        fun many(s: com.google.zxing.LuminanceSource): List<com.google.zxing.Result> = try {
            com.google.zxing.multi.GenericMultipleBarcodeReader(com.google.zxing.MultiFormatReader())
                .decodeMultiple(com.google.zxing.BinaryBitmap(com.google.zxing.common.HybridBinarizer(s)), hints).toList()
        } catch (_: com.google.zxing.ReaderException) {
            emptyList()
        }
        fun one(s: com.google.zxing.LuminanceSource): List<com.google.zxing.Result> = try {
            listOf(com.google.zxing.MultiFormatReader().decode(com.google.zxing.BinaryBitmap(com.google.zxing.common.GlobalHistogramBinarizer(s)), hints))
        } catch (_: com.google.zxing.ReaderException) {
            emptyList()
        }
        val found = many(source).ifEmpty { one(source) }.ifEmpty { many(source.invert()) }
        return found.map { CodeAsk.Code(it.text.orEmpty(), it.barcodeFormat.name) }
    }

    /** Large photos are read at most this wide or tall: codes stay readable and it stays quick. */
    internal const val MAX_SIDE = 2_000
}
