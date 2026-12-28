package io.github.ahmetdurmus1218.jarvis.core.puzzles

import io.github.ahmetdurmus1218.jarvis.core.knowledge.TextStore
import io.github.ahmetdurmus1218.jarvis.core.text.Turkish
import kotlin.random.Random
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The three puzzles of Rick (D153): made here, in Turkish, without a model and without the internet. */
enum class PuzzleKind(val title: String, val note: String) {
    SUDOKU("Sudoku", "Her satır, sütun ve karede 1'den 9'a kadar her sayı bir kez bulunur."),
    MINES("Mayın tarlası", "Sayı, çevresindeki mayınları söyler. Tahmin gerekmez: her alan mantıkla açılır."),
    NONOGRAM("Kare karalamaca", "Sayılar art arda gelen siyah kareleri söyler; bitince bir resim çıkar."),
    ;

    companion object {
        private const val MINES_WORDS = "(?:mayin tarlasi|mayin tarlasini|mayin tarama|mayin oyunu)"
        private const val NONO_WORDS = "(?:kare karalamaca|kare karalamacayi|kare karalama|nonogram|nonogrami)"
        private const val SUDOKU_WORDS = "(?:sudoku|sudokuyu)"
        private const val OPEN = "(?:ac|acar misin|acsana|acalim|oyna|oynayalim|oynayayim|oynamak istiyorum|oynamak isterim|oynat|cozelim|cozmek istiyorum|cozeyim|goster|ver|baslat|baslatalim)"
        private const val SOFT = "(?:(?:bana|bir|bi|biraz|yeni|hadi|haydi|bugun|simdi|birlikte|kolay|orta|zor|seviye|bulmacasi|bulmacasini|oyunu|oyununu) )*"

        /** "Sudoku aç", "mayın tarlası oynayalım", "bulmaca": the puzzle asked for. Questions ("sudoku nedir") and programs to write are not. */
        fun asked(text: String): Ask? {
            val n = Turkish.normalize(text).replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim()
            fun wants(words: String) = Regex("^$SOFT$words(?: $SOFT)?(?: ?$OPEN)?(?: lutfen)?$").matches("$n ".trim())
            val level = when { Regex("\\bkolay\\b").containsMatchIn(n) -> Level.EASY; Regex("\\borta\\b").containsMatchIn(n) -> Level.MEDIUM; Regex("\\bzor\\b").containsMatchIn(n) -> Level.HARD; else -> null }
            return when {
                wants(SUDOKU_WORDS) -> Ask(SUDOKU, level)
                wants(MINES_WORDS) -> Ask(MINES, level)
                wants(NONO_WORDS) -> Ask(NONOGRAM, level)
                wants("(?:bulmaca|bulmacalar|bulmacalari|bulmacayi)") -> Ask(null, level)
                else -> null
            }
        }
    }

    /** [kind] null: the list of puzzles. [level]: a new one of this level. */
    data class Ask(val kind: PuzzleKind?, val level: Level?)
}

/** A game as it is kept between visits. [cells]: digits (sudoku), marks (others); [notes]: small digits as bits. */
@Serializable
data class SavedPuzzle(
    val level: Level,
    /** Sudoku: the printed digits. Mines: the mined cells (empty before the first tap). Nonogram: the picture. */
    val base: List<Int>,
    val solution: List<Int> = emptyList(),
    val cells: List<Int>,
    val notes: List<Int> = emptyList(),
    /** The name of a nonogram's picture. */
    val name: String = "",
    val hints: Int = 0,
    val over: Boolean = false,
    val won: Boolean = false,
)

/** The games in progress and how many were finished, sealed like the rest of Rick's data. */
class PuzzleShelf(private val store: TextStore) {
    @Serializable
    private data class Shelf(val games: Map<PuzzleKind, SavedPuzzle> = emptyMap(), val won: Map<String, Int> = emptyMap(), val drawn: Set<String> = emptySet())

    private val json = Json { ignoreUnknownKeys = true }
    private var shelf: Shelf = store.read(FILE)?.let { runCatching { json.decodeFromString<Shelf>(it) }.getOrNull() } ?: Shelf()

    fun game(kind: PuzzleKind): SavedPuzzle? = shelf.games[kind]
    fun won(kind: PuzzleKind, level: Level): Int = shelf.won["${kind.name}/${level.name}"] ?: 0
    /** Pictures already finished: a new one comes first. */
    fun drawn(name: String): Boolean = name in shelf.drawn

