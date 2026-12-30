package io.github.ahmetdurmus1218.jarvis.core.bills

import io.github.ahmetdurmus1218.jarvis.core.knowledge.TextStore
import io.github.ahmetdurmus1218.jarvis.core.router.Addressed
import io.github.ahmetdurmus1218.jarvis.core.text.Turkish
import io.github.ahmetdurmus1218.jarvis.core.text.TurkishNumbers
import io.github.ahmetdurmus1218.jarvis.core.time.Now
import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** A bill as the user said it, before it is kept (D165). [due]: days since 1970-01-01, null when no date was said. */
@Serializable
data class BillDraft(val name: String, val kurus: Long, val due: Long? = null)

@Serializable
data class Bill(
    val id: Long,
    val name: String,
    /** The amount in kuruş, so sums are exact. */
    val kurus: Long,
    val due: Long? = null,
    /** When it was marked as paid; 0 = not yet. */
    val paidAt: Long = 0,
    val addedAt: Long = 0,
) {
    val paid: Boolean get() = paidAt > 0
}

/** Days as numbers and back, in Turkish words. */
object Days {
    fun of(year: Int, month: Int, day: Int): Long? = runCatching { LocalDate(year, month, day).toEpochDays().toLong() }.getOrNull()
    fun of(now: Now): Long = of(now.year, now.month, now.day) ?: 0L
    fun date(day: Long): LocalDate = LocalDate.fromEpochDays(day.toInt())

    /** "3 Ocak", with the year only when it is not this one. */
    fun say(day: Long, today: Long): String {
        val d = date(day)
        val text = "${d.day} ${Turkish.monthName(d.month.ordinal + 1)}"
        return if (d.year == date(today).year || day - today in 0..120) text else "$text ${d.year}"
    }

    /** "bugün son gün", "yarın son gün", "5 gün kaldı", "2 gün geçti". */
    fun left(day: Long, today: Long): String = when (val n = day - today) {
        0L -> "bugün son gün"
        1L -> "yarın son gün"
        in 2..Long.MAX_VALUE -> "$n gün kaldı"
        else -> "${-n} gün geçti"
    }
}

/** Amounts: "1.250,75" and what a person may type or say. */
object Money {
    fun say(kurus: Long): String = plain(kurus) + " lira"

    fun plain(kurus: Long): String {
        val lira = (kurus / 100).toString().reversed().chunked(3).joinToString(".").reversed()
        val rest = kurus % 100
        return if (rest == 0L) lira else "$lira,${rest.toString().padStart(2, '0')}"
    }

    /** "640,50", "1.250,75", "640.5", "1250" → kuruş; null when it is not an amount. */
    fun parse(text: String): Long? {
        val t = text.trim().trimEnd('.', ',')
        if (!Regex("\\d+(?:[.,]\\d+)*").matches(t)) return null
        // The last separator is the decimal one when one or two digits follow it; every other one groups thousands.
        val cut = t.lastIndexOfAny(charArrayOf('.', ',')).takeIf { it >= 0 && t.length - it - 1 in 1..2 }
        val whole = (if (cut == null) t else t.substring(0, cut))
        val groups = whole.split('.', ',')
        if (groups.size > 1 && (groups.first().length !in 1..3 || groups.drop(1).any { it.length != 3 })) return null
        val lira = groups.joinToString("").take(12).toLongOrNull() ?: return null
        val rest = if (cut == null) 0L else t.substring(cut + 1).padEnd(2, '0').toLong()
        return (lira * 100 + rest).takeIf { it in 1..MAX }
    }

    /** Ten million lira: anything larger is a slip, not a household bill. */
    private const val MAX = 1_000_000_000L
}

/** The user's bills, in the app's encrypted files. Rick only writes them down and reminds; it never pays anything. */
class BillBook(private val store: TextStore, private val clock: () -> Long = { 0L }) {
    @Serializable
    private data class Saved(val nextId: Long = 1, val items: List<Bill> = emptyList(), val remindedOn: Long = 0)

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private var state = store.read(FILE)?.let { runCatching { json.decodeFromString(Saved.serializer(), it) }.getOrNull() } ?: Saved()

