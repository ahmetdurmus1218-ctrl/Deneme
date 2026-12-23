package io.github.ahmetdurmus1218.jarvis.core.map

import io.github.ahmetdurmus1218.jarvis.core.map.RickMap.Section

enum class DrawType { AREA, LINE, POINT }

/** What a drawn thing is. The order is part of the map file and also the order of drawing. */
enum class DrawKind(val type: DrawType) {
    TOWN_AREA(DrawType.AREA), INDUSTRY_AREA(DrawType.AREA), FARM(DrawType.AREA), GRASS(DrawType.AREA), FOREST(DrawType.AREA), PARK(DrawType.AREA), SAND(DrawType.AREA),
    ROCK(DrawType.AREA), CEMETERY(DrawType.AREA), SCHOOL_AREA(DrawType.AREA), HOSPITAL_AREA(DrawType.AREA), AIRPORT_AREA(DrawType.AREA), SEA(DrawType.AREA), WATER(DrawType.AREA),
    PITCH(DrawType.AREA), PARKING_AREA(DrawType.AREA), SQUARE(DrawType.AREA), RUNWAY_AREA(DrawType.AREA),
    STREAM(DrawType.LINE), RIVER(DrawType.LINE), BUILDING(DrawType.AREA), PIER(DrawType.LINE), RUNWAY(DrawType.LINE),
    DISTRICT_BORDER(DrawType.LINE), PROVINCE_BORDER(DrawType.LINE), COUNTRY_BORDER(DrawType.LINE),
    FERRY_LINE(DrawType.LINE), ROAD(DrawType.LINE), RAIL(DrawType.LINE), TRAM_LINE(DrawType.LINE), METRO_LINE(DrawType.LINE), CABLE_CAR(DrawType.LINE),
    PLACE(DrawType.POINT), POI(DrawType.POINT), AREA_NAME(DrawType.POINT),
}

/**
 * One thing in a tile. [detail]: the road class, the place kind or the area kind's name rank; [flags]: see [Flag].
 * [rings]: x, y, x, y … in tile units (0..[Tile.extent]); a line or a point has one.
 */
class Drawn(val kind: DrawKind, val detail: Int, val flags: Int, val name: Int, val rings: List<IntArray>)

object Flag {
    const val BRIDGE = 1
    const val TUNNEL = 2
    const val LINK = 4
    const val ONEWAY = 8
    const val REVERSE = 16
    const val PRIVATE = 32
    const val UNPAVED = 64
}

class Tile(val zoom: Int, val x: Int, val y: Int, val extent: Int, val things: List<Drawn>)

/** The drawing tiles: four stored zooms; what lies between is drawn from the next smaller one, enlarged. */
class MapTiles(private val map: RickMap) {
    private class Level(val zoom: Int, val extent: Int, val keys: IntArray, val from: Int)

    private val levels: List<Level>

    init {
        val n = map.int(Section.TILE_INDEX, 0)
        var at = 1
        val all = map.ints(Section.TILE_INDEX)
        levels = List(map.sane(n, 20)) {
            val zoom = map.int(Section.TILE_INDEX, at); val extent = map.int(Section.TILE_INDEX, at + 1); val count = map.sane(map.int(Section.TILE_INDEX, at + 2), (all - at - 3) / 2)
            val keys = IntArray(count) { i -> map.int(Section.TILE_INDEX, at + 3 + i) }
            Level(zoom, extent, keys, at + 3 + count).also { at += 3 + count * 2 }
        }
    }

    /** The stored zoom that serves a view at [zoom]. */
    fun levelFor(zoom: Double): Int = levels.lastOrNull { it.zoom <= zoom + 0.01 }?.zoom ?: levels.first().zoom

    fun tile(zoom: Int, x: Int, y: Int): Tile? {
        val l = levels.firstOrNull { it.zoom == zoom } ?: return null
        val i = l.keys.asList().binarySearch((x shl 16) or y)
        if (i < 0) return null
        val at = map.int(Section.TILE_INDEX, l.from + i)
        return map.varint(Section.TILES, at.toLong() and 0xffffffffL) { raw, p1 ->
            map.varint(Section.TILES, p1) { packed, p2 -> decode(zoom, x, y, l.extent, map.bytes.inflate(map.part(Section.TILES, p2.toInt(), packed), map.sane(raw, RickMap.MOST))) }
        }
    }

    fun text(ref: Int): String = map.text(ref)

    companion object {
        fun decode(zoom: Int, x: Int, y: Int, extent: Int, data: ByteArray): Tile {
            val c = MapCursor(data)
            val names = IntArray(c.count()) { c.uint() }
            val out = ArrayList<Drawn>()
            while (c.left) {
                val kind = DrawKind.entries[c.u8()]
                val detail = c.u8(); val flags = c.u8()
                val name = c.uint().let { if (it == 0) 0 else names[it - 1] }
                var px = 0; var py = 0
                val rings = List(if (kind.type == DrawType.AREA) c.count() else 1) {
                    val n = if (kind.type == DrawType.POINT) 1 else c.count(2)
                    val r = IntArray(n * 2)
                    for (i in 0 until n) { px += c.sint(); py += c.sint(); r[i * 2] = px; r[i * 2 + 1] = py }
                    r
                }
                out += Drawn(kind, detail, flags, name, rings)
            }
            return Tile(zoom, x, y, extent, out)
        }

        fun encode(things: List<Drawn>): ByteArray {
            val names = LinkedHashMap<Int, Int>()
            for (t in things) if (t.name != 0) names.getOrPut(t.name) { names.size + 1 }
            val s = MapSink(things.size * 24 + 16)
            s.uint(names.size); names.keys.forEach { s.uint(it) }
            for (t in things) {
                s.u8(t.kind.ordinal); s.u8(t.detail); s.u8(t.flags); s.uint(if (t.name == 0) 0 else names.getValue(t.name))
                if (t.kind.type == DrawType.AREA) s.uint(t.rings.size)
                var px = 0; var py = 0
                for (r in t.rings) {
                    if (t.kind.type != DrawType.POINT) s.uint(r.size / 2)
                    for (i in 0 until r.size / 2) { s.sint(r[i * 2] - px); s.sint(r[i * 2 + 1] - py); px = r[i * 2]; py = r[i * 2 + 1] }
                }
            }
            return s.toByteArray()
        }
    }
}