    fun keep(kind: PuzzleKind, game: SavedPuzzle) {
        val before = shelf.games[kind]
        var s = shelf.copy(games = shelf.games + (kind to game))
        if (game.won && before?.won != true) {
            val key = "${kind.name}/${game.level.name}"
            s = s.copy(won = s.won + (key to (s.won[key] ?: 0) + 1), drawn = if (kind == PuzzleKind.NONOGRAM) s.drawn + game.name else s.drawn)
        }
        shelf = s
        store.write(FILE, json.encodeToString(Shelf.serializer(), s))
    }

    private companion object { const val FILE = "puzzles.json" }
}

/** A sudoku being solved. Every change gives a new game, so "geri al" is the one before. */
class SudokuGame(val saved: SavedPuzzle) {
    fun digit(i: Int) = saved.cells[i]
    fun given(i: Int) = saved.base[i] != 0
    fun notes(i: Int) = saved.notes[i]
    val left: Int get() = saved.cells.count { it == 0 }
    val won get() = saved.won

    /** Cells whose digit stands twice in a row, a column or a box: seen without knowing the solution. */
    fun clashes(): Set<Int> = (0..80).filter { i -> digit(i) != 0 && Sudoku.peers(i).any { digit(it) == digit(i) } }.toSet()
    /** Filled in wrongly, for "Kontrol et". */
    fun wrong(): Set<Int> = (0..80).filter { digit(it) != 0 && digit(it) != saved.solution[it] }.toSet()
    /** True when all nine of [d] stand. */
    fun complete(d: Int) = (0..80).count { digit(it) == d } == 9

    fun put(i: Int, d: Int): SudokuGame {
        if (won || given(i)) return this
        val cells = saved.cells.toMutableList(); val notes = saved.notes.toMutableList()
        cells[i] = if (cells[i] == d) 0 else d
        notes[i] = 0
        if (cells[i] != 0) for (p in Sudoku.peers(i)) notes[p] = notes[p] and (1 shl d).inv()
        return SudokuGame(saved.copy(cells = cells, notes = notes, won = cells == saved.solution))
    }

    fun note(i: Int, d: Int): SudokuGame {
        if (won || given(i) || digit(i) != 0) return this
        return SudokuGame(saved.copy(notes = saved.notes.toMutableList().also { it[i] = it[i] xor (1 shl d) }))
    }

    fun clear(i: Int): SudokuGame =
        if (won || given(i)) this else SudokuGame(saved.copy(cells = saved.cells.toMutableList().also { it[i] = 0 }, notes = saved.notes.toMutableList().also { it[i] = 0 }))

    /** The next step and why; a wrong digit is shown before anything else. */
    fun hint(): Triple<SudokuGame, Int, String>? {
        if (won) return null
        wrong().firstOrNull()?.let { return Triple(this, it, "Önce şuna bakın: buradaki ${digit(it)} yanlış.") }
        val s = Sudoku.hint(saved.cells.toIntArray(), saved.solution.toIntArray()) ?: return null
        val g = put(s.cell, s.digit)
        return Triple(SudokuGame(g.saved.copy(hints = saved.hints + 1)), s.cell, s.why)
    }

    companion object {
        fun new(level: Level, random: Random = Random.Default): SudokuGame {
            val b = Sudoku.make(level, random)
            return SudokuGame(SavedPuzzle(level, b.clues.toList(), b.solution.toList(), b.clues.toList(), List(81) { 0 }))
        }
    }
}

/** A minefield being opened. */
class MinesGame(val saved: SavedPuzzle) {
    val size = Mines.size(saved.level)
    private val mines = saved.base.toSet()
    private val numbers by lazy { Mines.numbers(size, mines) }

    fun open(i: Int) = saved.cells[i] == SHOWN
    fun flagged(i: Int) = saved.cells[i] == FLAG
    fun mine(i: Int) = i in mines
    /** How many mines touch an open cell. */
    fun number(i: Int) = numbers[i]
    /** The mine that went off, or -1. */
    val burst: Int get() = if (saved.over && !saved.won) saved.cells.indexOf(BURST) else -1
    val won get() = saved.won
    val over get() = saved.over
    val started get() = mines.isNotEmpty()
    val left: Int get() = size.mines - saved.cells.count { it == FLAG }

    /** Opens [i]; on an open number whose flags are all set, the rest around it. The first tap lays the field. */
    fun tap(i: Int, random: Random = Random.Default): MinesGame {
        if (over || flagged(i)) return this
        if (!started) return MinesGame(saved.copy(base = Mines.lay(size, i, random).sorted())).tap(i)
        if (!open(i)) return opened(listOf(i))
        val near = Mines.around(size, i)
        if (number(i) == 0 || near.count(::flagged) != number(i)) return this
        val rest = near.filter { !open(it) && !flagged(it) }
        return if (rest.isEmpty()) this else opened(rest)
    }

