package io.github.ahmetdurmus1218.jarvis.desktop.vision

import io.github.ahmetdurmus1218.jarvis.core.vision.PhotoText
import io.github.ahmetdurmus1218.jarvis.core.vision.SignReader
import io.github.ahmetdurmus1218.jarvis.core.vision.TessData
import io.github.ahmetdurmus1218.jarvis.desktop.DesktopVision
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
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.awt.image.DataBufferByte
import java.io.File
import java.security.MessageDigest
import javax.imageio.ImageIO

/**
 * Reads the text in a photo with Tesseract (D119), on this PC. The picture is decoded by Java and only its gray
 * pixels are handed to Tesseract, so Leptonica's own image decoders never see a file. The language files ship with
 * the app (tessdata/ on the classpath) and are copied next to the app's data once, checked against their SHA-256.
 */
class DesktopTextReader(private val dir: File) : TextReader {
    private val lock = Mutex()

    override suspend fun read(jpeg: ByteArray): PhotoText.Reading? = withContext(Dispatchers.Default) {
        lock.withLock {
            val image = DesktopVision.upright(jpeg) ?: return@withLock null
            val data = prepared() ?: return@withLock null
            readGray(data, gray(image))
        }
    }

    override suspend fun readSign(jpeg: ByteArray): TextReader.Sign? = withContext(Dispatchers.Default) {
        lock.withLock {
            val image = DesktopVision.upright(jpeg) ?: return@withLock null
            val gray = gray(image)
            val job = currentCoroutineContext()[Job]
            val reading = SignReader.read(gray.width, gray.height) { langs ->
                job?.ensureActive()
                prepared(langs)?.let { table(it, gray, langs) }
            }
            TextReader.Sign(reading, DesktopVision.jpeg(image, SHOWN_SIDE))
        }
    }

    /** Words read in a picture and where they are, in the picture's own pixels; words close together are one piece. */
    data class Piece(val text: String, val x: Int, val y: Int, val w: Int, val h: Int)

    /** The words of a window's picture (D150), as labels to press or point at. */
    suspend fun pieces(png: ByteArray): List<Piece>? = withContext(Dispatchers.Default) {
        lock.withLock {
            val image = runCatching { ImageIO.read(png.inputStream()) }.getOrNull() ?: return@withLock null
            val data = prepared() ?: return@withLock null
            val gray = gray(image)
            val scale = image.width.toDouble() / gray.width
            joined(tsv(data, gray) ?: return@withLock null).map { Piece(it.text, (it.x * scale).toInt(), (it.y * scale).toInt(), (it.w * scale).toInt(), (it.h * scale).toInt()) }
        }
    }

    /** Files checked since the app started: a check reads the whole file. */
    private val checked = HashSet<String>()

    /** The folder that holds tessdata/, made on first use; null when the bundled files are missing or damaged. */
    private fun prepared(langs: String = SignReader.QUICK): File? {
        val tessdata = File(dir, "tessdata").apply { mkdirs() }
        for (name in TessData.files(langs)) {
            val sha = TessData.PINS[name] ?: return null
            val target = File(tessdata, name)
            if (name in checked && target.isFile) continue
            if (target.isFile && target.length() > 0 && sha256(target) == sha) { checked += name; continue }
            val res = DesktopTextReader::class.java.getResourceAsStream("/tessdata/$name") ?: return null
            val tmp = File(tessdata, "$name.part")
            res.use { input -> tmp.outputStream().use { input.copyTo(it) } }
            if (sha256(tmp) != sha) { tmp.delete(); return null }
            if (!tmp.renameTo(target)) { target.delete(); tmp.renameTo(target) }
            checked += name
        }
        return tessdata
    }

