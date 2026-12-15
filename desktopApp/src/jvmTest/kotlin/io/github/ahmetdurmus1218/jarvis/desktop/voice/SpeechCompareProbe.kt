package io.github.ahmetdurmus1218.jarvis.desktop.voice

import io.github.ahmetdurmus1218.jarvis.core.stt.Balbal
import io.github.ahmetdurmus1218.jarvis.desktop.stt.BalbalOnnx
import io.github.ahmetdurmus1218.jarvis.core.text.Turkish
import io.github.ahmetdurmus1218.jarvis.desktop.stt.JvmWhisperTranscriber
import io.github.ahmetdurmus1218.jarvis.desktop.stt.WhisperFiles
import java.io.File
import javax.sound.sampled.AudioSystem
import kotlin.test.Test

/**
 * Hand-run (D123): Whisper small against balbal-v2 on the same 16 kHz clips. JARVIS_STT_DIR holds w16/ (16 kHz WAV clips),
 * refs.tsv (name<TAB>text), whisper/ and balbal/ (model-plain.onnx + .data, vocab.txt).
 */
class SpeechCompareProbe {
    @Test
    fun compare() {
        val dir = System.getenv("JARVIS_STT_DIR")?.let(::File) ?: return
        val refs = File(dir, "refs.tsv").readLines().filter { '\t' in it }.associate { it.substringBefore('\t') to it.substringAfter('\t') }
        val w = File(dir, "whisper")
        val whisper = JvmWhisperTranscriber(WhisperFiles("$w/small-encoder.int8.onnx", "$w/small-decoder.int8.onnx", "$w/small-tokens.txt"))
        val b = File(dir, "balbal-stored")
        val t0 = System.nanoTime()
        val balbal = BalbalOnnx { BalbalOnnx.Files("$b/balbal-v2.onnx", "$b/${Balbal.STORED_WEIGHTS}", "$b/balbal-v2-vocab.txt") }
        balbal.warmUp()
        println("balbal load ms ${(System.nanoTime() - t0) / 1e6}")
        val all = ArrayList<FloatArray>()
        var wErr = 0; var bErr = 0; var words = 0
        for (wav in File(dir, "w16").listFiles()!!.sorted()) {
            val samples = read(wav)
            val ref = refs[wav.nameWithoutExtension] ?: continue
            val a = System.nanoTime(); val wt = whisper.transcribe(samples); val aMs = (System.nanoTime() - a) / 1e6
            val b = System.nanoTime()
            val bt = balbal.transcribe(samples)!!
            all += samples
            val bMs = (System.nanoTime() - b) / 1e6
            val n = norm(ref).size
            val we = errors(norm(ref), norm(wt)); val be = errors(norm(ref), norm(bt))
            wErr += we; bErr += be; words += n
            println("== ${wav.name} (${samples.size / 16000.0} s)\nREF     $ref\nWHISPER $wt   [$we/$n, ${aMs.toInt()} ms]\nBALBAL  $bt   [$be/$n, ${bMs.toInt()} ms]")
        }
        println("TOTAL words $words whisper WER ${100.0 * wErr / words} balbal WER ${100.0 * bErr / words}")
        // Longer than 30 s: windows joined on the 40 ms grid.
        val long = FloatArray(all.sumOf { it.size }).also { var at = 0; for (x in all) { x.copyInto(it, at); at += x.size } }
        val t1 = System.nanoTime()
        val longText = balbal.transcribe(long)
        println("LONG ${long.size / 16000.0} s in ${(System.nanoTime() - t1) / 1e6} ms: $longText")
        whisper.close(); balbal.close()
    }

    private fun norm(s: String) = Turkish.normalize(s).split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }

    private fun errors(r: List<String>, h: List<String>): Int {
        val d = Array(r.size + 1) { IntArray(h.size + 1) }
        for (i in 0..r.size) d[i][0] = i
        for (j in 0..h.size) d[0][j] = j
        for (i in 1..r.size) for (j in 1..h.size) d[i][j] = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + if (r[i - 1] == h[j - 1]) 0 else 1)
        return d[r.size][h.size]
    }

    private fun read(f: File): FloatArray = AudioSystem.getAudioInputStream(f).use { s ->
        val bytes = s.readAllBytes()
        FloatArray(bytes.size / 2) { i -> ((bytes[2 * i].toInt() and 0xff) or (bytes[2 * i + 1].toInt() shl 8)).toShort() / 32768f }
    }
}
