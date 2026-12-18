package io.github.ahmetdurmus1218.jarvis.android

import android.graphics.BitmapFactory
import io.github.ahmetdurmus1218.jarvis.core.vision.CodeAsk
import io.github.ahmetdurmus1218.jarvis.ui.CodeReader

/** QR codes and barcodes in a photo, read on the phone with ZXing (no network, no model). */
object AndroidCodes : CodeReader {
    override fun read(jpeg: ByteArray): List<CodeAsk.Code> {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return emptyList()
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > MAX_SIDE) sample *= 2
        val bmp = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return emptyList()
        val w = bmp.width
        val h = bmp.height
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        bmp.recycle()
        return decode(w, h, px)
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
