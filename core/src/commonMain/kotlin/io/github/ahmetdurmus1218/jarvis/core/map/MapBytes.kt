package io.github.ahmetdurmus1218.jarvis.core.map

/** Random access to the map file: the phone and the PC map it into memory, tests keep it in an array. */
interface MapBytes {
    val size: Long
    fun u8(at: Long): Int
    /** Big-endian 32 bits. */
    fun i32(at: Long): Int
    fun read(at: Long, count: Int): ByteArray
    /** Undoes the deflate packing of a drawing tile; [size]: its unpacked length. */
    fun inflate(packed: ByteArray, size: Int): ByteArray
    fun close() {}
}

/** Reads the small parts of the format (variable-length numbers, texts) one after another. */
class MapCursor(private val b: ByteArray, var at: Int = 0) {
    val left: Boolean get() = at < b.size
    fun u8(): Int = b[at++].toInt() and 0xff
    fun uint(): Int {
        var r = 0
        var shift = 0
        while (true) {
            val x = b[at++].toInt()
            r = r or ((x and 0x7f) shl shift)
            if (x >= 0) return r
            shift += 7
            if (shift > 28) throw RickMap.Broken("Harita dosyası bozuk")
        }
    }
    /** How many things follow, each at least [each] bytes long: a damaged number never asks for more memory than the file has. */
    fun count(each: Int = 1): Int = uint().also { if (it < 0 || it > (b.size - at) / each) throw RickMap.Broken("Harita dosyası bozuk") }
    fun sint(): Int = uint().let { (it ushr 1) xor -(it and 1) }
    fun text(): String { val n = count(); return b.decodeToString(at, at + n).also { at += n } }
}

/** The writing side of [MapCursor], a growing byte array. */
class MapSink(start: Int = 256) {
    var data = ByteArray(start); private set
    var size = 0; private set
    private fun room(n: Int) { if (size + n > data.size) data = data.copyOf(maxOf(data.size * 2, size + n)) }
    fun u8(v: Int) { room(1); data[size++] = v.toByte() }
    fun i32(v: Int) { room(4); for (s in intArrayOf(24, 16, 8, 0)) data[size++] = (v ushr s).toByte() }
    fun uint(v: Int) { var x = v; while (x and 0x7f.inv() != 0) { u8((x and 0x7f) or 0x80); x = x ushr 7 }; u8(x) }
    fun sint(v: Int) = uint((v shl 1) xor (v shr 31))
    fun bytes(b: ByteArray, from: Int = 0, count: Int = b.size) { room(count); b.copyInto(data, size, from, from + count); size += count }
    fun text(s: String) { val b = s.encodeToByteArray(); uint(b.size); bytes(b) }
    fun toByteArray(): ByteArray = data.copyOf(size)
    fun clear() { size = 0 }
}
