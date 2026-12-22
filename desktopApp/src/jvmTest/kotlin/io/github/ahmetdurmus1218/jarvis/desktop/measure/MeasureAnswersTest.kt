package io.github.ahmetdurmus1218.jarvis.desktop.measure

import io.github.ahmetdurmus1218.jarvis.core.assistant.Assistant
import io.github.ahmetdurmus1218.jarvis.core.assistant.AssistantEvent
import io.github.ahmetdurmus1218.jarvis.core.assistant.DefaultTools
import io.github.ahmetdurmus1218.jarvis.core.knowledge.BelgeAraTool
import io.github.ahmetdurmus1218.jarvis.core.knowledge.BelgeOkuTool
import io.github.ahmetdurmus1218.jarvis.core.knowledge.DocumentIndex
import io.github.ahmetdurmus1218.jarvis.core.knowledge.TextEmbedder
import io.github.ahmetdurmus1218.jarvis.core.knowledge.TextStore
import io.github.ahmetdurmus1218.jarvis.core.knowledge.WikiAraTool
import io.github.ahmetdurmus1218.jarvis.core.knowledge.WikiHit
import io.github.ahmetdurmus1218.jarvis.core.knowledge.WikiQuery
import io.github.ahmetdurmus1218.jarvis.core.knowledge.Wikipedia
import io.github.ahmetdurmus1218.jarvis.core.memory.InMemoryMemoryStore
import io.github.ahmetdurmus1218.jarvis.core.router.Route
import io.github.ahmetdurmus1218.jarvis.core.router.Router
import io.github.ahmetdurmus1218.jarvis.core.scene.VerifiedScene
import io.github.ahmetdurmus1218.jarvis.core.text.HtmlText
import io.github.ahmetdurmus1218.jarvis.core.text.TurkishWords
import io.github.ahmetdurmus1218.jarvis.core.text.ZemberekWords
import io.github.ahmetdurmus1218.jarvis.desktop.GemmaEmbedder
import io.github.ahmetdurmus1218.jarvis.desktop.knowledge.KiwixServe
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assume.assumeTrue
import java.io.File
import kotlin.test.Test

/**
 * The exam: "retrieval" asks only whether the answer is in what the search hands to the brain (minutes, no brain);
 * "answers" lets the real brain answer every question, with the same tools and settings as the app.
 */
class MeasureAnswersTest {
    private class Library(val wiki: Wikipedia, val documents: DocumentIndex, val kiwix: KiwixServe)

