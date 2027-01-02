package io.github.ahmetdurmus1218.jarvis.ui

import io.github.ahmetdurmus1218.jarvis.core.llm.*
import io.github.ahmetdurmus1218.jarvis.core.models.FileBundle
import kotlinx.coroutines.*
import kotlin.time.TimeSource

internal object ModelCheck {
    private val quiz = listOf("12 artı 17 kaç?" to "29", "81 bölü 9 kaç?" to "9",
        "Türkiye'nin başkenti?" to "ankara", "Pazartesiden sonraki gün?" to "salı",
        "7 kere 8 kaç?" to "56", "Bir saat kaç dakikadır?" to "60",
        "100 eksi 37 kaç?" to "63", "Sıcak sözcüğünün zıttı?" to "soğuk",
        "Bir düzine kaç adettir?" to "12", "5, 10, 15 dizisinde sıradaki sayı?" to "20")

    fun accepts(raw: String, expected: String): Boolean {
        val clean = raw.substringAfterLast("</think>").trim().trim('.', '!', '*', '"', ' ', '\n').lowercase()
        return clean == expected
    }

    suspend fun run(g: AppGraph, controller: JarvisController, progress: (String) -> Unit): String {
        val b = g.brains
        val phone = g.bridge
        val out = StringBuilder("Rick · Kısa sınama 1 · tam eşleşme · 10 soru/model\n")
        fun free() = controller.mode.value == CoreMode.IDLE && controller.studio?.busy?.value != true &&
            controller.workshop?.busy?.value != true && !phone.deviceLoad().busy
        if (!free() || b.forced != null) return "Ölçüm için Rick boşta ve cihaz serin olmalı."
        val models = b.allBrains().filter(b::isInstalled)
        if (models.isEmpty()) return "Uyumlu kurulu model bulunamadı. Dosya indirilmedi."
        val firstBattery = phone.batteryPercent()
        var forcedId: String? = null
        try {
            loop@ for (model in models) {
                if (!free()) { out.appendLine("Durduruldu · cihaz meşgul veya sıcak"); break }
                val name = model.id
                progress("$name açılıyor")
                b.forced = name
                forcedId = name
                val start = TimeSource.Monotonic.markNow()
                var score = 0
                var attempted = 0
                try {
                    val e = withContext(Dispatchers.Default) { g.engine.current }
                    if (e.brainId != name) { out.appendLine("$name · kullanılamıyor"); continue }
                    for ((i, q) in quiz.withIndex()) {
                        if (!free() || b.forced != name) { out.appendLine("Durduruldu · cihaz meşgul veya sıcak"); break@loop }
                        progress("$name · ${i+1}/${quiz.size}")
                        val t = if (i == 0) start else TimeSource.Monotonic.markNow()
                        var first: Long? = null
                        val response = StringBuilder()
                        val ok = withTimeoutOrNull(90_000L) {
                            e.stream(listOf(ChatMessage(Role.USER, q.first + " Yalnız tek kelime veya sayı yaz.")),
                                GenerationConfig(maxTokens = 32, temperature = 0f, thinkBudget = 0)).collect { piece ->
                                if (piece.isNotBlank() && first == null) first = t.elapsedNow().inWholeMilliseconds
                                response.append(piece)
                            }
                            true
                        }
                        val ms = t.elapsedNow().inWholeMilliseconds
                        if (ok == null || e.brainId != name || model.kind == FileBundle.CHIP_BRAIN && e.backend != "yapay zekâ çipi") {
                            out.appendLine("$name · süre doldu veya yedek model devreye girdi, puanlanmadı")
                            break
                        }
                        val hit = accepts(response.toString(), q.second)
                        if (hit) score++
                        attempted++
                        val load = phone.deviceLoad()
                        val rate = e.stats?.tokensPerSec?.let { "$it token/sn" }
                            ?: first?.takeIf { ms > it }?.let { "${response.length * 1000L / (ms-it)} karakter/sn" } ?: "—"
                        out.appendLine("$name #${i+1} · ${if (hit) "✓" else "×"} · ilk ${first ?: "—"} ms · toplam $ms ms · $rate · ${e.backend ?: "—"} · boş ${load.freeMb ?: "—"} MB · ısı ${load.heat ?: "—"} · pil ${load.batteryC ?: "—"} °C")
                    }
                } catch (ex: CancellationException) { throw ex }
                catch (_: Exception) { out.appendLine("$name · sınama tamamlanamadı") }
                out.appendLine("$name · $score/$attempted doğru · ${quiz.size - attempted} eksik")
            }
        } finally {
            if (forcedId != null && b.forced == forcedId) {
                b.forced = null
                controller.switchBrainNow()
            }
        }
        return out.appendLine("Pil %${firstBattery ?: "—"} → %${phone.batteryPercent() ?: "—"} · kısa testte yaklaşık").toString()
    }
}
