package io.github.ahmetdurmus1218.jarvis.core.map

import io.github.ahmetdurmus1218.jarvis.core.text.Turkish

/**
 * "Haritada Kadıköy'den Taksim'e gitmek istiyorum", "buradan eve", "rota Ankara İzmir": a wish to get somewhere, however it is
 * said. The sentence is read as words, not as one pattern: what stands around the wish is put aside, then the verb at the end,
 * and what is left is where from, which stops, and where to.
 */
internal object WayWords {
    enum class Wish { GO, START, HOW_FAR, BARE }

    /** [clear]: said of the map without doubt; [telling]: "gideceğim" is told of many things. */
    class Way(val from: End?, val stops: List<End>, val to: End, val wish: Wish, val clear: Boolean, val telling: Boolean = false)

    /** A place as it was said. [here]: where the user is; [pointed]: "şu konum", the one chosen on the map. */
    class End(val said: String, val forms: List<String>, val here: Boolean = false, val pointed: Boolean = false)

    private class Word(val raw: String, val norm: String) {
        val cut = raw.indexOfFirst { it == '\'' || it == '’' || it == '‘' }.takeIf { it > 0 }
        /** The ending after the apostrophe, or null when none was written. */
        val ending: String? get() = cut?.let { Turkish.normalize(raw.substring(it + 1)) }
    }

    private val LEAD = listOf(
        "haritayi ac ve", "haritayi acip", "haritayi ac", "harita ac", "harita uzerinden", "harita uzerinde", "haritada", "haritadan", "haritaya", "harita", "navigasyonu ac", "navigasyonda", "navigasyondan",
        "bana", "bize", "beni", "bizi", "ben", "biz", "simdi", "hadi", "haydi", "tamam", "peki", "lutfen", "acaba", "hemen", "yarin", "bugun", "su an", "su anda", "rica etsem",
        "en kisa yoldan", "en hizli yoldan", "en kisa sekilde", "arabayla", "aracla", "bir", "e", "ya", "sey", "ee", "yani",
    ).sortedByDescending { it.length }.map { it.split(' ') }
    private val TAIL = listOf(
        "lutfen", "haritada goster", "haritadan goster", "haritada", "haritadan", "haritayi ac", "harita ac", "haritada ac", "haritada bul", "haritada bak", "haritadan bak", "bana yardim et", "yardim et", "yardimci ol", "yardimci olur musun",
        "acaba", "simdi", "hemen", "yarin", "bugun", "hadi", "bana", "beni", "bizi", "tamam mi", "olur mu", "ne yapmaliyim", "en kisa yoldan", "en hizli yoldan", "en kisa sekilde", "dostum", "kanka", "ya",
    ).sortedByDescending { it.length }.map { it.split(' ') }

    private const val ASK = "(?: ?(?:misin|musun|misiniz|musunuz|miyim|miyiz|mi|bakalim|bakayim))?"
    private const val MAKE = "(?:ver|ac|ciz|goster|bul|olustur|hesapla|ayarla|kur|yap|baslat|hazirla|cikar|soyle|anlat|al|et|istiyorum|istiyoruz|isterim|lazim|gerek|gerekiyor|nedir|ne|nasil)(?:ir|ar|er|ur|sene|sana|abilir|ebilir|iver|uver|in|un|ayim|eyim|alim|elim)?$ASK"
    private const val NEED = "(?: (?:istiyorum|istiyoruz|isterim|isteriz|istiyom|istiyoz|istedim|lazim|gerek|gerekiyor|gerekli|zorundayim|zorundayiz))"
    private val GO = Regex(
        "^(?:(?:git|var|ulas|gec|don|yuru)(?:mek|mak|mem|mam|memiz|mamiz)$NEED" +
            "|(?:gid|gidi|var|ulas|gec|don|cik)(?:ecegim|ecegiz|acagim|acagiz|icem|icez|cem|cez|ecem|ecez|cam|caz|iyorum|iyoruz|yorum|yoruz|iyom|eyim|ayim|eyim mi)" +
            "|(?:git|gidin|gidecegim yer|don)" +
            "|nasil (?:gid|don|var|ulas|gec)(?:erim|eriz|ilir|ebilirim|ebiliriz|ecegim|ecegiz|ulur|arim|ariz|irim|iriz|abilirim|abiliriz|acagim|acagiz|icem|icez|cem|sem|eyim|er|ar|ayim|ilebilir|iyoruz|iyorum)" +
            "|nereden (?:gid|don)(?:erim|ilir|ebilirim)" +
            "|(?:en kisa |en hizli |kisa )?(?:yol tarifi(?:ni)?|yolu(?:nu)?|yol|rota(?:si|yi|sini)?|guzergah(?:i|ini)?|tarif)(?: bana)?(?: $MAKE| tarif et$ASK| tarif eder misin)?" +
            "|tarif (?:et|eder misin)" +
            "|(?:gitmenin|gidisin) (?:en kisa )?yolu(?: ne| nedir)?)$",
    )
    private val START = Regex("^(?:gotur(?:ur musun|ur musunuz|sene|un|ebilir misin)?|ulastir|gidelim|donelim|navigasyon(?:u|la)?(?: $MAKE)?|surus(?:u)? baslat|yola cik(?:alim|iyoruz|iyorum)?)$")
    private val FAR = Regex("^(?:kac (?:km|kilometre|saat|dakika|dk|metre)(?: surer| uzakta| cekiyor| ceker| tutar| tutuyor| var| yol)?|ne kadar(?: surer| suruyor| uzakta| uzak| zamanda gidilir| surede gidilir| ceker| var)?|(?:kac saatte|kac dakikada|ne kadar surede) (?:giderim|gidilir|gideriz|varirim|variriz)|mesafe(?:si)?(?: ne kadar| nedir| ne| kac km)?)$")

