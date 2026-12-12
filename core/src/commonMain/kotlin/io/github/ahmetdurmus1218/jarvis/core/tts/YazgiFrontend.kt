package io.github.ahmetdurmus1218.jarvis.core.tts

/**
 * Text side of the yazgı-tts-1 voice (D79): written Turkish → the spoken form the model was trained on
 * (numbers, dates, times, money and initialisms read out), → its character ids, in chunks it reads well.
 *
 * Written from the published front end's rules (Apache-2.0), not a copy of its code: the model reads
 * lowercase Turkish letters and a little punctuation, so everything else is spelled out first.
 */
object YazgiFrontend {
    /** The model's characters; id = index + 2 (0 = padding, 1 = separator). */
    const val CHARS = " abcçdefgğhıijklmnoöprsştuüvyzwxqâîû.,;:!?'\"-()"
    const val SEP = 1L
    /** A chunk stays within the clip lengths the model was trained on (~18 s). */
    const val MAX_CHARS = 300
    const val SENTENCE_PAUSE = 0.35f
    const val CLAUSE_PAUSE = 0.2f

    private val INDEX: Map<Char, Long> = CHARS.withIndex().associate { (i, c) -> c to (i + 2).toLong() }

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
    )

    private val UNITS = mapOf(
        "GB" to "gigabayt", "MB" to "megabayt", "TB" to "terabayt", "KB" to "kilobayt", "mAh" to "miliamper saat",
        "km" to "kilometre", "kg" to "kilogram", "cm" to "santimetre", "mm" to "milimetre", "ml" to "mililitre",
        "sn" to "saniye", "dk" to "dakika", "Hz" to "hertz", "°C" to "derece", "lt" to "litre",
    )

    private val MONTHS = listOf("Ocak", "Şubat", "Mart", "Nisan", "Mayıs", "Haziran", "Temmuz", "Ağustos", "Eylül", "Ekim", "Kasım", "Aralık")

    private val ORDINALS = mapOf(
        "sıfır" to "sıfırıncı", "bir" to "birinci", "iki" to "ikinci", "üç" to "üçüncü", "dört" to "dördüncü",
        "beş" to "beşinci", "altı" to "altıncı", "yedi" to "yedinci", "sekiz" to "sekizinci", "dokuz" to "dokuzuncu",
        "on" to "onuncu", "yirmi" to "yirminci", "otuz" to "otuzuncu", "kırk" to "kırkıncı", "elli" to "ellinci",
        "altmış" to "altmışıncı", "yetmiş" to "yetmişinci", "seksen" to "sekseninci", "doksan" to "doksanıncı",
        "yüz" to "yüzüncü", "bin" to "bininci", "milyon" to "milyonuncu", "milyar" to "milyarıncı",
    )

    private const val UPPER = "A-ZÇĞİÖŞÜ"

    /** One chunk the model reads in one go, and the silence after it in seconds. */
    data class Chunk(val text: String, val pause: Float)

    private fun num(digits: String): String {
        if (digits.length > 1 && digits.startsWith("0")) {
            val rest = digits.trimStart('0')
            return (List(digits.length - rest.length) { "sıfır" } + (if (rest.isEmpty()) emptyList() else listOf(TurkishNumberWords.words(rest.toLong())))).joinToString(" ")
        }
        return digits.toLongOrNull()?.let { TurkishNumberWords.words(it) } ?: digits
    }

    private fun ordinal(n: String): String {
        val w = num(n).split(' ')
        return (w.dropLast(1) + (ORDINALS[w.last()] ?: w.last())).joinToString(" ")
    }

    private fun spell(word: String): String = word.filter { it.isLetter() }.map { LETTERS[it] ?: it.lowercase() }.joinToString(" ")

    /** Written text → the spoken form (still mixed case; [ids] lowercases it the Turkish way). */
    fun spoken(text: String): String {
        var t = text.replace(Regex("[\\u0000-\\u0008\\u000b-\\u001f\\u007f-\\u009f]"), " ")
            .replace('’', '\'').replace('‘', '\'').replace('“', '"').replace('”', '"').replace('–', '-').replace('—', '-')
            .replace("…", "...")
        // 12.03.2026 / 12/03/2026 → on iki Mart iki bin yirmi altı
        t = Regex("\\b(\\d{1,2})[./](\\d{1,2})[./](\\d{4})\\b").replace(t) { m ->
            val (d, mo, y) = m.destructured
            val month = mo.toInt()
            if (d.toInt() in 1..31 && month in 1..12) "${num(d.trimStart('0').ifEmpty { "0" })} ${MONTHS[month - 1]} ${num(y)}" else m.value
        }
        // 14:30 → on dört otuz; 14:00'te → on dörtte
        t = Regex("\\b([01]?\\d|2[0-3]):([0-5]\\d)\\b(?!:)('[a-zçğıöşü]+)?").replace(t) { m ->
            val h = num(m.groupValues[1].trimStart('0').ifEmpty { "0" })
            val minute = m.groupValues[2].toInt()
            val suffix = m.groupValues[3].removePrefix("'")
            (if (minute == 0) h else "$h ${num(minute.toString())}") + suffix
        }
        // money: ₺1.250,50 / 1.250,50 TL → bin iki yüz elli lira elli kuruş
        t = Regex("₺\\s?(\\d[\\d.,]*\\d|\\d)").replace(t) { "${it.groupValues[1]} TL" }
        t = Regex("(\\d{1,3}(?:\\.\\d{3})+|\\d+)(?:,(\\d{1,2}))?\\s?(?:TL|₺)(?![\\p{L}])").replace(t) { m ->
            val lira = num(m.groupValues[1].replace(".", ""))
            val kurus = m.groupValues[2].takeIf { it.isNotEmpty() }?.padEnd(2, '0')?.toInt() ?: 0
            if (kurus == 0) "$lira lira" else "$lira lira ${num(kurus.toString())} kuruş"
        }
        // thousands separators: 1.250.000 → 1250000
        t = Regex("\\b\\d{1,3}(?:\\.\\d{3})+\\b(?![.,]\\d)").replace(t) { it.value.replace(".", "") }
        // versions: HDMI 2.1 → iki nokta bir
        t = Regex("\\b(\\d+)\\.(\\d+)\\b").replace(t) { "${num(it.groupValues[1])} nokta ${num(it.groupValues[2])}" }
        // ordinals: "3. kat" → üçüncü kat
        t = Regex("\\b(\\d+)\\.(?=\\s+[a-zçğıöşü])").replace(t) { ordinal(it.groupValues[1]) }
        // ranges: 3-5 → üç ila beş (not phone numbers, dates or times)
        t = Regex("(?<![\\d:.,-])(\\d+)\\s*-\\s*(\\d+)(?![\\d:-]|[.,]\\d)").replace(t) { "${it.groupValues[1]} ila ${it.groupValues[2]}" }
        // units after a number: 8 GB → sekiz gigabayt
        val units = UNITS.keys.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }
        t = Regex("(?<=\\d)\\s*($units)(?:'([a-zçğıöşü]+))?\\b").replace(t) { " ${UNITS.getValue(it.groupValues[1])}${it.groupValues[2]}" }
        // initialisms: TBMM → te be me me, KDV'si → ke de vesi
        t = Regex("(?<![\\p{L}\\d])((?:Wi-Fi|WiFi)|[$UPPER][${UPPER}0-9]*[$UPPER])('[a-zçğıöşü]+)?(?![\\p{L}\\d])").replace(t) { m ->
            val word = m.groupValues[1]
            // A long all-caps word with vowels is emphasis ("DİKKAT"), read as a word, not letter by letter.
            val emphasis = word.length > 5 && word.any { it in "AEIİOÖUÜ" }
            val read = AS_WORDS[word] ?: if (emphasis) word else spell(word)
            read + m.groupValues[2].removePrefix("'")
        }
        // percent, then every number left, with its suffix: 14'te → on dörtte
        t = Regex("%\\s?(?=\\d)").replace(t, "yüzde ")
        t = Regex("(\\d+),(\\d+)").replace(t) { "${num(it.groupValues[1])} virgül ${num(it.groupValues[2])}" }
        t = Regex("(\\d+)(?:'([a-zçğıöşü]+))?").replace(t) { num(it.groupValues[1]) + it.groupValues[2] }
        t = t.replace("/", " ").replace("&", " ve ").replace("+", " artı ").replace("=", " eşittir ")
        return t.replace(Regex("\\s+"), " ").trim()
    }

    /** Lowercase the Turkish way (I → ı, İ → i); characters the model does not know are dropped. */
    fun normalize(text: String): String {
        val sb = StringBuilder(text.length)
        for (c in text) {
            val l = when (c) {
                'I' -> 'ı'
                'İ' -> 'i'
                else -> c.lowercaseChar()
            }
            sb.append(if (l.isWhitespace()) ' ' else l)
        }
        return sb.toString().replace(Regex("\\s+"), " ").trim()
    }

    /** Character ids of one chunk (without the separator, which the talker graph's caller appends). */
    fun ids(chunk: String): LongArray {
        val n = normalize(chunk).filter { it in INDEX }.replace(Regex(" +"), " ").trim()
        return n.map { INDEX.getValue(it) }.toLongArray()
    }

    /** Written [text] → chunks of whole sentences of at most [MAX_CHARS] spoken characters. */
    fun chunks(text: String, maxChars: Int = MAX_CHARS): List<Chunk> {
        val sentences = mutableListOf<String>()
        for (part in spoken(text).split(Regex("(?<=[.!?])\\s+")).map { it.trim() }.filter { it.isNotEmpty() }) {
            var rest = part
            while (rest.length > maxChars) {
                val cuts = Regex("[,;:]\\s").findAll(rest).map { it.range.last + 1 }.filter { it <= maxChars }.toList()
                val cut = cuts.lastOrNull() ?: (rest.lastIndexOf(' ', maxChars).takeIf { it > 0 }?.plus(1) ?: maxChars)
                sentences += rest.substring(0, cut).trim()
                rest = rest.substring(cut).trim()
            }
            if (rest.isNotEmpty()) sentences += rest
        }
        val packed = mutableListOf<String>()
        for (s in sentences) {
            if (packed.isNotEmpty() && packed.last().length + 1 + s.length <= maxChars) packed[packed.lastIndex] = packed.last() + " " + s
            else packed += s
        }
        return packed.filter { ids(it).isNotEmpty() && it.any { c -> c.isLetter() } }.map {
            Chunk(it, if (it.trimEnd('"', '\'', ')').lastOrNull() in setOf('.', '!', '?')) SENTENCE_PAUSE else CLAUSE_PAUSE)
        }
    }
}
