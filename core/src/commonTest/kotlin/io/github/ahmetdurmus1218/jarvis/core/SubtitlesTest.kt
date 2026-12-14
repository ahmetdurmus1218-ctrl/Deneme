package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.media.Segment
import io.github.ahmetdurmus1218.jarvis.core.media.Subtitles
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SubtitlesTest {
    @Test
    fun timesAreWrittenTheSrtWay() {
        assertEquals("00:00:00,000", Subtitles.time(0))
        assertEquals("01:02:03,456", Subtitles.time(3_723_456))
    }

    @Test
    fun aLongPieceBecomesShortTwoLineCuesInOrder() {
        val text = "Merhaba efendim, bugün size güneş sistemini anlatacağım. Güneş sistemimizde sekiz gezegen var. " +
            "En büyüğü Jüpiter, en küçüğü ise Merkür. Dünya güneşe uzaklıkta üçüncü sırada yer alır ve üzerinde yaşam olan tek gezegendir."
        val cues = Subtitles.cues(listOf(Segment(0, text), Segment(28_000, "Teşekkürler.")), endMs = 30_000)
        assertTrue(cues.size >= 4, "$cues")
        cues.forEach { c ->
            val lines = c.text.lines()
            assertTrue(lines.size <= 2 && lines.all { it.length <= Subtitles.LINE + 10 }, c.text)
            assertTrue(c.endMs > c.startMs && c.endMs - c.startMs <= Subtitles.MAX_MS, "$c")
        }
        cues.zipWithNext().forEach { (a, b) -> assertTrue(a.endMs <= b.startMs, "$a overlaps $b") }
        assertEquals(28_000, cues.last().startMs)
        assertEquals("Teşekkürler.", cues.last().text)
        // Every word is kept, in order.
        assertEquals((text + " Teşekkürler.").split(' '), cues.joinToString(" ") { it.text.replace('\n', ' ') }.split(' '))
    }

    @Test
    fun srtRoundTrips() {
        val cues = Subtitles.cues(listOf(Segment(1_500, "Birinci cümle burada. İkinci cümle de burada."), Segment(9_000, "(Müzik)")), endMs = 12_000)
        val back = Subtitles.parse(Subtitles.srt(cues))
        assertEquals(cues, back)
        assertTrue(Subtitles.srt(cues).startsWith("1\n00:00:01,500 --> "))
    }

    @Test
    fun anotherProgramsSrtIsRead() {
        val cues = Subtitles.parse("1\r\n00:00:01.000 --> 00:00:02.50\r\nHello\r\nthere\r\n\r\n2\r\n00:00:03,000 --> 00:00:04,000\r\nBye\r\n")
        assertEquals(2, cues.size)
        assertEquals(Subtitles.Cue(1000, 2500, "Hello\nthere"), cues[0])
    }

    @Test
    fun aVeryLongWordlessRunIsCutBetweenWords() {
        val text = List(60) { "kelime$it" }.joinToString(" ")
        val parts = Subtitles.split(text)
        assertTrue(parts.size > 1 && parts.all { it.length <= Subtitles.CUE_CHARS }, "$parts")
    }
}
