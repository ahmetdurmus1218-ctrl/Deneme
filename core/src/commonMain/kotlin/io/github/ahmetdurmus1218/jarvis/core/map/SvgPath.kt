package io.github.ahmetdurmus1218.jarvis.core.map

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Turns the outline of an icon (SVG path text) into plain closed lines. */
object SvgPath {
    fun rings(d: String): List<FloatArray> {
        val out = ArrayList<FloatArray>()
        var cur = ArrayList<Float>()
        var i = 0
        var x = 0.0; var y = 0.0; var sx = 0.0; var sy = 0.0
        var cx = 0.0; var cy = 0.0 // last control point
        var last = ' '
        fun space() { while (i < d.length && (d[i] == ' ' || d[i] == ',')) i++ }
        fun num(): Double {
            space()
            val from = i
            if (i < d.length && (d[i] == '-' || d[i] == '+')) i++
            var dot = false
            while (i < d.length && (d[i].isDigit() || d[i] == '.' && !dot)) { if (d[i] == '.') dot = true; i++ }
            if (i < d.length && d[i] == 'e') { i++; if (d[i] == '-') i++; while (i < d.length && d[i].isDigit()) i++ }
            return d.substring(from, i).toDouble()
        }
        fun flag(): Boolean { space(); return d[i++] == '1' }

        fun to(nx: Double, ny: Double) { x = nx; y = ny; cur.add(nx.toFloat()); cur.add(ny.toFloat()) }
        fun end() { if (cur.size >= 6) out += cur.toFloatArray(); cur = ArrayList() }
        fun cubic(x1: Double, y1: Double, x2: Double, y2: Double, ex: Double, ey: Double) {
            val x0 = x; val y0 = y
            for (k in 1..8) { val t = k / 8.0; val u = 1 - t; to(u * u * u * x0 + 3 * u * u * t * x1 + 3 * u * t * t * x2 + t * t * t * ex, u * u * u * y0 + 3 * u * u * t * y1 + 3 * u * t * t * y2 + t * t * t * ey) }
            cx = x2; cy = y2
        }
        fun arc(rx0: Double, ry0: Double, turn: Double, large: Boolean, sweep: Boolean, ex: Double, ey: Double) {
            if (rx0 == 0.0 || ry0 == 0.0 || (ex == x && ey == y)) { to(ex, ey); return }
            var rx = abs(rx0); var ry = abs(ry0)
            val f = turn * PI / 180; val c = cos(f); val s = sin(f)
            val dx = (x - ex) / 2; val dy = (y - ey) / 2
            val px = c * dx + s * dy; val py = -s * dx + c * dy
            val l = px * px / (rx * rx) + py * py / (ry * ry)
            if (l > 1) { rx *= sqrt(l); ry *= sqrt(l) }
            val q = ((rx * rx * ry * ry - rx * rx * py * py - ry * ry * px * px) / (rx * rx * py * py + ry * ry * px * px)).coerceAtLeast(0.0)
            val k = (if (large == sweep) -1 else 1) * sqrt(q)
            val ux = k * rx * py / ry; val uy = -k * ry * px / rx
            val mx = c * ux - s * uy + (x + ex) / 2; val my = s * ux + c * uy + (y + ey) / 2
            fun angle(ax: Double, ay: Double, bx: Double, by: Double): Double {
                val a = acos(((ax * bx + ay * by) / sqrt((ax * ax + ay * ay) * (bx * bx + by * by))).coerceIn(-1.0, 1.0))
                return if (ax * by - ay * bx < 0) -a else a
            }
            val a0 = angle(1.0, 0.0, (px - ux) / rx, (py - uy) / ry)
            var da = angle((px - ux) / rx, (py - uy) / ry, (-px - ux) / rx, (-py - uy) / ry)
            if (!sweep && da > 0) da -= 2 * PI
            if (sweep && da < 0) da += 2 * PI
            val n = (abs(da) / (PI / 8)).toInt() + 1
            for (j in 1..n) { val a = a0 + da * j / n; to(mx + c * rx * cos(a) - s * ry * sin(a), my + s * rx * cos(a) + c * ry * sin(a)) }
        }
        while (true) {
            space()
            if (i >= d.length) break
            val op = if (d[i].isLetter()) d[i++] else if (last == 'M') 'L' else if (last == 'm') 'l' else last
            val rel = op.isLowerCase()
            val bx = if (rel) x else 0.0; val by = if (rel) y else 0.0
            when (op.uppercaseChar()) {
                'M' -> { end(); val nx = bx + num(); val ny = by + num(); sx = nx; sy = ny; to(nx, ny) }
                'L' -> to(bx + num(), by + num())
                'H' -> to(bx + num(), y)
                'V' -> to(x, by + num())
                'C' -> cubic(bx + num(), by + num(), bx + num(), by + num(), bx + num(), by + num())
                'S' -> { val smooth = last.uppercaseChar() in "CS"; val x1 = if (smooth) 2 * x - cx else x; val y1 = if (smooth) 2 * y - cy else y; cubic(x1, y1, bx + num(), by + num(), bx + num(), by + num()) }
                'Q' -> { val qx = bx + num(); val qy = by + num(); val ex = bx + num(); val ey = by + num(); cubic(x + 2 * (qx - x) / 3, y + 2 * (qy - y) / 3, ex + 2 * (qx - ex) / 3, ey + 2 * (qy - ey) / 3, ex, ey); cx = qx; cy = qy }
                'T' -> { val smooth = last.uppercaseChar() in "QT"; val qx = if (smooth) 2 * x - cx else x; val qy = if (smooth) 2 * y - cy else y; val ex = bx + num(); val ey = by + num(); cubic(x + 2 * (qx - x) / 3, y + 2 * (qy - y) / 3, ex + 2 * (qx - ex) / 3, ey + 2 * (qy - ey) / 3, ex, ey); cx = qx; cy = qy }
                'A' -> { val rx = num(); val ry = num(); val t = num(); val l = flag(); val s = flag(); arc(rx, ry, t, l, s, bx + num(), by + num()) }
                'Z' -> { end(); x = sx; y = sy; cur.add(sx.toFloat()); cur.add(sy.toFloat()) }
            }
            last = op
        }
        end()
        return out
    }
}
