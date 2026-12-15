package io.github.ahmetdurmus1218.jarvis.ui

import io.github.ahmetdurmus1218.jarvis.core.tts.YazgiFrontend
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.exp
import kotlin.random.Random

/**
 * The yazgı-tts-1 voice (D79, the user's choice in D74): a 12-layer talker writes 12.5 speech frames a
 * second, each of 16 codes; a small predictor fills levels 2–16 of each frame; the codec's decoder
 * turns frames into 24 kHz audio.
 *
 * Only data reach the device: the weights are byte ranges of the published checkpoints (hash-locked,
 * without their pickled headers); the three graphs and this recipe ship inside the app. The graphs were
 * built by hand from the published source (tools/yazgi), whose Python is never run anywhere.
 */
@Serializable
data class YazgiRecipe(
    val name: String,
    val revision: String,
    @SerialName("sample_rate") val sampleRate: Int,
    @SerialName("frame_samples") val frameSamples: Int,
    val chars: String,
    val silence: List<Int>,
    val sampling: Sampling,
    val voices: List<Voice>,
) {
    @Serializable
    data class Sampling(
        val temperature: Float = 0.8f,
        @SerialName("top_k") val topK: Int = 50,
        @SerialName("pred_temperature") val predTemperature: Float = 0.3f,
    )

    @Serializable
    data class Voice(val id: String, val gender: String, val tokens: List<Float>)

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun parse(text: String): YazgiRecipe = json.decodeFromString(serializer(), text).also { r ->
            require(r.sampleRate == 24_000 && r.frameSamples == 1920) { "Ses tarifi geçersiz" }
            require(r.chars == YazgiFrontend.CHARS) { "Ses tarifinin harfleri uyuşmuyor" }
            require(r.silence.size == LEVELS && r.silence.all { it in 0 until CODES }) { "Ses tarifi geçersiz" }
            require(r.voices.isNotEmpty() && r.voices.all { it.tokens.size == VOICE_TOKENS * DIM }) { "Ses tarifi geçersiz" }
        }

        const val LEVELS = 16
        const val CODES = 2048
        const val EOS = 2048
        const val DIM = 512
        const val VOICE_TOKENS = 4
    }
}

/** The three graphs, implemented per platform with ONNX Runtime. A [Cache] is consumed by the call it is passed to. */
interface YazgiGraphs : AutoCloseable {
    interface Cache : AutoCloseable

    /** Logits of the next frame's first code (+ end of speech, index 2048), the talker state, its cache. */
    class Talk(val logits: FloatArray, val h: FloatArray, val cache: Cache)

    /** The prefix: voice tokens [4 × 512], text ids followed by the separator, then the start of speech. */
    fun prefill(voice: FloatArray, idsWithSep: LongArray): Talk

    /** One frame (16 codes) through the talker. */
    fun frame(codes: LongArray, cache: Cache): Talk

    /**
     * Codes 2–16 of a frame from the talker state and its first code, in one call: code j + 1 is the first
     * whose cumulative probability (softmax at [temperature]) reaches u[j] × total, so uniform [u] gives
     * the model's own distribution and a seed gives the same speech everywhere.
     */
    fun levels(h: FloatArray, first: Int, u: FloatArray, temperature: Float): IntArray

    /** Codes [16 × T] (level-major) → T × 1920 samples. */
    fun decode(codes: LongArray, frames: Int): FloatArray
}

class YazgiSynth(private val graphs: YazgiGraphs, val recipe: YazgiRecipe) : AutoCloseable {
    val sampleRate: Int get() = recipe.sampleRate

    fun voiceIds(): List<String> = recipe.voices.map { it.id }

    /**
     * Speaks [text] with [voiceId], handing audio to [onAudio] as soon as it exists: the first piece
     * after about half a second of speech, then two seconds at a time. [onAudio] returns false to stop.
     * Each piece is decoded with [LEFT] frames before it and [RIGHT] after, so the joins are seamless.
     */
    fun stream(text: String, voiceId: String = DEFAULT_VOICE, seed: Long = 0L, onAudio: (FloatArray) -> Boolean) {
        val voice = (recipe.voices.firstOrNull { it.id == voiceId } ?: recipe.voices.first()).tokens.toFloatArray()
        val random = Random(seed)
        val seq = ArrayList<IntArray>()
        var sent = 0
        var pause = 0
        var go = true

        fun decode(upto: Int, final: Boolean) {
            val lo = maxOf(0, sent - LEFT)
            val hi = if (final) upto else minOf(seq.size, upto + RIGHT)
            val n = hi - lo
            val codes = LongArray(YazgiRecipe.LEVELS * n)
            for (f in 0 until n) for (l in 0 until YazgiRecipe.LEVELS) codes[l * n + f] = seq[lo + f][l].toLong()
            val audio = graphs.decode(codes, n)
            val fs = recipe.frameSamples
            var piece = audio.copyOfRange((sent - lo) * fs, minOf(audio.size, (upto - lo) * fs))
            if (sent == 0) piece = fade(piece, fadeIn = 0.01f, fadeOut = 0f)
            if (final) piece = fade(piece, fadeIn = 0f, fadeOut = 0.03f)
            sent = upto
            if (piece.isNotEmpty() && !onAudio(piece)) go = false
        }

        for (chunk in YazgiFrontend.chunks(text)) {
            if (!go) return
            val ids = YazgiFrontend.ids(chunk.text)
            if (ids.isEmpty()) continue
            var spoke = false
            generate(ids, voice, random, maxFrames = 40 + 2 * ids.size) { frame ->
                if (!spoke && pause > 0) repeat(pause) { seq += recipe.silence.toIntArray() }
                spoke = true
                seq += frame
                while (go && seq.size - sent >= (if (sent == 0) FIRST else WINDOW) + RIGHT) decode(sent + (if (sent == 0) FIRST else WINDOW), final = false)
                go
            }
            if (spoke) pause = maxOf(1, kotlin.math.round(chunk.pause * FRAME_RATE).toInt())
        }
        if (go && sent < seq.size) decode(seq.size, final = true)
    }

