package io.github.ahmetdurmus1218.jarvis.core.puzzles

import kotlin.random.Random

/** How hard a puzzle is; the same three for all of them. */
enum class Level(val label: String) { EASY("Kolay"), MEDIUM("Orta"), HARD("Zor") }

/** Sudoku: 81 cells, row by row, 0 for an empty one. Made here, always with exactly one solution (D153). */
object Sudoku {
    /** [clues] is what is printed, [solution] the only way to fill it. */
    class Board(val clues: IntArray, val solution: IntArray)

    private const val ALL = 0x1ff

    /** The three groups (row, column, box) of 9 cells each cell is in. */
    val GROUPS: List<IntArray> = buildList {
        for (r in 0..8) add(IntArray(9) { r * 9 + it })
        for (c in 0..8) add(IntArray(9) { it * 9 + c })
        for (b in 0..8) add(IntArray(9) { (b / 3 * 3 + it / 3) * 9 + b % 3 * 3 + it % 3 })
    }
    private val PEERS: Array<IntArray> = Array(81) { i -> GROUPS.filter { i in it }.flatMap { it.toList() }.distinct().filter { it != i }.toIntArray() }

    /** The cells that share a row, a column or a box with [cell]. */
    fun peers(cell: Int): IntArray = PEERS[cell]

    /** The digits still possible in each empty cell as bits, 0 for filled ones. */
    private fun options(g: IntArray): IntArray = IntArray(81) { i -> if (g[i] != 0) 0 else PEERS[i].fold(ALL) { m, p -> if (g[p] == 0) m else m and (1 shl (g[p] - 1)).inv() } }

    /** Number of solutions, counted up to [max]; [found] gets the first. */
    fun count(g: IntArray, max: Int = 2, found: IntArray? = null, random: Random? = null): Int {
        for (group in GROUPS) { var seen = 0; for (i in group) if (g[i] != 0) { val b = 1 shl g[i]; if (seen and b != 0) return 0; seen = seen or b } }
        val rows = IntArray(9); val cols = IntArray(9); val boxes = IntArray(9)
        val b = g.copyOf()
        fun box(i: Int) = i / 27 * 3 + i % 9 / 3
        for (i in 0..80) if (b[i] != 0) { val m = 1 shl (b[i] - 1); rows[i / 9] = rows[i / 9] or m; cols[i % 9] = cols[i % 9] or m; boxes[box(i)] = boxes[box(i)] or m }
        var n = 0
        fun step() {
            var at = -1; var free = 0; var least = 10
            for (i in 0..80) if (b[i] == 0) {
                val m = ALL and (rows[i / 9] or cols[i % 9] or boxes[box(i)]).inv()
                val c = m.countOneBits()
                if (c < least) { least = c; at = i; free = m; if (c <= 1) break }
            }
            if (at < 0) { if (n++ == 0) found?.let { b.copyInto(it) }; return }
            val digits = (1..9).filter { free and (1 shl (it - 1)) != 0 }.let { if (random == null) it else it.shuffled(random) }
            for (d in digits) {
                val m = 1 shl (d - 1)
                b[at] = d; rows[at / 9] = rows[at / 9] or m; cols[at % 9] = cols[at % 9] or m; boxes[box(at)] = boxes[box(at)] or m
                step()
                b[at] = 0; rows[at / 9] = rows[at / 9] xor m; cols[at % 9] = cols[at % 9] xor m; boxes[box(at)] = boxes[box(at)] xor m
                if (n >= max) return
            }
        }
        step()
        return n
    }

    /** One step a person can take: [digit] goes in [cell], and why, in Turkish. */
    data class Step(val cell: Int, val digit: Int, val why: String)

    private fun where(group: Int): String = when {
        group < 9 -> "${group + 1}. satırda"
        group < 18 -> "${group - 8}. sütunda"
        else -> listOf("sol üst", "orta üst", "sağ üst", "sol orta", "tam orta", "sağ orta", "sol alt", "orta alt", "sağ alt")[group - 18] + " karede"
    }

