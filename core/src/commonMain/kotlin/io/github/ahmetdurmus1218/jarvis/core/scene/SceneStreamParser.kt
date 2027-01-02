package io.github.ahmetdurmus1218.jarvis.core.scene

import io.github.ahmetdurmus1218.jarvis.core.text.Abbreviations
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/**
 * Incremental parser for the scene JSON. Feed it model tokens as they stream; every object inside
 * the top-level "sahneler" array is emitted the moment its closing brace arrives, so TTS can start
 * speaking the first scene while the model is still writing the rest.
 *
 * Text before the first '{' (e.g. a ```json fence) is ignored.
 */
class SceneStreamParser(
    /** Once, with the first sentence of the first scene, while that scene is still being written. */
    private val onOpening: ((String) -> Unit)? = null,
    private val onScene: (Sahne) -> Unit,
) {

    sealed interface Outcome {
        data class Parsed(val reply: Reply) : Outcome
        /** The full text is not valid scene JSON. [scenesEmitted] scenes were already delivered. */
        data class Broken(val raw: String, val scenesEmitted: Int) : Outcome
    }

    private val buf = StringBuilder()
    private var pos = 0
    private var started = false
    private var rootStart = -1
    private var depth = 0
    private var inString = false
    private var escape = false
    private var stringStart = -1
    private var lastDepth1String: String? = null
    private var scenesArrayDepth = -1
    private var sceneStart = -1
    private var emitted = 0

    val scenesEmitted: Int get() = emitted
    val text: String get() = buf.toString()

    fun feed(chunk: String) {
        buf.append(chunk)
        while (pos < buf.length) {
            val c = buf[pos]
            if (!started) {
                if (c == '{') {
                    started = true
                    rootStart = pos
                } else {
                    pos++
                    continue
                }
            }
            if (inString) {
                when {
                    escape -> escape = false
                    c == '\\' -> escape = true
                    c == '"' -> {
                        inString = false
                        if (depth == 1) lastDepth1String = buf.substring(stringStart + 1, pos)
                    }
                }
                pos++
                continue
            }
            when (c) {
                '"' -> {
                    inString = true
                    stringStart = pos
                }
                '{' -> {
                    if (scenesArrayDepth >= 0 && depth == scenesArrayDepth) sceneStart = pos
                    depth++
                }
                '[' -> {
                    if (depth == 1 && lastDepth1String == "sahneler" && scenesArrayDepth < 0) scenesArrayDepth = depth + 1
                    depth++
                }
                '}' -> {
                    depth--
                    if (sceneStart >= 0 && depth == scenesArrayDepth) {
                        emitScene(buf.substring(sceneStart, pos + 1))
                        sceneStart = -1
                    }
                }
                ']' -> {
                    depth--
                    if (scenesArrayDepth >= 0 && depth == scenesArrayDepth - 1) scenesArrayDepth = -2 // closed; never reopen
                }
            }
            pos++
        }
        if (onOpening != null && !opened && emitted == 0 && sceneStart >= 0) findOpening()
    }

    private var opened = false

    /** The first finished sentence of "ses" in the scene being written, when the model has gone on past it. */
    private fun findOpening() {
        val part = buf.substring(sceneStart)
        val at = SES.find(part)?.range?.last?.plus(1) ?: return
        val said = StringBuilder()
        var i = at + 1
        while (i < part.length && part[i] != '"') {
            if (part[i] == '\\') {
                val next = part.getOrNull(i + 1) ?: break
                if (next == 'u') break
                said.append(when (next) { 'n' -> '\n'; 't' -> '\t'; else -> next })
                i += 2
            } else said.append(part[i++])
        }
        val end = OPENING_END.find(Abbreviations.mask(said.toString())) ?: return
        opened = true
        onOpening?.invoke(said.substring(0, end.range.last + 1))
    }

    private fun emitScene(json: String) {
        val sahne = try {
            SceneJson.decodeFromString(Sahne.serializer(), json)
        } catch (_: SerializationException) {
            return
        } catch (_: IllegalArgumentException) {
            return
        }
        if (sahne.ses.isBlank() && sahne.gorsel == null) return
        emitted++
        onScene(sahne)
    }

    fun finish(): Outcome {
        val raw = buf.toString()
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start < 0 || end <= start) return broken(raw)
        val candidate = raw.substring(start, end + 1)
        return try {
            val obj: JsonObject = SceneJson.parseToJsonElement(candidate).jsonObject
            if (!obj.containsKey("sahneler")) return broken(raw)
            Outcome.Parsed(SceneJson.decodeFromJsonElement(Reply.serializer(), obj))
        } catch (_: SerializationException) {
            broken(raw)
        } catch (_: IllegalArgumentException) {
            broken(raw)
        }
    }

    /** A tool call is no answer; anything else is read out of the text if a sentence is there. */
    private fun broken(raw: String): Outcome =
        (if ("arac_cagrilari" in raw && emitted == 0 && !raw.contains("\"ses\"")) null else salvage(raw))?.let { Outcome.Parsed(it) } ?: Outcome.Broken(raw, emitted)

    companion object {
        private val SES = Regex("\"ses\"\\s*:\\s*(?=\")")
        /** A sentence of some length that is followed by more words; a number's dot is not its end. */
        private val OPENING_END = Regex("^.{11,}?(?:[!?…]|(?<![0-9])\\.)(?=\\s+\\S)")
        private val GORSEL = Regex("\"gorsel\"\\s*:\\s*(?=\\{)")
        private val DETAY = Regex("\"detay\"\\s*:\\s*(?=\")")
        private val KAYNAKLAR = Regex("\"kaynaklar\"\\s*:\\s*(?=\\[)")

        /**
         * The reply in a text whose braces do not add up (D143): one answer in five of Gemma 4 E4B left the scene or its
         * list open before "detay". Everything it wanted to say is there, so it is read out as written; asking again cost
         * a second answer's time and brought back apologies about JSON. Null when no sentence is complete.
         */
        fun salvage(raw: String): Reply? {
            val starts = SES.findAll(raw).map { it.range.last + 1 }.toList()
            val scenes = starts.mapIndexedNotNull { i, at ->
                val (ses, end) = stringAt(raw, at) ?: return@mapIndexedNotNull null
                if (ses.isBlank()) return@mapIndexedNotNull null
                val limit = starts.getOrNull(i + 1) ?: raw.length
                val gorsel = GORSEL.find(raw, end)?.takeIf { it.range.last < limit }?.let { blockAt(raw, it.range.last + 1) }
                    ?.let { runCatching { SceneJson.decodeFromString(Gorsel.serializer(), it) }.getOrNull() }
                Sahne(ses, gorsel)
            }
            if (scenes.isEmpty()) return null
            val detail = DETAY.findAll(raw).lastOrNull()?.let { m ->
                // Cut off by the length limit: up to its last whole sentence.
                stringAt(raw, m.range.last + 1)?.first ?: stringAt(raw + "\"", m.range.last + 1)?.first?.let { cut -> cut.take(cut.indexOfLast { it in ".!?\n" } + 1) }
            }?.ifBlank { null }
            val sources = KAYNAKLAR.findAll(raw).lastOrNull()?.let { blockAt(raw, it.range.last + 1) }
                ?.let { runCatching { SceneJson.decodeFromString(kotlinx.serialization.builtins.ListSerializer(Kaynak.serializer()), it) }.getOrNull() }
            return Reply(scenes, detail, sources.orEmpty())
        }

        /** What follows a quote that really ends a string: the end, a closing brace, or the next field of a reply. */
        private val AFTER_STRING = Regex("\\s*(?:$|[}\\]]|,\\s*(?:\\{|\"(?:ses|gorsel|detay|kaynaklar|tip|sahneler|baslik|dusun)\"\\s*:))")

        /**
         * The string that opens at [at] and the index after it; null when it does not close. A quote inside it that the brain
         * forgot to escape (a message written as "Merhaba ...") is part of the text, not its end: the message was lost (D143).
         */
        private fun stringAt(raw: String, at: Int): Pair<String, Int>? {
            val json = StringBuilder("\"")
            var i = at + 1
            while (i < raw.length) {
                val c = raw[i]
                when {
                    c == '\\' && i + 1 < raw.length -> { json.append(c).append(raw[i + 1]); i++ }
                    c == '"' && AFTER_STRING.matchesAt(raw, i + 1) -> {
                        val text = runCatching { SceneJson.decodeFromString(kotlinx.serialization.serializer<String>(), json.append('"').toString()) }.getOrNull() ?: return null
                        return text to i + 1
                    }
                    c == '"' -> json.append("\\\"")
                    c == '\n' -> json.append("\\n")
                    c == '\t' -> json.append(' ')
                    c >= ' ' -> json.append(c)
                }
                i++
            }
            return null
        }

        /** The object or list that opens at [at], when it closes. */
        private fun blockAt(raw: String, at: Int): String? {
            var depth = 0
            var i = at
            while (i < raw.length) {
                when (raw[i]) {
                    '"' -> { i++; while (i < raw.length && raw[i] != '"') i += if (raw[i] == '\\') 2 else 1 }
                    '{', '[' -> depth++
                    '}', ']' -> if (--depth == 0) return raw.substring(at, i + 1)
                }
                i++
            }
            return null
        }

        /** Fallback when the JSON stays broken: show the plain text as a single scene. */
        fun plainTextScene(raw: String): Sahne {
            val cleaned = raw
                .replace(Regex("```[a-zA-Z]*"), "")
                .replace(Regex("[{}\\[\\]\"]"), " ")
                .replace(Regex("\\b(sahneler|ses|gorsel|detay|kaynaklar|tip)\\s*:"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            return Sahne(ses = cleaned.ifEmpty { "Bir sorun oluştu, cevabı okuyamadım." })
        }
    }
}
