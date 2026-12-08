package io.github.ahmetdurmus1218.jarvis.core.studio

import io.github.ahmetdurmus1218.jarvis.core.studio.StudioScene.Obj
import io.github.ahmetdurmus1218.jarvis.core.text.Turkish
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * A picture into 3D without any model (D64), in two ways:
 *
 * - **A drawing on paper:** the ink is found against the paper (an adaptive threshold, so a shadow on
 *   the page does not count), every closed shape is filled, its outline is traced and simplified,
 *   and the shape is raised as a solid. A shape drawn inside another one (a window in a house)
 *   stands out in front of it.
 * - **A photo:** a relief. Brightness becomes height (the subject rises from its background) and
 *   every cell keeps the photo's own colour.
 *
 * Plain arithmetic on a small copy of the picture (at most [TRACE_SIDE] pixels a side), well under
 * a second on a phone. A model that can see does better at naming things; this is faithful to the
 * lines the user drew, and works with nothing installed.
 */
object ImageTo3D {
    /** Decoded pixels, 0xAARRGGBB, row by row. */
    class Pixels(val width: Int, val height: Int, val argb: IntArray) {
        init { require(width > 0 && height > 0 && argb.size == width * height) { "bad pixels" } }
    }

    /**
     * How far each pixel is, from a depth model (D65): [near] 0…1, 1 the nearest, row by row. The
     * platform turns the model's own output (inverse depth, any scale) into this.
     */
    class DepthMap(val width: Int, val height: Int, val near: FloatArray) {
        init { require(width > 0 && height > 0 && near.size == width * height) { "bad depth" } }
    }

    /** DEPTH: a photo with a depth model (D65); RELIEF: a photo by its brightness. */
    enum class Kind { DRAWING, RELIEF, DEPTH }

    data class Made(val scene: StudioScene, val said: String, val kind: Kind, val shapes: Int)

    const val TRACE_SIDE = 200
    const val RELIEF_SIDE = 72
    /** Cells across a depth picture (the model sees more than brightness does). */
    const val DEPTH_SIDE = 128
    /** Scene units across the longer side of the picture. */
    private const val SPAN = 8.0
    private const val MAX_SHAPES = 40
    private const val MAX_POINTS = 600

    /** The letters a relief's heights are written in (0 … 61). */
    const val LEVELS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz"

    private val reliefWords = listOf("kabartma", "rolyef", "relief", "yukseklik")
    private val drawingWords = listOf("cizim", "cizdi", "cizgi", "kagit", "karalama", "eskiz", "logo", "sekil")

    /** Whether the user's words ask for this way rather than the model's (their own lines, a relief). */
    fun asksForTracing(norm: String): Boolean = reliefWords.any { it in norm } || drawingWords.any { it in norm }

    /** A drawing on paper (its lines are raised) or a photo (relief / depth). */
    fun isDrawing(p: Pixels, hint: String = ""): Boolean {
        val norm = Turkish.normalize(hint)
        return when {
            reliefWords.any { it in norm } -> false
            drawingWords.any { it in norm } -> true
            else -> looksLikeDrawing(shrink(p, 100))
        }
    }

    /** [depth]: the picture's depth from a model, when there is one; a photo then becomes real 3D. */
    fun make(p: Pixels, hint: String = "", depth: DepthMap? = null): Made? {
        if (p.width < 8 || p.height < 8) return null
        val photo = { depth?.let { photo3d(p, it) } ?: relief(p) }
        return if (isDrawing(p, hint)) drawing(p, Turkish.normalize(hint)) ?: photo() else photo()
    }

    // ── pixels ─────────────────────────────────────────────────────────────────────────────────

