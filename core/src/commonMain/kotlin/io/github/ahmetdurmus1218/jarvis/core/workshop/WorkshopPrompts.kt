package io.github.ahmetdurmus1218.jarvis.core.workshop

import io.github.ahmetdurmus1218.jarvis.core.llm.ChatMessage
import io.github.ahmetdurmus1218.jarvis.core.llm.Role

/**
 * What the model is told. The instructions are in English (local models write code best from English
 * instructions); everything the program shows its user is Turkish. The box's rules are spelled out:
 * no network, no external libraries, tests in a fixed small format the runner understands.
 */
object WorkshopPrompts {
    private val format = """
        Answer ONLY with files, each in exactly this form (no Markdown fences, no text between files):
        <<<FILE path/name.ext>>>
        full file content
        <<<END>>>
    """.trimIndent()

    private val web = """
        You build a small, complete, working web application for a non-programmer.
        Files: index.html (required; the app starts here), optional style.css and app.js (linked from index.html
        with <link rel="stylesheet" href="style.css"> and <script src="app.js"></script>), and tests.js (required).
        Write the files in this order: index.html, style.css, app.js, tests.js. A .js file holds only JavaScript and a
        .css file only CSS (no <script> or <style> tags in them). Never link tests.js from index.html: Rick adds it.
        Rules:
        - The app runs in a closed box with NO internet: no CDN, no external fonts, images or libraries, no fetch,
          no XMLHttpRequest, no WebSocket. Write everything yourself in plain HTML, CSS and JavaScript.
        - All text the user sees is Turkish. Make it look clean and modern, readable on a phone and a PC
          (responsive layout, large touch targets, dark background #0E0F11, white text, accent #EF2D38).
        - Give important elements an id so tests can find them. Keep state in variables (localStorage is allowed).
        - Keep the program's state in one object and also expose it as window.app (for a game: window.game), e.g.
          window.game = { score: 0, over: false, snake: [...] }, and draw the screen from it with a function that is also
          on that object: window.app.render() (window.game.render()). If it has an init(), call it on app.js's last line. Tests read this object instead of guessing pixels
          on a canvas, and call render() after they change it.
        - index.html and app.js are plain JavaScript: document.getElementById('x'), .value, .textContent, .classList,
          addEventListener. No jQuery (.val(), .on(), .click(function...)), and never ${'$'}() or the other test helpers below:
          they exist only in tests.js. Assign with window.app = {...}, without const or let in front.
        - A game has a start button (id "basla") and also works with the arrow keys; on a phone it has on-screen
          arrow buttons too. It must not start by itself when the page loads.
        - tests.js runs after the page has loaded, in the same page. Rick runs it: use ONLY these helpers, never write
          your own test runner, your own expect() or console "✓/❌" checks (they are not counted as tests).
          test(name, fn)            fn may be async; throw or fail an expect to fail the test
          expect(v).toBe(x) .toEqual(x) .toBeTruthy() .toBeFalsy() .toBeDefined() .toBeUndefined() .toBeNull()
                   .toContain(x) .toHaveLength(n) .toHaveClass(name) .toBeFinite() .toMatch(regex) .toThrow() .toBeCloseTo(n)
                   .toBeGreaterThan(n) .toBeGreaterThanOrEqual(n) .toBeLessThan(n) .toBeLessThanOrEqual(n)
                   on an element: .toBeVisible() .toBeDisabled() .toBeChecked() .toHaveValue(x), e.g. expect(${'$'}('#b')).toBeDisabled()
                   and every one of them with .not before it, e.g. expect(v).not.toBe(x)
          assert(condition, message) checks a condition with your clear message
          ${'$'}('#id')                 the element (document.querySelector('#id'))
          click('#id')              clicks the element
          type('#id', '12')         sets an input's value and fires input/change events
          wait(ms)                  await wait(100)
          text('#id')               the element's visible text (an input's value), trimmed
          val('#id')                an input's value
          setChecked('#id', false)  ticks or unticks a checkbox (a click only toggles it) and fires its events
          key('#id', 'Enter')       sends a key press to the element (key('body', 'ArrowUp') for the page)
          advance(ms)               moves the program's clock: its setTimeout, setInterval and requestAnimationFrame
                                    run only when a test calls advance(ms) or wait(ms), so a game moves exactly as far
                                    as the test says (e.g. click('#basla'); advance(1000); then check the score)
        - Changing window.app / window.game in a test does not redraw the page: after setting a value, call
          window.app.render() (or act through the buttons) before reading the page. For a random
          result (dice, food, a password), set it yourself or check what always holds: its length, its range, or
          /[A-Z]/.test(x); never one exact random value or letter.
        - Never wait and hope that something happens. The clock is virtual, so advance(10000) takes no real time: move
          it far enough for the event (a snake 10 cells from the wall at 150 ms a step needs more than 1500 ms), or set
          the situation up yourself through window.app / window.game (e.g. put the snake next to the wall and turn it
          towards it, or press an arrow with key('body', 'ArrowLeft')), then advance and check.
        - When a test places things on a grid, work out the next step exactly before expecting a result: a head at
          x=10 moving left goes to x=9, so it only hits its body if a body part is at x=9 (a snake needs at least 5
          parts to turn into itself). A direction test turns 90 degrees (moving right, press up): a snake may not turn
          straight back.
        - On text, toContain ignores upper/lower case and extra spaces; toBe compares exactly.
        - Class check: expect(${'$'}('#panel')).toHaveClass('open') checks an exact class token.
        - Numeric matchers require numbers, not strings, null, undefined, NaN or infinity, even with .not.
          Read the element with the actual id, verify its text is nonempty before Number(...), and use expect(value).toBeFinite().
          To check progress, capture the value BEFORE the action and compare the value AFTER against it using
          .toBeGreaterThan(before), or check an exact new value. A comparison such as 0 >= 0 proves nothing changed.
        - Do not define your own global names test, it, describe, expect, assert, ${'$'}, click, type, wait, text, val, key, setChecked or advance.
        - Every test must work on its own: a failed test is run again on a freshly loaded page, so never rely on
          what an earlier test did. A game must not start by itself when the page loads; it starts with a button.
        - Avoid alert/confirm/prompt dialogs: show messages inside the page.
        - Keep the code compact: short comments only where needed, no console.log. A phone writes every character slowly.
        - Write 3 to 6 short tests (3 to 10 lines each) that check what the user asked for actually works (click
          buttons, read window.app / window.game or the page, check results). tests.js stays shorter than the program.
          Every test makes at least one expect() or assert() check. Test names are short Turkish sentences.
        - Pick test inputs whose right answer is obvious and exact (e.g. 100 kg and 2 m give a BMI of exactly 25), or
          compute the expected value in the test with the same formula. Never type a long decimal you worked out
          yourself, and compare decimals with toBeCloseTo.
    """.trimIndent()