    private fun save() = store.write(FILE, json.encodeToString(Saved.serializer(), state))
    private fun key(s: String) = Turkish.normalize(s).replace(Regex("[^a-z0-9 ]"), " ").replace(Regex(" +"), " ").trim()

    /** Unpaid first, the nearest last day on top; then the paid ones, newest first. */
    fun items(): List<Bill> = open() + state.items.filter { it.paid }.sortedByDescending { it.paidAt }
    fun open(): List<Bill> = state.items.filter { !it.paid }.sortedWith(compareBy<Bill> { it.due ?: Long.MAX_VALUE }.thenBy { it.addedAt })
    fun total(): Long = open().sumOf { it.kurus }

    fun add(d: BillDraft): Bill {
        // The same bill told twice (same name, amount and day) is one bill.
        state.items.firstOrNull { !it.paid && key(it.name) == key(d.name) && it.kurus == d.kurus && it.due == d.due }?.let { return it }
        val b = Bill(state.nextId, d.name.trim(), d.kurus, d.due, addedAt = clock())
        // The oldest paid ones go when there are very many; an unpaid one never does.
        val room = state.items.filter { it.paid }.sortedBy { it.paidAt }.take((state.items.size + 1 - MAX_BILLS).coerceAtLeast(0)).map { it.id }.toSet()
        state = state.copy(nextId = state.nextId + 1, items = state.items.filter { it.id !in room } + b)
        save()
        return b
    }

    fun change(id: Long, d: BillDraft) = edit(id) { it.copy(name = d.name.trim(), kurus = d.kurus, due = d.due) }
    fun setPaid(id: Long, paid: Boolean) = edit(id) { it.copy(paidAt = if (paid) clock().coerceAtLeast(1) else 0) }

    private fun edit(id: Long, f: (Bill) -> Bill) {
        state = state.copy(items = state.items.map { if (it.id == id) f(it) else it })
        save()
    }

    /** Takes it out and gives it back, for "Geri al" ([restore]). */
    fun remove(id: Long): Bill? {
        val b = state.items.firstOrNull { it.id == id } ?: return null
        state = state.copy(items = state.items.filter { it.id != id })
        save()
        return b
    }

    fun restore(b: Bill) {
        if (state.items.any { it.id == b.id }) return
        state = state.copy(items = (state.items + b).sortedBy { it.id })
        save()
    }

    /** The unpaid bill [text] speaks of ("elektrik faturasını ödedim"): the nearest last day when there are several. */
    fun find(text: String): Bill? {
        val words = key(text).split(' ').filter { it.length >= 2 && it !in BillCommands.KIND_WORDS }.map { it.take(5) }
        if (words.isEmpty()) return open().singleOrNull()
        return open().firstOrNull { b -> key(b.name).split(' ').any { w -> words.any { w.startsWith(it) || it.startsWith(w) && w.length >= 3 } } }
    }

    /** What Rick says when it is opened: once a day, about what is due within [BillReminder.DAYS_BEFORE] days or late. */
    fun reminderToday(today: Long): String? {
        if (state.remindedOn == today) return null
        val text = BillReminder.text(open(), today) ?: return null
        state = state.copy(remindedOn = today)
        save()
        return text
    }

    private companion object {
        const val FILE = "bills.json"
        const val MAX_BILLS = 500
    }
}

/** When and with what words Rick reminds of a bill. */
object BillReminder {
    const val DAYS_BEFORE = 3L
    private const val HOUR = 10
    private const val DAY_MS = 86_400_000L

    /** Due within [DAYS_BEFORE] days or late: "Elektrik: 640,50 lira, yarın son gün." */
    fun text(open: List<Bill>, today: Long): String? {
        val near = open.filter { it.due != null && it.due - today <= DAYS_BEFORE }.sortedBy { it.due }
        if (near.isEmpty()) return null
        return near.take(3).joinToString(" ") { "${it.name}: ${Money.say(it.kurus)}, ${Days.left(it.due!!, today)}." } +
            if (near.size > 3) " ${near.size - 3} fatura daha var." else ""
    }