    /** All of [text] at once (tests, saving to a file). */
    fun render(text: String, voiceId: String = DEFAULT_VOICE, seed: Long = 0L): FloatArray {
        val parts = ArrayList<FloatArray>()
        stream(text, voiceId, seed) { parts += it; true }
        val out = FloatArray(parts.sumOf { it.size })
        var p = 0
        for (a in parts) { a.copyInto(out, p); p += a.size }
        return out
    }

    /** One chunk's frames, each handed to [onFrame] as it is made; [onFrame] returns false to stop. */
    private fun generate(ids: LongArray, voice: FloatArray, random: Random, maxFrames: Int, onFrame: (IntArray) -> Boolean) {
        val s = recipe.sampling
        var talk = graphs.prefill(voice, ids + YazgiFrontend.SEP)
        try {
            for (step in 0 until maxFrames) {
                val first = sample(talk.logits, s.temperature, s.topK, random)
                if (first == YazgiRecipe.EOS) return
                val frame = levels(talk.h, first, random)
                if (!onFrame(frame)) return
                if (step + 1 == maxFrames) return
                val next = graphs.frame(LongArray(YazgiRecipe.LEVELS) { frame[it].toLong() }, talk.cache)
                talk = next
            }
        } finally {
            runCatching { talk.cache.close() }
        }
    }

    private fun levels(h: FloatArray, first: Int, random: Random): IntArray {
        val u = FloatArray(YazgiRecipe.LEVELS - 1) { random.nextFloat() }
        val codes = graphs.levels(h, first, u, recipe.sampling.predTemperature)
        require(codes.size == YazgiRecipe.LEVELS && codes.all { it in 0 until YazgiRecipe.CODES }) { "Ses modeli geçersiz kod üretti" }
        return codes
    }

    override fun close() = graphs.close()

    companion object {
        const val DEFAULT_VOICE = "male-01"
        const val FRAME_RATE = 12.5f
        /** Decoder context around each streamed piece, in frames (80 ms each). */
        const val LEFT = 16
        const val RIGHT = 4
        /** The first piece after this many frames, then every [WINDOW]. */
        const val FIRST = 6
        const val WINDOW = 25

        /** Softmax sampling at [temperature] among the [topK] largest logits (0: all); temperature 0 = argmax. */
        fun sample(logits: FloatArray, temperature: Float, topK: Int, random: Random): Int {
            if (temperature <= 0f) return logits.indices.maxBy { logits[it] }
            val cut = if (topK in 1 until logits.size) logits.copyOf().also { it.sort() }[logits.size - topK] else Float.NEGATIVE_INFINITY
            var max = Float.NEGATIVE_INFINITY
            for (v in logits) if (v >= cut && v > max) max = v
            val p = DoubleArray(logits.size)
            var sum = 0.0
            for (i in logits.indices) if (logits[i] >= cut) {
                p[i] = exp(((logits[i] - max) / temperature).toDouble())
                sum += p[i]
            }
            var r = random.nextDouble() * sum
            for (i in p.indices) {
                r -= p[i]
                if (r <= 0 && p[i] > 0) return i
            }
            return p.indices.last { p[it] > 0 }
        }

        fun fade(a: FloatArray, fadeIn: Float, fadeOut: Float, rate: Int = 24_000): FloatArray {
            val out = a.copyOf()
            val ni = minOf((fadeIn * rate).toInt(), out.size / 2)
            val no = minOf((fadeOut * rate).toInt(), out.size / 2)
            for (i in 0 until ni) out[i] *= i.toFloat() / (ni - 1).coerceAtLeast(1)
            for (i in 0 until no) out[out.size - no + i] *= 1f - i.toFloat() / (no - 1).coerceAtLeast(1)
            return out
        }

        /**
         * The voice for dub [speaker] (D118): 0 or 1 is the [chosen] one; then the others, the other sex first,
         * so two people in a video sound different.
         */
        fun voiceFor(speaker: Int, chosen: String, ids: List<String>): String {
            val others = ids.filter { it != chosen }
            if (speaker <= 1 || others.isEmpty()) return chosen
            val female = chosen.startsWith("female")
            val opposite = others.filter { it.startsWith("female") != female }
            val same = others.filter { it.startsWith("female") == female }
            val order = (0 until maxOf(opposite.size, same.size)).flatMap { listOfNotNull(opposite.getOrNull(it), same.getOrNull(it)) }
            return order[(speaker - 2) % order.size]
        }

        /** The voices offered in Settings: id → label. Rick is a man, so the male voices come first. */
        fun label(id: String): String {
            val n = id.substringAfter('-').trimStart('0')
            return if (id.startsWith("female")) "Kadın $n" else "Erkek $n"
        }
    }
}
