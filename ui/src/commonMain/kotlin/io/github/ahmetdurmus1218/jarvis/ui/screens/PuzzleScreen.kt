package io.github.ahmetdurmus1218.jarvis.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.ahmetdurmus1218.jarvis.core.puzzles.Level
import io.github.ahmetdurmus1218.jarvis.core.puzzles.Mines
import io.github.ahmetdurmus1218.jarvis.core.puzzles.MinesGame
import io.github.ahmetdurmus1218.jarvis.core.puzzles.Nonogram
import io.github.ahmetdurmus1218.jarvis.core.puzzles.NonogramGame
import io.github.ahmetdurmus1218.jarvis.core.puzzles.PuzzleKind
import io.github.ahmetdurmus1218.jarvis.core.puzzles.PuzzleShelf
import io.github.ahmetdurmus1218.jarvis.core.puzzles.SavedPuzzle
import io.github.ahmetdurmus1218.jarvis.core.puzzles.Sudoku
import io.github.ahmetdurmus1218.jarvis.core.puzzles.SudokuGame
import io.github.ahmetdurmus1218.jarvis.ui.fx.moving
import io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Bulmacalar (D153): the list, or the game asked for ("sudoku aç"). Every move is kept, so closing loses nothing. */
@Composable
fun PuzzlePanel(shelf: PuzzleShelf, ask: PuzzleKind.Ask?, onClose: () -> Unit) {
    // "Zor sudoku aç" with another one half done: asked first, nothing is lost by a sentence.
    val (firstKind, firstLevel, firstSure) = remember(ask) {
        val k = ask?.kind
        val open = k?.let(shelf::game)?.takeIf { !it.over && !it.won }
        when {
            k == null -> Triple(null, null, null)
            open == null -> Triple(k, ask.level ?: Level.EASY, null)
            ask.level == null || ask.level == open.level -> Triple(k, null, null)
            underway(k, open) -> Triple(null, null, k to ask.level!!)
            else -> Triple(k, ask.level, null)
        }
    }
    var kind by remember(ask) { mutableStateOf<PuzzleKind?>(firstKind) }
    // A new game being made: which level, and for which puzzle.
    var wanted by remember(ask) { mutableStateOf<Level?>(firstLevel) }
    // "Yarım kalan oyun silinsin mi?"
    var sure by remember(ask) { mutableStateOf<Pair<PuzzleKind, Level>?>(firstSure) }
    fun begin(k: PuzzleKind, l: Level) { kind = k; wanted = l; sure = null }
    // One party for every puzzle solved just now (D163).
    var party by remember { mutableStateOf(0) }
    LaunchedEffect(kind, wanted) {
        val k = kind; val l = wanted
        if (k == null || l == null) return@LaunchedEffect
        val made = withContext(Dispatchers.Default) {
            when (k) {
                PuzzleKind.SUDOKU -> SudokuGame.new(l).saved
                PuzzleKind.MINES -> MinesGame.new(l).saved
                PuzzleKind.NONOGRAM -> NonogramGame.new(l, shelf::drawn).saved
            }
        }
        shelf.keep(k, made)
        wanted = null
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        // The dark around the panel is a thing of its own: a clickable parent would make the whole board one button for screen readers.
        Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.6f)).clickable(interactionSource = null, indication = null, onClickLabel = "Kapat", onClick = onClose))
        Column(
            Modifier.widthIn(max = 560.dp).fillMaxWidth().then(if (kind == null) Modifier else Modifier.fillMaxHeight()).padding(10.dp)
                .background(JarvisColors.Surface, RoundedCornerShape(18.dp))
                .border(1.dp, JarvisColors.GlassBorder, RoundedCornerShape(18.dp))
                .pointerInput(Unit) { detectTapGestures { } }
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val k = kind
                if (k != null) TextButton(onClick = { kind = null; wanted = null }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("‹ Liste", color = JarvisColors.TextDim, fontSize = 12.sp) }
                Text(
                    k?.title ?: "🧩 BULMACALAR", color = JarvisColors.Cyan, modifier = Modifier.weight(1f), maxLines = 1,
                    fontFamily = if (k == null) FontFamily.Monospace else null, letterSpacing = if (k == null) 3.sp else 0.sp, fontWeight = if (k == null) null else FontWeight.SemiBold,
                )
                TextButton(onClick = onClose) { Text("KAPAT", color = JarvisColors.TextDim, fontSize = 11.sp) }
            }
            val k = kind
            val game = if (k != null && wanted == null) shelf.game(k) else null
            when {
                k == null -> PuzzleList(shelf, onOpen = { kind = it }) { p, l ->
                    if (shelf.game(p)?.let { !it.over && !it.won && underway(p, it) } == true) sure = p to l else begin(p, l)
                }
                game == null -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { Text("Hazırlanıyor…", color = JarvisColors.TextDim) }
                else -> {
                    val keep: (SavedPuzzle) -> Unit = { if (it.won && shelf.game(k)?.won != true) party++; shelf.keep(k, it) }
                    val next: () -> Unit = { begin(k, game.level) }
                    when (k) {
                        PuzzleKind.SUDOKU -> SudokuView(game, keep, next)
                        PuzzleKind.MINES -> MinesView(game, keep, next)
                        PuzzleKind.NONOGRAM -> NonogramView(game, keep, next)
                    }
                }
            }
            sure?.let { (p, l) ->
                Text("Yarım kalan ${p.title.lowercase()} silinsin, yenisi başlasın mı?", color = JarvisColors.Text, fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { begin(p, l) }) { Text("Yeni oyun") }
                    OutlinedButton(onClick = { sure = null }) { Text("Vazgeç") }
                }
            }
        }
        if (party > 0) androidx.compose.runtime.key(party) { io.github.ahmetdurmus1218.jarvis.ui.fx.Confetti(Modifier.matchParentSize()) }
    }
}

