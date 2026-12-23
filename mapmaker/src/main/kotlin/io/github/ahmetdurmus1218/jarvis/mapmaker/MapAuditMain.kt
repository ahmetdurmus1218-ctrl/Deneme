package io.github.ahmetdurmus1218.jarvis.mapmaker

import io.github.ahmetdurmus1218.jarvis.core.map.FileMapBytes
import io.github.ahmetdurmus1218.jarvis.core.map.MapCursor
import io.github.ahmetdurmus1218.jarvis.core.map.RickMap
import io.github.ahmetdurmus1218.jarvis.core.map.RickMap.Section
import java.io.BufferedOutputStream
import java.io.File
import java.io.RandomAccessFile
import kotlin.system.exitProcess

/**
 * The safety check of a finished map: `<map> [<dir for the unpacked content>]`. Reads every byte of it the way the app
 * does and asks: is it only map data? Nothing hidden before, between or after the sections, every text plain, every
 * number inside its bounds, no program anywhere. The unpacked content is written out for a virus scanner, which cannot
 * look into the packed drawing tiles itself. Exit code 1 if something is wrong.
 */
object MapAuditMain {
    class Report { val lines = ArrayList<String>(); var bad = 0
        fun check(ok: Boolean, what: String) { lines += (if (ok) "  ok    " else "  WRONG ") + what; if (!ok) bad++ } }

    /** Beginnings of programs and packages: Windows, Linux/Android, Android code, Java, macOS, ZIP/APK/JAR, WebAssembly, scripts, PDF, old Office. */
    private val PROGRAMS = listOf(
        "Windows" to "4d5a", "Linux/Android" to "7f454c46", "dex" to "6465780a30", "Java" to "cafebabe", "macOS" to "cffaedfe", "zip/apk/jar" to "504b0304", "wasm" to "0061736d",
        "script" to "2321", "pdf" to "25504446", "office" to "d0cf11e0", "rar" to "52617221", "7z" to "377abcaf",
    ).map { (n, h) -> n to h.chunked(2).map { it.toInt(16).toByte() }.toByteArray() }

    private fun startsLikeAProgram(b: ByteArray): String? = PROGRAMS.firstOrNull { (_, m) -> b.size > m.size && m.indices.all { b[it] == m[it] } }?.first

