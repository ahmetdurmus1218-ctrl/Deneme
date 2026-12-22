package io.github.ahmetdurmus1218.jarvis.mapmaker

import io.github.ahmetdurmus1218.jarvis.core.map.Attr
import io.github.ahmetdurmus1218.jarvis.core.map.DrawKind
import io.github.ahmetdurmus1218.jarvis.core.map.DrawType
import io.github.ahmetdurmus1218.jarvis.core.map.Drawn
import io.github.ahmetdurmus1218.jarvis.core.map.Flag
import io.github.ahmetdurmus1218.jarvis.core.map.Geo
import io.github.ahmetdurmus1218.jarvis.core.map.MapSink
import io.github.ahmetdurmus1218.jarvis.core.map.MapTiles
import io.github.ahmetdurmus1218.jarvis.core.map.PlaceKind
import io.github.ahmetdurmus1218.jarvis.core.map.RoadClass
import java.util.concurrent.ConcurrentHashMap
import java.util.stream.IntStream
import java.util.zip.Deflater
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/** Cuts everything that is drawn into tiles for a few zooms. */
class TileBuild(private val osm: Osm, private val areas: AreaBuild, private val places: PlaceBuild, private val texts: TextPool, private val log: (String) -> Unit = {}) {
    class Level(val zoom: Int, val extent: Int)

    /** x, y in 0..1 of the world. */
    private class Shape(val kind: DrawKind, val detail: Int, val flags: Int, val name: Int, val from: Int, val rings: List<Line>)

    private val sea = ArrayList<List<Line>>()
    fun sea(rings: List<Line>) { sea += rings.map { r -> DoubleArray(r.size) { if (it and 1 == 0) Geo.x(r[it]) else Geo.y(r[it]) } } }

    private fun project(nodes: IntArray): Line = DoubleArray(nodes.size * 2) { if (it and 1 == 0) Geo.x(osm.lon[nodes[it / 2]] / 1e7) else Geo.y(osm.lat[nodes[it / 2]] / 1e7) }

    private class AreaRule(val kind: DrawKind, val detail: Int = 0)

    private fun areaRule(t: Tags): AreaRule? {
        t["building"]?.let { if (it != "no" && !t.has("location", "underground")) return AreaRule(DrawKind.BUILDING) }
        t["natural"]?.let { n -> when (n) {
            "water" -> return AreaRule(DrawKind.WATER)
            "wood", "scrub" -> return AreaRule(if (n == "wood") DrawKind.FOREST else DrawKind.GRASS)
            "beach", "sand" -> return AreaRule(DrawKind.SAND)
            "bare_rock", "scree", "shingle", "glacier" -> return AreaRule(DrawKind.ROCK)
            "grassland", "heath", "wetland" -> return AreaRule(DrawKind.GRASS)
        } }
        if (t.has("waterway", "riverbank", "dock")) return AreaRule(DrawKind.WATER)
        t["leisure"]?.let { l -> when (l) {
            "park", "garden", "playground", "dog_park", "recreation_ground" -> return AreaRule(DrawKind.PARK)
            "nature_reserve" -> return null
            "golf_course" -> return AreaRule(DrawKind.PARK)
            "pitch", "track", "stadium", "sports_centre" -> return AreaRule(if (l == "pitch" || l == "track") DrawKind.PITCH else DrawKind.PARK)
            "swimming_pool" -> return AreaRule(DrawKind.WATER)
        } }
        t["amenity"]?.let { a -> when (a) {
            "school", "university", "college", "kindergarten" -> return AreaRule(DrawKind.SCHOOL_AREA)
            "hospital", "clinic" -> return AreaRule(DrawKind.HOSPITAL_AREA)
            "parking" -> return AreaRule(DrawKind.PARKING_AREA)
            "grave_yard" -> return AreaRule(DrawKind.CEMETERY)
            "marketplace" -> return AreaRule(DrawKind.SQUARE)
        } }
        t["aeroway"]?.let { a -> when (a) { "aerodrome" -> return AreaRule(DrawKind.AIRPORT_AREA); "runway", "taxiway", "apron", "helipad" -> return AreaRule(DrawKind.RUNWAY_AREA) } }
        if (t.has("highway", "pedestrian", "footway") && t.has("area", "yes") || t.has("place", "square")) return AreaRule(DrawKind.SQUARE)
        if (t.has("man_made", "pier")) return AreaRule(DrawKind.SQUARE)
        t["landuse"]?.let { l -> when (l) {
            "residential" -> return AreaRule(DrawKind.TOWN_AREA)
            "commercial", "retail" -> return AreaRule(DrawKind.TOWN_AREA, 1)
            "industrial", "port", "quarry", "construction", "railway", "landfill" -> return AreaRule(DrawKind.INDUSTRY_AREA)
            "forest" -> return AreaRule(DrawKind.FOREST)
            "grass", "meadow", "village_green", "recreation_ground", "flowerbed" -> return AreaRule(DrawKind.GRASS)
            "orchard", "vineyard", "farmland", "greenhouse_horticulture", "plant_nursery", "farmyard" -> return AreaRule(DrawKind.FARM)
            "cemetery" -> return AreaRule(DrawKind.CEMETERY)
            "reservoir", "basin", "salt_pond" -> return AreaRule(DrawKind.WATER)
        } }
        if (t.has("military")) return AreaRule(DrawKind.INDUSTRY_AREA)
        return null
    }