    private val python = """
        You write a small, complete, working Python 3 program for a non-programmer. It runs in Pyodide
        (CPython in WebAssembly) in a closed box with NO internet.
        Files: main.py (required; runs from top to bottom, prints its results), optional helper modules,
        and tests.py (required).
        Rules:
        - No network modules (requests, urllib, socket, http), no micropip, no subprocess, no input().
          Put example data directly in the code.
        - Only the Python standard library (no numpy, pandas or matplotlib: they are not installed).
        - Everything printed is Turkish, clearly formatted (headings, aligned tables).
        - Put the logic in functions so tests can import them: tests.py does `from main import ...`
          (main.py must guard its printing part with `if __name__ == "__main__":`).
        - tests.py: 4 to 10 functions named test_* using plain assert; each checks a real result.
    """.trimIndent()

    fun system(language: CodeLanguage): String =
        (if (language == CodeLanguage.PYTHON) python else web) + "\n\n" + format

    /** The first build. */
    fun build(project: WorkshopProject): List<ChatMessage> = listOf(
        ChatMessage(Role.SYSTEM, system(project.language)),
        ChatMessage(Role.USER, "The user asked (in Turkish): \"${project.request}\"\nWrite the complete program and its tests now."),
    )

    /** A change the user asked for, on the current files. */
    fun change(project: WorkshopProject, budgetChars: Int): List<ChatMessage> = listOf(
        ChatMessage(Role.SYSTEM, system(project.language)),
        ChatMessage(
            Role.USER,
            "The program was made for this request: \"${project.request}\"\n" +
                (if (project.changes.size > 1) "Earlier changes: " + project.changes.dropLast(1).joinToString("; ") { "\"$it\"" } + "\n" else "") +
                "Current files:\n" + filesWithin(project.files, budgetChars) +
                "\n\nThe user now asks (in Turkish): \"${project.change}\"\n" +
                "Make this change. Return every file you change in full (unchanged files may be left out), " +
                "and update tests.${if (project.language == CodeLanguage.PYTHON) "py" else "js"} so it also checks the change.",
        ),
    )

