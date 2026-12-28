package io.github.ahmetdurmus1218.jarvis.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import io.github.ahmetdurmus1218.jarvis.core.knowledge.TextStore
import io.github.ahmetdurmus1218.jarvis.core.puzzles.Level
import io.github.ahmetdurmus1218.jarvis.core.puzzles.MinesGame
import io.github.ahmetdurmus1218.jarvis.core.puzzles.Nonogram
import io.github.ahmetdurmus1218.jarvis.core.puzzles.NonogramGame
import io.github.ahmetdurmus1218.jarvis.core.puzzles.PuzzleKind
import io.github.ahmetdurmus1218.jarvis.core.puzzles.PuzzleShelf
import io.github.ahmetdurmus1218.jarvis.core.puzzles.SudokuGame
import io.github.ahmetdurmus1218.jarvis.ui.screens.PuzzlePanel
import io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisTheme
import org.junit.Rule
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The puzzles played with finger, mouse and keyboard on a phone's and a PC's size (D153). Pictures: 70-… */
@OptIn(ExperimentalTestApi::class)
class PuzzleUiTest {
    @get:Rule
    val rule = createComposeRule()
    private val outDir = File("build/ui-screens").apply { mkdirs() }
    private val store = object : TextStore {
        val files = HashMap<String, String>()
        override fun read(name: String) = files[name]
        override fun write(name: String, text: String) { files[name] = text }
    }
    private var shelf = PuzzleShelf(store)
    private var ask by mutableStateOf<PuzzleKind.Ask?>(null)
    private var visit by mutableStateOf(0)
    private var closed = 0

    private fun show(width: Int = 360, height: Int = 760, theme: String = "jarvis") = rule.setContent {
        JarvisTheme(theme) { Box(Modifier.size(width.dp, height.dp).testTag("app")) { key(visit) { PuzzlePanel(shelf, ask) { closed++ } } } }
    }

    private fun shot(name: String) {
        rule.waitForIdle()
        val img = rule.onNodeWithTag("app").captureToImage().toAwtImage()
        val rgb = BufferedImage(img.width, img.height, BufferedImage.TYPE_INT_RGB).also { it.createGraphics().apply { drawImage(img, 0, 0, null); dispose() } }
        ImageIO.write(rgb, "jpg", File(outDir, "$name.jpg"))
    }

