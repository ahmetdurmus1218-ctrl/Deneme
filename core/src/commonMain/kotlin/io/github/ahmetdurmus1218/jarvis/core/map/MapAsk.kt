package io.github.ahmetdurmus1218.jarvis.core.map

import io.github.ahmetdurmus1218.jarvis.core.router.Addressed
import io.github.ahmetdurmus1218.jarvis.core.text.Turkish

/** What can be asked of the map in plain Turkish, typed or said (D146). */
sealed interface MapAsk {
    data object Open : MapAsk
    data object WhereAmI : MapAsk
    /** [go]: take me there, not only show it. [urgent]: an emergency room was asked for. */
    data class Nearest(val kind: PlaceKind, val go: Boolean = false, val by: Travel = Travel.CAR, val urgent: Boolean = false) : MapAsk
    data class Show(val place: Named) : MapAsk
    /** [from] null: from here ([fromHere]: said so). [sure]: clearly a request for directions; otherwise it may be another question ("… kaç km"). */
    data class Go(val to: Named, val from: Named? = null, val by: Travel = Travel.CAR, val avoidTolls: Boolean = false, val start: Boolean = false, val sure: Boolean = true, val via: List<Named> = emptyList(), val fromHere: Boolean = false) : MapAsk
    /** "burası evim", "arabayı buraya park ettim", "burayı işaretle". */
    data class Keep(val what: Saved.Kind) : MapAsk
    data class BackTo(val what: Saved.Kind) : MapAsk
    /** "başlat": the way on the map is driven from here. */
    data object Begin : MapAsk
    data object EndDrive : MapAsk
    data object HowFar : MapAsk

    /** A place as said, and without its Turkish ending where one may be there ("Kızılaya" → "Kızılay"). */
    /** [here]: "buradan"; [pointed]: "şu konum", the one chosen on the map. */
    data class Named(val said: String, val forms: List<String>, val here: Boolean = false, val pointed: Boolean = false) {
        /** "ev" / "iş": the user's own places. */
        val own: Saved.Kind? get() = forms.firstNotNullOfOrNull { f -> when (Turkish.normalize(f)) { "ev", "evim", "evimiz" -> Saved.Kind.HOME; "is", "is yeri", "isyeri", "is yerim", "isyerim", "isim" -> Saved.Kind.WORK; "arabam", "aracim", "araba" -> Saved.Kind.CAR; "isaret", "isaretim" -> Saved.Kind.MARK; else -> null } }
    }

