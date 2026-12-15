package io.github.ahmetdurmus1218.jarvis.voiceclone

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.io.File
import java.nio.FloatBuffer
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Lips moved to a new sound (D110): YuNet finds the face, Wav2Lip draws the mouth for each video frame
 * from 0.2 s of the sound around it. Pictures are BGR bytes (3 per pixel, rows top to bottom), the
 * way FFmpeg's `bgr24` gives them; the new mouth is blended into the lower half of the face only, so the
 * eyes stay as sharp as they were. Both models are plain ONNX files (no code), run on the CPU.
 */
class LipSync(
    dir: File,
    threads: Int = Runtime.getRuntime().availableProcessors().coerceIn(1, 8),
    private val log: (String) -> Unit = {},
) : AutoCloseable {
    /** A face: corners in pixels of the picture it was found in. */
    data class Box(val x1: Int, val y1: Int, val x2: Int, val y2: Int, val score: Float = 1f) {
        val width get() = x2 - x1
        val height get() = y2 - y1
    }

    private val env = OrtEnvironment.getEnvironment()
    private val options = OrtSession.SessionOptions().apply {
        setIntraOpNumThreads(threads)
        setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
    }
    private val faces: OrtSession = open(dir, FACE_MODEL)
    private val lips: OrtSession = open(dir, LIP_MODEL)

    private fun open(dir: File, name: String): OrtSession {
        val file = File(dir, name)
        require(file.isFile) { "Missing model file: $name" }
        val started = System.nanoTime()
        return env.createSession(file.absolutePath, options).also { log("opened $name in ${(System.nanoTime() - started) / 1_000_000} ms") }
    }

    /** The biggest face in a [w]×[h] BGR picture, or null when there is none. */
    fun find(bgr: ByteArray, w: Int, h: Int): Box? {
        val k = SIZE.toDouble() / max(w, h)
        val input = FloatArray(3 * SIZE * SIZE)
        val sw = min(SIZE, (w * k).toInt())
        val sh = min(SIZE, (h * k).toInt())
        val plane = SIZE * SIZE
        for (y in 0 until sh) {
            val fy = ((y + 0.5) / k - 0.5).coerceIn(0.0, h - 1.0)
            val y0 = fy.toInt(); val y1 = min(h - 1, y0 + 1); val dy = fy - y0
            for (x in 0 until sw) {
                val fx = ((x + 0.5) / k - 0.5).coerceIn(0.0, w - 1.0)
                val x0 = fx.toInt(); val x1 = min(w - 1, x0 + 1); val dx = fx - x0
                for (c in 0 until 3) {
                    val a = px(bgr, w, x0, y0, c) * (1 - dx) + px(bgr, w, x1, y0, c) * dx
                    val b = px(bgr, w, x0, y1, c) * (1 - dx) + px(bgr, w, x1, y1, c) * dx
                    input[c * plane + y * SIZE + x] = (a * (1 - dy) + b * dy).toFloat()
                }
            }
        }
        val found = OnnxTensor.createTensor(env, FloatBuffer.wrap(input), longArrayOf(1, 3, SIZE.toLong(), SIZE.toLong())).use { t ->
            faces.run(mapOf(faces.inputNames.first() to t)).use { r ->
                fun out(name: String): FloatArray = (r.get(name).get() as OnnxTensor).floatBuffer.let { b -> FloatArray(b.remaining()).also { b.get(it) } }
                decode(STRIDES.map { s -> Triple(out("cls_$s"), out("obj_$s"), out("bbox_$s")) })
            }
        }
        val best = found.maxByOrNull { (it.x2 - it.x1) * (it.y2 - it.y1) } ?: return null
        return Box(
            (best.x1 / k).toInt().coerceIn(0, w - 1), (best.y1 / k).toInt().coerceIn(0, h - 1),
            (best.x2 / k).toInt().coerceIn(1, w), (best.y2 / k).toInt().coerceIn(1, h), best.score,
        )
    }

    /**
     * New mouths for [frames] (each [w]×[h] BGR, changed in place): frame i gets [boxes][i]'s face and the
     * sound window [mels][i] ([LipMel.window]). A frame without a face is left as it is.
     */
    fun mouths(frames: List<ByteArray>, w: Int, h: Int, boxes: List<Box?>, mels: List<FloatArray>) {
        require(frames.size == boxes.size && frames.size == mels.size)
        val todo = frames.indices.filter { boxes[it] != null }
        for (part in todo.chunked(BATCH)) {
            val n = part.size
            val vid = FloatArray(n * 6 * FACE * FACE)
            val mel = FloatArray(n * LipMel.BANDS * LipMel.STEP)
            val plane = FACE * FACE
            part.forEachIndexed { b, i ->
                val box = crop(boxes[i]!!, w, h)
                val face = shrink(frames[i], w, box)
                val base = b * 6 * plane
                for (c in 0 until 3) for (p in 0 until plane) {
                    val v = face[c * plane + p]
                    // Channels 0–2: the face with its lower half blanked (the mouth to draw); 3–5: the face itself.
                    vid[base + c * plane + p] = if (p / FACE >= FACE / 2) 0f else v
                    vid[base + (c + 3) * plane + p] = v
                }
                mels[i].copyInto(mel, b * LipMel.BANDS * LipMel.STEP)
            }
            val made = OnnxTensor.createTensor(env, FloatBuffer.wrap(mel), longArrayOf(n.toLong(), 1, LipMel.BANDS.toLong(), LipMel.STEP.toLong())).use { m ->
                OnnxTensor.createTensor(env, FloatBuffer.wrap(vid), longArrayOf(n.toLong(), 6, FACE.toLong(), FACE.toLong())).use { v ->
                    lips.run(mapOf("mel" to m, "vid" to v)).use { r ->
                        (r.get(0) as OnnxTensor).floatBuffer.let { buf -> FloatArray(buf.remaining()).also { buf.get(it) } }
                    }
                }
            }
            part.forEachIndexed { b, i -> paste(frames[i], w, crop(boxes[i]!!, w, h), made, b * 3 * plane) }
        }
    }

    override fun close() {
        runCatching { faces.close() }
        runCatching { lips.close() }
        runCatching { options.close() }
    }

    companion object {
        const val FACE_MODEL = "face_detection_yunet_2023mar.onnx"
        const val LIP_MODEL = "wav2lip_gan.onnx"
        val MODEL_FILES = listOf(FACE_MODEL, LIP_MODEL)
        const val GROUP = "lip-sync"
        /** Wav2Lip's frame rate; videos are read at this rate. */
        const val FPS = 25.0
        private const val SIZE = 640
        private const val FACE = 96
        private const val BATCH = 16
        private val STRIDES = listOf(8, 16, 32)
        private const val MIN_SCORE = 0.6f
        /** Pixels added below the chin, as Wav2Lip's own `--pads 0 10 0 0`. */
        private const val CHIN = 10

        private fun px(bgr: ByteArray, w: Int, x: Int, y: Int, c: Int): Double = (bgr[(y * w + x) * 3 + c].toInt() and 0xFF).toDouble()

        /** YuNet's outputs (OpenCV's FaceDetectorYN decoding) → faces in 640×640 pixels, overlaps removed. */
        fun decode(levels: List<Triple<FloatArray, FloatArray, FloatArray>>): List<Box> {
            val all = mutableListOf<Box>()
            levels.forEachIndexed { li, (cls, obj, bbox) ->
                val s = STRIDES[li]
                val cols = SIZE / s
                for (idx in cls.indices) {
                    val score = sqrt(cls[idx].coerceIn(0f, 1f) * obj[idx].coerceIn(0f, 1f))
                    if (score < MIN_SCORE) continue
                    val r = idx / cols; val c = idx % cols
                    val cx = (c + bbox[idx * 4]) * s
                    val cy = (r + bbox[idx * 4 + 1]) * s
                    val bw = exp(bbox[idx * 4 + 2]) * s
                    val bh = exp(bbox[idx * 4 + 3]) * s
                    all += Box((cx - bw / 2).toInt(), (cy - bh / 2).toInt(), (cx + bw / 2).toInt(), (cy + bh / 2).toInt(), score)
                }
            }
            val kept = mutableListOf<Box>()
            for (b in all.sortedByDescending { it.score }) if (kept.none { iou(it, b) > 0.3 }) kept += b
            return kept
        }

        fun iou(a: Box, b: Box): Double {
            val ix = max(0, min(a.x2, b.x2) - max(a.x1, b.x1))
            val iy = max(0, min(a.y2, b.y2) - max(a.y1, b.y1))
            val inter = ix.toDouble() * iy
            val union = a.width.toDouble() * a.height + b.width.toDouble() * b.height - inter
            return if (union <= 0) 0.0 else inter / union
        }

        /**
         * Steady boxes for a video: a frame where no face was seen borrows the nearest seen one within
         * [hold] frames, then each box is the mean of the next five (Wav2Lip's `get_smoothened_boxes`).
         */
        fun smooth(boxes: List<Box?>, hold: Int = 12): List<Box?> {
            val filled = boxes.indices.map { i ->
                boxes[i] ?: (1..hold).firstNotNullOfOrNull { d -> boxes.getOrNull(i - d) ?: boxes.getOrNull(i + d) }
            }
            val window = 5
            return filled.indices.map { i ->
                if (filled[i] == null) return@map null
                val from = if (i + window > filled.size) max(0, filled.size - window) else i
                val near = (from until min(filled.size, from + window)).mapNotNull { filled[it] }
                Box(
                    near.map { it.x1 }.average().toInt(), near.map { it.y1 }.average().toInt(),
                    near.map { it.x2 }.average().toInt(), near.map { it.y2 }.average().toInt(), filled[i]!!.score,
                )
            }
        }

        private fun crop(b: Box, w: Int, h: Int) = Box(
            b.x1.coerceIn(0, w - 1), b.y1.coerceIn(0, h - 1), b.x2.coerceIn(b.x1 + 1, w), (b.y2 + CHIN).coerceIn(b.y1 + 1, h),
        )

        /** The face cut out and averaged down to 96×96, as planes B, G, R in 0…1. */
        private fun shrink(bgr: ByteArray, w: Int, box: Box): FloatArray {
            val out = FloatArray(3 * FACE * FACE)
            val cw = box.width.toDouble() / FACE
            val ch = box.height.toDouble() / FACE
            for (oy in 0 until FACE) {
                val ya = box.y1 + (oy * ch).toInt()
                val yb = max(ya + 1, box.y1 + ((oy + 1) * ch).toInt())
                for (ox in 0 until FACE) {
                    val xa = box.x1 + (ox * cw).toInt()
                    val xb = max(xa + 1, box.x1 + ((ox + 1) * cw).toInt())
                    var b = 0; var g = 0; var r = 0
                    for (y in ya until yb) for (x in xa until xb) {
                        val p = (y * w + x) * 3
                        b += bgr[p].toInt() and 0xFF; g += bgr[p + 1].toInt() and 0xFF; r += bgr[p + 2].toInt() and 0xFF
                    }
                    val n = ((yb - ya) * (xb - xa)).toFloat() * 255f
                    val o = oy * FACE + ox
                    out[o] = b / n; out[FACE * FACE + o] = g / n; out[2 * FACE * FACE + o] = r / n
                }
            }
            return out
        }

        /**
         * The drawn face ([made] from [at], planes B, G, R in 0…1) scaled up into [box]: fully from the
         * middle of the face down, fading out above the nose and at the sides, so the seam does not show.
         */
        private fun paste(bgr: ByteArray, w: Int, box: Box, made: FloatArray, at: Int) {
            val plane = FACE * FACE
            for (y in box.y1 until box.y2) {
                val v = (y - box.y1 + 0.5) / box.height
                val wy = ramp(v, 0.42, 0.58) * (1 - ramp(v, 0.94, 1.0))
                if (wy <= 0) continue
                val fy = (v * FACE - 0.5).coerceIn(0.0, FACE - 1.0)
                val y0 = fy.toInt(); val y1 = min(FACE - 1, y0 + 1); val dy = fy - y0
                for (x in box.x1 until box.x2) {
                    val u = (x - box.x1 + 0.5) / box.width
                    val wgt = wy * ramp(u, 0.0, 0.1) * (1 - ramp(u, 0.9, 1.0))
                    if (wgt <= 0) continue
                    val fx = (u * FACE - 0.5).coerceIn(0.0, FACE - 1.0)
                    val x0 = fx.toInt(); val x1 = min(FACE - 1, x0 + 1); val dx = fx - x0
                    val p = (y * w + x) * 3
                    for (c in 0 until 3) {
                        val base = at + c * plane
                        val a = made[base + y0 * FACE + x0] * (1 - dx) + made[base + y0 * FACE + x1] * dx
                        val b = made[base + y1 * FACE + x0] * (1 - dx) + made[base + y1 * FACE + x1] * dx
                        val drawn = (a * (1 - dy) + b * dy) * 255.0
                        val old = (bgr[p + c].toInt() and 0xFF).toDouble()
                        bgr[p + c] = (old + (drawn - old) * wgt).toInt().coerceIn(0, 255).toByte()
                    }
                }
            }
        }

        /** 0 below [a], 1 above [b], smooth between. */
        private fun ramp(t: Double, a: Double, b: Double): Double {
            if (t <= a) return 0.0
            if (t >= b) return 1.0
            val x = (t - a) / (b - a)
            return x * x * (3 - 2 * x)
        }
    }
}
