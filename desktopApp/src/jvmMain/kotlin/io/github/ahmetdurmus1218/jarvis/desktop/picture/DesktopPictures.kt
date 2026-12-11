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
import io.github.ahmetdurmus1218.jarvis.ui.studio.LockedPictureModel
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

/** The Studio's picture model on the PC (D69): ONNX Runtime on the CPU, all cores. */
object DesktopPictures {
    fun model(storage: ModelStorage, registry: ModelRegistry = ModelRegistry.bundled): LockedPictureModel = LockedPictureModel(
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
