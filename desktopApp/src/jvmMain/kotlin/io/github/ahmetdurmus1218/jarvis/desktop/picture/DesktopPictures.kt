package io.github.ahmetdurmus1218.jarvis.desktop.picture

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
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
import io.github.ahmetdurmus1218.jarvis.ui.studio.GgufPictureModel
import io.github.ahmetdurmus1218.jarvis.ui.studio.LockedPictureModel
import io.github.ahmetdurmus1218.jarvis.ui.studio.PreferredPictureModel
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
        GgufPictureModel(
            storage, registry,
            // The graphics card decodes the full VAE in a moment; TAESD is for phones.
            tinyDecoder = false,
            engineAvailable = { cliZip(storage, registry) != null },
            draw = { r -> SdCli.draw(cliZip(storage, registry) ?: error("sd-cli missing"), binDir, r) },
            jpeg = ::jpeg,
            log = { m, t -> System.err.println("RickPicture: $m: $t") },
        ),
        onnx(storage, registry),
    )

    /** The verified sd.cpp zip, when installed. */
    private fun cliZip(storage: ModelStorage, registry: ModelRegistry): File? =
        registry.lock.items.firstOrNull { it.id == SdCli.LOCK_ID }?.takeIf { storage.isInstalled(it) }?.let { File(storage.pathOf(it)) }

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

    fun exe(zip: File, binDir: File): File {
        val dir = LlamaServerEngine.unpackOnce(zip, binDir)
        return dir.walkTopDown().firstOrNull { it.isFile && (it.name == "sd-cli.exe" || it.name == "sd-cli") } ?: error("sd-cli not in ${zip.name}")
    }

    fun draw(zip: File, binDir: File, r: GgufPictureModel.Request): ImageTo3D.Pixels? {
        val exe = exe(zip, binDir).also { it.setExecutable(true) }
        val work = File(binDir, "sd-work").apply { mkdirs() }
        val prompt = File(work, "prompt.txt").apply { writeText(r.prompt) }
        val out = File(work, "out.png").apply { delete() }
        val p = ProcessBuilder(args(exe.absolutePath, r, prompt.absolutePath, out.absolutePath))
            .directory(exe.parentFile).redirectErrorStream(true).redirectOutput(File(binDir, "sd-cli.log")).start()
        if (!p.waitFor(TIMEOUT_MINUTES, TimeUnit.MINUTES)) {
            p.descendants().forEach { it.destroy() }
            p.destroyForcibly()
            error("sd-cli timed out")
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
    private val env = OrtEnvironment.getEnvironment()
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
