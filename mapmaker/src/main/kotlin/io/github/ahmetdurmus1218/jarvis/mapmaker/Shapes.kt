package io.github.ahmetdurmus1218.jarvis.mapmaker

import java.io.DataInputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/** A ring or line as x, y, x, y … in any flat unit. */
typealias Line = DoubleArray

object Shapes {
    /** Joins the pieces of a border into closed rings; pieces that never close are left out. */
    fun rings(parts: List<IntArray>): List<IntArray> {
        val out = ArrayList<IntArray>()
        val open = ArrayList<IntArray>()
        for (p in parts) if (p.size >= 4 && p.first() == p.last()) out += p else if (p.size >= 2) open += p
        val at = HashMap<Int, MutableList<Int>>()
        open.forEachIndexed { i, p -> at.getOrPut(p.first()) { ArrayList() } += i; at.getOrPut(p.last()) { ArrayList() } += i }
        val used = BooleanArray(open.size)
        for (i in open.indices) {
            if (used[i]) continue
            used[i] = true
            val ring = Ints(64); open[i].forEach(ring::add)
            while (ring[0] != ring[ring.size - 1]) {
                val end = ring[ring.size - 1]
                val j = at[end]?.firstOrNull { !used[it] } ?: break
                used[j] = true
                val p = open[j]
                if (p.first() == end) for (k in 1 until p.size) ring.add(p[k]) else for (k in p.size - 2 downTo 0) ring.add(p[k])
            }
            if (ring.size >= 4 && ring[0] == ring[ring.size - 1]) out += ring.a.copyOf(ring.size)
        }
        return out
    }

    fun area(r: Line): Double {
        var s = 0.0; val n = r.size / 2
        for (i in 0 until n) { val j = (i + 1) % n; s += r[i * 2] * r[j * 2 + 1] - r[j * 2] * r[i * 2 + 1] }
        return s / 2
    }

    /** Drops points that lie closer than [d] to the line through their neighbours (Douglas–Peucker). */
    fun simplify(l: Line, d: Double): Line {
        val n = l.size / 2
        if (n < 3 || d <= 0) return l
        val keep = BooleanArray(n); keep[0] = true; keep[n - 1] = true
        val stack = ArrayDeque<Int>()
        // A closed ring has no ends: it is split at the point farthest from the first one.
        if (l[0] == l[n * 2 - 2] && l[1] == l[n * 2 - 1]) {
            var far = 0; var fd = -1.0
            for (i in 1 until n - 1) { val x = l[i * 2] - l[0]; val y = l[i * 2 + 1] - l[1]; val q = x * x + y * y; if (q > fd) { fd = q; far = i } }
            keep[far] = true; stack += listOf(0, far, far, n - 1)
        } else stack += listOf(0, n - 1)
        while (stack.isNotEmpty()) {
            val b = stack.removeLast(); val a = stack.removeLast()
            if (b - a < 2) continue
            val ax = l[a * 2]; val ay = l[a * 2 + 1]; val dx = l[b * 2] - ax; val dy = l[b * 2 + 1] - ay
            val len = dx * dx + dy * dy
            var best = -1; var bd = d * d
            for (i in a + 1 until b) {
                val px = l[i * 2] - ax; val py = l[i * 2 + 1] - ay
                val t = if (len == 0.0) 0.0 else ((px * dx + py * dy) / len).coerceIn(0.0, 1.0)
                val ex = px - t * dx; val ey = py - t * dy
                val q = ex * ex + ey * ey
                if (q > bd) { bd = q; best = i }
            }
            if (best >= 0) { keep[best] = true; stack += listOf(a, best, best, b) }
        }
        val out = DoubleArray(keep.count { it } * 2); var k = 0
        for (i in 0 until n) if (keep[i]) { out[k++] = l[i * 2]; out[k++] = l[i * 2 + 1] }
        return out
    }

    /** The part of a closed ring inside the box (Sutherland–Hodgman); empty when none. */
    fun clipRing(r: Line, x0: Double, y0: Double, x1: Double, y1: Double): Line {
        var cur = r
        for (side in 0..3) {
            val n = cur.size / 2
            if (n < 3) return DoubleArray(0)
            val out = Doubles(cur.size + 16)
            fun inside(x: Double, y: Double) = when (side) { 0 -> x >= x0; 1 -> x <= x1; 2 -> y >= y0; else -> y <= y1 }
            var px = cur[(n - 1) * 2]; var py = cur[(n - 1) * 2 + 1]; var pin = inside(px, py)
            for (i in 0 until n) {
                val x = cur[i * 2]; val y = cur[i * 2 + 1]; val inn = inside(x, y)
                if (inn != pin) {
                    val e = when (side) { 0 -> x0; 1 -> x1; 2 -> y0; else -> y1 }
                    if (side < 2) out.add(e, py + (y - py) * (e - px) / (x - px)) else out.add(px + (x - px) * (e - py) / (y - py), e)
                }
                if (inn) out.add(x, y)
                px = x; py = y; pin = inn
            }
            cur = out.toArray()
        }
        return if (cur.size < 6) DoubleArray(0) else cur
    }

