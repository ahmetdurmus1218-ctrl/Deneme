package io.github.ahmetdurmus1218.jarvis.core.stt

import io.github.ahmetdurmus1218.jarvis.core.models.OnnxWeights

/**
 * balbal-v2 (D123): Turkish speech recognition by Eray Yapağcı, a 49 M-parameter CTC model that takes the raw 16 kHz
 * waveform (its sound front end is inside the graph) and gives one row of log-probabilities every 40 ms. Faster and,
 * on our Turkish clips, more accurate than Whisper small; Whisper stays for other languages and when balbal is not
 * installed. The platform runs the ONNX graph; this object does everything around it, the same on phone and PC.
 */
object Balbal {
    const val MODEL = "stt-balbal"
    const val WEIGHTS = "stt-balbal-data"
    const val VOCAB = "stt-balbal-vocab"
    const val GROUP = "stt-balbal"

    /**
     * The graph names its weights file "model-plain.onnx.data", an extension the download rules do not allow. The file
     * is saved under [STORED_WEIGHTS] (same length), and the name inside the graph is changed in memory before loading.
     */
    const val ORIGINAL_WEIGHTS = "model-plain.onnx.data"
    const val STORED_WEIGHTS = "balbal-v2-w.onnx_data"

    const val SAMPLE_RATE = 16_000
    /** The convolutional front end needs at least 0.25 s. */
    const val MIN_SAMPLES = 4000
    /** Samples per output row (10 ms hop × 4). */
    const val HOP = 640
    /** Clips up to 30 s go through in one pass; longer ones in 30 s windows overlapping by 10 s (the authors' setting). */
    const val WINDOW_SAMPLES = 30 * SAMPLE_RATE
    const val OVERLAP_SAMPLES = 10 * SAMPLE_RATE

    /** The graph with its weights file renamed to [STORED_WEIGHTS]. */
    fun renamedGraph(graph: ByteArray): ByteArray = OnnxWeights.renamed(graph, ORIGINAL_WEIGHTS, STORED_WEIGHTS)

    /** The 1024 SentencePiece pieces, one per line; the blank is the class after the last one. */
    fun pieces(vocab: String): List<String> = vocab.lines().let { if (it.lastOrNull()?.isEmpty() == true) it.dropLast(1) else it }

    /** One pass of the graph: log-probabilities row by row and the number of classes per row. */
    class Rows(val values: FloatArray, val classes: Int) {
        val frames: Int get() = if (classes == 0) 0 else values.size / classes
    }

    /**
     * Text of 16 kHz mono [samples]: the graph through [run] (window by window when longer than 30 s), greedy CTC,
     * then spoken numbers written as numbers ("on dört ekimde" → "14 ekimde").
     */
    fun transcribe(samples: FloatArray, pieces: List<String>, run: (FloatArray) -> Rows): String {
        val rows = rows(samples, run)
        if (rows.frames == 0) return ""
        return SpokenNumbers.write(CtcText.greedy(rows.values, rows.frames, rows.classes, pieces))
    }

    private fun padded(wave: FloatArray) = if (wave.size >= MIN_SAMPLES) wave else wave.copyOf(MIN_SAMPLES)

    /**
     * All rows of a clip. A long clip is cut into overlapping windows; each keeps the rows up to the middle of its
     * overlaps (its edge rows heard little around them), and since rows sit on a fixed 40 ms grid the kept pieces join
     * without a gap or a repeat.
     */
    internal fun rows(samples: FloatArray, run: (FloatArray) -> Rows): Rows {
        if (samples.size <= WINDOW_SAMPLES) return run(padded(samples))
        val size = WINDOW_SAMPLES / HOP * HOP
        val overlap = minOf(OVERLAP_SAMPLES / HOP * HOP, size / 2)
        val starts = mutableListOf(0)
        while (starts.last() + size < samples.size) starts += starts.last() + size - overlap
        val cuts = listOf(0) + starts.drop(1).map { (it + overlap / 2) / HOP }
        var classes = 0
        val parts = ArrayList<FloatArray>()
        for ((k, s) in starts.withIndex()) {
            val r = run(padded(samples.copyOfRange(s, minOf(samples.size, s + size))))
            if (classes == 0) classes = r.classes
            require(r.classes == classes) { "balbal rows changed width" }
            val first = s / HOP
            val from = (cuts[k] - first).coerceIn(0, r.frames)
            val to = if (k + 1 < cuts.size) (cuts[k + 1] - first).coerceIn(from, r.frames) else r.frames
            parts += r.values.copyOfRange(from * classes, to * classes)
        }
        val all = FloatArray(parts.sumOf { it.size })
        var at = 0
        for (p in parts) { p.copyInto(all, at); at += p.size }
        return Rows(all, classes)
    }
}