    private fun opened(at: List<Int>): MinesGame {
        val cells = saved.cells.toMutableList()
        at.firstOrNull(::mine)?.let { cells[it] = BURST; return MinesGame(saved.copy(cells = cells, over = true)) }
        for (i in at) for (j in Mines.spread(size, numbers, i) { cells[it] != SHOWN }) cells[j] = SHOWN
        val won = cells.count { it == SHOWN } == size.cells - size.mines
        if (won) for (m in mines) cells[m] = FLAG
        return MinesGame(saved.copy(cells = cells, won = won, over = won))
    }

    fun flag(i: Int): MinesGame =
        if (over || open(i)) this else MinesGame(saved.copy(cells = saved.cells.toMutableList().also { it[i] = if (it[i] == FLAG) CLOSED else FLAG }))

    /** A cell that is proven, and why; a wrong flag first. */
    fun hint(random: Random = Random.Default): Triple<MinesGame, Int, String>? {
        if (over) return null
        if (!started) { val i = size.cells / 2; return Triple(tap(i, random), i, "İlk dokunuş her zaman güvenlidir; ortadan başladım.") }
        (0 until size.cells).firstOrNull { flagged(it) && !mine(it) }?.let { return Triple(this, it, "Önce şuna bakın: bu bayrak yanlış, burada mayın yok.") }
        val open = (0 until size.cells).filter(::open).toSet()
        val known = HashSet<Int>()
        while (true) {
            val p = Mines.prove(size, numbers, open, known)
            p.safe.firstOrNull { !open(it) }?.let { return Triple(MinesGame(opened(listOf(it)).saved.copy(hints = saved.hints + 1)), it, "Burası güvenli: çevresindeki sayılar bunu kesin söylüyor.") }
            val new = p.mines - known
            if (new.isEmpty()) return null
            known += new
        }
    }

    companion object {
        const val CLOSED = 0; const val SHOWN = 1; const val FLAG = 2; const val BURST = 3
        fun new(level: Level) = MinesGame(SavedPuzzle(level, emptyList(), cells = List(Mines.size(level).cells) { CLOSED }))
    }
}

/** A nonogram being drawn. */
class NonogramGame(val saved: SavedPuzzle) {
    val side: Int = kotlin.math.sqrt(saved.base.size.toDouble()).let { kotlin.math.round(it).toInt() }
    val picture = Nonogram.Picture(saved.name, side, side, BooleanArray(saved.base.size) { saved.base[it] == 1 })
    val won get() = saved.won

    fun mark(i: Int) = saved.cells[i]

    fun set(at: Collection<Int>, mark: Int): NonogramGame {
        if (won) return this
        val cells = saved.cells.toMutableList()
        for (i in at) cells[i] = mark
        val right = cells.indices.all { (cells[it] == Nonogram.BLACK) == picture.black[it] }
        return NonogramGame(saved.copy(cells = cells, won = right))
    }

    /** True when the black squares of a row (or column) are as its numbers say. */
    fun rowDone(r: Int) = Nonogram.clue((0 until side).map { mark(r * side + it) == Nonogram.BLACK }) == picture.rowClues[r]
    fun columnDone(c: Int) = Nonogram.clue((0 until side).map { mark(it * side + c) == Nonogram.BLACK }) == picture.columnClues[c]

    fun wrong(): Set<Int> = saved.cells.indices.filter { mark(it) != Nonogram.OPEN && (mark(it) == Nonogram.BLACK) != picture.black[it] }.toSet()

    /** One line filled in as far as it is certain; wrong squares first. */
    fun hint(): Triple<NonogramGame, Set<Int>, String>? {
        if (won) return null
        wrong().takeIf { it.isNotEmpty() }?.let { return Triple(this, it, "Önce işaretli karelere bakın: ${if (it.size == 1) "bu kare yanlış" else "bu ${it.size} kare yanlış"}.") }
        val s = Nonogram.hint(picture, saved.cells.toIntArray()) ?: return null
        var g = this
        for ((i, m) in s.cells) g = g.set(listOf(i), m)
        return Triple(NonogramGame(g.saved.copy(hints = saved.hints + 1)), s.cells.keys, s.why)
    }

    companion object {
        /** A picture not drawn yet; when all of the level are done, a pattern made on the spot. */
        fun new(level: Level, drawn: (String) -> Boolean, random: Random = Random.Default): NonogramGame {
            val p = NonogramPictures.of(level).filter { !drawn(it.name) }.randomOrNull(random)
                ?: Nonogram.pattern(NonogramPictures.of(level)[0].columns, random)
            return NonogramGame(SavedPuzzle(level, p.black.map { if (it) 1 else 0 }, cells = List(p.black.size) { Nonogram.OPEN }, name = p.name))
        }
    }
}
