package io.github.ahmetdurmus1218.jarvis.desktop.picture

import io.github.ahmetdurmus1218.jarvis.desktop.quietOnnx
import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry
import io.github.ahmetdurmus1218.jarvis.core.studio.ImageTo3D
import io.github.ahmetdurmus1218.jarvis.core.studio.picture.Net
import io.github.ahmetdurmus1218.jarvis.core.studio.picture.Port
import io.github.ahmetdurmus1218.jarvis.core.studio.picture.Tensor
import io.github.ahmetdurmus1218.jarvis.ui.ModelStorage
import io.github.ahmetdurmus1218.jarvis.desktop.llm.LlamaServerEngine
import io.github.ahmetdurmus1218.jarvis.ui.PictureModel
import io.github.ahmetdurmus1218.jarvis.ui.VideoModel
import io.github.ahmetdurmus1218.jarvis.ui.studio.GgufPictureModel
import io.github.ahmetdurmus1218.jarvis.ui.studio.EngineWatch
import io.github.ahmetdurmus1218.jarvis.ui.studio.GgufVideoModel
import io.github.ahmetdurmus1218.jarvis.ui.studio.LockedPictureModel
import io.github.ahmetdurmus1218.jarvis.ui.studio.PreferredPictureModel
import io.github.ahmetdurmus1218.jarvis.ui.studio.ZImagePictureModel
import java.util.concurrent.TimeUnit
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.FloatBuffer
import java.nio.IntBuffer
import java.nio.LongBuffer
import java.nio.ShortBuffer
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam

/**
 * The Studio's picture model on the PC: the 8-bit GGUF on stable-diffusion.cpp's official Windows Vulkan
 * build (sd-cli.exe, D71) on the graphics card, else the ONNX model (D69) on the CPU for those who have it.
 */
object DesktopPictures {
    fun model(storage: ModelStorage, binDir: File, registry: ModelRegistry = ModelRegistry.bundled): PictureModel = PreferredPictureModel(
        listOf(
        // D80: the best model first, at its own size (1024) on the graphics card.
        ZImagePictureModel(
            storage, registry,
            size = 1024,
            engineAvailable = { cliZip(storage, registry) != null },
            draw = { j -> SdCli.zimage(cliZip(storage, registry) ?: error("sd-cli missing"), binDir, j) },
            jpeg = ::jpeg,
            log = { m, t -> System.err.println("RickPicture: $m: $t") },
            watch = SdCli.watch,
        ),
        GgufPictureModel(
            storage, registry,
            // The graphics card decodes the full VAE in a moment; TAESD is for phones.
            tinyDecoder = false,
            engineAvailable = { cliZip(storage, registry) != null },
            draw = { r -> SdCli.draw(cliZip(storage, registry) ?: error("sd-cli missing"), binDir, r) },
            jpeg = ::jpeg,
            log = { m, t -> System.err.println("RickPicture: $m: $t") },
            watch = SdCli.watch,
        ),
        onnx(storage, registry),
        ),
    )

    /**
     * The video model (D76) on the same sd-cli: the model's own size, Wan's full decoder on the graphics
     * card (in tiles, for 8 GB cards), the text encoder on the CPU so the card keeps room for the clip.
     */
    fun videos(storage: ModelStorage, binDir: File, registry: ModelRegistry = ModelRegistry.bundled): VideoModel = GgufVideoModel(
        storage, registry,
        fullDecoder = true,
        tiled = true,
        width = 832,
        height = 480,
        maxSeconds = 5,
        engineAvailable = { cliZip(storage, registry) != null },
        run = { job -> SdCli.video(cliZip(storage, registry) ?: error("sd-cli missing"), binDir, job) },
        jpeg = ::jpeg,
        log = { m, t -> System.err.println("RickVideo: $m: $t") },
        watch = SdCli.watch,
    )

    /** The verified sd.cpp zip, when installed. */
    private fun cliZip(storage: ModelStorage, registry: ModelRegistry): File? =
        registry.lock.items.firstOrNull { it.id == SdCli.LOCK_ID }?.takeIf { storage.isInstalled(it) }?.let { File(storage.pathOf(it)) }

    /** Erasing (MI-GAN) and redrawing (SD-Turbo) a painted part of a photo. */
    fun fixer(storage: ModelStorage, registry: ModelRegistry = ModelRegistry.bundled) = io.github.ahmetdurmus1218.jarvis.ui.studio.PhotoFixer(
        storage, registry,
        openNet = { OrtNet(it, Runtime.getRuntime().availableProcessors().coerceIn(1, 16)) },
        readText = { File(it).readText() },
    )

