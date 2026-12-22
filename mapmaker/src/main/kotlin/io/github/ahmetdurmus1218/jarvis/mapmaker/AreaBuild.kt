package io.github.ahmetdurmus1218.jarvis.mapmaker

import io.github.ahmetdurmus1218.jarvis.core.map.MapSink
import kotlin.math.roundToInt

/** The borders of provinces (4), districts (6) and quarters (8 and finer), and which of them a spot lies in. */
class AreaBuild(osm: Osm) {
    /** Rings as lon, lat in millionths of a degree. */
    class Area(val level: Int, val name: String, val rings: List<Line>) {
        val west = rings.minOf { r -> r.indices.filter { it and 1 == 0 }.minOf { r[it] } }
        val east = rings.maxOf { r -> r.indices.filter { it and 1 == 0 }.maxOf { r[it] } }
        val south = rings.minOf { r -> r.indices.filter { it and 1 == 1 }.minOf { r[it] } }
        val north = rings.maxOf { r -> r.indices.filter { it and 1 == 1 }.maxOf { r[it] } }
        val size: Double get() = (east - west) * (north - south)
        fun has(x: Double, y: Double) = x in west..east && y in south..north && rings.count { Shapes.inside(it, x, y) } and 1 == 1
    }

    val areas: List<Area>
    /** The most important border each way is part of. */
    val borderLevel = HashMap<Int, Int>()
    private val grid = HashMap<Long, ArrayList<Area>>()

    init {
        val list = ArrayList<Area>()
        for (r in osm.relations) {
            if (!r.tags.has("boundary", "administrative")) continue
            val level = r.tags["admin_level"]?.toIntOrNull() ?: continue
            val parts = ArrayList<IntArray>()
            for (i in r.refs.indices) if (r.types[i].toInt() == 1) {
                val w = osm.wayIndex(r.refs[i])
                if (w < 0) continue
                if (level in listOf(2, 4, 6)) borderLevel.merge(w, level, ::minOf)
                if (r.roles[i] != "inner_way") parts += osm.line(w)
            }
            val name = r.tags["name:tr"] ?: r.tags["name"] ?: continue
            if (level !in 4..10 || level == 5 || level == 7) continue
            val rings = Shapes.rings(parts).map { ring -> Shapes.simplify(DoubleArray(ring.size * 2) { if (it and 1 == 0) osm.lon[ring[it / 2]] / 10.0 else osm.lat[ring[it / 2]] / 10.0 }, if (level == 4) 60.0 else 25.0) }.filter { it.size >= 8 }
            if (rings.isNotEmpty()) list += Area(level, name, rings)
        }
        areas = list.sortedBy { it.level }
        for (a in areas) for (y in cell(a.south)..cell(a.north)) for (x in cell(a.west)..cell(a.east)) grid.getOrPut(y shl 32 or (x and 0xffffffffL)) { ArrayList() } += a
    }
    private fun cell(v: Double): Long = Math.floor(v / 50_000).toLong()

    class Where(val province: String, val district: String, val quarter: String) {
        val text: String get() = listOf(quarter, district, province).filter { it.isNotEmpty() }.distinct().joinToString(", ")
        val above: String get() = listOf(district, province).filter { it.isNotEmpty() }.distinct().joinToString(", ")
    }

    fun where(lonE6: Double, latE6: Double): Where {
        var p = ""; var d = ""; var q = ""
        for (a in grid[cell(latE6) shl 32 or (cell(lonE6) and 0xffffffffL)] ?: return Where("", "", "")) if (a.has(lonE6, latE6)) when { a.level == 4 -> p = a.name; a.level == 6 -> d = a.name; else -> q = a.name }
        return Where(p, d, clean(q))
    }

    fun write(texts: TextPool, index: MapSink, data: MapSink) {
        for (a in areas) {
            val from = data.size
            data.uint(a.rings.size)
            for (r in a.rings) {
                // The last point repeats the first; it is not stored.
                val n = r.size / 2 - 1
                data.uint(n)
                var y = 0; var x = 0
                for (i in 0 until n) { val ny = r[i * 2 + 1].roundToInt(); val nx = r[i * 2].roundToInt(); data.sint(ny - y); data.sint(nx - x); y = ny; x = nx }
            }
            index.i32(a.level); index.i32(texts.add(if (a.level >= 8) clean(a.name) else a.name))
            index.i32(a.west.toInt()); index.i32(a.south.toInt()); index.i32(a.east.toInt() + 1); index.i32(a.north.toInt() + 1)
            index.i32(from); index.i32(data.size - from)
        }
    }

    companion object {
        /** "Caferağa Mahallesi" and "Caferağa Mah." are "Caferağa" in an address. */
        fun clean(n: String) = n.replace(Regex(" (Mahallesi|Mah\\.?|Mh\\.?)$"), "")
    }
}