private fun underway(k: PuzzleKind, s: SavedPuzzle) = if (k == PuzzleKind.SUDOKU) s.cells != s.base || s.notes.any { it != 0 } else s.cells.any { it != 0 }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.PuzzleList(shelf: PuzzleShelf, onOpen: (PuzzleKind) -> Unit, onNew: (PuzzleKind, Level) -> Unit) {
    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (k in PuzzleKind.entries) Column(
            Modifier.fillMaxWidth().background(JarvisColors.SurfaceHigh, RoundedCornerShape(14.dp)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val saved = shelf.game(k)
            val done = Level.entries.sumOf { shelf.won(k, it) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(k.title, color = JarvisColors.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                if (done > 0) Text("$done tamamlandı", color = JarvisColors.TextDim, fontSize = 11.sp)
            }
            Text(k.note, color = JarvisColors.TextDim, fontSize = 12.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (saved != null && !saved.over && !saved.won) Chip("▶ Devam et", on = true) { onOpen(k) }
                for (l in Level.entries) Chip(l.label, name = "${k.title}: ${l.label}") { onNew(k, l) }
            }
        }
        Text("Rick bunları kendisi hazırlar; internet ve model gerekmez.", color = JarvisColors.TextDim, fontSize = 11.sp)
    }
}

/** A small button; [on]: its mode is on. */
@Composable
private fun Chip(label: String, on: Boolean = false, enabled: Boolean = true, name: String? = null, onClick: () -> Unit) {
    val m = if (name == null) Modifier else Modifier.semantics { contentDescription = name }
    val pad = PaddingValues(horizontal = 12.dp)
    if (on) Button(onClick, m.heightIn(min = 40.dp), enabled = enabled, contentPadding = pad) { Text(label, fontSize = 13.sp, maxLines = 1) }
    else OutlinedButton(onClick, m.heightIn(min = 40.dp), enabled = enabled, contentPadding = pad) { Text(label, fontSize = 13.sp, maxLines = 1, color = if (enabled) JarvisColors.Text else JarvisColors.TextDim) }
}

/** What stands above the board: how far it is, and what a hint or a check said. */
@Composable
private fun Status(line: String, said: String?, won: Boolean) {
    Text(line, color = JarvisColors.TextDim, fontSize = 12.sp)
    // Two lines are kept free, so the board does not jump when something is said.
    Text(
        said.orEmpty(), color = if (won) JarvisColors.Green else JarvisColors.Text, fontSize = 13.sp, minLines = 2, maxLines = 3,
        fontWeight = if (won) FontWeight.SemiBold else null, modifier = Modifier.fillMaxWidth().testTag("puzzle-said"),
    )
}

private class Touch(val cell: Int, val secondary: Boolean)

/** The board's square with a drawing of [columns] × [rows] cells and [edge] cells of room left and above for numbers. */
@Composable
private fun ColumnScope.Board(
    columns: Int, rows: Int, describe: (Int) -> String, onTap: (Touch) -> Unit, modifier: Modifier = Modifier,
    edgeX: Float = 0f, edgeY: Float = 0f, onLong: ((Int) -> Unit)? = null, onDraw: ((cell: Int, first: Boolean, secondary: Boolean) -> Unit)? = null,
    draw: DrawScope.(cell: Float, left: Float, top: Float) -> Unit,
) {
    val tap by rememberUpdatedState(onTap); val long by rememberUpdatedState(onLong); val stroke by rememberUpdatedState(onDraw)
    val haptic = LocalHapticFeedback.current
    BoxWithConstraints(modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        val d = LocalDensity.current
        val cell = with(d) { minOf(maxWidth.toPx() / (columns + edgeX), maxHeight.toPx() / (rows + edgeY), 64.dp.toPx()) }
        val wide = with(d) { (cell * (columns + edgeX)).toDp() }; val high = with(d) { (cell * (rows + edgeY)).toDp() }
        val left = cell * edgeX; val top = cell * edgeY
        fun at(p: Offset): Int? {
            val x = kotlin.math.floor((p.x - left) / cell).toInt(); val y = kotlin.math.floor((p.y - top) / cell).toInt()
            return if (x in 0 until columns && y in 0 until rows) y * columns + x else null
        }
        Box(
            Modifier.size(wide, high).testTag("puzzle-board").pointerInput(columns, rows, cell) {
                awaitEachGesture {
                    // Not awaitFirstDown: on the PC it does not see the right button.
                    var e = awaitPointerEvent()
                    while (e.type != PointerEventType.Press) e = awaitPointerEvent()
                    val down = e.changes.first()
                    val from = at(down.position) ?: return@awaitEachGesture
                    val secondary = e.buttons.isSecondaryPressed
                    down.consume()
                    val paint = stroke
                    if (paint != null) {
                        paint(from, true, secondary)
                        var last = down.position
                        while (true) {
                            val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (!c.pressed) break
                            if (c.positionChanged()) {
                                // A quick finger skips squares: every one on its way counts.
                                val steps = ((c.position - last).getDistance() / (cell / 2)).toInt() + 1
                                for (s in 1..steps) at(last + (c.position - last) * (s.toFloat() / steps))?.let { paint(it, false, secondary) }
                                last = c.position
                            }
                            c.consume()
                        }
                        return@awaitEachGesture
                    }
                    val held = long
                    var up = false
                    suspend fun androidx.compose.ui.input.pointer.AwaitPointerEventScope.release() {
                        while (true) {
                            val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: return
                            if (!c.pressed) { up = at(c.position) == from; return }
                            if (at(c.position) != from) return
                        }
                    }
                    if (held == null || secondary) release() else try {
                        withTimeout(viewConfiguration.longPressTimeoutMillis) { release() }
                    } catch (_: PointerEventTimeoutCancellationException) {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        held(from)
                        while (currentEvent.changes.any { it.pressed }) awaitPointerEvent().changes.forEach { it.consume() }
                        return@awaitEachGesture
                    }
                    if (up) tap(Touch(from, secondary))
                }
            },
        ) {
            Canvas(Modifier.fillMaxSize()) { draw(cell, left, top) }
            // One named place per cell, so screen readers can play too.
            val side = with(d) { cell.toDp() }
            for (i in 0 until columns * rows) Box(
                Modifier.offset(with(d) { (left + i % columns * cell).toDp() }, with(d) { (top + i / columns * cell).toDp() }).size(side).semantics(mergeDescendants = true) {
                    contentDescription = describe(i)
                    onClick { tap(Touch(i, false)); true }
                },
            )
        }
    }
}

private fun DrawScope.word(m: TextMeasurer, text: String, middle: Offset, px: Float, color: Color, weight: FontWeight = FontWeight.Normal) {
    val t = m.measure(text, TextStyle(color = color, fontSize = (px / (density * fontScale)).sp, fontWeight = weight), softWrap = false, maxLines = 1)
    drawText(t, topLeft = Offset(middle.x - t.size.width / 2f, middle.y - t.size.height / 2f))
}

private fun place(i: Int, columns: Int) = "${i / columns + 1}. satır ${i % columns + 1}. sütun"

// ---- sudoku ----

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.SudokuView(saved: SavedPuzzle, keep: (SavedPuzzle) -> Unit, next: () -> Unit) {
    var g by remember { mutableStateOf(SudokuGame(saved)) }
    val undo = remember { mutableStateListOf<SudokuGame>() }
    var at by remember { mutableStateOf<Int?>(null) }
    var notes by remember { mutableStateOf(false) }
    var said by remember { mutableStateOf<String?>(null) }
    var marked by remember { mutableStateOf<Set<Int>>(emptySet()) }
    val focus = remember { FocusRequester() }
    val m = rememberTextMeasurer(64)
    fun move(n: SudokuGame) {
        if (n.saved == g.saved) return
        undo += g; g = n; marked = emptySet(); said = null; keep(n.saved)
    }
    fun digit(d: Int) { val i = at ?: run { said = "Önce bir kutuya dokunun."; return }; move(if (notes) g.note(i, d) else g.put(i, d)) }
    // The keyboard stays with the board, also after a button was pressed with the mouse.
    LaunchedEffect(g, notes, at, marked) { runCatching { focus.requestFocus() } }

    Status(
        "${saved.level.label} · ${if (g.won) "tamamlandı" else "${g.left} boş kutu"}" + if (g.saved.hints > 0) " · ${g.saved.hints} ipucu" else "",
        if (g.won) "Tebrikler, sudoku tamam!" else said, g.won,
    )
    val clashes = g.clashes()
    Board(
        9, 9,
        describe = { i -> "${place(i, 9)}: " + if (g.digit(i) != 0) "${g.digit(i)}" + (if (g.given(i)) ", verilen" else "") + (if (i in clashes) ", çakışıyor" else "") else "boş" },
        onTap = { at = it.cell },
        modifier = Modifier.focusRequester(focus).focusable().onKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
            val d = DIGITS.indexOf(e.key).takeIf { it >= 0 }?.plus(1) ?: PAD.indexOf(e.key).takeIf { it >= 0 }?.plus(1)
            val i = at ?: 40
            when {
                d != null -> digit(d)
                e.key == Key.Backspace || e.key == Key.Delete || e.key == Key.Zero -> at?.let { move(g.clear(it)) }
                e.key == Key.N -> notes = !notes
                e.key == Key.DirectionLeft -> at = if (i % 9 > 0) i - 1 else i
                e.key == Key.DirectionRight -> at = if (i % 9 < 8) i + 1 else i
                e.key == Key.DirectionUp -> at = if (i >= 9) i - 9 else i
                e.key == Key.DirectionDown -> at = if (i < 72) i + 9 else i
                else -> return@onKeyEvent false
            }
            true
        },
    ) { c, _, _ ->
        val same = at?.let(g::digit) ?: 0
        val near = at?.let { Sudoku.peers(it).toSet() }.orEmpty()
        for (i in 0..80) {
            val o = Offset(i % 9 * c, i / 9 * c)
            val back = when {
                i in marked -> JarvisColors.Amber.copy(alpha = 0.35f)
                i == at -> JarvisColors.Text.copy(alpha = 0.30f)
                i in clashes && !g.given(i) -> JarvisColors.Red.copy(alpha = 0.28f)
                same != 0 && g.digit(i) == same -> JarvisColors.Text.copy(alpha = 0.30f)
                g.given(i) -> JarvisColors.Text.copy(alpha = if (i in near) 0.16f else 0.10f)
                i in near -> JarvisColors.Text.copy(alpha = 0.05f)
                else -> null
            }
            if (back != null) drawRect(back, o, Size(c, c))
            val mid = Offset(o.x + c / 2, o.y + c / 2)
            val d = g.digit(i)
            if (d != 0) {
                word(m, "$d", mid, c * 0.6f, JarvisColors.Text, if (g.given(i)) FontWeight.Bold else FontWeight.Light)
                // Not by colour alone: a clash is also underlined.
                if (i in clashes) drawLine(JarvisColors.Red, Offset(o.x + c * 0.25f, o.y + c * 0.88f), Offset(o.x + c * 0.75f, o.y + c * 0.88f), c * 0.06f)
            } else for (n in 1..9) if (g.notes(i) and (1 shl n) != 0) {
                word(m, "$n", Offset(o.x + c * (0.2f + (n - 1) % 3 * 0.3f), o.y + c * (0.2f + (n - 1) / 3 * 0.3f)), c * 0.27f, JarvisColors.TextDim)
            }
        }
        // The accent may be red, which means "wrong" here: the chosen cell has a frame, not a coloured ground.
        val chosen = at
        for (k in 0..9) {
            val thick = if (k % 3 == 0) c * 0.05f else c * 0.018f
            val color = if (k % 3 == 0) JarvisColors.Text.copy(alpha = 0.75f) else JarvisColors.TextDim.copy(alpha = 0.45f)
            val p = (k * c).coerceIn(thick / 2, 9 * c - thick / 2)
            drawLine(color, Offset(p, 0f), Offset(p, 9 * c), thick); drawLine(color, Offset(0f, p), Offset(9 * c, p), thick)
        }
        if (chosen != null) drawRect(JarvisColors.Cyan, Offset(chosen % 9 * c + c * 0.05f, chosen / 9 * c + c * 0.05f), Size(c * 0.9f, c * 0.9f), style = Stroke(c * 0.08f))
    }
    if (g.won) { Won(next); return }
    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        for (d in 1..9) {
            val full = g.complete(d)
            Box(
                Modifier.weight(1f).heightIn(min = 46.dp).background(if (full) Color.Transparent else JarvisColors.SurfaceHigh, RoundedCornerShape(10.dp))
                    .border(1.dp, if (notes) JarvisColors.Cyan else JarvisColors.GlassBorder, RoundedCornerShape(10.dp))
                    .clickable(enabled = !full || notes) { digit(d) }.semantics { contentDescription = if (notes) "Not $d" else "Sayı $d" },
                contentAlignment = Alignment.Center,
            ) { Text("$d", fontSize = if (notes) 15.sp else 20.sp, color = if (full) JarvisColors.TextDim.copy(alpha = 0.5f) else JarvisColors.Text) }
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Chip("✏ Not", on = notes) { notes = !notes }
        Chip("Sil", enabled = at?.let { !g.given(it) && (g.digit(it) != 0 || g.notes(it) != 0) } == true) { at?.let { move(g.clear(it)) } }
        Chip("↩ Geri al", enabled = undo.isNotEmpty()) { g = undo.removeAt(undo.lastIndex); marked = emptySet(); said = null; keep(g.saved) }
        Chip("💡 İpucu") {
            g.hint()?.let { (n, cell, why) -> move(n); at = cell; marked = setOf(cell); said = why }
        }
        Chip("Kontrol et") {
            val w = g.wrong(); marked = w
            said = if (w.isEmpty()) "Şu ana kadar yanlış yok." else if (w.size == 1) "Bir kutu yanlış; işaretledim." else "${w.size} kutu yanlış; işaretledim."
        }
    }
}