    private val HERE = Regex("^(?:benim |kendi )?(?:su an(?:ki)? |simdiki |mevcut |guncel )?(?:bura|bur|burasi|(?:bulundugum|bulundugumuz|oldugum|oldugumuz|durdugum) (?:yer|konum|nokta)|konum(?:um|umuz)?|yerim|yerimiz)$")
    private val POINTED = Regex("^(?:(?:su|bu|o) (?:konum|yer|nokta|adres)|sura|surasi|(?:isaretledigim|sectigim|haritada(?:ki)? sectigim|dokundugum) (?:yer|konum|nokta))$")
    /** After "Kadıköy'den": "çıkıp", "başlayarak". */
    private val LEAVING = setOf("cikip", "cikarak", "baslayarak", "baslayip", "itibaren", "kalkip", "hareketle", "hareket")
    private val NEXT = setOf("oradan", "ordan", "sonra", "ardindan", "sonrasinda", "daha", "once", "ugrayip", "ugrayarak", "uzerinden", "gecip", "gecerek", "ve", "de", "da", "ugrayalim", "ugra", "gidip")

    private val TELLING = Regex("^(?:gid|gidi|var|ulas|gec|don|cik)(?:ecegim|ecegiz|acagim|acagiz|icem|icez|cem|cez|ecem|ecez|cam|caz|iyorum|iyoruz|yorum|yoruz|iyom)$")

    /** The wish the words [v] say, or null when they say none. */
    fun wishOf(v: String): Wish? = when { START.matches(v) -> Wish.START; GO.matches(v) -> Wish.GO; FAR.matches(v) -> Wish.HOW_FAR; else -> null }

