package io.github.ahmetdurmus1218.jarvis.desktop.measure

import io.github.ahmetdurmus1218.jarvis.core.knowledge.BelgeAraTool
import io.github.ahmetdurmus1218.jarvis.core.knowledge.WikiAraTool
import io.github.ahmetdurmus1218.jarvis.core.knowledge.WikiHit
import io.github.ahmetdurmus1218.jarvis.core.knowledge.ZimBackend
import io.github.ahmetdurmus1218.jarvis.core.knowledge.Wikipedia
import io.github.ahmetdurmus1218.jarvis.core.router.Route
import io.github.ahmetdurmus1218.jarvis.core.router.Router
import io.github.ahmetdurmus1218.jarvis.core.text.HtmlText
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assume.assumeTrue
import java.io.File
import kotlin.test.Test

/** "retrieval": whether the answer is in what the search hands to the brain (minutes, no brain). "record": keeps it for work elsewhere. */
class MeasureSearchTest {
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
     * Keeps what the real encyclopedia gives for every look-up question (the searches, and the pages they lead to), so the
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
            val real = lib.kiwix
            val listening = object : ZimBackend {
                override fun isReady() = real.isReady()
                override suspend fun titleSearch(query: String, limit: Int) = real.titleSearch(query, limit).also { titles[query] = json(it) }
                override suspend fun fullTextSearch(query: String, limit: Int) = real.fullTextSearch(query, limit).also { bodies[query] = json(it) }
                override suspend fun article(path: String) = real.article(path)?.also { (html, title) ->
                    pages[path] = JsonArray(listOf(JsonPrimitive(title), JsonPrimitive(HtmlText.toText(html).take(150_000))))
                }
            }
            for (q in Exam.questions + Exam.fresh + Exam.lookups) if (Router.route(q.text) is Route.Knowledge) Wikipedia(listening).lookUp(q.text)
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
}