    private suspend fun library(): Library {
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

    @Test
    fun retrieval() = runBlocking {
        assumeTrue(Measuring.wants("retrieval"))
        val lib = library()
        try {
            for (q in (Exam.questions + Exam.fresh + Exam.lookups).filter { it.kind == Question.Kind.FACT || it.kind == Question.Kind.DOCUMENT }) {
                val route = Router.route(q.text)
                val tool = if (q.kind == Question.Kind.FACT) WikiAraTool(lib.wiki) else BelgeAraTool(lib.documents)
                val t0 = System.currentTimeMillis()
                val out = tool.run(JsonObject(mapOf("sorgu" to JsonPrimitive(q.text))))
                val hits = Regex("\"(?:baslik|belge)\":\"([^\"]*)\"").findAll(out.text).map { it.groupValues[1] }.distinct().take(6).joinToString(" | ")
                Measuring.record(buildJsonObject {
                    put("kind", "retrieval"); put("group", q.kind.name); put("name", q.id)
                    put("found", Exam.matches(q, out.text)); 
                    // What the assistant does by itself: the documents when they are about the question, else its route.
                    put("searched", if (q.kind == Question.Kind.DOCUMENT) lib.documents.isAbout(q.text) else route is Route.Knowledge)
                    put("chars", out.text.length); put("ms", System.currentTimeMillis() - t0); put("hits", hits)
                })
            }
            suspend fun place(q: String) = when { lib.documents.isAbout(q) -> "papers"; Router.route(q) is Route.Knowledge -> "world"; else -> "talk" }
            val sets = listOf("seen" to LookupSet(Seen.world, Seen.papers, Seen.talk), "unseen" to Unseen.set)
            for ((name, set) in sets) for ((want, list) in listOf("world" to set.world, "papers" to set.papers, "talk" to set.talk)) {
                // "world" also reads the papers, so a question about them that lands there is still answered.
                val wrong = list.map { it to place(it) }.filter { it.second != want && !(want == "papers" && it.second == "world") }
                Measuring.record(buildJsonObject {
                    put("kind", name); put("group", want); put("right", list.size - wrong.size); put("asked", list.size)
                    put("wrong", wrong.joinToString(" | ") { "${it.first} -> ${it.second}" })
                })
            }
            // How near in meaning the papers are to every question: where the line between "about them" and "not" belongs.
            val near = (Exam.questions + Exam.fresh + Exam.lookups + Exam.sums).map { it.kind.name to it.text } +
                sets.flatMap { (_, s) -> s.world.map { "world" to it } + s.papers.map { "papers" to it } + s.talk.map { "talk" to it } }
            for ((what, text) in near) Measuring.record(buildJsonObject {
                put("kind", "near"); put("group", what); put("name", text); put("close", lib.documents.closeness(text)); put("about", lib.documents.isAbout(text)); put("near", lib.documents.isNear(text))
            })
            // Questions that are not about the user's papers must not be answered from them.
            val strays = Exam.questions.filter { it.kind != Question.Kind.DOCUMENT && lib.documents.isAbout(it.text) }
            Measuring.record(buildJsonObject {
                put("kind", "strays"); put("asked", Exam.questions.count { it.kind != Question.Kind.DOCUMENT })
                put("intoDocuments", strays.size); put("names", strays.joinToString(",") { it.id })
            })
        } finally {
            lib.kiwix.close()
        }
    }

    /**
     * Keeps what the real encyclopedia gives for every look-up question (many searches, and the pages they lead to), so the
     * search can be worked on where the 3.8 GB file is not at hand. Printed as gzip in base64.
     */
    @Test
    fun record() = runBlocking {
        assumeTrue(Measuring.wants("record"))
        val lib = library()
        try {
            val titles = LinkedHashMap<String, JsonArray>()
            val bodies = LinkedHashMap<String, JsonArray>()
            val pages = LinkedHashMap<String, JsonArray>()
            fun json(hits: List<WikiHit>) = JsonArray(hits.map { JsonArray(listOf(it.title, it.path, it.snippet).map(::JsonPrimitive)) })
            val questions = (Exam.questions + Exam.fresh + Exam.lookups).filter { it.kind == Question.Kind.FACT || it.id in setOf("zorvanya", "kupa", "morgenya", "velmora", "kandiroz", "tren", "kosu", "sira") }
            for (q in questions) {
                val words = WikiQuery.clean(q.text).split(' ').filter { it.length > 1 }
                val roots = words.map { TurkishWords.installed?.root(it) ?: it }
                val names = Regex("(?:\\p{Lu}[\\p{L}\\d]*\\s?)+").findAll(q.text.replace(Regex("['’]\\p{L}+"), "")).map { it.value.trim() }.filter { it.length > 1 }.toList()
                val pairs = words.indices.flatMap { i -> (i + 1 until words.size).map { words[i] + " " + words[it] } }
                val asked = (listOf(q.text.trimEnd('?'), words.joinToString(" "), roots.joinToString(" ")) + names + words + roots + pairs +
                    names.flatMap { n -> (words + roots).map { "$n $it" } } + words.indices.map { i -> words.filterIndexed { k, _ -> k != i }.joinToString(" ") }).filter { it.isNotBlank() }.distinct()
                val paths = LinkedHashMap<String, Int>()
                for ((n, a) in asked.withIndex()) {
                    val t = lib.kiwix.titleSearch(a, 10).also { titles[a] = json(it) }
                    val b = lib.kiwix.fullTextSearch(a, 20).also { bodies[a] = json(it) }
                    t.take(4).forEachIndexed { i, h -> paths.merge(h.path, 40 - n - i * 3, ::maxOf) }
                    b.take(8).forEachIndexed { i, h -> paths.merge(h.path, 40 - n - i * 3, ::maxOf) }
                }
                for ((p, _) in paths.entries.sortedByDescending { it.value }.take(18)) if (p !in pages) {
                    val (html, title) = lib.kiwix.article(p) ?: continue
                    pages[p] = JsonArray(listOf(JsonPrimitive(title), JsonPrimitive(HtmlText.toText(html).take(30_000))))
                }
            }
            val all = JsonObject(mapOf("titles" to JsonObject(titles), "bodies" to JsonObject(bodies), "pages" to JsonObject(pages)))
            val zip = java.io.ByteArrayOutputStream().also { o -> java.util.zip.GZIPOutputStream(o).use { it.write(all.toString().encodeToByteArray()) } }.toByteArray()
            File(Measuring.env("RICK_WORK") ?: "build/measure").apply { mkdirs() }.resolve("record.txt").writeText(
                "RECORD pages ${pages.size} searches ${bodies.size} bytes ${zip.size}\n" +
                    java.util.Base64.getEncoder().encodeToString(zip).chunked(8000).withIndex().joinToString("") { (i, s) -> "RECORD $i $s\n" },
            )
        } finally {
            lib.kiwix.close()
        }
    }

    @Test
    fun answers() = runBlocking {
        assumeTrue(Measuring.wants("answers"))
        val lib = library()
        val engine = Measuring.engine()
        try {
            for (q in Measuring.share(when (Measuring.env("RICK_EXAM")) {
                "fresh" -> Exam.fresh
                "lookups" -> Exam.lookups
                "sums" -> Exam.sums + (Exam.questions + Exam.fresh).filter { it.kind == Question.Kind.REASON }
                else -> Exam.questions
            })) {
                val memory = InMemoryMemoryStore(System::currentTimeMillis)
                Exam.facts.forEach { memory.add(it) }
                val rick = Assistant(
                    engine,
                    DefaultTools.create(memory, wiki = lib.wiki, documents = lib.documents, extra = listOf(BelgeOkuTool(lib.documents, engine))),
                    memory,
                    browserOffer = { true },
                    generalKnowledge = { true },
                )
                val evidence = StringBuilder()
                val scenes = LinkedHashMap<Int, VerifiedScene>()
                var detail: String? = null
                var kind = "none"
                var raw = ""
                val calls = mutableListOf<String>()
                val t0 = System.currentTimeMillis()
                var firstScene: Long? = null
                fun words(s: VerifiedScene): String {
                    val g = s.sahne.gorsel
                    return listOfNotNull(s.sahne.ses, g?.baslik, g?.deger, g?.birim, g?.etiket, g?.metin, g?.ogeler?.joinToString(" ")).joinToString(" ")
                }
                val finished = withTimeoutOrNull(20 * 60_000L) {
                    rick.ask(q.text).collect { e ->
                        when (e) {
                            is AssistantEvent.ToolCall -> { calls += e.name + (if (e.ok) "" else "!"); if (e.ok) evidence.append(e.output).append('\n') }
                            is AssistantEvent.SceneReady -> { if (firstScene == null) firstScene = System.currentTimeMillis() - t0; scenes[e.index] = e.scene }
                            is AssistantEvent.Completed -> { kind = "answer"; e.reply.scenes.forEachIndexed { i, s -> scenes[i] = s }; detail = e.reply.detay; raw = e.assistantText }
                            is AssistantEvent.Quick -> { kind = "quick"; scenes[0] = e.scene }
                            is AssistantEvent.Offered -> { kind = "offer"; scenes[0] = e.scene }
                            is AssistantEvent.Failed -> { kind = "failed"; detail = e.message }
                            else -> Unit
                        }
                    }
                    true
                }
                val spoken = scenes.values.joinToString(" ") { words(it) }
                val answer = spoken + " " + detail.orEmpty()
                val speed = rick.speed.recent().firstOrNull()
                Measuring.record(buildJsonObject {
                    put("kind", "answer"); put("group", q.kind.name); put("name", q.id); put("right", Exam.matches(q, answer))
                    put("how", if (finished == null) "timeout" else kind); put("route", Router.route(q.text)::class.simpleName)
                    put("tools", calls.joinToString(",")); put("inEvidence", evidence.isNotEmpty() && Exam.matches(q, evidence.toString()))
                    put("unsourced", scenes.values.count { it.kaynakYok }); put("scenes", scenes.size)
                    put("firstTokenMs", speed?.firstTokenMs); put("firstSceneMs", firstScene); put("totalMs", System.currentTimeMillis() - t0)
                    put("chars", speed?.chars); put("modelCalls", speed?.calls)
                    put("answer", answer.take(700)); put("raw", raw.take(1500))
                })
            }
        } finally {
            engine.close()
            lib.kiwix.close()
        }
    }
}