    private fun onnx(storage: ModelStorage, registry: ModelRegistry): LockedPictureModel = LockedPictureModel(
        storage, registry,
        openNet = { OrtNet(it, Runtime.getRuntime().availableProcessors().coerceIn(1, 16)) },
        readText = { File(it).readText() },
        jpeg = ::jpeg,
        log = { m, t -> System.err.println("RickPicture: $m: $t") },
    )

    fun jpeg(p: ImageTo3D.Pixels, quality: Float = 0.92f): ByteArray {
        val img = BufferedImage(p.width, p.height, BufferedImage.TYPE_INT_RGB)
        img.setRGB(0, 0, p.width, p.height, p.argb, 0, p.width)
        val writer = ImageIO.getImageWritersByFormatName("jpg").next()
        return ByteArrayOutputStream().use { out ->
            ImageIO.createImageOutputStream(out).use { ios ->
                writer.output = ios
                val param = writer.defaultWriteParam.apply { compressionMode = ImageWriteParam.MODE_EXPLICIT; compressionQuality = quality }
                writer.write(null, IIOImage(img, null, null), param)
                writer.dispose()
            }
            out.toByteArray()
        }
    }
}

/**
 * stable-diffusion.cpp's command-line program (D71), started for each picture with 127.0.0.1-only work:
 * it reads the GGUF, draws and writes a PNG. Its outbound traffic is blocked by the firewall rules every
 * unpacked .exe gets (DesktopBridge.firewallRules).
 */
object SdCli {
    const val LOCK_ID = "bin-sd-cpp-vulkan"
    private const val TIMEOUT_MINUTES = 10L

    fun args(exe: String, r: GgufPictureModel.Request, promptFile: String, out: String): List<String> = listOf(
        exe, "-m", r.modelPath, "--mmap",
        "--prompt-file", promptFile,
        "-o", out,
        "-W", r.width.toString(), "-H", r.height.toString(),
        "--steps", r.steps.toString(),
        "--cfg-scale", "1.0",
        "--sampling-method", "euler_a",
        "-s", r.seed.toString(),
    ) + (r.tinyDecoderPath?.let { listOf("--taesd", it) } ?: emptyList())

    /** A clip: sd-cli's video mode, frames written as a numbered PNG sequence (no FFmpeg needed). */
    fun videoArgs(exe: String, j: GgufVideoModel.Job, promptFile: String, negativeFile: String, outPattern: String): List<String> = listOf(
        exe, "-M", "vid_gen", "--mmap",
        "--diffusion-model", j.modelPath,
        "--t5xxl", j.textEncoderPath,
        if (j.tinyDecoder) "--tae" else "--vae", j.decoderPath,
        "--backend", "te=cpu",
        "--prompt-file", promptFile,
        "--negative-prompt-file", negativeFile,
        "-o", outPattern,
        "-W", j.width.toString(), "-H", j.height.toString(),
        "--video-frames", j.frames.toString(),
        "--fps", j.fps.toString(),
        "--steps", j.steps.toString(),
        "--cfg-scale", j.cfg.toString(),
        "--sampling-method", j.method,
        "--flow-shift", j.shift.toString(),
        "-s", j.seed.toString(),
    ) + (if (j.tiled) listOf("--vae-tiling") else emptyList())

