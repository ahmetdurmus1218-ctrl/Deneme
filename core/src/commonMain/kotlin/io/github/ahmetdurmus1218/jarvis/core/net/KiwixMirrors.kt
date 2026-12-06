package io.github.ahmetdurmus1218.jarvis.core.net

/**
 * Kiwix publishes every library file on official mirrors (the list download.kiwix.org itself
 * redirects to). One file can be fetched from several of them at once: pieces are written at their
 * own position and the whole file is still checked against the locked SHA-256, so a mirror can only
 * make a download faster, never change what ends up on disk.
 *
 * Measured on 2026-12-06: the main server gives about 1 MB/s per connection, the mirrors 7-17 MB/s.
 * Only strings here: the downloader checks each mirror (does it have the file, at the locked size?)
 * before using it.
 */
object KiwixMirrors {
    private val MAIN_HOSTS = setOf("download.kiwix.org", "mirror.download.kiwix.org")

    /** Mirror URL prefixes; the file's path below download.kiwix.org/ is appended. */
    private val MIRRORS = listOf(
        "https://ftp.nluug.nl/pub/kiwix/",
        "https://mirrors.dotsrc.org/kiwix/",
        "https://wi.mirror.driftle.ss/kiwix/",
        "https://ny.mirror.driftle.ss/kiwix/",
    )

    /** Wikimedia also mirrors the Wikipedia and Wikibooks files. */
    private const val WIKIMEDIA = "https://dumps.wikimedia.org/kiwix/"
    private val WIKIMEDIA_DIRS = listOf("zim/wikipedia/", "zim/wikibooks/")

    /**
     * Mirror URLs for [url], best first, or an empty list when it is not a Kiwix library file. The
     * original [url] is not included: it stays the fallback when no mirror has the file.
     */
    fun mirrorsFor(url: String): List<String> {
        val u = DownloadPolicy.parse(url) ?: return emptyList()
        if (u.scheme != "https" || u.host !in MAIN_HOSTS) return emptyList()
        val path = u.path.removePrefix("/")
        if (!path.startsWith("zim/") || path.contains("..") || path.contains("//")) return emptyList()
        if (!Regex("^[A-Za-z0-9._/-]+$").matches(path)) return emptyList()
        val list = MIRRORS.map { it + path }
        return if (WIKIMEDIA_DIRS.any { path.startsWith(it) }) list + (WIKIMEDIA + path) else list
    }
}