    /**
     * The next moment to remind, at ten in the morning: three days before, the day before and on the last day of an unpaid
     * bill. Null when there is nothing to remind of.
     */
    fun next(open: List<Bill>, now: Now): Long? {
        val today = Days.of(now)
        val midnight = now.epochMillis - ((now.hour * 60L + now.minute) * 60_000L) - now.epochMillis % 60_000L
        return open.mapNotNull { it.due }.flatMap { listOf(it - DAYS_BEFORE, it - 1, it) }
            .map { midnight + (it - today) * DAY_MS + HOUR * 3_600_000L }.filter { it > now.epochMillis }.minOrNull()
    }
}

sealed interface BillAction {
    /** "Elektrik faturası 640,50 lira, son gün 3 Ocak": shown on a card, kept only after "Kaydet". */
    data class Add(val draft: BillDraft) : BillAction
    data class Paid(val bill: Bill) : BillAction
    data class NotFound(val name: String) : BillAction
    data object Show : BillAction
}

/** Turkish bill sentences. Strict: a sentence that says or asks anything else goes to the ordinary answer. */
object BillCommands {
    private val LIST = Regex(
        "^(?:(?:butun |tum |odenmemis |bekleyen )?faturalar(?:im)?(?:i)?|fatura listem?|fatura cuzdanim?|(?:odenmemis|bekleyen|odenecek) (?:hangi )?fatura(?:lar|larim|m)?|hangi faturalar(?:im)?|" +
            "(?:odenmemis |odenecek )?faturalarim(?:in)? toplami?|toplam (?:fatura(?:m|larim)?|borcum)|odeyecegim faturalar)" +
            "(?: (?:goster|gosterir misin|ac|listele|neler|ne|nedir|var mi|var|ne kadar|kac lira|kac para|toplami ne kadar))*$",
    )
    private val PAID = Regex("^(.*?)(?:faturasini|faturami|faturayi|faturasi|faturalarimi|aidatini|aidati|aidatimi|kirayi|kirami|kira|taksitini|taksidini|taksiti|taksidi|borcunu|borcumu|borcu)\\s+(?:odedim|odendi|odedik|yatirdim|hallettim)$")

    /** Words that say what kind of thing it is, not whose bill it is. */
    internal val KIND_WORDS = setOf("fatura", "faturasi", "faturasini", "faturami", "faturam", "faturayi", "aidat", "aidati", "aidatini", "aidatimi", "kira", "kirayi", "kirami", "kiram", "taksit", "taksiti", "taksidi", "taksitini", "taksidini", "taksidim", "taksitim", "borc", "borcu", "borcum", "borcunu", "borcumu", "icin")
    private val KIND = Regex("\\b(fatura(?:si|m)?|aidat(?:i|im)?|kira(?:m|si)?|taksi[td](?:i|im)|taksit|borc(?:u|um))\\b")
    private const val AMOUNT = "(\\d+(?:[.,]\\d+)*)\\s*(?:lira(?:\\w{0,3})?|tl(?:\\w{0,3})?)(?:\\s+(\\d{1,2})\\s*kurus)?"
    private val MONEY = Regex("(?<![\\d.,])$AMOUNT\\b")
    private val FILLER = setOf(
        "1", "son", "gun", "gunu", "gunum", "odeme", "tarihi", "tarih", "vade", "vadesi", "kadar", "geldi", "gelmis", "var", "bu", "ay", "ayin", "aylik", "yeni", "bir",
        "ekle", "kaydet", "yaz", "not", "al", "et", "hatirlat", "hatirlatir", "misin", "bana", "tutar", "tutari", "toplam", "ve", "ile", "da", "de", "icin", "odenecek", "odemem", "lazim",
        "gerek", "faturalara", "faturalarima", "listeye", "lutfen", "benim",
    )
    private const val MONTHS = "ocak|subat|mart|nisan|mayis|haziran|temmuz|agustos|eylul|ekim|kasim|aralik"
    private val MONTH_NAMES = MONTHS.split('|')
    private val WEEK = listOf("pazartesi", "sali", "carsamba", "persembe", "cuma", "cumartesi", "pazar")
    private val DATE_WORDS = Regex("\\b(\\d{1,2}) ?($MONTHS)[a-z]{0,4}(?: (20\\d{2})\\w{0,3})?\\b")
    private val DATE_DIGITS = Regex("(?<![\\d.,/])(\\d{1,2})[./](\\d{1,2})(?:[./](20\\d{2}|\\d{2}))?(?![\\d/])")
    private val DAY_OF_MONTH = Regex("\\bayin (\\d{1,2})[a-z]{0,6}\\b")
    private val DAYS_ON = Regex("\\b(\\d{1,3}) gun (?:sonra|kaldi|var)\\w{0,2}\\b")
    private val WEEKDAY = Regex("\\b(${WEEK.joinToString("|")})(?: gunu?)?\\b")