private val DIGITS = listOf(Key.One, Key.Two, Key.Three, Key.Four, Key.Five, Key.Six, Key.Seven, Key.Eight, Key.Nine)
private val PAD = listOf(Key.NumPad1, Key.NumPad2, Key.NumPad3, Key.NumPad4, Key.NumPad5, Key.NumPad6, Key.NumPad7, Key.NumPad8, Key.NumPad9)

@Composable
private fun Won(next: () -> Unit) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { Button(onClick = next) { Text("Yeni bulmaca") } }
}

// ---- mines ----

private val NUMBERS_DARK = listOf(0xFF8FB4FF, 0xFF7BD88F, 0xFFFF8A80, 0xFFC9A6FF, 0xFFFFB547, 0xFF5CE1E6, 0xFFF5F5F7, 0xFFB0B0B0).map(::Color)
private val NUMBERS_LIGHT = listOf(0xFF1B4FD6, 0xFF138A4F, 0xFFC62828, 0xFF6A1B9A, 0xFFA65A00, 0xFF00798A, 0xFF222222, 0xFF555555).map(::Color)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.MinesView(saved: SavedPuzzle, keep: (SavedPuzzle) -> Unit, next: () -> Unit) {
    var g by remember { mutableStateOf(MinesGame(saved)) }
    val undo = remember { mutableStateListOf<MinesGame>() }
    var flags by remember { mutableStateOf(false) }
    var said by remember { mutableStateOf<String?>(null) }
    var marked by remember { mutableStateOf(-1) }
    val m = rememberTextMeasurer(16)
    val s = g.size
    fun move(n: MinesGame) {
        if (n.saved == g.saved) return
        // The field is laid by the first tap: going back before it would change nothing.
        if (g.started) undo += g
        g = n; marked = -1; said = null; keep(n.saved)
    }
    Status(
        "${saved.level.label} · ${g.left} mayın kaldı" + if (g.saved.hints > 0) " · ${g.saved.hints} ipucu" else "",
        when {
            g.won -> "Tebrikler, tarla temiz!"
            g.over -> "Mayına bastınız. Geri alıp sürdürebilirsiniz."
            said != null -> said
            !g.started -> "Bir kareye dokunun; ilk dokunuş hep güvenlidir. Basılı tutmak (sağ tık) bayrak koyar."
            else -> "Bayrakları tam olan bir sayıya dokunmak çevresini açar."
        }, g.won,
    )
    Board(
        s.columns, s.rows,
        describe = { i -> "${place(i, s.columns)}: " + when { i == g.burst -> "patlayan mayın"; g.flagged(i) -> "bayraklı"; g.open(i) -> if (g.number(i) == 0) "boş" else "${g.number(i)}"; else -> "kapalı" } },
        onTap = { t -> move(if (t.secondary || (flags && !g.open(t.cell))) g.flag(t.cell) else g.tap(t.cell)) },
        onLong = { i -> move(g.flag(i)) },
    ) { c, _, _ ->
        val colors = if (JarvisColors.palette.light) NUMBERS_LIGHT else NUMBERS_DARK
        for (i in 0 until s.cells) {
            val o = Offset(i % s.columns * c + c * 0.04f, i / s.columns * c + c * 0.04f)
            val box = Size(c * 0.92f, c * 0.92f); val round = CornerRadius(c * 0.14f)
            val mid = Offset(o.x + box.width / 2, o.y + box.height / 2)
            val shown = g.open(i)
            drawRoundRect(if (i == g.burst) JarvisColors.Red.copy(alpha = 0.6f) else JarvisColors.Text.copy(alpha = if (shown) 0.05f else 0.20f), o, box, round)
            if (i == marked) drawRoundRect(JarvisColors.Amber, o, box, round, style = Stroke(c * 0.09f))
            val lost = g.over && !g.won
            when {
                i == g.burst || (lost && g.mine(i) && !g.flagged(i)) -> mine(mid, c)
                g.flagged(i) -> {
                    flag(mid, c)
                    if (lost && !g.mine(i)) drawLine(JarvisColors.Text, o, Offset(o.x + box.width, o.y + box.height), c * 0.07f)
                }
                shown && g.number(i) > 0 -> word(m, "${g.number(i)}", mid, c * 0.58f, colors[g.number(i) - 1], FontWeight.Bold)
            }
        }
    }
    if (g.won) { Won(next); return }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (!g.over) Chip("🚩 Bayrak", on = flags) { flags = !flags }
        Chip("↩ Geri al", enabled = undo.isNotEmpty()) { g = undo.removeAt(undo.lastIndex); marked = -1; said = null; keep(g.saved) }
        if (!g.over) Chip("💡 İpucu") { g.hint()?.let { (n, cell, why) -> move(n); marked = cell; said = why } }
        if (g.over) Chip("Yeni oyun", on = true) { next() }
    }
}

