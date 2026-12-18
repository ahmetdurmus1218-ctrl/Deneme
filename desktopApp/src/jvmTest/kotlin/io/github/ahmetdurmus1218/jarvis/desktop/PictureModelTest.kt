package io.github.ahmetdurmus1218.jarvis.desktop

import io.github.ahmetdurmus1218.jarvis.core.studio.ImageTo3D
import io.github.ahmetdurmus1218.jarvis.core.studio.picture.ClipTokenizer
import io.github.ahmetdurmus1218.jarvis.core.studio.picture.PicturePipeline
import io.github.ahmetdurmus1218.jarvis.desktop.picture.DesktopPictures
import io.github.ahmetdurmus1218.jarvis.desktop.picture.OrtNet
import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The real picture model (D69) on ONNX Runtime, when its files are at RICK_PICTURE_DIR (the Hugging
 * Face layout: text_encoder/, unet/, vae_decoder/, tokenizer/). Skipped otherwise: CI has no 2.5 GB model.
 * RICK_PICTURE_OUT gets the pictures, for the quality gallery (docs/QUALITY.md).
 */
class PictureModelTest {
    private val dir = System.getenv("RICK_PICTURE_DIR")?.let(::File)?.takeIf { it.isDirectory }

    private fun tokenizer(d: File) = ClipTokenizer(File(d, "tokenizer/vocab.json").readText(), File(d, "tokenizer/merges.txt").readText())

    @Test
    fun tokenizerMatchesTheReference() {
        val d = dir ?: return
        val t = tokenizer(d)
        // From the reference CLIPTokenizer (transformers) on the same files.
        assertContentEquals(
            intArrayOf(49406, 320, 1579, 4558, 2761, 525, 518, 2117, 536, 3424, 267, 4774),
            t.encode("a white horse running on the beach at sunset, professional photograph, realistic, natural light, sharp focus, highly detailed").copyOf(12),
        )
        System.getenv("RICK_TOKEN_CASES")?.let { File(it) }?.takeIf { it.isFile }?.readLines()?.filter { it.contains('\t') }?.forEach { line ->
            val (text, ids) = line.split('\t')
            assertContentEquals(ids.split(',').map { it.trim().toInt() }.toIntArray(), t.encode(text), text)
        }
    }

    @Test
    fun drawsRealPictures() = runBlocking {
        val d = dir ?: return@runBlocking
        val out = File(System.getenv("RICK_PICTURE_OUT") ?: "build/pictures").apply { mkdirs() }
        val threads = Runtime.getRuntime().availableProcessors()
        val pipeline = PicturePipeline(tokenizer(d)) { part ->
            OrtNet(File(d, when (part) { PicturePipeline.Part.TEXT -> "text_encoder"; PicturePipeline.Part.UNET -> "unet"; PicturePipeline.Part.VAE -> "vae_decoder"; PicturePipeline.Part.ENCODER -> "vae_encoder" } + "/model.onnx").path, threads)
        }
        val prompts = (System.getenv("RICK_PICTURE_PROMPTS")?.let { File(it).readLines() } ?: listOf("1\ta red apple on a wooden table, professional photograph, realistic"))
            .filter { it.contains('\t') }
        for (line in prompts) {
            val (name, prompt) = line.split('\t', limit = 2)
            val t0 = System.currentTimeMillis()
            val px = pipeline.make(prompt, seed = 1)
            val ms = System.currentTimeMillis() - t0
            File(out, "$name.jpg").writeBytes(DesktopPictures.jpeg(px))
            println("PICTURE $name ${ms}ms $prompt")
            // Not blank, not one flat colour.
            val lum = px.argb.map { ((it shr 16 and 255) + (it shr 8 and 255) + (it and 255)) / 3 }
            val mean = lum.average()
            val sd = kotlin.math.sqrt(lum.sumOf { (it - mean) * (it - mean) } / lum.size)
            assertTrue(sd > 12, "$name looks flat (sd $sd)")
        }
    }
}

class SdCliTest {
    @Test
    fun oneStepWithoutGuidanceAndThePromptFromAFile() {
        val r = io.github.ahmetdurmus1218.jarvis.ui.studio.GgufPictureModel.Request("C:/m/sd.gguf", "a fox; rm -rf", 7)
        val a = io.github.ahmetdurmus1218.jarvis.desktop.picture.SdCli.args("sd-cli.exe", r, "p.txt", "o.png")
        assertEquals("sd-cli.exe", a.first())
        fun after(flag: String) = a[a.indexOf(flag) + 1]
        assertEquals("C:/m/sd.gguf", after("-m"))
        assertEquals("p.txt", after("--prompt-file"))
        assertEquals("1", after("--steps"))
        assertEquals("1.0", after("--cfg-scale"))
        assertEquals("7", after("-s"))
        kotlin.test.assertFalse(a.any { "fox" in it }, "the words travel in a file, never on the command line")
    }

