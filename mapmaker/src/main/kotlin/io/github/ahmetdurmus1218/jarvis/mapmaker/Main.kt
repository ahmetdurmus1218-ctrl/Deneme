package io.github.ahmetdurmus1218.jarvis.mapmaker

import io.github.ahmetdurmus1218.jarvis.core.map.MapSink
import io.github.ahmetdurmus1218.jarvis.core.map.RickMap
import io.github.ahmetdurmus1218.jarvis.core.map.RickMap.Section
import java.io.BufferedOutputStream
import java.io.DataOutputStream
import java.io.File
import kotlin.math.roundToInt

/** Makes one map file from an OpenStreetMap extract: `mapmaker <in.osm.pbf> <water.shp> <out.rickmap> <date>`. */
object MapMaker {
    fun make(pbf: File, water: File?, out: File, date: String, log: (String) -> Unit = {}) {
        val t0 = System.nanoTime()
        fun say(s: String) = log("[${(System.nanoTime() - t0) / 1_000_000_000} s] $s")
        val osm = Osm.read(pbf)
        say("read ${osm.nodeCount} nodes, ${osm.wayCount} ways, ${osm.relations.size} relations")
        val texts = TextPool()
        val areas = AreaBuild(osm)
        say("borders: " + areas.areas.groupingBy { it.level }.eachCount())
        val roads = RoadBuild(osm, texts, ::say); roads.build()
        val places = PlaceBuild(osm, roads, areas, texts, ::say); places.build()
        val s = Array(Section.entries.size) { MapSink(1024) }
        fun at(x: Section) = s[x.ordinal]
        val tiles = TileBuild(osm, areas, places, texts, ::say)
        var w = 180.0; var so = 90.0; var e = -180.0; var n = -90.0
        for (i in 0 until roads.nodes) { w = minOf(w, roads.nodeLon[i] / 1e6); e = maxOf(e, roads.nodeLon[i] / 1e6); so = minOf(so, roads.nodeLat[i] / 1e6); n = maxOf(n, roads.nodeLat[i] / 1e6) }
        water?.let { f -> SeaFile.read(f, w - 0.3, so - 0.3, e + 0.3, n + 0.3, tiles::sea) }
        tiles.write(at(Section.TILE_INDEX), at(Section.TILES))
        areas.write(texts, at(Section.AREA_INDEX), at(Section.AREAS))
        places.write(at(Section.ENTRIES), at(Section.TOKENS), at(Section.TOKEN_INDEX), at(Section.POSTINGS), at(Section.KIND_INDEX), at(Section.KINDS))
        say("tiles and places done")
        at(Section.META).apply { text(date); for (v in listOf(w, so, e, n)) sint((v * 1e6).roundToInt()) }
        network(roads, ::at)
        s[Section.TEXT.ordinal] = texts.sink
        for ((withTolls, index, arcs) in listOf(Triple(true, Section.FAST_AT, Section.FAST), Triple(false, Section.FREE_AT, Section.FREE))) {
            val a = roads.arcs(withTolls)
            val c = Contraction(a.nodes, a.from, a.to, a.cost, a.code, ::say).run()
            var k = 0
            for (v in 0 until a.nodes) { at(index).i32(k); for (x in c.up[v]!!) at(arcs).i32(x); k += c.up[v]!!.size / 3; c.up[v] = null }
            at(index).i32(k)
            say("shortcuts${if (withTolls) "" else " without tolls"}: ${a.from.size} arcs became $k")
        }
        save(s, out)
        say("${out.name}: ${out.length() / 1_000_000.0} MB; " + Section.entries.joinToString { "$it ${s[it.ordinal].size / 1000}k" })
    }

    private fun network(r: RoadBuild, at: (Section) -> MapSink) {
        for (i in 0 until r.nodes) { at(Section.NODES).i32(r.nodeLat[i]); at(Section.NODES).i32(r.nodeLon[i]) }
        val count = IntArray(r.nodes + 1)
        for (e in 0 until r.edges) { count[r.a[e] + 1]++; if (r.a[e] != r.b[e]) count[r.b[e] + 1]++ }
        for (i in 1..r.nodes) count[i] += count[i - 1]
        val rows = IntArray(count[r.nodes]); val next = count.copyOf()
        for (e in 0 until r.edges) { rows[next[r.a[e]]++] = e; if (r.a[e] != r.b[e]) rows[next[r.b[e]]++] = e }
        count.forEach(at(Section.NODE_EDGES_AT)::i32); rows.forEach(at(Section.NODE_EDGES)::i32)
        for (e in 0 until r.edges) at(Section.EDGES).apply { i32(r.a[e]); i32(r.b[e]); i32(r.shapeAt[e]); i32(r.length[e]); i32(r.label[e]); i32(r.attr[e]) }
        at(Section.SHAPES).bytes(r.shapes.data, 0, r.shapes.size)
        // Which pieces of road pass each small cell.
        val cells = HashMap<Int, Ints>()
        val c = io.github.ahmetdurmus1218.jarvis.core.map.MapCursor(r.shapes.data)
        for (e in 0 until r.edges) {
            c.at = r.shapeAt[e]
            var y = r.nodeLat[r.a[e]]; var x = r.nodeLon[r.a[e]]
            val n = c.uint()
            val seen = HashSet<Int>()
            for (i in 0..n) {
                val ny: Int; val nx: Int
                if (i < n) { ny = y + c.sint(); nx = x + c.sint() } else { ny = r.nodeLat[r.b[e]]; nx = r.nodeLon[r.b[e]] }
                val parts = maxOf(kotlin.math.abs(ny - y), kotlin.math.abs(nx - x)) / 2_500 + 1
                for (k in 0..parts) seen += io.github.ahmetdurmus1218.jarvis.core.map.Roads.cellKey(
                    io.github.ahmetdurmus1218.jarvis.core.map.Roads.cellRow(y + ((ny - y).toLong() * k / parts).toInt()), io.github.ahmetdurmus1218.jarvis.core.map.Roads.cellCol(x + ((nx - x).toLong() * k / parts).toInt()))
                y = ny; x = nx
            }
            for (k in seen) cells.getOrPut(k) { Ints(8) }.add(e)
        }
        for (k in cells.keys.sorted()) {
            at(Section.SNAP_INDEX).i32(k); at(Section.SNAP_INDEX).i32(at(Section.SNAP).size)
            val l = cells.getValue(k); var last = 0
            at(Section.SNAP).uint(l.size)
            for (i in 0 until l.size) { at(Section.SNAP).uint(l[i] - last); last = l[i] }
        }
        for (b in r.bans) at(Section.BANS).apply { uint(b.at); uint(b.arrive); uint(b.node); uint(b.banned.size); b.banned.forEach(::uint) }
    }

    private fun save(s: Array<MapSink>, out: File) {
        DataOutputStream(BufferedOutputStream(out.outputStream(), 1 shl 20)).use { d ->
            d.writeBytes(RickMap.MAGIC); d.writeInt(RickMap.VERSION); d.writeInt(0)
            var at = RickMap.HEADER
            for (x in s) { d.writeLong(at); d.writeLong(x.size.toLong()); at += (x.size + 7L) / 8 * 8 }
            d.write(ByteArray((RickMap.HEADER - 16 - s.size * 16L).toInt()))
            for (x in s) { d.write(x.data, 0, x.size); d.write(ByteArray(((8 - x.size % 8) % 8))) }
        }
    }
}

fun main(args: Array<String>) = MapMaker.make(File(args[0]), File(args[1]), File(args[2]), args[3], ::println)