    fun read(rawWords: List<String>, normWords: List<String>): Way? {
        var w = rawWords.indices.map { Word(rawWords[it], normWords[it]) }
        fun starts(s: List<String>) = w.size >= s.size && s.indices.all { w[it].norm == s[it] }
        fun ends(s: List<String>) = w.size >= s.size && s.indices.all { w[w.size - s.size + it].norm == s[it] }
        var asked = false
        while (true) { val s = LEAD.firstOrNull { it.size < w.size && starts(it) } ?: break; if (s[0].startsWith("harita") || s[0].startsWith("navig")) asked = true; w = w.drop(s.size) }
        fun tails() { while (true) { val s = TAIL.firstOrNull { it.size < w.size && ends(it) } ?: break; if (s[0].startsWith("harita")) asked = true; w = w.dropLast(s.size) } }
        tails()

        labelled(w)?.let { return it }

        // "rota Kadıköy Taksim", "yol tarifi: Ankara'dan İzmir'e": the wish first.
        val head = listOf(listOf("yol", "tarifi"), listOf("rota"), listOf("guzergah"), listOf("navigasyon")).firstOrNull { it.size < w.size && starts(it) }
        // The verb is the longest ending that is one.
        var wish = Wish.BARE; var verb = 0
        for (n in minOf(6, w.size - 1) downTo 1) { wish = wishOf(w.takeLast(n).joinToString(" ") { it.norm }) ?: continue; verb = n; break }
        val telling = verb > 0 && TELLING.matches(w.takeLast(verb).joinToString(" ") { it.norm })
        if (verb > 0) {
            w = w.dropLast(verb)
            // "gitmek istiyorum, beni götür": said twice.
            var more = true
            while (more) { tails(); more = false; for (n in minOf(6, w.size - 1) downTo 1) { val x = wishOf(w.takeLast(n).joinToString(" ") { it.norm }) ?: continue; w = w.dropLast(n); if (x == Wish.START) wish = x; more = true; break } }
        } else if (head != null) { w = w.drop(head.size); wish = Wish.GO }
        if (w.isEmpty()) return null

        // "Kadıköy ile Taksim arası", "Kadıköy Taksim arası yol".
        if (w.size > 1 && w.last().norm in setOf("arasi", "arasinda", "arasindaki")) {
            val names = w.dropLast(1)
            val cut = names.indexOfFirst { it.norm == "ile" || it.norm == "ve" || it.norm == "-" }
            val clear = wish == Wish.GO || asked
            if (cut in 1 until names.lastIndex) return Way(end(names.take(cut), ""), emptyList(), end(names.drop(cut + 1), ""), if (wish == Wish.BARE) Wish.HOW_FAR else wish, clear)
            return if (names.size > 1) Way(null, emptyList(), end(names, ""), if (wish == Wish.BARE) Wish.HOW_FAR else wish, clear) else null
        }

        // "Kadıköy'deyim, Taksim'e gitmek istiyorum".
        val at = w.indexOfFirst { x -> Regex("[a-z]{2,}'?(?:de|da|te|ta)yi[mz]$").containsMatchIn(x.norm) }
        if (at in 0 until w.lastIndex) {
            val last = w[at]
            val base = last.cut?.let { last.raw.substring(0, it) } ?: last.raw.dropLast(5)
            val from = end(w.take(at) + Word(base, Turkish.normalize(base)), "")
            return whither(w.drop(at + 1))?.let { (stops, to) -> Way(from, stops, to, if (wish == Wish.BARE) Wish.GO else wish, true) }
        }

        val split = (0 until w.lastIndex).filter { leaves(w[it]) }
        // A written apostrophe is certain; without one the first word that can be it ("Sultan Ahmet'ten" has one at the second).
        val cut = split.firstOrNull { w[it].ending != null } ?: split.firstOrNull()
        if (cut != null) {
            // "Konya üzerinden Ankara'dan Antalya'ya": the stop was said first.
            val over = w.take(cut).indexOfLast { it.norm == "uzerinden" }
            val early = if (over > 0) listOf(end(w.take(over), "")) else emptyList()
            val from = end(w.subList(if (over > 0) over + 1 else 0, cut + 1), "from")
            var rest = w.drop(cut + 1)
            while (rest.size > 1 && rest[0].norm in LEAVING) rest = rest.drop(1)
            val (later, to) = whither(rest) ?: return null
            val stops = early + later
            // Without a verb it has to look like a way: "Kadıköy'den Taksim'e", not "senden bana".
            if (wish == Wish.BARE && !asked && !(rest.last().ending?.let { it in TOWARD } == true && (w[cut].ending != null || from.here))) return null
            return Way(from, stops, to, if (wish == Wish.BARE) Wish.GO else wish, wish != Wish.HOW_FAR)
        }
        if (wish == Wish.BARE) return null
        val (stops, to) = whither(w) ?: return null
        // "yol göster", "tarif et" say it of the map; "gitmek istiyorum" is said of many things.
        val said = normWords.joinToString(" ")
        val clear = asked || head != null || Regex("\\b(?:yol|yolu|yolunu|rota|rotasi|guzergah|navigasyon\\w*|nasil|tarifi)\\b").containsMatchIn(said)
        return Way(null, stops, to, wish, clear, telling)
    }

    private val TOWARD = setOf("a", "e", "ya", "ye", "na", "ne", "ina", "ine", "una", "une")

    private fun leaves(x: Word): Boolean {
        val e = x.ending
        if (e != null) return e in setOf("den", "dan", "ten", "tan", "nden", "ndan", "inden", "indan", "undan", "unden")
        return x.norm.length >= 5 && Regex("(?:den|dan|ten|tan)$").containsMatchIn(x.norm) && x.norm !in NOT_LEAVING
    }
    private val NOT_LEAVING = setOf("neden", "sultan", "vatan", "bostan", "meydan", "fidan", "zindan", "yeniden", "aniden", "hemen", "beden", "maden", "orman", "alibeyden", "satan", "birden", "erden", "aydan", "candan", "vardan", "ertan", "buldan", "yoldan", "uzerinden")

