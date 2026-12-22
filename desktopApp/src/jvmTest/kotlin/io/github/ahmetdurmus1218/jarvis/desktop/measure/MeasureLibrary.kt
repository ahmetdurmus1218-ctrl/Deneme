package io.github.ahmetdurmus1218.jarvis.desktop.measure

import io.github.ahmetdurmus1218.jarvis.core.knowledge.DocumentIndex
import io.github.ahmetdurmus1218.jarvis.core.knowledge.TextEmbedder
import io.github.ahmetdurmus1218.jarvis.core.knowledge.TextStore
import io.github.ahmetdurmus1218.jarvis.core.knowledge.Wikipedia
import io.github.ahmetdurmus1218.jarvis.core.text.TurkishWords
import io.github.ahmetdurmus1218.jarvis.core.text.ZemberekWords
import io.github.ahmetdurmus1218.jarvis.desktop.GemmaEmbedder
import io.github.ahmetdurmus1218.jarvis.desktop.knowledge.KiwixServe
import java.io.File

/** The real Wikipedia, the real meaning model and the exam's papers, as the app opens them. */
internal class Library(val wiki: Wikipedia, val documents: DocumentIndex, val kiwix: KiwixServe)

internal suspend fun library(): Library {
    TurkishWords.install(ZemberekWords.load())
    val dir = File(Measuring.env("RICK_FILES") ?: error("RICK_FILES is not set"))
    fun one(end: String) = dir.listFiles().orEmpty().firstOrNull { it.name.endsWith(end) }?.absolutePath
    val graph = one("eg2-q4-w.onnx")
    if (graph != null) {
        val f = GemmaEmbedder.Files(graph, one("eg2-q4-w.onnx_data")!!, one("embeddinggemma-2-tokenizer.json")!!)
        TextEmbedder.installed = GemmaEmbedder { f }
    }
    val kiwix = KiwixServe({ one(".zim") }, { File(Measuring.env("RICK_KIWIX_ZIP")!!) }, File(Measuring.env("RICK_WORK") ?: "build/measure", "bin").apply { mkdirs() })
    val documents = DocumentIndex(object : TextStore {
        val kept = HashMap<String, String>()
        override fun read(name: String) = synchronized(kept) { kept[name] }
        override fun write(name: String, text: String) { synchronized(kept) { kept[name] = text } }
    }, System::currentTimeMillis)
    Exam.documents.forEach { (title, text) -> documents.add(title, text) }
    documents.fillMeaning()
    return Library(Wikipedia(kiwix), documents, kiwix)
}
