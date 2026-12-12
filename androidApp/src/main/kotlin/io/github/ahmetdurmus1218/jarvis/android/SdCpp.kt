package io.github.ahmetdurmus1218.jarvis.android

import android.util.Log
import io.github.ahmetdurmus1218.jarvis.core.studio.ImageTo3D
import io.github.ahmetdurmus1218.jarvis.ui.studio.GgufPictureModel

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
            val rgb = nativeDraw(ctx, request.prompt, request.seed, request.steps, request.width, request.height, dims)
            if (rgb == null) {
                Log.w(TAG, "draw failed: ${nativeLastError()}")
                return null
            }
            return GgufPictureModel.pixelsFromRgb(rgb, dims[0], dims[1], dims[2])
        } finally {
            nativeClose(ctx)
        }
    }

    private external fun nativeOpen(model: String, tinyDecoder: String?, threads: Int): Long
    private external fun nativeDraw(ctx: Long, prompt: String, seed: Long, steps: Int, width: Int, height: Int, out: IntArray): ByteArray?
    private external fun nativeClose(ctx: Long)
    private external fun nativeLastError(): String
}
