package io.github.ahmetdurmus1218.jarvis.core.vision

import io.github.ahmetdurmus1218.jarvis.core.assistant.Cannot
import io.github.ahmetdurmus1218.jarvis.core.knowledge.WikiHit
import io.github.ahmetdurmus1218.jarvis.core.knowledge.ZimBackend
import io.github.ahmetdurmus1218.jarvis.core.knowledge.ZimLibrary
import io.github.ahmetdurmus1218.jarvis.core.text.HtmlText
import io.github.ahmetdurmus1218.jarvis.core.text.Turkish

/**
 * Four things a photo can be asked for, all on the device (no internet):
 *  - REPAIR: "bunu nasıl tamir ederim": the vision model names the thing, the iFixit book gives the steps;
 *  - PLACE: "bu ürünü nereye koyayım": the vision model looks at the room and answers in words;
 *  - ERASE: "şunu sil": the user paints over it, a small inpainting model (MI-GAN) fills the hole;
 *  - ADD: "buraya bir koltuk ekle", "odayı yeniden düzenle": SD-Turbo redraws the painted part (slow, a trial).
 */
object PhotoHelp {
    enum class Kind { REPAIR, PLACE, ERASE, ADD }

    /** What the user asks of a photo, or null for an ordinary question about it. */
    fun kind(question: String): Kind? {
        val t = " " + Turkish.normalize(question).replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim() + " "
        return when {
            ERASE.any { it in t } -> Kind.ERASE
            PLACE.any { it in t } -> Kind.PLACE
            ADD.any { it in t } -> Kind.ADD
            REPAIR.any { it in t } -> Kind.REPAIR
            else -> null
        }
    }

    private val REPAIR = listOf(
        " tamir", " onar", " bozuldu", " bozuk", " kirildi", " kirik ", " calismiyor", " sokuldu", " gevsedi",
        " gicirdiyor", " sallaniyor", " yerinden cikti", " nasil takilir", " nasil sokulur", " nasil degistiririm",
        " parcasi koptu", " repair", " fix ",
    )
    private val PLACE = listOf(
        " nereye koy", " nereye konur", " nereye yerlestir", " nereye asay", " nereye asilir", " yerlestirme",
        " nereye yakisir", " nereye uyar", " odada nereye", " hangi koseye", " hangi duvara",
    )
    private val ERASE = listOf(
        " sil ", " silin", " silebilir", " sil", " kaldir", " yok et", " temizle ", " gotur ", " goruntuden cikar",
        " resimden cikar", " fotograftan cikar", " erase", " remove ",
    ) // " sil" also covers "silsene", "silermisin"
    private val ADD = listOf(
        " ekle", " koy ", " koyarsan", " yerlestir ", " yeniden duzenle", " yeniden dekore", " yeni bir duzen",
        " odayi duzenle", " degistir gorunumu", " nasil gorunur", " koysam nasil",
    )

    // ---- REPAIR ----

    /** The vision model is asked one line it can be held to; the steps themselves come from the book. */
    const val NAME_PROMPT =
        "Fotoğraftaki asıl nesneye bak. Yalnızca tek satır yaz, başka hiçbir şey yazma:\n" +
            "NESNE: <Türkçe adı, 1-4 kelime> | PARÇA: <bozuk ya da sorunlu görünen parça, yoksa ->" +
            " | MARKA: <okunabiliyorsa marka/model, yoksa -> | İNGİLİZCE: <nesnenin İngilizce adı, 1-3 kelime>"

    data class Seen(val thing: String, val part: String?, val brand: String?, val english: String?)

    /** The model's line read back; null when it named nothing usable. */
    fun seen(answer: String?): Seen? {
        val line = answer?.lineSequence()?.map { it.trim().trim('*', '`') }?.firstOrNull { "NESNE" in it.uppercase() || ":" in it } ?: return null
        fun field(key: String): String? {
            val m = Regex("$key\\s*:\\s*([^|\\n]+)", RegexOption.IGNORE_CASE).find(line) ?: return null
            return m.groupValues[1].trim().trim('.', '"', '<', '>', ' ').takeUnless { it.isEmpty() || it == "-" || it.equals("yok", true) }
        }
        val thing = field("NESNE") ?: return null
        if (thing.length > 40 || thing.count { it.isLetter() } < 2) return null
        return Seen(thing, field("PARÇA") ?: field("PARCA"), field("MARKA"), field("İNGİLİZCE") ?: field("INGILIZCE"))
    }

    /** What to look up in the iFixit book, most precise first. */
    fun searches(seen: Seen): List<String> = listOfNotNull(
        seen.brand?.let { "${it} ${seen.part ?: ""}".trim() },
        seen.part?.let { "${seen.thing} ${it}" },
        seen.brand,
        seen.thing,
        seen.english?.let { e -> seen.part?.let { "$e $it" } },
        seen.english,
    ).map { it.trim() }.filter { it.length >= 2 }.distinct()

    /** True for a hit from the repair book (its paths start "@kitap-tamir/"). */
    fun fromRepairBook(hit: WikiHit): Boolean = hit.path.startsWith(ZimLibrary.PREFIX + REPAIR_GROUP + "/")