    private fun r(c: Int) = (c shr 16) and 0xFF
    private fun g(c: Int) = (c shr 8) and 0xFF
    private fun b(c: Int) = c and 0xFF
    private fun gray(c: Int) = (r(c) * 299 + g(c) * 587 + b(c) * 114) / 1000
    private fun sat(c: Int): Double {
        val hi = max(r(c), max(g(c), b(c))); val lo = min(r(c), min(g(c), b(c)))
        return if (hi == 0) 0.0 else (hi - lo) / hi.toDouble()
    }

    /** An average-of-blocks copy whose longer side is at most [maxSide]. */
    internal fun shrink(p: Pixels, maxSide: Int): Pixels {
        val s = max(p.width, p.height)
        if (s <= maxSide) return p
        val w = max(1, p.width * maxSide / s); val h = max(1, p.height * maxSide / s)
        val out = IntArray(w * h)
        for (y in 0 until h) {
            val y0 = y * p.height / h; val y1 = max(y0 + 1, (y + 1) * p.height / h)
            for (x in 0 until w) {
                val x0 = x * p.width / w; val x1 = max(x0 + 1, (x + 1) * p.width / w)
                var sr = 0L; var sg = 0L; var sb = 0L; var n = 0
                for (yy in y0 until y1) for (xx in x0 until x1) { val c = p.argb[yy * p.width + xx]; sr += r(c); sg += g(c); sb += b(c); n++ }
                out[y * w + x] = (0xFF shl 24) or ((sr / n).toInt() shl 16) or ((sg / n).toInt() shl 8) or (sb / n).toInt()
            }
        }
        return Pixels(w, h, out)
    }

