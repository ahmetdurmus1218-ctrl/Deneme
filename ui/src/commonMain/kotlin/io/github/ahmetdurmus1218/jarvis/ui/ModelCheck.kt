package io.github.ahmetdurmus1218.jarvis.ui

import io.github.ahmetdurmus1218.jarvis.core.llm.*
import io.github.ahmetdurmus1218.jarvis.core.models.FileBundle
import io.github.ahmetdurmus1218.jarvis.core.text.Turkish
import kotlinx.coroutines.*
import kotlin.time.TimeSource

/**
 * The short exam: every installed brain answers the same questions, one after another. Only exact answers count;
 * no question or answer of the user's is read or kept.
 */
internal object ModelCheck {
    /** [expected]: the accepted answers, separated by "|". */
    class Question(val area: String, val ask: String, val expected: String)

    val quiz = listOf(
        Question("hesap", "12 artı 17 kaç?", "29"),
        Question("hesap", "7 kere 8 kaç?", "56"),
        Question("hesap", "100 eksi 37 kaç?", "63"),
        Question("Türkçe", "\"Sıcak\" sözcüğünün zıt anlamlısı nedir?", "soğuk"),
        Question("Türkçe", "\"Kitaplık\" sözcüğünün kökü nedir?", "kitap"),
        Question("Türkçe", "\"Siyah\" sözcüğünün eş anlamlısı nedir?", "kara"),
        Question("mantık", "Ali Veli'den uzun, Veli de Can'dan uzun. En kısa olan kim?", "can"),
        Question("mantık", "2, 4, 8, 16 dizisinde sıradaki sayı kaç?", "32"),
        Question("mantık", "Bütün kediler hayvandır. Pamuk bir kedidir. Pamuk hayvan mıdır? (evet/hayır)", "evet"),
        Question("komut", "\"Yarın sabah yedide beni uyandır\" isteği hangisidir: alarm, arama, müzik?", "alarm"),
        Question("komut", "\"Sesi biraz kıs\" isteğinde ses artırılacak mı, azaltılacak mı? (artır/azalt)", "azalt|azaltılacak|azaltmak"),
        Question("komut", "\"Anneme geç kalacağımı yaz\" isteğinde mesaj kime gidecek?", "anneme|anne|annem|annene|annenize|anneye"),
    )

    fun accepts(raw: String, expected: String): Boolean {
        val clean = Turkish.lowercase(raw.substringAfterLast("</think>").trim().trim('.', '!', '*', '"', '\'', ' ', '\n'))
        return clean in expected.split('|')
    }

    /** What one brain did in the exam. Times in ms; null: not measured. */
    class Result(
        val name: String,
        val right: Map<String, Int>,
        val asked: Map<String, Int>,
        val firstMs: List<Long>,
        val totalMs: List<Long>,
        val tokensPerSec: List<Double>,
        val switchMs: Long?,
        val loadMs: Long?,
        val leastFreeMb: Long?,
        val hottest: Int?,
        val hottestBatteryC: Double?,
        val batteryUsed: Int?,
    )

    fun <T : Comparable<T>> median(values: List<T>): T? = values.sorted().let { if (it.isEmpty()) null else it[(it.size - 1) / 2] }

    /** The brains side by side, best first: more right answers, then the quicker answer. */
    fun compare(results: List<Result>): String {
        if (results.isEmpty()) return ""
        val out = StringBuilder("Karşılaştırma (orta değer)\n")
        val ordered = results.sortedWith(compareByDescending<Result> { it.right.values.sum() }.thenBy { median(it.totalMs) ?: Long.MAX_VALUE })
        for (r in ordered) {
            out.append(r.name).append(" · ").append(r.right.values.sum()).append('/').append(r.asked.values.sum()).append(" doğru")
            out.append(" (").append(r.asked.keys.joinToString(", ") { "$it ${r.right[it] ?: 0}/${r.asked[it]}" }).appendLine(")")
            out.append("  ilk parça ").append(median(r.firstMs)?.let { "$it ms" } ?: "—")
            out.append(" · cevap ").append(median(r.totalMs)?.let { "$it ms" } ?: "—")
            median(r.tokensPerSec)?.let { out.append(" · ").append((it * 10).toLong() / 10.0).append(" token/sn") }
            out.appendLine()
            out.append("  geçiş + ilk parça ").append(r.switchMs?.let { "$it ms" } ?: "—")
            out.append(" · yükleme ").append(r.loadMs?.let { "$it ms" } ?: "—")
            out.append(" · en az boş ").append(r.leastFreeMb?.let { "$it MB" } ?: "—")
            out.append(" · en yüksek ısı ").append(r.hottest?.toString() ?: "—")
            out.append(" / ").append(r.hottestBatteryC?.let { "$it °C" } ?: "—")
            out.append(" · pil ").appendLine(r.batteryUsed?.let { "−%$it" } ?: "—")
        }
        return out.toString()
    }

