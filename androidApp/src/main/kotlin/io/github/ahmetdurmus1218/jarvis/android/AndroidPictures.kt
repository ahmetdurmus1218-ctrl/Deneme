package io.github.ahmetdurmus1218.jarvis.android

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry
import io.github.ahmetdurmus1218.jarvis.core.studio.ImageTo3D
import io.github.ahmetdurmus1218.jarvis.core.studio.picture.Net
import io.github.ahmetdurmus1218.jarvis.core.studio.picture.Port
import io.github.ahmetdurmus1218.jarvis.core.studio.picture.Tensor
import io.github.ahmetdurmus1218.jarvis.ui.ModelStorage
import io.github.ahmetdurmus1218.jarvis.ui.PictureModel
import io.github.ahmetdurmus1218.jarvis.ui.VideoModel
import io.github.ahmetdurmus1218.jarvis.ui.studio.GgufPictureModel
import io.github.ahmetdurmus1218.jarvis.ui.studio.GgufVideoModel
import io.github.ahmetdurmus1218.jarvis.ui.studio.LockedPictureModel
import io.github.ahmetdurmus1218.jarvis.ui.studio.PreferredPictureModel
import io.github.ahmetdurmus1218.jarvis.ui.studio.ZImagePictureModel
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.FloatBuffer
import java.nio.IntBuffer
import java.nio.LongBuffer
import java.nio.ShortBuffer

/**
 * The Studio's picture model on the phone: stable-diffusion.cpp with a 4-bit GGUF (D71), or the older
 * ONNX Runtime path (D69), on the CPU (the phone's fast cores).
 * The words and the picture never leave the phone.
 */
object AndroidPictures {
    private const val TAG = "RickPicture"

    /**
     * Z-Image-Turbo (D80) when installed, then the 8-bit SD-Turbo GGUF (D71), then the ONNX model (D69) for
     * those who have it. Z-Image draws 512x512 here: eight steps take minutes on a phone's CPU.
     */
    fun model(context: Context, storage: ModelStorage, registry: ModelRegistry = ModelRegistry.bundled): PictureModel = PreferredPictureModel(
        listOf(
        ZImagePictureModel(
            storage, registry,
            size = 512,
            engineAvailable = { SdCpp.available },
            draw = { SdCpp.zimage(it, threads()) },
            jpeg = ::jpeg,
            log = { m, t -> Log.w(TAG, m, t) },
            watch = SdCpp.watch,
            slow = true,
        ),
        GgufPictureModel(
            storage, registry,
            tinyDecoder = true,
            engineAvailable = { SdCpp.available },
            draw = { SdCpp.draw(it, threads()) },
            jpeg = ::jpeg,
            log = { m, t -> Log.w(TAG, m, t) },
            watch = SdCpp.watch,
        ),
        onnx(storage, registry),
        ),
    )

    /** Erasing (MI-GAN) and redrawing (SD-Turbo) a painted part of a photo, on the CPU. */
    fun fixer(storage: ModelStorage, registry: ModelRegistry = ModelRegistry.bundled) = io.github.ahmetdurmus1218.jarvis.ui.studio.PhotoFixer(
        storage, registry,
        openNet = { OrtNet(it, threads()) },
        readText = { File(it).readText() },
    )

    private fun onnx(storage: ModelStorage, registry: ModelRegistry): LockedPictureModel = LockedPictureModel(
        storage, registry,
        openNet = { OrtNet(it, threads()) },
        readText = { File(it).readText() },
        jpeg = ::jpeg,
        log = { m, t -> Log.w(TAG, m, t) },
    )

    /**
     * The video model (D76). Phones with 12 GB or more get the model's own size (832x480) and Wan's full
     * decoder in tiles, the look the user picked; smaller phones a quarter of the pixels with TAEHV.
     */
    fun videos(context: Context, storage: ModelStorage, registry: ModelRegistry = ModelRegistry.bundled): VideoModel {
        val big = ramGb(context) >= BIG_PHONE_GB
        return GgufVideoModel(
            storage, registry,
            fullDecoder = big,
            tiled = true,
            width = if (big) 832 else 416,
            height = if (big) 480 else 240,
            maxSeconds = if (big) 3 else 2,
            engineAvailable = { SdCpp.available },
            run = { SdCpp.video(it, threads()) },
            jpeg = ::jpeg,
            log = { m, t -> Log.w(TAG, m, t) },
            watch = SdCpp.watch,
        )
    }

    /** 12 GB phones report ~11.2-11.8 GB to apps. */
    private const val BIG_PHONE_GB = 11.0

    /** The big cores only: the small ones slow every step down to their pace. */
    private fun threads(): Int = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 4)

    /** Total memory of the phone in GB, for the offer ("8 GB or more is best"). */
    fun ramGb(context: Context): Double {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val info = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        return info.totalMem / 1e9
    }

    fun jpeg(p: ImageTo3D.Pixels): ByteArray {
        val bmp = Bitmap.createBitmap(p.argb, p.width, p.height, Bitmap.Config.ARGB_8888)
        return ByteArrayOutputStream().use { out ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 92, out)
            bmp.recycle()
            out.toByteArray()
        }
    }
}

/**
 * One part of the picture model on ONNX Runtime's CPU provider (D69). The same code on the phone and
 * the PC (the Java API is identical); the steps around it live in :core's [PicturePipeline].
 */
internal class OrtNet(path: String, threads: Int) : Net {
    private val env = OrtEnvironment.getEnvironment()
    private val options = OrtSession.SessionOptions().apply {
        // Basic: the full set takes ~15 s more to load each time for ~20% faster steps.
        setOptimizationLevel(OrtSession.SessionOptions.OptLevel.BASIC_OPT)
        setIntraOpNumThreads(threads)
        // The phone: lowest peak memory over speed (no arena keeping freed blocks).
        setCPUArenaAllocator(false)
        setMemoryPatternOptimization(false)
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
