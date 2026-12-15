package io.github.ahmetdurmus1218.jarvis.core.models

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class LockedItem(
    val id: String,
    /** llm | stt | tts | zim | embedding | binary | vision (hand/face tracking) | mmproj (vision add-on of a GGUF model) | picture (the Studio picture model, D69) | llm-part (a further file of a split GGUF, D72) */
    val kind: String,
    /** android | desktop */
    val platforms: List<String>,
    val title: String,
    /** Items that must be installed together (e.g. Whisper encoder + decoder + tokens). */
    val group: String,
    val url: String,
    val host: String,
    val fileName: String,
    val size: Long,
    val sha256: String,
    val revision: String,
    val origin: String,
    val license: String? = null,
    val minRamGb: Int? = null,
    val minVramGb: Int? = null,
    /**
     * The item is the bytes `offset until offset + size` of the file at [url] (D79): only that part is
     * downloaded, and [size] / [sha256] are those of the part. yazgı-tts-1 is published only as PyTorch
     * checkpoints; their tensors are stored uncompressed, so the weights can be taken without the
     * pickled header that would otherwise come with them.
     */
    val offset: Long = 0,
    /** SHA-256 of the whole file at [url] when only a part of it is the item (for the record). */
    val sourceSha256: String? = null,
    /** A few plain Turkish sentences for the Models screen: what the model is, what it is good at, what it needs. */
    val about: String? = null,
)

@Serializable
data class ModelLock(
    val schemaVersion: Int,
    val generatedAt: String? = null,
    val generator: String? = null,
    val items: List<LockedItem> = emptyList(),
)

enum class Platform(val key: String) { ANDROID("android"), DESKTOP("desktop") }

/** The model registry: models.lock.json compiled into the app. */
class ModelRegistry(val lock: ModelLock) {

    fun forPlatform(p: Platform): List<LockedItem> = lock.items.filter { p.key in it.platforms }

    fun byId(id: String): LockedItem? = lock.items.firstOrNull { it.id == id }

    fun bySha256(sha: String): LockedItem? = lock.items.firstOrNull { it.sha256.equals(sha, ignoreCase = true) }

    fun group(group: String): List<LockedItem> = lock.items.filter { it.group == group }

    /**
     * Recommended first-run bundle (LLM + STT + TTS + Wikipedia).
     * Android: Gemma 4 E4B when the device has >= 12 GB RAM, otherwise E2B.
     */
    /**
     * [group] plus the program that runs it on [p]: on the PC a Wikipedia ZIM needs kiwix-tools and a
     * GGUF model needs llama.cpp. One download button then installs everything that is needed.
     */
    fun withRuntime(group: List<LockedItem>, p: Platform): List<LockedItem> {
        if (p != Platform.DESKTOP) return group
        val items = forPlatform(p)
        val runtimeGroups = buildSet {
            if (group.any { it.kind == "zim" }) add("bin-kiwix")
            if (group.any { (it.kind == "llm" || it.kind == "llm-part") && it.fileName.endsWith(".gguf") }) add("bin-llama")
        }
        return (group + items.filter { it.group in runtimeGroups }).distinctBy { it.id }
    }

    fun recommendedBundle(p: Platform, ramGb: Double): List<LockedItem> {
        val items = forPlatform(p)
        val llmGroup = when (p) {
            Platform.ANDROID -> if (ramGb >= 11.5) "llm-android-e4b" else "llm-android-e2b"
            Platform.DESKTOP -> "llm-desktop-qwen"
        }
        val groups = buildList {
            add(llmGroup)
            // Hearing Turkish: balbal (D123) when this build locks it, faster and more accurate; Whisper
            // (for other languages too) stays on the Models screen.
            add(if (items.any { it.group == "stt-balbal" }) "stt-balbal" else "stt-whisper-small")
            // Knows when a sentence is finished (D121); 9 MB.
            add("voice-turn")
            // Rick's voice: yazgı-tts-1 (D79) when this build locks it, else Piper.
            add(if (items.any { it.group == "tts-yazgi" }) "tts-yazgi" else "tts-piper-tr")
            add("wiki-tr")
            if (p == Platform.DESKTOP) { add("bin-llama"); add("bin-kiwix") }
        }
        return groups.flatMap { g -> items.filter { it.group == g } }
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun parse(text: String): ModelRegistry = ModelRegistry(json.decodeFromString(ModelLock.serializer(), text))

        /** The lock file this build was compiled with. */
        val bundled: ModelRegistry by lazy { parse(LOCKED_MODELS_JSON) }
    }
}

fun formatBytes(bytes: Long): String {
    val gb = bytes / 1_000_000_000.0
    if (gb >= 1) return "${(kotlin.math.round(gb * 10) / 10).toString().replace('.', ',')} GB"
    val mb = bytes / 1_000_000.0
    if (mb >= 1) return "${kotlin.math.round(mb).toLong()} MB"
    return "${(bytes / 1000).coerceAtLeast(1)} KB"
}
