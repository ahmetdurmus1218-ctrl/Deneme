package io.github.ahmetdurmus1218.jarvis.core.pc

import io.github.ahmetdurmus1218.jarvis.core.text.Turkish

/**
 * Finds a control by the name the user said. Close is not enough to press: when two controls fit equally well Rick asks
 * which one, and when none fits well it says so.
 */
object PcNames {
    sealed interface Found {
        data class One(val element: PcElement, val score: Double) : Found
        data class Many(val elements: List<PcElement>) : Found
        data object None : Found
    }

    /** Below this a name is not what was said. */
    const val ENOUGH = 0.72
    /** Two hits closer than this are equally good. */
    private const val TIE = 0.04

    /** Lower case ASCII words only: "Şimdi satın al!" → "simdi satin al". */
    fun fold(text: String): String = Turkish.normalize(text).replace(Regex("[^a-z0-9 ]"), " ").replace(Regex(" +"), " ").trim()

    private val ENDINGS = listOf(
        "sina", "sine", "suna", "sune", "sini", "sunu", "sinin", "ndan", "nden", "yi", "yu", "ye", "ya", "ni", "nu", "ne", "na", "si", "su",
        "dan", "den", "tan", "ten", "da", "de", "ta", "te", "i", "u", "e", "a",
    )

    /** [said] and the same without a case ending on its last word ("Kaydet'e", "ayarlara", "sepeti"). */
    fun forms(said: String): List<String> {
        val out = linkedSetOf<String>()
        // The user's own apostrophe says where the name ends: "Kaydet'e", "Word'ü".
        val cut = Regex("^(.*\\S)['’]\\p{L}{1,5}$").matchEntire(said.trim())?.groupValues?.get(1)
        if (cut != null) out += fold(cut)
        val whole = fold(said)
        out += whole
        val last = whole.substringAfterLast(' ')
        val head = whole.removeSuffix(last)
        for (e in ENDINGS) if (last.length - e.length >= 3 && last.endsWith(e)) out += head + last.dropLast(e.length)
        return out.filter { it.isNotEmpty() }
    }

    /** 0..1: how well [name] fits [want] (both folded). */
    internal fun score(want: String, name: String): Double {
        if (want.isEmpty() || name.isEmpty()) return 0.0
        if (want == name) return 1.0
        if (want.replace(" ", "") == name.replace(" ", "")) return 0.99
        val w = want.split(' ')
        val n = name.split(' ')
        // How much of the name was said: "gönder" fits "Gönder (Ctrl+Enter)" better than a long sentence with that word in it.
        val share = w.size.toDouble() / n.size.coerceAtLeast(w.size)
        val at = (0..n.size - w.size).firstOrNull { i -> w.indices.all { n[i + it] == w[it] } }
        if (at != null) return 0.80 + 0.12 * share + if (at == 0) 0.05 else 0.0
        if (w.all { it in n }) return 0.76 + 0.12 * share
        if (w.all { a -> n.any { b -> b == a || (a.length >= 4 && b.startsWith(a)) } }) return 0.72 + 0.12 * share
        // A slip in hearing or typing: only for names of about the same length.
        val far = distance(want, name)
        val like = 1.0 - far.toDouble() / maxOf(want.length, name.length)
        if (want.length >= 5 && like >= 0.8) return 0.74 + (like - 0.8)
        return 0.0
    }

    /** The control called [said]. [kind]: what the user called it ("düğmesi"), a preference and not a must. */
    fun find(said: String, elements: List<PcElement>, kind: PcRole? = null): Found {
        val wants = forms(said)
        val scored = elements.filter { it.enabled && it.name.isNotBlank() }.mapNotNull { e ->
            val name = fold(e.name)
            var s = wants.mapIndexed { i, want -> score(want, name) - if (i == 0) 0.0 else 0.005 }.maxOrNull() ?: 0.0
            if (s < ENOUGH) return@mapNotNull null
            if (kind != null) s += if (e.role == kind || (kind == PcRole.BUTTON && e.role in setOf(PcRole.CHECK, PcRole.MENU))) 0.05 else 0.0
            if (e.role == PcRole.OTHER) s -= 0.06
            if (!e.onScreen) s -= 0.05
            if (e.fromPicture) s -= 0.05
            if (s < ENOUGH - 0.05) null else e to s
        }.sortedByDescending { it.second }
        val best = scored.firstOrNull() ?: return Found.None
        val close = distinct(scored.filter { best.second - it.second < TIE }.map { it.first })
        return if (close.size == 1) Found.One(close[0], best.second) else Found.Many(close)
    }

