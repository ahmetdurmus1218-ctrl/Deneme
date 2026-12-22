package io.github.ahmetdurmus1218.jarvis.desktop.measure

import io.github.ahmetdurmus1218.jarvis.core.assistant.Assistant
import io.github.ahmetdurmus1218.jarvis.core.assistant.AssistantEvent
import io.github.ahmetdurmus1218.jarvis.core.assistant.DefaultTools
import io.github.ahmetdurmus1218.jarvis.core.llm.ChatMessage
import io.github.ahmetdurmus1218.jarvis.core.llm.Role
import io.github.ahmetdurmus1218.jarvis.core.memory.InMemoryMemoryStore
import io.github.ahmetdurmus1218.jarvis.core.scene.Reply
import io.github.ahmetdurmus1218.jarvis.core.scene.Sahne
import io.github.ahmetdurmus1218.jarvis.core.scene.SceneJson
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * One long evening with Rick (D143): the same brain answers question after question as the app asks them (the last four
 * exchanges as history, read ahead while the user is quiet), with a stopped answer, a brain that dies while it speaks and a
 * paste far longer than it can hold in between. Records how long each first sentence takes and what the memory does.
 */
class MeasureLongUseTest {
    private val talk = listOf(
        "Merhaba Rick, nasılsın?", "Bugün biraz yorgunum.", "Bana kısa bir fıkra anlat.", "Akşama ne pişirsem?", "Evde patates ve yumurta var.",
        "Peki yanına ne yakışır?", "Teşekkür ederim.", "Sence erken yatmak neden iyidir?", "Yarın için üç maddelik bir plan yap.", "Birincisini biraz aç.",
        "Çocuklara matematiği nasıl sevdirebilirim?", "Buna bir oyun örneği ver.", "Bir teşekkür mesajı yaz.", "Daha kısa olsun.", "240 sayfalık kitabın dörtte birini okudum. Kaç sayfam kaldı?",
        "Yağmurlu havada ne yapılır?", "Bana bir bilmece sor.", "Cevabı ne?", "Koşuya yeni başladım, ne önerirsin?", "Haftada kaç gün yapayım?",
    )

    private class Seen(var firstScene: Long? = null, var total: Long = 0, var kind: String = "none", var said: List<String> = emptyList(), var message: String? = null)

    private fun brain(): ProcessHandle? = ProcessHandle.current().descendants().filter { it.info().command().orElse("").endsWith("llama-server") }.findFirst().orElse(null)

    private fun rssMiB(pid: Long): Long = runCatching {
        File("/proc/$pid/status").readLines().first { it.startsWith("VmRSS") }.filter(Char::isDigit).toLong() / 1024
    }.getOrDefault(-1)

    @Test
    fun longUse() = runBlocking {
        assumeTrue(Measuring.wants("long"))
        val engine = Measuring.engine()
        val memory = InMemoryMemoryStore(System::currentTimeMillis)
        Exam.facts.forEach { memory.add(it) }
        val rick = Assistant(engine, DefaultTools.create(memory), memory, browserOffer = { true }, generalKnowledge = { true })
        val turns = mutableListOf<Pair<String, List<String>>>()
        fun history() = turns.drop(io.github.ahmetdurmus1218.jarvis.core.chat.ChatCompactor.windowStart(turns.map { (q, a) -> q.length + a.sumOf { it.length } })).flatMap { (q, a) ->
            listOf(ChatMessage(Role.USER, rick.inHistory(q)), ChatMessage(Role.ASSISTANT, SceneJson.encodeToString(Reply.serializer(), Reply(a.map { Sahne(it) }))))
        }

        /** [atFirst] runs once, when the first sentence is there; returning false leaves the answer. */
        suspend fun ask(q: String, atFirst: (() -> Boolean)? = null): Seen {
            val s = Seen()
            val t0 = System.currentTimeMillis()
            val said = LinkedHashMap<Int, String>()
            val done = withTimeoutOrNull(5 * 60_000L) {
                runCatching {
                    rick.ask(q, history()).takeWhile { e ->
                        when (e) {
                            is AssistantEvent.SceneReady -> {
                                val first = s.firstScene == null
                                if (first) s.firstScene = System.currentTimeMillis() - t0
                                said[e.index] = e.scene.sahne.ses
                                if (first && atFirst != null && !atFirst()) { s.kind = "stopped"; return@takeWhile false }
                            }
                            is AssistantEvent.Completed -> { s.kind = "answer"; e.reply.scenes.forEachIndexed { i, v -> said[i] = v.sahne.ses } }
                            is AssistantEvent.Quick -> { s.kind = "quick"; said[0] = e.scene.sahne.ses }
                            is AssistantEvent.Offered -> { s.kind = "offer"; said[0] = e.scene.sahne.ses }
                            is AssistantEvent.Failed -> { s.kind = "failed"; s.message = e.message }
                            else -> Unit
                        }
                        true
                    }.collect { }
                }.onFailure { s.kind = "threw"; s.message = it.toString().take(200) }
                true
            }
            if (done == null) s.kind = "timeout"
            s.total = System.currentTimeMillis() - t0
            s.said = said.values.toList()
            return s
        }

        fun record(n: Int, name: String, s: Seen) {
            System.gc()
            val heap = Runtime.getRuntime().let { (it.totalMemory() - it.freeMemory()) / (1 shl 20) }
            Measuring.record(buildJsonObject {
                put("kind", "long"); put("turn", n); put("name", name); put("how", s.kind); put("firstSceneMs", s.firstScene); put("totalMs", s.total)
                put("brainMiB", brain()?.let { rssMiB(it.pid()) }); put("heapMiB", heap); put("threads", Thread.activeCount())
                put("diskMiB", File(Measuring.env("RICK_WORK") ?: "build/measure", "bin").walkTopDown().filter { it.isFile }.sumOf { it.length() } / (1 shl 20))
                s.message?.let { put("message", it) }
                put("said", s.said.joinToString(" ").take(200))
            })
        }

        try {
            val rounds = Measuring.env("RICK_TURNS")?.toInt() ?: 40
            for (n in 1..rounds) {
                val q = talk[(n - 1) % talk.size]
                val s = ask(q)
                if (s.kind == "answer" || s.kind == "quick") turns += q to s.said
                record(n, "talk", s)
                when (n) {
                    // The user presses stop at the first sentence; the next question must not be slower or mixed up.
                    10 -> record(n, "stopped", ask("Bana uzun bir masal anlat.") { false })
                    // The brain dies while nothing is asked, then while it is speaking.
                    20 -> { brain()?.destroyForcibly(); delay(500); record(n, "after a silent crash", ask("Su kaç derecede kaynar?")) }
                    25 -> { var again = true; record(n, "crash while speaking", ask("Gökkuşağı nasıl oluşur, uzunca anlat.") { if (again) { again = false; brain()?.destroyForcibly() }; true }) }
                    26 -> {
                        // The brain dies while it is reading, before any word.
                        val killer = Thread { Thread.sleep(700); brain()?.destroyForcibly() }.apply { start() }
                        record(n, "crash before the first word", ask("Kahve uykuyu neden kaçırır, açıkla.")); killer.join()
                    }
                    30 -> record(n, "a very long paste", ask("Şunu özetle: " + (1..3_000).joinToString(" ") { "Madde $it: toplantıda bütçe, takvim ve görevler konuşuldu." }))
                }
                rick.prime(history())
                delay(1_500) // the user reads
            }
        } finally {
            engine.close()
        }
    }
}
