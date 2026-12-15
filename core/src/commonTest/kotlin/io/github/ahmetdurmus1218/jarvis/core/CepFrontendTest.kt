package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.tts.CepFrontend
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CepFrontendTest {
    // The Ahenk Cep manifest's vocabulary (onnx/ahenk-cep.json, revision f8782a9b).
    private val vocab = listOf("<pad>", "<unk>", " ", "!", "\"", "%", "&", "'", "(", ")", ",", "-", ".", "/", ":", ";", "?") +
        "abcdefghijklmnopqrstuvwxyz".map { it.toString() } + listOf("ç", "ö", "ü", "ğ", "ı", "ş")
    private val letters = vocab.filter { it.length == 1 }.map { it[0] }.toSet()

    @Test
    fun turkishLowercaseNumbersAndForeignAccents() {
        assertEquals("ıstanbul'da iki bin yirmi altı.", CepFrontend.letters("ISTANBUL'da 2026.", letters))
        assertEquals("izmir", CepFrontend.letters("İzmir", letters))
        assertEquals("cafe ve naive", CepFrontend.letters("Café ve naïve", letters))
        assertEquals("ücret bin iki yüz elli lira", CepFrontend.letters("Ücret 1.250 TL", letters))
        // Emoji and other symbols become spaces, then collapse.
        assertEquals("merhaba dünya", CepFrontend.letters("Merhaba 🙂   dünya", letters))
        assertEquals("\"tamam\" - dedi...", CepFrontend.letters("“Tamam” — dedi…", letters))
    }

    @Test
    fun shortTextIsOnePieceEndingInPunctuation() {
        val p = CepFrontend.pieces("Merhaba efendim", letters)
        assertEquals(listOf(CepFrontend.Piece("merhaba efendim.", 0f)), p)
    }

    @Test
    fun longTextIsCutAtSentenceEndsWithPauses() {
        val s = "Bu birinci cümle ve biraz uzun tutuldu ki kesme noktası denensin. "
        val text = s.repeat(6)
        val pieces = CepFrontend.pieces(text, letters)
        assertTrue(pieces.size > 1)
        pieces.forEach { assertTrue(it.text.length <= CepFrontend.MAX_LETTERS, it.text) }
        pieces.dropLast(1).forEach { assertEquals(CepFrontend.SENTENCE_PAUSE, it.pause) }
        assertEquals(0f, pieces.last().pause)
        // Nothing lost: the pieces put together are the whole text.
        assertEquals(CepFrontend.letters(text, letters), pieces.joinToString(" ") { it.text })
    }

    @Test
    fun aSentenceWithoutStopsIsCutAtCommasThenWords() {
        val commas = List(45) { "kelime" }.joinToString(", ")
        val p = CepFrontend.pieces(commas, letters)
        assertTrue(p.size > 1)
        assertEquals(CepFrontend.CLAUSE_PAUSE, p.first().pause)
        assertTrue(p.first().text.endsWith("."))
        val words = List(80) { "uzunkelime" }.joinToString(" ")
        CepFrontend.pieces(words, letters).forEach { assertTrue(it.text.length <= CepFrontend.MAX_LETTERS + 1) }
    }

    @Test
    fun idsAndWordBounds() {
        val ids = CepFrontend.ids("saat on.", vocab)
        assertContentEquals(longArrayOf(35, 17, 17, 36, 2, 31, 30, 12), ids.ids)
        assertContentEquals(longArrayOf(0, 0, 0, 0, 0, 1, 1, 1), ids.word)
        assertContentEquals(longArrayOf(0, 0, 0, 0, 0, 5, 5, 5), ids.wordStart)
        assertEquals(1L, CepFrontend.ids("x§", vocab).ids[1])
    }

    @Test
    fun timelineSumsLettersPerWordAndRoundsHalfToEven() {
        // Word 0: 1.2 + 1.3 = 2.5 → 2 frames (half to even); word 1: 3.5 → 4 frames.
        val tl = CepFrontend.timeline(floatArrayOf(1.2f, 1.3f, 2f, 1.5f), longArrayOf(0, 0, 1, 1), speed = 1f)
        assertContentEquals(longArrayOf(0, 0, 1, 1, 1, 1), tl.frameWord)
        assertContentEquals(floatArrayOf(0f, 0.5f, 0f, 0.25f, 0.5f, 0.75f), tl.framePos)
        // Faster speech: fewer frames; every word keeps at least one.
        val fast = CepFrontend.timeline(floatArrayOf(0.1f, 4f), longArrayOf(0, 1), speed = 2f)
        assertContentEquals(longArrayOf(0, 1, 1), fast.frameWord)
        // The cap holds.
        assertEquals(10, CepFrontend.timeline(FloatArray(5) { 100f }, LongArray(5) { it.toLong() }, 1f, maxFrames = 10).frames)
    }

    @Test
    fun decoderWindows() {
        assertEquals(listOf(0 to 100, 100 to 200, 200 to 250), CepFrontend.windows(250))
        assertEquals(listOf(0 to 7), CepFrontend.windows(7))
        assertEquals(emptyList(), CepFrontend.windows(0))
    }
}