    @Test
    fun zImageReadsTheWordsOnTheCpuAndDrawsEightSteps() {
        val j = io.github.ahmetdurmus1218.jarvis.ui.studio.ZImagePictureModel.Job("C:/m/z.gguf", "C:/m/q.gguf", "C:/m/ae.safetensors", "a fox; rm -rf", 7, 1024, 1024)
        val a = io.github.ahmetdurmus1218.jarvis.desktop.picture.SdCli.zimageArgs("sd-cli.exe", j, "p.txt", "o.png")
        fun after(flag: String) = a[a.indexOf(flag) + 1]
        assertEquals("C:/m/z.gguf", after("--diffusion-model"))
        assertEquals("C:/m/q.gguf", after("--llm"))
        assertEquals("C:/m/ae.safetensors", after("--vae"))
        assertEquals("te=cpu", after("--backend"))
        assertEquals("8", after("--steps"))
        assertEquals("euler", after("--sampling-method"))
        assertEquals("1.0", after("--cfg-scale"))
        assertEquals("1024", after("-W"))
        assertTrue("--vae-tiling" in a)
        kotlin.test.assertFalse(a.any { "fox" in it }, "the words travel in a file, never on the command line")
    }

    /**
     * The real Z-Image-Turbo files through the app's own sd-cli path (D80). Set JARVIS_ZIMAGE_DIR (z.gguf,
     * q.gguf, ae.safetensors), JARVIS_SDCLI_ZIP (a zip holding an sd-cli built for this machine) and
     * optionally RICK_ZIMAGE_PROMPTS (name<TAB>prompt lines) and RICK_PICTURE_OUT.
     */
    @Test
    fun zImageDrawsRealPictures() {
        val d = System.getenv("JARVIS_ZIMAGE_DIR")?.let(::File) ?: return
        val zip = System.getenv("JARVIS_SDCLI_ZIP")?.let(::File) ?: return
        val out = File(System.getenv("RICK_PICTURE_OUT") ?: "build/pictures").apply { mkdirs() }
        val bin = kotlin.io.path.createTempDirectory("sdbin").toFile()
        val prompts = (System.getenv("RICK_ZIMAGE_PROMPTS")?.let { File(it).readLines() } ?: listOf("z1\ta red apple on a wooden table, professional photograph, realistic"))
            .filter { it.contains('\t') }
        val size = System.getenv("RICK_ZIMAGE_SIZE")?.toInt() ?: 512
        for (line in prompts) {
            val (name, prompt) = line.split('\t', limit = 2)
            val job = io.github.ahmetdurmus1218.jarvis.ui.studio.ZImagePictureModel.Job(
                File(d, "z.gguf").path, File(d, "q.gguf").path, File(d, "ae.safetensors").path, prompt, 11, size, size,
            )
            val t0 = System.currentTimeMillis()
            val px = io.github.ahmetdurmus1218.jarvis.desktop.picture.SdCli.zimage(zip, bin, job)!!
            println("ZIMAGE $name ${System.currentTimeMillis() - t0}ms $prompt")
            assertEquals(size, px.width)
            File(out, "$name.jpg").writeBytes(DesktopPictures.jpeg(px))
            val lum = px.argb.map { ((it shr 16 and 255) + (it shr 8 and 255) + (it and 255)) / 3 }
            val mean = lum.average()
            val sd = kotlin.math.sqrt(lum.sumOf { (it - mean) * (it - mean) } / lum.size)
            assertTrue(sd > 12, "$name looks flat (sd $sd)")
        }
    }

