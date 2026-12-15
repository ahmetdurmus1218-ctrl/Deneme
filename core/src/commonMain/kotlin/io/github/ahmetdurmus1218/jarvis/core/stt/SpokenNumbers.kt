package io.github.ahmetdurmus1218.jarvis.core.stt

/**
 * Spoken Turkish numbers written as numbers (inverse text normalization) for what balbal heard (D123).
 * balbal was trained on words-only text, so it writes "on dört ekimde saat on beş otuzda"; this turns that into
 * "14 ekimde saat 15.30'da". Whisper already writes digits and never goes through here.
 *
 * Ported from the number part of balbal's own `itn.py` (Apache-2.0, 0.6.10): runs of number words become their
 * numbers ("bin dokuz yüz doksan beş" → "1995", "sıfır doksan kırk beş" → "0 90 45"); a suffixed last word keeps its
 * suffix after an apostrophe ("kırk dokuzdu" → "49'du"); a single suffixed word becomes digits only where it cannot be
 * an ordinary word ("beşten" → "5'ten"; "biri", "onu", "ona" stay words unless "saat"/"ayın" comes before them);
 * "yüzde 20" → "%20"; a half hour after a time word → "saat 8.30"; the words that are also ordinary words (bir, on,
 * yüz, altı, bin, and here also yedi — "yemeğini yedi") stay words alone, except on/yüz/bin/yedi before a unit
 * ("on gün" → "10 gün"). Not ported: e-mail addresses, letter runs, proper-noun apostrophes and car model names.
 *
 * Our own addition: after a time word an hour and minutes read as two numbers are joined ("saat 15 30'da" →
 * "saat 15.30'da").
 */
object SpokenNumbers {
    private val UNIT = mapOf("bir" to 1, "iki" to 2, "üç" to 3, "dört" to 4, "beş" to 5, "altı" to 6, "yedi" to 7, "sekiz" to 8, "dokuz" to 9)
    private val TENS = mapOf(
        "on" to 10, "yirmi" to 20, "otuz" to 30, "kırk" to 40, "elli" to 50,
        "altmış" to 60, "yetmiş" to 70, "seksen" to 80, "doksan" to 90,
    )
    private val NUM = UNIT.keys + TENS.keys + setOf("sıfır", "yüz", "bin", "milyon")
    private val AMBIG = setOf("bir", "on", "yüz", "altı", "bin", "yedi")

    private val VAL = UNIT + TENS + mapOf("yüz" to 100, "bin" to 1000)
    private val STEMS = (VAL.keys.associateWith { it } + ("dörd" to "dört")).entries.sortedByDescending { it.key.length }
    private val CASE = setOf("de", "da", "te", "ta", "e", "a", "ye", "ya", "den", "dan", "ten", "tan")
    private val POSS = setOf("i", "ı", "u", "ü", "si", "sı", "su", "sü", "yi", "yı", "yu", "yü") +
        listOf("i", "ı", "u", "ü", "si", "sı", "su", "sü").flatMap { p ->
            listOf("nde", "nda", "ne", "na", "ni", "nı", "nu", "nü", "nden", "ndan").map { p + it }
        }
    private val STEM_AMBIG = setOf("bir", "on", "yüz", "bin")
    private val CTX_STRONG = setOf("saat", "saati", "ayın")
    private val CTX = CTX_STRONG + setOf("sabah", "akşam", "öğlen", "öğle", "öğleden", "gece", "tarih", "tarihi", "tarihinde", "günü")
    private val TIME = setOf("saat", "sabah", "akşam", "öğlen", "öğle", "öğleden", "sonra", "gece", "yarın", "bugün")
    private val UNITW = setOf(
        "gün", "günde", "günü", "gündür", "saat", "saattir", "dakika", "dakikada", "dakikadır", "saniye", "yaşında", "yaş",
        "yaşındayım", "lira", "tl", "liralık", "lirası", "lirasını", "tane", "kişi", "kişiyiz", "ay", "aydır", "yıl", "yıldır", "sene",
        "senedir", "hafta", "haftadır", "kilo", "metre", "adet", "kere", "defa", "sefer", "kat", "numara", "puan", "dolar", "euro",
        "avro", "gb", "mb", "taksit", "ile", "bin", "milyon",
    )
    private val LONE = mapOf("on" to 10, "yüz" to 100, "bin" to 1000, "yedi" to 7)
    private val BUCUK = mapOf("buçuk" to "", "buçukta" to "'da", "buçuğa" to "'a", "buçuktan" to "'dan")

