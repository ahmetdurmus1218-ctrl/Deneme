package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.assistant.Cannot
import io.github.ahmetdurmus1218.jarvis.core.knowledge.WikiHit
import io.github.ahmetdurmus1218.jarvis.core.knowledge.ZimBackend
import io.github.ahmetdurmus1218.jarvis.core.knowledge.ZimBook
import io.github.ahmetdurmus1218.jarvis.core.knowledge.ZimLibrary
import io.github.ahmetdurmus1218.jarvis.core.studio.ImageTo3D
import io.github.ahmetdurmus1218.jarvis.core.studio.picture.ClipTokenizer
import io.github.ahmetdurmus1218.jarvis.core.studio.picture.Inpaint
import io.github.ahmetdurmus1218.jarvis.core.studio.picture.Net
import io.github.ahmetdurmus1218.jarvis.core.studio.picture.PicturePipeline
import io.github.ahmetdurmus1218.jarvis.core.studio.picture.Port
import io.github.ahmetdurmus1218.jarvis.core.studio.picture.Tensor
import io.github.ahmetdurmus1218.jarvis.core.vision.PhotoHelp
import io.github.ahmetdurmus1218.jarvis.core.vision.PhotoHelp.Kind
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PhotoHelpTest {
    @Test
    fun whatIsAskedOfAPhoto() {
        val cases = mapOf(
            "Bu sandalye sallanıyor, nasıl tamir ederim?" to Kind.REPAIR,
            "dolabın kapağı yerinden çıktı" to Kind.REPAIR,
            "musluk bozuldu ne yapayım" to Kind.REPAIR,
            "Bu lambayı odada nereye koyayım?" to Kind.PLACE,
            "bu tablo hangi duvara yakışır" to Kind.PLACE,
            "şu çöp kutusunu resimden sil" to Kind.ERASE,
            "arkadaki adamı kaldır" to Kind.ERASE,
            "buraya kırmızı bir koltuk ekle" to Kind.ADD,
            "odayı yeniden düzenle" to Kind.ADD,
        )
        for ((q, k) in cases) assertEquals(k, PhotoHelp.kind(q), q)
        assertNull(PhotoHelp.kind("Bu fotoğrafta ne var?"))
        assertNull(PhotoHelp.kind("bu kuş hangi tür"))
    }

    @Test
    fun theModelsLineIsReadBack() {
        val s = PhotoHelp.seen("NESNE: çekmeceli dolap | PARÇA: menteşe | MARKA: - | İNGİLİZCE: cabinet")!!
        assertEquals("çekmeceli dolap", s.thing)
        assertEquals("menteşe", s.part)
        assertNull(s.brand)
        assertEquals("cabinet", s.english)
        assertNull(PhotoHelp.seen("Bilmiyorum."))
        assertNull(PhotoHelp.seen(""))
        assertEquals(listOf("çekmeceli dolap menteşe", "çekmeceli dolap", "cabinet menteşe", "cabinet"), PhotoHelp.searches(s))
    }

    private class Book(val titles: Map<String, String>) : ZimBackend {
        override fun isReady() = true
        override suspend fun titleSearch(query: String, limit: Int) =
            titles.filterKeys { it.contains(query, ignoreCase = true) }.map { WikiHit(it.key, it.value) }
        override suspend fun fullTextSearch(query: String, limit: Int) = emptyList<WikiHit>()
        override suspend fun article(path: String) = null
    }

    @Test
    fun aGuideComesOnlyFromTheRepairBook() = runTest {
        val lib = ZimLibrary(
            listOf(
                ZimBook("wiki-tr", "Türkçe Wikipedia", Book(mapOf("Dolap" to "Dolap"))),
                ZimBook(PhotoHelp.REPAIR_GROUP, "Tamir: iFixit", Book(mapOf("Dolap menteşesi değişimi" to "Dolap_mentese"))),
            ),
        )
        val s = PhotoHelp.Seen("dolap", "menteşe", null, "cabinet")
        val hit = PhotoHelp.findGuide(lib, s)!!
        assertEquals("@kitap-tamir/Dolap_mentese", hit.path)
        assertNull(PhotoHelp.findGuide(lib, PhotoHelp.Seen("buzdolabı", null, null, null)), "Wikipedia is not a repair guide")
    }

    @Test
    fun stepsAreNumberedFromTheGuide() {
        val html = "<h2>Adım 1</h2><p>Kapağı açın ve menteşe vidalarını bulun.</p><h2>Adım 2</h2><p>Vidaları tornavidayla gevşetin.</p>"
        val steps = PhotoHelp.steps(html)
        assertTrue(steps.isNotEmpty(), steps.toString())
        val answer = PhotoHelp.guideAnswer(PhotoHelp.Seen("dolap", "menteşe", null, null), "Dolap menteşesi", steps)
        assertTrue(answer.startsWith("Fotoğrafta dolap görüyorum"), answer)
        assertTrue("1. " in answer)
    }

    @Test
    fun honestEndsSayWhy() {
        for (t in listOf(PhotoHelp.NO_BOOK, PhotoHelp.NO_VISION, PhotoHelp.NOT_SEEN, PhotoHelp.noGuide(PhotoHelp.Seen("ütü", null, null, null)))) {
            assertTrue(Cannot.isCannot(t), t)
        }
        assertTrue("ölç" in PhotoHelp.placePrompt("lamba nereye"), "the placement prompt does not pretend to know sizes")
    }

    @Test
    fun theThingToAddIsTakenFromTheSentence() {
        assertEquals("kırmızı bir koltuk", PhotoHelp.whatToAdd("buraya kırmızı bir koltuk ekle"))
        assertTrue(PhotoHelp.whatToAdd("Köşeye bir saksı çiçeği koy.")!!.endsWith("bir saksı çiçeği"))
        assertNull(PhotoHelp.whatToAdd("ekle"))
    }

    private fun photo(w: Int, h: Int, c: Int) = ImageTo3D.Pixels(w, h, IntArray(w * h) { c })

    @Test
    fun erasingChangesOnlyThePaintedPart() = runTest {
        val w = 600
        val h = 400
        val image = photo(w, h, 0xFF336699.toInt())
        val hole = BooleanArray(w * h)
        for (y in 180 until 220) for (x in 280 until 320) hole[y * w + x] = true
        var fed: Tensor? = null
        val net = object : Net {
            override val inputs = listOf(Port("input", Tensor.Kind.F32))
            override suspend fun run(feed: Map<String, Tensor>): Map<String, Tensor> {
                fed = feed.values.single()
                return mapOf("output" to Tensor(longArrayOf(1, 3, 512, 512), Tensor.Kind.F32, FloatArray(3 * 512 * 512) { 1f }))
            }
            override fun close() {}
        }
        val out = Inpaint { net }.erase(image, hole)
        assertEquals(listOf(1L, 4L, 512L, 512L), fed!!.shape.toList())
        val f = fed!!.floats()
        // The first channel is "known − 0.5": both values appear (hole and not).
        assertTrue(f.take(512 * 512).any { it == 0.5f } && f.take(512 * 512).any { it == -0.5f })
        assertEquals(0xFFFFFFFF.toInt(), out.argb[200 * w + 300], "the painted middle is filled by the model")
        assertEquals(image.argb[10 * w + 10], out.argb[10 * w + 10], "far from the paint nothing changes")
        assertEquals(image.argb[200 * w + 340], out.argb[200 * w + 340], "beyond the soft edge nothing changes")
    }

    @Test
    fun noPaintNoChange() = runTest {
        val image = photo(64, 64, 0xFF000000.toInt())
        val out = Inpaint { error("the model must not be opened") }.erase(image, BooleanArray(64 * 64))
        assertTrue(out === image)
    }

    @Test
    fun theBoxStaysInsideThePhoto() {
        val w = 1000
        val h = 700
        val hole = BooleanArray(w * h)
        hole[5 * w + 995] = true
        val b = Inpaint.box(hole, w, h)!!
        assertTrue(b.x >= 0 && b.y >= 0 && b.x + b.w <= w && b.y + b.h <= h, b.toString())
        assertEquals(512, b.w)
    }

    @Test
    fun redrawingKeepsTheUnpaintedPhoto() = runTest {
        val vocab = """{"!":0,"<|startoftext|>":49406,"<|endoftext|>":49407}"""
        val opened = mutableListOf<PicturePipeline.Part>()
        fun net(part: PicturePipeline.Part): Net = object : Net {
            override val inputs = when (part) {
                PicturePipeline.Part.TEXT -> listOf(Port("input_ids", Tensor.Kind.I32))
                PicturePipeline.Part.UNET -> listOf(Port("sample", Tensor.Kind.F32), Port("timestep", Tensor.Kind.I64), Port("encoder_hidden_states", Tensor.Kind.F32))
                PicturePipeline.Part.VAE -> listOf(Port("latent_sample", Tensor.Kind.F32))
                PicturePipeline.Part.ENCODER -> listOf(Port("sample", Tensor.Kind.F32))
            }
            override suspend fun run(feed: Map<String, Tensor>): Map<String, Tensor> {
                opened += part
                return when (part) {
                    PicturePipeline.Part.TEXT -> mapOf("last_hidden_state" to Tensor(longArrayOf(1, 77, 4), Tensor.Kind.F32, FloatArray(77 * 4)))
                    PicturePipeline.Part.ENCODER -> mapOf("latent_sample" to Tensor(longArrayOf(1, 4, 8, 8), Tensor.Kind.F32, FloatArray(4 * 64)))
                    PicturePipeline.Part.UNET -> mapOf("out_sample" to Tensor(feed.getValue("sample").shape, Tensor.Kind.F32, FloatArray(4 * 64)))
                    PicturePipeline.Part.VAE -> mapOf("sample" to Tensor(longArrayOf(1, 3, 64, 64), Tensor.Kind.F32, FloatArray(3 * 64 * 64) { 1f }))
                }
            }
            override fun close() {}
        }
        val image = photo(64, 64, 0xFF102030.toInt())
        val hole = BooleanArray(64 * 64)
        for (y in 24 until 40) for (x in 24 until 40) hole[y * 64 + x] = true
        val out = PicturePipeline(ClipTokenizer(vocab, "")) { net(it) }.redraw(image, hole, "a red armchair", seed = 1, steps = 4, strength = 0.75f)
        assertEquals(PicturePipeline.Part.ENCODER, opened[1], "the photo is read before drawing")
        assertEquals(3, opened.count { it == PicturePipeline.Part.UNET }, "strength 0.75 of 4 steps runs 3")
        assertEquals(0xFFFFFFFF.toInt(), out.argb[32 * 64 + 32])
        assertEquals(image.argb[0], out.argb[0])
        assertNotEquals(out.argb[32 * 64 + 32], out.argb[0])
    }

    @Test
    fun strengthPicksTheFirstStep() {
        assertEquals(0, PicturePipeline.startStep(4, 1f))
        assertEquals(2, PicturePipeline.startStep(4, 0.5f))
        assertEquals(3, PicturePipeline.startStep(4, 0.1f), "at least one step always runs")
    }
}
