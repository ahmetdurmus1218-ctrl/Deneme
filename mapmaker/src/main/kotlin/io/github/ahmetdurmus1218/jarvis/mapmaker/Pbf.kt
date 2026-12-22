package io.github.ahmetdurmus1218.jarvis.mapmaker

import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.File
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.zip.Inflater
import kotlin.concurrent.thread

/** The few protocol-buffer fields of an OpenStreetMap file, read without a library. */
internal class Proto(val b: ByteArray, var at: Int, val end: Int) {
    constructor(b: ByteArray) : this(b, 0, b.size)
    var field = 0; private set
    private var type = 0
    fun next(): Boolean { if (at >= end) return false; val t = uint().toInt(); field = t ushr 3; type = t and 7; return true }
    fun uint(): Long {
        var r = 0L; var s = 0
        while (true) { val x = b[at++].toInt(); r = r or ((x and 0x7f).toLong() shl s); if (x >= 0) return r; s += 7 }
    }
    fun sint(): Long = uint().let { (it ushr 1) xor -(it and 1) }
    fun sub(): Proto { val n = uint().toInt(); return Proto(b, at, at + n).also { at += n } }
    fun bytes(): ByteArray { val n = uint().toInt(); return b.copyOfRange(at, at + n).also { at += n } }
    fun skip() { when (type) { 0 -> uint(); 1 -> at += 8; 2 -> { val n = uint().toInt(); at += n }; 5 -> at += 4; else -> error("wire type $type") } }
    val left: Boolean get() = at < end
}

/** The tags of one thing that the map uses, as key, value, key, value. */
class Tags(private val kv: Array<String>) {
    operator fun get(k: String): String? { var i = 0; while (i < kv.size) { if (kv[i] == k) return kv[i + 1]; i += 2 }; return null }
    fun has(k: String, vararg v: String): Boolean = get(k).let { it != null && (v.isEmpty() || it in v) }
    override fun equals(other: Any?) = other is Tags && kv.contentEquals(other.kv)
    override fun hashCode() = kv.contentHashCode()
    override fun toString() = kv.toList().chunked(2).joinToString { it[0] + "=" + it[1] }
    companion object { val NONE = Tags(emptyArray()) }
}

/** One decoded block: nodes, ways or relations, in the order of the file. */
internal class Block {
    var nodeIds = LongArray(0); var lat = IntArray(0); var lon = IntArray(0)
    val nodeTags = ArrayList<Pair<Int, Tags>>()
    val ways = ArrayList<RawWay>()
    val relations = ArrayList<RawRelation>()
}
internal class RawWay(val id: Long, val refs: LongArray, val tags: Tags)
class RawRelation(val id: Long, val types: ByteArray, val refs: LongArray, val roles: Array<String>, val tags: Tags)

/** Reads an .osm.pbf file: blocks are unpacked on all cores and handed over in order. */
internal object Pbf {
    private val KEYS = setOf(
        "highway", "name", "name:tr", "alt_name", "short_name", "old_name", "ref", "oneway", "junction", "access", "motor_vehicle", "vehicle", "motorcar", "foot", "bicycle",
        "toll", "tunnel", "bridge", "surface", "maxspeed", "route", "building", "natural", "landuse", "leisure", "water", "waterway", "railway", "amenity", "shop",
        "tourism", "historic", "office", "healthcare", "emergency", "aeroway", "aerialway", "man_made", "place", "population", "admin_level", "boundary", "type",
        "restriction", "except", "barrier", "addr:housenumber", "addr:street", "area", "service", "destination", "destination:ref", "religion", "phone", "contact:phone", "opening_hours",
        "brand", "operator", "public_transport", "station", "ferry", "indoor", "motorroad", "tracktype", "sport", "iata", "oneway:bicycle", "intermittent", "ele", "motorcycle",
        "craft", "industrial", "landcover", "subway", "bus", "wikidata", "capital", "military", "disused", "abandoned", "government", "bicycle_road", "location",
    )

    fun read(file: File, handle: (Block) -> Unit) {
        val pool = Executors.newFixedThreadPool(Runtime.getRuntime().availableProcessors())
        val queue = ArrayBlockingQueue<Future<Block?>>(32)
        val end = pool.submit<Block?> { null }
        var failure: Throwable? = null
        val reader = thread {
            try {
                DataInputStream(BufferedInputStream(file.inputStream(), 1 shl 20)).use { input ->
                    while (true) {
                        val n = try { input.readInt() } catch (_: java.io.EOFException) { break }
                        val head = Proto(ByteArray(n).also { input.readFully(it) })
                        var type = ""; var size = 0
                        while (head.next()) when (head.field) { 1 -> type = head.bytes().decodeToString(); 3 -> size = head.uint().toInt(); else -> head.skip() }
                        val blob = ByteArray(size).also { input.readFully(it) }
                        if (type == "OSMData") queue.put(pool.submit<Block?> { block(unpack(blob)) })
                    }
                }
            } catch (e: Throwable) { failure = e } finally { queue.put(end) }
        }
        while (true) { val f = queue.take(); if (f === end) break; handle(f.get()!!) }
        reader.join(); pool.shutdown()
        failure?.let { throw it }
    }

