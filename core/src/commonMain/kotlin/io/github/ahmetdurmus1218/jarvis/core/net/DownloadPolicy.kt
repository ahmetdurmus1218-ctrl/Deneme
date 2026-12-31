package io.github.ahmetdurmus1218.jarvis.core.net

import io.github.ahmetdurmus1218.jarvis.core.models.FileBundle
import io.github.ahmetdurmus1218.jarvis.core.models.LockedItem
import io.github.ahmetdurmus1218.jarvis.core.models.Platform

/**
 * The rules every download must pass (section 3.2), shared by the Android gate and the desktop
 * "rick-kapi". This file only checks strings; it contains no networking code.
 */
object DownloadPolicy {

    /** Exact hosts and "*.suffix" wildcards. */
    val ALLOWED_HOSTS: List<String> = listOf(
        "huggingface.co", "*.huggingface.co", "hf.co", "*.hf.co",
        "download.kiwix.org", "*.download.kiwix.org",
        // Kiwix's official mirrors (listed by download.kiwix.org itself): the same files, faster, and
        // every byte is still checked against the locked SHA-256.
        "wi.mirror.driftle.ss", "ny.mirror.driftle.ss", "ftp.nluug.nl", "mirrors.dotsrc.org", "dumps.wikimedia.org",
        "github.com", "objects.githubusercontent.com", "release-assets.githubusercontent.com",
        // Google's official MediaPipe model files (hand and face tracking).
        "storage.googleapis.com",
    )

    // .safetensors (D71): tensors and a JSON header only, no code (unlike PyTorch .bin pickles).
    // .tensors (D79): raw tensor bytes cut from a locked file at a locked byte range. No header and no
    // code: only Rick's own bundled graphs read them, at offsets those graphs name.
    // .onnx_data (D109): an .onnx file's weights kept beside it (raw tensor bytes the .onnx names by offset;
    // no code). Needed for ONNX models over 2 GB or split by their exporter.
    val ALLOWED_EXTENSIONS: List<String> = listOf(".litertlm", ".onnx", ".gguf", ".zim", ".tar.bz2", ".json", ".txt", ".task", ".tflite", ".safetensors", ".tensors", ".onnx_data", ".rickmap")

    /** Only for pinned desktop binaries (llama-server, kiwix-serve), never on Android. */
    val DESKTOP_BINARY_EXTENSIONS: List<String> = listOf(".zip")

    val FORBIDDEN_EXTENSIONS: List<String> = listOf(
        ".apk", ".aab", ".dex", ".so", ".jar", ".exe", ".dll", ".msi", ".bat", ".cmd", ".ps1", ".sh", ".com", ".scr",
    )

    /** Hard upper bound for any single file (largest locked model is ~6 GB). */
    const val MAX_BYTES: Long = 16L * 1024 * 1024 * 1024

    /** Max redirect hops; every hop must pass [checkUrl] as well. */
    const val MAX_REDIRECTS = 5

    sealed interface Verdict {
        data object Allowed : Verdict
        data class Denied(val reason: String) : Verdict
    }

    fun hostAllowed(host: String): Boolean {
        val h = host.lowercase().trimEnd('.')
        return ALLOWED_HOSTS.any { pattern ->
            if (pattern.startsWith("*.")) {
                val suffix = pattern.substring(1) // ".hf.co"
                h.endsWith(suffix) && h.length > suffix.length && !h.removeSuffix(suffix).contains('/')
            } else {
                h == pattern
            }
        }
    }

    data class ParsedUrl(val scheme: String, val host: String, val port: Int?, val path: String)

    /** Minimal, strict URL parser: scheme://host[:port]/path?query (no userinfo allowed). */
    fun parse(url: String): ParsedUrl? {
        val m = Regex("^([a-zA-Z][a-zA-Z0-9+.-]*)://([^/?#]*)([^?#]*)(\\?[^#]*)?(#.*)?$").matchEntire(url.trim()) ?: return null
        val authority = m.groupValues[2]
        if (authority.isEmpty() || authority.contains('@')) return null
        val host: String
        val port: Int?
        if (authority.contains(':')) {
            host = authority.substringBefore(':')
            port = authority.substringAfter(':').toIntOrNull() ?: return null
        } else {
            host = authority
            port = null
        }
        if (!Regex("^[a-zA-Z0-9.-]+$").matches(host)) return null
        return ParsedUrl(m.groupValues[1].lowercase(), host.lowercase(), port, m.groupValues[3])
    }