    /** Up to 4 letters ("dokuzdu"), or a plural with up to 5 more ("seksenlerde"); "-lerce" stays a word ("on binlerce"). */
    private val SUFFIX = Regex("[a-zçğıöşü]{1,4}|l[ae]r(?!c[ae])[a-zçğıöşü]{0,5}")

    private data class Run(val token: String, val from: Int, val to: Int)

    fun write(text: String): String {
        val tokens = text.split(' ', '\n', '\t').filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return text.trim()
        return conventions(numberRuns(tokens)).joinToString(" ") { it.token }
    }

    private fun low(w: String) = w.replace('İ', 'i').replace('I', 'ı').lowercase()

    private fun isWordChar(c: Char) = c.isLetterOrDigit() || c == '_'

    /** Leading punctuation, the word, trailing punctuation. */
    private fun split(tok: String): Triple<String, String, String> {
        var a = 0
        while (a < tok.length && !isWordChar(tok[a])) a++
        var b = tok.length
        while (b > a && !isWordChar(tok[b - 1])) b--
        return Triple(tok.substring(0, a), tok.substring(a, b), tok.substring(b))
    }

    private fun isDigits(s: String) = s.isNotEmpty() && s.all { it in '0'..'9' }

    private fun numberRuns(toks: List<String>): List<Run> {
        val out = ArrayList<Run>()
        var i = 0
        while (i < toks.size) {
            val (pre, core, _) = split(toks[i])
            if (low(core) !in NUM) { out += Run(toks[i], i, i + 1); i++; continue }
            var j = i
            val words = ArrayList<String>()
            var lastPost = ""
            while (j < toks.size) {
                val (p0, c, p1) = split(toks[j])
                val lc = low(c)
                if (lc !in NUM && j > i && p0.isEmpty()) {
                    val w = NUM.filter { lc.startsWith(it) && SUFFIX.matches(lc.substring(it.length)) }.maxByOrNull { it.length }
                    if (w != null) { words += w; j++; lastPost = "'" + c.substring(w.length) + p1 }
                    break
                }
                if (lc !in NUM || (p0.isNotEmpty() && j > i)) break
                words += lc; j++; lastPost = p1
                if (p1.isNotEmpty()) break
            }
            if (words.size == 1 && words[0] in AMBIG) { out += Run(toks[i], i, i + 1); i++; continue }
            out += Run(pre + parse(words).joinToString(" ") + lastPost, i, j)
            i = j
        }
        return out
    }

    /** Number words to numbers, split where the grammar cannot continue ("sıfır dokuz bin dokuz yüz altmış üç" → 0 9 1963). */
    internal fun parse(words: List<String>): List<String> {
        val out = ArrayList<String>()
        var hi = 0L
        var lo = 0L
        var place: Long? = null   // the smallest place filled in the open number; null = no open number
        fun close() {
            if (place != null) out += (hi + lo).toString()
            hi = 0; lo = 0; place = null
        }
        for ((k, w) in words.withIndex()) {
            val next = words.getOrNull(k + 1)
            val p = place
            when {
                w == "sıfır" -> { close(); out += "0" }
                w in UNIT -> {
                    val v = UNIT.getValue(w).toLong()
                    if (k > 0 && words[k - 1] == "sıfır" && next == "bin") { close(); out += v.toString() }
                    else if (p != null && p > 1) { lo += v; place = 1 }
                    else { close(); lo = v; place = 1 }
                }
                w in TENS -> {
                    val v = TENS.getValue(w).toLong()
                    if (p != null && p > 10) { lo += v; place = 10 } else { close(); lo = v; place = 10 }
                }
                w == "yüz" -> when {
                    p == 1L && lo < 10 -> { lo *= 100; place = 100 }
                    p != null && p > 100 -> { lo += 100; place = 100 }
                    else -> { close(); lo = 100; place = 100 }
                }
                w == "bin" -> {
                    val year = out.isNotEmpty() && hi == 0L && p != null && lo < 100 &&
                        words.getOrNull(k + 1) == "dokuz" && words.getOrNull(k + 2) == "yüz"
                    if (p != null && p < 1000 && !year) { hi += (if (lo == 0L) 1 else lo) * 1000; lo = 0; place = 1000 }
                    else { close(); hi = 1000; place = 1000 }
                }
                w == "milyon" -> {
                    if (p != null && p < 1_000_000) {
                        val sum = hi + lo
                        hi = (if (sum == 0L) 1 else sum) * 1_000_000; lo = 0; place = 1_000_000
                    } else { close(); hi = 1_000_000; place = 1_000_000 }
                }
            }
        }
        close()
        return out
    }

