package io.github.ahmetdurmus1218.jarvis.core.tts

/**
 * Written Turkish → the form a voice reads aloud (D117, the normalizer-tr idea): numbers, dates, times, money in
 * lira, dollars, euros and pounds, units, ordinals, Roman numerals, fractions, common abbreviations and
 * initialisms are written out as words, keeping the suffix the writer put after an apostrophe ("14'te" → "on
 * dörtte"). Every voice uses it: yazgı, Ahenk Cep, Piper and the system voice.
 *
 * Plain rules, no model and no dictionary download; what it does not know it leaves as written.
 */
object SpokenTurkish {
    private val LETTERS = mapOf(
        'A' to "a", 'B' to "be", 'C' to "ce", 'Ç' to "çe", 'D' to "de", 'E' to "e", 'F' to "fe", 'G' to "ge",
        'Ğ' to "yumuşak ge", 'H' to "he", 'I' to "ı", 'İ' to "i", 'J' to "je", 'K' to "ke", 'L' to "le", 'M' to "me",
        'N' to "ne", 'O' to "o", 'Ö' to "ö", 'P' to "pe", 'Q' to "ku", 'R' to "re", 'S' to "se", 'Ş' to "şe", 'T' to "te",
        'U' to "u", 'Ü' to "ü", 'V' to "ve", 'W' to "çift ve", 'X' to "iks", 'Y' to "ye", 'Z' to "ze",
    )

    /** Initialisms Turkish speakers say as a word; every other all-caps word is spelled letter by letter. */
    private val AS_WORDS = mapOf(
        "NATO" to "nato", "NASA" to "nasa", "UNICEF" to "yunisef", "UEFA" to "uefa", "FIFA" to "fifa", "IBAN" to "iban",
        "PIN" to "pin", "OK" to "okey", "LED" to "led", "RAM" to "ram", "COVID" to "kovid", "ODTÜ" to "odtü",
        "TÜBİTAK" to "tübitak", "ASELSAN" to "aselsan", "WiFi" to "vayfay", "Wi-Fi" to "vayfay", "AI" to "ey ay",
        "TOKİ" to "toki", "SGK" to "se ge ke", "ÖSYM" to "ö se ye me", "YÖK" to "yök", "AFAD" to "afad",
        "BOTAŞ" to "botaş", "TEKEL" to "tekel", "USB" to "yu es bi", "PDF" to "pe de fe", "GPS" to "ce pe es",
    )

    /** Units read after a number; longest first when matched. */
    private val UNITS = mapOf(
        "GB" to "gigabayt", "MB" to "megabayt", "TB" to "terabayt", "KB" to "kilobayt", "mAh" to "miliamper saat",
        "km/sa" to "kilometre hızla", "km/h" to "kilometre hızla", "m/s" to "metre bölü saniye",
        "km²" to "kilometrekare", "m²" to "metrekare", "m³" to "metreküp", "cm²" to "santimetrekare",
        "km" to "kilometre", "kg" to "kilogram", "cm" to "santimetre", "mm" to "milimetre", "ml" to "mililitre",
        "mg" to "miligram", "kWh" to "kilovat saat", "kW" to "kilovat", "MW" to "megavat", "W" to "vat", "V" to "volt",
        "ms" to "milisaniye", "sn" to "saniye", "dk" to "dakika", "sa" to "saat", "Hz" to "hertz", "GHz" to "gigahertz",
        "MHz" to "megahertz", "°C" to "derece", "°F" to "fahrenhayt derece", "°" to "derece", "lt" to "litre",
        "m" to "metre", "g" to "gram", "L" to "litre", "mt" to "metre", "gr" to "gram",
    )

