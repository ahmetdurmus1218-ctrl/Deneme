package io.github.ahmetdurmus1218.jarvis.android

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry
import io.github.ahmetdurmus1218.jarvis.ui.ModelStorage
import io.github.ahmetdurmus1218.jarvis.ui.YazgiGraphs
import io.github.ahmetdurmus1218.jarvis.ui.YazgiRecipe
import io.github.ahmetdurmus1218.jarvis.ui.YazgiSynth
import java.io.File
import java.nio.FloatBuffer
import java.nio.LongBuffer

/** yazgı-tts-1 (D79): two hash-locked weight files, three graphs and a recipe that ship with the app. */
object YazgiFiles {
    const val GROUP = "tts-yazgi"
    const val MODEL = "tts-yazgi-model"
    const val CODEC = "tts-yazgi-codec"

    /** The folder holding both weight files when both are installed (the graphs name them relative to it). */
    fun folder(storage: ModelStorage, registry: ModelRegistry): File? {
        val items = listOf(MODEL, CODEC).map { id -> registry.byId(id) ?: return null }
        if (!items.all { storage.isInstalled(it) }) return null
        val files = items.map { File(storage.pathOf(it)) }
        val dir = files.first().parentFile ?: return null
        // The graphs look for the weights by these names in one folder.
        if (files.any { it.parentFile != dir } || files.map { it.name } != items.map { it.fileName }) return null
        return dir
    }

    private fun resource(assets: android.content.res.AssetManager, name: String): ByteArray =
        assets.open("yazgi/$name").use { it.readBytes() }

    fun open(assets: android.content.res.AssetManager, folder: File, threads: Int = 2): YazgiSynth {
        fun resource(name: String) = resource(assets, name)
        val recipe = YazgiRecipe.parse(resource("yazgi-tts-1.json").decodeToString())
        val graphs = OrtYazgiGraphs(folder, resource("yazgi-talker.onnx"), resource("yazgi-levels.onnx"), resource("yazgi-decoder.onnx"), threads)
        return YazgiSynth(graphs, recipe)
    }
}

/**
 * The three graphs on the official ONNX Runtime (CPU). The graphs come from the app; their weights are
 * external data in [folder]. A cache stays inside ONNX Runtime between steps (no copy to Java).
 */
class OrtYazgiGraphs(folder: File, talker: ByteArray, levels: ByteArray, decoder: ByteArray, threads: Int) : YazgiGraphs {
    private val env = OrtEnvironment.getEnvironment()
    private val options = OrtSession.SessionOptions().apply {
        setIntraOpNumThreads(threads)
        setInterOpNumThreads(1)
        setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        addConfigEntry("session.model_external_initializers_file_folder_path", folder.absolutePath)
    }
    private val talk = env.createSession(talker, options)
    private val lvl = env.createSession(levels, options)
    private val dec = env.createSession(decoder, options)
    private val emptyTalk = floats(FloatArray(0), 12, 8, 0, 64)

    private fun floats(v: FloatArray, vararg shape: Long) = OnnxTensor.createTensor(env, FloatBuffer.wrap(v), shape)
    private fun longs(v: LongArray, vararg shape: Long) = OnnxTensor.createTensor(env, LongBuffer.wrap(v), shape)

    /** The outputs of the step that made this cache; its key/value tensors feed the next step. */
    private class Kv(val result: OrtSession.Result) : YazgiGraphs.Cache {
        val k get() = result.get("k").get() as OnnxTensor
        val v get() = result.get("v").get() as OnnxTensor
        override fun close() = result.close()
    }

    private fun array(t: OnnxTensor): FloatArray = t.floatBuffer.let { b -> FloatArray(b.remaining()).also { b.get(it) } }

    private fun runTalker(inputs: Map<String, OnnxTensor>, kv: Kv?): YazgiGraphs.Talk {
        val all = inputs + mapOf("past_k" to (kv?.k ?: emptyTalk), "past_v" to (kv?.v ?: emptyTalk))
        try {
            val r = talk.run(all)
            return YazgiGraphs.Talk(array(r.get("logits").get() as OnnxTensor), array(r.get("h").get() as OnnxTensor), Kv(r))
        } finally {
            inputs.values.forEach { it.close() }
            kv?.close()
        }
    }

    override fun prefill(voice: FloatArray, idsWithSep: LongArray): YazgiGraphs.Talk = runTalker(
        mapOf(
            "voice" to floats(voice, (voice.size / YazgiRecipe.DIM).toLong(), YazgiRecipe.DIM.toLong()),
            "text" to longs(idsWithSep, idsWithSep.size.toLong()),
            "start" to floats(floatArrayOf(1f), 1, 1),
            "frame" to longs(LongArray(0), 0, 16),
        ),
        null,
    )

    override fun frame(codes: LongArray, cache: YazgiGraphs.Cache): YazgiGraphs.Talk = runTalker(
        mapOf(
            "voice" to floats(FloatArray(0), 0, YazgiRecipe.DIM.toLong()),
            "text" to longs(LongArray(0), 0),
            "start" to floats(FloatArray(0), 0, 1),
            "frame" to longs(codes, 1, 16),
        ),
        cache as Kv,
    )

    override fun levels(h: FloatArray, first: Int, u: FloatArray, temperature: Float): IntArray {
        val inputs = mapOf(
            "h" to floats(h, 1, YazgiRecipe.DIM.toLong()), "first" to longs(longArrayOf(first.toLong()), 1),
            "u" to floats(u, u.size.toLong()), "temperature" to floats(floatArrayOf(temperature), 1),
        )
        try {
            lvl.run(inputs).use { r ->
                val b = (r.get(0) as OnnxTensor).longBuffer
                return IntArray(b.remaining()) { b.get().toInt() }
            }
        } finally {
            inputs.values.forEach { it.close() }
        }
    }

    override fun decode(codes: LongArray, frames: Int): FloatArray {
        longs(codes, 16, frames.toLong()).use { c ->
            dec.run(mapOf("codes" to c)).use { r -> return array(r.get(0) as OnnxTensor) }
        }
    }

    override fun close() {
        listOf(talk, lvl, dec).forEach { runCatching { it.close() } }
        emptyTalk.close()
        options.close()
    }
}
