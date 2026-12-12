package io.github.ahmetdurmus1218.jarvis.android

import android.util.Log
import io.github.ahmetdurmus1218.jarvis.core.studio.ImageTo3D
import io.github.ahmetdurmus1218.jarvis.ui.studio.GgufPictureModel
import io.github.ahmetdurmus1218.jarvis.ui.studio.GgufVideoModel
import io.github.ahmetdurmus1218.jarvis.ui.studio.ZImagePictureModel

/**
 * stable-diffusion.cpp on the phone (D71) through librickpicture.so. Only the arm64 build has the
 * library; elsewhere [available] is false and the Studio falls back to the ONNX model (D69).
 * The model is read from the file (mmap: pages the phone can take back) for each picture and freed right
 * after, so nothing stays in memory while it is not drawing.
 */
object SdCpp {
    private const val TAG = "RickPicture"

    val available: Boolean by lazy {
        runCatching { System.loadLibrary("rickpicture") }.onFailure { Log.i(TAG, "no sd.cpp library: ${it.message}") }.isSuccess
    }

    fun draw(request: GgufPictureModel.Request, threads: Int): ImageTo3D.Pixels? {
        if (!available) return null
        val ctx = nativeOpen(request.modelPath, request.tinyDecoderPath, threads)
        if (ctx == 0L) {
            Log.w(TAG, "open failed: ${nativeLastError()}")
            return null
        }
        try {
            val dims = IntArray(3)
            val rgb = nativeDraw(ctx, request.prompt, request.seed, request.steps, request.width, request.height, "euler_a", 1f, dims)
            if (rgb == null) {
                Log.w(TAG, "draw failed: ${nativeLastError()}")
                return null
            }
            return GgufPictureModel.pixelsFromRgb(rgb, dims[0], dims[1], dims[2])
        } finally {
            nativeClose(ctx)
        }
    }

    /** One Z-Image-Turbo picture (D80): the model, its text encoder and the FLUX decoder are read, used and freed. */
    fun zimage(job: ZImagePictureModel.Job, threads: Int): ImageTo3D.Pixels? {
        if (!available) return null
        val ctx = nativeOpenDit(job.modelPath, job.textEncoderPath, job.vaePath, threads)
        if (ctx == 0L) {
            Log.w(TAG, "z-image open failed: ${nativeLastError()}")
            return null
        }
        try {
            val dims = IntArray(3)
            val rgb = nativeDraw(ctx, job.prompt, job.seed, job.steps, job.width, job.height, job.method, job.cfg, dims)
            if (rgb == null) {
                Log.w(TAG, "z-image draw failed: ${nativeLastError()}")
                return null
            }
            return GgufPictureModel.pixelsFromRgb(rgb, dims[0], dims[1], dims[2])
        } finally {
            nativeClose(ctx)
        }
    }

    /** One clip (D76): the video model, its text encoder and decoder are read, used and freed. */
    fun video(job: GgufVideoModel.Job, threads: Int): List<ImageTo3D.Pixels>? {
        if (!available) return null
        val ctx = nativeOpenVideo(job.modelPath, job.textEncoderPath, job.decoderPath, job.tinyDecoder, threads)
        if (ctx == 0L) {
            Log.w(TAG, "video open failed: ${nativeLastError()}")
            return null
        }
        try {
            val dims = IntArray(5)
            val rgb = nativeVideo(
                ctx, job.prompt, job.negative, job.seed, job.steps, job.width, job.height, job.frames, job.fps,
                job.shift, job.method, job.cfg, job.tiled, dims,
            )
            if (rgb == null) {
                Log.w(TAG, "video failed: ${nativeLastError()}")
                return null
            }
            return framesFromRgb(rgb, dims[0], dims[1], dims[2], dims[3])
        } finally {
            nativeClose(ctx)
        }
    }

    /** sd.cpp's clip is [C, W, H, T] with C fastest: frame after frame of packed pixels. */
    internal fun framesFromRgb(rgb: ByteArray, width: Int, height: Int, channels: Int, frames: Int): List<ImageTo3D.Pixels> {
        val size = width * height * channels
        require(width > 0 && height > 0 && channels >= 3 && frames > 0 && rgb.size >= size * frames) { "short clip" }
        return List(frames) { f -> GgufPictureModel.pixelsFromRgb(rgb.copyOfRange(f * size, (f + 1) * size), width, height, channels) }
    }

    /** D82: the engine seen from the Studio while it draws (steps, a first look, "Durdur"). */
    val watch: io.github.ahmetdurmus1218.jarvis.ui.studio.EngineWatch = object : io.github.ahmetdurmus1218.jarvis.ui.studio.EngineWatch {
        override fun state(): io.github.ahmetdurmus1218.jarvis.ui.studio.EngineWatch.State {
            val v = IntArray(4)
            if (available) nativeProgress(v)
            val phases = io.github.ahmetdurmus1218.jarvis.ui.studio.EngineWatch.Phase.entries
            return io.github.ahmetdurmus1218.jarvis.ui.studio.EngineWatch.State(phases.getOrElse(v[0]) { phases[0] }, v[1], v[2], v[3])
        }

        override fun preview(): ImageTo3D.Pixels? {
            if (!available) return null
            val dims = IntArray(3)
            val rgb = nativePreview(dims) ?: return null
            return runCatching { GgufPictureModel.pixelsFromRgb(rgb, dims[0], dims[1], dims[2]) }.getOrNull()
        }

        override fun cancel() {
            if (available) nativeCancel()
        }
    }

    private external fun nativeProgress(out: IntArray)
    private external fun nativePreview(out: IntArray): ByteArray?
    private external fun nativeCancel()
    private external fun nativeOpen(model: String, tinyDecoder: String?, threads: Int): Long
    private external fun nativeDraw(
        ctx: Long, prompt: String, seed: Long, steps: Int, width: Int, height: Int, method: String, cfg: Float, out: IntArray,
    ): ByteArray?
    private external fun nativeOpenDit(model: String, textEncoder: String, vae: String, threads: Int): Long
    private external fun nativeOpenVideo(model: String, textEncoder: String, decoder: String, tiny: Boolean, threads: Int): Long
    private external fun nativeVideo(
        ctx: Long, prompt: String, negative: String, seed: Long, steps: Int, width: Int, height: Int, frames: Int, fps: Int,
        shift: Float, method: String, cfg: Float, tiled: Boolean, out: IntArray,
    ): ByteArray?
    private external fun nativeClose(ctx: Long)
    private external fun nativeLastError(): String
}