    fun audit(file: File, dump: File?): Report {
        val r = Report()
        val map = RickMap(FileMapBytes(file))
        dump?.mkdirs()

        // The file is its header and the sections one after another, with at most seven zero bytes between them.
        RandomAccessFile(file, "r").use { f ->
            fun zeros(from: Long, to: Long): Boolean { val b = ByteArray((to - from).toInt()); f.seek(from); f.readFully(b); return b.all { it.toInt() == 0 } }
            var at = RickMap.HEADER; var tight = zeros(12, 16) && zeros(16L + Section.entries.size * 16, RickMap.HEADER)
            for (s in Section.entries) { tight = tight && map.start(s) == at; val end = at + map.size(s); at = (end + 7) / 8 * 8; tight = tight && at <= file.length() && zeros(end, at) }
            r.check(tight && at == file.length(), "nothing hidden between or after the sections (${file.length()} bytes, ${Section.entries.size} sections)")
        }

        // Texts, one after another from the first to the last byte.
        val text = map.start(Section.TEXT); val textEnd = map.size(Section.TEXT)
        var at = 1L; var texts = 0; var longest = 0; var bad = 0; val refs = HashSet<Int>().apply { add(0) }
        dump?.let { File(it, "texts.txt").bufferedWriter() }.use { out ->
            while (at < textEnd) {
                refs += at.toInt()
                val (n, next) = map.varint(Section.TEXT, at) { n, p -> n to p }
                val raw = map.bytes.read(text + next, n); val t = raw.decodeToString()
                if (!t.encodeToByteArray().contentEquals(raw) || SafeText.packed(t) != t) { if (bad++ < 5) r.lines += "        unclean: ${t.take(80).filter { it >= ' ' }}" }
                longest = maxOf(longest, t.length); texts++; at = next + n
                out?.appendLine(t)
            }
        }
        r.check(at == textEnd && bad == 0, "$texts texts: plain, no addresses, no hidden characters, none that talks to the model (longest $longest letters)")

        // Every drawing tile, unpacked. A tile that is not the picture it says it is stops the reading with an error.
        val index = map.ints(Section.TILE_INDEX); val n = map.int(Section.TILE_INDEX, 0)
        var p = 1; var tiles = 0; var things = 0L; var unpacked = 0L; var largest = 0; val programs = ArrayList<String>(); var names = 0
        val spans = ArrayList<LongArray>()
        val out = dump?.let { BufferedOutputStream(File(it, "tiles.bin").outputStream(), 1 shl 20) }
        repeat(n) {
            val zoom = map.int(Section.TILE_INDEX, p); val extent = map.int(Section.TILE_INDEX, p + 1); val count = map.int(Section.TILE_INDEX, p + 2)
            for (i in 0 until count) {
                val key = map.int(Section.TILE_INDEX, p + 3 + i); val from = map.int(Section.TILE_INDEX, p + 3 + count + i).toLong() and 0xffffffffL
                val (raw, p1) = map.varint(Section.TILES, from) { x, q -> x to q }; val (packed, p2) = map.varint(Section.TILES, p1) { x, q -> x to q }
                spans += longArrayOf(from, p2 + packed)
                val data = map.bytes.inflate(map.part(Section.TILES, p2.toInt(), packed), raw)
                startsLikeAProgram(data)?.let { programs += "tile $zoom/${key ushr 16}/${key and 0xffff}: $it" }
                val t = io.github.ahmetdurmus1218.jarvis.core.map.MapTiles.decode(zoom, key ushr 16, key and 0xffff, extent, data)
                things += t.things.size; tiles++; unpacked += raw; largest = maxOf(largest, raw)
                for (d in t.things) if (d.name !in refs) names++
                out?.write(data)
            }
            p += 3 + count * 2
        }
        out?.close()
        spans.sortBy { it[0] }
        var end = 0L; val gaps = spans.count { s -> (s[0] != end).also { end = maxOf(end, s[1]) } }
        r.check(p == index, "the list of tiles ends where it should")
        r.check(gaps == 0 && end == map.size(Section.TILES), "no byte between the tiles that no tile uses")
        r.check(names == 0, "every name in a tile is one of the texts")
        r.check(tiles > 0, "$tiles tiles with $things things unpack to ${unpacked / 1_000_000} MB (largest ${largest / 1000} KB)")

        // The other tables.
        val roads = map.roads; val nodes = roads.nodeCount; var wrong = 0L
        for (e in 0 until roads.edgeCount) { if (roads.a(e) !in 0 until nodes || roads.b(e) !in 0 until nodes || roads.labelRef(e) !in refs || roads.length(e) < 0) wrong++; if (roads.shape(e).size < 4) wrong++ }
        r.check(wrong == 0L, "${roads.edgeCount} road pieces between $nodes junctions, all inside their bounds")
        for ((index2, arcs) in listOf(Section.FAST_AT to Section.FAST, Section.FREE_AT to Section.FREE)) {
            val c = map.ints(index2) - 1; val total = map.size(arcs) / 12; var before = 0; var off = 0L
            for (v in 0..c) { val k = map.int(index2, v); if (k < before || k > total) off++; before = k }
            for (k in 0 until total) { val t = map.bytes.i32(map.start(arcs) + k * 12); val l = map.bytes.i32(map.start(arcs) + k * 12 + 8); if (t !in 0 until c || (if (l >= 0) l / 2 >= roads.edgeCount else -1 - l >= c)) off++ }
            r.check(off == 0L && before.toLong() == total, "$total shortcuts ($arcs) lead only to junctions of this map")
        }
        var phones = 0; var strange = 0; var outside = 0
        for (i in 0 until map.places.count) {
            val x = map.places[i]
            if (x.phone.isNotEmpty()) { phones++; if (SafeText.phone(x.phone) != x.phone) { if (strange++ < 10) r.lines += "        number: ${x.phone.take(60)}" } }
            if (!map.covers(x.at, PlaceBuild.BEYOND / 1e6 + 1e-6)) { if (outside++ < 10) r.lines += "        outside: ${x.kind} \"${x.name}\" ${x.at}" }
        }
        r.check(outside == 0, "${map.places.count} places, all on this map")
        r.check(strange == 0, "$phones phone numbers, only digits (no * or # codes)")
        r.check(map.roads.bans.all { b -> b.at in 0 until nodes && b.banned.all { it / 2 < roads.edgeCount } }, "${map.roads.bans.size} turn bans")
        MapCursor(map.all(Section.META)).let { it.text(); repeat(4) { _ -> it.sint() }; r.check(!it.left, "the description holds only the date and the borders") }
        r.check(programs.isEmpty(), "no unpacked tile begins like a program" + programs.take(5).joinToString(prefix = " "))
        return r
    }

    @JvmStatic
    fun main(args: Array<String>) {
        val r = try { audit(File(args[0]), args.getOrNull(1)?.let(::File)) } catch (e: Exception) { println("  WRONG the map cannot be read: $e"); exitProcess(1) }
        r.lines.forEach(::println)
        println(if (r.bad == 0) "Only map data." else "${r.bad} wrong"); exitProcess(if (r.bad == 0) 0 else 1)
    }
}
