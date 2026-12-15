package io.github.ahmetdurmus1218.jarvis.voiceclone

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.FloatBuffer
import java.nio.LongBuffer

/**
 * Chatterbox multilingual (Resemble AI, MIT) as ONNX (onnx-community export), run with ONNX Runtime (D109).
 *
 * Learning a voice runs the speech encoder once on a short recording and keeps only what the model needs
 * from it ([Voice], a few hundred kilobytes); the recording itself is not kept. Speaking runs the text
 * embedder and the 0.5B language model (4-bit) token by token with its key/value cache, then the
 * conditional decoder turns the speech tokens into 24 kHz sound. The sessions are opened one group at a
 * time and closed after, so a phone never holds all four models at once.
 *
 * Generation is greedy with a repetition penalty of 1.2, as in the exporters' reference script.
 */
class Chatterbox(
    private val dir: File,
    private val threads: Int = Runtime.getRuntime().availableProcessors().coerceIn(1, 8),
    private val log: (String) -> Unit = {},
) {

    /** What the model keeps of a voice: the encoder's four outputs. */
    class Voice(
        val features: FloatArray, val featureLength: Int,
        val tokens: LongArray,
        val speaker: FloatArray,
        val melFrames: FloatArray, val melLength: Int,
    ) {
        fun bytes(): ByteArray {
            val out = ByteArrayOutputStream()
            DataOutputStream(out).use { d ->
                d.writeInt(MAGIC)
                d.writeInt(featureLength); d.writeInt(features.size); features.forEach(d::writeFloat)
                d.writeInt(tokens.size); tokens.forEach(d::writeLong)
                d.writeInt(speaker.size); speaker.forEach(d::writeFloat)
                d.writeInt(melLength); d.writeInt(melFrames.size); melFrames.forEach(d::writeFloat)
            }
            return out.toByteArray()
        }

        companion object {
            private const val MAGIC = 0x52434B31 // "RCK1"

            fun read(bytes: ByteArray): Voice = DataInputStream(bytes.inputStream()).use { d ->
                require(d.readInt() == MAGIC) { "Not a Rick voice file" }
                fun floats(max: Int): FloatArray { val n = d.readInt(); require(n in 0..max); return FloatArray(n) { d.readFloat() } }
                val fl = d.readInt(); val f = floats(4_000_000)
                val tn = d.readInt(); require(tn in 0..10_000); val t = LongArray(tn) { d.readLong() }
                val s = floats(4_096)
                val ml = d.readInt(); val m = floats(4_000_000)
                require(fl > 0 && f.size == fl * HIDDEN && ml > 0 && m.size == ml * MELS) { "Broken voice file" }
                Voice(f, fl, t, s, m, ml)
            }
        }
    }

    private val env = OrtEnvironment.getEnvironment()

    private fun open(name: String): OrtSession {
        val file = File(dir, name)
        require(file.isFile) { "Missing model file: $name" }
        val options = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(threads)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }
        val started = System.nanoTime()
        return env.createSession(file.absolutePath, options).also { log("opened $name in ${(System.nanoTime() - started) / 1_000_000} ms") }
    }

    /** Learns a voice from [samples] (mono, 24 kHz, a few seconds of one person speaking). */
    fun learn(samples: FloatArray): Voice {
        require(samples.size >= SAMPLE_RATE * 2) { "The recording is shorter than two seconds" }
        val clip = if (samples.size > SAMPLE_RATE * MAX_REFERENCE_SECONDS) samples.copyOf(SAMPLE_RATE * MAX_REFERENCE_SECONDS) else samples
        open(SPEECH_ENCODER).use { encoder ->
            OnnxTensor.createTensor(env, FloatBuffer.wrap(clip), longArrayOf(1, clip.size.toLong())).use { audio ->
                encoder.run(mapOf("audio_values" to audio)).use { r ->
                    val features = r.get("audio_features").get() as OnnxTensor
                    val tokens = r.get("audio_tokens").get() as OnnxTensor
                    val speaker = r.get("speaker_embeddings").get() as OnnxTensor
                    val mel = r.get("speaker_features").get() as OnnxTensor
                    val fl = features.info.shape[1].toInt()
                    val ml = mel.info.shape[1].toInt()
                    return Voice(
                        floats(features), fl,
                        longs(tokens),
                        floats(speaker),
                        floats(mel), ml,
                    )
                }
            }
        }
    }

    /**
     * Says [text] in [voice]: the sound (mono, 24 kHz). Long text is cut into sentences; [progress] gets
     * (done, total). [exaggeration] 0.5 is the model's plain delivery; higher is more lively.
     */
    fun speak(
        tokenizer: ChatterboxText, text: String, voice: Voice, language: String = "tr",
        exaggeration: Float = 0.5f, progress: (Int, Int) -> Unit = { _, _ -> },
        stop: () -> Boolean = { false },
    ): FloatArray {
        val sentences = sentences(text)
        require(sentences.isNotEmpty()) { "Nothing to say" }
        val total = sentences.size * 2
        // 1) Speech tokens for every sentence, with the language model open once.
        val tokenLists = open(EMBED_TOKENS).use { embed ->
            open(LANGUAGE_MODEL).use { lm ->
                sentences.mapIndexed { i, s ->
                    if (stop()) throw InterruptedException("stopped")
                    progress(i, total)
                    val started = System.nanoTime()
                    generate(embed, lm, tokenizer.ids(s, language), voice, exaggeration, maxTokens(s), stop).also {
                        log("sentence ${i + 1}/${sentences.size}: ${s.length} chars, ${it.size - voice.tokens.size} tokens (max ${maxTokens(s)}) in ${(System.nanoTime() - started) / 1_000_000} ms")
                    }
                }
            }
        }
        // 2) Sound for each, with the decoder open once; a short pause between sentences.
        val pause = FloatArray(SAMPLE_RATE * 18 / 100)
        val pieces = ArrayList<FloatArray>()
        open(DECODER).use { decoder ->
            tokenLists.forEachIndexed { i, t ->
                if (stop()) throw InterruptedException("stopped")
                progress(sentences.size + i, total)
                if (t.isNotEmpty()) {
                    if (pieces.isNotEmpty()) pieces += pause
                    pieces += decode(decoder, t, voice)
                }
            }
        }
        progress(total, total)
        val out = FloatArray(pieces.sumOf { it.size })
        var at = 0
        pieces.forEach { it.copyInto(out, at); at += it.size }
        return out
    }

    private fun generate(
        embed: OrtSession, lm: OrtSession, ids: LongArray, voice: Voice, exaggeration: Float, maxTokens: Int, stop: () -> Boolean,
    ): LongArray {
        val positions = LongArray(ids.size) { i -> if (ids[i] >= ChatterboxText.START_SPEECH) 0 else (i - 1).toLong() }
        // Text embeddings with the voice's conditioning in front.
        val textEmb = embedRun(embed, ids, positions, exaggeration)
        val promptLength = voice.featureLength + ids.size
        val first = FloatArray(promptLength * HIDDEN)
        voice.features.copyInto(first, 0)
        textEmb.copyInto(first, voice.featureLength * HIDDEN)

        val generated = ArrayList<Long>()
        val seen = HashSet<Int>().apply { add(ChatterboxText.START_SPEECH) }
        var past: OrtSession.Result? = null
        var inputEmb = first
        var inputLength = promptLength
        var total = promptLength
        try {
            for (step in 0 until maxTokens) {
                if (stop()) throw InterruptedException("stopped")
                val inputs = HashMap<String, OnnxTensor>()
                val own = ArrayList<OnnxTensor>()
                try {
                    OnnxTensor.createTensor(env, FloatBuffer.wrap(inputEmb), longArrayOf(1, inputLength.toLong(), HIDDEN.toLong())).also { own += it; inputs["inputs_embeds"] = it }
                    OnnxTensor.createTensor(env, LongBuffer.wrap(LongArray(total) { 1 }), longArrayOf(1, total.toLong())).also { own += it; inputs["attention_mask"] = it }
                    for (layer in 0 until LAYERS) for (kv in KV) {
                        val name = "past_key_values.$layer.$kv"
                        inputs[name] = past?.get("present.$layer.$kv")?.get() as? OnnxTensor
                            ?: OnnxTensor.createTensor(env, FloatBuffer.allocate(0), longArrayOf(1, KV_HEADS.toLong(), 0, HEAD_DIM.toLong())).also { own += it }
                    }
                    val result = lm.run(inputs)
                    val logits = result.get("logits").get() as OnnxTensor
                    val buffer = logits.floatBuffer
                    val vocab = logits.info.shape[2].toInt()
                    val offset = (inputLength - 1) * vocab
                    val next = pick(buffer, offset, vocab, seen)
                    past?.close()
                    past = result
                    if (next == ChatterboxText.STOP_SPEECH) break
                    generated += next.toLong()
                    seen += next
                    inputEmb = embedRun(embed, longArrayOf(next.toLong()), longArrayOf((step + 1).toLong()), exaggeration)
                    inputLength = 1
                    total += 1
                } finally {
                    own.forEach { it.close() }
                }
            }
        } finally {
            past?.close()
        }
        // Only real speech tokens go to the decoder, after the voice's own.
        return voice.tokens + generated.filter { it in 0 until ChatterboxText.START_SPEECH }.toLongArray()
    }

    private fun pick(logits: FloatBuffer, offset: Int, vocab: Int, seen: Set<Int>): Int {
        var best = -1
        var bestScore = Float.NEGATIVE_INFINITY
        for (i in 0 until vocab) {
            var s = logits.get(offset + i)
            if (i in seen) s = if (s < 0) s * PENALTY else s / PENALTY
            if (s > bestScore) { bestScore = s; best = i }
        }
        return best
    }

    private fun embedRun(embed: OrtSession, ids: LongArray, positions: LongArray, exaggeration: Float): FloatArray {
        OnnxTensor.createTensor(env, LongBuffer.wrap(ids), longArrayOf(1, ids.size.toLong())).use { a ->
            OnnxTensor.createTensor(env, LongBuffer.wrap(positions), longArrayOf(1, positions.size.toLong())).use { b ->
                OnnxTensor.createTensor(env, FloatBuffer.wrap(floatArrayOf(exaggeration)), longArrayOf(1)).use { c ->
                    embed.run(mapOf("input_ids" to a, "position_ids" to b, "exaggeration" to c)).use { r ->
                        return floats(r.get(0) as OnnxTensor)
                    }
                }
            }
        }
    }

    private fun decode(decoder: OrtSession, tokens: LongArray, voice: Voice): FloatArray {
        OnnxTensor.createTensor(env, LongBuffer.wrap(tokens), longArrayOf(1, tokens.size.toLong())).use { t ->
            OnnxTensor.createTensor(env, FloatBuffer.wrap(voice.speaker), longArrayOf(1, voice.speaker.size.toLong())).use { s ->
                OnnxTensor.createTensor(env, FloatBuffer.wrap(voice.melFrames), longArrayOf(1, voice.melLength.toLong(), MELS.toLong())).use { m ->
                    decoder.run(mapOf("speech_tokens" to t, "speaker_embeddings" to s, "speaker_features" to m)).use { r ->
                        return floats(r.get(0) as OnnxTensor)
                    }
                }
            }
        }
    }

    companion object {
        const val SAMPLE_RATE = 24_000
        const val MAX_REFERENCE_SECONDS = 10
        const val SPEECH_ENCODER = "speech_encoder.onnx"
        const val EMBED_TOKENS = "embed_tokens.onnx"
        const val LANGUAGE_MODEL = "language_model_q4.onnx"
        const val DECODER = "conditional_decoder.onnx"
        const val TOKENIZER = "chatterbox-tokenizer.json"
        val FILES = listOf(SPEECH_ENCODER, EMBED_TOKENS, LANGUAGE_MODEL, DECODER, TOKENIZER)

        private const val HIDDEN = 1024
        private const val MELS = 80
        private const val LAYERS = 30
        private const val KV_HEADS = 16
        private const val HEAD_DIM = 64
        private const val PENALTY = 1.2f
        private val KV = arrayOf("key", "value")

        /** About 25 speech tokens a second; a sentence gets room for slow speech, never more than 40 s. */
        fun maxTokens(sentence: String): Int = (60 + sentence.length * 4).coerceAtMost(1_000)

        /** Sentences of at most ~220 characters, split at sentence ends, then at commas, then at spaces. */
        fun sentences(text: String): List<String> {
            val out = ArrayList<String>()
            val clean = text.replace(Regex("\\s+"), " ").trim()
            Regex("[^.!?…]+[.!?…]*").findAll(clean).map { it.value.trim() }.filter { it.any(Char::isLetterOrDigit) }.forEach { s ->
                var rest = s
                while (rest.length > LIMIT) {
                    val cut = rest.lastIndexOf(", ", LIMIT).takeIf { it > LIMIT / 3 }?.plus(1)
                        ?: rest.lastIndexOf(' ', LIMIT).takeIf { it > LIMIT / 3 }
                        ?: LIMIT
                    out += rest.substring(0, cut).trim()
                    rest = rest.substring(cut).trim()
                }
                if (rest.any(Char::isLetterOrDigit)) out += rest
            }
            return out
        }

        private const val LIMIT = 220

        private fun floats(t: OnnxTensor): FloatArray {
            val b = t.floatBuffer
            return FloatArray(b.remaining()).also { b.get(it) }
        }

        private fun longs(t: OnnxTensor): LongArray {
            val b = t.longBuffer
            return LongArray(b.remaining()).also { b.get(it) }
        }
    }
}