    fun parse(raw: String, book: BillBook, now: Now): BillAction? {
        val said = Addressed.command(raw).trim()
        if (said.length > 160) return null
        val asks = said.endsWith("?")
        val n = Turkish.normalize(said).trimEnd('.', '?', '!', ' ', ',')
        if (LIST.matches(n)) return BillAction.Show
        if (asks) return null
        PAID.matchEntire(n)?.let { m ->
            if (book.open().isEmpty()) return null
            return book.find(n.substringBeforeLast(' '))?.let { BillAction.Paid(it) } ?: BillAction.NotFound(m.groupValues[1].trim())
        }
        return add(said, now)?.let { BillAction.Add(it) }
    }

    /** "Elektrik faturası 640,50 lira, son gün 3 Ocak"; null when a word is left that is none of this. */
    fun add(raw: String, now: Now): BillDraft? {
        val n = " " + TurkishNumbers.wordsToDigits(Turkish.normalize(raw)) + " "
        val kind = KIND.find(n) ?: return null
        val money = MONEY.find(n) ?: return null
        val lira = Money.parse(money.groupValues[1]) ?: return null
        val kurus = lira + (money.groupValues[2].toLongOrNull()?.takeIf { it in 0..99 && lira % 100 == 0L } ?: 0L)
        var rest = n.replaceRange(money.range, " ".repeat(money.value.length))
        val (due, where) = day(rest, now) ?: (null to null)
        if (where != null) rest = rest.replaceRange(where, " ".repeat(where.last - where.first + 1))
        // The name: the words right before "faturası", at most three; "yeni elektrik faturası geldi" → "elektrik".
        val before = rest.substring(0, kind.range.first).split(' ', ',', '.').filter { it.isNotEmpty() && it !in FILLER }
        if (before.size > 3) return null
        val after = rest.substring(kind.range.last + 1).split(' ', ',', '.', ':', '-').filter { it.isNotEmpty() && it !in FILLER }
        if (after.isNotEmpty()) return null
        val own = names(raw, before)
        val what = kind.groupValues[1]
        val name = when {
            what.startsWith("fatura") -> if (own.isEmpty()) "Fatura" else own
            what.startsWith("aidat") -> if (own.isEmpty()) "Aidat" else "$own aidatı"
            what.startsWith("kira") -> if (own.isEmpty()) "Kira" else "$own kirası"
            what.startsWith("taksi") -> if (own.isEmpty()) "Taksit" else "$own taksiti"
            else -> if (own.isEmpty()) "Borç" else "$own borcu"
        }
        return BillDraft(Turkish.capitalizeFirst(name), kurus, due)
    }

    /** The user's own spelling of the [words] of the name ("dogalgaz" → "Doğalgaz"). */
    private fun names(raw: String, words: List<String>): String {
        val own = raw.split(Regex("[\\s,.:;]+")).filter { it.isNotBlank() }
        return words.joinToString(" ") { w -> own.firstOrNull { Turkish.normalize(it) == w } ?: w }
    }

    /** The last day as typed in the form: "3 Ocak", "03.01.2027", "yarın"; null when it is no date. */
    fun dateOf(text: String, now: Now): Long? {
        val n = " " + TurkishNumbers.wordsToDigits(Turkish.normalize(text)).trim() + " "
        val (at, where) = day(n, now) ?: return null
        return at.takeIf { n.removeRange(where).split(' ', '.', ',').all { it.isEmpty() || it in FILLER } }
    }

