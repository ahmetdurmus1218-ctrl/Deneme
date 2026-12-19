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
        Rules:
        - The app runs in a closed box with NO internet: no CDN, no external fonts, images or libraries, no fetch,
          no XMLHttpRequest, no WebSocket. Write everything yourself in plain HTML, CSS and JavaScript.
        - All text the user sees is Turkish. Make it look clean and modern, readable on a phone and a PC
          (responsive layout, large touch targets, dark background #0E0F11, white text, accent #EF2D38).
        - Give important elements an id so tests can find them. Keep state in variables (localStorage is allowed).
        - tests.js runs after the page has loaded, in the same page. Rick runs it: use ONLY these helpers, never write
          your own test runner, your own expect() or console "✓/❌" checks (they are not counted as tests).
          test(name, fn)            fn may be async; throw or fail an expect to fail the test
          expect(v).toBe(x) .toEqual(x) .toBeTruthy() .toBeFalsy() .toBeDefined() .toBeUndefined() .toBeNull()
                   .toContain(x) .toHaveLength(n) .toHaveClass(name) .toBeFinite() .toMatch(regex) .toThrow() .toBeCloseTo(n)
                   .toBeGreaterThan(n) .toBeGreaterThanOrEqual(n) .toBeLessThan(n) .toBeLessThanOrEqual(n)
                   and every one of them with .not before it, e.g. expect(v).not.toBe(x)
          assert(condition, message) checks a condition with your clear message
          ${'$'}(selector)               document.querySelector
          click(selector)           clicks the element
          type(selector, text)      sets an input's value and fires input/change events
          wait(ms)                  await wait(100)
          text(selector)            the element's visible text, trimmed
          val(selector)             an input's value
          key(selector, "Enter")    sends a key press to the element
          advance(ms)               moves the program's clock: its setTimeout, setInterval and requestAnimationFrame
                                    run only when a test calls advance(ms) or wait(ms), so a game moves exactly as far
                                    as the test says (e.g. click('#basla'); advance(1000); then check the score)
        - Class check: expect(${'$'}('#panel')).toHaveClass('open') checks an exact class token.
        - Numeric matchers require numbers, not strings, null, undefined, NaN or infinity, even with .not.
          Read the element with the actual id, verify its text is nonempty before Number(...), and use expect(value).toBeFinite().
          To check progress, capture the value BEFORE the action and compare the value AFTER against it using
          .toBeGreaterThan(before), or check an exact new value. A comparison such as 0 >= 0 proves nothing changed.
        - Do not define your own global names test, it, describe, expect, assert, ${'$'}, click, type, wait, text, val, key or advance.
        - Every test must work on its own: a failed test is run again on a freshly loaded page, so never rely on
          what an earlier test did. A game must not start by itself when the page loads; it starts with a button.
        - Avoid alert/confirm/prompt dialogs: show messages inside the page.
        - Write 4 to 10 tests that check what the user asked for actually works (click buttons, check results).
          Test names are short Turkish sentences.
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
    fun fix(project: WorkshopProject, report: RunReport, budgetChars: Int): List<ChatMessage> {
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
                "Do not delete, weaken, or rewrite assertions to hide an app failure."
        }
        return listOf(
            ChatMessage(Role.SYSTEM, system(project.language)),
            ChatMessage(
                Role.USER,
                "Request: \"${project.change ?: project.request}\"\nCurrent files:\n" + current +
                    "\n\nThe program was run with its tests. Problems:\n" + report.problems().joinToString("\n") { "- $it" } +
                    (if (report.output.isNotBlank()) "\nProgram output (last lines):\n" + report.output.takeLast(1500) else "") +
                    "\n\n" + direction + " Return each changed file in full in the required file-block format, not a diff.",
            ),
        )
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
