package io.github.ahmetdurmus1218.jarvis.core.notes

/**
 * Broken links in a folder of notes, found on the device without the language model: the rule is exact,
 * so the scan is the answer. Read-only: only the notes' text and the folder's file names are looked at.
 *
 * Handles Markdown links `[a](b.md)`, images `![a](b.png)`, wiki links `[[b]]`, `[[b|ad]]`, `[[b#başlık]]`,
 * relative paths (`../x.md`), encoded spaces (`%20`), `#bölüm` endings; skips web links and code.
 */
object NoteScan {
    enum class Why(val label: String) {
        MISSING("dosya yok"),
        IMAGE("resim yok"),
        CASE("yalnız büyük/küçük harf farklı"),
        OUTSIDE("seçilen klasörün dışını gösteriyor, bakamadım"),
    }

    data class Broken(val file: String, val line: Int, val target: String, val why: Why)

    private val NOTE = Regex("\\.(md|markdown|txt)$", RegexOption.IGNORE_CASE)
    private val IMAGE = Regex("\\.(png|jpe?g|gif|webp|svg|bmp|heic)$", RegexOption.IGNORE_CASE)
    private val MD = Regex("""(!?)\[[^\]\n]*]\(\s*<?([^)\s>]+)>?(?:\s+"[^"]*")?\s*\)""")
    private val WIKI = Regex("""(!?)\[\[([^\]|#\n]+)(?:#[^\]|\n]*)?(?:\|[^\]\n]*)?]]""")
    private val EXTERNAL = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:")
    private val INLINE_CODE = Regex("`[^`\n]*`")

    fun isNote(path: String): Boolean = NOTE.containsMatchIn(path)

    /**
     * [notes]: path (relative to the folder, with "/") to text; [all]: every file's path in the folder,
     * notes and pictures alike, so a link to a picture that exists is not reported.
     */
    fun brokenLinks(notes: Map<String, String>, all: Set<String> = notes.keys): List<Broken> {
        val lower = all.associateBy { it.lowercase() }
        val wikiNames = HashSet<String>().apply {
            for (p in all) {
                val l = p.lowercase()
                add(l); add(base(l)); add(base(l).substringBeforeLast('.'))
                add(l.substringBeforeLast('.'))
            }
        }
        val out = ArrayList<Broken>()
        for ((path, text) in notes) {
            var fenced = false
            text.lineSequence().forEachIndexed { i, raw ->
                if (raw.trimStart().startsWith("```") || raw.trimStart().startsWith("~~~")) { fenced = !fenced; return@forEachIndexed }
                if (fenced) return@forEachIndexed
                val line = INLINE_CODE.replace(raw, "")
                for (m in MD.findAll(line)) {
                    val target = m.groupValues[2]
                    if (EXTERNAL.containsMatchIn(target) || target.startsWith("#")) continue
                    val resolved = resolve(path, target)
                    if (resolved == null) {
                        if (decode(target.substringBefore('#').substringBefore('?')).isNotBlank()) out += Broken(path, i + 1, target, Why.OUTSIDE)
                        continue
                    }
                    if (resolved in all) continue
                    val why = when {
                        resolved.lowercase() in lower -> Why.CASE
                        m.groupValues[1] == "!" || IMAGE.containsMatchIn(resolved) -> Why.IMAGE
                        else -> Why.MISSING
                    }
                    out += Broken(path, i + 1, target, why)
                }
                for (m in WIKI.findAll(line)) {
                    val name = m.groupValues[2].trim()
                    if (name.isEmpty()) continue
                    val l = name.lowercase()
                    val rel = resolve(path, name)?.lowercase()
                    if (l in wikiNames || "$l.md" in wikiNames || (rel != null && (rel in wikiNames || "$rel.md" in wikiNames))) continue
                    out += Broken(path, i + 1, "[[$name]]", if (m.groupValues[1] == "!" || IMAGE.containsMatchIn(name)) Why.IMAGE else Why.MISSING)
                }
            }
        }
        return out.sortedWith(compareBy({ it.file }, { it.line }))
    }

    /** "a/b.md" + "../c.md" → "c.md"; null when the link leaves the folder or is empty. */
    fun resolve(from: String, target: String): String? {
        val t = decode(target.substringBefore('#').substringBefore('?'))
        if (t.isBlank()) return null
        val parts = ArrayList<String>()
        if (!t.startsWith("/")) from.split('/').dropLast(1).filter { it.isNotEmpty() }.forEach { parts += it }
        for (seg in t.trimStart('/').split('/')) {
            when (seg) {
                "", "." -> {}
                ".." -> { if (parts.isEmpty()) return null; parts.removeAt(parts.lastIndex) }
                else -> parts += seg
            }
        }
        return parts.joinToString("/").ifEmpty { null }
    }

    /** %XX sequences as UTF-8 ("yeni%20not" → "yeni not"); anything malformed stays as it is. */
    fun decode(s: String): String {
        if ('%' !in s) return s
        val bytes = ArrayList<Byte>()
        val sb = StringBuilder()
        fun flush() { if (bytes.isNotEmpty()) { sb.append(bytes.toByteArray().decodeToString()); bytes.clear() } }
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '%' && i + 2 <= s.lastIndex) {
                val v = s.substring(i + 1, i + 3).toIntOrNull(16)
                if (v != null) { bytes += v.toByte(); i += 3; continue }
            }
            flush()
            sb.append(c)
            i++
        }
        flush()
        return sb.toString()
    }

    private fun base(p: String) = p.substringAfterLast('/')

    /** What Rick says: the count, then one line per broken link (the first [max]). */
    fun answer(found: List<Broken>, notes: Int, max: Int = 30): String {
        if (found.isEmpty()) return "$notes notta kırık bağlantı bulamadım."
        val lines = found.take(max).joinToString("\n") { "• ${it.file}, satır ${it.line}: ${it.target} (${it.why.label})" }
        val more = if (found.size > max) "\n… ve ${found.size - max} tane daha." else ""
        return "$notes notta ${found.size} kırık bağlantı buldum:\n$lines$more"
    }
}