    companion object {

        /** Longest side handed to Tesseract: enough for a page photo, not so much that it takes seconds. */
        const val MAX_SIDE = 2_600

        /** Shorter pictures are enlarged: Tesseract wants letters of 20 px or more. */
        const val MIN_SIDE = 900

        /** The picture that stays in the chat under its translation. */
        const val SHOWN_SIDE = 1_280

        /** [image] as 8-bit gray, scaled into [MIN_SIDE]..[MAX_SIDE]. */
        fun gray(image: BufferedImage): BufferedImage {
            val long = maxOf(image.width, image.height).toDouble()
            val scale = when {
                long > MAX_SIDE -> MAX_SIDE / long
                long < MIN_SIDE -> MIN_SIDE / long
                else -> 1.0
            }
            val w = (image.width * scale).toInt().coerceAtLeast(1)
            val h = (image.height * scale).toInt().coerceAtLeast(1)
            val out = BufferedImage(w, h, BufferedImage.TYPE_BYTE_GRAY)
            val g = out.createGraphics()
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
            g.drawImage(image, 0, 0, w, h, null)
            g.dispose()
            return out
        }

        private class Word(val line: String, val piece: Piece)

        /** Tesseract's table of words: line, place, how sure it is. Scattered text, as on a screen. */
        private fun tsv(tessdata: File, gray: BufferedImage): List<Word>? =
            table(tessdata, gray, SignReader.QUICK)?.lineSequence()?.mapNotNull { row ->
                val c = row.split('\t')
                if (c.size < 12 || c[0] != "5" || c[11].isBlank() || (c[10].toDoubleOrNull() ?: 0.0) < SURE) return@mapNotNull null
                Word(c.subList(1, 5).joinToString("-"), Piece(c[11].trim(), c[6].toInt(), c[7].toInt(), c[8].toInt(), c[9].toInt()))
            }?.toList()

        /** The table itself, read in [langs]. */
        private fun table(tessdata: File, gray: BufferedImage, langs: String): String? {
            val px = (gray.raster.dataBuffer as DataBufferByte).data
            val stride = (gray.raster.sampleModel as java.awt.image.ComponentSampleModel).scanlineStride
            val api = TessBaseAPI()
            val buf = BytePointer(px.size.toLong())
            try {
                if (api.Init(tessdata.path, langs) != 0) return null
                api.SetPageSegMode(11)
                buf.put(*px)
                api.SetImage(buf, gray.width, gray.height, 1, stride)
                val out = api.GetTSVText(0) ?: return null
                return try { out.getString(Charsets.UTF_8) } finally { out.deallocate() }
            } finally {
                api.End()
                api.close()
                buf.deallocate()
            }
        }

        private const val SURE = 45.0

        /** Words of one line with a normal space between them are one label; a wide gap starts the next. */
        private fun joined(words: List<Word>): List<Piece> {
            val out = mutableListOf<Piece>()
            for ((_, line) in words.groupBy { it.line }) {
                var now: Piece? = null
                for (p in line.map { it.piece }.sortedBy { it.x }) {
                    val n = now
                    if (n != null && p.x - (n.x + n.w) < maxOf(n.h, p.h) * 1.1) {
                        val y = minOf(n.y, p.y)
                        now = Piece("${n.text} ${p.text}", n.x, y, p.x + p.w - n.x, maxOf(n.y + n.h, p.y + p.h) - y)
                    } else { n?.let { out += it }; now = p }
                }
                now?.let { out += it }
            }
            return out
        }

        /** Tesseract on a gray picture, Turkish and English; null when it cannot start. */
        fun readGray(tessdata: File, gray: BufferedImage): PhotoText.Reading? {
            val px = (gray.raster.dataBuffer as DataBufferByte).data
            val stride = gray.raster.let { r -> (r.sampleModel as java.awt.image.ComponentSampleModel).scanlineStride }
            val api = TessBaseAPI()
            val buf = BytePointer(px.size.toLong())
            try {
                if (api.Init(tessdata.path, "tur+eng") != 0) return null
                buf.put(*px)
                api.SetImage(buf, gray.width, gray.height, 1, stride)
                val out = api.GetUTF8Text() ?: return null
                val text = try { out.getString(Charsets.UTF_8) } finally { out.deallocate() }
                return PhotoText.Reading(PhotoText.clean(text), api.MeanTextConf())
            } finally {
                api.End()
                api.close()
                buf.deallocate()
            }
        }

        private fun sha256(f: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            f.inputStream().use { s -> val b = ByteArray(1 shl 16); while (true) { val n = s.read(b); if (n < 0) break; md.update(b, 0, n) } }
            return md.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
