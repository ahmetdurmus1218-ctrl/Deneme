package io.github.ahmetdurmus1218.jarvis.core.puzzles

import kotlin.random.Random

/** Kare karalamaca: the numbers tell how many squares in a row are black; the squares make a picture (D153). */
object Nonogram {
    const val OPEN = 0
    const val BLACK = 1
    const val EMPTY = 2

    class Picture(val name: String, val columns: Int, val rows: Int, val black: BooleanArray) {
        val rowClues: List<List<Int>> = (0 until rows).map { r -> clue((0 until columns).map { black[r * columns + it] }) }
        val columnClues: List<List<Int>> = (0 until columns).map { c -> clue((0 until rows).map { black[it * columns + c] }) }
    }

    /** The runs of black squares in a line; 0 for a line without any. */
    fun clue(line: List<Boolean>): List<Int> {
        val out = ArrayList<Int>(); var n = 0
        for (b in line) if (b) n++ else if (n > 0) { out += n; n = 0 }
        if (n > 0) out += n
        return out.ifEmpty { listOf(0) }
    }

    /**
     * What a line must be: the squares alike in every way the [clue] fits into [line] (OPEN, BLACK, EMPTY). Null when
     * it does not fit at all.
     */
    fun settle(line: IntArray, clue: List<Int>): IntArray? {
        val runs = clue.filter { it > 0 }
        val n = line.size
        // can[k][i]: the runs from k on fit into the squares from i on.
        val can = Array(runs.size + 1) { BooleanArray(n + 2) }
        for (i in n downTo 0) can[runs.size][i] = i == n || (line[i] != BLACK && can[runs.size][i + 1])
        fun fits(k: Int, i: Int) = i + runs[k] <= n && (i until i + runs[k]).all { line[it] != EMPTY } && (i + runs[k] == n || line[i + runs[k]] != BLACK)
        for (k in runs.size - 1 downTo 0) for (i in n - 1 downTo 0) {
            can[k][i] = (line[i] != BLACK && can[k][i + 1]) || (fits(k, i) && can[k + 1][minOf(i + runs[k] + 1, n)])
        }
        if (!can[0][0]) return null
        val black = BooleanArray(n); val empty = BooleanArray(n)
        val seen = Array(runs.size + 1) { BooleanArray(n + 2) }
        fun walk(k: Int, i: Int) {
            if (i > n || seen[k][i]) return
            seen[k][i] = true
            if (i == n) return
            if (k == runs.size) { for (j in i until n) empty[j] = true; return }
            if (line[i] != BLACK && can[k][i + 1]) { empty[i] = true; walk(k, i + 1) }
            if (fits(k, i) && can[k + 1][minOf(i + runs[k] + 1, n)]) {
                for (j in i until i + runs[k]) black[j] = true
                if (i + runs[k] < n) empty[i + runs[k]] = true
                walk(k + 1, minOf(i + runs[k] + 1, n))
            }
        }
        walk(0, 0)
        return IntArray(n) { if (black[it] && empty[it]) OPEN else if (black[it]) BLACK else EMPTY }
    }

    private fun Picture.row(g: IntArray, r: Int) = IntArray(columns) { g[r * columns + it] }
    private fun Picture.column(g: IntArray, c: Int) = IntArray(rows) { g[it * columns + c] }

    /** True when the picture can be found line by line, without trying things out; then it is also the only one. */
    fun solvable(p: Picture): Boolean {
        val g = IntArray(p.columns * p.rows)
        var moved = true
        while (moved) {
            moved = false
            for (r in 0 until p.rows) settle(p.row(g, r), p.rowClues[r])?.forEachIndexed { c, v -> if (v != OPEN && g[r * p.columns + c] == OPEN) { g[r * p.columns + c] = v; moved = true } }
            for (c in 0 until p.columns) settle(p.column(g, c), p.columnClues[c])?.forEachIndexed { r, v -> if (v != OPEN && g[r * p.columns + c] == OPEN) { g[r * p.columns + c] = v; moved = true } }
        }
        return g.none { it == OPEN }
    }

    /** One line's worth of help: these [cells] (all of one line) are certain, and where to look. */
    data class Step(val cells: Map<Int, Int>, val why: String)

    /** The next line that says something new; everything marked in [g] is right. */
    fun hint(p: Picture, g: IntArray): Step? {
        var best: Step? = null
        fun offer(cells: Map<Int, Int>, where: String) { if (cells.isNotEmpty() && cells.size > (best?.cells?.size ?: 0)) best = Step(cells, where) }
        for (r in 0 until p.rows) settle(p.row(g, r), p.rowClues[r])?.let { s ->
            offer(s.indices.filter { s[it] != OPEN && g[r * p.columns + it] == OPEN }.associate { r * p.columns + it to s[it] }, "${r + 1}. satıra bakın: ${p.rowClues[r].joinToString(" ")}.")
        }
        for (c in 0 until p.columns) settle(p.column(g, c), p.columnClues[c])?.let { s ->
            offer(s.indices.filter { s[it] != OPEN && g[it * p.columns + c] == OPEN }.associate { it * p.columns + c to s[it] }, "${c + 1}. sütuna bakın: ${p.columnClues[c].joinToString(" ")}.")
        }
        return best
    }

    /** A pattern without a name, for when all pictures of a level are done: alike left and right, and always solvable. */
    fun pattern(side: Int, random: Random = Random.Default): Picture {
        while (true) {
            var b = BooleanArray(side * side)
            for (r in 0 until side) for (c in 0..(side - 1) / 2) { val v = random.nextFloat() < 0.55f; b[r * side + c] = v; b[r * side + side - 1 - c] = v }
            // Smoothed once, so squares hang together.
            val old = b
            b = BooleanArray(side * side) { i ->
                var n = 0; var all = 0
                for (dy in -1..1) for (dx in -1..1) { val y = i / side + dy; val x = i % side + dx; if (y in 0 until side && x in 0 until side) { all++; if (old[y * side + x]) n++ } }
                n * 2 > all
            }
            if (b.count { it } !in side * side * 3 / 10..side * side * 7 / 10) continue
            val p = Picture("Desen", side, side, b)
            if (solvable(p)) return p
        }
    }
}
