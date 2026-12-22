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
        var out = lines.joinToString("\n")
        if (ext == "js" || ext == "mjs" || ext == "html") out = declaredMember.replace(out, "$1$2")
        if (ext == "js" || ext == "mjs") out = plainSymbolSets(betweenMembers(unassignedObject.replace(out, "$1 = {")))
        if (path == "tests.js") out = plainHelpers(withoutOwnRunner(out))
        return if (text.endsWith("\n") && out.isNotEmpty()) out + "\n" else out
    }

    // "const window.app = {" (E4B, a password maker, D143): never valid JavaScript, the program did not even start, and
    // six repair rounds kept the line. Without the keyword it is what was meant.
    private val declaredMember = Regex("""(?m)^([ \t]*)(?:const|let|var)[ \t]+((?:window|globalThis|self|document)\.[\w$.]+[ \t]*=(?!=))""")

    // "window.app {": the same brain left the "=" out in two of a snake game's rewrites, each a lost round.
    private val unassignedObject = Regex("""(?m)^([ \t]*(?:window|globalThis)\.[\w$]+)[ \t]*\{(?=[ \t]*$)""")

    private val objectOpen = Regex("""^(?:(?:const|let|var)\s+)?[\w$.]+\s*=\s*\{\s*$""")
    private val memberStart = Regex("""^(?:async\s+)?[\w$]+\s*[:(]""")

    /**
     * What stands between two members of an object is a comma: "render: function() { ... };" in window.app = { ... } is
     * never valid, and E4B kept that one semicolon of a shopping list through five repair rounds (D143). Only lines at the
     * depth of the object's own members are touched.
     */
    fun betweenMembers(js: String): String {
        if ("= {" !in js && "={" !in js) return js
        val lines = js.split('\n').toMutableList()
        var i = 0
        while (i < lines.size) {
            if (!objectOpen.matches(lines[i])) { i++; continue }
            val end = (i + 1 until lines.size).firstOrNull { lines[it].startsWith("}") } ?: break
            val first = (i + 1 until end).firstOrNull { lines[it].isNotBlank() && memberStart.containsMatchIn(lines[it].trim()) }
            val indent = first?.let { lines[it].takeWhile { c -> c == ' ' || c == '\t' } }.orEmpty()
            if (indent.isNotEmpty()) for (n in first!! until end) {
                val line = lines[n].trimEnd()
                if (line == "$indent};") lines[n] = "$indent},"
                if (line == "$indent}") {
                    val next = (n + 1 until end).map { lines[it] }.firstOrNull { it.isNotBlank() && !it.trim().startsWith("//") && !it.trim().startsWith("/*") && !it.trim().startsWith("*") }
                    if (next != null && next.startsWith(indent) && memberStart.containsMatchIn(next.removePrefix(indent))) lines[n] = "$indent},"
                }
            }
            i = end + 1
        }
        return lines.joinToString("\n")
    }

    private val symbolSet = Regex("""\[(?:\\.|[^\]\\\n])*\]""")
    private val symbolRange = Regex("""(?<!\\)([^\w\s\\\[])-([^\w\s\\\]~]|_)""")

    /**
     * /[!@#$%^&*()-_=+]/ means more than its symbols: ")-_" is a range that holds every digit and capital letter, so a right
     * password maker failed its own test for six rounds (D143). In a list of symbols the hyphen is meant as itself.
     */
    fun plainSymbolSets(js: String): String = symbolSet.replace(js) { set ->
        if ("!@#" !in set.value) set.value
        else symbolRange.replace(set.value) { r ->
            val (a, b) = r.destructured
            val holds = { c: Char -> a[0] < c && c < b[0] }
            if (holds('5') || holds('M') || holds('m')) "$a\\-$b" else r.value
        }
    }

    private val testStart = Regex("""^(?:test|it)\(\s*(["'`])((?:\\.|(?!\1).)*)\1""")
    private val testEnd = Regex("""\}\s*\)\s*;?\s*$""")

    /** The top-level tests of a file by name, or null when it holds anything else (a helper they may share). */
    private fun testBlocks(js: String): Map<String, String>? {
        val lines = js.split('\n')
        val out = LinkedHashMap<String, String>()
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val name = testStart.find(line)?.groupValues?.get(2)
            if (name == null) { if (line.isBlank() || line.startsWith("//")) { i++; continue } else return null }
            val end = if (testEnd.containsMatchIn(line)) i else (i + 1 until lines.size).firstOrNull { lines[it].startsWith("}") } ?: return null
            if (!testEnd.containsMatchIn(lines[end])) return null
            out[name] = lines.subList(i, end + 1).joinToString("\n")
            i = end + 1
        }
        return out
    }

    /**
     * A repair that sends back only the test it worked on keeps the others: E4B shortened a suite of five tests to that one,
     * and the program was then checked by it alone (D143). A failing test comes back too, unless a new one took its place.
     */
    fun keepTests(before: String, after: String, passed: Set<String>): String {
        val old = testBlocks(before) ?: return after
        val now = after.split('\n').mapNotNull { testStart.find(it.trim())?.groupValues?.get(2) }.toSet()
        if (now.isEmpty()) return after
        val renamed = now.any { it !in old }
        val lost = old.filterKeys { it !in now && (it in passed || !renamed) }.values
        return if (lost.isEmpty()) after else after.trimEnd() + "\n\n" + lost.joinToString("\n\n") + "\n"
    }

    private const val PICKED = """\$\(\s*("[^"\n]*"|'[^'\n]*'|`[^`\n]*`)\s*\)"""
    private val pickedSet = Regex(PICKED + """\.(?:val|type|fill)\(\s*(?=[^)\s])""")
    private val pickedVal = Regex(PICKED + """\.val\(\s*\)""")
    private val pickedText = Regex(PICKED + """\.text\(\s*\)""")
    private val pickedChecked = Regex(PICKED + """\.prop\(\s*['"]checked['"]\s*,\s*""")
    private val pickedClass = Regex(PICKED + """\.hasClass\(""")

    /**
     * Rick's own helpers written the jQuery way in a test: $('#boy').val('1.75') is type('#boy', '1.75'). E4B wrote
     * the whole suite of a body-mass calculator like that; the calculator was right and never got ready (D143).
     */
    fun plainHelpers(js: String): String = js
        .replace(pickedVal, "val($1)").replace(pickedText, "text($1)")
        .replace(pickedSet, "type($1, ").replace(pickedChecked, "setChecked($1, ")
        .replace(pickedClass, "\\$($1).classList.contains(")

    private val ownDollar = Regex("""(?:const|let|var|function)\s+\$\s*(?:=|\()|window\.\$\s*=""")
    private val dollarReady = Regex("""(?<![\w$.])\$\(\s*(?:document\s*\)\s*\.ready\(\s*)?(?=(?:async\s+)?(?:function\b|\(\s*\)\s*=>))""")
    private val dollarAll = Regex("""(?<![\w$.])\$\$\(""")
    private val dollarOne = Regex("""(?<![\w$.])\$\((?=\s*["'`])""")

    /**
     * The program without Rick's test helpers (D143). `$('#boy')` is Rick's and exists only in the closed box: a
     * program that used it passed its tests there and would have been dead as an APK. Its page lookups are written
     * out in plain JavaScript; a program with a `$` of its own is left alone.
     */
    fun standalone(files: List<CodeFile>, testFile: String): List<CodeFile> {
        fun code(f: CodeFile) = f.path != testFile && (f.path.endsWith(".js") || f.path.endsWith(".mjs") || f.path.endsWith(".html"))
        return started(if (files.any { code(it) && ownDollar.containsMatchIn(it.text) }) files else files.map { f ->
            if (!code(f) || '$' !in f.text) return@map f
            f.copy(text = f.text
                .replace(dollarReady, "document.addEventListener('DOMContentLoaded', ")
                .replace(dollarAll, "document.querySelectorAll(")
                .replace(dollarOne, "document.querySelector("))
        }, testFile)
    }

    private val appObject = Regex("""(?m)^window\.(app|game)\s*=\s*\{""")
    private val ownInit = Regex("""(?m)^[ \t]+(init|initialize)\s*(?:\(\s*\)\s*\{|:\s*(?:async\s+)?function\s*\w*\s*\(\s*\)|:\s*(?:async\s+)?\(\s*\)\s*=>)""")

    /**
     * A program whose init() nobody calls (D143): the snake's buttons were wired in window.app.init(), the file ended
     * with "window.app = window.app;", and nothing worked in any of its seven versions. The call is added at the end.
     * Any other mention of the name leaves the program as it is.
     */
    private fun started(files: List<CodeFile>, testFile: String): List<CodeFile> {
        val (main, call) = uncalledInit(files, testFile) ?: return files
        if (initOnlyInTests(files, testFile) != null) return files
        val line = "document.readyState === 'loading' ? document.addEventListener('DOMContentLoaded', () => $call) : $call;"
        return files.map { if (it === main) it.copy(text = it.text.trimEnd() + "\n\n" + line + "\n") else it }
    }

    /** "window.app.init()" when only the tests call it: they pass, and the program the user opens never starts. */
    fun initOnlyInTests(files: List<CodeFile>, testFile: String): String? {
        val (_, call) = uncalledInit(files, testFile) ?: return null
        val test = files.firstOrNull { it.path == testFile } ?: return null
        return call.takeIf { mentions(test, call.substringAfterLast('.').removeSuffix("()")) > 0 }
    }

    private val comments = Regex("""(?m)(?:^|\s)//.*$|/\*[\s\S]*?\*/|<!--[\s\S]*?-->""")
    private fun mentions(f: CodeFile, name: String) = Regex("""(?<![\w$])$name(?![\w$])""").findAll(f.text.replace(comments, " ")).count()

    /** The program's main file and the start call its own code never makes, or null. */
    private fun uncalledInit(files: List<CodeFile>, testFile: String): Pair<CodeFile, String>? {
        val program = files.filter { it.path != testFile && (it.path.endsWith(".js") || it.path.endsWith(".html")) }
        val main = program.singleOrNull { it.path.endsWith(".js") && appObject.containsMatchIn(it.text) } ?: return null
        val init = ownInit.findAll(main.text).map { it.groupValues[1] }.toList().singleOrNull() ?: return null
        if (program.sumOf { mentions(it, init) } != 1) return null
        return main to "window.${appObject.find(main.text)!!.groupValues[1]}.$init()"
    }

    // Rick's helpers too: Gemma 4 12B copied the helper list into tests.js as `function click('#id') { ... }`, which is
    // not even valid JavaScript, and no test ran.
    private val ownRunner = Regex("""(?m)^function\s+(test|it|describe|expect|assert|\$|click|type|wait|text|val|key|setChecked|advance)\s*\(""")

    /**
     * Gemma 4 12B began a tests.js with its own `function test(...)`, `function expect(...)` and `function assert(...)`
     * (Rick's own are fixed in the page, so the whole suite failed to load) and lost a repair round to it. Top-level
     * declarations of those names are taken out; the test() calls that follow run on Rick's own tools.
     */
    fun withoutOwnRunner(js: String): String {
        var text = js
        while (true) {
            val m = ownRunner.find(text) ?: return text
            val open = text.indexOf('{', m.range.last)
            if (open < 0) return text
            val close = matchingBrace(text, open) ?: return text
            var end = close + 1
            if (end < text.length && text[end] == '\n') end++
            text = text.removeRange(m.range.first, end)
        }
    }

    /** The index of the brace that closes the one at [open], skipping strings, templates and comments. */
    private fun matchingBrace(s: String, open: Int): Int? {
        var depth = 0
        var i = open
        while (i < s.length) {
            when (val c = s[i]) {
                '"', '\'', '`' -> { i++; while (i < s.length && s[i] != c) { if (s[i] == '\\') i++; i++ } }
                '/' -> if (i + 1 < s.length && s[i + 1] == '/') { while (i < s.length && s[i] != '\n') i++ }
                    else if (i + 1 < s.length && s[i + 1] == '*') { i = s.indexOf("*/", i + 2).let { if (it < 0) s.length else it + 1 } }
                '{' -> depth++
                '}' -> { depth--; if (depth == 0) return i }
            }
            i++
        }
        return null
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