    suspend fun run(g: AppGraph, controller: JarvisController, progress: (String) -> Unit): String {
        val b = g.brains
        val phone = g.bridge
        val out = StringBuilder()
        val results = mutableListOf<Result>()
        var stopped = false
        fun free() = controller.mode.value == CoreMode.IDLE && controller.studio?.busy?.value != true &&
            controller.workshop?.busy?.value != true && !phone.deviceLoad().busy
        if (!free() || b.forced != null) return "Ölçüm için Rick boşta ve cihaz serin olmalı."
        val models = b.allBrains().filter(b::isInstalled)
        if (models.isEmpty()) return "Uyumlu kurulu model bulunamadı. Dosya indirilmedi."
        val firstBattery = phone.batteryPercent()
        var forcedId: String? = null
        try {
            loop@ for (model in models) {
                if (!free()) { stopped = true; break }
                val id = model.id
                val name = BrainLadder.shortName(model)
                progress("$name açılıyor")
                b.forced = id
                forcedId = id
                val start = TimeSource.Monotonic.markNow()
                val right = linkedMapOf<String, Int>()
                val asked = linkedMapOf<String, Int>()
                val firsts = mutableListOf<Long>()
                val totals = mutableListOf<Long>()
                val rates = mutableListOf<Double>()
                var switchMs: Long? = null
                var currentLoad: Long? = null
                var leastFree: Long? = null
                var hottest: Int? = null
                var hottestC: Double? = null
                val battery = phone.batteryPercent()
                try {
                    val e = withContext(Dispatchers.Default) { g.engine.current }
                    if (e.brainId != id) { out.appendLine("$name · kullanılamıyor"); continue }
                    for ((i, q) in quiz.withIndex()) {
                        if (!free() || b.forced != id) { stopped = true; break }
                        progress("$name · ${i + 1}/${quiz.size}")
                        val t = if (i == 0) start else TimeSource.Monotonic.markNow()
                        var first: Long? = null
                        val response = StringBuilder()
                        val ok = withTimeoutOrNull(90_000L) {
                            e.stream(listOf(ChatMessage(Role.USER, q.ask + " Yalnız tek kelime veya sayı yaz.")),
                                GenerationConfig(maxTokens = 32, temperature = 0f, thinkBudget = 0)).collect { piece ->
                                if (piece.isNotBlank() && first == null) first = t.elapsedNow().inWholeMilliseconds
                                response.append(piece)
                            }
                            true
                        }
                        val ms = t.elapsedNow().inWholeMilliseconds
                        if (ok == null || response.isBlank() || e.brainId != id || model.kind == FileBundle.CHIP_BRAIN && e.backend != "yapay zekâ çipi") {
                            out.appendLine("$name · süre doldu veya yedek model devreye girdi, puanlanmadı")
                            break
                        }
                        val hit = accepts(response.toString(), q.expected)
                        asked[q.area] = (asked[q.area] ?: 0) + 1
                        right[q.area] = (right[q.area] ?: 0) + if (hit) 1 else 0
                        // The first question carries the model switch: it is shown apart from the usual times.
                        if (i == 0) { switchMs = first; currentLoad = e.stats?.loadMs } else { first?.let(firsts::add); totals += ms }
                        e.stats?.tokensPerSec?.let(rates::add)
                        val load = phone.deviceLoad()
                        leastFree = listOfNotNull(leastFree, load.freeMb).minOrNull()
                        hottest = listOfNotNull(hottest, load.heat).maxOrNull()
                        hottestC = listOfNotNull(hottestC, load.batteryC).maxOrNull()
                        out.appendLine("$name #${i + 1} ${q.area} · ${if (hit) "✓" else "×"} · ilk ${first ?: "—"} ms · toplam $ms ms · ${e.backend ?: "—"}")
                    }
                } catch (ex: CancellationException) { throw ex }
                catch (_: Exception) { out.appendLine("$name · sınama tamamlanamadı") }
                val missing = quiz.size - asked.values.sum()
                if (missing > 0) out.appendLine("$name · $missing soru eksik")
                if (missing == 0) {
                    val used = battery?.let { was -> phone.batteryPercent()?.let { (was - it).coerceAtLeast(0) } }
                    results += Result(name, right, asked, firsts, totals, rates, switchMs, currentLoad, leastFree, hottest, hottestC, used)
                }
                if (stopped) break@loop
            }
        } finally {
            if (forcedId != null && b.forced == forcedId) {
                b.forced = null
                controller.switchBrainNow()
            }
        }
        if (stopped) out.appendLine("Durduruldu · cihaz meşgul veya sıcak")
        return "Rick · Kısa sınav 2 · tam eşleşme · ${quiz.size} soru/model\n" + compare(results) +
            "\nAyrıntı\n" + out.toString() +
            "Pil %${firstBattery ?: "—"} → %${phone.batteryPercent() ?: "—"} · kısa testte yaklaşık\n"
    }
}
