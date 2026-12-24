package io.github.ahmetdurmus1218.jarvis.android

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import io.github.ahmetdurmus1218.jarvis.core.vision.PhotoText
import io.github.ahmetdurmus1218.jarvis.ui.TextReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.bytedeco.javacpp.BytePointer
import org.bytedeco.tesseract.TessBaseAPI
import java.io.File
import java.security.MessageDigest

/**
 * Reads the text in a photo with Tesseract (D119), on the phone. Android decodes the picture (turned upright by
 * its EXIF note) and only gray pixels go to Tesseract, so Leptonica's own decoders never see a file. The language
 * files are in the APK (assets/tessdata) and are copied to the app's own storage once, checked against their SHA-256.
 */
class AndroidTextReader(private val context: Context) : TextReader {
    private val lock = Mutex()

    override suspend fun read(jpeg: ByteArray): PhotoText.Reading? = withContext(Dispatchers.Default) {
        lock.withLock {
            val bitmap = decode(jpeg) ?: return@withLock null
            val data = prepared() ?: return@withLock null
            try {
                val w = bitmap.width
                val h = bitmap.height
                val argb = IntArray(w * h)
                bitmap.getPixels(argb, 0, w, 0, 0, w, h)
                readGray(data, gray(argb), w, h)
            } finally {
                bitmap.recycle()
            }
        }
    }

    /** Words of a picture of the screen and where they stand, in its own pixels (Rick's hands, D151). */
    suspend fun places(screen: Bitmap): List<PhotoText.Place> = withContext(Dispatchers.Default) {
        lock.withLock {
            val data = prepared() ?: return@withLock emptyList()
            val w = screen.width
            val h = screen.height
            val argb = IntArray(w * h)
            screen.getPixels(argb, 0, w, 0, 0, w, h)
            tesseract(data, gray(argb), w, h) { api -> api.GetTSVText(0)?.let { out -> try { PhotoText.places(out.getString(Charsets.UTF_8)) } finally { out.deallocate() } } }.orEmpty()
        }
    }

    /** Upright, between [MIN_SIDE] and [MAX_SIDE] on its long side; null when it is not a picture. */
    private fun decode(jpeg: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_SIDE) sample *= 2
        val raw = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val degrees = runCatching {
            when (ExifInterface(jpeg.inputStream()).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        }.getOrDefault(0f)
        val long = maxOf(raw.width, raw.height).toFloat()
        val scale = when {
            long > MAX_SIDE -> MAX_SIDE / long
            long < MIN_SIDE -> MIN_SIDE / long
            else -> 1f
        }
        if (degrees == 0f && scale == 1f) return raw
        val m = Matrix().apply { postScale(scale, scale); postRotate(degrees) }
        return Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true).also { if (it !== raw) raw.recycle() }
    }

    private fun prepared(): File? {
        val tessdata = File(context.filesDir, "ocr/tessdata").apply { mkdirs() }
        for ((name, sha) in PINS) {
            val target = File(tessdata, name)
            if (target.isFile && target.length() > 0 && sha256(target) == sha) continue
            val tmp = File(tessdata, "$name.part")
            runCatching { context.assets.open("tessdata/$name").use { input -> tmp.outputStream().use { input.copyTo(it) } } }
                .onFailure { tmp.delete(); return null }
            if (sha256(tmp) != sha) { tmp.delete(); return null }
            if (!tmp.renameTo(target)) { target.delete(); tmp.renameTo(target) }
        }
        return tessdata
    }

    private companion object {
        /** The same files and hashes as :fetchTessdata (tessdata_fast 4.1.0). */
        val PINS = mapOf(
            "tur.traineddata" to "7393381111e1152420fc4092cb44eef4237580d21b92bf30d7d221aad192c6b7",
            "eng.traineddata" to "7d4322bd2a7749724879683fc3912cb542f19906c83bcc1a52132556427170b2",
        )
        const val MAX_SIDE = 2_600
        const val MIN_SIDE = 900

        fun gray(argb: IntArray) = ByteArray(argb.size) { i ->
            val p = argb[i]
            ((((p shr 16) and 0xff) * 299 + ((p shr 8) and 0xff) * 587 + (p and 0xff) * 114) / 1000).toByte()
        }

        fun readGray(tessdata: File, px: ByteArray, w: Int, h: Int): PhotoText.Reading? = tesseract(tessdata, px, w, h) { api ->
            val out = api.GetUTF8Text() ?: return@tesseract null
            val text = try { out.getString(Charsets.UTF_8) } finally { out.deallocate() }
            PhotoText.Reading(PhotoText.clean(text), api.MeanTextConf())
        }

        fun <T> tesseract(tessdata: File, px: ByteArray, w: Int, h: Int, read: (TessBaseAPI) -> T?): T? {
            val api = TessBaseAPI()
            val buf = BytePointer(px.size.toLong())
            try {
                if (api.Init(tessdata.path, "tur+eng") != 0) return null
                buf.put(*px)
                api.SetImage(buf, w, h, 1, w)
                return read(api)
            } finally {
                api.End()
                api.close()
                buf.deallocate()
            }
        }

        fun sha256(f: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            f.inputStream().use { s -> val b = ByteArray(1 shl 16); while (true) { val n = s.read(b); if (n < 0) break; md.update(b, 0, n) } }
            return md.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