    /** From which stored zoom an area of [km2] is worth drawing. */
    private fun areaFrom(k: DrawKind, km2: Double): Int = when (k) {
        DrawKind.WATER -> if (km2 > 40) 5 else if (km2 > 2) 8 else if (km2 > 0.1) 10 else if (km2 > 0.01) 12 else 14
        DrawKind.FOREST -> if (km2 > 6) 8 else if (km2 > 0.6) 10 else if (km2 > 0.05) 12 else 14
        DrawKind.TOWN_AREA -> if (km2 > 3) 8 else if (km2 > 0.2) 10 else if (km2 > 0.02) 12 else 14
        DrawKind.AIRPORT_AREA -> if (km2 > 1) 10 else 12
        DrawKind.BUILDING, DrawKind.PARKING_AREA, DrawKind.PITCH, DrawKind.SQUARE -> 14
        DrawKind.FARM -> if (km2 > 1) 12 else 14
        else -> if (km2 > 0.8) 10 else if (km2 > 0.03) 12 else 14
    }

    private fun km2(rings: List<Line>): Double {
        val r = rings.maxByOrNull { abs(Shapes.area(it)) } ?: return 0.0
        val side = 40_075.0 * kotlin.math.cos(Geo.lat(r[1]) * Math.PI / 180)
        return abs(Shapes.area(r)) * side * side
    }

