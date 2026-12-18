package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.llm.ChatMessage
import io.github.ahmetdurmus1218.jarvis.core.llm.GenerationConfig
import io.github.ahmetdurmus1218.jarvis.core.llm.LlmEngine
import io.github.ahmetdurmus1218.jarvis.core.studio.PictureWords
import io.github.ahmetdurmus1218.jarvis.core.studio.Studio
import io.github.ahmetdurmus1218.jarvis.core.studio.StudioScene
import io.github.ahmetdurmus1218.jarvis.core.studio.picture.ClipTokenizer
import io.github.ahmetdurmus1218.jarvis.core.studio.picture.Half
import io.github.ahmetdurmus1218.jarvis.core.studio.picture.Net
import io.github.ahmetdurmus1218.jarvis.core.studio.picture.PictureMaker
import io.github.ahmetdurmus1218.jarvis.core.studio.picture.PicturePipeline
import io.github.ahmetdurmus1218.jarvis.core.studio.picture.PicturePrompt
import io.github.ahmetdurmus1218.jarvis.core.studio.picture.Port
import io.github.ahmetdurmus1218.jarvis.core.studio.picture.Tensor
import io.github.ahmetdurmus1218.jarvis.core.text.Turkish
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PictureTest {
    @Test
    fun halfFloatRoundTrips() {
        for (f in listOf(0f, 1f, -2.5f, 0.1f, 65504f, 6.1035156e-5f, 1e-7f, 14.6146f)) {
            val back = Half.toFloat(Half.fromFloat(f))
            assertTrue(abs(back - f) <= abs(f) * 1e-3f + 1e-7f, "$f → $back")
        }
        assertEquals(0x3C00, Half.fromFloat(1f).toInt() and 0xFFFF)
        assertEquals(0x7C00, Half.fromFloat(1e6f).toInt() and 0xFFFF)
        assertTrue(Half.toFloat(Half.fromFloat(Float.NaN)).isNaN())
    }

    @Test
    fun turboScheduleMatchesTheModel() {
        val one = PicturePipeline.schedule(1)
        assertContentEquals(intArrayOf(999), one.timesteps)
        assertEquals(14.6146f, one.sigmas[0], 0.01f)
        assertEquals(0f, one.sigmas[1])
        assertContentEquals(intArrayOf(999, 749, 499, 249), PicturePipeline.schedule(4).timesteps)
    }

    @Test
    fun tokenizerMergesAndPads() {
        val vocab = """{"!":0,"c":1,"a":2,"t":3,"t</w>":4,"at</w>":5,"cat</w>":6,"<|startoftext|>":49406,"<|endoftext|>":49407,",</w>":7,"ca":8}"""
        val merges = "#version: 0.2\na t</w>\nc at</w>\n"
        val t = ClipTokenizer(vocab, merges)
        val ids = t.encode("Cat, CAT", length = 8)
        assertContentEquals(intArrayOf(49406, 6, 7, 6, 49407, 0, 0, 0), ids)
        // Too long: cut, still ends with the end token.
        val long = t.encode(List(20) { "cat" }.joinToString(" "), length = 6)
        assertEquals(49407, long[5])
    }

    @Test
    fun pipelineFeedsEveryPart() = runTest {
        val vocab = """{"!":0,"<|startoftext|>":49406,"<|endoftext|>":49407}"""
        val seen = mutableListOf<String>()
        fun net(part: PicturePipeline.Part): Net = object : Net {
            override val inputs = when (part) {
                PicturePipeline.Part.TEXT -> listOf(Port("input_ids", Tensor.Kind.I32))
                PicturePipeline.Part.UNET -> listOf(Port("sample", Tensor.Kind.F16), Port("timestep", Tensor.Kind.I64), Port("encoder_hidden_states", Tensor.Kind.F16))
                PicturePipeline.Part.VAE -> listOf(Port("latent_sample", Tensor.Kind.F16))
                PicturePipeline.Part.ENCODER -> listOf(Port("sample", Tensor.Kind.F32))
            }
            override suspend fun run(feed: Map<String, Tensor>): Map<String, Tensor> {
                seen += "$part:" + feed.entries.joinToString { "${it.key}=${it.value.kind}${it.value.shape.toList()}" }
                return when (part) {
                    PicturePipeline.Part.TEXT -> mapOf("last_hidden_state" to Tensor(longArrayOf(1, 77, 4), Tensor.Kind.F32, FloatArray(77 * 4)))
                    PicturePipeline.Part.UNET -> mapOf("out_sample" to Tensor(feed.getValue("sample").shape, Tensor.Kind.F32, FloatArray(4 * 8 * 8)))
                    PicturePipeline.Part.VAE -> mapOf("sample" to Tensor(longArrayOf(1, 3, 64, 64), Tensor.Kind.F32, FloatArray(3 * 64 * 64) { 1f }))
                    PicturePipeline.Part.ENCODER -> error("not used to make a picture")
                }
            }
            override fun close() { seen += "close $part" }
        }
        val p = PicturePipeline(ClipTokenizer(vocab, "")) { net(it) }
        val px = p.make("a cat", seed = 7, width = 64, height = 64)
        assertEquals(64, px.width)
        assertEquals(0xFFFFFFFF.toInt(), px.argb[0])
        assertEquals(
            listOf(
                "TEXT:input_ids=I32[1, 77]", "close TEXT",
                "UNET:sample=F16[1, 4, 8, 8], timestep=I64[1], encoder_hidden_states=F16[1, 77, 4]", "close UNET",
                "VAE:latent_sample=F16[1, 4, 8, 8]", "close VAE",
            ),
            seen,
        )
    }

    @Test
    fun turkishBecomesAnEnglishPrompt() = runTest {
        val p = PicturePrompt.make("Gün batımında sahilde koşan beyaz bir at çiz", llm = null)
        assertTrue(p.english.startsWith("at sunset beach running white horse"), p.english)
        assertEquals(PicturePrompt.Style.PHOTO, p.style)
        assertEquals(PicturePrompt.Style.OIL, PicturePrompt.make("kedinin yağlı boya tablosunu yap", null).style)
        assertEquals(PicturePrompt.Style.PENCIL, PicturePrompt.make("karakalem bir portre", null).style)
        // The language model's line is used when it is plain English.
        val llm = FixedLlm("A red sports car on a mountain road, golden hour")
        assertTrue(PicturePrompt.make("dağ yolunda kırmızı spor araba", llm).english.startsWith("A red sports car on a mountain road"))
        // Anything else (Turkish, a refusal in Turkish) falls back to the dictionary.
        assertTrue(PicturePrompt.make("kırmızı araba", FixedLlm("Kırmızı bir araba çizdim")).english.startsWith("red car"))
    }

    @Test
    fun aChangeKeepsTheSubjectAndStyle() = runTest {
        val first = PicturePrompt.make("bir kedi çiz", null)
        val oil = PicturePrompt.make("yağlı boya yap", null, previous = first.english)
        assertEquals(PicturePrompt.Style.OIL, oil.style)
        assertTrue(oil.english.startsWith("cat, oil painting"), oil.english)
        val night = PicturePrompt.make("gece olsun", null, previous = oil.english)
        assertEquals(PicturePrompt.Style.OIL, night.style)
        assertTrue(night.english.startsWith("cat, night"), night.english)
    }

    @Test
    fun routing() {
        fun n(s: String) = Turkish.normalize(s)
        assertTrue(PictureWords.asks3d(n("bunu 3D yap")))
        assertTrue(PictureWords.asks3d(n("üç boyutlu yap")))
        assertFalse(PictureWords.asks3d(n("bir kedi çiz")))
        assertTrue(PictureWords.again(n("başka bir tane çiz")))
        assertTrue(PictureWords.again(n("yeniden")))
        assertFalse(PictureWords.again(n("başka bir köpek çiz")))
        assertTrue(PictureWords.asksNew(n("bir köpek çiz")))
        assertFalse(PictureWords.asksNew(n("kediyi siyah yap")))
    }

    @Test
    fun studioDrawsPicturesWhenTheModelIsThere() = runTest {
        val asked = mutableListOf<Pair<String, Long>>()
        val maker = PictureMaker { prompt, seed, _ -> asked += prompt to seed; byteArrayOf(-1, -40, -1, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13) }
        var seed = 100L
        val studio = Studio(model = { null }, clock = { 0L }, pictures = { maker }, seeds = { seed++ })
        val r = studio.draw("bir kedi çiz", null)
        assertEquals(Studio.How.PICTURE, r.how)
        val s = assertNotNull(r.scene)
        assertEquals(StudioScene.MODE_PICTURE, s.mode)
        assertNotNull(s.image)
        assertTrue(s.prompt!!.startsWith("cat"))
        // The scene survives the JSON round trip the renderer uses.
        assertEquals(s.image, StudioScene.fromJson(s.toJson())?.image)
        // Lessons stay 3D; a house becomes a real picture.
        assertEquals(Studio.How.TEMPLATE, studio.draw("güneş sistemini çiz", null).how)
        assertEquals(Studio.How.PICTURE, studio.draw("bir ev çiz", null).how)
        assertEquals(Studio.How.TEMPLATE, studio.draw("bir ev çiz 3D", null).how)
        // A change keeps the seed; "başka bir tane" takes a new one with the same prompt.
        asked.clear()
        val changed = studio.draw("siyah olsun", s)
        assertEquals(Studio.How.PICTURE, changed.how)
        assertEquals(s.seed, asked.single().second)
        assertTrue(asked.single().first.contains("black"))
        asked.clear()
        studio.draw("başka bir tane", s)
        assertEquals(s.prompt, asked.single().first)
        assertTrue(asked.single().second != s.seed)
        // A failed model says so and leaves the canvas.
        val broken = Studio(model = { null }, clock = { 0L }, pictures = { PictureMaker { _, _, _ -> null } })
        val f = broken.draw("bir kedi çiz", null)
        assertNull(f.scene)
        assertEquals(Studio.How.NONE, f.how)
        // Without the picture model nothing changes.
        assertEquals("Ev", Studio(model = { null }, clock = { 0L }).draw("bir ev çiz", null).scene?.title)
    }

    @Test
    fun aBrokenPictureIsDropped() {
        val bad = StudioScene.fromJson("""{"mode":"picture","image":"<script>alert(1)</script>"}""")
        assertEquals(StudioScene.MODE_3D, bad?.mode)
        assertNull(bad?.image)
    }

    private class FixedLlm(private val text: String) : LlmEngine {
        override val id = "fixed"
        override fun stream(messages: List<ChatMessage>, config: GenerationConfig): Flow<String> = flowOf(text)
    }
}
