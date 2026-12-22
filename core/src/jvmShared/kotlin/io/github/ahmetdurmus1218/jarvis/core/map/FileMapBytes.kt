package io.github.ahmetdurmus1218.jarvis.core.map

import java.io.File
import java.io.RandomAccessFile
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel
import java.util.zip.Inflater

/** A map file mapped into memory: only the touched pages are read from the disk. Works on files over 2 GB. */
class FileMapBytes(file: File) : MapBytes {
    override val size: Long = file.length()
    private val parts: Array<MappedByteBuffer> = RandomAccessFile(file, "r").use { f ->
        // Pieces of 1 GB, each a little longer so that a number or a short text never crosses an edge.
        Array(((size + PIECE - 1) / PIECE).toInt()) { i -> f.channel.map(FileChannel.MapMode.READ_ONLY, i * PIECE, minOf(PIECE + 16, size - i * PIECE)) }
    }

    override fun u8(at: Long): Int = parts[(at shr SHIFT).toInt()].get((at and MASK).toInt()).toInt() and 0xff
    override fun i32(at: Long): Int = parts[(at shr SHIFT).toInt()].getInt((at and MASK).toInt())

    override fun read(at: Long, count: Int): ByteArray {
        val out = ByteArray(count)
        var done = 0
        while (done < count) {
            val p = at + done
            val b = parts[(p shr SHIFT).toInt()].duplicate()
            b.position((p and MASK).toInt())
            val n = minOf(count - done, b.remaining(), (PIECE - (p and MASK)).toInt())
            if (n <= 0) throw RickMap.Broken("Harita dosyası eksik")
            b.get(out, done, n)
            done += n
        }
        return out
    }

    override fun inflate(packed: ByteArray, size: Int): ByteArray {
        val out = ByteArray(size)
        val z = Inflater(true)
        try {
            z.setInput(packed)
            var n = 0
            while (n < size) { val k = z.inflate(out, n, size - n); if (k <= 0) throw RickMap.Broken("Harita karesi açılamadı"); n += k }
        } finally {
            z.end()
        }
        return out
    }

    private companion object {
        const val SHIFT = 30
        const val PIECE = 1L shl SHIFT
        const val MASK = PIECE - 1
    }
}