    private fun single(g: IntArray, o: IntArray): Step? {
        // "Only here" first: it is the one a person sees by looking.
        for (k in (18..26) + (0..17)) for (d in 1..9) {
            val m = 1 shl (d - 1)
            if (GROUPS[k].any { g[it] == d }) continue
            val at = GROUPS[k].filter { o[it] and m != 0 }
            if (at.size == 1) return Step(at[0], d, "${where(k).replaceFirstChar { if (it == 'i') 'İ' else it.uppercaseChar() }} $d yalnız buraya gelebilir.")
        }
        for (i in 0..80) if (o[i] != 0 && o[i].countOneBits() == 1) {
            val d = o[i].countTrailingZeroBits() + 1
            return Step(i, d, "Bu kutuya $d dışında bir sayı gelemez: diğerleri aynı satırda, sütunda ya da karede var.")
        }
        return null
    }

    /** Takes options away by the two tricks of a harder puzzle: a digit tied to one line of a box, and pairs. */
    private fun narrow(o: IntArray): Boolean {
        var changed = false
        fun clear(i: Int, m: Int) { if (o[i] and m != 0) { o[i] = o[i] and m.inv(); changed = true } }
        for (a in GROUPS.indices) for (d in 0..8) {
            val m = 1 shl d
            val at = GROUPS[a].filter { o[it] and m != 0 }
            if (at.size !in 2..3) continue
            for (b in GROUPS.indices) if (b != a && at.all { it in GROUPS[b] }) for (i in GROUPS[b]) if (i !in at) clear(i, m)
        }
        for (group in GROUPS) {
            val open = group.filter { o[it] != 0 }
            for (i in open.indices) for (j in i + 1 until open.size) {
                val x = open[i]; val y = open[j]
                if (o[x] == o[y] && o[x].countOneBits() == 2) for (k in open) if (k != x && k != y) clear(k, o[x])
            }
            for (d in 0..8) for (e in d + 1..8) {
                val two = (1 shl d) or (1 shl e)
                val at = open.filter { o[it] and two != 0 }
                if (at.size == 2 && at.all { o[it] and two == two } ) for (i in at) clear(i, ALL and two.inv())
            }
        }
        return changed
    }

    /** What it takes to solve [clues]: 1 looking, 2 the harder tricks, 3 trying things out. */
    fun grade(clues: IntArray): Int {
        val g = clues.copyOf(); var o = options(g); var grade = 1
        while (g.any { it == 0 }) {
            val s = single(g, o)
            if (s != null) {
                g[s.cell] = s.digit; o[s.cell] = 0
                for (p in PEERS[s.cell]) o[p] = o[p] and (1 shl (s.digit - 1)).inv()
            } else if (narrow(o)) grade = 2 else return 3
        }
        return grade
    }

    /** The next step from [g], where everything filled in is right. */
    fun hint(g: IntArray, solution: IntArray): Step? {
        val o = options(g)
        single(g, o)?.let { return it }
        while (narrow(o)) single(g, o)?.let { return Step(it.cell, solution[it.cell], "Kalan olasılıklar elenince bu kutuya ${solution[it.cell]} kalıyor.") }
        val at = (0..80).filter { g[it] == 0 }.minByOrNull { o[it].countOneBits() } ?: return null
        return Step(at, solution[at], "Bu kutuya ${solution[at]} geliyor.")
    }

    fun make(level: Level, random: Random = Random.Default): Board {
        val (least, most, grade) = when (level) { Level.EASY -> Triple(38, 42, 1); Level.MEDIUM -> Triple(30, 33, 1); Level.HARD -> Triple(24, 29, 2) }
        var second: Board? = null
        repeat(60) {
            val full = IntArray(81)
            count(IntArray(81), 1, full, random)
            val g = full.copyOf()
            var left = 81
            val target = random.nextInt(least, most + 1)
            // Taken away in pairs across the middle, so the printed puzzle looks even.
            for (i in (0..40).shuffled(random)) {
                val j = 80 - i
                val take = if (i == j) 1 else 2
                if (left - take < target) continue
                val a = g[i]; val b = g[j]
                g[i] = 0; g[j] = 0
                if (count(g) == 1 && (level == Level.HARD || grade(g) == 1)) left -= take else { g[i] = a; g[j] = b }
                if (left <= target) break
            }
            val got = grade(g)
            if (got == grade && left <= most) return Board(g, full)
            if (got <= grade) second = Board(g, full)
        }
        return second ?: make(Level.EASY, random)
    }
}
