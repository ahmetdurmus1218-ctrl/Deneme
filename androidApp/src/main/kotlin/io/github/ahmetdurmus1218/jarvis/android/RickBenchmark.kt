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
import io.github.ahmetdurmus1218.jarvis.core.notes.NoteBench
import kotlinx.coroutines.*

/**
 * Private measurement (not part of the chat): three jobs (small exact, large exact, needs understanding),
 * each done three ways (the model reads every note / the scanner alone / the scanner, then the model),
 * three times in alternating order, for each installed Gemma model in its own fresh engine. Notes are made up;
 * nothing is downloaded, copied or sent anywhere.
 */
internal object RickBenchmark {
    val models = listOf(
        "llm-gemma4-e2b-litertlm" to "Gemma 4 E2B",
        "llm-gemma4-e4b-litertlm" to "Gemma 4 E4B",
        "llm-gemma4-12b-litertlm" to "Gemma 4 12B",
    )

    enum class Way(val label: String) { ALL("Model hepsini okur"), SCAN("Yalnız tarayıcı"), SCAN_MODEL("Tarayıcı + model") }

    const val REPEATS = 3
    const val ARM_TIMEOUT_MS = 180_000L
    const val ANSWER_TOKENS = 400

    /** Rep 1 and 3 in one order, rep 2 in the other, so warmth and heat do not favour one way. */
    fun order(rep: Int): List<Way> = if (rep % 2 == 0) Way.entries else Way.entries.reversed()

    fun median(xs: List<Long>): Long = xs.sorted().let { it[it.size / 2] }
}

@Composable
internal fun RickBenchmarkScreen(llm: AndroidLlm, registry: ModelRegistry, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    var work by remember { mutableStateOf<Job?>(null) }
    var active by remember { mutableStateOf<String?>(null) }
    var step by remember { mutableStateOf("") }
    val installed = remember { RickBenchmark.models.associate { it.first to llm.benchmarkInstalled(registry, it.first) } }
    val results = remember { mutableStateMapOf<String, String>() }
    BackHandler { if (active == null) close() else work?.cancel() }
    MaterialTheme {
        Surface {
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Not tarama ölçümü", style = MaterialTheme.typography.titleLarge)
                Text("3 iş (küçük kesin, büyük kesin, anlam gerektiren) × 3 yol (model hepsini okur, yalnız tarayıcı, tarayıcı + model). " +
                    "Her yol 3 kez, sıra değişerek; süre orta değerdir. Notlar uydurmadır; indirme, kopyalama veya ağ yok. " +
                    "Isınma sayılmaz. Telefon prizde ve ekran açık olsun.")
                for ((id, name) in RickBenchmark.models) {
                    if (installed[id] != true) {
                        Text("$name: Kurulu değil, atlandı.")
                        continue
                    }
                    Button(enabled = active == null, onClick = {
                        active = id
                        results.remove(id)
                        work = scope.launch {
                            try {
                                results[id] = llm.benchmark(registry, id) { engine -> measure(engine) { step = it } }
                            } catch (e: CancellationException) {
                                results[id] = "İptal edildi."
                                throw e
                            } catch (e: Exception) {
                                results[id] = "Ölçülmedi: ${e.message?.take(120) ?: "model yanıt veremedi"}"
                            } finally {
                                active = null
                                step = ""
                            }
                        }
                    }) { Text(if (active == id) "$name ölçülüyor…" else "$name ölç") }
                    if (active == id && step.isNotEmpty()) Text(step)
                    results[id]?.let { Text(it) }
                }
                if (active != null) OutlinedButton(onClick = { work?.cancel() }) { Text("İptal et") }
                else OutlinedButton(onClick = close) { Text("Rick’e dön") }
            }
        }
    }
}

private suspend fun measure(engine: LiteRtLmEngine, progress: (String) -> Unit): String {
    val out = StringBuilder()
    progress("Model yükleniyor ve ısınıyor…")
    val warmStart = SystemClock.elapsedRealtime()
    engine.benchmarkReady()
    engine.benchmarkAnswer("Yalnızca OK yaz.")
    out.append("${engine.backend ?: "arka uç bilinmiyor"} · yükleme ve ısınma: ${SystemClock.elapsedRealtime() - warmStart} ms (sayılmadı)\n")
    for (job in NoteBench.jobs) {
        val times = RickBenchmark.Way.entries.associateWith { ArrayList<Long>() }
        val scores = RickBenchmark.Way.entries.associateWith { ArrayList<String>() }
        val bytes = HashMap<RickBenchmark.Way, Int>()
        val notes = HashMap<RickBenchmark.Way, String>()
        for (rep in 0 until RickBenchmark.REPEATS) {
            for (way in RickBenchmark.order(rep)) {
                if (notes[way] != null) continue
                progress("${job.name} · ${way.label} · ${rep + 1}/${RickBenchmark.REPEATS}")
                val start = SystemClock.elapsedRealtime()
                val answer: String = when (way) {
                    RickBenchmark.Way.SCAN -> withContext(Dispatchers.Default) { NoteBench.scannerAnswer(job) }.also { bytes[way] = 0 }
                    else -> {
                        val prompt = withContext(Dispatchers.Default) {
                            if (way == RickBenchmark.Way.ALL) NoteBench.allNotesPrompt(job) else NoteBench.scannerPrompt(job)
                        }
                        val size = prompt.encodeToByteArray().size
                        bytes[way] = size
                        if (size > NoteBench.FITS_BYTES) { notes[way] = "sığmadı (${size / 1024} KB, pencere 8192 token)"; continue }
                        withTimeoutOrNull(RickBenchmark.ARM_TIMEOUT_MS) { engine.benchmarkAnswer(prompt, RickBenchmark.ANSWER_TOKENS) }
                            ?: run { notes[way] = "süre doldu (${RickBenchmark.ARM_TIMEOUT_MS / 1000} sn)"; continue }
                    }
                }
                times.getValue(way) += SystemClock.elapsedRealtime() - start
                val s = NoteBench.score(job, answer)
                scores.getValue(way) += "${s.found}/${s.missed}/${s.wrong}"
            }
        }
        out.append("\n${job.name} · doğru cevap ${job.truth.size}\n")
        for (way in RickBenchmark.Way.entries) {
            val line = notes[way] ?: run {
                val t = times.getValue(way)
                val sent = bytes[way]?.let { if (it == 0) "modele 0 bayt" else "modele ${it} bayt" } ?: ""
                "${RickBenchmark.median(t)} ms · $sent · buldu/kaçırdı/yanlış: ${scores.getValue(way).joinToString(", ")}"
            }
            out.append("  ${way.label}: $line\n")
        }
    }
    return out.toString().trimEnd()
}
