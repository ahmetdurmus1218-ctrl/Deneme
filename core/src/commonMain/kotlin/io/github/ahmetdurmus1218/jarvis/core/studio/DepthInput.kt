package io.github.ahmetdurmus1218.jarvis.core.studio

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The depth model's side of a photo (D65), kept here so it is the same on every platform and tested:
 * the photo fitted into the model's fixed input (letterboxed, never stretched), ImageNet-normalized,
 * and the model's answer cropped back to the photo and turned into "nearness".
 */
object DepthInput {
    /** Depth Anything 3 Small (LiteRT): NCHW float32, 504 wide and 896 tall (portrait). */
    const val WIDTH = 504
    const val HEIGHT = 896

    private val MEAN = floatArrayOf(0.485f, 0.456f, 0.406f)
    private val STD = floatArrayOf(0.229f, 0.224f, 0.225f)

    /** Where the photo sits inside the model's input. */
    data class Box(val x: Int, val y: Int, val width: Int, val height: Int)

    /** The photo scaled to fit [inW]×[inH] whole, centred. */
    fun fit(imgW: Int, imgH: Int, inW: Int = WIDTH, inH: Int = HEIGHT): Box {
        require(imgW > 0 && imgH > 0)
        val scale = min(inW.toDouble() / imgW, inH.toDouble() / imgH)
        val w = (imgW * scale).roundToInt().coerceIn(1, inW)
        val h = (imgH * scale).roundToInt().coerceIn(1, inH)
        return Box((inW - w) / 2, (inH - h) / 2, w, h)
    }

    /**
     * The model's input, channel by channel ([1, 3, inH, inW]). The bars around the photo are the
     * dataset mean (0 after normalizing), which the model treats as the least surprising "nothing".
     */
    fun chw(p: ImageTo3D.Pixels, box: Box, inW: Int = WIDTH, inH: Int = HEIGHT): FloatArray {
        val out = FloatArray(3 * inW * inH)
        val plane = inW * inH
        for (y in 0 until box.height) for (x in 0 until box.width) {
            val c = sample(p, (x + 0.5) * p.width / box.width - 0.5, (y + 0.5) * p.height / box.height - 0.5)
            val i = (box.y + y) * inW + box.x + x
            out[i] = (((c shr 16) and 0xFF) / 255f - MEAN[0]) / STD[0]
            out[plane + i] = (((c shr 8) and 0xFF) / 255f - MEAN[1]) / STD[1]
            out[2 * plane + i] = ((c and 0xFF) / 255f - MEAN[2]) / STD[2]
        }
        return out
    }

    /**
     * The model's output ([inH]×[inW], row by row) cropped to the photo. [largerIsFarther]: the model
     * gives depth (Depth Anything 3), turned into nearness as 1/depth; otherwise it already gives
     * inverse depth (MiDaS). Scaled to 0…1, 1 the nearest.
     */
    fun toDepthMap(out: FloatArray, box: Box, largerIsFarther: Boolean, inW: Int = WIDTH, inH: Int = HEIGHT): ImageTo3D.DepthMap? {
        if (out.size != inW * inH) return null
        val near = FloatArray(box.width * box.height)
        for (y in 0 until box.height) for (x in 0 until box.width) {
            val v = out[(box.y + y) * inW + box.x + x]
            near[y * box.width + x] = if (!v.isFinite()) Float.NaN else if (largerIsFarther) 1f / max(v, 1e-4f) else v
        }
        var lo = Float.POSITIVE_INFINITY; var hi = Float.NEGATIVE_INFINITY
        for (v in near) if (v.isFinite()) { lo = min(lo, v); hi = max(hi, v) }
        if (!lo.isFinite() || hi - lo < 1e-9f) return null
        for (i in near.indices) near[i] = if (near[i].isFinite()) (near[i] - lo) / (hi - lo) else 0f
        return ImageTo3D.DepthMap(box.width, box.height, near)
    }

    /** Bilinear colour at (x, y) in pixel centres, edges held. */
    private fun sample(p: ImageTo3D.Pixels, x: Double, y: Double): Int {
        val cx = x.coerceIn(0.0, p.width - 1.0); val cy = y.coerceIn(0.0, p.height - 1.0)
        val x0 = floor(cx).toInt(); val y0 = floor(cy).toInt()
        val x1 = min(p.width - 1, x0 + 1); val y1 = min(p.height - 1, y0 + 1)
        val fx = cx - x0; val fy = cy - y0
        val a = p.argb[y0 * p.width + x0]; val b = p.argb[y0 * p.width + x1]
        val c = p.argb[y1 * p.width + x0]; val d = p.argb[y1 * p.width + x1]
        var rgb = 0
        for (sh in intArrayOf(16, 8, 0)) {
            val top = ((a shr sh) and 0xFF) * (1 - fx) + ((b shr sh) and 0xFF) * fx
            val bottom = ((c shr sh) and 0xFF) * (1 - fx) + ((d shr sh) and 0xFF) * fx
            rgb = rgb or ((top * (1 - fy) + bottom * fy).roundToInt().coerceIn(0, 255) shl sh)
        }
        return (0xFF shl 24) or rgb
    }
}
