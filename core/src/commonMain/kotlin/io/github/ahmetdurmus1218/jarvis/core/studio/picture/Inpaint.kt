package io.github.ahmetdurmus1218.jarvis.core.studio.picture

import io.github.ahmetdurmus1218.jarvis.core.studio.ImageTo3D
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Erasing a painted part of a photo with MI-GAN (Picsart AI Research, MIT licence, ~30 MB ONNX): the
 * square around the paint is cut out, scaled to the model's 512×512, filled, scaled back and laid over
 * the photo only where the user painted (a little wider, softly), so the rest of the photo keeps every
 * pixel. The model sees 4 channels: "known − 0.5" and the photo in −1…1 with the hole blanked.
 */
class Inpaint(private val open: suspend () -> Net) {

    suspend fun erase(image: ImageTo3D.Pixels, hole: BooleanArray): ImageTo3D.Pixels {
        require(hole.size == image.width * image.height) { "mask size" }
        val grown = grow(hole, image.width, image.height, GROW)
        val box = box(grown, image.width, image.height) ?: return image
        val side = SIZE
        val crop = crop(image, box)
        val cropHole = cropMask(grown, image.width, box)
        val px = resize(crop, side, side)
        val mk = resizeMask(cropHole, box.w, box.h, side, side)
        val plane = side * side
        val input = FloatArray(4 * plane)
        for (p in 0 until plane) {
            val known = if (mk[p]) 0f else 1f
            val c = px.argb[p]
            input[p] = known - 0.5f
            input[plane + p] = ((c shr 16 and 0xFF) / 127.5f - 1f) * known
            input[2 * plane + p] = ((c shr 8 and 0xFF) / 127.5f - 1f) * known
            input[3 * plane + p] = ((c and 0xFF) / 127.5f - 1f) * known
        }
        val out = open().use { net ->
            val port = net.inputs.first()
            net.run(mapOf(port.name to Tensor.of(port.kind, longArrayOf(1, 4, side.toLong(), side.toLong()), input))).values.first().floats()
        }
        require(out.size >= 3 * plane) { "inpainting model gave ${out.size} values" }
        val filled = resize(PicturePipeline.toPixels(out, side, side), box.w, box.h)
        val soft = soften(grown, image.width, image.height)
        val result = image.argb.copyOf()
        for (y in 0 until box.h) for (x in 0 until box.w) {
            val i = (box.y + y) * image.width + box.x + x
            val a = soft[i]
            if (a > 0f) result[i] = mix(image.argb[i], filled.argb[y * box.w + x], a)
        }
        return ImageTo3D.Pixels(image.width, image.height, result)
    }

    data class Box(val x: Int, val y: Int, val w: Int, val h: Int)