    /** "Beşiktaş'a oradan Taksim'e", "Bolu üzerinden Ankara'ya": the stops and the end. */
    private fun whither(words: List<Word>): Pair<List<End>, End>? {
        val parts = ArrayList<MutableList<Word>>().apply { add(ArrayList()) }
        for ((i, x) in words.withIndex()) {
            // "ve", "da", "de" inside a name ("Bilim ve Sanat Merkezi") do not end it: only after an ending.
            val joins = x.norm in setOf("ve", "de", "da", "daha")
            val before = parts.last().lastOrNull()
            if (x.norm in NEXT && (!joins || before == null || before.ending != null || words.getOrNull(i + 1)?.norm == "sonra")) { if (parts.last().isNotEmpty()) parts += ArrayList<Word>() } else parts.last() += x
        }
        val ends = parts.filter { it.isNotEmpty() }.map { end(it, "to") }.filter { it.said.isNotBlank() }
        if (ends.isEmpty() || ends.size > 6) return null
        return ends.dropLast(1) to ends.last()
    }

    /** "başlangıç Kadıköy varış Taksim", "nereden Kadıköy nereye Taksim". */
    private fun labelled(w: List<Word>): Way? {
        val a = w.indexOfFirst { it.norm in setOf("baslangic", "baslangicim", "nereden", "kalkis", "cikis") }
        val b = w.indexOfFirst { it.norm in setOf("varis", "varisim", "nereye", "bitis", "hedef", "hedefim") }
        if (a != 0 || b < 2 || b == w.lastIndex) return null
        return Way(end(w.subList(1, b), ""), emptyList(), end(w.drop(b + 1), ""), Wish.GO, true)
    }

    /** The place in [words]; [ending]: "from" ("Taksim Meydanından"), "to" ("Taksim Meydanına") or "" as it is. */
    private fun end(words: List<Word>, ending: String): End {
        val raw = ArrayList<String>()
        for (x in words) raw += (x.cut?.let { x.raw.substring(0, it) } ?: x.raw).trim(':', ';', '-')
        val last = words.last()
        val forms = ArrayList<String>()
        if (last.cut == null && raw.isNotEmpty()) {
            val word = raw.last(); val low = Turkish.lowercase(word)
            fun put(s: String) { if (s.length >= 2) forms += (raw.dropLast(1) + s).joinToString(" ") }
            when (ending) {
                "from" -> if (Regex("(?:den|dan|ten|tan)$").containsMatchIn(low)) {
                    val base = word.dropLast(3)
                    // "Meydanından" → "Meydanı"; "Samsundan" keeps its n.
                    if (Regex("[ıiuü]n$").containsMatchIn(Turkish.lowercase(base)) && base.length > 4) put(base.dropLast(1))
                    put(base)
                    if (Regex("[ıiuü]n$").containsMatchIn(Turkish.lowercase(base)) && base.length > 4) forms.reverse()
                }
                "to" -> {
                    // "Caddesine" → "Caddesi", "Meydanına" → "Meydanı", "Çarşıya" → "Çarşı", "parka" → "park", "Zonguldağa" → "Zonguldak".
                    if (Regex("[ıiuü]n[ae]$").containsMatchIn(low)) { put(word.dropLast(2)); put(word.dropLast(1)) }
                    else if (Regex("ğ[ae]$").containsMatchIn(low)) { put(word.dropLast(2) + "k"); put(word.dropLast(1)) }
                    else if (Regex("[aeıioöuü][yn][ae]$").containsMatchIn(low)) { put(word.dropLast(2)); put(word.dropLast(1)) }
                    else if (Regex("[^aeıioöuü][ae]$").containsMatchIn(low)) put(word.dropLast(1))
                }
            }
        }
        val whole = raw.joinToString(" ")
        val said = if (ending == "from" && forms.isNotEmpty()) forms.first() else whole
        if (ending != "from" || forms.isEmpty()) forms += whole
        val all = forms.distinct()
        val norm = all.map { Turkish.normalize(it) }
        return End(said, all, here = norm.any { HERE.matches(it) }, pointed = norm.any { POINTED.matches(it) })
    }
}
