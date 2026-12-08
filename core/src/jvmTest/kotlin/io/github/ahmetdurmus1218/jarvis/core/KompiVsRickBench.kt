package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.knowledge.TextStore
import io.github.ahmetdurmus1218.jarvis.core.kompi.Kompi
import io.github.ahmetdurmus1218.jarvis.core.kompi.ReplyKind
import io.github.ahmetdurmus1218.jarvis.core.memory.FactExtractor
import io.github.ahmetdurmus1218.jarvis.core.memory.PersistentMemoryStore
import io.github.ahmetdurmus1218.jarvis.core.prompt.SystemPrompt
import io.github.ahmetdurmus1218.jarvis.core.text.Turkish
import kotlinx.coroutines.runBlocking
import kotlin.test.Test

/** Side-by-side measurement, printed (not a pass/fail test). Results: docs/research/COMPISHCO.md 6B. */
class KompiVsRickBench {
    private class Mem : TextStore {
        val m = HashMap<String, String>()
        override fun read(name: String) = m[name]
        override fun write(name: String, text: String) { m[name] = text }
    }

    private data class Case(val said: String, val ask: String, val expect: String)

    private val cases = listOf(
        Case("Benim adım Ahmet", "Benim adım ne?", "ahmet"),
        Case("İstanbul'da yaşıyorum", "Ben nerede yaşıyorum?", "istanbul"),
        Case("Satranç oynamayı severim", "Ben ne severim?", "satranc"),
        Case("Mühendis olarak çalışıyorum", "Ben ne iş yapıyorum?", "muhendis"),
        Case("Fıstık alerjim var", "Neye alerjim var?", "fistik"),
        Case("Doğum günüm 5 Mayıs", "Doğum günüm ne zaman?", "mayis"),
        Case("Kahveyi sevmem", "Ben neyi sevmem?", "kahve"),
        Case("Unutma: arabanın anahtarı mutfakta", "Arabanın anahtarı nerede?", "mutfak"),
        Case("Kızımın adı Elif", "Kızımın adı ne?", "elif"),
        Case("Annem çay sever", "Annem ne sever?", "cay"),
        Case("Babam Ankara'da yaşıyor", "Babam nerede yaşıyor?", "ankara"),
        Case("Oğlumun adı Can", "Oğlumun adı ne?", "can"),
        Case("Köpeğimin adı Karabaş", "Köpeğimin adı ne?", "karabas"),
        Case("Kardeşim futbol sever", "Kardeşim ne sever?", "futbol"),
        Case("Eşim öğretmen", "Eşim ne iş yapıyor?", "ogretmen"),
        Case("Kızım resim yapmayı seviyor", "Kızım ne sever?", "resim"),
        Case("Babam emekli oldu", "Babam çalışıyor mu?", "emekli"),
        Case("Fenerbahçe'yi tutuyorum", "Hangi takımı tutuyorum?", "fenerbahce"),
    )

    private fun has(text: String, word: String) = Turkish.normalize(text).contains(word)