    companion object {
        const val SIZE = 512
        /** Painted strokes miss the thing's edge; the hole is made this many pixels wider. */
        const val GROW = 6

        /** A square around the hole, twice its size (the model needs the surroundings), inside the photo. */
        fun box(hole: BooleanArray, width: Int, height: Int): Box? {
            var x0 = width; var y0 = height; var x1 = -1; var y1 = -1
            for (y in 0 until height) for (x in 0 until width) if (hole[y * width + x]) {
                x0 = min(x0, x); y0 = min(y0, y); x1 = max(x1, x); y1 = max(y1, y)
            }
            if (x1 < 0) return null
            val cx = (x0 + x1) / 2
            val cy = (y0 + y1) / 2
            val want = max(max(x1 - x0 + 1, y1 - y0 + 1) * 2, min(SIZE, min(width, height)))
            val side = min(want, min(width, height))
            val x = (cx - side / 2).coerceIn(0, width - side)
            val y = (cy - side / 2).coerceIn(0, height - side)
            // A very wide hole on a long photo: the box is the photo's short side, widened to cover the hole.
            val w = if (x1 - x0 + 1 > side) width else side
            val h = if (y1 - y0 + 1 > side) height else side
            return Box(if (w == width) 0 else x, if (h == height) 0 else y, w, h)
        }

        fun grow(hole: BooleanArray, width: Int, height: Int, r: Int): BooleanArray {
            if (r <= 0) return hole.copyOf()
            // Separable max filter: rows, then columns.
            val rows = BooleanArray(hole.size)
            for (y in 0 until height) {
                var next = Int.MAX_VALUE
                var last = -r - 1
                val ahead = IntArray(width)
                for (x in width - 1 downTo 0) { if (hole[y * width + x]) next = x; ahead[x] = next }
                for (x in 0 until width) {
                    if (hole[y * width + x]) last = x
                    rows[y * width + x] = x - last <= r || ahead[x] - x <= r
                }
            }
            val out = BooleanArray(hole.size)
            for (x in 0 until width) {
                var last = -r - 1
                val ahead = IntArray(height)
                var next = Int.MAX_VALUE
                for (y in height - 1 downTo 0) { if (rows[y * width + x]) next = y; ahead[y] = next }
                for (y in 0 until height) {
                    if (rows[y * width + x]) last = y
                    out[y * width + x] = y - last <= r || ahead[y] - y <= r
                }
            }
            return out
        }

        /** 1 inside the hole, fading to 0 over two pixels outside it, so no seam shows. */
        fun soften(hole: BooleanArray, width: Int, height: Int): FloatArray {
            val ring1 = grow(hole, width, height, 1)
            val ring2 = grow(hole, width, height, 2)
            return FloatArray(hole.size) { i -> if (hole[i]) 1f else if (ring1[i]) 0.66f else if (ring2[i]) 0.33f else 0f }
        }

        fun crop(p: ImageTo3D.Pixels, b: Box): ImageTo3D.Pixels =
            ImageTo3D.Pixels(b.w, b.h, IntArray(b.w * b.h) { i -> p.argb[(b.y + i / b.w) * p.width + b.x + i % b.w] })

        fun cropMask(m: BooleanArray, width: Int, b: Box): BooleanArray =
            BooleanArray(b.w * b.h) { i -> m[(b.y + i / b.w) * width + b.x + i % b.w] }

        /** Bilinear scaling of ARGB pixels. */
        fun resize(p: ImageTo3D.Pixels, w: Int, h: Int): ImageTo3D.Pixels {
            if (p.width == w && p.height == h) return p
            val out = IntArray(w * h)
            for (y in 0 until h) {
                val fy = ((y + 0.5f) * p.height / h - 0.5f).coerceIn(0f, (p.height - 1).toFloat())
                val y0 = fy.toInt(); val y1 = min(y0 + 1, p.height - 1); val ty = fy - y0
                for (x in 0 until w) {
                    val fx = ((x + 0.5f) * p.width / w - 0.5f).coerceIn(0f, (p.width - 1).toFloat())
                    val x0 = fx.toInt(); val x1 = min(x0 + 1, p.width - 1); val tx = fx - x0
                    val a = p.argb[y0 * p.width + x0]; val b = p.argb[y0 * p.width + x1]
                    val c = p.argb[y1 * p.width + x0]; val d = p.argb[y1 * p.width + x1]
                    fun ch(s: Int): Int {
                        val top = (a shr s and 0xFF) * (1 - tx) + (b shr s and 0xFF) * tx
                        val bot = (c shr s and 0xFF) * (1 - tx) + (d shr s and 0xFF) * tx
                        return (top * (1 - ty) + bot * ty).roundToInt().coerceIn(0, 255)
                    }
                    out[y * w + x] = (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
                }
            }
            return ImageTo3D.Pixels(w, h, out)
        }

        /** Nearest-neighbour scaling of the mask; a pixel counts as hole if any source pixel under it does. */
        fun resizeMask(m: BooleanArray, sw: Int, sh: Int, w: Int, h: Int): BooleanArray {
            val out = BooleanArray(w * h)
            for (y in 0 until h) for (x in 0 until w) {
                val sx0 = x * sw / w; val sx1 = max(sx0, ((x + 1) * sw - 1) / w)
                val sy0 = y * sh / h; val sy1 = max(sy0, ((y + 1) * sh - 1) / h)
                var any = false
                for (sy in sy0..min(sy1, sh - 1)) { for (sx in sx0..min(sx1, sw - 1)) if (m[sy * sw + sx]) { any = true; break }; if (any) break }
                out[y * w + x] = any
            }
            return out
        }

        fun mix(a: Int, b: Int, t: Float): Int {
            if (t >= 1f) return b or (0xFF shl 24)
            fun ch(s: Int) = ((a shr s and 0xFF) * (1 - t) + (b shr s and 0xFF) * t).roundToInt().coerceIn(0, 255)
            return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
        }
    }
}
