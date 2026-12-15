package io.github.ahmetdurmus1218.jarvis.desktop.voice

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import java.nio.FloatBuffer
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * D109: ONNX Runtime 1.32 and sherpa-onnx's own 1.28.2 copy live in one process on the PC. The app loads
 * ONNX Runtime first (Main.kt); then sherpa's library loads too and ONNX Runtime still works.
 */
class OnnxRuntimeWithSherpaTest {
    @Test
    fun bothRuntimesLoadInTheAppsOrder() {
        val env = OrtEnvironment.getEnvironment()
        // sherpa-onnx's own loader: its onnxruntime copy, then its JNI library.
        Class.forName("com.k2fsa.sherpa.onnx.LibraryUtils").getMethod("load").invoke(null)
        OnnxTensor.createTensor(env, FloatBuffer.wrap(floatArrayOf(1f, 2f)), longArrayOf(2)).use {
            assertEquals(2, it.floatBuffer.remaining())
        }
        println("ONNX Runtime ${env.version} with sherpa-onnx loaded")
    }
}
