package io.github.ahmetdurmus1218.jarvis.desktop.voice

import io.github.ahmetdurmus1218.jarvis.core.text.Turkish
import io.github.ahmetdurmus1218.jarvis.core.stt.NoiseCheck
import io.github.ahmetdurmus1218.jarvis.core.stt.SpeakerGroups
import io.github.ahmetdurmus1218.jarvis.core.stt.SpeechTurns
import io.github.ahmetdurmus1218.jarvis.core.stt.VoicePrint
import io.github.ahmetdurmus1218.jarvis.desktop.stt.JvmVoiceTools
import io.github.ahmetdurmus1218.jarvis.desktop.stt.JvmWhisperTranscriber
import io.github.ahmetdurmus1218.jarvis.desktop.stt.WhisperFiles
import org.junit.Assume.assumeTrue
import java.io.File
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import kotlin.math.sqrt
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * D118 on real models and real voices (run by hand): JARVIS_EAR_DIR holds gtcrn_simple.onnx, the CAM++
 * speaker model and WAV files; JARVIS_WHISPER_DIR holds Whisper small. Same-voice pairs are halves of one
 * recording or two clips of one synthetic voice; the rest are different people.
 */
class VoiceEarProbe {
    private val dir = System.getenv("JARVIS_EAR_DIR")?.let(::File)

    private fun wav(f: File): FloatArray {
        AudioSystem.getAudioInputStream(f).use { input ->
            val target = AudioFormat(16_000f, 16, 1, true, false)
            val pcm = if (input.format.sampleRate == 16_000f && input.format.channels == 1) AudioSystem.getAudioInputStream(target, input)
            else {
                val mono = AudioSystem.getAudioInputStream(AudioFormat(input.format.sampleRate, 16, 1, true, false), input)
                val bytes = mono.readAllBytes()
                val x = FloatArray(bytes.size / 2) { i -> ((bytes[2 * i + 1].toInt() shl 8) or (bytes[2 * i].toInt() and 0xff)).toShort() / 32768f }
                return JvmVoiceTools.resample(x, input.format.sampleRate.toInt(), 16_000)
            }
            val bytes = pcm.readAllBytes()
            return FloatArray(bytes.size / 2) { i -> ((bytes[2 * i + 1].toInt() shl 8) or (bytes[2 * i].toInt() and 0xff)).toShort() / 32768f }
        }
    }

    private fun tools() = JvmVoiceTools(File(dir, "gtcrn_simple.onnx").path, File(dir, "3dspeaker_speech_campplus_sv_en_voxceleb_16k.onnx").path)

    @Test
    fun sameVoicesMatchAndOthersDoNot() {
        assumeTrue("voice ear files not available", dir != null && File(dir, "gtcrn_simple.onnx").isFile)
        val clips = dir!!.listFiles { f -> f.name.endsWith(".wav") }!!.sortedBy { it.name }.associate { it.nameWithoutExtension to wav(it) }
        tools().use { t ->
            val same = mutableListOf<Pair<String, Float>>()
            val other = mutableListOf<Pair<String, Float>>()
            // Halves of one recording: the same person.
            val halves = clips.filter { it.key.startsWith("z-") }.mapValues { (_, x) ->
                val h = x.size / 2
                t.print(x.copyOfRange(0, h))!! to t.print(x.copyOfRange(h, x.size))!!
            }
            halves.forEach { (k, p) -> same += k to VoicePrint.cosine(p.first, p.second) }
            // yazgı's synthetic voices are close to one another (one model): printed, not judged.
            println("yazgı male-01~male-03 %.2f, female-01~female-02 %.2f".format(
                VoicePrint.cosine(t.print(clips.getValue("male-01-dates"))!!, t.print(clips.getValue("male-03-long"))!!),
                VoicePrint.cosine(t.print(clips.getValue("female-01-prices"))!!, t.print(clips.getValue("female-02-long"))!!),
            ))
            same += "piper-1~piper-5" to VoicePrint.cosine(t.print(clips.getValue("piper-1"))!!, t.print(clips.getValue("piper-5"))!!)
            val firsts = halves.mapValues { it.value.first }
            val keys = firsts.keys.toList()
            for (i in keys.indices) for (j in i + 1 until keys.size) {
                // Halves of male-03 and male-01 are one voice (yazgı male); female likewise.
                if (!keys[i].startsWith("z-") || !keys[j].startsWith("z-")) continue
                other += "${keys[i]}~${keys[j]}" to VoicePrint.cosine(firsts.getValue(keys[i]), firsts.getValue(keys[j]))
            }
            println("SAME:  " + same.sortedBy { it.second }.joinToString { "${it.first}=%.2f".format(it.second) })
            println("OTHER: " + other.sortedByDescending { it.second }.take(12).joinToString { "${it.first}=%.2f".format(it.second) })
            println("lowest same %.2f, highest other %.2f".format(same.minOf { it.second }, other.maxOf { it.second }))
            assertTrue(same.all { it.second >= VoicePrint.SAME_VOICE }, "same voices below ${VoicePrint.SAME_VOICE}")
            assertTrue(other.all { it.second < VoicePrint.SAME_VOICE }, "other voices at or above ${VoicePrint.SAME_VOICE}")

            // Who spoke: three people taking turns with pauses, grouped back into three.
            val a = clips.getValue("z-Rupert_en-British_M_1")
            val b = clips.getValue("z-Imogen_en-British_F_1")
            val c = clips.getValue("z-Cillian_en-Irish_M_1")
            val gap = FloatArray(16_000)
            fun part(x: FloatArray, k: Int) = x.copyOfRange(k * x.size / 2, (k + 1) * x.size / 2)
            val talk = listOf(part(a, 0), gap, part(b, 0), gap, part(c, 0), gap, part(a, 1), gap, part(b, 1), gap, part(c, 1))
            val joined = FloatArray(talk.sumOf { it.size }).also { out -> var at = 0; talk.forEach { it.copyInto(out, at); at += it.size } }
            val turns = SpeechTurns.split(joined)
            val labels = kotlinx.coroutines.runBlocking { SpeakerGroups.labelPieces(turns.map { it.second }) { t.print(it) } }
            println("turns: " + turns.zip(labels).joinToString { "${it.first.first / 1000.0}s→${it.second}" })
            assertTrue(labels.toSet().size == 3, "three speakers: $labels")
        }
    }