    /** Abbreviations written with a dot and how they are said. */
    private val ABBREVIATIONS = mapOf(
        "vb." to "ve benzeri", "vs." to "vesaire", "vd." to "ve diğerleri", "örn." to "örneğin", "bkz." to "bakınız",
        "Dr." to "doktor", "Prof." to "profesör", "Doç." to "doçent", "Av." to "avukat", "Uzm." to "uzman",
        "Sn." to "sayın", "No." to "numara", "Mah." to "mahallesi", "Cad." to "caddesi", "Sok." to "sokak",
        "Apt." to "apartmanı", "yy." to "yüzyıl", "M.Ö." to "milattan önce", "M.S." to "milattan sonra",
        "Tel." to "telefon", "Hz. " to "hazreti ", "Alb." to "albay", "Yrd." to "yardımcı", "Öğr." to "öğretmen",
    )

    private val MONTHS = listOf("Ocak", "Şubat", "Mart", "Nisan", "Mayıs", "Haziran", "Temmuz", "Ağustos", "Eylül", "Ekim", "Kasım", "Aralık")

    private val ORDINALS = mapOf(
        "sıfır" to "sıfırıncı", "bir" to "birinci", "iki" to "ikinci", "üç" to "üçüncü", "dört" to "dördüncü",
        "beş" to "beşinci", "altı" to "altıncı", "yedi" to "yedinci", "sekiz" to "sekizinci", "dokuz" to "dokuzuncu",
        "on" to "onuncu", "yirmi" to "yirminci", "otuz" to "otuzuncu", "kırk" to "kırkıncı", "elli" to "ellinci",
        "altmış" to "altmışıncı", "yetmiş" to "yetmişinci", "seksen" to "sekseninci", "doksan" to "doksanıncı",
        "yüz" to "yüzüncü", "bin" to "bininci", "milyon" to "milyonuncu", "milyar" to "milyarıncı",
    )

    /** Foreign money: the sign or code, its name and the name of its hundredth. */
    private class Money(val name: String, val cent: String)
    private val CURRENCIES = mapOf(
        "$" to Money("dolar", "sent"), "USD" to Money("dolar", "sent"),
        "€" to Money("avro", "sent"), "EUR" to Money("avro", "sent"),
        "£" to Money("sterlin", "peni"), "GBP" to Money("sterlin", "peni"),
    )

    private const val UPPER = "A-ZÇĞİÖŞÜ"
    private const val LOWER = "a-zçğıöşü"

    fun num(digits: String): String {
        if (digits.length > 1 && digits.startsWith("0")) {
            val rest = digits.trimStart('0')
            return (List(digits.length - rest.length) { "sıfır" } + (if (rest.isEmpty()) emptyList() else listOf(TurkishNumberWords.words(rest.toLong())))).joinToString(" ")
        }
        return digits.toLongOrNull()?.let { TurkishNumberWords.words(it) } ?: digits
    }

    fun ordinal(n: String): String {
        val w = num(n).split(' ')
        return (w.dropLast(1) + (ORDINALS[w.last()] ?: w.last())).joinToString(" ")
    }

    /** "iki" → "ikide", "dört" → "dörtte", "on" → "onda": the locative ending by Turkish vowel and consonant harmony. */
    fun locative(word: String): String {
        val lastVowel = word.lastOrNull { it in "aıoueiöü" } ?: 'e'
        val back = lastVowel in "aıou"
        val hard = word.lastOrNull() in "fstkçşhp".toSet()
        return word + (if (hard) "t" else "d") + (if (back) "a" else "e")
    }

    private fun roman(s: String): Int? {
        val values = mapOf('I' to 1, 'V' to 5, 'X' to 10, 'L' to 50, 'C' to 100, 'D' to 500, 'M' to 1000)
        var total = 0
        for (i in s.indices) {
            val v = values[s[i]] ?: return null
            val next = if (i + 1 < s.length) values[s[i + 1]] ?: return null else 0
            total += if (v < next) -v else v
        }
        // Only the canonical spelling counts ("IIII" or "IC" are not numerals here).
        return total.takeIf { it in 1..3999 && toRoman(it) == s }
    }

    private fun toRoman(n: Int): String {
        val table = listOf(1000 to "M", 900 to "CM", 500 to "D", 400 to "CD", 100 to "C", 90 to "XC", 50 to "L", 40 to "XL", 10 to "X", 9 to "IX", 5 to "V", 4 to "IV", 1 to "I")
        var x = n
        return buildString { for ((v, r) in table) while (x >= v) { append(r); x -= v } }
    }

