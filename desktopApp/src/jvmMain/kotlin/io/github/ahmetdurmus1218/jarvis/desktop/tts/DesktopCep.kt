package io.github.ahmetdurmus1218.jarvis.desktop.tts

import io.github.ahmetdurmus1218.jarvis.desktop.quietOnnx
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtSession
import io.github.ahmetdurmus1218.jarvis.core.models.LockedItem
import io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry
import io.github.ahmetdurmus1218.jarvis.ui.CepGraphs
import io.github.ahmetdurmus1218.jarvis.ui.CepManifest
import io.github.ahmetdurmus1218.jarvis.ui.CepSynth
import io.github.ahmetdurmus1218.jarvis.ui.ModelStorage
import java.io.File
import java.nio.FloatBuffer
import java.nio.LongBuffer

/** The Ahenk Cep files (D73): one manifest and four ONNX graphs, each its own hash-locked item. */
object CepFiles {
    const val GROUP = "tts-ahenk-cep"
    const val MANIFEST = "tts-ahenk-cep-manifest"
    const val TEXT = "tts-ahenk-cep-text"
    const val COND = "tts-ahenk-cep-cond"
    const val STEP = "tts-ahenk-cep-step"
    const val DECODER = "tts-ahenk-cep-decoder"
    val ALL = listOf(MANIFEST, TEXT, COND, STEP, DECODER)

    /** id → path when every file is installed; null otherwise. */
    fun paths(storage: ModelStorage, registry: ModelRegistry): Map<String, String>? {
        val items: List<LockedItem> = ALL.map { id -> registry.lock.items.firstOrNull { it.id == id } ?: return null }
        if (!items.all { storage.isInstalled(it) }) return null
        return items.associate { it.id to storage.pathOf(it) }
    }

    fun open(paths: Map<String, String>, threads: Int = 2): CepSynth {
        val manifest = CepManifest.parse(File(paths.getValue(MANIFEST)).readText())
        return CepSynth(OrtCepGraphs(paths, threads), manifest)
    }
}

/** The four graphs on the official ONNX Runtime (CPU). */
class OrtCepGraphs(paths: Map<String, String>, threads: Int) : CepGraphs {
    private val env = quietOnnx()
    private val options = OrtSession.SessionOptions().apply {
        setIntraOpNumThreads(threads)
        setInterOpNumThreads(1)
        setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
    }
    private val text = env.createSession(paths.getValue(CepFiles.TEXT), options)
    private val cond = env.createSession(paths.getValue(CepFiles.COND), options)
    private val step = env.createSession(paths.getValue(CepFiles.STEP), options)
    private val decoder = env.createSession(paths.getValue(CepFiles.DECODER), options)

    private fun longs(v: LongArray, vararg shape: Long) = OnnxTensor.createTensor(env, LongBuffer.wrap(v), shape)
    private fun floats(v: FloatArray, vararg shape: Long) = OnnxTensor.createTensor(env, FloatBuffer.wrap(v), shape)

    private fun run(session: OrtSession, inputs: Map<String, OnnxTensor>): List<FloatArray> {
        try {
            session.run(inputs).use { r -> return (0 until r.size()).map { i -> (r.get(i) as OnnxTensor).floatBuffer.let { b -> FloatArray(b.remaining()).also { b.get(it) } } } }
        } finally {
            inputs.values.forEach { it.close() }
        }
    }

    override fun text(ids: LongArray, style: Long): Pair<FloatArray, FloatArray> {
        val l = ids.size.toLong()
        val out = run(text, mapOf("ids" to longs(ids, 1, l), "style" to longs(longArrayOf(style), 1)))
        return out[0] to out[1]
    }

    override fun cond(h: FloatArray, durations: FloatArray, word: LongArray, wordStart: LongArray, frameWord: LongArray, framePos: FloatArray): FloatArray {
        val l = word.size.toLong()
        val t = frameWord.size.toLong()
        return run(
            cond,
            mapOf(
                "h" to floats(h, 1, l, h.size / l), "dur" to floats(durations, 1, l), "cw" to longs(word, 1, l),
                "wstart" to longs(wordStart, 1, l), "fw" to longs(frameWord, 1, t), "fp" to floats(framePos, 1, t),
            ),
        )[0]
    }

    override fun step(x: FloatArray, cond: FloatArray, frames: Int, t: Float, dt: Float, cfg: Float): FloatArray {
        val n = frames.toLong()
        return run(
            step,
            mapOf(
                "x" to floats(x, 1, n, x.size / n), "cond" to floats(cond, 1, n, cond.size / n),
                "t" to floats(floatArrayOf(t), 1), "dt" to floats(floatArrayOf(dt), 1), "cfg" to floats(floatArrayOf(cfg), 1),
            ),
        )[0]
    }

    override fun decode(z: FloatArray, frames: Int): FloatArray {
        val n = frames.toLong()
        return run(decoder, mapOf("z" to floats(z, 1, z.size / n, n)))[0]
    }

    override fun close() {
        listOf(text, cond, step, decoder).forEach { runCatching { it.close() } }
        options.close()
    }
}
