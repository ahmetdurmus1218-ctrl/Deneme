package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.llm.ChatMessage
import io.github.ahmetdurmus1218.jarvis.core.llm.GenerationConfig
import io.github.ahmetdurmus1218.jarvis.core.llm.VisionLlm
import io.github.ahmetdurmus1218.jarvis.core.studio.DepthInput
import io.github.ahmetdurmus1218.jarvis.core.studio.ImageTo3D
import io.github.ahmetdurmus1218.jarvis.core.studio.Studio
import io.github.ahmetdurmus1218.jarvis.core.studio.StudioScene
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ImageTo3DTest {
    /** A sheet of paper, a little darker towards one corner (a shadow), and a pen. */
    private class Page(val w: Int = 300, val h: Int = 220) {
        val px = IntArray(w * h) { i -> val x = i % w; val y = i / w; val g = 246 - (x + y) * 26 / (w + h); rgb(g, g, g - 4) }
        fun dot(x: Int, y: Int, c: Int) { if (x in 0 until w && y in 0 until h) px[y * w + x] = c }
        fun ring(cx: Int, cy: Int, r: Int, t: Int = 3, c: Int = INK) {
            for (y in 0 until h) for (x in 0 until w) if (abs(hypot((x - cx).toDouble(), (y - cy).toDouble()) - r) <= t / 2.0) dot(x, y, c)
        }
        fun rect(x0: Int, y0: Int, x1: Int, y1: Int, t: Int = 3, c: Int = INK) {
            for (y in y0..y1) for (x in x0..x1) if (x - x0 < t || x1 - x < t || y - y0 < t || y1 - y < t) dot(x, y, c)
        }
        fun pixels() = ImageTo3D.Pixels(w, h, px)
    }

    companion object {
        fun rgb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)
        val INK = rgb(30, 32, 40)

        /** A busy, colourful photo-like picture: a bright subject in the middle of a darker scene with texture. */
        fun photo(w: Int = 240, h: Int = 180): ImageTo3D.Pixels {
            var seed = 11
            fun rnd(): Int { seed = (seed * 1103515245 + 12345) and 0x7fffffff; return seed % 41 - 20 }
            return ImageTo3D.Pixels(w, h, IntArray(w * h) { i ->
                val x = i % w; val y = i / w
                val d = hypot((x - w / 2).toDouble(), (y - h / 2).toDouble()) / (w / 2)
                val base = (200 - d * 150 + 30 * sin(x / 7.0)).toInt()
                rgb(base + rnd(), base / 2 + 60 + rnd(), 90 + (x * 120 / w) + rnd())
            })
        }
    }

    private fun shapes(s: StudioScene) = s.objects.filter { it.shape == "extrude" && it.group == "Çizim" }

    @Test
    fun aDrawingOnPaperIsRaisedShapeByShape() {
        val page = Page()
        page.ring(80, 110, 45)                 // a circle
        page.rect(160, 50, 270, 180)           // a house
        page.rect(185, 75, 215, 105)           // its window
        val made = assertNotNull(ImageTo3D.make(page.pixels()))
        assertEquals(ImageTo3D.Kind.DRAWING, made.kind)
        val solids = shapes(made.scene)
        assertEquals(3, solids.size)
        // A drawn circle becomes a solid disc: filled, no hole.
        val disc = solids.first { o -> o.points!!.chunked(2).all { it[0] < 0 } }
        assertNull(disc.holes)
        val xs = disc.points!!.chunked(2).map { it[0] }; val ys = disc.points!!.chunked(2).map { it[1] }
        // 90 px across of 300 px → about 2.4 of the 8 units.
        assertTrue((xs.max() - xs.min()) in 2.2..2.7, "disc width ${xs.max() - xs.min()}")
        assertTrue((ys.max() - ys.min()) in 2.2..2.7)
        assertTrue(disc.points!!.size / 2 in 8..120, "a circle in a few dozen points, not every pixel: ${disc.points!!.size / 2}")
        // The window stands out in front of the house.
        val house = solids.maxBy { o -> o.points!!.chunked(2).maxOf { it[0] } - o.points!!.chunked(2).minOf { it[0] } }
        val window = solids.first { it !== house && it !== disc }
        assertTrue(window.pos[2] - window.size[0] / 2 > house.pos[2] - house.size[0] / 2 + 0.2)
        // The paper behind it, and the house's lines (its window frame) as a ridge on its face.
        assertTrue(made.scene.objects.any { it.id == "kagit" })
        assertTrue(made.scene.objects.count { it.group == "Çizgiler" } >= 2)
        assertEquals("fotoğraftaki çizgileriniz · modelsiz", made.scene.source)
    }

    @Test
    fun aFrameAroundThePageStaysAFrame() {
        val page = Page()
        page.rect(6, 6, 293, 213)
        page.ring(150, 110, 40)
        val made = assertNotNull(ImageTo3D.make(page.pixels(), "çizimimi 3D yap"))
        val solids = shapes(made.scene)
        assertEquals(2, solids.size)
        val frame = solids.first { it.holes != null }
        assertEquals(1, frame.holes!!.size)
        // The circle inside is its own solid, not swallowed by a slab.
        assertTrue(solids.any { it !== frame && it.holes == null })
    }

    @Test
    fun aColouredPenKeepsItsColourAndAColourWordWins() {
        val page = Page()
        page.ring(150, 110, 50, t = 5, c = rgb(220, 40, 40))
        val red = shapes(assertNotNull(ImageTo3D.make(page.pixels())).scene).single()
        assertTrue(red.color.startsWith("#E") || red.color.startsWith("#D") || red.color.startsWith("#F"), red.color)
        val blue = shapes(assertNotNull(ImageTo3D.make(page.pixels(), "mavi çiz")).scene).single()
        assertEquals("#3D8BFF", blue.color)
    }

    @Test
    fun aPhotoBecomesAColouredRelief() {
        val made = assertNotNull(ImageTo3D.make(photo()))
        assertEquals(ImageTo3D.Kind.RELIEF, made.kind)
        val r = made.scene.objects.single()
        assertEquals("relief", r.shape)
        assertEquals(ImageTo3D.RELIEF_SIDE, r.cols)
        val rows = r.heights!!.length / r.cols
        assertEquals(54, rows)
        assertEquals(r.heights!!.length * 6, r.tints!!.length)
        // The bright middle is the highest part.
        val mid = ImageTo3D.LEVELS.indexOf(r.heights!![rows / 2 * r.cols + r.cols / 2])
        val corner = ImageTo3D.LEVELS.indexOf(r.heights!![0])
        assertTrue(mid > corner + 20, "mid $mid corner $corner")
        // Asked for, a drawing can be a relief too.
        assertEquals(ImageTo3D.Kind.RELIEF, ImageTo3D.make(Page().apply { ring(150, 110, 40) }.pixels(), "kabartma yap")!!.kind)
    }

    @Test
    fun blankPaperIsNotADrawing() {
        val made = ImageTo3D.make(Page().pixels(), "çizim")
        // Nothing drawn: a flat relief at most, never a solid made of shadow.
        assertTrue(made == null || made.kind == ImageTo3D.Kind.RELIEF)
    }

    @Test
    fun outlinesAreTracedWithTheirHoles() {
        // A 6×6 square with a 2×2 hole.
        val w = 8; val h = 8
        val mask = BooleanArray(w * h) { i -> val x = i % w; val y = i / w; x in 1..6 && y in 1..6 && !(x in 3..4 && y in 3..4) }
        val loops = ImageTo3D.traceLoops(mask, w, h)
        assertEquals(2, loops.size)
        val simple = loops.map(ImageTo3D::simplify)
        assertEquals(listOf(4, 4), simple.map { it.size }.sorted())
    }

    @Test
    fun brokenShapeDataFromAModelIsDropped() {
        val s = StudioScene.fromJson(
            """{"objects":[{"shape":"extrude","points":[0,0,1]},{"shape":"relief","cols":2,"heights":"0!0!"},
               {"shape":"relief","cols":2,"heights":"0z0z","tints":"nothex"},{"shape":"sphere","points":[1,2,3,4,5,6]}]}""",
        )!!
        assertEquals(listOf("relief", "sphere"), s.objects.map { it.shape })
        assertNull(s.objects[0].tints)
        assertNull(s.objects[1].points)
    }

    /** A depth model's answer for a photo, as nearness: a near disc in the middle of a far wall. */
    private fun subjectDepth(w: Int, h: Int) = ImageTo3D.DepthMap(w, h, FloatArray(w * h) { i ->
        val x = i % w; val y = i / w
        val near = hypot((x - w / 2.0) / w, (y - h / 2.0) / h) < 0.25
        if (near) 0.8f + 0.2f * (1 - abs(x - w / 2f) / w) else 0.15f
    })

    @Test
    fun aPhotoWithItsDepthStandsUpAndItsSubjectIsCutOut() {
        val p = photo()
        val made = assertNotNull(ImageTo3D.make(p, "", subjectDepth(p.width, p.height)))
        assertEquals(ImageTo3D.Kind.DEPTH, made.kind)
        val o = made.scene.objects.single()
        assertEquals("relief", o.shape)
        assertEquals(listOf(90.0, 0.0, 0.0), o.rot)
        assertTrue(o.cut, "a clear subject in front of a wall is cut out")
        assertEquals(ImageTo3D.DEPTH_SIDE, o.cols)
        val hs = assertNotNull(o.heights)
        // The wall is left out (level 0), the disc stands forward.
        assertEquals(ImageTo3D.LEVELS[0], hs[0])
        val mid = (hs.length / o.cols / 2) * o.cols + o.cols / 2
        assertTrue(ImageTo3D.LEVELS.indexOf(hs[mid]) > 20)
        assertEquals(hs.length * 6, o.tints?.length)
        // It survives the trip through JSON (what the page receives).
        assertEquals(o, StudioScene.fromJson(made.scene.toJson())!!.objects.single())
        // A smooth slope with no clear subject: nothing is cut.
        val slope = ImageTo3D.DepthMap(p.width, p.height, FloatArray(p.width * p.height) { i -> (i / p.width).toFloat() / p.height })
        val o2 = assertNotNull(ImageTo3D.make(p, "", slope)).scene.objects.single()
        assertFalse(o2.cut)
        assertTrue(o2.heights!!.none { it == ImageTo3D.LEVELS[0] })
    }

    @Test
    fun aDrawingIsTracedEvenWhenThereIsADepthModel() {
        val page = Page().apply { ring(150, 110, 50) }
        val made = assertNotNull(ImageTo3D.make(page.pixels(), "", subjectDepth(page.w, page.h)))
        assertEquals(ImageTo3D.Kind.DRAWING, made.kind)
    }

    @Test
    fun thePhotoIsFittedIntoTheModelWithoutStretching() {
        // Landscape 4:3 into the portrait 504×896: full width, bars above and below.
        val box = DepthInput.fit(400, 300)
        assertEquals(DepthInput.Box(0, 259, 504, 378), box)
        assertEquals(DepthInput.Box(0, 0, 504, 896), DepthInput.fit(9, 16))
        val red = ImageTo3D.Pixels(4, 3, IntArray(12) { rgb(255, 0, 0) })
        val x = DepthInput.chw(red, box)
        val plane = DepthInput.WIDTH * DepthInput.HEIGHT
        assertEquals(3 * plane, x.size)
        val inside = (box.y + 10) * DepthInput.WIDTH + 10
        assertEquals((1f - 0.485f) / 0.229f, x[inside], 1e-4f)
        assertEquals((0f - 0.456f) / 0.224f, x[plane + inside], 1e-4f)
        assertEquals(0f, x[5 * DepthInput.WIDTH + 10], "the bars are the mean colour")
    }

    @Test
    fun theModelsAnswerIsCroppedAndTurnedIntoNearness() {
        val box = DepthInput.Box(1, 2, 3, 2)
        val inW = 5; val inH = 6
        // Depth: 2 near, 8 far; the bars hold junk that must not count.
        val out = FloatArray(inW * inH) { 999f }
        val depth = floatArrayOf(2f, 4f, 8f, 8f, 8f, 2f)
        for (y in 0 until 2) for (x in 0 until 3) out[(2 + y) * inW + 1 + x] = depth[y * 3 + x]
        val d = assertNotNull(DepthInput.toDepthMap(out, box, largerIsFarther = true, inW = inW, inH = inH))
        assertEquals(3, d.width); assertEquals(2, d.height)
        assertEquals(1f, d.near[0], 1e-5f)
        assertEquals(0f, d.near[2], 1e-5f)
        assertTrue(d.near[1] in 0.2f..0.5f, "1/depth: 4 is a third of the way from 8 to 2")
        // Inverse depth (MiDaS): larger is already nearer.
        val inv = assertNotNull(DepthInput.toDepthMap(out, box, largerIsFarther = false, inW = inW, inH = inH))
        assertEquals(0f, inv.near[0], 1e-5f)
        // A flat answer says nothing.
        assertNull(DepthInput.toDepthMap(FloatArray(inW * inH) { 3f }, box, true, inW, inH))
        assertNull(DepthInput.toDepthMap(FloatArray(4), box, true, inW, inH))
    }

    @Test
    fun aPhotoGoesToTheDepthModelFirstAndADrawingDoesNot() = runTest {
        val p = photo()
        val eyes = Eyes("""{"say":"Bir top çizdim.","title":"Top","objects":[{"shape":"sphere"}]}""")
        var asked = 0
        val studio = Studio(model = { null }, eyes = { eyes }, clock = { 0L }, decode = { p }, depth = { asked++; subjectDepth(50, 40) })
        assertEquals(Studio.How.DEPTH, studio.fromImage(byteArrayOf(1), "", null).how)
        assertEquals(0, eyes.calls)
        // "kabartma": the brightness relief the user asked for, not the depth model.
        assertEquals(Studio.How.TRACE, Studio(model = { null }, clock = { 0L }, decode = { p }, depth = { asked++; subjectDepth(50, 40) }).fromImage(byteArrayOf(1), "kabartma yap", null).how)
        assertEquals(1, asked)
        // A depth model that fails: the next way is used.
        val broken = Studio(model = { null }, eyes = { eyes }, clock = { 0L }, decode = { p }, depth = { error("GPU") })
        assertEquals(Studio.How.MODEL, broken.fromImage(byteArrayOf(1), "", null).how)
        // A drawing never asks for depth.
        val page = Page().apply { ring(150, 110, 50) }
        Studio(model = { null }, clock = { 0L }, decode = { page.pixels() }, depth = { asked++; null }).fromImage(byteArrayOf(1), "", null)
        assertEquals(1, asked)
    }

    private class Eyes(val reply: String) : VisionLlm {
        var calls = 0
        override fun canSee() = true
        override fun streamWithImage(messages: List<ChatMessage>, jpeg: ByteArray, config: GenerationConfig): Flow<String> { calls++; return flowOf(reply) }
    }

    @Test
    fun theStudioDrawsFromAPhotoWithoutAnyModel() = runTest {
        val page = Page().apply { ring(150, 110, 50) }
        val studio = Studio(model = { null }, clock = { 0L }, decode = { page.pixels() })
        val r = studio.fromImage(byteArrayOf(1), "", null)
        assertEquals(Studio.How.TRACE, r.how)
        assertEquals(1, shapes(r.scene!!).size)
        // Nothing readable: said so, with what to try.
        val none = Studio(model = { null }, clock = { 0L }).fromImage(byteArrayOf(1), "", null)
        assertEquals(Studio.How.NONE, none.how)
        assertEquals(Studio.NO_PICTURE, none.said)
    }

    @Test
    fun aModelThatSeesGoesFirstUnlessTheUserAsksForTheirOwnLines() = runTest {
        val page = Page().apply { ring(150, 110, 50) }
        val eyes = Eyes("""{"say":"Bir top çizdim.","title":"Top","objects":[{"shape":"sphere"}]}""")
        val studio = Studio(model = { null }, eyes = { eyes }, clock = { 0L }, decode = { page.pixels() })
        assertEquals(Studio.How.MODEL, studio.fromImage(byteArrayOf(1), "", null).how)
        assertEquals(Studio.How.TRACE, studio.fromImage(byteArrayOf(1), "kâğıttaki çizgimi kaldır", null).how)
        assertEquals(1, eyes.calls)
        // A model that answers nonsense: the picture itself is used.
        val confused = Studio(model = { null }, eyes = { Eyes("bilmiyorum") }, clock = { 0L }, decode = { page.pixels() })
        assertEquals(Studio.How.TRACE, confused.fromImage(byteArrayOf(1), "", null).how)
    }
}