    private fun spell(word: String): String = word.filter { it.isLetter() }.map { LETTERS[it] ?: it.lowercase() }.joinToString(" ")

    private fun money(amount: String, cents: String, m: Money): String {
        val whole = num(amount.replace(".", "").replace(",", ""))
        val c = cents.takeIf { it.isNotEmpty() }?.padEnd(2, '0')?.take(2)?.toInt() ?: 0
        return if (c == 0) "$whole ${m.name}" else "$whole ${m.name} ${num(c.toString())} ${m.cent}"
    }

    /** Written text → the spoken form (still mixed case). */
    fun of(text: String): String {
        var t = text.replace(Regex("[\\u0000-\\u0008\\u000b-\\u001f\\u007f-\\u009f]"), " ")
            .replace('’', '\'').replace('‘', '\'').replace('“', '"').replace('”', '"').replace('–', '-').replace('—', '-')
            .replace('−', '-').replace("…", "...").replace(' ', ' ')
        // Abbreviations; one that ends a sentence keeps the full stop.
        for ((abbr, said) in ABBREVIATIONS.entries.sortedByDescending { it.key.length }) {
            t = Regex("(?<![\\p{L}\\d.])(?<!\\d )${Regex.escape(abbr)}(\\s+[$UPPER]|\\s*$)?").replace(t) { m ->
                val after = m.groupValues[1]
                if (after.isNotEmpty() && abbr.first().isLowerCase()) "$said.$after" else "$said$after"
            }
        }
        // 12.03.2026 / 12/03/2026 → on iki Mart iki bin yirmi altı
        t = Regex("\\b(\\d{1,2})[./](\\d{1,2})[./](\\d{4})\\b").replace(t) { m ->
            val (d, mo, y) = m.destructured
            val month = mo.toInt()
            if (d.toInt() in 1..31 && month in 1..12) "${num(d.trimStart('0').ifEmpty { "0" })} ${MONTHS[month - 1]} ${num(y)}" else m.value
        }
        // 14:30 → on dört otuz; 14:00'te → on dörtte
        t = Regex("\\b([01]?\\d|2[0-3]):([0-5]\\d)\\b(?!:)('[$LOWER]+)?").replace(t) { m ->
            val h = num(m.groupValues[1].trimStart('0').ifEmpty { "0" })
            val minute = m.groupValues[2].toInt()
            val suffix = m.groupValues[3].removePrefix("'")
            (if (minute == 0) h else "$h ${num(minute.toString())}") + suffix
        }
        // money in lira: ₺1.250,50 / 1.250,50 TL → bin iki yüz elli lira elli kuruş
        t = Regex("₺\\s?(\\d[\\d.,]*\\d|\\d)").replace(t) { "${it.groupValues[1]} TL" }
        t = Regex("(\\d{1,3}(?:\\.\\d{3})+|\\d+)(?:,(\\d{1,2}))?\\s?(?:TL|₺)(?![\\p{L}])").replace(t) { m ->
            val lira = num(m.groupValues[1].replace(".", ""))
            val kurus = m.groupValues[2].takeIf { it.isNotEmpty() }?.padEnd(2, '0')?.toInt() ?: 0
            if (kurus == 0) "$lira lira" else "$lira lira ${num(kurus.toString())} kuruş"
        }
        // foreign money, sign before ($19.99, the English way) or after (19,99 €, the Turkish way)
        t = Regex("([\$€£])\\s?(\\d{1,3}(?:,\\d{3})+|\\d+)(?:\\.(\\d{1,2}))?(?!\\d)").replace(t) { m ->
            money(m.groupValues[2], m.groupValues[3], CURRENCIES.getValue(m.groupValues[1]))
        }
        t = Regex("(\\d{1,3}(?:\\.\\d{3})+|\\d+)(?:,(\\d{1,2}))?\\s?([\$€£]|USD|EUR|GBP)(?![\\p{L}])").replace(t) { m ->
            money(m.groupValues[1], m.groupValues[2], CURRENCIES.getValue(m.groupValues[3]))
        }
        // thousands separators: 1.250.000 → 1250000
        t = Regex("\\b\\d{1,3}(?:\\.\\d{3})+\\b(?![.,]\\d)").replace(t) { it.value.replace(".", "") }
        // versions: HDMI 2.1 → iki nokta bir
        t = Regex("\\b(\\d+)\\.(\\d+)\\b").replace(t) { "${num(it.groupValues[1])} nokta ${num(it.groupValues[2])}" }
        // ordinals: "3. kat" → üçüncü kat; "II. Dünya Savaşı", "III. Selim" → ikinci, üçüncü
        t = Regex("\\b(\\d+)\\.(?=\\s+[$LOWER])").replace(t) { ordinal(it.groupValues[1]) }
        t = Regex("(?<![\\p{L}\\d.])([IVXLCDM]{2,7}|[IVX])\\.(?=\\s+[\\p{L}])").replace(t) { m ->
            roman(m.groupValues[1])?.let { ordinal(it.toString()) } ?: m.value
        }
        // fractions: 3/4 → dörtte üç (not dates, which are done above)
        t = Regex("(?<![\\d/])(\\d{1,2})/(\\d{1,3})(?![\\d/])").replace(t) { m ->
            val (a, b) = m.destructured
            if (b.toInt() in 2..100 && a.toInt() < b.toInt()) "${locative(num(b))} ${num(a)}" else "$a bölü $b"
        }
        // ranges: 3-5 → üç ila beş (not phone numbers, dates or times)
        t = Regex("(?<![\\d:.,-])(\\d+)\\s*-\\s*(\\d+)(?![\\d:-]|[.,]\\d)").replace(t) { "${it.groupValues[1]} ila ${it.groupValues[2]}" }
        // a minus sign before a number: -5 °C → eksi beş derece
        t = Regex("(?<![\\p{L}\\d])-(?=\\d)").replace(t, "eksi ")
        // units after a number: 8 GB → sekiz gigabayt, 50 m² → elli metrekare
        val units = UNITS.keys.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }
        t = Regex("(?<=\\d)\\s*($units)(?:'([$LOWER]+))?(?![\\p{L}\\d²³/])").replace(t) { " ${UNITS.getValue(it.groupValues[1])}${it.groupValues[2]}" }
        // initialisms: TBMM → te be me me, KDV'si → ke de vesi
        t = Regex("(?<![\\p{L}\\d])((?:Wi-Fi|WiFi)|[$UPPER][${UPPER}0-9]*[$UPPER])('[$LOWER]+)?(?![\\p{L}\\d])").replace(t) { m ->
            val word = m.groupValues[1]
            // A long all-caps word with vowels is emphasis ("DİKKAT"), read as a word, not letter by letter.
            val emphasis = word.length > 5 && word.any { it in "AEIİOÖUÜ" }
            val read = AS_WORDS[word] ?: if (emphasis) word else spell(word)
            // A spelled initialism takes its suffix straight on ("ke de vesi"); a word read as written keeps the apostrophe.
            if (read == word) read + m.groupValues[2] else read + m.groupValues[2].removePrefix("'")
        }
        // percent, then every number left, with its suffix: 14'te → on dörtte
        t = Regex("%\\s?(?=\\d)").replace(t, "yüzde ")
        t = Regex("(\\d+),(\\d+)").replace(t) { "${num(it.groupValues[1])} virgül ${num(it.groupValues[2])}" }
        t = Regex("(\\d+)(?:'([$LOWER]+))?").replace(t) { num(it.groupValues[1]) + it.groupValues[2] }
        t = t.replace("/", " ").replace("&", " ve ").replace("+", " artı ").replace("=", " eşittir ")
        return t.replace(Regex("[ \\t]+"), " ").replace(Regex(" ?\\n ?"), "\n").trim()
    }
}