    private fun wayShapes(w: Int): List<Shape> {
        val t = osm.wayTags[w]
        val level = areas.borderLevel[w]
        if (t === Tags.NONE && level == null) return emptyList()
        val nodes = osm.line(w)
        if (nodes.size < 2) return emptyList()
        val out = ArrayList<Shape>(1)
        val line by lazy { project(nodes) }
        if (level != null && !t.has("maritime", "yes")) out += Shape(if (level == 2) DrawKind.COUNTRY_BORDER else if (level == 4) DrawKind.PROVINCE_BORDER else DrawKind.DISTRICT_BORDER, 0, 0, 0, if (level <= 4) 5 else 10, listOf(line))
        val closed = nodes.size >= 4 && nodes.first() == nodes.last()
        if (closed && !(t.has("highway") && !t.has("area", "yes")) && !t.has("barrier") && !t.has("junction")) areaRule(t)?.let { r ->
            out += Shape(r.kind, r.detail, 0, 0, areaFrom(r.kind, km2(listOf(line))), listOf(line)); return out
        }
        val road = RoadRules.attr(t)
        if (road != null || t.has("highway") && RoadRules.attr(Tags(arrayOf("highway", t["highway"]!!))) != null && !t.has("area", "yes")) {
            val a = road ?: RoadRules.attr(Tags(arrayOf("highway", t["highway"]!!)))!!
            val c = Attr.roadClass(a)
            val link = a and Attr.LINK != 0
            val from = when (c) {
                RoadClass.MOTORWAY, RoadClass.TRUNK -> if (link) 10 else 5
                RoadClass.PRIMARY -> if (link) 12 else 8
                RoadClass.SECONDARY -> if (link) 12 else 8
                RoadClass.TERTIARY -> 10
                RoadClass.UNCLASSIFIED, RoadClass.RESIDENTIAL, RoadClass.LIVING_STREET, RoadClass.PEDESTRIAN -> 12
                RoadClass.FERRY -> 8
                else -> 14
            }
            val oneway = (a and (Attr.CAR_F or Attr.CAR_B)).let { if (it == Attr.CAR_F) Flag.ONEWAY else if (it == Attr.CAR_B) Flag.ONEWAY or Flag.REVERSE else 0 }
            val f = oneway or (if (a and Attr.BRIDGE != 0) Flag.BRIDGE else 0) or (if (a and Attr.TUNNEL != 0) Flag.TUNNEL else 0) or (if (link) Flag.LINK else 0) or
                (if (a and Attr.PRIVATE != 0 || t.has("access", "no", "private")) Flag.PRIVATE else 0) or (if (a and Attr.UNPAVED != 0) Flag.UNPAVED else 0)
            val l = RoadRules.label(t)
            out += Shape(if (c == RoadClass.FERRY) DrawKind.FERRY_LINE else DrawKind.ROAD, c.ordinal, f, texts.add(l.copy(towards = "").pack()), from, listOf(line))
            return out
        }
        t["railway"]?.let { r -> val tunnel = if (t["tunnel"].let { it != null && it != "no" }) Flag.TUNNEL else 0
            when (r) {
                "rail", "light_rail", "narrow_gauge", "funicular" -> out += Shape(DrawKind.RAIL, 0, tunnel, 0, if (t.has("service")) 14 else 8, listOf(line))
                "tram" -> out += Shape(DrawKind.TRAM_LINE, 0, tunnel, 0, 12, listOf(line))
                "subway", "monorail" -> out += Shape(DrawKind.METRO_LINE, 0, tunnel, 0, 10, listOf(line))
            } }
        t["waterway"]?.let { r -> if (t["tunnel"] == null) {
            if (r == "river" || r == "canal") out += Shape(DrawKind.RIVER, 0, 0, texts.add(t["name"] ?: ""), if (r == "river") 8 else 12, listOf(line))
            else if (r == "stream" || r == "drain" || r == "ditch") out += Shape(DrawKind.STREAM, 0, 0, texts.add(t["name"] ?: ""), 14, listOf(line))
        } }
        if (t.has("aeroway", "runway", "taxiway")) out += Shape(DrawKind.RUNWAY, if (t.has("aeroway", "runway")) 0 else 1, 0, 0, 12, listOf(line))
        if (t.has("aerialway", "cable_car", "gondola", "chair_lift", "mixed_lift", "drag_lift")) out += Shape(DrawKind.CABLE_CAR, 0, 0, texts.add(t["name"] ?: ""), 12, listOf(line))
        if (t.has("man_made", "pier", "breakwater")) out += Shape(DrawKind.PIER, 0, 0, 0, 14, listOf(line))
        return out
    }

    private fun relationShape(r: RawRelation): Shape? {
        if (!r.tags.has("type", "multipolygon")) return null
        val rule = areaRule(r.tags) ?: return null
        val parts = r.refs.indices.filter { r.types[it].toInt() == 1 }.mapNotNull { osm.wayIndex(r.refs[it]).takeIf { w -> w >= 0 }?.let(osm::line) }
        // Even–odd filling makes holes of the inner rings by itself.
        val rings = Shapes.rings(parts).map(::project)
        if (rings.isEmpty()) return null
        return Shape(rule.kind, rule.detail, 0, 0, areaFrom(rule.kind, km2(rings)), rings)
    }

