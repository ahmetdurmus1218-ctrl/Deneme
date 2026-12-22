package io.github.ahmetdurmus1218.jarvis.core.map

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin

/**
 * What part of the world is on the screen. [x], [y]: the middle in 0..1 of the world; [zoom]: as on every web map
 * (256 dp per tile); [turn]: the compass direction that is up; [low]: how far below the middle the point sits (0..1 of
 * the height, when driving the car stands low so more of the road ahead is seen).
 */
data class MapView(val x: Double, val y: Double, val zoom: Double, val turn: Double = 0.0, val width: Float, val height: Float, val density: Float, val low: Float = 0f) {
    /** Pixels for the whole world. */
    val scale: Double get() = 256.0 * density * 2.0.pow(zoom)
    val center: LatLon get() = LatLon(Geo.lat(y), Geo.lon(x))
    private val c = cos(turn * PI / 180); private val s = sin(turn * PI / 180)
    private val midY = height * (0.5f + low)

    fun screenX(wx: Double, wy: Double): Float { val dx = (wx - x) * scale; val dy = (wy - y) * scale; return (width / 2 + dx * c + dy * s).toFloat() }
    fun screenY(wx: Double, wy: Double): Float { val dx = (wx - x) * scale; val dy = (wy - y) * scale; return (midY - dx * s + dy * c).toFloat() }
    fun screen(p: LatLon): Pair<Float, Float> { val wx = Geo.x(p.lon); val wy = Geo.y(p.lat); return screenX(wx, wy) to screenY(wx, wy) }

    fun worldX(sx: Float, sy: Float): Double { val dx = (sx - width / 2.0) / scale; val dy = (sy - midY) / scale; return x + dx * c - dy * s }
    fun worldY(sx: Float, sy: Float): Double { val dx = (sx - width / 2.0) / scale; val dy = (sy - midY) / scale; return y + dx * s + dy * c }
    fun at(sx: Float, sy: Float): LatLon = LatLon(Geo.lat(worldY(sx, sy)), Geo.lon(worldX(sx, sy)))

    /** The view with the point under the finger moved by [dx], [dy], zoomed [by] times and turned around it. */
    fun moved(sx: Float, sy: Float, dx: Float, dy: Float, by: Double = 1.0, turned: Double = 0.0): MapView {
        val wx = worldX(sx, sy); val wy = worldY(sx, sy)
        val next = copy(zoom = (zoom + ln(by) / ln(2.0)).coerceIn(MIN_ZOOM, MAX_ZOOM), turn = ((turn + turned) % 360 + 360) % 360)
        val nx = next.worldX(sx + dx, sy + dy); val ny = next.worldY(sx + dx, sy + dy)
        return next.copy(x = (next.x + wx - nx).coerceIn(0.0, 1.0), y = (next.y + wy - ny).coerceIn(0.0, 1.0))
    }

    fun on(p: LatLon, zoom: Double = this.zoom, turn: Double = this.turn, low: Float = this.low) = copy(x = Geo.x(p.lon), y = Geo.y(p.lat), zoom = zoom.coerceIn(MIN_ZOOM, MAX_ZOOM), turn = turn, low = low)

    /** The view that shows all of [points] (lat, lon in millionths), with room at the edges for the panels. */
    fun fitting(points: IntArray, left: Float = 0f, top: Float = 0f, right: Float = 0f, bottom: Float = 0f): MapView {
        var x0 = 1.0; var x1 = 0.0; var y0 = 1.0; var y1 = 0.0
        for (i in points.indices step 2) { val px = Geo.x(points[i + 1] / 1e6); val py = Geo.y(points[i] / 1e6); x0 = minOf(x0, px); x1 = maxOf(x1, px); y0 = minOf(y0, py); y1 = maxOf(y1, py) }
        val w = (width - left - right).coerceAtLeast(80f) * 0.86; val h = (height - top - bottom).coerceAtLeast(80f) * 0.86
        val z = minOf(ln(w / (256.0 * density * (x1 - x0).coerceAtLeast(1e-9))), ln(h / (256.0 * density * (y1 - y0).coerceAtLeast(1e-9)))) / ln(2.0)
        val v = copy(x = (x0 + x1) / 2, y = (y0 + y1) / 2, zoom = z.coerceIn(MIN_ZOOM, 17.0), turn = 0.0, low = 0f)
        return v.copy(x = v.x - (left - right) / 2 / v.scale, y = v.y - (top - bottom) / 2 / v.scale)
    }

    /** Metres per dp at the middle of the screen, for the scale bar. */
    val metersPerDp: Double get() = 40_075_016.7 * cos(center.lat * PI / 180) / (256.0 * 2.0.pow(zoom))

    companion object { const val MIN_ZOOM = 4.5; const val MAX_ZOOM = 19.5 }
}
