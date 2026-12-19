package io.github.ahmetdurmus1218.jarvis.android

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry
import kotlinx.coroutines.*

internal object RickBenchmark {
    val models = listOf(
        "llm-gemma4-e2b-litertlm" to "Gemma 4 E2B",
        "llm-gemma4-e4b-litertlm" to "Gemma 4 E4B",
        "llm-gemma4-12b-litertlm" to "Gemma 4 12B",
    )

    private val docs = (1..32).associate { i ->
        "not-$i.md" to "# Deneme dosyası $i\nYerel test için sabit örnek dosya.\n" +
            "Bu metin bir bağlantı değil; örnek not olarak arşivde tutuluyor.\n" +
            "L%02d: [ilgili not](%s)".format(java.util.Locale.ROOT, i,
                if (i in setOf(3, 14, 22, 30)) "eksik-$i.md" else "not-${(i % 32) + 1}.md")
    }
    private val link = Regex("""(L\d{2}): \[[^\]]+]\(([^)]+)\)""")
    private const val rule = "Listede olmayan dosyalara giden kırık bağlantıların satır kimliklerini yaz. Yalnız kimlikleri yaz; örnek biçim: L01, L02. Başka metin yazma.\n"
    private val inventory = "Var olan dosyalar: ${docs.keys.joinToString()}\n"
    val expected = setOf("L03", "L14", "L22", "L30")
    val normal = rule + inventory + docs.entries.joinToString("\n\n") { "${it.key}\n${it.value}" }

    /** CPU work included in batch wall time; never inspects real files. */
    fun batch(): String {
        val candidates = docs.values.flatMap { link.findAll(it).toList() }
            .filter { it.groupValues[2] !in docs }
        return rule + inventory + candidates.joinToString("\n") { it.value }
    }

    data class Score(val found: Set<String>, val missed: Set<String>, val falsePositives: Set<String>)
    fun score(answer: String): Score {
        val ids = Regex("""\bL\d{2}\b""", RegexOption.IGNORE_CASE)
            .findAll(answer).map { it.value.uppercase(java.util.Locale.ROOT) }.toSet()
        return Score(ids intersect expected, expected - ids, ids - expected)
    }
}

@Composable
internal fun RickBenchmarkScreen(llm: AndroidLlm, registry: ModelRegistry, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    var work by remember { mutableStateOf<Job?>(null) }
    var active by remember { mutableStateOf<String?>(null) }
    val installed = remember { RickBenchmark.models.associate { it.first to llm.benchmarkInstalled(registry, it.first) } }
    val results = remember { mutableStateMapOf<String, String>() }
    BackHandler { if (active == null) close() else work?.cancel() }
    MaterialTheme {
        Surface {
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Normal / Toplu kontrol testi", style = MaterialTheme.typography.titleLarge)
                Text("32 yapay Markdown notu. Kurulu model okunur; indirme, kopyalama veya ağ yok. Her modelin iki yanıtı aynı motorda, yeni oturumda ölçülür. Bu test Rick’in sohbet süresini değil iki yöntemi ölçer.")
                for ((id, name) in RickBenchmark.models) {
                    if (installed[id] != true) {
                        Text("$name: Kurulu değil, atlandı.")
                    } else {
                        Button(enabled = active == null, onClick = {
                            active = id
                            work = scope.launch {
                                try {
                                    results[id] = withTimeout(360_000L) {
                                        llm.benchmark(registry, id) { engine ->
                                            val warmStart = SystemClock.elapsedRealtime()
                                            engine.benchmarkReady()
                                            engine.benchmarkAnswer("Yalnızca OK yaz.")
                                            val warm = SystemClock.elapsedRealtime() - warmStart
                                            val backend = engine.backend ?: "bilinmiyor"
                                            suspend fun arm(name: String, prompt: () -> String): String {
                                                val start = SystemClock.elapsedRealtime()
                                                val body = prompt()
                                                val answer = engine.benchmarkAnswer(body)
                                                val elapsed = SystemClock.elapsedRealtime() - start
                                                val score = RickBenchmark.score(answer)
                                                fun Set<String>.list() = sorted().joinToString().ifEmpty { "yok" }
                                                return "$name: $elapsed ms · ${body.encodeToByteArray().size} bayt\n" +
                                                    "Buldu: ${score.found.list()} · Kaçırdı: ${score.missed.list()} · Yanlış: ${score.falsePositives.list()}"
                                            }
                                            val raw = arm("Normal") { RickBenchmark.normal }
                                            val batch = arm("Toplu kontrol", RickBenchmark::batch)
                                            "$backend · model yükleme ve ısınma: $warm ms\n$raw\n$batch"
                                        }
                                    }
                                } catch (_: TimeoutCancellationException) {
                                    results[id] = "Süre doldu; ölçüm tamamlanmadı."
                                } catch (e: CancellationException) {
                                    results[id] = "İptal edildi."
                                    throw e
                                } catch (e: Exception) {
                                    results[id] = "Ölçülmedi: ${e.message?.take(120) ?: "model yanıt veremedi"}"
                                } finally {
                                    active = null
                                }
                            }
                        }) { Text(if (active == id) "$name ölçülüyor…" else "$name ölç") }
                        results[id]?.let { Text(it) }
                    }
                }
                if (active != null) OutlinedButton(onClick = { work?.cancel() }) { Text("İptal et") }
                else OutlinedButton(onClick = close) { Text("Rick’e dön") }
            }
        }
    }
}