    fun write(index: MapSink, data: MapSink) {
        val relations = osm.relations.mapNotNull(::relationShape)
        val points = pointShapes()
        // Names get their numbers in the order of the file, not in the order the cores reach them.
        for (w in 0 until osm.wayCount) { val t = osm.wayTags[w]; if (t.has("name") || t.has("ref")) { texts.add(RoadRules.label(t).copy(towards = "").pack()); texts.add(t["name"] ?: "") } }
        index.i32(LEVELS.size)
        for (l in LEVELS) {
            val t0 = System.nanoTime()
            val tiles = ConcurrentHashMap<Int, MutableList<Drawn>>()
            val size = 1 shl l.zoom
            fun take(s: Shape) {
                if (s.from > l.zoom) return
                cut(s, l, size) { x, y, d -> val list = tiles.computeIfAbsent((x shl 16) or y) { ArrayList() }; synchronized(list) { list += d } }
            }
            IntStream.range(0, osm.wayCount).parallel().forEach { w -> for (s in wayShapes(w)) take(s) }
            relations.parallelStream().forEach(::take)
            sea.parallelStream().forEach { take(Shape(DrawKind.SEA, 0, 0, 0, 5, it)) }
            points.parallelStream().forEach(::take)
            val keys = tiles.keys.toIntArray().also { it.sort() }
            val packed = arrayOfNulls<ByteArray>(keys.size); val raw = IntArray(keys.size)
            IntStream.range(0, keys.size).parallel().forEach { i ->
                // The order must not depend on which core was faster: the same data gives the same file.
                val list = tiles.remove(keys[i])!!.sortedWith(ORDER)
                val b = MapTiles.encode(if (l.zoom < 12) joined(list) else list)
                raw[i] = b.size; packed[i] = deflate(b)
            }
            index.i32(l.zoom); index.i32(l.extent); index.i32(keys.size)
            keys.forEach(index::i32)
            val before = data.size
            for (i in keys.indices) { index.i32(data.size); data.uint(raw[i]); data.uint(packed[i]!!.size); data.bytes(packed[i]!!) }
            log("zoom ${l.zoom}: ${keys.size} tiles, ${(data.size - before) / 1_000_000.0} MB, ${(System.nanoTime() - t0) / 1_000_000_000} s")
        }
    }

    /** On the small zooms the many pieces of one road become one line: fewer points, no gaps where they meet. */
    private fun joined(list: List<Drawn>): List<Drawn> {
        val out = ArrayList<Drawn>()
        for ((_, g) in list.groupBy { d -> if (d.kind.type == DrawType.LINE) listOf(d.kind.ordinal, d.detail, d.flags and (Flag.TUNNEL or Flag.LINK), d.name) else listOf(-1) }) {
            if (g[0].kind.type != DrawType.LINE) { out += g; continue }
            val open = g.map { it.rings[0] }.toMutableList()
            val byStart = HashMap<Long, ArrayDeque<Int>>()
            fun k(r: IntArray, i: Int) = r[i * 2].toLong() shl 32 or (r[i * 2 + 1].toLong() and 0xffffffffL)
            open.forEachIndexed { i, r -> byStart.getOrPut(k(r, 0)) { ArrayDeque() } += i }
            val used = BooleanArray(open.size)
            for (i in open.indices) {
                if (used[i]) continue
                used[i] = true
                val line = Ints(16); open[i].forEach(line::add)
                while (true) {
                    val e = line[line.size - 2].toLong() shl 32 or (line[line.size - 1].toLong() and 0xffffffffL)
                    val j = byStart[e]?.firstOrNull { !used[it] } ?: break
                    used[j] = true
                    for (q in 2 until open[j].size) line.add(open[j][q])
                }
                out += Drawn(g[0].kind, g[0].detail, g[0].flags and (Flag.TUNNEL or Flag.LINK), g[0].name, listOf(line.a.copyOf(line.size)))
            }
        }
        return out.sortedWith(ORDER)
    }

