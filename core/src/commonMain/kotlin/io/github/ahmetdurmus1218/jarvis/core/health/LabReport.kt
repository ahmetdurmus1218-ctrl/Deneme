package io.github.ahmetdurmus1218.jarvis.core.health

/** Text helpers for lab reports: folding that keeps every index, and numbers in either notation. */
object LabText {
    /**
     * Lowercase ASCII-ish fold, one char in → one char out, so a match in the folded line is at the
     * same place in the original ("HEMOGLOBİN" → "hemoglobin", "µ" → "u", "³" → "3").
     */
    fun fold(s: String): String {
        val sb = StringBuilder(s.length)
        for (c in s) {
            sb.append(
                when (c) {
                    'İ', 'I', 'ı' -> 'i'
                    'Ç', 'ç' -> 'c'
                    'Ğ', 'ğ' -> 'g'
                    'Ö', 'ö' -> 'o'
                    'Ş', 'ş' -> 's'
                    'Ü', 'ü' -> 'u'
                    'Â', 'â' -> 'a'
                    'Î', 'î' -> 'i'
                    'Û', 'û' -> 'u'
                    'µ', 'μ' -> 'u'
                    '³' -> '3'
                    '⁶' -> '6'
                    '⁹' -> '9'
                    '²' -> '2'
                    '–', '—', '−' -> '-'
                    '\t' -> ' '
                    else -> c.lowercaseChar()
                },
            )
        }
        return sb.toString()
    }

    /** A number standing on its own (not part of a name such as "B12" or "T4"). */
    val NUMBER = Regex("(?<![\\p{L}\\d.,^/])\\d+(?:[.,]\\d+)*(?![\\p{L}\\d])")

    fun firstNumberAt(s: String): Int = NUMBER.find(s)?.range?.first ?: -1

    /**
     * Every way [token] can be read: "11,2" → 11.2; "4.500" → 4.5 and 4500; "250.000" → 250000;
     * "1.234,5" → 1234.5. The caller picks the reading that fits the range.
     */
    fun readings(token: String): List<Double> {
        val t = token.trim()
        if (t.isEmpty()) return emptyList()
        val dots = t.count { it == '.' }
        val commas = t.count { it == ',' }
        fun d(s: String) = s.toDoubleOrNull()
        return when {
            dots == 0 && commas == 0 -> listOfNotNull(d(t))
            dots > 0 && commas > 0 -> {
                val dec = if (t.lastIndexOf(',') > t.lastIndexOf('.')) ',' else '.'
                val grp = if (dec == ',') '.' else ','
                listOfNotNull(d(t.replace(grp.toString(), "").replace(dec, '.')))
            }
            dots + commas > 1 -> listOfNotNull(d(t.replace(".", "").replace(",", "")))
            else -> {
                val sep = if (dots == 1) '.' else ','
                val (a, b) = t.split(sep)
                val decimal = d("$a.$b")
                val grouped = if (b.length == 3 && a != "0" && a.length <= 3) d(a + b) else null
                listOfNotNull(decimal, grouped)
            }
        }
    }

    /** The plain reading of a number in a report (decimal comma or point). */
    fun parse(token: String): Double? = readings(token).firstOrNull()

    /** The reading of [token] that best fits [lo]..[hi] (the same scale as the range), else the first. */
    fun fit(token: String, lo: Double?, hi: Double?): Double? {
        val all = readings(token)
        if (all.size < 2 || (lo == null && hi == null)) return all.firstOrNull()
        val mid = when {
            lo != null && hi != null -> (lo + hi) / 2
            else -> lo ?: hi!!
        }.coerceAtLeast(1e-9)
        return all.minByOrNull { v -> kotlin.math.abs(kotlin.math.ln((v.coerceAtLeast(1e-9)) / mid)) }
    }
}

enum class LabStatus { LOW, NORMAL, HIGH, UNKNOWN }

/** One result read from a report. Numbers stay exactly as written ([value], [low], [high]). */
data class LabValue(
    /** Catalog key, or null for a test Rick does not know (then [name] is as written). */
    val key: String?,
    val name: String,
    val value: String,
    val unit: String?,
    /** The range as written in the report; null when the report gives none for that side. */
    val low: String?,
    val high: String?,
    /** True when the range is the catalog's general one, not the report's. */
    val generalRange: Boolean,
    val status: LabStatus,
    /** The value is at an emergency level (or a test that is urgent whenever it is high). */
    val critical: Boolean,
    /** A "<" or ">" written before the value ("<0,01"). */
    val comparator: String? = null,
) {
    val test: LabCatalog.Test? get() = key?.let { LabCatalog.byKey(it) }
    val number: Double? get() = LabText.fit(value, low?.let(LabText::parse), high?.let(LabText::parse))
}

