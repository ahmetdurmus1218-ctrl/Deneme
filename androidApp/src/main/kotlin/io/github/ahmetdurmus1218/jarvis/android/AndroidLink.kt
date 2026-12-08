package io.github.ahmetdurmus1218.jarvis.android

import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import io.github.ahmetdurmus1218.jarvis.ui.LinkSpeaker
import io.github.ahmetdurmus1218.jarvis.ui.QrScanner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors

/** Plays the link's tones (D58) through the phone's loudspeaker: plain media audio, nothing recorded. */
class AndroidLinkSpeaker : LinkSpeaker {
    override val rate: Int = 48_000

    override suspend fun play(pcm: ShortArray) {
        if (pcm.isEmpty()) return
        val track = withContext(Dispatchers.IO) {
            AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(pcm.size * 2)
                .build()
        }
        try {
            track.write(pcm, 0, pcm.size)
            track.play()
            // Static mode: wait for the burst to finish (plus a short gap so frames never overlap).
            delay(pcm.size * 1000L / rate + GAP_MS)
        } catch (e: Exception) {
            Log.w(TAG, "link tone failed", e)
        } finally {
            runCatching { track.stop() }
            track.release()
        }
    }

    private companion object {
        const val GAP_MS = 120L
        const val TAG = "RickLink"
    }
}

/** Reads the PC's QR codes with the back camera (CameraX + ZXing); frames are decoded and dropped. */
class AndroidQrScanner(
    private val ensurePermission: suspend () -> Boolean,
    private val lifecycleOwner: () -> LifecycleOwner?,
) : QrScanner {
    @Composable
    override fun Scanner(modifier: Modifier, onText: (String) -> Unit) {
        val context = LocalContext.current
        val deliver by rememberUpdatedState(onText)
        var granted by remember { mutableStateOf<Boolean?>(null) }
        LaunchedEffect(Unit) { granted = ensurePermission() }
        if (granted != true) {
            Box(modifier, contentAlignment = Alignment.Center) {
                if (granted == false) Text("Kamera izni gerekli. Telefon Ayarları → Uygulamalar → Rick → İzinler → Kamera.")
            }
            return
        }
        val previewView = remember {
            PreviewView(context).apply {
                implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                scaleType = PreviewView.ScaleType.FILL_CENTER
            }
        }
        var error by remember { mutableStateOf<String?>(null) }
        DisposableEffect(Unit) {
            val owner = lifecycleOwner()
            val executor = Executors.newSingleThreadExecutor()
            val reader = QRCodeReader()
            val hints = mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE), DecodeHintType.TRY_HARDER to true)
            var last = ""
            var provider: ProcessCameraProvider? = null
            val main = ContextCompat.getMainExecutor(context)
            if (!context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) || owner == null) {
                error = "Bu cihazda kamera yok."
            } else {
                val future = ProcessCameraProvider.getInstance(context)
                future.addListener({
                    try {
                        val p = future.get()
                        provider = p
                        val preview = androidx.camera.core.Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
                        val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                        analysis.setAnalyzer(executor) { proxy ->
                            val text = runCatching { decode(proxy, reader, hints) }.getOrNull()
                            proxy.close()
                            // The same code is seen many times a second: pass on each one once in a row.
                            if (text != null && text != last) {
                                last = text
                                main.execute { deliver(text) }
                            }
                        }
                        val selector = if (p.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA
                        p.unbindAll()
                        p.bindToLifecycle(owner, selector, preview, analysis)
                    } catch (e: Exception) {
                        Log.w("RickLink", "scanner camera unavailable", e)
                        error = "Kamera açılamadı. Başka bir uygulama kullanıyor olabilir."
                    }
                }, main)
            }
            onDispose {
                runCatching { provider?.unbindAll() }
                executor.shutdown()
            }
        }
        Box(modifier) {
            AndroidView(factory = { previewView }, modifier = Modifier.matchParentSize())
            error?.let { Box(Modifier.matchParentSize(), contentAlignment = Alignment.Center) { Text(it) } }
        }
    }

    /** The Y (brightness) plane is all a QR reader needs; rows may be padded (rowStride). */
    private fun decode(proxy: ImageProxy, reader: QRCodeReader, hints: Map<DecodeHintType, Any>): String? {
        val plane = proxy.planes[0]
        val w = proxy.width
        val h = proxy.height
        val stride = plane.rowStride
        val buf = plane.buffer.apply { rewind() }
        val y = ByteArray(w * h)
        if (stride == w) {
            buf.get(y, 0, minOf(y.size, buf.remaining()))
        } else {
            for (row in 0 until h) {
                buf.position(row * stride)
                buf.get(y, row * w, minOf(w, buf.remaining()))
            }
        }
        val source = PlanarYUVLuminanceSource(y, w, h, 0, 0, w, h, false)
        return try {
            reader.decode(BinaryBitmap(HybridBinarizer(source)), hints).text
        } catch (_: Exception) {
            null
        } finally {
            reader.reset()
        }
    }
}

internal fun deviceLabel(context: Context): String =
    android.os.Build.MODEL?.takeIf { it.isNotBlank() } ?: context.packageManager.getApplicationLabel(context.applicationInfo).toString()