    /** Checks a URL (initial request or redirect target). */
    fun checkUrl(url: String): Verdict {
        val u = parse(url) ?: return Verdict.Denied("Geçersiz adres")
        if (u.scheme != "https") return Verdict.Denied("Yalnızca HTTPS izinli")
        if (u.port != null && u.port != 443) return Verdict.Denied("Standart dışı port")
        if (!hostAllowed(u.host)) return Verdict.Denied("İzin listesinde olmayan alan adı: ${u.host}")
        return Verdict.Allowed
    }

    fun checkFileName(fileName: String, platform: Platform, kind: String): Verdict {
        val n = fileName.lowercase()
        if (n.contains('/') || n.contains('\\') || n.startsWith(".")) return Verdict.Denied("Geçersiz dosya adı")
        if (FORBIDDEN_EXTENSIONS.any { n.endsWith(it) }) return Verdict.Denied("Yasaklı dosya türü")
        if (ALLOWED_EXTENSIONS.any { n.endsWith(it) }) return Verdict.Allowed
        if (platform == Platform.DESKTOP && kind == "binary" && DESKTOP_BINARY_EXTENSIONS.any { n.endsWith(it) }) return Verdict.Allowed
        return Verdict.Denied("İzin verilmeyen dosya türü")
    }

    /** Full pre-flight check of a locked item before any network request. */
    fun check(item: LockedItem, platform: Platform, urlCheck: (String) -> Verdict = ::checkUrl): Verdict {
        if (platform.key !in item.platforms) return Verdict.Denied("Bu öğe bu platform için değil")
        if (item.kind == FileBundle.CHIP_BRAIN) return checkBundle(item)
        urlCheck(item.url).let { if (it is Verdict.Denied) return it }
        checkFileName(item.fileName, platform, item.kind).let { if (it is Verdict.Denied) return it }
        if (item.size <= 0 || item.size > MAX_BYTES) return Verdict.Denied("Boyut sınırı aşıldı")
        if (item.offset < 0 || item.offset > Long.MAX_VALUE - item.size) return Verdict.Denied("Geçersiz dosya parçası")
        if (!isSha256(item.sha256)) return Verdict.Denied("Geçersiz SHA-256")
        return Verdict.Allowed
    }

    /** The whole of a folder of many files may be this large (D169); each of its files is in the apps' own list. */
    const val MAX_BUNDLE_BYTES: Long = 24L * 1024 * 1024 * 1024

    /**
     * A model that is a folder of files (D169). Its files have names of their own ("0.net", "words.q8"), so the extension
     * list cannot help here; what counts instead is that every file, its address and the SHA-256 of every piece stand in
     * the list that both apps carry ([FileBundle.parse] refuses a list with a forbidden name or address).
     */
    private fun checkBundle(item: LockedItem): Verdict {
        val bundle = runCatching { FileBundle.of(item) }.getOrNull() ?: return Verdict.Denied("Dosya listesi yok")
        if (!Regex("^[a-z0-9-]{1,60}$").matches(item.fileName)) return Verdict.Denied("Geçersiz klasör adı")
        if (item.size != bundle.bytes || item.size > MAX_BUNDLE_BYTES) return Verdict.Denied("Boyut sınırı aşıldı")
        if (bundle.files.any { checkUrl(it.url) is Verdict.Denied } || checkUrl(item.url) is Verdict.Denied) return Verdict.Denied("İzin listesinde olmayan adres")
        if (!isSha256(item.sha256)) return Verdict.Denied("Geçersiz SHA-256")
        return Verdict.Allowed
    }

    fun isSha256(s: String): Boolean = s.length == 64 && s.all { it in '0'..'9' || it in 'a'..'f' }

    /**
     * The Range header for bytes `from until to` of [item] (to = null: up to its end). For a part of a
     * larger file (D79) the range is moved by [LockedItem.offset] and always closed, so the server never
     * sends more than the part; for a whole file "bytes=from-" as before.
     */
    fun rangeHeader(item: LockedItem, from: Long, to: Long? = null): String =
        if (item.offset == 0L && to == null) "bytes=$from-"
        else "bytes=${item.offset + from}-${item.offset + (to ?: item.size) - 1}"

    /** Bytes the server may send for [item]: the exact locked size. */
    fun maxBytesFor(item: LockedItem): Long = item.size
}