    /** One control often shows up twice (a link inside a list row, both with its name): the same name in the same place is one. */
    internal fun distinct(list: List<PcElement>): List<PcElement> {
        val out = mutableListOf<PcElement>()
        for (e in list) {
            val twin = out.indexOfFirst { fold(it.name) == fold(e.name) && (overlaps(it, e) || (it.url != null && it.url == e.url)) }
            if (twin < 0) out += e else if (rank(e) < rank(out[twin])) out[twin] = e
        }
        return out
    }

    private fun rank(e: PcElement) = when (e.role) {
        PcRole.BUTTON, PcRole.LINK, PcRole.CHECK, PcRole.RADIO, PcRole.TAB -> 0
        PcRole.MENU, PcRole.FIELD -> 1
        PcRole.ITEM -> 2
        PcRole.OTHER -> 3
    }

    private fun overlaps(a: PcElement, b: PcElement): Boolean {
        val w = minOf(a.x + a.w, b.x + b.w) - maxOf(a.x, b.x)
        val h = minOf(a.y + a.h, b.y + b.h) - maxOf(a.y, b.y)
        if (w <= 0 || h <= 0) return false
        val small = minOf(a.w.toLong() * a.h, b.w.toLong() * b.h).coerceAtLeast(1)
        return w.toLong() * h * 2 >= small
    }

    private val VIDEO_URL = Regex("(?:youtube\\.com/(?:watch\\?|shorts/)|youtu\\.be/|dailymotion\\.com/video/|vimeo\\.com/\\d)")

    /** "İlk video", "ikinci sonuç", "üçüncü bağlantı": the [n]th (from 1; -1 = last) of its kind, in reading order. */
    fun nth(kind: PcNth, n: Int, screen: PcScreen): PcElement? {
        val links = screen.elements.filter { it.enabled && it.role == PcRole.LINK && it.name.isNotBlank() }
        val list = when (kind) {
            PcNth.VIDEO -> links.filter { l -> l.url?.let { VIDEO_URL.containsMatchIn(it) } == true }.groupBy { l -> videoOf(l.url!!) }.values
                // The picture and the title are both links to the same video: the title says more.
                .map { same -> same.maxBy { it.name.length } }
                // A video app's rows have no address, but their names say how long the video is.
                .ifEmpty { distinct(screen.elements.filter { it.enabled && it.onScreen && it.role != PcRole.OTHER && PhoneApps.isVideo(it.name) }) }
            PcNth.RESULT -> links.filter { l -> fold(l.name).length >= 12 && (l.url == null || !isSearchPage(l.url)) }
                .distinctBy { it.url ?: it.name }
            PcNth.LINK -> links
            PcNth.BUTTON -> screen.elements.filter { it.enabled && it.role == PcRole.BUTTON && it.name.isNotBlank() }
            PcNth.TAB -> screen.elements.filter { it.enabled && it.role == PcRole.TAB }
        }.sortedWith(compareBy({ it.y / ROW }, { it.x }))
        return if (n == -1) list.lastOrNull() else list.getOrNull(n - 1)
    }

    private fun videoOf(url: String): String = Regex("(?:[?&]v=|shorts/|youtu\\.be/|video/|vimeo\\.com/)([\\w-]+)").find(url)?.groupValues?.get(1) ?: url

    private fun isSearchPage(url: String): Boolean {
        val host = url.substringAfter("://").substringBefore('/').removePrefix("www.")
        return host.startsWith("google.") || host.endsWith(".google.com") || host == "bing.com" || host.endsWith("yandex.com.tr") || host == "duckduckgo.com" || url.startsWith("javascript:")
    }

    /** Where a control is, in words, to tell two of the same name apart. */
    fun place(e: PcElement, w: PcWindow): String {
        if (w.w <= 0 || w.h <= 0) return ""
        val cx = (e.x + e.w / 2 - w.x).toDouble() / w.w
        val cy = (e.y + e.h / 2 - w.y).toDouble() / w.h
        val v = if (cy < 0.33) "üstte" else if (cy > 0.67) "altta" else "ortada"
        val h = if (cx < 0.33) "solda" else if (cx > 0.67) "sağda" else ""
        return if (v == "ortada" && h.isEmpty()) "ortada" else listOf(v.takeIf { it != "ortada" }, h.takeIf { it.isNotEmpty() }).filterNotNull().joinToString(" ")
    }

    internal fun distance(a: String, b: String): Int {
        var prev = IntArray(b.length + 1) { it }
        for (i in a.indices) {
            val row = IntArray(b.length + 1)
            row[0] = i + 1
            for (j in b.indices) row[j + 1] = minOf(row[j] + 1, prev[j + 1] + 1, prev[j] + if (a[i] == b[j]) 0 else 1)
            prev = row
        }
        return prev[b.length]
    }

    private const val ROW = 40
}

enum class PcNth { VIDEO, RESULT, LINK, BUTTON, TAB }
