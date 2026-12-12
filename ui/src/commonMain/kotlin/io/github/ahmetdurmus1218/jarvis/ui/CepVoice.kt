package io.github.ahmetdurmus1218.jarvis.ui

import io.github.ahmetdurmus1218.jarvis.core.assistant.Emotion
import io.github.ahmetdurmus1218.jarvis.core.tts.CepFrontend
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * The Ahenk Cep voice (D73): four small ONNX graphs from the model's own export, run step by step.
 *
 *  text    letters + style → letter states (224 wide) and letter durations
 *  cond    letter states + the frame timeline → one condition per frame
 *  step    one flow-matching step over the 64-wide latents of all frames (run [CepManifest.Defaults.steps] times)
 *  decoder latents (64 × frames, windows of 100 with 8 frames of context) → 48 kHz audio
 *
 * Only data files reach the device (ONNX graphs and a JSON manifest, all hash-locked); the model
 * author's Python code is not used anywhere. This loop is ours, written from the published graphs.
 */
@Serializable
data class CepManifest(
    val name: String = "",
    val version: Int = 0,
    @kotlinx.serialization.SerialName("sample_rate") val sampleRate: Int,
    val hop: Int,
    @kotlinx.serialization.SerialName("latent_dim") val latentDim: Int,
    val d: Int,
    val vocab: List<String>,
    val styles: List<String>,
    val defaults: Defaults = Defaults(),
    val limits: Limits = Limits(),
) {
    @Serializable
    data class Defaults(val steps: Int = 16, val cfg: Float = 2f)

    @Serializable
    data class Limits(
        @kotlinx.serialization.SerialName("max_word_frames") val maxWordFrames: Int = 250,
        @kotlinx.serialization.SerialName("max_frames") val maxFrames: Int = 3000,
        val window: Int = 100,
        val context: Int = 8,
    )

    val letters: Set<Char> get() = vocab.filter { it.length == 1 }.map { it[0] }.toSet()

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        fun parse(text: String): CepManifest = json.decodeFromString(serializer(), text).also {
            require(it.latentDim in 1..1024 && it.d in 1..4096 && it.hop in 1..100_000) { "Ses tarifi geçersiz" }
            require(it.vocab.size in 3..1000 && it.styles.isNotEmpty()) { "Ses tarifi geçersiz" }
        }
    }
}

/** The four graphs, implemented per platform with ONNX Runtime. Arrays are row-major, batch 1. */
interface CepGraphs : AutoCloseable {
    /** ids [L], style → h [L × d], durations [L]. */
    fun text(ids: LongArray, style: Long): Pair<FloatArray, FloatArray>
    /** → cond [T × d]. */
    fun cond(h: FloatArray, durations: FloatArray, word: LongArray, wordStart: LongArray, frameWord: LongArray, framePos: FloatArray): FloatArray
    /** x [T × latent] → x after one step. */
    fun step(x: FloatArray, cond: FloatArray, frames: Int, t: Float, dt: Float, cfg: Float): FloatArray
    /** z [latent × F] (channels first) → audio samples. */
    fun decode(z: FloatArray, frames: Int): FloatArray
}

class CepSynth(private val graphs: CepGraphs, val manifest: CepManifest) : AutoCloseable {
    val sampleRate: Int get() = manifest.sampleRate

    /** The pieces [text] is read in (each one model call); pass them to [render] one by one. */
    fun pieces(text: String, speed: Float = 1f): List<CepFrontend.Piece> = CepFrontend.pieces(text, manifest.letters, speed)

    /** One piece → audio, followed by its pause. [style] is one of [CepManifest.styles]. */
    fun render(piece: CepFrontend.Piece, style: String = "neutral", speed: Float = 1f, seed: Long = 0L): FloatArray {
        val m = manifest
        val styleId = m.styles.indexOf(style).takeIf { it >= 0 } ?: 0
        val ids = CepFrontend.ids(piece.text, m.vocab)
        val (h, dur) = graphs.text(ids.ids, styleId.toLong())
        val tl = CepFrontend.timeline(dur, ids.word, speed.coerceIn(0.5f, 2f), m.limits.maxWordFrames, m.limits.maxFrames)
        val frames = tl.frames
        if (frames == 0) return FloatArray(0)
        val cond = graphs.cond(h, dur, ids.word, ids.wordStart, tl.frameWord, tl.framePos)
        var x = gaussian(frames * m.latentDim, seed)
        val steps = m.defaults.steps.coerceIn(1, 64)
        for (k in 0 until steps) x = graphs.step(x, cond, frames, k.toFloat() / steps, 1f / steps, m.defaults.cfg)
        val audio = decode(x, frames)
        val pause = (piece.pause * m.sampleRate).toInt()
        return if (pause == 0) audio else audio.copyOf(audio.size + pause)
    }

    /** Latents [T × latent] → audio, window by window, each with [CepManifest.Limits.context] frames of context. */
    private fun decode(x: FloatArray, frames: Int): FloatArray {
        val m = manifest
        val ld = m.latentDim
        val out = FloatArray(frames * m.hop)
        var filled = 0
        for ((s, e) in CepFrontend.windows(frames, m.limits.window)) {
            val a = maxOf(0, s - m.limits.context)
            val b = minOf(frames, e + m.limits.context)
            val n = b - a
            val z = FloatArray(ld * n)
            for (f in 0 until n) for (c in 0 until ld) z[c * n + f] = x[(a + f) * ld + c]
            val audio = graphs.decode(z, n)
            val from = (s - a) * m.hop
            val len = minOf((e - s) * m.hop, audio.size - from).coerceAtLeast(0)
            audio.copyInto(out, filled, from, from + len)
            filled += len
        }
        return if (filled == out.size) out else out.copyOf(filled)
    }

    override fun close() = graphs.close()

    companion object {
        /** Rick's feeling for a turn → the voice's speaking style. */
        fun styleOf(emotion: Emotion): String = when (emotion) {
            Emotion.JOY -> "cheerful"
            Emotion.HAPPY -> "cheerful"
            Emotion.SAD -> "empathetic"
            Emotion.SURPRISED -> "surprised"
            // The user is angry: Rick answers calmly, never in kind.
            Emotion.ANGRY -> "calm"
            Emotion.NONE -> "neutral"
        }

        /** Standard normal noise (Box–Muller), the same for the same seed on every device. */
        fun gaussian(n: Int, seed: Long): FloatArray {
            val r = Random(seed)
            val out = FloatArray(n)
            var i = 0
            while (i < n) {
                val u1 = 1.0 - r.nextDouble()
                val u2 = r.nextDouble()
                val rad = sqrt(-2.0 * ln(u1))
                out[i++] = (rad * cos(2 * PI * u2)).toFloat()
                if (i < n) out[i++] = (rad * sin(2 * PI * u2)).toFloat()
            }
            return out
        }
    }
}