    /** The first repair guide that fits [seen], or null. Title search first, then the text. */
    suspend fun findGuide(zim: ZimBackend, seen: Seen): WikiHit? {
        for (q in searches(seen)) {
            zim.titleSearch(q, 12).firstOrNull(::fromRepairBook)?.let { return it }
        }
        for (q in searches(seen).take(3)) {
            zim.fullTextSearch(q, 12).firstOrNull(::fromRepairBook)?.let { return it }
        }
        return null
    }

    /** The guide as numbered steps (at most [maxSteps]), from the article's plain text. */
    fun steps(html: String, maxSteps: Int = 12): List<String> {
        val text = HtmlText.toText(html)
        val lines = text.lines().map { it.trim() }.filter { it.length in 12..400 }
        // iFixit pages: "Adım 1", "Step 1" headings, each followed by what to do.
        val out = mutableListOf<String>()
        var i = 0
        while (i < lines.size && out.size < maxSteps) {
            val l = lines[i]
            if (Regex("^(Adım|Step)\\s*\\d+", RegexOption.IGNORE_CASE).containsMatchIn(l)) {
                val body = l.replace(Regex("^(Adım|Step)\\s*\\d+\\s*[:.-]?\\s*", RegexOption.IGNORE_CASE), "").ifBlank { lines.getOrNull(i + 1).orEmpty() }
                if (body.isNotBlank()) out += body
            }
            i++
        }
        if (out.isNotEmpty()) return out
        // No step headings: the first sentences that tell what to do.
        return lines.filterNot { it.startsWith("#") }.take(maxSteps)
    }

    /** The answer: what was seen, which guide, the steps; the sources say the steps come from the book. */
    fun guideAnswer(seen: Seen, title: String, steps: List<String>): String = buildString {
        append("Fotoğrafta ${seen.thing}")
        seen.part?.let { append(" görüyorum; sorun $it gibi duruyor") } ?: append(" görüyorum")
        append(". Tamir kitabındaki \"$title\" rehberine göre:\n")
        steps.forEachIndexed { n, s -> append("${n + 1}. $s\n") }
        append("Başlamadan önce fişini çekin ya da pilini çıkarın. Resimli adımlar Ayrıntılar'daki rehberde.")
    }

    /** Honest ends: the book is missing, nothing was recognised, or no guide fits. */
    val NO_BOOK = Cannot.because("tamir kitabı (iFixit) kurulu değil; Ayarlar → Kitaplar'dan \"Tamir: iFixit\" indirilirse adım adım anlatırım")
    val NO_VISION = Cannot.because("görme modeli kurulu değil; fotoğraftaki nesneyi tanıyamıyorum")
    val NOT_SEEN = Cannot.because("fotoğraftaki nesneyi tanıyamadım; daha yakından ve aydınlık bir fotoğraf deneyebilirsiniz")
    fun noGuide(seen: Seen) = Cannot.because("tamir kitabında ${seen.thing} için bir rehber bulamadım")

    const val REPAIR_GROUP = "kitap-tamir"

    // ---- PLACE ----

    /**
     * Where the thing could go in the room on the photo: in words only (nothing is drawn), with the
     * reasons, and without pretending to know sizes the photo cannot show.
     */
    fun placePrompt(question: String): String =
        "Kullanıcının sorusu: \"$question\"\n" +
            "Fotoğraftaki odaya bak. Ürünün konabileceği en iyi 1-3 yeri kısa maddelerle öner: neresi " +
            "(ör. \"pencerenin solundaki boş duvar\"), neden (ışık, geçiş yolu, priz, oranlar) ve dikkat edilecek bir şey. " +
            "Ölçüleri fotoğraftan kesin bilemezsin; ölçü gerekiyorsa bunu söyle ve metreyle ölçmesini öner. " +
            "Fotoğrafta görmediğin bir şeyi varmış gibi anlatma."

    // ---- ERASE / ADD ----

    const val PAINT_HINT_ERASE = "Silmek istediğiniz yeri parmağınızla boyayın, sonra \"Sil\"e dokunun."
    const val PAINT_HINT_ADD = "Ne eklenecekse onun gelmesini istediğiniz yeri boyayın, sonra \"Çiz\"e dokunun. Bu deneme özelliğidir; yavaştır ve sonuç her zaman gerçekçi olmayabilir."

    /** The thing to add, from "buraya kırmızı bir koltuk ekle" → "kırmızı bir koltuk"; null when it is not said. */
    fun whatToAdd(question: String): String? {
        val t = question.trim().trimEnd('.', '!', '?')
        val m = Regex("(?i)(?:buraya|şuraya|oraya|odaya|resme|fotoğrafa|fotografa)?\\s*(.+?)\\s+(?:ekle\\w*|koy\\w*|yerleştir\\w*)$").find(t) ?: return null
        val what = m.groupValues[1].replace(Regex("(?i)^(buraya|şuraya|oraya|odaya|resme|fotoğrafa|fotografa)\\s+"), "").trim()
        return what.takeIf { it.count { c -> c.isLetter() } >= 2 && it.length <= 80 }
    }
}