    fun video(zip: File, binDir: File, j: GgufVideoModel.Job): List<ImageTo3D.Pixels>? {
        val exe = exe(zip, binDir).also { it.setExecutable(true) }
        val work = File(binDir, "sd-video").apply { deleteRecursively(); mkdirs() }
        val prompt = File(work, "prompt.txt").apply { writeText(j.prompt) }
        val negative = File(work, "negative.txt").apply { writeText(j.negative) }
        val pattern = File(work, "f_%03d.png").absolutePath
        val log = File(binDir, "sd-video.log")
        val p = ProcessBuilder(videoArgs(exe.absolutePath, j, prompt.absolutePath, negative.absolutePath, pattern))
            .directory(exe.parentFile).redirectErrorStream(true).redirectOutput(log).start().let(io.github.ahmetdurmus1218.jarvis.desktop.proc.ChildProcesses::adopt)
        watch.begin(p, log, null)
        try {
            if (!p.waitFor(VIDEO_TIMEOUT_MINUTES, TimeUnit.MINUTES)) {
                p.descendants().forEach { it.destroy() }
                p.destroyForcibly()
                error("sd-cli video timed out")
            }
            if (watch.wasStopped()) return null
            val frames = work.listFiles { f -> f.name.startsWith("f_") && f.name.endsWith(".png") }.orEmpty().sortedBy { it.name }
            if (p.exitValue() != 0 || frames.isEmpty()) error("sd-cli video failed (${p.exitValue()}), see sd-video.log")
            return frames.map { f ->
                val img = ImageIO.read(f) ?: error("unreadable frame ${f.name}")
                val argb = IntArray(img.width * img.height)
                img.getRGB(0, 0, img.width, img.height, argb, 0, img.width)
                ImageTo3D.Pixels(img.width, img.height, argb)
            }
        } finally {
            watch.end()
            work.deleteRecursively()
        }
    }

    private const val VIDEO_TIMEOUT_MINUTES = 60L

    /** sd-cli writes its latest first look here at every step (D82). */
    fun previewArgs(preview: File): List<String> = listOf("--preview", "proj", "--preview-path", preview.absolutePath, "--preview-interval", "1")

    /** D82: the running sd-cli seen from the Studio. */
    val watch = SdCliWatch()

    fun exe(zip: File, binDir: File): File {
        val dir = LlamaServerEngine.unpackOnce(zip, binDir)
        return dir.walkTopDown().firstOrNull { it.isFile && (it.name == "sd-cli.exe" || it.name == "sd-cli") } ?: error("sd-cli not in ${zip.name}")
    }

    /**
     * Z-Image-Turbo (D80): the diffusion model on the graphics card, Qwen3 (the words) on the CPU so the
     * 8 GB card keeps room for the picture, the FLUX decoder in tiles.
     */
    fun zimageArgs(exe: String, j: ZImagePictureModel.Job, promptFile: String, out: String): List<String> = listOf(
        exe, "--mmap",
        "--diffusion-model", j.modelPath,
        "--llm", j.textEncoderPath,
        "--vae", j.vaePath,
        "--backend", "te=cpu",
        "--prompt-file", promptFile,
        "-o", out,
        "-W", j.width.toString(), "-H", j.height.toString(),
        "--steps", j.steps.toString(),
        "--cfg-scale", j.cfg.toString(),
        "--sampling-method", j.method,
        "-s", j.seed.toString(),
        "--vae-tiling",
    )

    /** A photo edit (D125): FLUX.2 klein with the photo as its reference image, 4 steps, no guidance. */
    data class EditJob(
        val modelPath: String, val vaePath: String, val textEncoderPath: String,
        val inputPath: String, val instruction: String,
        val width: Int, val height: Int, val seed: Long, val steps: Int = 4,
    )

    /**
     * FLUX.2 klein edit (D125), the same layout as Z-Image: the diffusion model on the graphics card, Qwen3 (the
     * words) on the CPU, the decoder in tiles so an 8 GB card has room. `-r` is the photo to change.
     */
    fun editArgs(exe: String, j: EditJob, promptFile: String, out: String): List<String> = listOf(
        exe, "--mmap",
        "--diffusion-model", j.modelPath,
        "--llm", j.textEncoderPath,
        "--vae", j.vaePath,
        "--backend", "te=cpu",
        "-r", j.inputPath,
        "--prompt-file", promptFile,
        "-o", out,
        "-W", j.width.toString(), "-H", j.height.toString(),
        "--steps", j.steps.toString(),
        "--cfg-scale", "1.0",
        "--sampling-method", "euler",
        "-s", j.seed.toString(),
        "--vae-tiling",
    )

    fun edit(zip: File, binDir: File, j: EditJob): ImageTo3D.Pixels? =
        run(zip, binDir) { exe, prompt, out -> prompt.writeText(j.instruction); editArgs(exe, j, prompt.absolutePath, out.absolutePath) }

    fun zimage(zip: File, binDir: File, j: ZImagePictureModel.Job): ImageTo3D.Pixels? =
        run(zip, binDir) { exe, prompt, out -> prompt.writeText(j.prompt); zimageArgs(exe, j, prompt.absolutePath, out.absolutePath) }

