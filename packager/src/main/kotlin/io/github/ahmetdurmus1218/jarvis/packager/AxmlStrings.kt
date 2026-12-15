package io.github.ahmetdurmus1218.jarvis.packager

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Replaces strings in a compiled (binary) AndroidManifest.xml. Only the string pool changes: the strings
 * keep their order and number, so every reference into the pool (attribute names, values, the resource
 * map) stays right; the pool is written again with its new offsets and the file's size is corrected.
 */
object AxmlStrings {
    private const val XML_TYPE = 0x0003
    private const val POOL_TYPE = 0x0001
    private const val UTF8_FLAG = 0x100

    /** Every string of the pool, in order. */
    fun read(axml: ByteArray): List<String> = pool(axml).strings

    /** [axml] with each string equal to a key of [replace] replaced by its value. */
    fun replace(axml: ByteArray, replace: Map<String, String>): ByteArray {
        val p = pool(axml)
        val strings = p.strings.map { replace[it] ?: it }
        val newPool = writePool(strings, p.flags)
        val out = ByteArrayOutputStream(axml.size + 256)
        val rest = axml.copyOfRange(p.start + p.size, axml.size)
        val total = 8 + newPool.size + rest.size
        out.write(le16(XML_TYPE)); out.write(le16(8)); out.write(le32(total))
        out.write(newPool)
        out.write(rest)
        return out.toByteArray()
    }

    private class Pool(val start: Int, val size: Int, val flags: Int, val strings: List<String>)

    private fun pool(axml: ByteArray): Pool {
        val b = ByteBuffer.wrap(axml).order(ByteOrder.LITTLE_ENDIAN)
        require(axml.size >= 8 && (b.getShort(0).toInt() and 0xFFFF) == XML_TYPE) { "not a binary XML file" }
        val start = b.getShort(2).toInt() and 0xFFFF
        require((b.getShort(start).toInt() and 0xFFFF) == POOL_TYPE) { "the string pool is not the first chunk" }
        val headerSize = b.getShort(start + 2).toInt() and 0xFFFF
        val size = b.getInt(start + 4)
        val count = b.getInt(start + 8)
        val styles = b.getInt(start + 12)
        val flags = b.getInt(start + 16)
        val stringsStart = b.getInt(start + 20)
        require(styles == 0) { "styled strings are not expected in a manifest" }
        val utf8 = flags and UTF8_FLAG != 0
        val strings = (0 until count).map { i ->
            val at = start + stringsStart + b.getInt(start + headerSize + i * 4)
            if (utf8) readUtf8(b, at) else readUtf16(b, at)
        }
        return Pool(start, size, flags, strings)
    }

    private fun readUtf16(b: ByteBuffer, at: Int): String {
        var p = at
        var len = b.getShort(p).toInt() and 0xFFFF; p += 2
        if (len and 0x8000 != 0) { len = ((len and 0x7FFF) shl 16) or (b.getShort(p).toInt() and 0xFFFF); p += 2 }
        val chars = CharArray(len) { b.getChar(p + it * 2) }
        return String(chars)
    }

    private fun readUtf8(b: ByteBuffer, at: Int): String {
        var p = at
        // UTF-16 length (skipped), then the UTF-8 byte length; each one or two bytes.
        p += if (b.get(p).toInt() and 0x80 != 0) 2 else 1
        var n = b.get(p).toInt() and 0xFF
        if (n and 0x80 != 0) { n = ((n and 0x7F) shl 8) or (b.get(p + 1).toInt() and 0xFF); p += 2 } else p += 1
        val bytes = ByteArray(n) { b.get(p + it) }
        return String(bytes, Charsets.UTF_8)
    }

    private fun writePool(strings: List<String>, flags: Int): ByteArray {
        val utf8 = flags and UTF8_FLAG != 0
        val data = ByteArrayOutputStream()
        val offsets = IntArray(strings.size)
        for ((i, s) in strings.withIndex()) {
            offsets[i] = data.size()
            if (utf8) {
                val bytes = s.toByteArray(Charsets.UTF_8)
                writeLen8(data, s.length); writeLen8(data, bytes.size)
                data.write(bytes); data.write(0)
            } else {
                val n = s.length
                if (n > 0x7FFF) { data.write(le16(((n shr 16) and 0x7FFF) or 0x8000)); data.write(le16(n and 0xFFFF)) } else data.write(le16(n))
                for (c in s) data.write(le16(c.code))
                data.write(le16(0))
            }
        }
        while (data.size() % 4 != 0) data.write(0)
        val headerSize = 28
        val stringsStart = headerSize + strings.size * 4
        val size = stringsStart + data.size()
        val out = ByteArrayOutputStream(size)
        out.write(le16(POOL_TYPE)); out.write(le16(headerSize)); out.write(le32(size))
        out.write(le32(strings.size)); out.write(le32(0)); out.write(le32(flags and 0x1.inv())) // no longer sorted
        out.write(le32(stringsStart)); out.write(le32(0))
        for (o in offsets) out.write(le32(o))
        out.write(data.toByteArray())
        return out.toByteArray()
    }

    private fun writeLen8(out: ByteArrayOutputStream, n: Int) {
        require(n <= 0x7FFF) { "string too long" }
        if (n > 0x7F) { out.write(((n shr 8) and 0x7F) or 0x80); out.write(n and 0xFF) } else out.write(n)
    }

    private fun le16(v: Int) = byteArrayOf((v and 0xFF).toByte(), ((v shr 8) and 0xFF).toByte())
    private fun le32(v: Int) = byteArrayOf((v and 0xFF).toByte(), ((v shr 8) and 0xFF).toByte(), ((v shr 16) and 0xFF).toByte(), ((v shr 24) and 0xFF).toByte())
}
