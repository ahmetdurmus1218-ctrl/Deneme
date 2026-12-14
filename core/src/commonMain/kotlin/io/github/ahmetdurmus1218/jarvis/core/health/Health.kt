package io.github.ahmetdurmus1218.jarvis.core.health

import io.github.ahmetdurmus1218.jarvis.core.scene.Gorsel
import io.github.ahmetdurmus1218.jarvis.core.scene.GorselTip
import io.github.ahmetdurmus1218.jarvis.core.scene.Kaynak
import io.github.ahmetdurmus1218.jarvis.core.scene.Olcum
import io.github.ahmetdurmus1218.jarvis.core.scene.Reply
import io.github.ahmetdurmus1218.jarvis.core.scene.Sahne
import io.github.ahmetdurmus1218.jarvis.core.text.Turkish

/**
 * Health (D101). Two things:
 *  - questions about what a food, drink or medicine does ("zencefilin faydası ne", "ibuprofenin yan
 *    etkileri") go to the library like any knowledge question, with [RULE] added: benefits, harms, who
 *    must be careful, no dose, no diagnosis, 112 / 114 for emergencies;
 *  - lab results (a report given as a file, or values typed in) are read by [LabReport] and explained
 *    here with a chart and the voice, without the language model, so nothing is made up.
 */
object Health {

    const val DISCLAIMER = "Genel bilgilendirmedir, teşhis ya da tedavi değildir. Sonuçlarınızı sizi takip eden doktorla konuşun; " +
        "ilacınızı kendi başınıza bırakmayın ya da değiştirmeyin. Acil bir durumda 112'yi, zehirlenmede 114'ü arayın."

    /** Added to the system prompt for a health question. */
    const val RULE =
        "Bu bir sağlık sorusu. Kaynaklara dayan, kaynakta olmayanı söyleme. 3-5 sahne kur: önce kısa cevap; sonra \"liste\" görseliyle " +
            "faydaları; sonra \"liste\" görseliyle olası zararları ve kimlerin dikkat etmesi gerektiği (gebelik, çocuklar, kronik hastalık, " +
            "birlikte kullanılan ilaçlar); en sonda ne zaman doktora ya da eczacıya gidilmeli. Doz ya da miktar önerme, teşhis koyma, " +
            "ilacı bırakmayı ya da değiştirmeyi önerme. Göğüs ağrısı, nefes darlığı, bilinç kaybı, zehirlenme gibi acil bir durum " +
            "söz konusuysa ilk sahnede 112'yi (zehirlenmede 114'ü) söyle. İngilizce kaynakları Türkçe anlat."

    private val ASK = Regex(
        "\\b(faydasi|faydalari|faydali mi|yarari|yararlari|yararli mi|zarari|zararlari|zararli mi|yan etki\\w*|" +
            "iyi gelir|iyi gelir mi|iyi gelmez|ne ise yarar|neye iyi gelir|sagliga|saglikli mi|sagligi|" +
            "kullanilir mi|icilir mi|yenir mi|etkilesim\\w*|birlikte alinir mi|ile alinir mi|vitamini ne|" +
            "eksikligi|eksikliginde|fazlaligi|fazlaliginda|yuksekligi|dusuklugu|tahlil\\w*|kan sonuc\\w*|test sonuc\\w*)\\b",
    )

    /** True for a question about what something does to health. */
    fun isQuestion(text: String): Boolean = ASK.containsMatchIn(Turkish.normalize(text))

    /** Results typed into the chat ("hemoglobinim 11,2, ferritin 8 çıktı"): two or more, else null. */
    fun spokenResults(text: String): List<LabValue>? = LabReport.parseSpoken(text).takeIf { v -> v.size >= 2 && v.any { it.key != null } }

    fun durum(v: LabValue): String = when {
        v.critical -> "kritik"
        v.status == LabStatus.LOW -> "dusuk"
        v.status == LabStatus.HIGH -> "yuksek"
        v.status == LabStatus.NORMAL -> "normal"
        else -> "bilinmiyor"
    }

    fun olcum(v: LabValue) = Olcum(
        ad = v.name,
        deger = (v.comparator ?: "") + v.value,
        birim = v.unit,
        alt = v.low,
        ust = v.high,
        durum = durum(v),
        genel = v.generalRange,
    )

    private fun where(v: LabValue): String = when (v.status) {
        LabStatus.LOW -> "aralığın altında"
        LabStatus.HIGH -> "aralığın üstünde"
        LabStatus.NORMAL -> "aralıkta"
        LabStatus.UNKNOWN -> "aralığı belli değil"
    }

