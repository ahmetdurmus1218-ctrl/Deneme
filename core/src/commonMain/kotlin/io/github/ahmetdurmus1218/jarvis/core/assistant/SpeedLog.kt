package io.github.ahmetdurmus1218.jarvis.core.assistant

import kotlin.time.TimeSource

class RequestTiming(val listening: Long? = null, val transcript: Long? = null) {
    private val start = TimeSource.Monotonic.markNow()
    fun ms() = start.elapsedNow().inWholeMilliseconds
    var route: Long? = null
    var warm: Long? = null
    var pc: Long? = null
    val playback = Playback()
    var stats: io.github.ahmetdurmus1218.jarvis.core.llm.InferenceStats? = null
    fun heard() { if (playback.ms == null) playback.ms = ms() }
    fun sample(kind: String, model: String = "Model yok", first: Long? = null, token: Long = 0,
               chars: Int = 0, calls: Int = 0, action: Long? = null,
               firstFiltered: Long? = null, outcome: SpeedOutcome? = null,
               backend: String? = null, fallback: String? = null) =
        SpeedSample(model, first, token, ms(), chars, calls, kind, listening, route, action, transcript, warm, pc, playback, firstFiltered, outcome, backend, fallback, stats)
}

/** Shared with the speech queue because playback can start after generation ends. */
class Playback {
    @Volatile var ms: Long? = null
}

enum class SpeedOutcome(val label: String) {
    COMPLETE("tamamlandı"),
    INTERRUPTED("kesildi"),
    FAILED("hata"),
    /** The model gave no answer within its time limit (D137). */
    TIMED_OUT("süre doldu"),
}

data class SpeedSample(
    val engine: String,
    /** From the question to the first verified sentence (what the user feels as the wait). */
    val firstSceneMs: Long?,
    /** From the question to the model's first token. */
    val firstTokenMs: Long,
    val totalMs: Long,
    /** Characters the model wrote in all rounds. */
    val chars: Int,
    /** Model calls for this answer (tool rounds and a JSON repair add one each). */
    val calls: Int,
    val kind: String = "Sohbet",
    val listenMs: Long? = null,
    val routeMs: Long? = null,
    val actionMs: Long? = null,
    val transcriptMs: Long? = null,
    val warmMs: Long? = null,
    val pcMs: Long? = null,
    val playback: Playback = Playback(),
    val firstFilteredMs: Long? = null,
    val outcome: SpeedOutcome? = null,
    /** "GPU" / "CPU" for a model answer; null: no model or not known. */
    val backend: String? = null,
    /** Why the model fell back to the CPU (the GPU's error); null: it did not. */
    val fallback: String? = null,
    val stats: io.github.ahmetdurmus1218.jarvis.core.llm.InferenceStats? = null,
) {
    /**
     * Writing speed, from the first piece to the end: characters per second (the stream gives text, not
     * token counts; a Turkish token is about 3–4 characters). Null when too little was written to say.
     */
    val charsPerSec: Double? get() {
        val writing = totalMs - firstTokenMs
        return if (calls > 0 && chars >= 20 && writing >= 200) chars * 1000.0 / writing else null
    }

    fun line(): String = buildString {
        append(kind).append(" · ").append(engine)
        backend?.let { append(" · ").append(it) }
        fallback?.let { append(" (GPU açılamadı: ").append(it.take(80)).append(")") }
        fun phase(label: String, value: Long?) {
            append(" · ").append(label).append(" ").append(value?.let { "$it ms" } ?: "ölçülmedi")
        }
        phase("dinleme", listenMs)
        phase("transkript", transcriptMs)
        phase("yönlendirme", routeMs)
        phase("ısınma (yaklaşık)", warmMs)
        phase("PC bekleme", pcMs)
        phase("model ilk parça", firstTokenMs.takeIf { calls > 0 && (outcome == null || chars > 0) })
        if (outcome != null || firstFilteredMs != null) phase("düşünce dışı ilk çıktı", firstFilteredMs)
        phase("ilk doğrulanmış yanıt", firstSceneMs)
        phase("ses başlangıcı", playback.ms)
        actionMs?.let { phase("işlem ve onay", it) }
        phase("toplam", totalMs)
        stats?.loadMs?.let { phase("yükleme", it) }
        stats?.reused?.let { append(if (it) " · sohbet önbelleği kullanıldı" else " · bağlam yeniden işlendi") }
        stats?.inputTokens?.let { append(" · okunan $it token") }
        stats?.tokensPerSec?.let { append(" · $it token/sn") } ?: charsPerSec?.let { append(" · yazma hızı ").append(((it * 10).toLong() / 10.0).toString()).append(" karakter/sn") }
        outcome?.let { append(" · durum ").append(it.label) }
    }
}

class SpeedLog(private val max: Int = 10) {
    private val samples = ArrayDeque<SpeedSample>()

    fun record(s: SpeedSample) {
        samples.addLast(s)
        while (samples.size > max) samples.removeFirst()
    }

    /** Deliberately includes only technical measurements, never prompts or message recipients. */
    fun report(): String = "Rick · Hız raporu (son ${samples.size} ölçüm)\n" +
        recent().joinToString("\n") { it.line() }

    /** The last answers of each model side by side: the middle value of each wait. Technical figures only. */
    fun summary(): String = recent().filter { it.calls > 0 && it.outcome == SpeedOutcome.COMPLETE }
        .groupBy { it.engine }.entries.joinToString("\n") { (model, answers) ->
            fun middle(values: List<Long>) = values.sorted().let { v -> if (v.isEmpty()) "ölçülmedi" else "${v[(v.size - 1) / 2]} ms" }
            "$model · ${answers.size} cevap · ilk kelime ${middle(answers.map { it.firstTokenMs })}" +
                " · ilk ses ${middle(answers.mapNotNull { it.playback.ms })} · toplam ${middle(answers.map { it.totalMs })}"
        }

    /** Newest first. */
    fun recent(): List<SpeedSample> = samples.reversed()
}
