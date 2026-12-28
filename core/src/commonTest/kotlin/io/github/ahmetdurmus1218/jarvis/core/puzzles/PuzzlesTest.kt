package io.github.ahmetdurmus1218.jarvis.core.puzzles

import io.github.ahmetdurmus1218.jarvis.core.knowledge.TextStore
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PuzzlesTest {
    private class Memory : TextStore {
        val files = HashMap<String, String>()
        override fun read(name: String) = files[name]
        override fun write(name: String, text: String) { files[name] = text }
    }

    // ---- sudoku ----

    @Test
    fun everySudokuHasOneSolutionAndTheAskedDifficulty() {
        for (level in Level.entries) repeat(8) { seed ->
            val b = Sudoku.make(level, Random(seed))
            assertEquals(1, Sudoku.count(b.clues), "$level $seed")
            assertTrue(Sudoku.GROUPS.all { g -> g.map { b.solution[it] }.toSet() == (1..9).toSet() })
            assertTrue((0..80).all { b.clues[it] == 0 || b.clues[it] == b.solution[it] })
            assertEquals(if (level == Level.HARD) 2 else 1, Sudoku.grade(b.clues), "$level $seed")
            val clues = b.clues.count { it != 0 }
            assertTrue(clues in when (level) { Level.EASY -> 38..42; Level.MEDIUM -> 30..33; Level.HARD -> 22..29 }, "$level $clues")
        }
    }

    @Test
    fun aSudokuCanBeSolvedWithHintsAlone() {
        for (level in Level.entries) {
            var g = SudokuGame.new(level, Random(3))
            var n = 0
            while (!g.won) {
                val (next, cell, why) = assertNotNull(g.hint())
                assertEquals(next.saved.solution[cell], next.digit(cell))
                assertTrue(why.endsWith("."))
                g = next; n++
            }
            assertEquals(n, g.saved.hints)
            assertNull(g.hint())
        }
    }

    @Test
    fun sudokuMovesNotesAndMistakes() {
        val g = SudokuGame.new(Level.EASY, Random(5))
        val given = (0..80).first(g::given); val free = (0..80).first { !g.given(it) }
        assertEquals(g.saved, g.put(given, 1).saved)
        val peer = Sudoku.peers(free).first { !g.given(it) }
        val right = g.saved.solution[free]
        val noted = g.note(peer, right).note(free, 1).note(free, 2)
        assertEquals(0b110, noted.notes(free))
        assertEquals(0b100, noted.note(free, 1).notes(free))
        val put = noted.put(free, right)
        // The digit is set: its own notes go, and the digit's note in the same row, column or box too.
        assertEquals(0, put.notes(free)); assertEquals(0, put.notes(peer))
        assertEquals(0, put.put(free, right).digit(free))
        val bad = (1..9).first { d -> d != right && Sudoku.peers(free).any { g.digit(it) == d } }
        val wrong = g.put(free, bad)
        assertTrue(free in wrong.clashes() && wrong.wrong() == setOf(free))
        val (same, cell, why) = wrong.hint()!!
        assertEquals(free, cell); assertTrue("yanlış" in why); assertEquals(wrong.saved, same.saved)
        assertEquals(0, wrong.clear(free).digit(free))
    }

    // ---- mines ----

    @Test
    fun noMinefieldNeedsAGuess() {
        for (level in Level.entries) {
            val s = Mines.size(level)
            for (first in listOf(0, s.cells / 2, s.cells - 1, s.columns)) {
                val m = Mines.lay(s, first, Random(first + 11))
                assertEquals(s.mines, m.size)
                assertTrue(first !in m && Mines.around(s, first).none { it in m })
                assertTrue(Mines.solvable(s, m, first), "$level $first")
            }
        }
    }

    @Test
    fun aMinefieldCanBeOpenedWithHintsAlone() {
        for (level in Level.entries) {
            var g = MinesGame.new(level); var n = 0
            while (!g.over) { g = assertNotNull(g.hint(Random(4)), "$level").first; assertTrue(n++ < 400) }
            assertTrue(g.won); assertEquals(0, g.left)
        }
    }

    @Test
    fun minesTapFlagAndOpenAround() {
        val start = MinesGame.new(Level.EASY)
        val g = start.tap(40, Random(2))
        assertTrue(g.open(40) && g.number(40) == 0 && !g.over)
        assertEquals(10, g.left)
        val mine = (0..80).first(g::mine)
        val flagged = g.flag(mine)
        assertEquals(9, flagged.left)
        assertEquals(flagged.saved, flagged.tap(mine).saved) // a flagged cell does not open
        val lost = g.tap(mine)
        assertTrue(lost.over && !lost.won && lost.burst == mine)
        // An open number whose mines are flagged opens the rest around it.
        val number = (0..80).first { i -> g.open(i) && g.number(i) > 0 && Mines.around(g.size, i).any { !g.open(it) && !g.mine(it) } }
        var all = g
        for (i in Mines.around(g.size, number)) if (g.mine(i)) all = all.flag(i)
        val opened = all.tap(number)
        assertTrue(Mines.around(g.size, number).all { opened.open(it) || opened.flagged(it) } && !opened.over)
        // Without the flags it does nothing.
        assertEquals(g.saved, g.tap(number).saved)
        val bad = (0..80).first { !g.open(it) && !g.mine(it) }
        assertTrue("yanlış" in g.flag(bad).hint()!!.third)
    }

    // ---- nonogram ----

    @Test
    fun everyPictureIsFoundLineByLine() {
        val names = HashSet<String>()
        for ((level, side) in listOf(Level.EASY to 8, Level.MEDIUM to 10, Level.HARD to 12)) {
            val all = NonogramPictures.of(level)
            assertTrue(all.size >= 8)
            for (p in all) {
                assertEquals(side to side, p.columns to p.rows, p.name)
                assertEquals(side * side, p.black.size, p.name)
                assertTrue(Nonogram.solvable(p), p.name)
                assertTrue(names.add(p.name), p.name)
                // The numbers beside and above must fit on a phone.
                assertTrue((p.rowClues + p.columnClues).all { it.size <= 5 }, p.name)
            }
            repeat(3) { assertTrue(Nonogram.solvable(Nonogram.pattern(side, Random(it)))) }
        }
    }

    @Test
    fun settlesALine() {
        fun line(s: String) = IntArray(s.length) { when (s[it]) { '#' -> 1; '.' -> 2; else -> 0 } }
        fun text(a: IntArray?) = a?.joinToString("") { "?#."[it].toString() }
        assertEquals("?###?", text(Nonogram.settle(line("?????"), listOf(4))))
        assertEquals("##.##", text(Nonogram.settle(line("?????"), listOf(2, 2))))
        assertEquals(".....", text(Nonogram.settle(line("?????"), listOf(0))))
        assertEquals("##...", text(Nonogram.settle(line("#????"), listOf(2))))
        assertNull(Nonogram.settle(line("#.#??"), listOf(3)))
        assertEquals(listOf(2, 1), Nonogram.clue(listOf(true, true, false, true)))
    }

    @Test
    fun aNonogramCanBeFinishedWithHintsAloneAndNewOnesComeFirst() {
        val drawn = HashSet<String>()
        repeat(NonogramPictures.of(Level.EASY).size) {
            var g = NonogramGame.new(Level.EASY, { it in drawn }, Random(it))
            assertTrue(drawn.add(g.picture.name))
            var n = 0
            while (!g.won) { g = assertNotNull(g.hint()).first; assertTrue(n++ < 60) }
            assertTrue((0 until 8).all { g.rowDone(it) && g.columnDone(it) })
        }
        assertEquals("Desen", NonogramGame.new(Level.EASY, { it in drawn }, Random(1)).picture.name)
    }

    @Test
    fun aWrongSquareIsShownFirst() {
        val g = NonogramGame.new(Level.MEDIUM, { false }, Random(1))
        val i = g.picture.black.indexOfFirst { !it }
        val (_, cells, why) = g.set(listOf(i), Nonogram.BLACK).hint()!!
        assertEquals(setOf(i), cells); assertTrue("yanlış" in why)
    }

    // ---- kept between visits, asked for in words ----

    @Test
    fun gamesAreKeptAndCountedOnce() {
        val store = Memory()
        val shelf = PuzzleShelf(store)
        assertNull(shelf.game(PuzzleKind.SUDOKU))
        var g = SudokuGame.new(Level.EASY, Random(8)); while (!g.won) g = g.hint()!!.first
        shelf.keep(PuzzleKind.SUDOKU, g.saved); shelf.keep(PuzzleKind.SUDOKU, g.saved)
        val mines = MinesGame.new(Level.HARD).tap(5, Random(1))
        shelf.keep(PuzzleKind.MINES, mines.saved)
        val again = PuzzleShelf(store)
        assertEquals(1, again.won(PuzzleKind.SUDOKU, Level.EASY)); assertEquals(0, again.won(PuzzleKind.MINES, Level.HARD))
        assertEquals(mines.saved, again.game(PuzzleKind.MINES))
        assertNotEquals(mines.saved, MinesGame(again.game(PuzzleKind.MINES)!!).hint()!!.first.saved)
        store.files["puzzles.json"] = "{bozuk"
        assertNull(PuzzleShelf(store).game(PuzzleKind.SUDOKU)) // a damaged file: a fresh start, no crash
    }

    @Test
    fun understandsWhichPuzzleIsWanted() {
        fun ask(s: String) = PuzzleKind.asked(s)
        for (s in listOf("sudoku", "Sudoku aç", "bana sudoku ver", "hadi sudoku oynayalım", "sudoku oynamak istiyorum", "sudoku çözelim")) assertEquals(PuzzleKind.Ask(PuzzleKind.SUDOKU, null), ask(s), s)
        assertEquals(PuzzleKind.Ask(PuzzleKind.SUDOKU, Level.HARD), ask("zor bir sudoku aç"))
        assertEquals(PuzzleKind.Ask(PuzzleKind.MINES, null), ask("mayın tarlası oynayalım"))
        assertEquals(PuzzleKind.Ask(PuzzleKind.MINES, Level.EASY), ask("kolay mayın tarlası"))
        assertEquals(PuzzleKind.Ask(PuzzleKind.NONOGRAM, null), ask("kare karalamaca aç"))
        for (s in listOf("bulmaca", "bulmaca aç", "bulmacaları göster", "bulmaca çözelim")) assertEquals(PuzzleKind.Ask(null, null), ask(s), s)
        for (s in listOf(
            "sudoku nedir", "sudoku nasıl oynanır", "sudoku oyunu yap", "bana sudoku programı yaz", "bilmece sor", "mayın tarlası nerede", "mayın tarlasına giren asker",
            "sudoku taktikleri ver bana detaylı", "bulmaca eki olan gazeteler", "kapat",
        )) assertNull(ask(s), s)
        assertFalse(PuzzleKind.asked("") != null)
    }
}