    private fun unpack(blob: ByteArray): ByteArray {
        val p = Proto(blob)
        var size = 0
        while (p.next()) when (p.field) {
            1 -> return p.bytes()
            2 -> size = p.uint().toInt()
            3 -> {
                val n = p.uint().toInt()
                val z = Inflater(); z.setInput(blob, p.at, n)
                val out = ByteArray(size); var k = 0
                while (k < size) { val g = z.inflate(out, k, size - k); check(g > 0) { "broken block" }; k += g }
                z.end(); return out
            }
            else -> error("unsupported packing ${p.field}")
        }
        error("empty block")
    }

    private fun block(b: ByteArray): Block {
        val out = Block()
        var gran = 100L; var latOff = 0L; var lonOff = 0L
        val groups = ArrayList<Proto>()
        var strings = emptyArray<String>(); var wanted = BooleanArray(0)
        val p = Proto(b)
        while (p.next()) when (p.field) {
            1 -> { val t = p.sub(); val l = ArrayList<String>(); while (t.next()) if (t.field == 1) l += t.bytes().decodeToString() else t.skip(); strings = l.toTypedArray(); wanted = BooleanArray(l.size) { l[it] in KEYS } }
            2 -> groups += p.sub()
            17 -> gran = p.uint(); 19 -> latOff = p.uint(); 20 -> lonOff = p.uint()
            else -> p.skip()
        }
        fun e7(v: Long, off: Long) = ((off + gran * v) / 100).toInt()
        fun tags(keys: IntArray, vals: IntArray, n: Int): Tags {
            var m = 0
            for (i in 0 until n) if (wanted[keys[i]]) m++
            if (m == 0) return Tags.NONE
            val kv = arrayOfNulls<String>(m * 2); var k = 0
            for (i in 0 until n) if (wanted[keys[i]]) { kv[k++] = strings[keys[i]]; kv[k++] = strings[vals[i]] }
            @Suppress("UNCHECKED_CAST") return Tags(kv as Array<String>)
        }
        fun ints(q: Proto): IntArray { val s = q.sub(); val l = IntArray(s.end - s.at); var n = 0; while (s.left) l[n++] = s.uint().toInt(); return l.copyOf(n) }
        for (g in groups) while (g.next()) when (g.field) {
            1 -> { // a single node
                val q = g.sub(); var id = 0L; var la = 0L; var lo = 0L; var ks = IntArray(0); var vs = IntArray(0)
                while (q.next()) when (q.field) { 1 -> id = q.sint(); 2 -> ks = ints(q); 3 -> vs = ints(q); 8 -> la = q.sint(); 9 -> lo = q.sint(); else -> q.skip() }
                val i = out.nodeIds.size
                out.nodeIds = out.nodeIds.copyOf(i + 1); out.lat = out.lat.copyOf(i + 1); out.lon = out.lon.copyOf(i + 1)
                out.nodeIds[i] = id; out.lat[i] = e7(la, latOff); out.lon[i] = e7(lo, lonOff)
                tags(ks, vs, ks.size).let { if (it !== Tags.NONE) out.nodeTags += i to it }
            }
            2 -> { // many nodes, delta coded
                val q = g.sub(); val base = out.nodeIds.size
                var ids: Proto? = null; var las: Proto? = null; var los: Proto? = null; var kvs: Proto? = null
                while (q.next()) when (q.field) { 1 -> ids = q.sub(); 8 -> las = q.sub(); 9 -> los = q.sub(); 10 -> kvs = q.sub(); else -> q.skip() }
                val l = LongArray(ids!!.end - ids.at); var n = 0; var id = 0L
                while (ids.left) { id += ids.sint(); l[n++] = id }
                out.nodeIds = out.nodeIds.copyOf(base + n); out.lat = out.lat.copyOf(base + n); out.lon = out.lon.copyOf(base + n)
                l.copyInto(out.nodeIds, base, 0, n)
                var la = 0L; var lo = 0L
                for (i in 0 until n) { la += las!!.sint(); lo += los!!.sint(); out.lat[base + i] = e7(la, latOff); out.lon[base + i] = e7(lo, lonOff) }
                if (kvs != null && kvs.left) {
                    val ks = IntArray(256); val vs = IntArray(256)
                    for (i in 0 until n) {
                        var m = 0
                        while (true) { val k = kvs.uint().toInt(); if (k == 0) break; val v = kvs.uint().toInt(); if (m < 256) { ks[m] = k; vs[m++] = v } }
                        if (m > 0) tags(ks, vs, m).let { if (it !== Tags.NONE) out.nodeTags += (base + i) to it }
                    }
                }
            }
            3 -> {
                val q = g.sub(); var id = 0L; var ks = IntArray(0); var vs = IntArray(0); var refs = LongArray(0)
                while (q.next()) when (q.field) {
                    1 -> id = q.uint(); 2 -> ks = ints(q); 3 -> vs = ints(q)
                    8 -> { val s = q.sub(); val l = LongArray(s.end - s.at); var n = 0; var r = 0L; while (s.left) { r += s.sint(); l[n++] = r }; refs = l.copyOf(n) }
                    else -> q.skip()
                }
                out.ways += RawWay(id, refs, tags(ks, vs, ks.size))
            }
            4 -> {
                val q = g.sub(); var id = 0L; var ks = IntArray(0); var vs = IntArray(0); var roles = IntArray(0); var types = IntArray(0); var refs = LongArray(0)
                while (q.next()) when (q.field) {
                    1 -> id = q.uint(); 2 -> ks = ints(q); 3 -> vs = ints(q); 8 -> roles = ints(q); 10 -> types = ints(q)
                    9 -> { val s = q.sub(); val l = LongArray(s.end - s.at); var n = 0; var r = 0L; while (s.left) { r += s.sint(); l[n++] = r }; refs = l.copyOf(n) }
                    else -> q.skip()
                }
                out.relations += RawRelation(id, ByteArray(types.size) { types[it].toByte() }, refs, Array(roles.size) { strings[roles[it]] }, tags(ks, vs, ks.size))
            }
            else -> g.skip()
        }
        return out
    }
}

