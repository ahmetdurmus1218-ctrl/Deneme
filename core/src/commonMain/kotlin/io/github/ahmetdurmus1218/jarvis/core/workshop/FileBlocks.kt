package io.github.ahmetdurmus1218.jarvis.core.workshop

/**
 * Files out of a model's answer. The prompt asks for
 *
 *     <<<FILE index.html>>>
 *     ...
 *     <<<END>>>
 *
 * (markers a program never contains), and small models that answer with Markdown fences instead
 * ("```html index.html" or a "index.html" line before a fence) are understood too. Paths are checked:
 * plain relative names with an allowed extension, no "..", no absolute paths, size limits.
 */
object FileBlocks {
    const val MAX_FILES = 30
    const val MAX_FILE_CHARS = 200_000

    // "FILE" is optional: Gemma 4 E4B wrote "<<<index.html>>>" for every file in two of seven real runs, and the
    // whole program was thrown away as "the model wrote no files". The name must still be a path with an extension.
    private val opening = Regex("""<<<\s*(?:FILE\s+)?([^<>\n]+?\.[A-Za-z0-9]{1,5})\s*>>>[ \t]*\r?\n""")
    private val ending = Regex("""\r?\n?<<<\s*END\s*>>>""")
    private val fence = Regex("""```[ \t]*([A-Za-z0-9+#-]*)[ \t]*([^\n`]*)\r?\n(.*?)\r?\n```""", RegexOption.DOT_MATCHES_ALL)
    private val pathOk = Regex("""^[A-Za-z0-9_][A-Za-z0-9_\-]*(/[A-Za-z0-9_][A-Za-z0-9_.\-]*)*\.[A-Za-z0-9]{1,5}$""")

    fun allowedExtensions(language: CodeLanguage): Set<String> = when (language) {
        CodeLanguage.WEB -> setOf("html", "css", "js", "mjs", "json", "txt", "md", "svg", "csv")
        CodeLanguage.PYTHON -> setOf("py", "json", "txt", "md", "csv")
    }

    /** A safe relative path, or null. */
    fun cleanPath(raw: String, language: CodeLanguage): String? {
        val p = raw.trim().trim('`', '"', '\'', '*', ':').removePrefix("./").replace('\\', '/')
        if (p.isEmpty() || p.length > 80 || ".." in p || p.startsWith("/")) return null
        if (!pathOk.matches(p)) return null
        val ext = p.substringAfterLast('.').lowercase()
        return if (ext in allowedExtensions(language)) p else null
    }

    fun parse(answer: String, language: CodeLanguage): List<CodeFile> {
        val out = LinkedHashMap<String, String>()
        // A block ends at its END marker or where the next file starts: Gemma 4 12B wrote four files with a single
        // END after the last one, and the whole program landed in index.html. A last block with no END was cut off
        // (the answer ran out) and is left out rather than written over a good file.
        val opens = opening.findAll(answer).toList()
        for ((i, m) in opens.withIndex()) {
            val start = m.range.last + 1
            val next = opens.getOrNull(i + 1)?.range?.first ?: answer.length
            val end = ending.find(answer, start)?.takeIf { it.range.first < next }
            val body = when {
                end != null -> answer.substring(start, end.range.first)
                i + 1 < opens.size -> answer.substring(start, next)
                else -> continue
            }
            val path = cleanPath(m.groupValues[1], language) ?: continue
            out[path] = body.trimEnd('\r', '\n')
        }
        if (out.isEmpty()) {
            // Markdown fences: the name on the fence line, or on the line right before it.
            for (m in fence.findAll(answer)) {
                val before = answer.substring(0, m.range.first).trimEnd().substringAfterLast('\n')
                val name = listOf(m.groupValues[2], before.replace(Regex("^[#*\\s`-]+|[:*`\\s]+$"), ""), m.groupValues[1])
                    .firstNotNullOfOrNull { cleanPath(it, language) }
                    ?: defaultName(m.groupValues[1], language, out.keys)
                    ?: continue
                out[name] = m.groupValues[3]
            }
        }
        return out.entries.take(MAX_FILES).map { (p, t) -> CodeFile(p, tidy(p, t).take(MAX_FILE_CHARS)) }
    }

    private val fenceLine = Regex("""^\s*```[\w+#.-]*\s*$""")
    private val scriptOpen = Regex("""(?i)^\s*<script\b[^>]*>\s*$""")
    private val scriptClose = Regex("""(?i)^\s*</script\s*>\s*$""")
    private val styleOpen = Regex("""(?i)^\s*<style\b[^>]*>\s*$""")
    private val styleClose = Regex("""(?i)^\s*</style\s*>\s*$""")

    /**
     * Wrappers small models put around a file's real content: a Markdown fence inside the file block, or a
     * <script>/<style> tag around a .js/.css file (a stray "</script>" at the end of app.js broke a whole game in
     * a real run). They are never valid in that file, so they are taken off before anything runs.
     */
    fun tidy(path: String, text: String): String {
        val lines = text.replace("\r\n", "\n").split('\n').toMutableList()
        fun trimEnds(drop: (String) -> Boolean, first: Boolean = true, last: Boolean = true) {
            while (lines.isNotEmpty() && lines.first().isBlank()) lines.removeAt(0)
            while (lines.isNotEmpty() && lines.last().isBlank()) lines.removeAt(lines.size - 1)
            if (first && lines.isNotEmpty() && drop(lines.first())) lines.removeAt(0)
            if (last && lines.isNotEmpty() && drop(lines.last())) lines.removeAt(lines.size - 1)
        }
        trimEnds({ fenceLine.matches(it) })
        val ext = path.substringAfterLast('.').lowercase()
        if (ext == "js" || ext == "mjs") { trimEnds({ scriptOpen.matches(it) }, last = false); trimEnds({ scriptClose.matches(it) }, first = false) }
        if (ext == "css") { trimEnds({ styleOpen.matches(it) }, last = false); trimEnds({ styleClose.matches(it) }, first = false) }
        val out = lines.joinToString("\n")
        return if (text.endsWith("\n") && out.isNotEmpty()) out + "\n" else out
    }

    /** A fence with only a language: the usual file name for it, if not taken yet. */
    private fun defaultName(lang: String, language: CodeLanguage, taken: Set<String>): String? {
        val name = when (lang.lowercase()) {
            "html" -> "index.html"
            "css" -> "style.css"
            "js", "javascript" -> if ("app.js" in taken) "tests.js" else "app.js"
            "python", "py" -> if (language == CodeLanguage.PYTHON && "main.py" in taken) "tests.py" else "main.py"
            else -> null
        } ?: return null
        return name.takeIf { it !in taken && cleanPath(it, language) != null }
    }

    /** New files replace old ones of the same name; a file whose new text is "DELETE" is removed. */
    fun merge(old: List<CodeFile>, new: List<CodeFile>): List<CodeFile> {
        val m = LinkedHashMap<String, String>()
        old.forEach { m[it.path] = it.text }
        new.forEach { if (it.text.trim() == "DELETE") m.remove(it.path) else m[it.path] = it.text }
        return m.entries.take(MAX_FILES).map { CodeFile(it.key, it.value) }
    }

    /** The files as the model reads them (same markers it writes). */
    fun render(files: List<CodeFile>): String = files.joinToString("\n") { "<<<FILE ${it.path}>>>\n${it.text}\n<<<END>>>" }
}
