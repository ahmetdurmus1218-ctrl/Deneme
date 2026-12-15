package io.github.ahmetdurmus1218.jarvis.voiceclone

import java.io.File
import kotlin.math.sqrt

/**
 * The voice Rick learned, on one device (D109). [modelDir] holds the locked Chatterbox files; [voiceFile]
 * holds only what the model keeps of the voice, sealed with the device's key ([seal] / [open]). The
 * recording it came from is never stored. One job at a time: learning and speaking share the CPU.
 */
class LearnedVoice(
    private val modelDir: File,
    private val voiceFile: File,
    private val seal: (ByteArray) -> ByteArray = { it },
    private val open: (ByteArray) -> ByteArray = { it },
    private val log: (String) -> Unit = {},
) {
    private val engine by lazy { Chatterbox(modelDir, log = log) }
    private val text by lazy { ChatterboxText(File(modelDir, Chatterbox.TOKENIZER).readText()) }

    fun ready(): Boolean = MODEL_FILES.all { File(modelDir, it).isFile }

    fun has(): Boolean = voiceFile.isFile

    /**
     * Learns the voice in [samples] (mono, at [rate] Hz): the ten seconds with the most speech are used.
     * Returns the seconds of speech used; throws [IllegalArgumentException] when there is too little.
     */
    @Synchronized
    fun learn(samples: FloatArray, rate: Int): Double {
        val at24 = Wav.resample(samples, rate, Chatterbox.SAMPLE_RATE)
        val clip = bestSpeech(at24, Chatterbox.SAMPLE_RATE, Chatterbox.MAX_REFERENCE_SECONDS)
        require(clip.size >= Chatterbox.SAMPLE_RATE * MIN_SECONDS) { "too little speech" }
        val voice = engine.learn(normalize(clip))
        voiceFile.parentFile?.mkdirs()
        val tmp = File(voiceFile.path + ".tmp")
        tmp.writeBytes(seal(voice.bytes()))
        if (!tmp.renameTo(voiceFile)) { voiceFile.delete(); check(tmp.renameTo(voiceFile)) { "could not save the voice" } }
        log("learned a voice from ${clip.size / Chatterbox.SAMPLE_RATE} s")
        return clip.size.toDouble() / Chatterbox.SAMPLE_RATE
    }

    /** [words] in the learned voice: mono samples at [Chatterbox.SAMPLE_RATE]. */
    @Synchronized
    fun speak(words: String, progress: (Int, Int) -> Unit = { _, _ -> }, stop: () -> Boolean = { false }): FloatArray {
        val voice = Chatterbox.Voice.read(open(voiceFile.readBytes()))
        return engine.speak(text, words, voice, progress = progress, stop = stop)
    }

    /** Deletes the learned voice (the model files stay: they are not personal). */
    fun forget(): Boolean = !voiceFile.exists() || voiceFile.delete()

    companion object {
        const val GROUP = "voice-clone"
        const val MIN_SECONDS = 4
        val MODEL_FILES = listOf(
            Chatterbox.SPEECH_ENCODER, Chatterbox.SPEECH_ENCODER + "_data",
            Chatterbox.EMBED_TOKENS, Chatterbox.EMBED_TOKENS + "_data",
            Chatterbox.LANGUAGE_MODEL, Chatterbox.LANGUAGE_MODEL + "_data",
            Chatterbox.DECODER, Chatterbox.DECODER + "_data",
            Chatterbox.TOKENIZER,
        )

        /**
         * The [seconds]-long stretch with the most speech (frames of 0.1 s louder than a floor set by the
         * recording's own loud parts), with its quiet frames left out so pauses do not fill the window.
         */
        fun bestSpeech(samples: FloatArray, rate: Int, seconds: Int): FloatArray {
            val frame = rate / 10
            val n = samples.size / frame
            if (n == 0) return FloatArray(0)
            val rms = DoubleArray(n) { i ->
                var s = 0.0
                for (k in i * frame until (i + 1) * frame) s += samples[k] * samples[k]
                sqrt(s / frame)
            }
            val loud = rms.sorted()[(n * 0.9).toInt().coerceAtMost(n - 1)]
            val floor = maxOf(0.008, loud * 0.12)
            val voiced = BooleanArray(n) { rms[it] >= floor }
            // Scan windows of frames; each keeps its voiced frames until [seconds] of them are collected.
            val want = seconds * 10
            var best = 0
            var bestCount = -1
            var start = 0
            while (start < n) {
                var count = 0
                var k = start
                while (k < n && count < want) { if (voiced[k]) count++; k++ }
                if (count > bestCount) { bestCount = count; best = start }
                if (count < want) break
                start += 5
            }
            val out = ArrayList<Float>(want * frame)
            var k = best
            var taken = 0
            while (k < n && taken < want) {
                if (voiced[k]) { for (j in k * frame until (k + 1) * frame) out += samples[j]; taken++ }
                k++
            }
            return out.toFloatArray()
        }

        /** Peak at 0.9 for quiet recordings (phones often record low); loud ones are left alone. */
        fun normalize(samples: FloatArray): FloatArray {
            val peak = samples.maxOfOrNull { kotlin.math.abs(it) } ?: return samples
            if (peak <= 0f || peak >= 0.5f) return samples
            val g = 0.9f / peak
            return FloatArray(samples.size) { samples[it] * g }
        }
    }
}
