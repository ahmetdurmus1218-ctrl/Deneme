package io.github.ahmetdurmus1218.jarvis.core.models

import java.io.File
import java.security.MessageDigest

/** The second look at one installed file (D145), the same on the phone and the PC. */
object InstalledFile {
    /**
     * Reads [file] from start to end. [marker] is the "<file>.verified" note: a file with a note but another size
     * is damaged too. [onBytes] gets the bytes read so far; [keepGoing] false stops with null.
     */
    fun check(file: File, marker: File, item: LockedItem, onBytes: (Long) -> Unit = {}, keepGoing: () -> Boolean = { true }): FileState? {
        if (!marker.isFile) return FileState.MISSING
        if (!file.isFile || file.length() != item.size) return FileState.DAMAGED
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(1 shl 20)
        var total = 0L
        try {
            file.inputStream().use { input ->
                while (true) {
                    if (!keepGoing()) return null
                    val n = input.read(buf)
                    if (n < 0) break
                    md.update(buf, 0, n)
                    total += n
                    onBytes(total)
                }
            }
        } catch (_: java.io.IOException) {
            return FileState.DAMAGED // the disk cannot give the bytes back
        }
        val sha = md.digest().joinToString("") { "%02x".format(it) }
        return if (total == item.size && sha.equals(item.sha256, ignoreCase = true)) FileState.SOUND else FileState.DAMAGED
    }

    /**
     * A damaged file stops counting as installed at once (its note goes), then moves into [aside]. One that is open
     * in another program (Windows) stays where it is; without the note it is not used, and a new download replaces it.
     */
    fun setAside(file: File, marker: File, aside: File) {
        marker.delete()
        if (!file.isFile) return
        aside.mkdirs()
        var to = File(aside, file.name)
        var n = 2
        while (to.exists()) to = File(aside, "${file.nameWithoutExtension}-${n++}.${file.extension.ifEmpty { "bin" }}")
        file.renameTo(to)
    }
}