    @Test
    fun cleaningBeforeWhisper() {
        val whisper = System.getenv("JARVIS_WHISPER_DIR")?.let(::File)
        assumeTrue("voice ear files not available", dir != null && File(dir, "gtcrn_simple.onnx").isFile)
        assumeTrue("Whisper not available", whisper != null && File(whisper, "small-encoder.int8.onnx").isFile)
        val speech = wav(File(dir, "female-02-long.wav"))
        val babble = listOf("z-Rupert_en-British_M_1", "z-Willow_en-asrm_F_1", "z-Rodrigo_es_M_1").map { wav(File(dir, "$it.wav")) }
        val rnd = Random(7)
        fun rms(x: FloatArray) = sqrt(x.sumOf { (it * it).toDouble() } / x.size)
        fun mix(noise: FloatArray, snrDb: Double): FloatArray {
            val g = rms(speech) / rms(noise) / Math.pow(10.0, snrDb / 20)
            return FloatArray(speech.size) { i -> (speech[i] + noise[i % noise.size] * g).toFloat().coerceIn(-1f, 1f) }
        }
        val white = FloatArray(speech.size) { (rnd.nextFloat() * 2 - 1) }
        val crowd = FloatArray(speech.size) { i -> babble.sumOf { it[i % it.size].toDouble() }.toFloat() }
        val files = WhisperFiles(File(whisper, "small-encoder.int8.onnx").path, File(whisper, "small-decoder.int8.onnx").path, File(whisper, "small-tokens.txt").path)
        JvmWhisperTranscriber(files).use { w ->
            tools().use { t ->
                val reference = words(w.transcribe(speech))
                println("clean: snr %.1f dB, noisy=%s".format(NoiseCheck.snrDb(speech), NoiseCheck.noisy(speech)))
                var helped = 0
                for ((name, noise) in listOf("white" to white, "crowd" to crowd)) for (snr in listOf(10.0, 5.0, 0.0)) {
                    val noisy = mix(noise, snr)
                    val cleaned = t.clean(noisy)!!
                    val before = wer(reference, words(w.transcribe(noisy)))
                    val after = wer(reference, words(w.transcribe(cleaned)))
                    println("$name ${snr.toInt()} dB: measured %.1f dB noisy=%s  WER before %.2f after %.2f".format(NoiseCheck.snrDb(noisy), NoiseCheck.noisy(noisy), before, after))
                    if (after <= before) helped++
                }
                val cleanTwice = wer(reference, words(w.transcribe(t.clean(speech)!!)))
                println("clean speech cleaned anyway: WER %.2f".format(cleanTwice))
                // D118 finding: GTCRN before Whisper hurt more often than it helped, so hearing does not use it.
                println("cleaning helped Whisper in $helped of 6")
            }
        }
    }

    private fun words(s: String) = Turkish.normalize(s).split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }

    /** Word error rate of [hyp] against [ref] (edit distance over words). */
    private fun wer(ref: List<String>, hyp: List<String>): Double {
        val d = Array(ref.size + 1) { IntArray(hyp.size + 1) }
        for (i in 0..ref.size) d[i][0] = i
        for (j in 0..hyp.size) d[0][j] = j
        for (i in 1..ref.size) for (j in 1..hyp.size) {
            d[i][j] = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + if (ref[i - 1] == hyp[j - 1]) 0 else 1)
        }
        return d[ref.size][hyp.size].toDouble() / ref.size.coerceAtLeast(1)
    }
}