    /** The mean of a square of side 2·[rad]+1 around every pixel (an integral image). */
    private fun localMean(v: IntArray, w: Int, h: Int, rad: Int): IntArray {
        val sum = LongArray((w + 1) * (h + 1))
        for (y in 0 until h) {
            var row = 0L
            for (x in 0 until w) { row += v[y * w + x]; sum[(y + 1) * (w + 1) + x + 1] = sum[y * (w + 1) + x + 1] + row }
        }
        val out = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val x0 = max(0, x - rad); val y0 = max(0, y - rad); val x1 = min(w, x + rad + 1); val y1 = min(h, y + rad + 1)
            val s = sum[y1 * (w + 1) + x1] - sum[y0 * (w + 1) + x1] - sum[y1 * (w + 1) + x0] + sum[y0 * (w + 1) + x0]
            out[y * w + x] = (s / ((x1 - x0) * (y1 - y0))).toInt()
        }
        return out
    }

    /** Ink: clearly darker than the paper around it, or a coloured pen on plain paper. */
    private fun ink(p: Pixels): BooleanArray {
        val w = p.width; val h = p.height
        val gr = IntArray(w * h) { gray(p.argb[it]) }
        val bg = localMean(gr, w, h, max(4, max(w, h) / 22))
        return BooleanArray(w * h) { i ->
            val c = p.argb[i]
            bg[i] - gr[i] > max(14, bg[i] / 9) || (sat(c) > 0.38 && gr[i] < 235 && bg[i] - gr[i] > 4)
        }
    }

    /** What a page looks like: how much ink, how light and plain the paper is, how busy (texture). */
    internal data class PageStats(val ink: Double, val light: Int, val plain: Double, val busy: Double)

    internal fun pageStats(p: Pixels): PageStats? {
        val n = p.argb.size
        val w = p.width
        val inked = ink(p)
        // Paper: away from the lines (the pixels next to a line are not the paper's own texture).
        val near = BooleanArray(n) { i ->
            val x = i % w; val y = i / w
            var hit = false
            for (dy in -2..2) for (dx in -2..2) { val xx = x + dx; val yy = y + dy; if (xx in 0 until w && yy in 0 until p.height && inked[yy * w + xx]) hit = true }
            hit
        }
        val paper = p.argb.indices.filter { !near[it] }
        if (paper.size < n / 3) return null
        val light = paper.map { gray(p.argb[it]) }.sorted()[paper.size / 2]
        val plain = paper.map { sat(p.argb[it]) }.sorted()[paper.size / 2]
        // How much the paper itself varies: a photo has texture everywhere.
        val gr = IntArray(n) { gray(p.argb[it]) }
        val mean = localMean(gr, p.width, p.height, 2)
        val busy = paper.count { abs(gr[it] - mean[it]) > 10 } / paper.size.toDouble()
        return PageStats(inked.count { it } / n.toDouble(), light, plain, busy)
    }

    /** A page with a few lines on it: mostly plain, light paper and a little ink. */
    internal fun looksLikeDrawing(p: Pixels): Boolean {
        val s = pageStats(p) ?: return false
        return s.ink in 0.003..0.35 && s.light > 135 && s.plain < 0.25 && s.busy < 0.08
    }

    // ── a drawing ──────────────────────────────────────────────────────────────────────────────

    private class Part(val pixels: IntArray, val filled: BooleanArray, val stroke: BooleanArray, val bx: Int, val by: Int, val bw: Int, val bh: Int, val area: Int, val color: Int)

    private fun drawing(src: Pixels, norm: String): Made? {
        val p = shrink(src, TRACE_SIDE)
        val w = p.width; val h = p.height
        val raw = ink(p)
        // Close small gaps in the lines (a pen that skipped) by thickening them a pixel.
        val inked = BooleanArray(w * h) { i ->
            val x = i % w; val y = i / w
            raw[i] || (x > 0 && raw[i - 1]) || (x < w - 1 && raw[i + 1]) || (y > 0 && raw[i - w]) || (y < h - 1 && raw[i + w])
        }
        val minArea = max(10, w * h / 2000)
        val parts = mutableListOf<Part>()
        val seen = BooleanArray(w * h)
        val stack = IntArray(w * h)
        for (start in 0 until w * h) {
            if (!inked[start] || seen[start]) continue
            var top = 0; stack[top++] = start; seen[start] = true
            val list = ArrayList<Int>()
            var x0 = w; var y0 = h; var x1 = 0; var y1 = 0
            while (top > 0) {
                val i = stack[--top]; list += i
                val x = i % w; val y = i / w
                x0 = min(x0, x); x1 = max(x1, x); y0 = min(y0, y); y1 = max(y1, y)
                fun push(j: Int) { if (inked[j] && !seen[j]) { seen[j] = true; stack[top++] = j } }
                if (x > 0) push(i - 1); if (x < w - 1) push(i + 1); if (y > 0) push(i - w); if (y < h - 1) push(i + w)
            }
            if (list.size < minArea) continue
            // Fill what the lines enclose: flood the outside from the edge of the box.
            val bw = x1 - x0 + 3; val bh = y1 - y0 + 3
            val mine = BooleanArray(bw * bh)
            for (i in list) mine[(i / w - y0 + 1) * bw + (i % w - x0 + 1)] = true
            val outside = BooleanArray(bw * bh)
            val todo = IntArray(bw * bh)
            var t = 0; todo[t++] = 0; outside[0] = true
            while (t > 0) {
                val i = todo[--t]; val x = i % bw; val y = i / bw
                fun go(j: Int) { if (!mine[j] && !outside[j]) { outside[j] = true; todo[t++] = j } }
                if (x > 0) go(i - 1); if (x < bw - 1) go(i + 1); if (y > 0) go(i - bw); if (y < bh - 1) go(i + bw)
            }
            var filled = BooleanArray(bw * bh) { !outside[it] }
            var area = filled.count { it }
            // A frame around the whole page stays a frame, not a slab over everything in it.
            if (area > w * h * 0.55) { filled = mine; area = list.size }
            // The pen's colour from the middle of its lines (the edges blend into the paper).
            val core = list.sortedByDescending { sat(p.argb[it]) * 255 - gray(p.argb[it]) * 0.3 }.take(max(1, list.size * 2 / 5))
            var sr = 0L; var sg = 0L; var sb = 0L
            for (i in core) { val c = p.argb[i]; sr += r(c); sg += g(c); sb += b(c) }
            val n = core.size
            parts += Part(list.toIntArray(), filled, mine, x0 - 1, y0 - 1, bw, bh, area, (0xFF shl 24) or ((sr / n).toInt() shl 16) or ((sg / n).toInt() shl 8) or (sb / n).toInt())
        }
        if (parts.isEmpty()) return null
        val kept = parts.sortedByDescending { it.area }.take(MAX_SHAPES)
        val scale = SPAN / max(w, h)
        fun sx(x: Double) = ((x - w / 2.0) * scale).round3()
        fun sy(y: Double) = ((h / 2.0 - y) * scale).round3()
        fun inside(q: Part, x: Int, y: Int): Boolean {
            val lx = x - q.bx; val ly = y - q.by
            return lx in 0 until q.bw && ly in 0 until q.bh && q.filled[ly * q.bw + lx]
        }
        val wanted = Colors.find(norm)
        val objects = mutableListOf<Obj>()
        // The paper itself, a thin white board behind the drawing.
        objects += Obj(id = "kagit", shape = "box", pos = listOf(0.0, 0.0, -0.06), size = listOf((w * scale + 0.6).round3(), (h * scale + 0.6).round3(), 0.08), color = "#EEF1F4", group = "Kâğıt")
        kept.forEachIndexed { k, part ->
            val loops = traceLoops(part.filled, part.bw, part.bh)
            if (loops.isEmpty()) return@forEachIndexed
            val outer = loops.maxBy { abs(area(it)) }
            val holes = loops.filter { it !== outer && abs(area(it)) >= 4.0 }.take(30)
            fun flat(loop: List<Pair<Int, Int>>): List<Double> {
                val simple = simplify(loop)
                return simple.flatMap { (x, y) -> listOf(sx((x + part.bx).toDouble()), sy((y + part.by).toDouble())) }
            }
            val outline = flat(outer)
            if (outline.size < 6) return@forEachIndexed
            // In front of every shape it sits in (a window on a house).
            val first = part.pixels[0]
            val level = kept.count { it !== part && it.area > part.area && inside(it, first % w, first / w) }
            val frac = part.area / (w * h).toDouble()
            val depth = (0.35 + 0.9 * sqrt(frac)).coerceAtMost(1.1).round3()
            val color = wanted ?: tint(part.color, k)
            val z = level * 0.32 + depth / 2
            objects += Obj(
                id = "sekil-${k + 1}", shape = "extrude", pos = listOf(0.0, 0.0, z.round3()),
                size = listOf(depth), color = color, group = "Çizim", points = outline,
                holes = holes.map(::flat).filter { it.size >= 6 }.ifEmpty { null },
            )
            // A filled shape keeps the lines drawn in it (a door, the line under a roof) as a low ridge on its face.
            if (part.area > part.pixels.size * 1.25) {
                val lines = traceLoops(part.stroke, part.bw, part.bh)
                if (lines.isNotEmpty()) {
                    val lineOuter = lines.maxBy { abs(area(it)) }
                    val lineOutline = flat(lineOuter)
                    if (lineOutline.size >= 6) objects += Obj(
                        id = "cizgi-${k + 1}", shape = "extrude", pos = listOf(0.0, 0.0, (z + depth / 2 + 0.07).round3()),
                        size = listOf(0.14), color = darker(color), group = "Çizgiler", points = lineOutline,
                        holes = lines.filter { it !== lineOuter && abs(area(it)) >= 4.0 }.take(30).map(::flat).filter { it.size >= 6 }.ifEmpty { null },
                    )
                }
            }
        }
        val shapes = objects.count { it.group == "Çizim" }
        if (shapes <= 0) return null
        val scene = StudioScene(title = "Çiziminiz", light = "studio", animate = false, labels = false, objects = objects, source = "fotoğraftaki çizgileriniz · modelsiz")
        val said = if (shapes == 1) "Çiziminizi 3D'ye kaldırdım. Döndürüp bakabilirsiniz; \"mavi yap\" diyerek rengini değiştirebilirsiniz."
            else "Çiziminizdeki $shapes şekli 3D'ye kaldırdım. İç içe olanlar öne çıkıyor; döndürüp bakabilirsiniz."
        return Made(StudioScene.sanitize(scene), said, Kind.DRAWING, shapes)
    }

    private val palette = listOf("#38D6FF", "#FF9F43", "#3DDC97", "#FF7EB6", "#9D7CFF", "#FFD84D", "#3D8BFF", "#FF4D4D")

    private fun darker(hex: String): String {
        val v = hex.removePrefix("#").toInt(16)
        fun ch(sh: Int) = (((v shr sh) and 0xFF) * 0.55).roundToInt()
        return "#" + listOf(ch(16), ch(8), ch(0)).joinToString("") { it.toString(16).padStart(2, '0') }.uppercase()
    }

    /** A coloured pen keeps its colour (brightened); pencil and black ink get the Studio's colours. */
    private fun tint(c: Int, k: Int): String {
        if (sat(c) < 0.25) return palette[k % palette.size]
        val hi = max(r(c), max(g(c), b(c))).coerceAtLeast(1)
        val f = 225.0 / hi
        fun ch(v: Int) = (v * f).roundToInt().coerceIn(0, 255)
        return "#" + listOf(ch(r(c)), ch(g(c)), ch(b(c))).joinToString("") { it.toString(16).padStart(2, '0') }.uppercase()
    }

    /**
     * Every boundary of a mask as closed loops of pixel corners. Each pixel edge between the mask and
     * the outside is a step with the mask on its right; at a corner with two ways on, the tighter
     * (right) turn keeps diagonal neighbours apart.
     */
    internal fun traceLoops(mask: BooleanArray, w: Int, h: Int): List<List<Pair<Int, Int>>> {
        fun on(x: Int, y: Int) = x in 0 until w && y in 0 until h && mask[y * w + x]
        val out = HashMap<Long, MutableList<Long>>()
        fun key(x: Int, y: Int) = x.toLong() * 100_000 + y
        fun add(ax: Int, ay: Int, bx: Int, by: Int) { out.getOrPut(key(ax, ay)) { mutableListOf() } += key(bx, by) }
        for (y in 0 until h) for (x in 0 until w) {
            if (!mask[y * w + x]) continue
            if (!on(x, y - 1)) add(x, y, x + 1, y)
            if (!on(x + 1, y)) add(x + 1, y, x + 1, y + 1)
            if (!on(x, y + 1)) add(x + 1, y + 1, x, y + 1)
            if (!on(x - 1, y)) add(x, y + 1, x, y)
        }
        fun xy(k: Long) = Pair((k / 100_000).toInt(), (k % 100_000).toInt())
        val loops = mutableListOf<List<Pair<Int, Int>>>()
        while (out.isNotEmpty()) {
            val startKey = out.keys.first()
            val loop = mutableListOf<Pair<Int, Int>>()
            var cur = startKey
            var hx = 0; var hy = 0
            var guard = 0
            while (guard++ < 1_000_000) {
                val nexts = out[cur] ?: break
                val (cx, cy) = xy(cur)
                // Prefer the right turn, then straight on, then left.
                val pick = if (nexts.size == 1) nexts[0] else {
                    val right = Pair(-hy, hx)
                    nexts.firstOrNull { val (nx, ny) = xy(it); Pair(nx - cx, ny - cy) == right }
                        ?: nexts.firstOrNull { val (nx, ny) = xy(it); nx - cx == hx && ny - cy == hy }
                        ?: nexts[0]
                }
                nexts.remove(pick); if (nexts.isEmpty()) out.remove(cur)
                loop += Pair(cx, cy)
                val (nx, ny) = xy(pick)
                hx = nx - cx; hy = ny - cy
                cur = pick
                if (cur == startKey) break
            }
            if (loop.size >= 4) loops += loop
        }
        return loops
    }

    /** Twice the signed area of a closed loop (shoelace). */
    private fun area(loop: List<Pair<Int, Int>>): Double {
        var s = 0.0
        for (i in loop.indices) { val (x0, y0) = loop[i]; val (x1, y1) = loop[(i + 1) % loop.size]; s += x0.toDouble() * y1 - x1.toDouble() * y0 }
        return s / 2
    }

    /** The staircase of pixel corners as a few straight edges (Douglas–Peucker), at most [MAX_POINTS]. */
    internal fun simplify(loop: List<Pair<Int, Int>>): List<Pair<Int, Int>> {
        // Only the corners where the direction changes.
        val corners = loop.indices.filter { i ->
            val (ax, ay) = loop[(i - 1 + loop.size) % loop.size]; val (bx, by) = loop[i]; val (cx, cy) = loop[(i + 1) % loop.size]
            (bx - ax) * (cy - by) - (by - ay) * (cx - bx) != 0
        }.map { loop[it] }
        if (corners.size <= 4) return corners
        var eps = 1.1
        while (true) {
            val r = dpClosed(corners, eps)
            if (r.size <= MAX_POINTS || eps > 50) return r
            eps *= 1.6
        }
    }

    private fun dpClosed(pts: List<Pair<Int, Int>>, eps: Double): List<Pair<Int, Int>> {
        // Split the loop at its two farthest-apart points and simplify each half.
        val a = 0
        val b = pts.indices.maxBy { val dx = pts[it].first - pts[a].first; val dy = pts[it].second - pts[a].second; dx * dx + dy * dy }
        val first = dp(pts.subList(a, b + 1), eps)
        val second = dp(pts.subList(b, pts.size) + pts[a], eps)
        return first.dropLast(1) + second.dropLast(1)
    }

    private fun dp(pts: List<Pair<Int, Int>>, eps: Double): List<Pair<Int, Int>> {
        if (pts.size < 3) return pts
        val (ax, ay) = pts.first(); val (bx, by) = pts.last()
        val dx = (bx - ax).toDouble(); val dy = (by - ay).toDouble()
        val len = sqrt(dx * dx + dy * dy)
        var best = -1.0; var at = -1
        for (i in 1 until pts.size - 1) {
            val (px, py) = pts[i]
            val d = if (len < 1e-9) sqrt(((px - ax) * (px - ax) + (py - ay) * (py - ay)).toDouble()) else abs(dy * (px - ax) - dx * (py - ay)) / len
            if (d > best) { best = d; at = i }
        }
        if (best <= eps) return listOf(pts.first(), pts.last())
        return dp(pts.subList(0, at + 1), eps).dropLast(1) + dp(pts.subList(at, pts.size), eps)
    }

    // ── a photo ────────────────────────────────────────────────────────────────────────────────

    /**
     * A photo with its depth: stood up facing the viewer, near things forward. When the depth splits
     * clearly into a subject and what is behind it, the background is cut away and the subject stands
     * on its own (D65).
     */
    private fun photo3d(src: Pixels, d: DepthMap): Made {
        val p = shrink(src, DEPTH_SIDE)
        val w = p.width; val h = p.height
        // The depth at the picture's cells (nearest sample; the model's map has its own size).
        val raw = DoubleArray(w * h) { i ->
            val x = i % w; val y = i / w
            d.near[min(d.height - 1, y * d.height / h) * d.width + min(d.width - 1, x * d.width / w)].toDouble()
        }
        val sorted = raw.sorted()
        // The nearest 0.5 % may be noise; more than that would flatten the top of a small subject.
        val lo = sorted[(sorted.size * 0.02).toInt()]; val hi = sorted[min(sorted.size - 1, (sorted.size * 0.995).toInt())]
        val span = (hi - lo).coerceAtLeast(1e-6)
        val v = DoubleArray(w * h) { ((raw[it] - lo) / span).coerceIn(0.0, 1.0) }
        // Otsu on the nearness: a clear gap between the subject and the background.
        val bins = IntArray(64); for (x in v) bins[min(63, (x * 64).toInt())]++
        var best = -1.0; var cutAt = 0; var cutEnd = 0; var between = 0.0
        val total = v.size.toDouble(); val mAll = bins.indices.sumOf { it * bins[it].toDouble() } / total
        var wB = 0.0; var mB = 0.0
        var all = 0.0
        for (t in 0 until 63) {
            wB += bins[t]; mB += t * bins[t].toDouble()
            if (wB == 0.0 || wB == total) continue
            val wF = total - wB
            val m0 = mB / wB; val m1 = (mAll * total - mB) / wF
            val b = wB * wF * (m0 - m1) * (m0 - m1)
            if (b > best * (1 + 1e-9)) { best = b; cutAt = t; cutEnd = t } else if (b >= best * (1 - 1e-9)) cutEnd = t
        }
        for (i in bins.indices) all += bins[i] * (i - mAll) * (i - mAll)
        between = if (all > 0) best / (total * all) else 0.0
        // Empty bins between the two groups score the same: the split goes in the middle of that gap.
        val threshold = ((cutAt + cutEnd) / 2.0 + 1) / 64.0
        val front = v.count { it >= threshold } / total
        // A real gap, not just a slope (an even spread scores 0.75): few cells near the split.
        val gap = v.count { abs(it - threshold) < 0.08 } / total
        val cut = between > 0.8 && gap < 0.1 && front in 0.08..0.85
        // The subject, one cell in from its edge: the rim mixes the subject's colour with the background's.
        fun front(x: Int, y: Int) = x !in 0 until w || y !in 0 until h || v[y * w + x] >= threshold
        val keep = BooleanArray(w * h) { i ->
            val x = i % w; val y = i / w
            !cut || (front(x, y) && front(x - 1, y) && front(x + 1, y) && front(x, y - 1) && front(x, y + 1))
        }
        val heights = buildString {
            for (i in v.indices) append(
                if (!keep[i]) LEVELS[0]
                else LEVELS[1 + ((if (cut) (v[i] - threshold) / (1 - threshold).coerceAtLeast(1e-6) else v[i]).coerceIn(0.0, 1.0) * (LEVELS.length - 2)).roundToInt()],
            )
        }
        val tints = buildString { for (c in p.argb) for (ch in listOf(r(c), g(c), b(c))) append(ch.toString(16).padStart(2, '0')) }.uppercase()
        val width = 10.0
        val obj = Obj(
            id = "derinlik", shape = "relief", size = listOf(width, if (cut) 2.6 else 3.2), rot = listOf(90.0, 0.0, 0.0),
            color = "#C8D0D8", group = "Fotoğraf", cols = w, heights = heights, tints = tints, cut = cut,
        )
        val tall = width * (h - 1) / max(1, w - 1)
        val top = obj.size[1]
        // Framed on what is shown: the whole photo, or only the subject when the rest is cut away.
        val shown = keep.indices.filter { keep[it] }.ifEmpty { keep.indices.toList() }
        val x0 = shown.minOf { it % w }; val x1 = shown.maxOf { it % w }; val y0 = shown.minOf { it / w }; val y1 = shown.maxOf { it / w }
        fun wx(c: Double) = -width / 2 + width * c / max(1, w - 1)
        fun wy(r: Double) = tall / 2 - tall * r / max(1, h - 1)
        val cx = wx((x0 + x1) / 2.0); val cy = wy((y0 + y1) / 2.0)
        val extent = max(width * (x1 - x0) / max(1, w - 1), tall * (y1 - y0) / max(1, h - 1)).coerceAtLeast(2.0)
        val scene = StudioScene(
            title = "Fotoğraftan 3D", light = "studio", animate = false, labels = false, objects = listOf(obj),
            camera = listOf(cx.round3(), (cy + extent * 0.15).round3(), (top + extent * 1.35).round3()), target = listOf(cx.round3(), cy.round3(), (top * 0.4).round3()),
            source = "fotoğrafınız · derinlik modeli",
        )
        val said = if (cut) "Fotoğrafı derinlik modeliyle 3D'ye çevirdim: öndekini arka plandan ayırdım, yakın yerler öne çıkıyor. Döndürüp yandan bakabilirsiniz."
            else "Fotoğrafı derinlik modeliyle 3D'ye çevirdim: yakın yerler öne çıkıyor. Döndürüp yandan bakabilirsiniz."
        return Made(StudioScene.sanitize(scene), said, Kind.DEPTH, 1)
    }

    private fun relief(src: Pixels): Made {
        val p = shrink(src, RELIEF_SIDE)
        val w = p.width; val h = p.height
        val raw = DoubleArray(w * h) { gray(p.argb[it]).toDouble() }
        // A light blur: the relief should show shapes, not grain.
        val v = DoubleArray(w * h) { i ->
            val x = i % w; val y = i / w
            var s = 0.0; var n = 0
            for (yy in max(0, y - 1)..min(h - 1, y + 1)) for (xx in max(0, x - 1)..min(w - 1, x + 1)) { s += raw[yy * w + xx]; n++ }
            s / n
        }
        // The subject rises: if the edges of the photo are brighter than its middle, darker is higher.
        val edge = v.indices.filter { val x = it % w; val y = it / w; x < w / 8 || x >= w - w / 8 || y < h / 8 || y >= h - h / 8 }.map { v[it] }.average()
        val middle = v.indices.filter { val x = it % w; val y = it / w; x in w / 4 until w - w / 4 && y in h / 4 until h - h / 4 }.map { v[it] }.average()
        val invert = edge > middle + 6
        val hv = DoubleArray(w * h) { if (invert) 255 - v[it] else v[it] }
        val sorted = hv.sorted()
        val lo = sorted[(sorted.size * 0.02).toInt()]; val hi = sorted[min(sorted.size - 1, (sorted.size * 0.98).toInt())]
        val span = (hi - lo).coerceAtLeast(1.0)
        val heights = buildString { for (x in hv) append(LEVELS[(((x - lo) / span).coerceIn(0.0, 1.0) * (LEVELS.length - 1)).roundToInt()]) }
        val tints = buildString { for (c in p.argb) for (ch in listOf(r(c), g(c), b(c))) append(ch.toString(16).padStart(2, '0')) }.uppercase()
        val width = 10.0
        val obj = Obj(id = "kabartma", shape = "relief", size = listOf(width, 1.6), color = "#C8D0D8", group = "Kabartma", cols = w, heights = heights, tints = tints)
        val depth = width * (h - 1) / max(1, w - 1)
        val scene = StudioScene(
            title = "Fotoğraftan kabartma", light = "studio", animate = false, labels = false, objects = listOf(obj),
            camera = listOf(0.0, (width * 0.75).round3(), (depth * 0.5 + width * 0.6).round3()), target = listOf(0.0, 0.3, 0.0),
            source = "fotoğrafınız · modelsiz kabartma",
        )
        return Made(StudioScene.sanitize(scene), "Fotoğrafı 3D kabartmaya çevirdim: aydınlık yerler yükseliyor, renkler fotoğraftan. Görebilen bir model kurulursa içindekileri tanıyıp ayrı ayrı da çizebilirim.", Kind.RELIEF, 1)
    }

    private fun Double.round3() = (this * 1000).roundToInt() / 1000.0
}