    companion object {
        private class Said(text: String) {
            val raw = ArrayList<String>(); val norm = ArrayList<String>()
            init { for (w in text.split(Regex("\\s+"))) { val n = Turkish.normalize(w).trim('?', '!', '.', ',', ' ', '"'); if (n.isNotEmpty() && ' ' !in n) { raw += w.trim('?', '!', '.', ',', '"', '“', '”'); norm += n } } }
            val text get() = norm.joinToString(" ")
        }

        private val OPEN = Regex("^(?:(?:bana |cevrimdisi )?harita(?:yi|lar|lari)?(?: ac| goster| getir| acar misin| acsana)?|haritaya (?:gec|don|bak)|navigasyon(?:u)?(?: ac)?|yol tarifi)$")
        private val WHERE = Regex("^(?:(?:ben )?(?:su an(?:da)? |simdi )?nerede(?:yim|yiz)(?: ben)?|konumum(?: ne| nerede| neresi)?|(?:su anki )?konumumu (?:goster|soyle|bul)|(?:su anki )?konumum(?: ne| neresi)?|burasi neresi|hangi (?:sokak|cadde|mahalle|semt|ilce|sehir|il|koy)(?:ta|te|da|de)yi[mz]|(?:su anki |bulundugum )?adresim(?: ne)?|bulundugum yer(?: neresi)?)$")
        /** "başlat", "yola çıkalım": the way on the map is driven. */
        private val BEGIN = Regex("^(?:(?:tamam|hadi|haydi|evet|peki|simdi|artik) )*(?:(?:navigasyonu|navigasyon|yol tarifini|yol tarifi|rotayi|rota|yolculugu|surusu|yolu|buradan|bulundugum yerden|konumumdan) )?(?:basla|baslat|baslayalim|baslatalim|baslatir misin|baslar misin|yola cikalim|yola ciktim|yola cikiyorum|yola cikiyoruz|gidelim|cikalim)$")
        private val END = Regex("^(?:navigasyonu|yol tarifini|yol tarifi|rotayi|navigasyon) (?:bitir|kapat|durdur|iptal et|iptal|sonlandir)$")
        private val LEFT = Regex("^(?:(?:daha )?ne kadar (?:yol(?:umuz)? )?kaldi|(?:daha )?kac (?:km|kilometre|dakika|dk|saat) kaldi|ne zaman (?:variriz|varirim|varacagiz|ulasiriz)|(?:varis(?:a)? )ne kadar kaldi|kalan yol(?: ne kadar)?)$")
        private val PARKED = Regex("^(?:(?:arabayi|araci|arabami|aracimi|motoru|motorumu) )?(?:buraya|burada|surada) (?:park ettim|biraktim)$|^(?:park yerim[i]?|arabamin yerini|aracimin yerini|park yerini) (?:kaydet|isaretle|hatirla)$|^(?:arabami|aracimi) (?:kaydet|isaretle)$")
        private val MARK = Regex("^(?:burayi|bu noktayi|bulundugum yeri|konumumu|yerimi) (?:isaretle|kaydet|hatirla)$|^isaret koy$|^donus noktasi (?:koy|belirle)$")
        private val HOME = Regex("^(?:burasi (?:benim )?ev(?:im|imiz)|evim(?:iz)? burasi|burayi ev(?:im|imiz| adresim| konumum)?(?: olarak)? (?:kaydet|isaretle|belle|hatirla)|ev(?:imi| adresimi| konumumu| olarak) buray[ai] (?:kaydet|koy|isaretle|yap))$")
        private val WORK = Regex("^(?:burasi (?:benim )?(?:is ?yerim(?:iz)?|isim)|is ?yerim burasi|burayi is(?: ?yerim(?:iz)?| ?yeri| adresim| konumum)?(?: olarak)? (?:kaydet|isaretle|belle|hatirla)|is(?: ?yerimi| adresimi| konumumu| olarak) buray[ai] (?:kaydet|koy|isaretle|yap))$")
        private const val TAKE = "(?:gotur(?:ur musun)?|don(?:elim)?|nasil gid(?:erim|ilir|ebilirim|ecegim)|nasil don(?:erim|ulur)|yol tarifi(?: ver)?|rota(?: ciz| olustur)?|gidelim|gidecegim|git(?:mek istiyorum)?|navigasyon(?:u)?(?: ac| baslat)?)"
        private val TO_CAR = Regex("^(?:arabam|aracim|araba|park yerim) (?:nerede|neredeydi)$|^(?:arabami|araci|araci mi|aracimi|arabayi) (?:nereye park ettim|nereye park etmistim|nereye biraktim|bul|bulamiyorum)$|^nereye park (?:ettim|etmistim)$|^(?:arabama|aracima|arabaya|park yerime) $TAKE$")
        private val TO_MARK = Regex("^(?:isaretime|isaretledigim yere|donus noktasina|basladigim yere) $TAKE$|^isaretim nerede$")
        private val NEAR = Regex("^(?:bana |buraya |burada |bize |simdi )*(?:en yakin(?:daki|imdaki|imizdaki)?|yakin(?:da|imda|imizda|larda|larimda)(?:ki)?|bu civarda(?:ki)?|cevrede(?:ki)?|cevremde(?:ki)?|etrafta(?:ki)?|etrafimda(?:ki)?|buralarda(?:ki)?|buraya (?:en )?yakin) (?:(?:bir|hangi|en yakin|acik) )*(.+)$")
        private val NEAR_TAIL = Regex("^(.+?)(?: (nerede(?:dir)?|neresi|hangisi|hangi|var mi|goster|bul|ara|listele|ne|nerde|kac metre|ne kadar uzakta|$TAKE))?$")
        private val SHOW = Regex("^(?:haritada|haritadan) (.+?)(?: (?:goster|ac|bul|ara|nerede|neresi|yerini goster))?$|^(.+?) haritada (?:goster|nerede|bul|ac|ara|neresi)$")
        private val HOW = Regex("\\b(yuruyerek|yuruyus(?:le)?|yaya(?: olarak)?|yurume|bisikletle|bisiklet(?: ile)?|arabayla|araba ile|aracla|arac ile|otomobille|(?:parali yol(?:suz|lar olmadan| olmadan| kullanmadan)|ucretsiz yoldan|parasiz yoldan|otoyolsuz|gecis ucreti olmadan))\\b")

        fun parse(text: String): MapAsk? {
            val said = Said(Addressed.command(text))
            if (said.norm.isEmpty() || said.norm.size > 22) return null
            var by = Travel.CAR; var free = false
            // "yürüyerek", "paralı yolsuz": how, taken out of the sentence first.
            HOW.findAll(said.text).forEach { m -> when { m.value.startsWith("yuru") || m.value.startsWith("yaya") -> by = Travel.FOOT; m.value.startsWith("bisik") -> by = Travel.BIKE; m.value.startsWith("ara") || m.value.startsWith("oto") && !m.value.startsWith("otoyol") -> {}; else -> free = true } }
            if (HOW.containsMatchIn(said.text)) {
                val gone = HashSet<Int>()
                for (m in HOW.findAll(said.text)) { val first = said.text.substring(0, m.range.first).count { it == ' ' }; for (i in 0..m.value.count { it == ' ' }) gone += first + i }
                for (i in gone.sortedDescending()) { said.raw.removeAt(i); said.norm.removeAt(i) }
            }
            val n = said.text
            if (OPEN.matches(n)) return Open
            if (WHERE.matches(n)) return WhereAmI
            if (END.matches(n)) return EndDrive
            if (LEFT.matches(n)) return HowFar
            if (BEGIN.matches(n)) return Begin
            if (PARKED.containsMatchIn(n)) return Keep(Saved.Kind.CAR)
            if (MARK.containsMatchIn(n)) return Keep(Saved.Kind.MARK)
            if (HOME.matches(n)) return Keep(Saved.Kind.HOME)
            if (WORK.matches(n)) return Keep(Saved.Kind.WORK)
            if (TO_CAR.containsMatchIn(n)) return BackTo(Saved.Kind.CAR)
            if (TO_MARK.containsMatchIn(n)) return BackTo(Saved.Kind.MARK)
            NEAR.matchEntire(n.removePrefix("haritada ").removePrefix("haritadan "))?.let { m ->
                val said1 = m.groupValues[1].split(' ')
                for (k in minOf(6, said1.size - 1) downTo 1) if (WayWords.wishOf(said1.takeLast(k).joinToString(" ")) in setOf(WayWords.Wish.GO, WayWords.Wish.START)) {
                    val kind = kindIn(said1.dropLast(k).joinToString(" ")) ?: return null
                    return Nearest(kind, true, by, urgent = kind == PlaceKind.HOSPITAL)
                }
                val kind = kindIn(NEAR_TAIL.matchEntire(m.groupValues[1])!!.groupValues[1])
                return if (kind != null) Nearest(kind, false, by, urgent = kind == PlaceKind.HOSPITAL) else null
            }
            WayWords.read(said.raw, said.norm)?.let { w ->
                if (w.to.said.isBlank()) return null
                val to = w.to.named(); val from = w.from?.named()
                // "Hastaneye gitmek istiyorum": the nearest one.
                if (from == null && w.stops.isEmpty() && w.wish != WayWords.Wish.HOW_FAR && !w.telling) to.forms.firstNotNullOfOrNull { PlaceKind.ofWords(Turkish.normalize(it)) }?.takeIf { it in NEEDED }?.let { return Nearest(it, true, by, urgent = it == PlaceKind.HOSPITAL) }
                val start = w.wish == WayWords.Wish.START && !Regex("\\b(?:gidelim|donelim)$").containsMatchIn(n) || Regex("\\bgidelim$").containsMatchIn(n)
                val sure = w.wish != WayWords.Wish.HOW_FAR && (w.clear || from != null || (to.own != null || to.pointed) && !w.telling)
                return Go(to, from.takeIf { it?.here != true }, by, free, start, sure, w.stops.map { it.named() }, fromHere = from?.here == true)
            }
            SHOW.matchEntire(n)?.let { m -> return named(said, m, if (m.groupValues[1].isNotEmpty()) 1 else 2, "")?.let(::Show) }
            return null
        }

        private val NEEDED = setOf(PlaceKind.HOSPITAL, PlaceKind.PHARMACY, PlaceKind.FUEL, PlaceKind.POLICE, PlaceKind.ATM, PlaceKind.ASSEMBLY)

        private fun WayWords.End.named() = Named(said, forms, here, pointed)

        /** "eczaneye", "acil servisler", "nöbetçi eczane": the kind in it. */
        private fun kindIn(s: String): PlaceKind? {
            var w = s.trim().removePrefix("acik ").removePrefix("nobetci ")
            repeat(2) { PlaceKind.ofWords(w)?.let { return it }; for (e in listOf("lerine", "larina", "lere", "lara", "sine", "sina", "ine", "ina", "yi", "yu", "si", "su")) if (w.endsWith(e) && PlaceKind.ofWords(w.removeSuffix(e)) != null) return PlaceKind.ofWords(w.removeSuffix(e)); if (w.endsWith("ge") || w.endsWith("ga")) PlaceKind.ofWords(w.dropLast(2) + "k")?.let { return it }; w = w.substringAfter(' ', w) }
            return null
        }

        private fun named(said: Said, m: MatchResult, group: Int, ending: String): Named? {
            val g = m.groups[group] ?: return null
            if (g.value.isBlank()) return null
            val n = said.text
            val from = n.substring(0, n.indexOfGroup(m, group)).count { it == ' ' }
            val words = g.value.trim().split(' ')
            val raw = said.raw.subList(from, minOf(from + words.size, said.raw.size)).toMutableList()
            if (raw.isEmpty()) return null
            val last = raw.last(); val apostrophe = last.indexOfFirst { it == '\'' || it == '’' || it == '‘' }
            if (apostrophe > 0) { raw[raw.size - 1] = last.substring(0, apostrophe); val s = raw.joinToString(" "); return Named(s, listOf(s)) }
            // For "Ankaradan" the group is already "ankara": as many letters are kept.
            raw[raw.size - 1] = last.take(words.last().length)
            val s = raw.joinToString(" ")
            val forms = ArrayList<String>()
            if (ending == "to") for (e in listOf("sına", "sine", "suna", "süne", "ına", "ine", "una", "üne", "na", "ne", "ya", "ye", "a", "e")) {
                val low = Turkish.lowercase(s)
                if (low.endsWith(e) && s.length - e.length >= 2) {
                    val cut = s.dropLast(e.length)
                    // "Bağdat Caddesine" → "Bağdat Caddesi", "Çarşıya" → "Çarşı", "parka" → "park".
                    if (e.length == 3) forms += s.dropLast(2) else if (e.length == 4) forms += s.dropLast(2) else forms += cut
                }
            }
            forms += s
            return Named(s, forms.distinct())
        }

        private fun String.indexOfGroup(m: MatchResult, group: Int): Int {
            // Common Kotlin has no range for groups; the groups follow each other in the sentence.
            var at = 0
            for (i in 1 until group) if (m.groupValues[i].isNotEmpty()) at = indexOf(m.groupValues[i], at) + m.groupValues[i].length
            return indexOf(m.groupValues[group], at)
        }
    }
}
