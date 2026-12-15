package io.github.ahmetdurmus1218.jarvis.core.knowledge

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipException
import java.util.zip.ZipInputStream

internal actual fun unzipParts(
    zip: ByteArray,
    want: (String) -> Boolean,
    maxPartBytes: Long,
    maxTotalBytes: Long,
    maxEntries: Int,
): Map<String, ByteArray> {
    val parts = LinkedHashMap<String, ByteArray>()
    var total = 0L
    var entries = 0
    try {
        ZipInputStream(ByteArrayInputStream(zip)).use { stream ->
            val chunk = ByteArray(1 shl 15)
            while (true) {
                val entry = stream.nextEntry ?: break
                require(++entries <= maxEntries) { "belgenin içinde çok fazla parça var" }
                if (entry.isDirectory || !want(entry.name)) continue
                val out = ByteArrayOutputStream()
                var size = 0L
                while (true) {
                    val n = stream.read(chunk)
                    if (n < 0) break
                    size += n
                    total += n
                    require(size <= maxPartBytes && total <= maxTotalBytes) { "belge açılınca çok büyüyor" }
                    out.write(chunk, 0, n)
                }
                parts[entry.name] = out.toByteArray()
            }
        }
    } catch (e: ZipException) {
        throw IllegalArgumentException("belge bozuk ya da bu biçimde değil")
    }
    return parts
}
