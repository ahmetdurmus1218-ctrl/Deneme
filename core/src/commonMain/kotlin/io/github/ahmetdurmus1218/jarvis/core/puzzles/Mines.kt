package io.github.ahmetdurmus1218.jarvis.core.puzzles

import kotlin.random.Random

/** Mayın tarlası: the field is laid after the first tap, so that tap is always safe and no guess is ever needed (D153). */
object Mines {
    class Size(val columns: Int, val rows: Int, val mines: Int) { val cells get() = columns * rows }

    fun size(level: Level): Size = when (level) { Level.EASY -> Size(9, 9, 10); Level.MEDIUM -> Size(10, 14, 22); Level.HARD -> Size(11, 17, 36) }

    fun around(s: Size, i: Int): List<Int> {
        val x = i % s.columns; val y = i / s.columns
        val out = ArrayList<Int>(8)
        for (dy in -1..1) for (dx in -1..1) if ((dx != 0 || dy != 0) && x + dx in 0 until s.columns && y + dy in 0 until s.rows) out += (y + dy) * s.columns + x + dx
        return out
    }

    fun numbers(s: Size, mines: Set<Int>): IntArray = IntArray(s.cells) { i -> if (i in mines) -1 else around(s, i).count { it in mines } }

    /** Everything one tap opens: the cell, and around empty ones their neighbours. */
    fun spread(s: Size, numbers: IntArray, from: Int, closed: (Int) -> Boolean): Set<Int> {
        val out = LinkedHashSet<Int>()
        val todo = ArrayDeque(listOf(from))
        while (todo.isNotEmpty()) {
            val i = todo.removeFirst()
            if (!closed(i) || !out.add(i)) continue
            if (numbers[i] == 0) todo += around(s, i).filter { it !in out }
        }
        return out
    }

    /** What the open numbers prove. */
    class Proof(val safe: Set<Int>, val mines: Set<Int>)

    /** Proves cells safe or mined from the numbers in [open] alone; only the first cells found, for one step. */
    fun prove(s: Size, numbers: IntArray, open: Set<Int>, known: Set<Int> = emptySet()): Proof {
        class Rule(val cells: Set<Int>, val mines: Int)
        val rules = ArrayList<Rule>()
        for (i in open) {
            if (numbers[i] <= 0) continue
            val near = around(s, i).filter { it !in open }
            val left = near.filter { it !in known }.toSet()
            if (left.isNotEmpty()) rules += Rule(left, numbers[i] - near.count { it in known })
        }
        val safe = HashSet<Int>(); val mined = HashSet<Int>()
        for (r in rules) { if (r.mines == 0) safe += r.cells; if (r.mines == r.cells.size) mined += r.cells }
        if (safe.isNotEmpty() || mined.isNotEmpty()) return Proof(safe, mined)
        // Two numbers together: what the one has beyond the other.
        for (a in rules) for (b in rules) {
            if (a === b || a.cells.none { it in b.cells }) continue
            val only = b.cells - a.cells
            if (only.isEmpty()) continue
            if (only.size == b.mines - a.mines) { mined += only; safe += a.cells - b.cells }
            else if (b.cells.containsAll(a.cells) && a.mines == b.mines) safe += only
        }
        if (safe.isNotEmpty() || mined.isNotEmpty()) return Proof(safe, mined)
        // The count of all mines, at the end.
        val rest = (0 until s.cells).filter { it !in open && it !in known }
        val left = s.mines - known.size
        if (rest.isNotEmpty()) { if (left == 0) return Proof(rest.toSet(), emptySet()); if (left == rest.size) return Proof(emptySet(), rest.toSet()) }
        return Proof(emptySet(), emptySet())
    }

    /** True when the field can be opened from [first] by proof alone. */
    fun solvable(s: Size, mines: Set<Int>, first: Int): Boolean {
        val n = numbers(s, mines)
        val open = HashSet(spread(s, n, first) { it !in mines })
        val known = HashSet<Int>()
        while (open.size < s.cells - mines.size) {
            val p = prove(s, n, open, known)
            if (p.safe.isEmpty() && p.mines.isEmpty()) return false
            known += p.mines
            for (i in p.safe) if (i !in open) open += spread(s, n, i) { it !in open && it !in mines }
        }
        return true
    }

    /** Mines that leave [first] and the cells around it free. */
    fun lay(s: Size, first: Int, random: Random = Random.Default): Set<Int> {
        val free = around(s, first).toSet() + first
        val places = (0 until s.cells).filter { it !in free }
        var mines = places.shuffled(random).take(s.mines).toMutableSet()
        repeat(4_000) { round ->
            if (solvable(s, mines, first)) return mines
            // A few mines move; now and then a new field.
            if (round % 40 == 39) mines = places.shuffled(random).take(s.mines).toMutableSet()
            else repeat(2) { mines.remove(mines.random(random)); mines.add(places.filter { it !in mines }.random(random)) }
        }
        return mines
    }
}