private fun DrawScope.mine(at: Offset, c: Float) {
    drawCircle(JarvisColors.Text, c * 0.2f, at)
    for (k in 0 until 4) {
        val a = k * kotlin.math.PI.toFloat() / 4
        val v = Offset(kotlin.math.cos(a), kotlin.math.sin(a)) * (c * 0.32f)
        drawLine(JarvisColors.Text, at - v, at + v, c * 0.055f)
    }
}

private fun DrawScope.flag(at: Offset, c: Float) {
    drawLine(JarvisColors.Text, Offset(at.x - c * 0.14f, at.y - c * 0.28f), Offset(at.x - c * 0.14f, at.y + c * 0.28f), c * 0.06f)
    drawPath(Path().apply { moveTo(at.x - c * 0.12f, at.y - c * 0.28f); lineTo(at.x + c * 0.24f, at.y - c * 0.12f); lineTo(at.x - c * 0.12f, at.y + c * 0.05f); close() }, JarvisColors.Amber)
}

// ---- nonogram ----

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.NonogramView(saved: SavedPuzzle, keep: (SavedPuzzle) -> Unit, next: () -> Unit) {
    var g by remember { mutableStateOf(NonogramGame(saved)) }
    val undo = remember { mutableStateListOf<NonogramGame>() }
    var crosses by remember { mutableStateOf(false) }
    var said by remember { mutableStateOf<String?>(null) }
    var marked by remember { mutableStateOf<Set<Int>>(emptySet()) }
    // One stroke of the finger: the mark it makes and what it may go over.
    var pen by remember { mutableStateOf(Nonogram.OPEN) }
    var over by remember { mutableStateOf(Nonogram.OPEN) }
    val m = rememberTextMeasurer(64)
    val n = g.side
    val p = g.picture
    // A game that was already solved when it is opened shows its colours at once.
    val flip = remember { androidx.compose.animation.core.Animatable(if (g.won) 1f else 0f) }
    LaunchedEffect(g.won) { if (!g.won) flip.snapTo(0f) else if (!moving) flip.snapTo(1f) else flip.animateTo(1f, androidx.compose.animation.core.tween(1_300)) }
    fun move(new: NonogramGame, step: Boolean = true) {
        if (new.saved == g.saved) return
        if (step) undo += g
        g = new; marked = emptySet(); said = null; keep(new.saved)
    }
    fun begin(i: Int, secondary: Boolean) {
        val mark = if (crosses != secondary) Nonogram.EMPTY else Nonogram.BLACK
        over = g.mark(i); pen = if (over == mark) Nonogram.OPEN else mark
        move(g.set(listOf(i), pen))
    }
    Status(
        "${saved.level.label} · $n × $n" + if (g.saved.hints > 0) " · ${g.saved.hints} ipucu" else "",
        if (g.won) "Tebrikler! " + (if (p.name == "Desen") "Desen tamam." else "Resim: ${p.name}") else said ?: "Sürükleyerek birden çok kareyi doldurun. ✕, boş kalacak kareler içindir.", g.won,
    )
    val most = (p.rowClues.maxOf { it.size } * 0.62f + 0.3f); val high = (p.columnClues.maxOf { it.size } * 0.66f + 0.3f)
    Board(
        n, n,
        describe = { i -> "${place(i, n)}: " + when (g.mark(i)) { Nonogram.BLACK -> "siyah"; Nonogram.EMPTY -> "çarpı"; else -> "boş" } },
        onTap = { begin(it.cell, it.secondary) }, edgeX = most, edgeY = high,
        onDraw = { i, first, secondary -> if (first) begin(i, secondary) else if (g.mark(i) == over && g.mark(i) != pen) move(g.set(listOf(i), pen), step = false) },
    ) { c, left, top ->
        for (r in 0 until n) {
            val done = g.rowDone(r)
            p.rowClues[r].reversed().forEachIndexed { k, v -> word(m, "$v", Offset(left - c * (0.42f + k * 0.62f), top + (r + 0.5f) * c), c * 0.52f, if (done) JarvisColors.TextDim.copy(alpha = 0.55f) else JarvisColors.Text, if (done) FontWeight.Normal else FontWeight.SemiBold) }
        }
        for (col in 0 until n) {
            val done = g.columnDone(col)
            p.columnClues[col].reversed().forEachIndexed { k, v -> word(m, "$v", Offset(left + (col + 0.5f) * c, top - c * (0.42f + k * 0.66f)), c * 0.52f, if (done) JarvisColors.TextDim.copy(alpha = 0.55f) else JarvisColors.Text, if (done) FontWeight.Normal else FontWeight.SemiBold) }
        }
        drawRect(JarvisColors.Text.copy(alpha = 0.06f), Offset(left, top), Size(n * c, n * c))
        for (i in 0 until n * n) {
            val o = Offset(left + i % n * c, top + i / n * c)
            when (g.mark(i)) {
                Nonogram.BLACK -> if (!g.won) drawRect(JarvisColors.Text, Offset(o.x + c * 0.05f, o.y + c * 0.05f), Size(c * 0.9f, c * 0.9f)) else {
                    // The finished picture turns over to its colours, square by square from the corner (D163).
                    val k = ((flip.value * 1.9f - (i % n + i / n) / (2f * n) * 0.9f)).coerceIn(0f, 1f)
                    val open = kotlin.math.abs(kotlin.math.cos(k * kotlin.math.PI.toFloat())).coerceAtLeast(0.06f)
                    val w = c * (0.9f + 0.1f * k)
                    drawRect(if (k < 0.5f) JarvisColors.Text else io.github.ahmetdurmus1218.jarvis.ui.fx.partyColour(i % n, i / n, n), Offset(o.x + c / 2 - w * open / 2, o.y + (c - w) / 2), Size(w * open, w))
                }
                Nonogram.EMPTY -> if (!g.won) {
                    drawLine(JarvisColors.TextDim, Offset(o.x + c * 0.32f, o.y + c * 0.32f), Offset(o.x + c * 0.68f, o.y + c * 0.68f), c * 0.06f)
                    drawLine(JarvisColors.TextDim, Offset(o.x + c * 0.68f, o.y + c * 0.32f), Offset(o.x + c * 0.32f, o.y + c * 0.68f), c * 0.06f)
                }
            }
            if (i in marked) drawRect(JarvisColors.Amber, Offset(o.x + c * 0.06f, o.y + c * 0.06f), Size(c * 0.88f, c * 0.88f), style = Stroke(c * 0.1f))
        }
        if (!g.won) for (k in 0..n) {
            // Every fifth line is stronger, which makes counting easy.
            val thick = if (k % 5 == 0 || k == n) c * 0.06f else c * 0.025f
            val color = JarvisColors.TextDim.copy(alpha = if (k % 5 == 0 || k == n) 0.95f else 0.45f)
            drawLine(color, Offset(left + k * c - (if (k == n) thick / 2 else 0f), top), Offset(left + k * c - (if (k == n) thick / 2 else 0f), top + n * c), thick)
            drawLine(color, Offset(left, top + k * c - (if (k == n) thick / 2 else 0f)), Offset(left + n * c, top + k * c - (if (k == n) thick / 2 else 0f)), thick)
        }
    }
    if (g.won) { Won(next); return }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Chip("■ Karala", on = !crosses) { crosses = false }
        Chip("✕ Boş", on = crosses) { crosses = true }
        Chip("↩ Geri al", enabled = undo.isNotEmpty()) { g = undo.removeAt(undo.lastIndex); marked = emptySet(); said = null; keep(g.saved) }
        Chip("💡 İpucu") { g.hint()?.let { (x, cells, why) -> move(x); marked = cells; said = why } }
        Chip("Kontrol et") {
            val w = g.wrong(); marked = w
            said = if (w.isEmpty()) "Şu ana kadar yanlış yok." else if (w.size == 1) "Bir kare yanlış; işaretledim." else "${w.size} kare yanlış; işaretledim."
        }
    }
}