    private fun pointShapes(): List<Shape> {
        val out = ArrayList<Shape>()
        for (d in places.dots) {
            val town = d.kind.settlement || d.kind == PlaceKind.ISLAND
            val from = when {
                d.kind == PlaceKind.CITY -> 5
                d.kind == PlaceKind.DISTRICT || d.kind == PlaceKind.TOWN || d.kind == PlaceKind.AIRPORT -> 8
                d.kind == PlaceKind.SUBURB || d.kind == PlaceKind.VILLAGE || d.kind == PlaceKind.ISLAND || d.kind == PlaceKind.PEAK || d.kind == PlaceKind.WATER -> 10
                d.kind.zoom <= 13.6 -> 12
                else -> 14
            }
            out += Shape(if (town) DrawKind.PLACE else DrawKind.POI, d.kind.ordinal, d.rank.coerceIn(0, 100), texts.add(d.name), from, listOf(doubleArrayOf(Geo.x(d.lon / 1e6), Geo.y(d.lat / 1e6))))
        }
        for (a in areas.areas) if (a.level == 4) {
            val (x, y) = Shapes.middle(a.rings.maxBy { abs(Shapes.area(it)) })
            out += Shape(DrawKind.PLACE, PlaceKind.PROVINCE.ordinal, 80, texts.add(a.name), 5, listOf(doubleArrayOf(Geo.x(x / 1e6), Geo.y(y / 1e6))))
        }
        return out
    }

