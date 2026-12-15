package io.github.ahmetdurmus1218.jarvis.desktop.voice

import io.github.ahmetdurmus1218.jarvis.core.models.LockedItem
import io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry
import io.github.ahmetdurmus1218.jarvis.desktop.stt.SmartTurn
import io.github.ahmetdurmus1218.jarvis.ui.ImportOutcome
import io.github.ahmetdurmus1218.jarvis.ui.ModelStorage
import java.io.File
import javax.sound.sampled.AudioSystem
import kotlin.test.Test

/**
 * Hand-run (JARVIS_TURN_DIR = a folder with smart-turn-v3.2-cpu.onnx and .wav recordings): Smart Turn through the
 * app's own features on whole and cut-off sentences, with timings, to compare with the reference in Python (D121).
 */
class SmartTurnProbe {
    @Test
    fun wholeAndCutSentences() {
        val dir = System.getenv("JARVIS_TURN_DIR")?.let(::File) ?: return
        val model = File(dir, "smart-turn-v3.2-cpu.onnx")
        val storage = object : ModelStorage {
            override fun isInstalled(item: LockedItem) = item.id == SmartTurn.MODEL
            override fun pathOf(item: LockedItem) = model.path
            override fun commit(item: LockedItem, tempPath: String) {}
            override fun delete(item: LockedItem) {}
            override fun deleteTemp(tempPath: String) {}
            override fun importedUnverifiedFiles() = emptyList<String>()
            override fun keepUnverified(tempPath: String, fileName: String) {}
            override suspend fun pickAndImport(): ImportOutcome = ImportOutcome.Cancelled
        }
        val turn = SmartTurn(storage, ModelRegistry.bundled)
        for (f in dir.listFiles { x -> x.name.endsWith(".wav") }!!.sorted()) {
            val x = load(f)
            var end = x.size
            while (end > 0 && kotlin.math.abs(x[end - 1]) < 0.02f) end--
            val full = x.copyOf(minOf(x.size, end + 3_200))
            val t = System.nanoTime()
            val whole = turn.chance(full, full.size)
            val ms = (System.nanoTime() - t) / 1_000_000
            val c55 = turn.chance(full, (full.size * 0.55).toInt())
            val c75 = turn.chance(full, (full.size * 0.75).toInt())
            println("TURN ${f.name} complete=%.3f cut55=%.3f cut75=%.3f (%d ms)".format(whole, c55, c75, ms))
        }
    }

    private fun load(f: File): FloatArray {
        val stream = AudioSystem.getAudioInputStream(f)
        val fmt = stream.format
        val bytes = stream.readAllBytes()
        val ch = fmt.channels
        val n = bytes.size / 2 / ch
        val mono = FloatArray(n) { i ->
            var s = 0f
            for (c in 0 until ch) {
                val k = (i * ch + c) * 2
                s += ((bytes[k + 1].toInt() shl 8) or (bytes[k].toInt() and 0xff)).toShort() / 32768f
            }
            s / ch
        }
        if (fmt.sampleRate.toInt() == 16_000) return mono
        val ratio = fmt.sampleRate / 16_000.0
        return FloatArray((n / ratio).toInt()) { i ->
            val p = i * ratio
            val a = p.toInt().coerceAtMost(n - 1)
            val b = (a + 1).coerceAtMost(n - 1)
            (mono[a] + (mono[b] - mono[a]) * (p - a)).toFloat()
        }
    }
}
