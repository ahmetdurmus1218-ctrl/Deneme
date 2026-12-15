package io.github.ahmetdurmus1218.jarvis.voiceclone

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.float
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LipSyncTest {
    /** The same signal through librosa 1.1 (Wav2Lip's settings) gave `lipmel-golden.json`. */
    @Test
    fun melMatchesLibrosa() {
        val n = 9600
        val y = FloatArray(n) { i ->
            val d = i.toDouble()
            (0.4 * sin(2 * PI * 220 * d / 16000) + 0.2 * sin(2 * PI * 1375 * d / 16000 + 0.3) + 0.05 * sin(d * d * 1e-5)).toFloat()
        }
        for (i in 4000 until 5000) y[i] = 0f
        val golden = Json.parseToJsonElement(javaClass.getResource("/lipmel-golden.json")!!.readText()).jsonObject["mel"]!!.jsonArray
        val mel = LipMel.of(y)
        assertEquals(golden.size, mel.size)
        assertEquals(golden[0].jsonArray.size, mel[0].size)
        var worst = 0.0
        for (b in mel.indices) for (t in mel[b].indices) worst = maxOf(worst, abs(mel[b][t] - golden[b].jsonArray[t].jsonPrimitive.float).toDouble())
        assertTrue(worst < 0.01, "largest difference from librosa: $worst")
    }

    @Test
    fun fftMatchesThePlainSum() {
        val n = 800
        val re = DoubleArray(n) { sin(it * 0.37) + cos(it * 0.011) }
        val im = DoubleArray(n)
        val r2 = re.copyOf(); val i2 = im.copyOf()
        LipMel.Fft(n).run(r2, i2)
        for (k in listOf(0, 1, 7, 100, 399, 400, 401, 799)) {
            var sr = 0.0; var si = 0.0
            for (j in 0 until n) { sr += re[j] * cos(-2 * PI * j * k / n); si += re[j] * sin(-2 * PI * j * k / n) }
            assertTrue(abs(sr - r2[k]) < 1e-6 && abs(si - i2[k]) < 1e-6, "bin $k")
        }
    }

    @Test
    fun soundWindowFollowsTheFrame() {
        val mel = Array(LipMel.BANDS) { b -> FloatArray(100) { t -> t.toFloat() + b * 0 } }
        assertEquals(0f, LipMel.window(mel, 0, 25.0)[0])
        assertEquals(32f, LipMel.window(mel, 10, 25.0)[0]) // 10 × 3.2
        // Past the end: the last 16 frames, as Wav2Lip does.
        assertEquals(84f, LipMel.window(mel, 40, 25.0)[0])
    }

    @Test
    fun boxesAreHeldAndSmoothed() {
        val a = LipSync.Box(100, 100, 200, 220)
        val b = LipSync.Box(110, 100, 210, 220)
        val boxes = listOf(a, null, b, b, a) + List(30) { null } + listOf(a)
        val s = LipSync.smooth(boxes)
        assertNotNull(s[1])
        assertEquals((100 + 110 + 110 + 100 + 100) / 5, s[0]!!.x1) // frame 1 borrows frame 0's box
        assertNull(s[18]) // more than 12 frames from any face
        assertNotNull(s[35])
        assertNotNull(s[23]) // 12 frames before the last face
    }

    @Test
    fun yunetCellsBecomeBoxes() {
        val cls = FloatArray(6400); val obj = FloatArray(6400); val bbox = FloatArray(6400 * 4)
        val idx = 10 * 80 + 20 // row 10, column 20 at stride 8
        cls[idx] = 0.9f; obj[idx] = 0.9f
        bbox[idx * 4] = 0.5f; bbox[idx * 4 + 1] = 0.5f
        bbox[idx * 4 + 2] = kotlin.math.ln(4f); bbox[idx * 4 + 3] = kotlin.math.ln(4f)
        val near = idx + 1
        cls[near] = 0.8f; obj[near] = 0.8f
        bbox[near * 4 + 2] = kotlin.math.ln(4f); bbox[near * 4 + 3] = kotlin.math.ln(4f)
        val empty = Triple(FloatArray(1600), FloatArray(1600), FloatArray(1600 * 4))
        val empty32 = Triple(FloatArray(400), FloatArray(400), FloatArray(400 * 4))
        val found = LipSync.decode(listOf(Triple(cls, obj, bbox), empty, empty32))
        assertEquals(1, found.size, found.toString()) // the overlapping weaker one is dropped
        val f = found[0]
        assertTrue(listOf(f.x1 - 148, f.y1 - 68, f.x2 - 180, f.y2 - 100).all { abs(it) <= 1 }, f.toString())
    }

    /** The real models, only when given: RICK_LIPS=<dir>, RICK_LIPS_FACE=<photo of one face>. */
    @Test
    fun realModelsMoveOnlyTheMouth() {
        val dir = System.getProperty("rick.lips")?.let(::File) ?: return
        val photo = System.getProperty("rick.lips.face")?.let(::File) ?: return
        val img = ImageIO.read(photo)
        val w = img.width; val h = img.height
        val bgr = ByteArray(w * h * 3)
        for (y in 0 until h) for (x in 0 until w) {
            val p = img.getRGB(x, y); val o = (y * w + x) * 3
            bgr[o] = p.toByte(); bgr[o + 1] = (p shr 8).toByte(); bgr[o + 2] = (p shr 16).toByte()
        }
        LipSync(dir, log = ::println).use { lips ->
            val box = assertNotNull(lips.find(bgr, w, h))
            println("face $box")
            System.getProperty("rick.lips.expect")?.split(',')?.map { it.trim().toDouble() }?.let { (x, y, bw, bh) ->
                val iou = LipSync.iou(box, LipSync.Box(x.toInt(), y.toInt(), (x + bw).toInt(), (y + bh).toInt()))
                assertTrue(iou > 0.85, "IoU with OpenCV's YuNet: $iou")
            }
            // Speech-like sound: a rising and falling tone, loud and quiet in turns.
            val sound = FloatArray(LipMel.RATE * 2) { i -> (sin(2 * PI * (150 + 50 * sin(i / 3000.0)) * i / LipMel.RATE) * (0.5 + 0.5 * sin(i / 1200.0))).toFloat() * 0.5f }
            val mel = LipMel.of(sound)
            val n = 12
            val frames = List(n) { bgr.copyOf() }
            val started = System.nanoTime()
            lips.mouths(frames, w, h, List(n) { box }, List(n) { LipMel.window(mel, it * 4, LipSync.FPS) })
            println("$n frames in ${(System.nanoTime() - started) / 1_000_000} ms")
            fun diff(f: ByteArray, top: Double, bottom: Double): Double {
                var s = 0.0; var c = 0
                for (y in (box.y1 + box.height * top).toInt() until (box.y1 + box.height * bottom).toInt()) for (x in box.x1 + box.width / 4 until box.x2 - box.width / 4) {
                    val o = (y * w + x) * 3
                    s += abs((f[o].toInt() and 0xFF) - (bgr[o].toInt() and 0xFF)); c++
                }
                return s / c
            }
            assertTrue(frames.all { diff(it, 0.0, 0.35) == 0.0 }, "the eyes must stay as they were")
            val mouth = frames.map { diff(it, 0.65, 0.9) }
            println("mouth change per frame: $mouth")
            assertTrue(mouth.all { it > 0.5 }, "the mouth must be redrawn")
            // Different sound, different mouth.
            val between = (1 until n).map { i ->
                var s = 0.0; var c = 0
                for (y in (box.y1 + box.height * 0.65).toInt() until (box.y1 + box.height * 0.9).toInt()) for (x in box.x1 + box.width / 4 until box.x2 - box.width / 4) {
                    val o = (y * w + x) * 3
                    s += abs((frames[i][o].toInt() and 0xFF) - (frames[0][o].toInt() and 0xFF)); c++
                }
                s / c
            }
            println("mouth difference to frame 0: $between")
            assertTrue(between.max() > 2.0, "the mouth must change with the sound")
            File(System.getProperty("java.io.tmpdir"), "rick-lips.png").let { out ->
                val o = java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_RGB)
                val f = frames[between.indexOf(between.max()) + 1]
                for (y in 0 until h) for (x in 0 until w) {
                    val i = (y * w + x) * 3
                    o.setRGB(x, y, ((f[i + 2].toInt() and 0xFF) shl 16) or ((f[i + 1].toInt() and 0xFF) shl 8) or (f[i].toInt() and 0xFF))
                }
                ImageIO.write(o.getSubimage(box.x1, box.y1, box.width, box.height), "png", out)
                println("wrote $out")
            }
        }
    }
}