    @Test
    fun compare() = runBlocking {
        val out = StringBuilder()
        fun p(s: String) { out.appendLine(s) }

        p("== 1) Aynı 18 cümle: kim neyi kaydediyor, kim doğru cevaplıyor ==")
        val kompi = Kompi(seed = 7)
        var t = 0L
        var rickStored = 0; var kompiStored = 0; var kompiRight = 0
        val kompiAnswers = mutableListOf<String>()
        for (c in cases) {
            val rules = FactExtractor.byRules(c.said)
            val r = kompi.reply(c.said, now = run { t += 60_000; t })
            val kStored = r.kind == ReplyKind.HAFIZA_KAYIT || r.kind == ReplyKind.HAFIZA_PEKISTI
            if (rules.isNotEmpty()) rickStored++
            if (kStored) kompiStored++
            p("  \"${c.said}\"  Rick-kural: ${rules.firstOrNull() ?: "—"}   Kompi: ${if (kStored) "kaydetti" else "kaydetmedi (${r.kind})"}")
        }
        for (c in cases) {
            val r = kompi.reply(c.ask, now = run { t += 60_000; t })
            val ok = has(r.text, c.expect)
            if (ok) kompiRight++
            kompiAnswers += "  ${if (ok) "✓" else "✗"} ${c.ask} → ${r.text}"
        }
        p("  Rick (kurallar, modelsiz) kaydetti: $rickStored/${cases.size}   Kompi kaydetti: $kompiStored/${cases.size}")
        p("  Kompi doğru cevap: $kompiRight/${cases.size}")
        kompiAnswers.forEach(::p)

        p("== 2) Aynı bilgiyi farklı sorma biçimleri (Kompi) ==")
        val k2 = Kompi(seed = 7)
        listOf("Kızımın adı Elif", "Annem çay sever", "Babam Ankara'da yaşıyor").forEach { k2.reply(it, now = run { t += 60_000; t }) }
        val para = listOf(
            "Kızımın adı ne?" to "elif", "Kızımın ismi ne?" to "elif", "Kızımın adını hatırlıyor musun?" to "elif",
            "Elif kim?" to "kiz", "Annem ne sever?" to "cay", "Annem neyi sever?" to "cay",
            "Annemin sevdiği şey ne?" to "cay", "Annem en çok neyi sever?" to "cay", "Kim çay sever?" to "anne",
            "Babam nerede yaşıyor?" to "ankara", "Babam hangi şehirde yaşıyor?" to "ankara", "Babam nerede oturuyor?" to "ankara",
        )
        var paraOk = 0
        for ((q, e) in para) {
            val r = k2.reply(q, now = run { t += 20 * 60_000; t })
            val ok = has(r.text, e); if (ok) paraOk++
            p("  ${if (ok) "✓" else "✗"} $q → ${r.text}")
        }
        p("  Kompi: $paraOk/${para.size}")

        p("== 3) Bilgi değişince (düzeltme) ==")
        val k3 = Kompi(seed = 7)
        for (s in listOf("Kızımın adı Elif", "Annem çay sever", "Babam Ankara'da yaşıyor")) k3.reply(s, now = run { t += 60_000; t })
        for (s in listOf("Hayır, kızımın adı Ece", "Annem artık kahve sever", "Babam İzmir'de yaşıyor")) {
            val r = k3.reply(s, now = run { t += 60_000; t }); p("  $s → ${r.text}")
        }
        for ((q, e) in listOf("Kızımın adı ne?" to "ece", "Annem ne sever?" to "kahve", "Babam nerede yaşıyor?" to "izmir")) {
            val r = k3.reply(q, now = run { t += 20 * 60_000; t })
            p("  ${if (has(r.text, e)) "✓" else "✗"} $q → ${r.text}")
        }

        p("== 4) Boyut ve hız ==")
        val mem = Mem()
        val store = PersistentMemoryStore(mem)
        for (i in 0 until 600) store.add("Kullanıcının ${i}. arkadaşı ${listOf("çay", "kahve", "futbol", "satranç")[i % 4]} sever.")
        val rickBytes = mem.m.values.sumOf { it.encodeToByteArray().size }
        p("  Rick hafıza dosyası (500 kayıt üst sınırı dolu): ${rickBytes / 1024} KB, kayıt=${store.list().size}, modele her soruda giden: son ${SystemPrompt.MEMORY_IN_PROMPT}")
        p("  Kompi durum: ${kompi.stateBudgetBytes / 1024} KB sabit (bellek ${kompi.memory.sizeBytes / 1024} KB)")
        val k4 = Kompi(seed = 7)
        k4.reply("Annem çay sever")
        val qs = listOf("Annem ne sever?", "Kitap okumayı sever misin?", "Bugün hava çok güzel", "Merhaba")
        repeat(20) { qs.forEach { k4.reply(it, now = run { t += 60_000; t }) } } // warm-up
        val n = 200
        val start = System.nanoTime()
        repeat(n) { k4.reply(qs[it % qs.size], now = run { t += 60_000; t }) }
        p("  Kompi cevap süresi (bu makine, JVM): ortalama %.2f ms".format((System.nanoTime() - start) / 1e6 / n))
        println(out)
    }
}
