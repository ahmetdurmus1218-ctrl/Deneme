package io.github.ahmetdurmus1218.jarvis.android

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import io.github.ahmetdurmus1218.jarvis.core.vision.PhotoText
import io.github.ahmetdurmus1218.jarvis.core.vision.SignReader
import io.github.ahmetdurmus1218.jarvis.core.vision.TessData
import io.github.ahmetdurmus1218.jarvis.ui.TextReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.bytedeco.javacpp.BytePointer
import org.bytedeco.tesseract.TessBaseAPI
import java.io.ByteArrayOutputStream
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

    override suspend fun readSign(jpeg: ByteArray): TextReader.Sign? = withContext(Dispatchers.Default) {
        lock.withLock {
            val bitmap = decode(jpeg) ?: return@withLock null
            try {
                val w = bitmap.width
                val h = bitmap.height
                val argb = IntArray(w * h)
                bitmap.getPixels(argb, 0, w, 0, 0, w, h)
                val px = gray(argb)
                val job = currentCoroutineContext()[Job]
                val reading = SignReader.read(w, h) { langs ->
                    job?.ensureActive()
                    prepared(langs)?.let { data -> tesseract(data, px, w, h, langs, SCATTERED) { api -> api.GetTSVText(0)?.let { out -> try { out.getString(Charsets.UTF_8) } finally { out.deallocate() } } } }
                }
                TextReader.Sign(reading, upright(bitmap))
            } finally {
                bitmap.recycle()
            }
        }
    }

    /** The picture as it was read, small enough to stay in the chat. */
    private fun upright(b: Bitmap): ByteArray {
        val scale = minOf(1f, SHOWN_SIDE / maxOf(b.width, b.height).toFloat())
        val small = if (scale < 1f) Bitmap.createScaledBitmap(b, (b.width * scale).toInt().coerceAtLeast(1), (b.height * scale).toInt().coerceAtLeast(1), true) else b
        return ByteArrayOutputStream().use { small.compress(Bitmap.CompressFormat.JPEG, 82, it); it.toByteArray() }.also { if (small !== b) small.recycle() }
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

    /** Files checked since the app started: a check reads the whole file. */
    private val checked = HashSet<String>()

    private fun prepared(langs: String = SignReader.QUICK): File? {
        val tessdata = File(context.filesDir, "ocr/tessdata").apply { mkdirs() }
        for (name in TessData.files(langs)) {
            val sha = TessData.PINS[name] ?: return null
            val target = File(tessdata, name)
            if (name in checked && target.isFile) continue
            checked += name
            if (target.isFile && target.length() > 0 && sha256(target) == sha) continue
            val tmp = File(tessdata, "$name.part")
            runCatching { context.assets.open("tessdata/$name").use { input -> tmp.outputStream().use { input.copyTo(it) } } }
                .onFailure { tmp.delete(); checked -= name; return null }
            if (sha256(tmp) != sha) { tmp.delete(); checked -= name; return null }
            if (!tmp.renameTo(target)) { target.delete(); tmp.renameTo(target) }
        }
        return tessdata
    }

    private companion object {
        const val MAX_SIDE = 2_600
        const val MIN_SIDE = 900
        const val SHOWN_SIDE = 1_280f
        /** Tesseract's page mode for writing that stands anywhere, as on signs. */
        const val SCATTERED = 11

        fun gray(argb: IntArray) = ByteArray(argb.size) { i ->
            val p = argb[i]
            ((((p shr 16) and 0xff) * 299 + ((p shr 8) and 0xff) * 587 + (p and 0xff) * 114) / 1000).toByte()
        }

        fun readGray(tessdata: File, px: ByteArray, w: Int, h: Int): PhotoText.Reading? = tesseract(tessdata, px, w, h) { api ->
            val out = api.GetUTF8Text() ?: return@tesseract null
            val text = try { out.getString(Charsets.UTF_8) } finally { out.deallocate() }
            PhotoText.Reading(PhotoText.clean(text), api.MeanTextConf())
        }

        fun <T> tesseract(tessdata: File, px: ByteArray, w: Int, h: Int, langs: String = SignReader.QUICK, mode: Int? = null, read: (TessBaseAPI) -> T?): T? {
            val api = TessBaseAPI()
            val buf = BytePointer(px.size.toLong())
            try {
                if (api.Init(tessdata.path, langs) != 0) return null
                mode?.let(api::SetPageSegMode)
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