    private fun day(n: String, now: Now): Pair<Long, IntRange>? {
        val today = Days.of(now)
        fun near(day: Int, month: Int): Long? {
            // Said without a year: this year's, unless it went by more than a month and a half ago.
            val here = Days.of(now.year, month, day)
            return if (here != null && here >= today - 45) here else Days.of(now.year + 1, month, day) ?: here
        }
        DATE_WORDS.find(n)?.let { m ->
            val d = m.groupValues[1].toInt(); val mo = MONTH_NAMES.indexOf(m.groupValues[2]) + 1
            val at = m.groupValues[3].toIntOrNull()?.let { Days.of(it, mo, d) } ?: near(d, mo) ?: return null
            return at to m.range
        }
        DATE_DIGITS.find(n)?.let { m ->
            val d = m.groupValues[1].toInt(); val mo = m.groupValues[2].toInt()
            if (mo !in 1..12) return@let
            val y = m.groupValues[3].toIntOrNull()?.let { if (it < 100) 2000 + it else it }
            return (if (y != null) Days.of(y, mo, d) else near(d, mo))?.let { it to m.range }
        }
        DAY_OF_MONTH.find(n)?.let { m ->
            val d = m.groupValues[1].toInt()
            val here = Days.of(now.year, now.month, d)
            val at = if (here != null && here >= today) here else (if (now.month == 12) Days.of(now.year + 1, 1, d) else Days.of(now.year, now.month + 1, d)) ?: return null
            return at to m.range
        }
        DAYS_ON.find(n)?.let { m -> return (today + m.groupValues[1].toInt()) to m.range }
        Regex("\\b(obur gun|yarin|bugun)\\b").find(n)?.let { m ->
            return (today + when (m.value) { "bugun" -> 0; "yarin" -> 1; else -> 2 }) to m.range
        }
        WEEKDAY.find(n)?.let { m ->
            val want = WEEK.indexOf(m.groupValues[1]) + 1
            return (today + (want - now.isoDayOfWeek + 7) % 7) to m.range
        }
        return null
    }

    /** What Rick says back. [today]: days since 1970-01-01. */
    fun say(a: BillAction, book: BillBook, today: Long): String = when (a) {
        is BillAction.Add -> ask(a.draft, today)
        is BillAction.Paid -> "${a.bill.name} ödendi olarak işaretlendi." + rest(book)
        is BillAction.NotFound -> if (a.name.isBlank()) "Hangi fatura? Birden fazla var." else "Ödenmemiş faturalarınız arasında \"${a.name}\" bulamadım."
        BillAction.Show -> summary(book, today)
    }

    fun ask(d: BillDraft, today: Long): String =
        "${d.name}, ${Money.say(d.kurus)}" + (d.due?.let { ", son gün ${Days.say(it, today)}" } ?: "") + ". Kaydedeyim mi?"

    fun saved(b: Bill, today: Long): String =
        "Kaydettim: ${b.name}, ${Money.say(b.kurus)}." + (b.due?.let { if (it > today) " Son günden önce hatırlatırım." else " Dikkat, ${Days.left(it, today)}." } ?: " Son günü yazarsanız hatırlatırım.")

    private fun rest(book: BillBook): String = book.open().let { o -> if (o.isEmpty()) " Bekleyen fatura kalmadı." else " Kalan ${o.size} fatura, toplam ${Money.say(o.sumOf { it.kurus })}." }

    fun summary(book: BillBook, today: Long): String {
        val o = book.open()
        if (o.isEmpty()) return "Bekleyen faturanız yok. Eklemek için örneğin \"elektrik faturası 640 lira, son gün 3 Ocak\" deyin."
        val first = o.first()
        val due = first.due?.let { " İlk sırada ${first.name}: ${Days.left(it, today)}." } ?: ""
        return "${o.size} fatura bekliyor, toplam ${Money.say(book.total())}.$due"
    }
}