    private fun sees(t: String) = rule.onAllNodesWithText(t, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun wait(t: String) = rule.waitUntil(20_000) { sees(t) }
    private fun click(t: String) { rule.onNodeWithText(t).performClick(); rule.waitForIdle() }
    private fun board() = rule.onNodeWithTag("puzzle-board")

    /** The middle of a cell, from the places given to screen readers. */
    private fun at(name: String, columns: Int, i: Int): Offset {
        val prefix = "${i / columns + 1}. satır ${i % columns + 1}. sütun:"
        val cell = rule.onAllNodesWithContentDescription(prefix, substring = true).fetchSemanticsNodes()
            .single { n -> n.config[SemanticsProperties.ContentDescription].any { it.startsWith(prefix) } }.boundsInRoot
        val all = rule.onNodeWithTag("puzzle-board").fetchSemanticsNode().boundsInRoot
        assertTrue(cell.width > 15f, "$name: a cell is large enough (${cell.width})")
        return cell.center - all.topLeft
    }
    private fun tap(columns: Int, i: Int) { val p = at("tap", columns, i); board().performTouchInput { down(p); up() }; rule.waitForIdle() }
    private fun leaveAndComeBack(kind: PuzzleKind) { shelf = PuzzleShelf(store); ask = PuzzleKind.Ask(kind, null); visit++; rule.waitForIdle() }

    @Test
    fun sudokuFromTheListToTheEnd() {
        show()
        wait("Kare karalamaca")
        shot("70-bulmacalar")
        rule.onNodeWithContentDescription("Sudoku: Kolay").performClick()
        wait("boş kutu")
        val start = shelf.game(PuzzleKind.SUDOKU)!!
        val free = start.cells.indexOf(0)
        assertTrue(free >= 0)
        click("💡 İpucu") // the first hint fills one cell and says why
        val first = shelf.game(PuzzleKind.SUDOKU)!!
        assertEquals(1, first.hints)
        val cell = first.cells.indexOf(0)
        tap(9, cell)
        // A note, then the digit.
        click("✏ Not"); rule.onNodeWithContentDescription("Not 3").performClick(); rule.onNodeWithContentDescription("Not 5").performClick()
        rule.waitForIdle()
        assertEquals((1 shl 3) or (1 shl 5), shelf.game(PuzzleKind.SUDOKU)!!.notes[cell])
        shot("70-sudoku-not")
        click("✏ Not")
        val d = first.solution[cell]; val bad = d % 9 + 1
        rule.runOnIdle {}
        board().performKeyInput { pressKey(KEYS[bad - 1]) } // on the PC: typed
        rule.waitForIdle()
        assertEquals(bad, shelf.game(PuzzleKind.SUDOKU)!!.cells[cell])
        click("Kontrol et")
        wait("Bir kutu yanlış")
        shot("70-sudoku-yanlis")
        click("↩ Geri al")
        assertEquals(0, shelf.game(PuzzleKind.SUDOKU)!!.cells[cell])
        leaveAndComeBack(PuzzleKind.SUDOKU)
        assertEquals((1 shl 3) or (1 shl 5), shelf.game(PuzzleKind.SUDOKU)!!.notes[cell]) // nothing lost by closing
        tap(9, cell)
        var guard = 0
        while (!sees("Tebrikler")) { click("💡 İpucu"); assertTrue(guard++ < 82) }
        shot("70-sudoku-bitti")
        assertEquals(1, shelf.won(PuzzleKind.SUDOKU, Level.EASY))
        click("Yeni bulmaca"); wait("boş kutu")
        assertNotEquals(start.base, shelf.game(PuzzleKind.SUDOKU)!!.base)
        click("‹ Liste"); wait("1 tamamlandı"); wait("▶ Devam et")
        click("KAPAT"); assertEquals(1, closed)
    }

    @Test
    fun anUnfinishedGameIsNotThrownAwayByASentence() {
        val g = SudokuGame.new(Level.EASY, Random(1)).hint()!!.first
        shelf.keep(PuzzleKind.SUDOKU, g.saved)
        ask = PuzzleKind.Ask(PuzzleKind.SUDOKU, Level.HARD)
        show()
        wait("silinsin")
        shot("70-bulmaca-sor")
        assertEquals(g.saved, shelf.game(PuzzleKind.SUDOKU))
        click("Vazgeç")
        rule.onNodeWithContentDescription("Sudoku: Zor").performClick(); wait("silinsin")
        click("Yeni oyun"); wait("Zor ·")
        assertEquals(Level.HARD, shelf.game(PuzzleKind.SUDOKU)!!.level)
        shot("70-sudoku-zor")
    }

    @Test
    fun minesWithFingerAndMouse() {
        ask = PuzzleKind.Ask(PuzzleKind.MINES, Level.HARD)
        show()
        wait("ilk dokunuş")
        fun now() = MinesGame(shelf.game(PuzzleKind.MINES)!!)
        val c = now().size.columns
        tap(c, now().size.cells / 2)
        assertTrue(now().started && now().saved.cells.count { it == MinesGame.SHOWN } >= 9)
        val mine = (0 until now().size.cells).first { now().mine(it) }
        val p = at("mine", c, mine)
        board().performTouchInput { longClick(p) }; rule.waitForIdle()
        assertTrue(now().flagged(mine), "holding puts a flag")
        board().performMouseInput { moveTo(p); rightClick(p); exit() }; rule.waitForIdle()
        assertTrue(!now().flagged(mine), "the right button takes it off")
        click("🚩 Bayrak"); tap(c, mine); assertTrue(now().flagged(mine))
        repeat(6) { click("💡 İpucu") }
        shot("70-mayin")
        tap(c, mine); click("🚩 Bayrak"); tap(c, mine)
        wait("Mayına bastınız"); shot("70-mayin-patladi")
        click("↩ Geri al"); assertTrue(!now().over)
        var guard = 0
        while (!sees("Tebrikler")) { click("💡 İpucu"); assertTrue(guard++ < 300) }
        shot("70-mayin-bitti")
        assertEquals(1, shelf.won(PuzzleKind.MINES, Level.HARD))
    }

    @Test
    fun nonogramByDragging() {
        ask = PuzzleKind.Ask(PuzzleKind.NONOGRAM, Level.HARD)
        show()
        wait("12 × 12")
        fun now() = NonogramGame(shelf.game(PuzzleKind.NONOGRAM)!!)
        val from = at("from", 12, 0); val to = at("to", 12, 5)
        board().performTouchInput { swipe(from, to, 60) }; rule.waitForIdle()
        assertEquals(List(6) { Nonogram.BLACK }, now().saved.cells.take(6), "a quick finger misses no square")
        click("↩ Geri al")
        assertTrue(now().saved.cells.all { it == Nonogram.OPEN }, "one stroke is one step")
        val q = at("cross", 12, 30)
        board().performMouseInput { rightClick(q); exit() }; rule.waitForIdle()
        assertEquals(Nonogram.EMPTY, now().mark(30))
        click("↩ Geri al")
        repeat(12) { click("💡 İpucu") }
        val wrong = now().saved.cells.indices.first { now().mark(it) == Nonogram.OPEN && !now().picture.black[it] }
        tap(12, wrong); click("Kontrol et"); wait("Bir kare yanlış")
        shot("70-karalamaca")
        click("↩ Geri al")
        // A screen reader can press a square too.
        val r = "${wrong / 12 + 1}. satır ${wrong % 12 + 1}. sütun: boş"
        rule.onNodeWithContentDescription(r).performSemanticsAction(SemanticsActions.OnClick); rule.waitForIdle()
        assertEquals(Nonogram.BLACK, now().mark(wrong)); click("↩ Geri al")
        var guard = 0
        while (!sees("Tebrikler")) { click("💡 İpucu"); assertTrue(guard++ < 200) }
        wait("Resim: ")
        shot("70-karalamaca-bitti")
    }

    @Test
    fun everythingFitsOnASmallPhoneAWidePcAndInLight() {
        ask = PuzzleKind.Ask(PuzzleKind.MINES, Level.HARD)
        show(335, 600, "gunisigi")
        wait("ilk dokunuş"); tap(11, 90); shot("70-kucuk-mayin")
        for ((k, w) in listOf(PuzzleKind.SUDOKU to "boş kutu", PuzzleKind.NONOGRAM to "12 × 12")) {
            ask = PuzzleKind.Ask(k, Level.HARD); visit++; wait(w)
            for (t in listOf("↩ Geri al", "💡 İpucu", "Kontrol et")) assertNotNull(rule.onNodeWithText(t).fetchSemanticsNode().boundsInRoot.takeIf { it.bottom <= 600 * rule.density.density && it.right <= 335 * rule.density.density }, t)
            click("💡 İpucu"); shot("70-kucuk-${k.name.lowercase()}")
        }
    }

    @Test
    fun onTheWidePc() {
        ask = PuzzleKind.Ask(PuzzleKind.SUDOKU, Level.MEDIUM)
        show(1200, 760)
        wait("boş kutu")
        board().performKeyInput { pressKey(Key.DirectionRight) }
        shot("71-pc-sudoku")
    }

    private companion object {
        val KEYS = listOf(Key.One, Key.Two, Key.Three, Key.Four, Key.Five, Key.Six, Key.Seven, Key.Eight, Key.Nine)
    }
}
