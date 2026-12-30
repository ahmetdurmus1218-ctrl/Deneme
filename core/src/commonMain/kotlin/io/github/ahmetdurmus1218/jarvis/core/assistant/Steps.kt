package io.github.ahmetdurmus1218.jarvis.core.assistant

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** One line of "what Rick is doing" while the answer is not there yet (D155). [key]: a later step with it takes its place. */
data class WorkStep(val key: String, val text: String, val state: State) {
    enum class State { WAITING, RUNNING, DONE, FAILED }
}

/** What really happens, in words: no step is shown that is not taken, no number that was not counted. */
object Steps {
    const val READ = "oku"
    const val THINK = "dusun"
    const val WRITE = "yaz"
    const val CHECK = "kontrol"

    fun searching(tools: List<String>) = tools.map { WorkStep(it, running(it), WorkStep.State.RUNNING) }
    fun writing() = WorkStep(WRITE, "Cevabı yazıyorum…", WorkStep.State.RUNNING)
    fun willCheck() = WorkStep(CHECK, "Sayıları kaynakla karşılaştıracağım", WorkStep.State.WAITING)

    private fun running(tool: String): String = when (tool) {
        "wiki_ara" -> "Vikipedi'de arıyorum…"
        "wiki_oku" -> "Sayfayı okuyorum…"
        "belge_ara", "belge_oku" -> "Belgelerinize bakıyorum…"
        "hesapla" -> "Hesaplıyorum…"
        "birim_cevir" -> "Birimi çeviriyorum…"
        "web_wikipedia" -> "İnternetteki sayfayı okuyorum…"
        "hafiza_listele" -> "Hafızama bakıyorum…"
        else -> "Bir araca bakıyorum…"
    }

    /** The finished step of a tool, from what it really gave back. */
    fun done(name: String, input: String, output: String, ok: Boolean): List<WorkStep> {
        val body = runCatching { Json.parseToJsonElement(output.substring(output.indexOf('{').coerceAtLeast(0), output.lastIndexOf('}') + 1)).jsonObject }.getOrNull()
        val found = (body?.get("sonuclar") as? JsonArray)?.mapNotNull { (it as? JsonObject)?.get("baslik")?.let { t -> runCatching { t.jsonPrimitive.content }.getOrNull() } }.orEmpty()
        val state = WorkStep.State.DONE
        return when (name) {
            "wiki_ara" -> listOfNotNull(
                WorkStep(name, if (!ok || found.isEmpty()) "Vikipedi'de aradım · bulamadım" else "Vikipedi'de aradım · ${found.size} sayfa buldum", state),
                ((body?.get("ilk_makale") as? JsonObject)?.get("baslik"))?.let { WorkStep(READ, "\"${it.jsonPrimitive.content}\" sayfasını okudum", state) },
            )
            "wiki_oku" -> listOf(WorkStep(name + input, body?.get("baslik")?.let { "\"${it.jsonPrimitive.content}\" sayfasını okudum" } ?: "Sayfayı okudum", state))
            "belge_ara", "belge_oku" -> listOf(WorkStep(name, if (!ok || found.isEmpty()) "Belgelerinize baktım · ilgili bir şey yok" else "Belgelerinize baktım · ${found.distinct().size} belgede buldum", state))
            "hesapla" -> listOf(WorkStep(name + input, if (ok) "Hesapladım" else "Hesaplayamadım", state))
            "birim_cevir" -> listOf(WorkStep(name + input, "Birimi çevirdim", state))
            "web_wikipedia" -> listOf(WorkStep(name, "İnternetteki sayfayı okudum", state))
            "hafiza_listele" -> listOf(WorkStep(name, "Hafızama baktım", state))
            else -> emptyList()
        }
    }

    /** [new] over [old]: the same key is replaced where it stands, a new one goes before the waiting ones. */
    fun merge(old: List<WorkStep>, new: List<WorkStep>): List<WorkStep> {
        var out = old
        for (s in new) {
            val at = out.indexOfFirst { it.key == s.key }
            out = if (at >= 0) out.toMutableList().also { it[at] = s } else {
                val waits = out.indexOfFirst { it.state == WorkStep.State.WAITING }
                if (waits < 0 || s.state == WorkStep.State.WAITING) out + s else out.toMutableList().also { it.add(waits, s) }
            }
        }
        // A later step under way ends the one before it: a tool that gave nothing to say does not run for ever.
        val last = out.indexOfLast { it.state == WorkStep.State.RUNNING }
        return out.mapIndexed { i, s -> if (i < last && s.state == WorkStep.State.RUNNING && s.key !in new.map { it.key }) s.copy(text = s.text.trimEnd('…'), state = WorkStep.State.DONE) else s }
    }

    /** The answer could not be made: the step under way is the one that failed. */
    fun failed(steps: List<WorkStep>): List<WorkStep> {
        val at = steps.indexOfLast { it.state == WorkStep.State.RUNNING }
        return steps.filterIndexed { i, s -> i == at || s.state != WorkStep.State.WAITING }.map { if (it.state == WorkStep.State.RUNNING) it.copy(text = it.text.trimEnd('…'), state = WorkStep.State.FAILED) else it }
    }
}
