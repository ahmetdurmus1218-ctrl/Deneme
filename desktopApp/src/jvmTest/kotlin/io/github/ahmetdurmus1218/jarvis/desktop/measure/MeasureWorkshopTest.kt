package io.github.ahmetdurmus1218.jarvis.desktop.measure

import io.github.ahmetdurmus1218.jarvis.core.workshop.BoxRunner
import io.github.ahmetdurmus1218.jarvis.core.workshop.CodeLanguage
import io.github.ahmetdurmus1218.jarvis.core.workshop.FileBlocks
import io.github.ahmetdurmus1218.jarvis.core.workshop.Stage
import io.github.ahmetdurmus1218.jarvis.core.workshop.WorkshopAgent
import io.github.ahmetdurmus1218.jarvis.core.workshop.WorkshopBox
import io.github.ahmetdurmus1218.jarvis.core.workshop.WorkshopProject
import io.github.ahmetdurmus1218.jarvis.desktop.workshop.BoxServer
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assume.assumeTrue
import java.io.File
import java.util.Base64
import kotlin.test.Test

/** Everyday requests made by the Workshop's own loop: how many end up ready, and what stops the others. */
class MeasureWorkshopTest {
    private val requests = listOf(
        // The seven of D138, word for word the same kind of everyday request.
        "yilan" to "Bana bir yılan oyunu yap",
        "zar" to "Zar atma programı yap, iki zar atsın ve toplamı göstersin",
        "vki" to "Boy ve kilo girince vücut kitle indeksimi hesaplayan bir program yap",
        "sifre" to "Güçlü şifre üreten bir program yap",
        "tkm" to "Taş kağıt makas oyunu yap",
        "gider" to "Harcamalarımı yazıp toplamını görebileceğim bir gider takip programı yap",
        "su" to "Günde kaç bardak su içtiğimi sayan bir program yap",
        // Five more kinds.
        "xox" to "İki kişilik XOX oyunu yap",
        "geri" to "Dakika girince geri sayan bir sayaç yap",
        "liste" to "Alışveriş listesi programı yap, aldıklarımı işaretleyeyim",
        "kelime" to "Adam asmaca oyunu yap",
        "bahsis" to "Hesabı kişi sayısına bölen, bahşiş de ekleyen bir hesap makinesi yap",
    )

    @Test
    fun everydayRequests() = runBlocking {
        assumeTrue(Measuring.wants("workshop"))
        val work = File(Measuring.env("RICK_WORK") ?: "build/measure").apply { mkdirs() }
        val rounds = (Measuring.env("RICK_ROUNDS") ?: "3").toInt()
        val limitMs = (Measuring.env("RICK_MINUTES") ?: "80").toLong() * 60_000
        val server = BoxServer()
        val box = ChromiumBox(server)
        val engine = Measuring.engine()
        try {
            for ((name, request) in Measuring.share(requests)) {
                val t0 = System.currentTimeMillis()
                var last: WorkshopProject? = null
                val agent = WorkshopAgent(engine, BoxRunner(box), save = { last = it }, now = System::currentTimeMillis, maxRounds = rounds)
                // An error of the engine is a result too: this program is not ready, the next one still gets its turn.
                var error: String? = null
                val p = runCatching { withTimeoutOrNull(limitMs) { agent.run(agent.start(name, request)) } }
                    .onFailure { error = it.message ?: it::class.simpleName }.getOrNull() ?: last ?: agent.start(name, request)
                val minutes = (System.currentTimeMillis() - t0) / 60_000.0
                Measuring.record(buildJsonObject {
                    put("kind", "workshop"); put("name", name); put("ready", p.stage == Stage.READY); put("stage", p.stage.name)
                    put("error", error?.take(300)); put("rounds", p.round); put("minutes", "%.1f".format(java.util.Locale.ROOT, minutes))
                    put("summary", p.report?.summary().orEmpty())
                    put("history", buildJsonArray { p.versions.forEach { add(JsonPrimitive(it.report?.summary().orEmpty())) } })
                    put("problems", buildJsonArray { p.report?.problems().orEmpty().take(6).forEach { add(JsonPrimitive(it.take(400))) } })
                })
                Measuring.note("=== STEPS $name\n" + p.steps.joinToString("\n") { it.text })
                p.versions.forEach { v ->
                    Measuring.note("=== VERSION $name ${v.number}: ${v.report?.summary()}\n" + v.report?.problems().orEmpty().joinToString("\n") { "- $it" })
                    Measuring.note("=== CODE $name ${v.number}\n" + v.files.filter { it.path.endsWith(".js") || it.path.endsWith(".html") }.joinToString("\n") { "--- ${it.path}\n${it.text}" })
                }
                Measuring.note("=== FILES $name\n" + FileBlocks.render(p.files) + "\n=== END FILES $name")
                if (p.files.isNotEmpty()) {
                    val shot = File(work, "$name.jpg")
                    if (box.picture(WorkshopBox.page(p, WorkshopBox.Mode.USE, BoxRunner.newNonce()), WorkshopBox.csp(p.language), shot)) {
                        Measuring.note("=== IMG $name\n" + Base64.getEncoder().encodeToString(shot.readBytes()) + "\n=== END IMG $name")
                    }
                }
            }
        } finally {
            engine.close()
            box.shutDown()
            server.close()
        }
    }

    /** Programs a measurement left in RICK_REPLAY (its notes.txt), read and run again with today's rules; no brain needed. */
    @Test
    fun replay() = runBlocking {
        assumeTrue(Measuring.wants("replay"))
        val notes = File(Measuring.env("RICK_REPLAY")!!).readText()
        val server = BoxServer()
        val box = ChromiumBox(server)
        try {
            for (m in Regex("=== FILES (\\w+)\n(.*?)\n=== END FILES", RegexOption.DOT_MATCHES_ALL).findAll(notes)) {
                val files = FileBlocks.standalone(FileBlocks.parse(m.groupValues[2], CodeLanguage.WEB), "tests.js")
                val r = BoxRunner(box).run(WorkshopProject(m.groupValues[1], "", "", CodeLanguage.WEB, files))
                Measuring.note("REPLAY ${m.groupValues[1]}: ${r.summary()}\n" + r.problems().joinToString("\n") { "- ${it.take(300)}" })
            }
        } finally {
            box.shutDown()
            server.close()
        }
    }
}