    /** A fix after a failed check. Broken test contracts do not justify rewriting the app. */
    fun fix(project: WorkshopProject, report: RunReport, budgetChars: Int, repeated: Boolean = false): List<ChatMessage> {
        val testOnly = report.repairTestsFirst(project.testFile)
        val current = if (testOnly) testContext(project, budgetChars) else filesWithin(project.files, budgetChars)
        val direction = if (testOnly) {
            "TEST CONTRACT PROBLEM: a broken test does not establish that the app is broken. " +
                "Fix only ${project.testFile} first. Use the app files below as read-only evidence for selectors and behavior. " +
                "Keep the test names and every behavioral check. Replace unsupported syntax with an equivalent real assertion. " +
                "Do not add a null/NaN fallback, change strict comparisons to non-strict comparisons, " +
                "delete cases, lower expected values, or assert only that the initial value is legal. " +
                "If you cannot make an equivalent valid check, do not output a weaker replacement."
        } else {
            "Fix the first syntax or load error before any failures it causes in later files. " +
                "Use the reported file and line when present. Preserve the requested behavior and valid tests. " +
                "Do not delete, weaken, or rewrite assertions to hide an app failure. " +
                "But first decide who is wrong: if the app does what the request asks and the test expects a wrong value " +
                "(a miscalculated number, a wrong id, text the app never shows), correct that test's expected value or " +
                "selector and keep the check."
        }
        return listOf(
            ChatMessage(Role.SYSTEM, system(project.language)),
            ChatMessage(
                Role.USER,
                "Request: \"${project.change ?: project.request}\"\nCurrent files:\n" + current +
                    "\n\nThe program was run with its tests. Problems:\n" + report.problems().joinToString("\n") { "- $it" } +
                    (if (report.output.isNotBlank()) "\nProgram output (last lines):\n" + report.output.takeLast(1500) else "") +
                    excerpts(project, report).let { if (it.isEmpty()) "" else "\nThe code these problems point to (> marks a reported line):\n$it" } +
                    (if (project.sameAnswer) "\n\nYour last answer gave these files back unchanged, so the same problems would come back: " +
                        "this time something must change. Trace each failing test line by line against the code, counting what " +
                        "earlier lines of the test leave behind (a key still held, a flag still set, a value already changed). " +
                        "If the app is right, correct the test; otherwise correct the app." else if (repeated) "\n\nYour last fix changed the files, but exactly these problems came back: it changed " +
                        "the wrong thing. Look for another cause before you write." else "") +
                    "\n\n" + direction + " Return each changed file in full in the required file-block format, not a diff. " +
                    "Return only the files you change: leave out every file that stays the same (usually index.html and " +
                    "style.css), because a phone writes every character slowly.",
            ),
        )
    }

    private val place = Regex("""\b([A-Za-z0-9_][A-Za-z0-9_./-]*\.(?:js|mjs|html|css|py)):(\d+)""")

    /**
     * The lines an error names, with a few around them. "app.js:157: SyntaxError" alone did not help: in a real run
     * Gemma 4 E4B rewrote app.js three times and kept the stray "</script>" on line 157 every time.
     */
    private val emptyTarget = Regex("""\"([^"\n]{1,60})\" öğesinin metni boş""")