    fun draw(zip: File, binDir: File, r: GgufPictureModel.Request): ImageTo3D.Pixels? =
        run(zip, binDir) { exe, prompt, out -> prompt.writeText(r.prompt); args(exe, r, prompt.absolutePath, out.absolutePath) }

    // One sd-cli at a time: the Studio's pictures and photo edits share the work folder and the graphics card.
    @Synchronized
    private fun run(zip: File, binDir: File, command: (exe: String, prompt: File, out: File) -> List<String>): ImageTo3D.Pixels? {
        val exe = exe(zip, binDir).also { it.setExecutable(true) }
        val work = File(binDir, "sd-work").apply { mkdirs() }
        val prompt = File(work, "prompt.txt")
        val out = File(work, "out.png").apply { delete() }
        val preview = File(work, "preview.png").apply { delete() }
        val log = File(binDir, "sd-cli.log")
        // D82: a first look at every step (the latents through a fixed colour projection: nearly free).
        val p = ProcessBuilder(command(exe.absolutePath, prompt, out) + previewArgs(preview))
            .directory(exe.parentFile).redirectErrorStream(true).redirectOutput(log).start().let(io.github.ahmetdurmus1218.jarvis.desktop.proc.ChildProcesses::adopt)
        watch.begin(p, log, preview)
        try {
            if (!p.waitFor(TIMEOUT_MINUTES, TimeUnit.MINUTES)) {
                p.descendants().forEach { it.destroy() }
                p.destroyForcibly()
                error("sd-cli timed out")
            }
            if (watch.wasStopped()) return null
        } finally {
            watch.end()
            preview.delete()
        }
        if (p.exitValue() != 0 || !out.isFile) error("sd-cli failed (${p.exitValue()}), see sd-cli.log")
        val img = ImageIO.read(out) ?: error("unreadable picture")
        val argb = IntArray(img.width * img.height)
        img.getRGB(0, 0, img.width, img.height, argb, 0, img.width)
        out.delete()
        return ImageTo3D.Pixels(img.width, img.height, argb)
    }
}

/**
 * One part of the picture model on ONNX Runtime's CPU provider (D69). The same code on the phone and
 * the PC (the Java API is identical); the steps around it live in :core's [PicturePipeline].
 */
class OrtNet(path: String, threads: Int) : Net {
    private val env = quietOnnx()
    private val options = OrtSession.SessionOptions().apply {
        // Basic: the full set takes ~15 s more to load each time for ~20% faster steps.
        setOptimizationLevel(OrtSession.SessionOptions.OptLevel.BASIC_OPT)
        setIntraOpNumThreads(threads)
    }
    private val session: OrtSession = env.createSession(path, options)

    override val inputs: List<Port> = session.inputInfo.values.map { n ->
        Port(n.name, kindOf((n.info as TensorInfo).type))
    }

    override suspend fun run(feed: Map<String, Tensor>): Map<String, Tensor> {
        val made = feed.mapValues { (_, t) -> toOrt(t) }
        try {
            session.run(made).use { result ->
                val out = LinkedHashMap<String, Tensor>()
                for (entry in result) {
                    val v = entry.value as? OnnxTensor ?: continue
                    out[entry.key] = fromOrt(v)
                }
                return out
            }
        } finally {
            made.values.forEach { it.close() }
        }
    }

    override fun close() {
        runCatching { session.close() }
        runCatching { options.close() }
    }

    private fun toOrt(t: Tensor): OnnxTensor = when (t.kind) {
        Tensor.Kind.F32 -> OnnxTensor.createTensor(env, FloatBuffer.wrap(t.data as FloatArray), t.shape)
        Tensor.Kind.F16 -> OnnxTensor.createTensor(env, ShortBuffer.wrap(t.data as ShortArray), t.shape, OnnxJavaType.FLOAT16)
        Tensor.Kind.I32 -> OnnxTensor.createTensor(env, IntBuffer.wrap(t.data as IntArray), t.shape)
        Tensor.Kind.I64 -> OnnxTensor.createTensor(env, LongBuffer.wrap(t.data as LongArray), t.shape)
    }