    private fun cut(s: Shape, l: Level, size: Int, put: (Int, Int, Drawn) -> Unit) {
        val scale = size.toDouble() * l.extent
        // A line or a border reaches a little into the next tile, so its thickness has no seams.
        val margin = l.extent / 64.0
        fun whole(r: Line) = IntArray(r.size) { r[it].roundToInt() }
        when (s.kind.type) {
            DrawType.POINT -> {
                val px = s.rings[0][0] * size; val py = s.rings[0][1] * size
                val x = floor(px).toInt(); val y = floor(py).toInt()
                put(x, y, Drawn(s.kind, s.detail, s.flags, s.name, listOf(intArrayOf(((px - x) * l.extent).toInt(), ((py - y) * l.extent).toInt()))))
            }
            DrawType.LINE -> {
                val line = Shapes.simplify(DoubleArray(s.rings[0].size) { s.rings[0][it] * scale }, if (l.zoom >= 14) 1.0 else if (l.zoom >= 12) 2.0 else 3.0)
                var x0 = Double.MAX_VALUE; var y0 = Double.MAX_VALUE; var x1 = -1.0; var y1 = -1.0
                for (i in line.indices step 2) { x0 = minOf(x0, line[i]); x1 = maxOf(x1, line[i]); y0 = minOf(y0, line[i + 1]); y1 = maxOf(y1, line[i + 1]) }
                for (ty in floor((y0 - margin) / l.extent).toInt()..floor((y1 + margin) / l.extent).toInt()) for (tx in floor((x0 - margin) / l.extent).toInt()..floor((x1 + margin) / l.extent).toInt()) {
                    val ox = tx.toDouble() * l.extent; val oy = ty.toDouble() * l.extent
                    for (p in Shapes.clipLine(line, ox - margin, oy - margin, ox + l.extent + margin, oy + l.extent + margin)) {
                        val r = tidy(whole(DoubleArray(p.size) { if (it and 1 == 0) p[it] - ox else p[it] - oy }))
                        if (r.size >= 4) put(tx, ty, Drawn(s.kind, s.detail, s.flags, s.name, listOf(r)))
                    }
                }
            }
            DrawType.AREA -> {
                val rings = s.rings.map { r -> Shapes.simplify(DoubleArray(r.size) { r[it] * scale }, if (l.zoom >= 14) 1.0 else 3.0) }.filter { it.size >= 8 }
                if (rings.isEmpty()) return
                // Big shapes are halved again and again, so each tile only cuts what is near it.
                val stack = ArrayDeque<Pair<IntArray, List<Line>>>()
                var x0 = Double.MAX_VALUE; var y0 = Double.MAX_VALUE; var x1 = -1.0; var y1 = -1.0
                for (r in rings) for (i in r.indices step 2) { x0 = minOf(x0, r[i]); x1 = maxOf(x1, r[i]); y0 = minOf(y0, r[i + 1]); y1 = maxOf(y1, r[i + 1]) }
                val e = l.extent
                stack += intArrayOf(floor((x0 - margin) / e).toInt(), floor((y0 - margin) / e).toInt(), floor((x1 + margin) / e).toInt(), floor((y1 + margin) / e).toInt()) to rings
                while (stack.isNotEmpty()) {
                    val (b, part) = stack.removeLast()
                    val inside = part.map { Shapes.clipRing(it, b[0] * e.toDouble() - margin, b[1] * e.toDouble() - margin, (b[2] + 1) * e.toDouble() + margin, (b[3] + 1) * e.toDouble() + margin) }.filter { it.size >= 6 }
                    if (inside.isEmpty()) continue
                    if (b[0] == b[2] && b[1] == b[3]) {
                        val ox = b[0] * e.toDouble(); val oy = b[1] * e.toDouble()
                        val r = inside.map { p -> tidy(whole(DoubleArray(p.size) { if (it and 1 == 0) p[it] - ox else p[it] - oy })) }.filter { it.size >= 6 }
                        if (r.isNotEmpty()) put(b[0], b[1], Drawn(s.kind, s.detail, s.flags, s.name, r))
                    } else if (b[2] - b[0] >= b[3] - b[1]) { val m = (b[0] + b[2]) / 2; stack += intArrayOf(b[0], b[1], m, b[3]) to inside; stack += intArrayOf(m + 1, b[1], b[2], b[3]) to inside }
                    else { val m = (b[1] + b[3]) / 2; stack += intArrayOf(b[0], b[1], b[2], m) to inside; stack += intArrayOf(b[0], m + 1, b[2], b[3]) to inside }
                }
            }
        }
    }

    /** Without points that fall on the one before after rounding. */
    private fun tidy(r: IntArray): IntArray {
        val out = Ints(r.size)
        for (i in 0 until r.size / 2) if (i == 0 || r[i * 2] != out[out.size - 2] || r[i * 2 + 1] != out[out.size - 1]) { out.add(r[i * 2]); out.add(r[i * 2 + 1]) }
        return out.a.copyOf(out.size)
    }

    companion object {
        val LEVELS = listOf(Level(5, 4096), Level(8, 4096), Level(10, 4096), Level(12, 4096), Level(14, 8192))
        private val ORDER = Comparator<Drawn> { a, b ->
            var c = a.kind.compareTo(b.kind)
            // Small streets below, big roads above.
            if (c == 0) c = if (a.kind == DrawKind.ROAD) b.detail - a.detail else a.detail - b.detail
            if (c == 0) c = a.flags - b.flags
            if (c == 0) c = a.name - b.name
            if (c == 0) c = a.rings.size - b.rings.size
            if (c == 0) for (i in a.rings.indices) { c = java.util.Arrays.compare(a.rings[i], b.rings[i]); if (c != 0) break }
            c
        }

        fun deflate(b: ByteArray): ByteArray {
            val d = Deflater(9, true); d.setInput(b); d.finish()
            val out = java.io.ByteArrayOutputStream(b.size / 2 + 16); val buf = ByteArray(8192)
            while (!d.finished()) out.write(buf, 0, d.deflate(buf))
            d.end()
            return out.toByteArray()
        }
    }
}