    private fun note(v: LabValue): String {
        val t = v.test ?: return "Bu testi tanımıyorum; raporda aralığın dışında görünüyor, doktorunuza sorun."
        val why = when (v.status) {
            LabStatus.LOW -> t.ifLow
            LabStatus.HIGH -> t.ifHigh
            else -> null
        }
        return listOfNotNull(t.what, why).joinToString(" ")
    }

    /**
     * The answer for a set of results: an alarm first when a value is at an emergency level, an overview
     * chart, one card per value out of range (the five most important), then what to do next. Every
     * number spoken or drawn is copied from the report, so the verifier finds it there (section 5.4).
     */
    fun explain(values: List<LabValue>, source: String): Reply {
        val scenes = mutableListOf<Sahne>()
        val critical = values.filter { it.critical }
        val off = values.filter { it.status == LabStatus.LOW || it.status == LabStatus.HIGH }
            .sortedWith(compareByDescending<LabValue> { it.critical }.thenBy { it.key == null })
        if (critical.isNotEmpty()) {
            val names = critical.joinToString(", ") { it.name }
            scenes += Sahne(
                "Dikkat: $names acil olabilecek düzeyde. Kendinizi kötü hissediyorsanız hemen 112'yi arayın; değilse bugün doktorunuza ulaşın.",
                Gorsel(GorselTip.BASLIK, baslik = "Acil olabilir: 112"),
            )
        }
        val ordered = off + values.filter { it !in off }
        val inRange = values.count { it.status == LabStatus.NORMAL }
        val summary = when {
            off.isEmpty() && inRange == values.size -> "Tahlilinizde ${values.size} değer okudum; hepsi referans aralığında."
            off.isEmpty() -> "Tahlilinizde ${values.size} değer okudum; aralığın dışında olan görmedim."
            else -> "Tahlilinizde ${values.size} değer okudum: ${off.size} tanesi aralığın dışında, $inRange tanesi aralıkta."
        }
        scenes += Sahne(summary, Gorsel(GorselTip.OLCUM, baslik = "Tahlil özeti", olcumler = ordered.take(14).map(::olcum)))
        off.take(5).forEach { v ->
            scenes += Sahne("${v.name} ${v.value}, ${where(v)}. ${note(v)}", Gorsel(GorselTip.OLCUM, olcumler = listOf(olcum(v))))
        }
        scenes += Sahne(
            if (off.isEmpty()) "Yine de sonuçları doktorunuzla konuşun. Bir değeri merak ederseniz sorun, anlatayım."
            else "Bu bir teşhis değil. Sonuçları doktorunuzla konuşun; bir değeri merak ederseniz sorun, kütüphaneden anlatayım.",
            Gorsel(GorselTip.BASLIK, baslik = "Teşhis değildir"),
        )
        return Reply(scenes, detail(ordered), listOf(Kaynak(source, "belge", "tahlil")))
    }

    private fun detail(values: List<LabValue>): String = buildString {
        // Plain lines, not a table: the chat shows text as it is, and a table there is a row of "|".
        values.forEach { v ->
            val range = when {
                v.low != null && v.high != null -> "${v.low} – ${v.high}"
                v.high != null -> "< ${v.high}"
                v.low != null -> "> ${v.low}"
                else -> "aralık yok"
            } + if (v.generalRange) ", genel" else ""
            val state = when (durum(v)) {
                "kritik" -> "⚠ acil olabilir"
                "dusuk" -> "↓ düşük"
                "yuksek" -> "↑ yüksek"
                "normal" -> "✓ aralıkta"
                else -> "?"
            }
            appendLine("• ${v.name}: ${v.comparator.orEmpty()}${v.value}${v.unit?.let { " $it" }.orEmpty()} ($range) $state")
        }
        val explained = values.filter { it.status == LabStatus.LOW || it.status == LabStatus.HIGH }
        if (explained.isNotEmpty()) {
            appendLine()
            explained.forEach { appendLine("- **${it.name}:** ${note(it)}") }
        }
        if (values.any { it.generalRange }) {
            appendLine()
            appendLine("\"genel\" yazan aralıklar raporda yoktu; yetişkinler için genel aralıktır, laboratuvarınızınki farklı olabilir.")
        }
        appendLine()
        append(DISCLAIMER)
    }
}