    private fun fromOrt(v: OnnxTensor): Tensor {
        val info = v.info
        val shape = info.shape
        return when (info.type) {
            OnnxJavaType.FLOAT16 -> v.shortBuffer.let { b -> Tensor(shape, Tensor.Kind.F16, ShortArray(b.remaining()).also { b.get(it) }) }
            OnnxJavaType.INT32 -> v.intBuffer.let { b -> Tensor(shape, Tensor.Kind.I32, IntArray(b.remaining()).also { b.get(it) }) }
            OnnxJavaType.INT64 -> v.longBuffer.let { b -> Tensor(shape, Tensor.Kind.I64, LongArray(b.remaining()).also { b.get(it) }) }
            else -> v.floatBuffer.let { b -> Tensor(shape, Tensor.Kind.F32, FloatArray(b.remaining()).also { b.get(it) }) }
        }
    }

    private fun kindOf(t: OnnxJavaType): Tensor.Kind = when (t) {
        OnnxJavaType.FLOAT16 -> Tensor.Kind.F16
        OnnxJavaType.INT32 -> Tensor.Kind.I32
        OnnxJavaType.INT64 -> Tensor.Kind.I64
        else -> Tensor.Kind.F32
    }
}

/**
 * D82: the running sd-cli as the Studio sees it. Its steps come from its own progress bars in the log
 * ("| 3/8 - 2.10s/it" while drawing, "MB/s" while it reads the model), its first look from the preview file
 * it rewrites at every step, and "Durdur" ends the process.
 */
class SdCliWatch : EngineWatch {
    @Volatile private var process: Process? = null
    @Volatile private var log: File? = null
    @Volatile private var preview: File? = null
    @Volatile private var stopped = false
    @Volatile private var sampled = false

    fun begin(p: Process, log: File, preview: File?) {
        stopped = false
        sampled = false
        this.log = log
        this.preview = preview
        process = p
    }

    fun end() {
        process = null
        log = null
        preview = null
    }

    fun wasStopped(): Boolean = stopped

    override fun state(): EngineWatch.State {
        val l = log ?: return EngineWatch.State(EngineWatch.Phase.IDLE, 0, 0, 0)
        val r = parse(tail(l), sampled)
        sampled = r.sampled
        val version = preview?.takeIf { it.isFile }?.lastModified()?.let { (it xor (it ushr 32)).toInt() } ?: 0
        return EngineWatch.State(r.phase, r.done, r.total, version)
    }

    override fun preview(): ImageTo3D.Pixels? = runCatching {
        val img = ImageIO.read(preview ?: return null) ?: return null
        val argb = IntArray(img.width * img.height)
        img.getRGB(0, 0, img.width, img.height, argb, 0, img.width)
        ImageTo3D.Pixels(img.width, img.height, argb)
    }.getOrNull()

    override fun cancel() {
        val p = process ?: return
        stopped = true
        p.descendants().forEach { it.destroy() }
        p.destroy()
    }

    private fun tail(f: File): String = runCatching {
        java.io.RandomAccessFile(f, "r").use { r ->
            val n = minOf(r.length(), 8192L)
            r.seek(r.length() - n)
            ByteArray(n.toInt()).also { r.readFully(it) }.toString(Charsets.UTF_8)
        }
    }.getOrDefault("")

    companion object {
        private val BAR = Regex("""(\d+)/(\d+) -\s*[\d.]+\s*([A-Za-z/]+)""")

        /** What the log says: the phase, its counts, and whether the sampler has finished in this run. */
        data class Parsed(val phase: EngineWatch.Phase, val done: Int, val total: Int, val sampled: Boolean)

        /**
         * The phase from the end of sd-cli's log. Bars in bytes a second are a model being read, bars in "it"
         * units are steps. Once the sampler ran to its end ([sampledBefore], or seen here) everything that
         * follows, the decoder's loading and its tiles, is the finishing.
         */
        fun parse(tail: String, sampledBefore: Boolean): Parsed {
            var after = sampledBefore
            var last = Parsed(EngineWatch.Phase.LOADING, 0, 0, after)
            for (m in BAR.findAll(tail)) {
                val done = m.groupValues[1].toIntOrNull() ?: 0
                val total = m.groupValues[2].toIntOrNull() ?: 0
                val bytes = m.groupValues[3].endsWith("B/s")
                last = when {
                    after -> Parsed(EngineWatch.Phase.DECODING, 0, 0, true)
                    bytes -> Parsed(EngineWatch.Phase.LOADING, done, total, false)
                    total in 1..done -> { after = true; Parsed(EngineWatch.Phase.DECODING, 0, 0, true) }
                    else -> Parsed(EngineWatch.Phase.SAMPLING, done, total, false)
                }
            }
            return last
        }
    }
}
