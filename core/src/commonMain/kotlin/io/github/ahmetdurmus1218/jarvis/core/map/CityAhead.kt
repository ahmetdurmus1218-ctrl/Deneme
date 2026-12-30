package io.github.ahmetdurmus1218.jarvis.core.map

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot

/**
 * The last stretch of a way with the real streets and buildings beside it, in metres around its middle, for the flight
 * over it (D162). Places and outlines come from the map file. It holds no building heights: [Block.tall] is only a
 * likeness, and the screen says so.
 */
class CityAhead(
    /** x (east), y (north), x, y … */
    val way: FloatArray,
    val blocks: List<Block>,
    val streets: List<Street>,
    val water: List<FloatArray>,
    val green: List<FloatArray>,
    /** The length of [way] in metres, and whether it is the whole way. */
    val meters: Double,
    val whole: Boolean,
) {
    class Block(val outline: FloatArray, val x: Float, val y: Float, val tall: Float)
    class Street(val line: FloatArray, val rank: Int)

    companion object {
        /** How much of the way is flown over, how far to the side buildings are taken, and how many at most. */
        const val STRETCH = 900.0
        private const val SIDE = 190f
        private const val FAR = 420f
        private const val MOST = 340

        fun of(map: RickMap, route: Route): CityAhead? {
            if (route.points < 2 || route.meters < 20) return null
            val from = (route.meters - STRETCH).coerceAtLeast(0.0)
            val pts = ArrayList<LatLon>()
            pts += route.at(from)
            for (i in 0 until route.points) if (route.along[i] > from + 1) pts += route.point(i)
            if (pts.size < 2) return null
            val mid = LatLon((pts.minOf { it.lat } + pts.maxOf { it.lat }) / 2, (pts.minOf { it.lon } + pts.maxOf { it.lon }) / 2)
            val cx = Geo.x(mid.lon); val cy = Geo.y(mid.lat)
            val m = 2 * PI * Geo.EARTH_M * cos(mid.lat * PI / 180) // metres per world
            val way = FloatArray(pts.size * 2) { i -> val p = pts[i / 2]; if (i % 2 == 0) ((Geo.x(p.lon) - cx) * m).toFloat() else (-(Geo.y(p.lat) - cy) * m).toFloat() }
            var x0 = Float.MAX_VALUE; var y0 = Float.MAX_VALUE; var x1 = -Float.MAX_VALUE; var y1 = -Float.MAX_VALUE
            for (i in way.indices step 2) { x0 = minOf(x0, way[i]); x1 = maxOf(x1, way[i]); y0 = minOf(y0, way[i + 1]); y1 = maxOf(y1, way[i + 1]) }

            val z = map.tiles.levelFor(18.0); val n = 1 shl z
            val blocks = ArrayList<Pair<Float, Block>>(); val streets = ArrayList<Street>(); val water = ArrayList<FloatArray>(); val green = ArrayList<FloatArray>()
            val tx0 = ((cx + (x0 - FAR) / m) * n).toInt(); val tx1 = ((cx + (x1 + FAR) / m) * n).toInt()
            val ty0 = ((cy - (y1 + FAR) / m) * n).toInt(); val ty1 = ((cy - (y0 - FAR) / m) * n).toInt()
            for (ty in ty0..ty1) for (tx in tx0..tx1) {
                val t = map.tiles.tile(z, tx, ty) ?: continue
                fun here(r: IntArray) = FloatArray(r.size) { i ->
                    if (i % 2 == 0) (((tx + r[i].toDouble() / t.extent) / n - cx) * m).toFloat() else (-((ty + r[i].toDouble() / t.extent) / n - cy) * m).toFloat()
                }
                for (d in t.things) when (d.kind) {
                    DrawKind.BUILDING -> {
                        val o = here(d.rings.firstOrNull() ?: continue).let(::open)
                        if (o.size < 6) continue
                        var sx = 0f; var sy = 0f
                        for (i in o.indices step 2) { sx += o[i]; sy += o[i + 1] }
                        sx /= o.size / 2; sy /= o.size / 2
                        val off = beside(way, sx, sy)
                        if (off < SIDE) blocks += off to Block(o, sx, sy, likeness(o))
                    }
                    DrawKind.ROAD -> if (d.flags and Flag.TUNNEL == 0) {
                        val l = here(d.rings.first())
                        if ((l.indices step 2).any { beside(way, l[it], l[it + 1]) < FAR }) streets += Street(l, (RoadClass.entries.getOrNull(d.detail)?.ordinal ?: 9))
                    }
                    DrawKind.WATER, DrawKind.SEA -> d.rings.firstOrNull()?.let { water += here(it) }
                    DrawKind.PARK, DrawKind.GRASS, DrawKind.FOREST -> d.rings.firstOrNull()?.let { green += here(it) }
                    else -> {}
                }
            }
            return CityAhead(way, blocks.sortedBy { it.first }.take(MOST).map { it.second }, streets, water.take(40), green.take(60), route.meters - from, from <= 0)
        }

        private fun open(o: FloatArray): FloatArray = if (o.size > 6 && abs(o[0] - o[o.size - 2]) < 0.05f && abs(o[1] - o[o.size - 1]) < 0.05f) o.copyOf(o.size - 2) else o

        /** Bigger outlines stand a little taller; the same building is always the same height. */
        private fun likeness(o: FloatArray): Float {
            var a = 0f
            for (i in o.indices step 2) { val j = (i + 2) % o.size; a += o[i] * o[j + 1] - o[j] * o[i + 1] }
            val area = abs(a) / 2
            val own = abs((o[0] * 7.13f + o[1] * 3.71f) % 1f)
            return (7f + 13f * (area / (area + 260f)) + 10f * own).coerceIn(6f, 30f)
        }

        /** How far a point is from the way. */
        internal fun beside(way: FloatArray, x: Float, y: Float): Float {
            var best = Float.MAX_VALUE
            for (i in 0 until way.size / 2 - 1) {
                val ax = way[i * 2]; val ay = way[i * 2 + 1]; val dx = way[i * 2 + 2] - ax; val dy = way[i * 2 + 3] - ay
                val l = dx * dx + dy * dy
                val t = if (l == 0f) 0f else (((x - ax) * dx + (y - ay) * dy) / l).coerceIn(0f, 1f)
                best = minOf(best, hypot(x - ax - dx * t, y - ay - dy * t))
            }
            return best
        }
    }
}