    /** The parts of a line inside the box. */
    fun clipLine(l: Line, x0: Double, y0: Double, x1: Double, y1: Double): List<Line> {
        val out = ArrayList<Line>(); var cur = Doubles(l.size)
        val n = l.size / 2
        for (i in 0 until n - 1) {
            val ax = l[i * 2]; val ay = l[i * 2 + 1]; val dx = l[i * 2 + 2] - ax; val dy = l[i * 2 + 3] - ay
            var t0 = 0.0; var t1 = 1.0; var ok = true
            fun edge(p: Double, q: Double) { if (p == 0.0) { if (q < 0) ok = false } else { val r = q / p; if (p < 0) { if (r > t0) t0 = r } else if (r < t1) t1 = r } }
            edge(-dx, ax - x0); edge(dx, x1 - ax); edge(-dy, ay - y0); edge(dy, y1 - ay)
            if (!ok || t0 > t1) { if (cur.size >= 4) out += cur.toArray(); cur = Doubles(16); continue }
            if (cur.size == 0 || t0 > 0) { if (cur.size >= 4) out += cur.toArray(); cur = Doubles(16); cur.add(ax + t0 * dx, ay + t0 * dy) }
            cur.add(ax + t1 * dx, ay + t1 * dy)
            if (t1 < 1) { out += cur.toArray(); cur = Doubles(16) }
        }
        if (cur.size >= 4) out += cur.toArray()
        return out
    }

    /** A point surely inside the outer ring, near its middle, for a name or a place. */
    fun middle(r: Line): Pair<Double, Double> {
        val a = area(r); val n = r.size / 2
        var cx = 0.0; var cy = 0.0
        if (abs(a) > 1e-12) {
            for (i in 0 until n) { val j = (i + 1) % n; val c = r[i * 2] * r[j * 2 + 1] - r[j * 2] * r[i * 2 + 1]; cx += (r[i * 2] + r[j * 2]) * c; cy += (r[i * 2 + 1] + r[j * 2 + 1]) * c }
            cx /= 6 * a; cy /= 6 * a
            if (inside(r, cx, cy)) return cx to cy
        }
        // A bent shape: the middle of its widest cut at half height.
        val ys = (0 until n).map { r[it * 2 + 1] }
        val y = (ys.min() + ys.max()) / 2
        val xs = ArrayList<Double>()
        for (i in 0 until n) { val j = (i + 1) % n; val y1 = r[i * 2 + 1]; val y2 = r[j * 2 + 1]; if ((y1 > y) != (y2 > y)) xs += r[i * 2] + (r[j * 2] - r[i * 2]) * (y - y1) / (y2 - y1) }
        xs.sort()
        val k = (0 until xs.size / 2).maxByOrNull { xs[it * 2 + 1] - xs[it * 2] } ?: return r[0] to r[1]
        return (xs[k * 2] + xs[k * 2 + 1]) / 2 to y
    }

    fun inside(r: Line, x: Double, y: Double): Boolean {
        var odd = false; val n = r.size / 2; var j = n - 1
        for (i in 0 until n) {
            if ((r[i * 2 + 1] > y) != (r[j * 2 + 1] > y) && x < (r[j * 2] - r[i * 2]) * (y - r[i * 2 + 1]) / (r[j * 2 + 1] - r[i * 2 + 1]) + r[i * 2]) odd = !odd
            j = i
        }
        return odd
    }
}

class Doubles(start: Int) {
    private var a = DoubleArray(maxOf(start, 8)); var size = 0; private set
    fun add(x: Double, y: Double) {
        if (size >= 2 && a[size - 2] == x && a[size - 1] == y) return
        if (size + 2 > a.size) a = a.copyOf(a.size * 2)
        a[size++] = x; a[size++] = y
    }
    fun toArray(): DoubleArray = a.copyOf(size)
}

/** The sea, from osmdata.openstreetmap.de's water polygons (an ESRI shapefile): rings as lon, lat. */
object SeaFile {
    fun read(shp: File, west: Double, south: Double, east: Double, north: Double, use: (List<Line>) -> Unit) {
        DataInputStream(shp.inputStream().buffered(1 shl 20)).use { d ->
            d.readFully(ByteArray(100))
            while (true) {
                try { d.readInt() } catch (_: java.io.EOFException) { return }
                val b = ByteArray(d.readInt() * 2); d.readFully(b)
                val r = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
                if (r.getInt() != 5) continue
                val x0 = r.getDouble(); val y0 = r.getDouble(); val x1 = r.getDouble(); val y1 = r.getDouble()
                if (x1 < west || x0 > east || y1 < south || y0 > north) continue
                val parts = r.getInt(); val points = r.getInt()
                val at = IntArray(parts + 1) { if (it < parts) r.getInt() else points }
                use(List(parts) { p -> DoubleArray((at[p + 1] - at[p]) * 2) { r.getDouble(44 + parts * 4 + (at[p] * 2 + it) * 8) } })
            }
        }
    }
}
