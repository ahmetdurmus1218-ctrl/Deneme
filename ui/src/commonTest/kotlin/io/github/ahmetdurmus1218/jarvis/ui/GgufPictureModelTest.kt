package io.github.ahmetdurmus1218.jarvis.ui

import io.github.ahmetdurmus1218.jarvis.core.models.LockedItem
import io.github.ahmetdurmus1218.jarvis.core.models.ModelLock
import io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry
import io.github.ahmetdurmus1218.jarvis.core.studio.ImageTo3D
import io.github.ahmetdurmus1218.jarvis.core.studio.picture.PictureMaker
import io.github.ahmetdurmus1218.jarvis.core.studio.picture.PicturePipeline
import io.github.ahmetdurmus1218.jarvis.ui.studio.GgufPictureModel
import io.github.ahmetdurmus1218.jarvis.ui.studio.PreferredPictureModel
import io.github.ahmetdurmus1218.jarvis.ui.studio.ZImagePictureModel
import io.github.ahmetdurmus1218.jarvis.ui.studio.picturesToOffer
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GgufPictureModelTest {
    private val item = LockedItem(
        GgufPictureModel.ID, "picture", listOf("android", "desktop"), "SD-Turbo q4", GgufPictureModel.GROUP,
        "https://huggingface.co/x/resolve/r/sd.gguf", "huggingface.co", "sd.gguf", 100, "0".repeat(64), "r", "o",
    )
    private val taesd = item.copy(id = GgufPictureModel.TAESD, platforms = listOf("android"), fileName = "taesd.safetensors")
    private val registry = ModelRegistry(ModelLock(1, items = listOf(item, taesd)))
    private val installed = mutableSetOf<String>()

    private val storage = object : ModelStorage {
        override fun isInstalled(item: LockedItem) = item.id in installed
        override fun pathOf(item: LockedItem) = "/models/${item.fileName}"
        override fun commit(item: LockedItem, tempPath: String) {}
        override fun delete(item: LockedItem) {}
        override fun deleteTemp(tempPath: String) {}
        override fun importedUnverifiedFiles() = emptyList<String>()
        override fun keepUnverified(tempPath: String, fileName: String) {}
        override suspend fun pickAndImport(): ImportOutcome = ImportOutcome.Cancelled
        override suspend fun adoptExisting(items: List<LockedItem>, onCandidate: (LockedItem) -> Unit) = emptySet<String>()
    }

    private fun model(engine: Boolean = true, tiny: Boolean = false, draw: suspend (GgufPictureModel.Request) -> ImageTo3D.Pixels? = { ImageTo3D.Pixels(2, 1, intArrayOf(1, 2)) }) =
        GgufPictureModel(storage, registry, tinyDecoder = tiny, engineAvailable = { engine }, draw = draw, jpeg = { p -> byteArrayOf(p.width.toByte(), p.height.toByte()) })

    @Test
    fun readyNeedsTheVerifiedFileAndAnEngine() {
        assertFalse(model().ready(), "nothing installed")
        installed += item.id
        assertTrue(model().ready())
        assertFalse(model(engine = false).ready(), "the emulator's x86_64 build has no engine")
        assertFalse(model(tiny = true).ready(), "the phone also needs the tiny decoder")
        installed += taesd.id
        assertTrue(model(tiny = true).ready())
        assertEquals(GgufPictureModel.GROUP, model().group)
    }

    @Test
    fun drawsOneStepWithoutGuidanceFromTheLockedFile() = runTest {
        installed += item.id
        var seen: GgufPictureModel.Request? = null
        val stages = mutableListOf<PicturePipeline.Stage>()
        val out = model(draw = { seen = it; ImageTo3D.Pixels(2, 1, intArrayOf(1, 2)) }).maker.make("a red fox", 42) { stages += it.stage }
        assertContentEquals(byteArrayOf(2, 1), out)
        assertEquals(GgufPictureModel.Request("/models/sd.gguf", "a red fox", 42, null, steps = 1, width = 512, height = 512), seen)
        installed += taesd.id
        model(tiny = true, draw = { seen = it; ImageTo3D.Pixels(1, 1, intArrayOf(0)) }).maker.make("a red fox", 42) {}
        assertEquals("/models/taesd.safetensors", seen?.tinyDecoderPath)
        assertEquals(listOf(PicturePipeline.Stage.READING, PicturePipeline.Stage.DRAWING, PicturePipeline.Stage.FINISHING), stages)
    }

    @Test
    fun aFailedDrawIsNoPicture() = runTest {
        installed += item.id
        assertNull(model(draw = { null }).maker.make("x", 1) {})
        assertNull(model(draw = { error("out of memory") }).maker.make("x", 1) {})
    }

    @Test
    fun rgbBecomesOpaqueArgb() {
        val p = GgufPictureModel.pixelsFromRgb(byteArrayOf(-1, 0, 0, 0, -128, 1), 2, 1)
        assertContentEquals(intArrayOf(0xFFFF0000.toInt(), 0xFF008001.toInt()), p.argb)
        val rgba = GgufPictureModel.pixelsFromRgb(byteArrayOf(1, 2, 3, 99), 1, 1, channels = 4)
        assertEquals(0xFF010203.toInt(), rgba.argb.single())
        assertFailsWith<IllegalArgumentException> { GgufPictureModel.pixelsFromRgb(byteArrayOf(1, 2), 1, 1) }
    }

    private class Fixed(override val group: String, var isReady: Boolean, val bytes: ByteArray) : PictureModel {
        override fun ready() = isReady
        override val maker = PictureMaker { _, _, _ -> bytes }
    }

    @Test
    fun theCompressedModelWinsAndTheOldOneStillWorks() = runTest {
        val gguf = Fixed("picture-sd-gguf", false, byteArrayOf(1))
        val onnx = Fixed("picture-sd-turbo", true, byteArrayOf(2))
        val both = PreferredPictureModel(gguf, onnx)
        assertEquals("picture-sd-gguf", both.group, "the download offer is the compressed model")
        assertTrue(both.ready())
        assertContentEquals(byteArrayOf(2), both.maker.make("x", 1) {}, "an earlier ONNX download keeps drawing")
        gguf.isReady = true
        assertContentEquals(byteArrayOf(1), both.maker.make("x", 1) {})
        onnx.isReady = false
        gguf.isReady = false
        assertFalse(both.ready())
        assertNull(both.maker.make("x", 1) {})
    }

    // ---- Z-Image-Turbo (D80) ----

    private fun zItem(id: String, name: String) = item.copy(id = id, group = ZImagePictureModel.GROUP, fileName = name)
    private val zItems = listOf(
        zItem(ZImagePictureModel.MODEL, "z.gguf"), zItem(ZImagePictureModel.TEXT, "q.gguf"), zItem(ZImagePictureModel.VAE, "ae.safetensors"),
    )

    private fun zimage(engine: Boolean = true, draw: suspend (ZImagePictureModel.Job) -> ImageTo3D.Pixels? = { ImageTo3D.Pixels(3, 3, IntArray(9)) }) =
        ZImagePictureModel(storage, ModelRegistry(ModelLock(1, items = zItems)), size = 512, engineAvailable = { engine }, draw = draw, jpeg = { p -> byteArrayOf(p.width.toByte()) })

    @Test
    fun zImageNeedsAllThreeFilesAndDrawsEightEulerSteps() = runTest {
        assertFalse(zimage().ready())
        installed += ZImagePictureModel.MODEL
        installed += ZImagePictureModel.TEXT
        assertFalse(zimage().ready(), "the decoder is missing")
        installed += ZImagePictureModel.VAE
        assertTrue(zimage().ready())
        assertFalse(zimage(engine = false).ready())
        var seen: ZImagePictureModel.Job? = null
        assertContentEquals(byteArrayOf(3), zimage(draw = { seen = it; ImageTo3D.Pixels(3, 3, IntArray(9)) }).maker.make("a red fox", 42) {})
        assertEquals(ZImagePictureModel.Job("/models/z.gguf", "/models/q.gguf", "/models/ae.safetensors", "a red fox", 42, 512, 512, 8, "euler", 1f), seen)
        assertNull(zimage(draw = { error("out of memory") }).maker.make("x", 1) {})
    }

    @Test
    fun theBestReadyModelDrawsAndOnlyBetterOnesAreOffered() = runTest {
        val z = object : PictureModel {
            var isReady = false
            override val group = ZImagePictureModel.GROUP
            override fun ready() = isReady
            override val maker = PictureMaker { _, _, _ -> byteArrayOf(9) }
            override val offer = PictureOffer("z", "z", "z")
        }
        val sd = object : PictureModel {
            var isReady = false
            override val group = GgufPictureModel.GROUP
            override fun ready() = isReady
            override val maker = PictureMaker { _, _, _ -> byteArrayOf(1) }
            override val offer = PictureOffer("sd", "sd", "sd")
        }
        val onnx = Fixed("picture-sd-turbo", false, byteArrayOf(2))
        val all = PreferredPictureModel(listOf(z, sd, onnx))
        assertEquals(listOf<PictureModel>(z, sd), picturesToOffer(all.choices), "nothing ready: both offered, the old ONNX model never")
        sd.isReady = true
        assertContentEquals(byteArrayOf(1), all.maker.make("x", 1) {})
        assertEquals(listOf<PictureModel>(z), picturesToOffer(all.choices), "SD-Turbo ready: Z-Image is still offered")
        z.isReady = true
        assertContentEquals(byteArrayOf(9), all.maker.make("x", 1) {}, "the best one draws")
        assertEquals(emptyList(), picturesToOffer(all.choices))
    }
}
