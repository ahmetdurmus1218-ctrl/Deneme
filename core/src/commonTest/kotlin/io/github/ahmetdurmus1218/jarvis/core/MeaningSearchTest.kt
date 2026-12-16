package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.knowledge.DocumentIndex
import io.github.ahmetdurmus1218.jarvis.core.knowledge.MeaningVectors
import io.github.ahmetdurmus1218.jarvis.core.knowledge.TextEmbedder
import io.github.ahmetdurmus1218.jarvis.core.knowledge.TextStore
import io.github.ahmetdurmus1218.jarvis.core.models.OnnxWeights
import io.github.ahmetdurmus1218.jarvis.core.stt.Balbal
import io.github.ahmetdurmus1218.jarvis.core.text.Turkish
import kotlinx.coroutines.test.runTest
import kotlin.math.sqrt
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class MeaningSearchTest {
    private class MemStore : TextStore {
        var writes = 0
        val files = mutableMapOf<String, String>()
        override fun read(name: String) = files[name]
        override fun write(name: String, text: String) {
            if (name == DocumentIndex.VECTORS) writes++
            files[name] = text
        }
    }

    /** A stand-in model: words of one topic share one direction, whatever the words are. */
    private class TopicEmbedder(override val model: String? = "topics-1") : TextEmbedder {
        var calls = 0
        private val topics = listOf(
            setOf("kira", "bedeli", "konut", "ucreti", "ev", "aylik"),
            setOf("mercimek", "corba", "corbasi", "pisirilir", "hasla"),
            setOf("ari", "sokmasi", "igne", "soktu"),
        )

        override fun embed(text: String, query: Boolean): FloatArray? {
            calls++
            val v = FloatArray(768)
            v[700] = 0.05f   // never all zero
            for (w in Turkish.normalize(text.substringAfterLast(": ")).split(Regex("[^a-z]+"))) {
                topics.forEachIndexed { t, words -> if (w in words) v[t] += 1f }
            }
            val n = sqrt(v.sumOf { (it * it).toDouble() }).toFloat()
            return FloatArray(v.size) { v[it] / n }
        }
    }

    @Test
    fun largeIndexCheckpointsAndResumes() = runTest {
        val files = MemStore()
        val index = DocumentIndex(files) { 0L }
        val doc = index.add("Ev", ("kira ".repeat(90) + "\n\n").repeat(2048))
        assertEquals(2048, doc.chunks)
        assertEquals(doc.chunks, index.fillMeaning(TopicEmbedder()))
        assertTrue(files.writes <= 5)
        val restored = DocumentIndex(files) { 0L }
        assertEquals(doc.chunks, restored.meaningCount())
        assertEquals(0, restored.fillMeaning(TopicEmbedder()))
    }

    @AfterTest
    fun reset() {
        TextEmbedder.installed = null
    }

    @Test
    fun findsTheSameThingSaidInOtherWords() = runTest {
        val idx = DocumentIndex(MemStore()) { 0L }
        idx.add("Sözleşme", "Kira bedeli her ayın beşine kadar ödenir.")
        idx.add("Tarif", "Mercimek çorbası yirmi dakika haşlanır.")
        // Word search alone: no word in common.
        assertTrue(idx.search("konut ücreti").isEmpty())
        val e = TopicEmbedder()
        TextEmbedder.installed = e
        assertEquals(2, idx.fillMeaning(e))
        val hits = idx.search("konut ücreti")
        assertEquals("Sözleşme", hits.first().doc.title)
        assertEquals(1, hits.size, "an unrelated piece is not brought in")
        // A word match and a meaning match together still find the right piece first.
        assertEquals("Tarif", idx.search("mercimek nasıl pişirilir").first().doc.title)
    }

    @Test
    fun vectorsAreKeptAndFollowTheDocuments() = runTest {
        val store = MemStore()
        val e = TopicEmbedder()
        val a = DocumentIndex(store) { 0L }
        val doc = a.add("Sözleşme", "Kira bedeli her ayın beşine kadar ödenir.")
        a.add("Tarif", "Mercimek çorbası yirmi dakika haşlanır.")
        a.fillMeaning(e)
        val b = DocumentIndex(store) { 0L }
        assertEquals(2, b.meaningCount())
        assertEquals(0, b.fillMeaning(e), "nothing is made twice")
        b.remove(doc.id)
        assertEquals(1, b.meaningCount())
        assertEquals(1, DocumentIndex(store) { 0L }.meaningCount())
        // Another model: the old vectors are thrown away and made again.
        assertEquals(1, DocumentIndex(store) { 0L }.fillMeaning(TopicEmbedder("topics-2")))
    }

    @Test
    fun aMissingModelChangesNothing() = runTest {
        val idx = DocumentIndex(MemStore()) { 0L }
        idx.add("Sözleşme", "Kira bedeli her ayın beşine kadar ödenir.")
        val off = TopicEmbedder(model = null)
        TextEmbedder.installed = off
        assertEquals(0, idx.fillMeaning(off))
        assertEquals("Sözleşme", idx.search("kira").single().doc.title)
        assertEquals(0, off.calls)
    }

    @Test
    fun smallVectorsKeepTheirDirection() {
        val full = FloatArray(768) { ((it * 37) % 11 - 5).toFloat() }
        val v = MeaningVectors.shorten(full)!!
        assertEquals(MeaningVectors.DIMS, v.size)
        val back = MeaningVectors.decode(MeaningVectors.encode(v))!!
        assertTrue(MeaningVectors.cosine(v, back) > 0.999)
        assertEquals(null, MeaningVectors.decode("bm90IGEgdmVjdG9y"))
    }

    @Test
    fun weightsNameIsChangedInPlace() {
        val graph = "..model-plain.onnx.data..model-plain.onnx.data.".encodeToByteArray()
        val out = Balbal.renamedGraph(graph).decodeToString()
        assertEquals("..balbal-v2-w.onnx_data..balbal-v2-w.onnx_data.", out)
        assertFailsWith<IllegalArgumentException> { OnnxWeights.renamed(graph, "model-plain.onnx.data", "short.onnx_data") }
        assertFailsWith<IllegalArgumentException> { OnnxWeights.renamed("nothing".encodeToByteArray(), "abc", "xyz") }
    }

    @Test
    fun longSpeechIsHeardInWindowsThatJoinWithoutGapOrRepeat() {
        // Each sample carries the number of its 40 ms row; the fake graph reports, per row, the row it heard.
        val seconds = 75
        val samples = FloatArray(seconds * Balbal.SAMPLE_RATE) { (it / Balbal.HOP).toFloat() }
        var calls = 0
        val text = Balbal.transcribe(samples, listOf("▁a")) { wave ->
            calls++
            val frames = wave.size / Balbal.HOP
            // Class 0 is "a" on even rows, the blank (class 1) on odd ones: one "a" per two rows.
            Balbal.Rows(FloatArray(frames * 2) { i -> val row = wave[(i / 2) * Balbal.HOP].toInt(); if ((row % 2 == 0) == (i % 2 == 0)) 0f else -9f }, 2)
        }
        assertEquals(4, calls, "75 s in 30 s windows overlapping by 10 s")
        val rows = seconds * Balbal.SAMPLE_RATE / Balbal.HOP
        assertEquals((rows + 1) / 2, text.split(" ").size)
        // Short clips are padded to the front end's minimum.
        var size = 0
        Balbal.transcribe(FloatArray(100), listOf("▁a")) { w -> size = w.size; Balbal.Rows(FloatArray(0), 2) }
        assertEquals(Balbal.MIN_SAMPLES, size)
    }
}
