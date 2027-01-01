package io.github.ahmetdurmus1218.jarvis.core.models

import io.github.ahmetdurmus1218.jarvis.core.net.DownloadPolicy

/**
 * A model that is a folder of many files (D169): Qwen4 35B for the phone's AI chip has hundreds. The list is part of both
 * apps, like models.lock.json, and names every file and the SHA-256 of every piece of it; nothing outside it is ever fetched
 * or used. What lies between the pieces of a file is empty: it is not downloaded and takes no room on the phone.
 */
class FileBundle private constructor(val files: List<File>, val pieces: List<Piece>, /** The list as it is written. */ val text: String) {
    class File(val index: Int, val name: String, val url: String, val size: Long)

    /** [length] bytes of [file] from [offset] on. */
    class Piece(val index: Int, val file: File, val offset: Long, val length: Long, val sha256: String)

    /** What is really downloaded and stored. */
    val bytes: Long by lazy { pieces.sumOf { it.length } }

    /** Bytes of the pieces that [done] says are complete. */
    fun bytesOf(done: PieceSet): Long = pieces.sumOf { if (done[it.index]) it.length else 0L }

    companion object {
        /** The kind of a [LockedItem] that is a folder and a brain on the phone's AI chip. */
        const val CHIP_BRAIN = "llm-chip"
        /** One file that stays in the phone's storage while the brain works (the 26B, D176). */
        const val STORAGE_BRAIN = "llm-expert"
        /** Brains that answer only while the user has picked them. */
        val HAND_PICKED = setOf(CHIP_BRAIN, STORAGE_BRAIN)

        private val NAME = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,99}$")
        /** A piece is fetched again as a whole when a connection drops. */
        const val MAX_PIECE = 64L shl 20

        /**
         * Lines: "B address" (the folder the next files lie in), "F name size", then the file's pieces "offset length sha256".
         * Every rule is checked here, so a list that breaks one cannot be used at all.
         */
        fun parse(text: String): FileBundle {
            val files = ArrayList<File>()
            val pieces = ArrayList<Piece>()
            val names = HashSet<String>()
            var base = ""
            var end = 0L
            for (line in text.lineSequence()) {
                if (line.isEmpty()) continue
                val a = line.split(' ')
                when {
                    a[0] == "B" && a.size == 2 -> {
                        base = a[1]
                        val v = DownloadPolicy.checkUrl(base)
                        require(v is DownloadPolicy.Verdict.Allowed && !base.endsWith("/")) { "Listede izin verilmeyen adres" }
                    }
                    a[0] == "F" && a.size == 3 -> {
                        val name = a[1]
                        val size = a[2].toLong()
                        require(base.isNotEmpty() && size >= 0) { "Liste bozuk" } // some files are empty on purpose
                        require(NAME.matches(name) && ".." !in name && DownloadPolicy.FORBIDDEN_EXTENSIONS.none { name.lowercase().endsWith(it) }) { "Listede yasaklı dosya: $name" }
                        // On some file systems "a" and "A" are one file.
                        require(names.add(name.lowercase())) { "Listede iki kez: $name" }
                        files += File(files.size, name, "$base/$name", size)
                        end = 0
                    }
                    a.size == 3 -> {
                        val file = requireNotNull(files.lastOrNull()) { "Liste bozuk" }
                        val p = Piece(pieces.size, file, a[0].toLong(), a[1].toLong(), a[2])
                        require(p.offset >= end && p.length in 1..MAX_PIECE && p.length <= file.size && p.offset <= file.size - p.length) { "Listede yanlış parça: ${file.name}" }
                        require(DownloadPolicy.isSha256(p.sha256)) { "Listede yanlış özet: ${file.name}" }
                        end = p.offset + p.length
                        pieces += p
                    }
                    else -> throw IllegalArgumentException("Liste bozuk")
                }
            }
            require(pieces.isNotEmpty()) { "Liste boş" }
            return FileBundle(files, pieces, text)
        }

        private val byId: Map<String, Lazy<FileBundle>> = mapOf(
            "llm-qwen4-35b-chip" to lazy { parse(QWEN4_CHIP_FILES) },
        )

        /** The files of [item], or null when it is one ordinary file. */
        fun of(item: LockedItem): FileBundle? = if (item.kind == CHIP_BRAIN) byId[item.id]?.value else null
    }
}

/** Which pieces of a [FileBundle] are complete. Kept as text next to the files. */
class PieceSet(val count: Int) {
    private val bits = ByteArray((count + 7) / 8)

    operator fun get(i: Int): Boolean = i in 0 until count && (bits[i shr 3].toInt() shr (i and 7)) and 1 == 1

    operator fun set(i: Int, on: Boolean) {
        require(i in 0 until count)
        val bit = 1 shl (i and 7)
        bits[i shr 3] = (if (on) bits[i shr 3].toInt() or bit else bits[i shr 3].toInt() and bit.inv()).toByte()
    }

    val full: Boolean get() = (0 until count).all { get(it) }

    fun encode(): String = "$count|" + bits.joinToString("") { ((it.toInt() and 0xFF) + 0x100).toString(16).substring(1) }

    companion object {
        /** What [text] says for a list of [count] pieces; null when it is not a record of such a list. */
        fun decode(text: String?, count: Int): PieceSet? {
            val (n, hex) = text?.trim()?.split('|')?.takeIf { it.size == 2 } ?: return null
            if (n.toIntOrNull() != count || hex.length != (count + 7) / 8 * 2) return null
            val out = PieceSet(count)
            for (i in out.bits.indices) out.bits[i] = (hex.substring(i * 2, i * 2 + 2).toIntOrNull(16) ?: return null).toByte()
            return out
        }
    }
}