/**
 * Reads blood test results out of a report's text (a PDF, a picture read out by the vision model, or
 * lines typed into the chat): one result per line, "name  value  unit  range  flag" in any of the
 * usual layouts. A known test is found by its name; an unknown one only when the line also has a range,
 * so dates, phone numbers and page numbers are not taken for results.
 */
object LabReport {

    private val COMPARATOR_VALUE = Regex("([<>≤≥]=?)?\\s*(\\d+(?:[.,]\\d+)*)")
    private val RANGE = Regex("(?<![\\d.,])(\\d+(?:[.,]\\d+)*)\\s*-\\s*(\\d+(?:[.,]\\d+)*)")
    private val ONE_SIDED = Regex("([<>≤≥]=?)\\s*(\\d+(?:[.,]\\d+)*)")
    private val UNIT = Regex(
        "^\\s*((?:x\\s*)?10\\s*\\^?\\s*[0-9]+\\s*/\\s*[a-z]+|[a-z%][a-z0-9%/.]*(?:/[a-z0-9.]+)*)",
    )
    private val FLAG_HIGH = Regex("(?<![\\p{L}])(h|hh|y|yuksek|high)(?![\\p{L}])|↑")
    private val FLAG_LOW = Regex("(?<![\\p{L}])(l|ll|d|dusuk|low)(?![\\p{L}])|↓")
    private val NAME = Regex("^\\s*([\\p{L}][\\p{L} ()./-]{1,40}?)\\s*[:=]?\\s*(?=[<>≤≥]?\\s*\\d)")

    /** Every result found in [text], each test once (its first line). */
    fun parse(text: String): List<LabValue> {
        val out = LinkedHashMap<String, LabValue>()
        for (raw in text.lineSequence()) {
            val line = raw.replace(' ', ' ').trim()
            if (line.length < 3 || line.length > 200) continue
            val v = parseLine(line) ?: continue
            val id = v.key ?: LabText.fold(v.name)
            if (id !in out) out[id] = v
        }
        return out.values.toList()
    }

    /** True when [text] reads as test results (at least two found). */
    fun looksLike(text: String): Boolean = parse(text).size >= 2