/** A growing row of ints, for tens of millions of numbers. */
class Ints(start: Int = 1024) {
    var a = IntArray(start); var size = 0
    fun add(v: Int) { if (size == a.size) a = a.copyOf((size * 1.6).toInt() + 16); a[size++] = v }
    operator fun get(i: Int) = a[i]
    operator fun set(i: Int, v: Int) { a[i] = v }
}

/** The whole extract in memory: nodes as sorted columns, ways as runs of node numbers. */
class Osm {
    private var ids = LongArray(1 shl 16); var nodeCount = 0; private set
    var lat = IntArray(1 shl 16); private set
    var lon = IntArray(1 shl 16); private set
    val nodeTags = HashMap<Int, Tags>()
    private var wayIds = LongArray(1 shl 12); var wayCount = 0; private set
    val wayAt = Ints().apply { add(0) }
    val refs = Ints(1 shl 16)
    val wayTags = ArrayList<Tags>()
    val relations = ArrayList<RawRelation>()

    fun nodeIndex(id: Long): Int = java.util.Arrays.binarySearch(ids, 0, nodeCount, id)
    fun wayIndex(id: Long): Int = java.util.Arrays.binarySearch(wayIds, 0, wayCount, id)
    fun wayNodes(w: Int): IntRange = wayAt[w] until wayAt[w + 1]
    fun line(w: Int): IntArray = refs.a.copyOfRange(wayAt[w], wayAt[w + 1])

    companion object {
        fun read(file: File): Osm {
            val o = Osm()
            val same = HashMap<Tags, Tags>()
            var lastNode = Long.MIN_VALUE; var lastWay = Long.MIN_VALUE
            Pbf.read(file) { b ->
                val n = b.nodeIds.size
                if (o.nodeCount + n > o.ids.size) { val c = maxOf((o.ids.size * 1.5).toInt(), o.nodeCount + n); o.ids = o.ids.copyOf(c); o.lat = o.lat.copyOf(c); o.lon = o.lon.copyOf(c) }
                for (i in 0 until n) { check(b.nodeIds[i] > lastNode) { "nodes are not sorted" }; lastNode = b.nodeIds[i] }
                b.nodeIds.copyInto(o.ids, o.nodeCount); b.lat.copyInto(o.lat, o.nodeCount); b.lon.copyInto(o.lon, o.nodeCount)
                for ((i, t) in b.nodeTags) o.nodeTags[o.nodeCount + i] = t
                o.nodeCount += n
                for (w in b.ways) {
                    check(w.id > lastWay) { "ways are not sorted" }; lastWay = w.id
                    if (o.wayCount == o.wayIds.size) o.wayIds = o.wayIds.copyOf(o.wayCount * 2)
                    o.wayIds[o.wayCount++] = w.id
                    for (r in w.refs) { val i = o.nodeIndex(r); if (i >= 0) o.refs.add(i) }
                    o.wayAt.add(o.refs.size)
                    // Millions of plain buildings share one set of tags.
                    o.wayTags += if (w.tags === Tags.NONE) w.tags else same.getOrPut(w.tags) { w.tags }
                }
                o.relations += b.relations
            }
            return o
        }
    }
}