    fun excerpts(project: WorkshopProject, report: RunReport, around: Int = 3, most: Int = 4): String {
        val seen = mutableSetOf<Pair<String, Int>>()
        val out = StringBuilder()
        for (m in place.findAll(report.problems().joinToString("\n"))) {
            val path = m.groupValues[1]
            val line = m.groupValues[2].toIntOrNull() ?: continue
            val file = project.file(path) ?: continue
            if (!seen.add(path to line) || seen.size > most) continue
            val lines = file.text.split('\n')
            if (line < 1 || line > lines.size) continue
            val from = maxOf(1, line - around)
            val to = minOf(lines.size, line + around)
            out.append("--- $path lines $from-$to ---\n")
            for (i in from..to) out.append(if (i == line) ">" else " ").append(i).append("| ").append(lines[i - 1].take(200)).append('\n')
        }
        // A test that read an empty element names it; show where the app's code touches that element (or that it never
        // does), since the bug is in the code that should fill it.
        for (m in emptyTarget.findAll(report.problems().joinToString("\n")).map { it.groupValues[1] }.distinct().take(2)) {
            val id = Regex("""^[#.]?([\w-]+)$""").find(m.trim())?.groupValues?.get(1) ?: continue
            val hits = project.programFiles.filter { it.path.endsWith(".js") }.flatMap { f ->
                f.text.split('\n').mapIndexedNotNull { i, l -> if (l.contains(id)) "${f.path}:${i + 1}| ${l.trim().take(200)}" else null }
            }
            out.append("--- \"$m\" öğesine dokunan kod satırları ---\n")
            if (hits.isEmpty()) out.append("(hiçbiri: kod bu öğeyi hiç seçmiyor ve doldurmuyor)\n")
            else hits.take(6).forEach { out.append(it).append('\n') }
        }
        // The program code a failing test calls directly. A snake test set app.dx and called app.update(), which
        // first copies app.nextDx into dx; three repair rounds kept the test because the model never looked there.
        val suite = project.file(project.testFile)?.text.orEmpty()
        val called = report.tests.filter { !it.passed }.flatMap { t ->
            val at = suite.indexOf(t.name).takeIf { it >= 0 } ?: return@flatMap emptyList()
            val body = suite.substring(at, minOf(suite.length, suite.indexOf("\ntest(", at + 1).let { if (it < 0) suite.length else it }))
            Regex("""window\.(?:app|game)\.(\w+)\s*\(""").findAll(body).map { it.groupValues[1] }.toList()
        }.distinct().filter { it !in setOf("render", "init", "reset") }.take(2)
        for (name in called) {
            val def = Regex("""(?m)^\s*(?:async\s+)?(?:function\s+$name\s*\(|$name\s*\([^)]*\)\s*\{|$name\s*:\s*(?:async\s+)?function|$name\s*[:=]\s*(?:async\s*)?\([^)]*\)\s*=>)""")
            for (f in project.programFiles.filter { it.path.endsWith(".js") }) {
                val lines = f.text.split('\n')
                val i = lines.indexOfFirst { def.containsMatchIn(it) }.takeIf { it >= 0 } ?: continue
                val to = minOf(lines.size, i + 14)
                out.append("--- ${f.path}: $name(), which a failing test calls ---\n")
                for (j in i until to) out.append(j + 1).append("| ").append(lines[j].take(200)).append('\n')
                break
            }
        }
        // A function the program defines but never calls is a common reason a feature does nothing (the snake's
        // handleInput, which applied the arrow keys, was written and never called).
        if (report.tests.any { !it.passed }) {
            val unused = unusedFunctions(project)
            if (unused.isNotEmpty()) out.append("--- Defined in the program but never called or referenced ---\n").append(unused.joinToString(", ")).append('\n')
        }
        return out.toString()
    }

    private val declared = Regex("""(?m)^\s*(?:async\s+)?function\s+([A-Za-z_$][\w$]*)\s*\(""")

    /** Top-level function declarations in the program's .js files whose name appears nowhere else in the program. */
    fun unusedFunctions(project: WorkshopProject): List<String> {
        val code = project.programFiles.filter { it.path.endsWith(".js") || it.path.endsWith(".html") }
        val all = code.joinToString("\n") { it.text }
        return code.filter { it.path.endsWith(".js") }.flatMap { f -> declared.findAll(f.text).map { it.groupValues[1] } }
            .distinct()
            .filter { name -> Regex("""(?<![\w$])${Regex.escape(name)}(?![\w$])""").findAll(all).count() <= 1 }
            .take(5)
    }

    /** Show the failing test suite first; when possible, reserve its full text before clipping app context. */
    private fun testContext(project: WorkshopProject, budget: Int): String {
        val suite = project.file(project.testFile) ?: return filesWithin(project.files, budget)
        val rendered = FileBlocks.render(listOf(suite))
        if (rendered.length >= budget) return filesWithin(listOf(suite) + project.programFiles, budget)
        return rendered + "\n" + filesWithin(project.programFiles, budget - rendered.length)
    }

    /** The files, shortened from the end when they do not fit the model's window. */
    fun filesWithin(files: List<CodeFile>, budgetChars: Int): String {
        val full = FileBlocks.render(files)
        if (full.length <= budgetChars) return full
        val each = (budgetChars / files.size.coerceAtLeast(1)).coerceAtLeast(400)
        return FileBlocks.render(files.map { f ->
            if (f.text.length <= each) f else f.copy(text = f.text.take(each) + "\n/* … (kısaltıldı) */")
        })
    }
}