    fun parseLine(line: String): LabValue? {
        val folded = LabText.fold(line)
        val known = LabCatalog.find(folded)
        val nameEnd: Int
        val name: String
        if (known != null) {
            nameEnd = known.second
            name = known.first.name
        } else {
            val m = NAME.find(folded) ?: return null
            nameEnd = m.groups[1]!!.range.last + 1
            name = line.substring(m.groups[1]!!.range).trim().trimEnd(':', '(', '-', '.').trim()
            if (name.length < 2) return null
        }
        // The result: the first number after the name (skipping "(HGB)" and similar).
        val rest = folded.substring(nameEnd)
        val valueMatch = Regex("(?<![\\p{L}\\d.,^/])([<>≤≥]=?)?\\s*(\\d+(?:[.,]\\d+)*)(?![\\p{L}\\d])").find(rest) ?: return null
        val comparator = valueMatch.groups[1]?.value
        val valueRange = valueMatch.groups[2]!!.range
        val value = line.substring(nameEnd + valueRange.first, nameEnd + valueRange.last + 1)
        // Between the name and the value only a short note may stand ("(HGB)", ":", "Sonuç").
        val between = rest.substring(0, valueMatch.range.first)
        if (between.count { it.isLetter() } > 14) return null
        val after = rest.substring(valueRange.last + 1)
        val unitGroup = UNIT.find(after)?.groups?.get(1)?.takeIf { u ->
            val f = u.value.trim()
            f.isNotEmpty() && !FLAG_HIGH.matches(f) && !FLAG_LOW.matches(f) &&
                (f.contains('/') || f.contains('%') || f.replace(" ", "") in BARE_UNITS)
        }
        val unit = unitGroup?.let { u -> line.substring(nameEnd + valueRange.last + 1 + u.range.first, nameEnd + valueRange.last + 1 + u.range.last + 1).trim() }
        val unitEnd = unitGroup?.range?.last?.plus(1) ?: 0
        val tail = after.substring(unitEnd.coerceIn(0, after.length))
        val tailStart = nameEnd + valueRange.last + 1 + unitEnd.coerceIn(0, after.length)

        var low: String? = null
        var high: String? = null
        RANGE.find(tail)?.let { r ->
            low = line.substring(tailStart + r.groups[1]!!.range.first, tailStart + r.groups[1]!!.range.last + 1)
            high = line.substring(tailStart + r.groups[2]!!.range.first, tailStart + r.groups[2]!!.range.last + 1)
        } ?: ONE_SIDED.find(tail)?.let { r ->
            val num = line.substring(tailStart + r.groups[2]!!.range.first, tailStart + r.groups[2]!!.range.last + 1)
            if (r.groups[1]!!.value.startsWith("<") || r.groups[1]!!.value.startsWith("≤")) high = num else low = num
        }
        val flagText = tail.replace(RANGE, " ").replace(ONE_SIDED, " ")
        val flag = when {
            FLAG_HIGH.containsMatchIn(flagText) -> LabStatus.HIGH
            FLAG_LOW.containsMatchIn(flagText) -> LabStatus.LOW
            else -> null
        }
        val test = known?.first
        if (test == null && low == null && high == null) return null
        // "Doğum tarihi 01-05-1980", "Tel 0212-…": not results.
        if (test == null && (NOT_A_TEST.containsMatchIn(LabText.fold(name)) || (value.length > 1 && value.startsWith("0") && value.none { it == '.' || it == ',' }))) return null
        // A report range of another scale (mmol/L instead of mg/dL) means the general range does not apply.
        val unitKnown = test != null && unit != null && unitKey(unit).let { u -> test.units.any { unitKey(it) == u } }
        // No unit written (typed in a sentence, or a bare table): the general range applies when the number
        // is on its scale ("hemoglobin 11,2" yes; glucose 5,4 in mmol/L no).
        val plausible = test != null && unit == null && LabText.parse(value)?.let { n ->
            (test.low == null || n >= test.low / 4) && (test.high == null || n <= test.high * 4) && (test.low != null || test.high != null)
        } == true
        val generalRange = test != null && low == null && high == null && (unitKnown || plausible || (unit == null && test.units.isEmpty()))
        if (generalRange) {
            low = test!!.low?.let(::plain)
            high = test.high?.let(::plain)
        }
        val lo = low?.let(LabText::parse)
        val hi = high?.let(LabText::parse)
        val number = LabText.fit(value, lo ?: test?.low, hi ?: test?.high) ?: return null
        val byRange = when {
            lo == null && hi == null -> LabStatus.UNKNOWN
            comparator?.startsWith("<") == true && hi != null && number <= hi -> LabStatus.NORMAL
            comparator?.startsWith(">") == true && lo != null && number >= lo -> LabStatus.NORMAL
            lo != null && number < lo -> LabStatus.LOW
            hi != null && number > hi -> LabStatus.HIGH
            else -> LabStatus.NORMAL
        }
        val status = if (byRange == LabStatus.UNKNOWN) flag ?: LabStatus.UNKNOWN else byRange
        // Emergency levels only where the scale is certain: the unit matches, or the report's own range
        // is on the catalog's scale.
        val sameScale = unitKnown || (test != null && test.units.isEmpty()) || (test != null && !generalRange && lo != null && hi != null &&
            test.low != null && test.high != null && lo < test.high * 3 && hi > test.low / 3)
        val critical = test != null && sameScale && (
            (test.criticalLow != null && number < test.criticalLow) ||
                (test.criticalHigh != null && number > test.criticalHigh) ||
                (test.urgentIfHigh && status == LabStatus.HIGH)
            ) && comparator == null
        return LabValue(test?.key, name, value, unit, low, high, generalRange, status, critical, comparator)
    }

    private val NOT_A_TEST = Regex("tarih|telefon|\\btel\\b|\\byas\\b|protokol|sayfa|saat|dogum|barkod|\\bno\\b|numara|adres|tc kimlik|kimlik")

    private val BARE_UNITS = setOf("fl", "pg", "g", "mg", "ng", "iu", "u", "mmhg", "sn", "saniye")

    private fun unitKey(u: String) = LabText.fold(u).replace(" ", "").replace("^", "").replace("*", "").removePrefix("x")

    /**
     * Results typed in a sentence ("hemoglobinim 11,2, ferritin 8 çıktı"): split at ", " / ";" / " ve "
     * first, then read like report lines.
     */
    fun parseSpoken(text: String): List<LabValue> =
        parse(text.replace(Regex(",\\s+(?=\\p{L})|;|\\s+ve\\s+|\\s+ile\\s+"), "\n"))

    /** "12.0" → "12", "0.27" → "0,27": the general range written the Turkish way. */
    fun plain(d: Double): String {
        val s = if (d == kotlin.math.floor(d)) d.toLong().toString() else d.toString()
        return s.replace('.', ',')
    }
}