    @Test
    fun sdCliProgressIsReadFromItsOwnBars() {
        val p = io.github.ahmetdurmus1218.jarvis.desktop.picture.SdCliWatch
        fun st(tail: String, before: Boolean = false) = p.parse(tail, before).let { Triple(it.phase, it.done, it.total) }
        assertEquals(Triple(io.github.ahmetdurmus1218.jarvis.ui.studio.EngineWatch.Phase.LOADING, 0, 0), st("[INFO ] loading model\n"))
        assertEquals(Triple(io.github.ahmetdurmus1218.jarvis.ui.studio.EngineWatch.Phase.LOADING, 300, 686), st("  |######    | 300/686 -   0.51MB/s\r"))
        assertEquals(Triple(io.github.ahmetdurmus1218.jarvis.ui.studio.EngineWatch.Phase.SAMPLING, 3, 8), st("|####| 686/686 - 0.5MB/s\n  |=====>      | 3/8 - 24.10s/it\r"))
        assertEquals(Triple(io.github.ahmetdurmus1218.jarvis.ui.studio.EngineWatch.Phase.SAMPLING, 3, 8), st("|=====| 3/8 - 1.52it/s"))
        assertEquals(Triple(io.github.ahmetdurmus1218.jarvis.ui.studio.EngineWatch.Phase.DECODING, 0, 0), st("|==========| 8/8 - 24.10s/it\n"))
        // The decoder is read only after the last step (seen in a real run): that is the finishing, not a new loading.
        assertEquals(Triple(io.github.ahmetdurmus1218.jarvis.ui.studio.EngineWatch.Phase.DECODING, 0, 0), st("|=====| 7/8 - 3.1s/it|==========| 8/8 - 3.1s/it\n  |####  | 98/138 - 20.1MB/s"))
        assertEquals(Triple(io.github.ahmetdurmus1218.jarvis.ui.studio.EngineWatch.Phase.DECODING, 0, 0), st("  |####  | 98/138 - 20.1MB/s", before = true))
        assertTrue(p.parse("|==========| 8/8 - 24.10s/it\n", false).sampled)
        assertEquals(
            listOf("--preview", "proj", "--preview-path", File("p.png").absolutePath, "--preview-interval", "1"),
            io.github.ahmetdurmus1218.jarvis.desktop.picture.SdCli.previewArgs(File("p.png")),
        )
    }

    /** D82, real: a Z-Image picture shows its steps and a first look, and "Durdur" ends sd-cli at once. */
    @Test
    fun zImageShowsItsStepsAndStops() {
        val d = System.getenv("JARVIS_ZIMAGE_DIR")?.let(::File) ?: return
        val zip = System.getenv("JARVIS_SDCLI_ZIP")?.let(::File) ?: return
        val bin = kotlin.io.path.createTempDirectory("sdbin").toFile()
        val size = System.getenv("RICK_ZIMAGE_SIZE")?.toInt() ?: 256
        val job = io.github.ahmetdurmus1218.jarvis.ui.studio.ZImagePictureModel.Job(
            File(d, "z.gguf").path, File(d, "q.gguf").path, File(d, "ae.safetensors").path, "a red apple on a wooden table", 11, size, size,
        )
        val sd = io.github.ahmetdurmus1218.jarvis.desktop.picture.SdCli
        fun watchWhile(stopAtStep: Int?): Pair<ImageTo3D.Pixels?, List<String>> {
            val seen = mutableListOf<String>()
            var result: ImageTo3D.Pixels? = null
            val t = Thread { result = sd.zimage(zip, bin, job) }.apply { start() }
            var version = 0
            var stopped = false
            while (t.isAlive) {
                val s = sd.watch.state()
                val line = "${s.phase} ${s.done}/${s.total}"
                if (seen.lastOrNull() != line) { seen += line; println("WATCH $line") }
                if (s.previewVersion != version && s.previewVersion != 0) {
                    version = s.previewVersion
                    sd.watch.preview()?.let { seen += "preview ${it.width}x${it.height}" }
                }
                if (!stopped && stopAtStep != null && s.phase == io.github.ahmetdurmus1218.jarvis.ui.studio.EngineWatch.Phase.SAMPLING && s.done >= stopAtStep) {
                    stopped = true
                    val t0 = System.currentTimeMillis()
                    sd.watch.cancel()
                    t.join(30_000)
                    seen += "stopped in ${System.currentTimeMillis() - t0} ms"
                }
                Thread.sleep(300)
            }
            t.join()
            return result to seen
        }
        val (picture, steps) = watchWhile(null)
        assertEquals(size, picture?.width)
        assertTrue(steps.any { it.startsWith("SAMPLING") && it.endsWith("/8") }, "$steps")
        assertTrue(steps.any { it.startsWith("preview") }, "a first look comes while it draws: $steps")
        val (none, stopSteps) = watchWhile(stopAtStep = 2)
        assertEquals(null, none, "a stopped drawing gives no picture")
        println("STOP ${stopSteps.last { it.startsWith("stopped") }}")
    }
}
