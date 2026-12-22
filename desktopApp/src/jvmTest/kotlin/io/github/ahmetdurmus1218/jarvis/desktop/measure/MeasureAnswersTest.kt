package io.github.ahmetdurmus1218.jarvis.desktop.measure

import io.github.ahmetdurmus1218.jarvis.core.assistant.Assistant
import io.github.ahmetdurmus1218.jarvis.core.assistant.AssistantEvent
import io.github.ahmetdurmus1218.jarvis.core.assistant.DefaultTools
import io.github.ahmetdurmus1218.jarvis.core.knowledge.BelgeOkuTool
import io.github.ahmetdurmus1218.jarvis.core.memory.InMemoryMemoryStore
import io.github.ahmetdurmus1218.jarvis.core.router.Router
import io.github.ahmetdurmus1218.jarvis.core.scene.VerifiedScene
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assume.assumeTrue
import kotlin.test.Test

/** "answers": the real brain answers every question of the exam, with the same tools and settings as the app. */
class MeasureAnswersTest {
    @Test
    fun answers() = runBlocking {
        assumeTrue(Measuring.wants("answers"))
        val lib = library()
        val engine = Measuring.engine()
        try {
            for (q in Measuring.share(when (Measuring.env("RICK_EXAM")) {
                "fresh" -> Exam.fresh
                "lookups" -> Exam.lookups
                "last" -> Exam.last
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
