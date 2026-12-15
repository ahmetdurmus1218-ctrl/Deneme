package io.github.ahmetdurmus1218.jarvis.desktop.voice

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import io.github.ahmetdurmus1218.jarvis.core.knowledge.GemmaTokenizer
import java.io.File
import java.nio.LongBuffer
import kotlin.math.sqrt
import kotlin.test.Test

/** Hand-run (D124): EmbeddingGemma 2 (q4 ONNX) on Turkish and English passages. JARVIS_EG2_DIR holds model/ files. */
class EmbeddingProbe {
    @Test
    fun ranks() {
        val dir = System.getenv("JARVIS_EG2_DIR")?.let { File(it, "model") } ?: return
        val tok = GemmaTokenizer.fromJson(File(dir, "tokenizer.json").readBytes())
        val env = OrtEnvironment.getEnvironment()
        val t0 = System.nanoTime()
        val s = env.createSession(File(dir, "model_q4.onnx").path, OrtSession.SessionOptions().apply { setIntraOpNumThreads(4) })
        println("load ms ${(System.nanoTime() - t0) / 1e6}\nin ${s.inputInfo}\nout ${s.outputInfo}")
        fun embed(text: String): FloatArray {
            val ids = tok.encode(text, 2048).map { it.toLong() }.toLongArray()
            val feeds = HashMap<String, OnnxTensor>()
            for (name in s.inputNames) {
                feeds[name] = when (name) {
                    "input_ids" -> OnnxTensor.createTensor(env, LongBuffer.wrap(ids), longArrayOf(1, ids.size.toLong()))
                    "attention_mask" -> OnnxTensor.createTensor(env, LongBuffer.wrap(LongArray(ids.size) { 1 }), longArrayOf(1, ids.size.toLong()))
                    // Picture, video and sound inputs: none for text.
                    "image_features", "video_features", "audio_features" ->
                        OnnxTensor.createTensor(env, java.nio.FloatBuffer.allocate(0), longArrayOf(0, 512))
                    else -> error("unknown input $name")
                }
            }
            val a = System.nanoTime()
            val v = s.run(feeds).use { r ->
                val t = r.get("sentence_embedding").get() as OnnxTensor
                val fb = t.floatBuffer; FloatArray(fb.remaining()).also { fb.get(it) }
            }
            feeds.values.forEach { it.close() }
            println("  ${ids.size} tokens ${(System.nanoTime() - a) / 1e6} ms dim ${v.size}")
            val n = sqrt(v.sumOf { (it * it).toDouble() }).toFloat()
            return FloatArray(v.size) { v[it] / n }
        }
        val docs = listOf(
            "Aylık kira bedeli 18.500 TL'dir ve her ayın 5'ine kadar ev sahibinin hesabına yatırılır.",
            "Mercimekleri yıkayın, soğan ve havuçla birlikte 20 dakika haşlayın, sonra blenderdan geçirin.",
            "Arı sokmasında iğneyi tırnakla kazıyarak çıkarın, bölgeyi soğuk kompresle rahatlatın.",
            "To treat a bee sting, scrape out the stinger and apply a cold pack to reduce swelling.",
            "Sözleşme süresi bir yıldır; ayrılmak isteyen taraf 30 gün önceden yazılı bildirim yapmalıdır.",
        ).map { it to embed("title: none | text: $it") }
        for (q in listOf("Evin aylık ödemesi ne kadar?", "çorba nasıl pişirilir", "arı soktu ne yapmalıyım", "Ev sahibine haber vermeden çıkabilir miyim?")) {
            val e = embed("task: search result | query: $q")
            val ranked = docs.map { (d, v) -> d to v.indices.sumOf { (v[it] * e[it]).toDouble() } }.sortedByDescending { it.second }
            println("Q $q"); ranked.forEach { (d, sc) -> println("   %.3f %s".format(sc, d.take(70))) }
        }
        s.close()
        // The app's own path: stored names, graph renamed in memory, documents searched by meaning.
        val st = File(dir.parentFile, "stored")
        val emb = io.github.ahmetdurmus1218.jarvis.desktop.GemmaEmbedder {
            io.github.ahmetdurmus1218.jarvis.desktop.GemmaEmbedder.Files("$st/eg2-q4-w.onnx", "$st/eg2-q4-w.onnx_data", "$st/embeddinggemma-2-tokenizer.json")
        }
        val store = object : io.github.ahmetdurmus1218.jarvis.core.knowledge.TextStore {
            val m = HashMap<String, String>()
            override fun read(name: String) = m[name]
            override fun write(name: String, text: String) { m[name] = text }
        }
        kotlinx.coroutines.runBlocking {
            val idx = io.github.ahmetdurmus1218.jarvis.core.knowledge.DocumentIndex(store) { 0L }
            docs.forEachIndexed { i, (d, _) -> idx.add("Belge ${i + 1}", d) }
            val t = System.nanoTime()
            println("filled ${idx.fillMeaning(emb)} in ${(System.nanoTime() - t) / 1e6} ms")
            io.github.ahmetdurmus1218.jarvis.core.knowledge.TextEmbedder.installed = emb
            try {
                for (q in listOf("Evin aylık ödemesi ne kadar?", "çorba nasıl pişirilir", "arı soktu ne yapmalıyım", "Ev sahibine haber vermeden çıkabilir miyim?")) {
                    println("APP Q $q -> " + idx.search(q).joinToString(" | ") { "%s %.4f".format(it.doc.title, it.score) })
                }
            } finally {
                io.github.ahmetdurmus1218.jarvis.core.knowledge.TextEmbedder.installed = null
            }
        }
    }
}