    /** "dördüne" → (4, "üne", case?, "dört"); null unless a number stem plus a case or possessive suffix. */
    private data class Suffixed(val value: Int, val suffix: String, val case: Boolean, val word: String)

    private fun suffixed(core: String): Suffixed? {
        val lc = low(core)
        for ((st, w) in STEMS) {
            if (lc.startsWith(st) && lc.length > st.length && core.length == lc.length) {
                val suf = lc.substring(st.length)
                if (suf in CASE || suf in POSS) return Suffixed(VAL.getValue(w), core.substring(st.length), suf in CASE, w)
            }
        }
        return null
    }

    private fun conventions(runs: List<Run>): List<Run> {
        val out = ArrayList<Run>()
        for ((k, run) in runs.withIndex()) {
            val (tok, i, j) = run
            val (pre, core, post) = split(tok)
            val lc = low(core)
            val (pp, pc, ppost) = out.lastOrNull()?.let { split(it.token) } ?: Triple("", "", "")
            val prev = low(pc)
            val attached = out.isNotEmpty() && ppost.isEmpty() && pre.isEmpty()
            val next = runs.getOrNull(k + 1)?.let { low(split(it.token).second) } ?: ""
            val beforePrev = out.getOrNull(out.size - 2)?.let { low(split(it.token).second) }
            if (isDigits(core) && prev == "yüzde" && attached) {                                 // yüzde 20 → %20
                out[out.size - 1] = Run("$pp%$core$post", out.last().from, j); continue
            }
            if (lc in BUCUK && isDigits(prev) && attached && prev.toInt() <= 24 && beforePrev in TIME) {
                out[out.size - 1] = Run("$pp$prev.30${BUCUK.getValue(lc)}$post", out.last().from, j); continue   // saat 8 buçukta → saat 8.30'da
            }
            clock(core, prev)?.let { out += Run("$pre$it$post", i, j); continue }   // saat 15 30'da → saat 15.30'da
            val s = if (pre.isNotEmpty() || j - i > 1 || (lc == "ikide" && next == "bir")) null else suffixed(core)
            if (s != null) {
                if (isDigits(prev) && attached && prev.length <= 9 && prev.toInt() >= 10 && prev.toInt() % 10 == 0 && s.value < 10) {
                    out[out.size - 1] = Run("$pp${prev.toInt() + s.value}'${s.suffix}$post", out.last().from, j); continue   // 20 dördüne → 24'üne
                }
                val ctx = prev in (if (s.word in STEM_AMBIG) CTX_STRONG else CTX) || (isDigits(prev) && attached)
                if ((s.case && s.word !in STEM_AMBIG) || ctx) { out += Run("${s.value}'${s.suffix}$post", i, j); continue }
            }
            if (lc in LONE && pre.isEmpty() && !isDigits(prev) && !(prev.length == 1 && prev[0].isLetter()) && next in UNITW) {
                out += Run("${LONE.getValue(lc)}$post", i, j); continue   // on gün → 10 gün
            }
            out += run
        }
        return out
    }

    /** "15 30'da" after a time word → "15.30'da"; null when it is not an hour and minutes. */
    private fun clock(core: String, prev: String): String? {
        if (prev !in TIME) return null
        val m = CLOCK.matchEntire(core) ?: return null
        val h = m.groupValues[1].toInt()
        val min = m.groupValues[2].toInt()
        if (h > 24 || min > 59) return null
        return "${m.groupValues[1]}.${m.groupValues[2]}${m.groupValues[3]}"
    }

    private val CLOCK = Regex("(\\d{1,2}) (\\d{2})('\\p{L}+)?")
}
