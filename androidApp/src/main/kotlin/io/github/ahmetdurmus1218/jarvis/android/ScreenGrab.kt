package io.github.ahmetdurmus1218.jarvis.android

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream

/**
 * One look at the phone's screen for "ekrana bak" (D115).
 *
 * - Android itself asks the user every time ("Rick ekranınızı görsün mü?"); there is no lasting permission.
 * - One frame is taken, the screen share stops at once, and the picture stays in memory only: it goes to the
 *   model on the phone and is not saved. Rick has no INTERNET permission.
 * - If Rick's own window is in front, it steps aside for the moment of the picture, so the app behind is seen.
 * - Apps that hide their screen (banks, FLAG_SECURE) give a black frame: Rick then says it could not see.
 */
object ScreenGrab {
    private const val TAG = "RickScreen"
    private val busy = Mutex()

    /** Steps of one look, shared by the consent window, the capture service and [capture]. */
    internal class Look {
        val consent = CompletableDeferred<Boolean>()
        val go = CompletableDeferred<Unit>()
        val picture = CompletableDeferred<ByteArray?>()
    }

    @Volatile
    internal var current: Look? = null
        private set

    /**
     * A JPEG of what is on the screen now (the app behind Rick when Rick is in front), or null when the user
     * said no, the app hides its screen or the look failed.
     */
    suspend fun capture(context: Context, bridge: AndroidBridge): ByteArray? = busy.withLock {
        val look = Look()
        current = look
        try {
            context.startActivity(Intent(context, ScreenConsentActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            val yes = withTimeoutOrNull(120_000) { look.consent.await() } ?: false
            if (!yes) return@withLock null
            // The consent window has closed; if Rick's window is back in front, it steps aside for the picture.
            delay(350)
            val main = bridge.activity
            val hid = BubbleService.appInFront.value && main != null && main.moveTaskToBack(true)
            delay(if (hid) 900 else 250)
            look.go.complete(Unit)
            val jpeg = withTimeoutOrNull(15_000) { look.picture.await() }
            if (hid) {
                runCatching {
                    context.startActivity(
                        Intent(context, MainActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
                    )
                }.onFailure { Log.w(TAG, "could not come back to front: ${it.message}") }
            }
            jpeg
        } finally {
            if (!look.consent.isCompleted) look.consent.complete(false)
            if (!look.go.isCompleted) look.go.cancel()
            current = null
        }
    }

    /** RGBA pixels of one frame → a JPEG, longer side at most [maxSide]; null when the frame is (almost) all black. */
    internal fun toJpeg(frame: Bitmap, maxSide: Int = 1600): ByteArray? {
        if (looksBlank(frame)) return null
        val scale = minOf(1f, maxSide.toFloat() / maxOf(frame.width, frame.height))
        val out = if (scale < 1f) Bitmap.createScaledBitmap(frame, (frame.width * scale).toInt(), (frame.height * scale).toInt(), true) else frame
        return ByteArrayOutputStream().use { s -> out.compress(Bitmap.CompressFormat.JPEG, 85, s); s.toByteArray() }
    }

    /** A hidden (FLAG_SECURE) screen arrives black; a few hundred sample points tell. */
    private fun looksBlank(b: Bitmap): Boolean {
        var lit = 0
        val stepX = maxOf(1, b.width / 24)
        val stepY = maxOf(1, b.height / 40)
        var y = stepY / 2
        while (y < b.height) {
            var x = stepX / 2
            while (x < b.width) {
                val p = b.getPixel(x, y)
                if (((p shr 16) and 0xFF) + ((p shr 8) and 0xFF) + (p and 0xFF) > 24) lit++
                x += stepX
            }
            y += stepY
        }
        return lit < 6
    }
}

/** Shows Android's own screen-share question and hands the answer to the capture service. */
class ScreenConsentActivity : ComponentActivity() {
    private val ask = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val look = ScreenGrab.current
        val data = r.data
        if (look != null && r.resultCode == RESULT_OK && data != null) {
            // Android 14: the media-projection service starts while this window is still visible, before the
            // projection is taken.
            val svc = Intent(this, ScreenCaptureService::class.java)
                .putExtra(ScreenCaptureService.EXTRA_CODE, r.resultCode)
                .putExtra(ScreenCaptureService.EXTRA_DATA, data)
            val started = runCatching { startForegroundService(svc) }.isSuccess
            look.consent.complete(started)
        } else {
            look?.consent?.complete(false)
        }
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return
        if (ScreenGrab.current == null) { finish(); return }
        val mpm = getSystemService(MediaProjectionManager::class.java)
        val intent = if (Build.VERSION.SDK_INT >= 34) {
            // The whole screen, not one app: the user asked about what they see.
            mpm.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
        } else {
            mpm.createScreenCaptureIntent()
        }
        runCatching { ask.launch(intent) }.onFailure {
            ScreenGrab.current?.consent?.complete(false)
            finish()
        }
    }
}

/** Holds the screen share for the one frame (Android requires a foreground service of this type), then stops. */
class ScreenCaptureService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val look = ScreenGrab.current
        val code = intent?.getIntExtra(EXTRA_CODE, 0) ?: 0
        @Suppress("DEPRECATION")
        val data = intent?.getParcelableExtra<Intent>(EXTRA_DATA)
        if (look == null || data == null) { stopSelf(); return START_NOT_STICKY }
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Rick ekrana bakıyor", NotificationManager.IMPORTANCE_LOW))
        val n: Notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("Rick ekrana bir kez bakıyor")
            .setContentText("Tek kare alınır, kaydedilmez, telefondan çıkmaz.")
            .setOngoing(true)
            .build()
        val ok = runCatching {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        }.isSuccess
        if (!ok) { look.picture.complete(null); stopSelf(); return START_NOT_STICKY }
        val projection = runCatching { getSystemService(MediaProjectionManager::class.java).getMediaProjection(code, data) }.getOrNull()
        if (projection == null) { look.picture.complete(null); stopSelf(); return START_NOT_STICKY }
        scope.launch {
            val jpeg = runCatching {
                withTimeoutOrNull(20_000) { look.go.await() } ?: return@runCatching null
                grab(projection)
            }.onFailure { Log.w(TAG, "look failed: ${it.message}") }.getOrNull()
            runCatching { projection.stop() }
            look.picture.complete(jpeg)
            ServiceCompat.stopForeground(this@ScreenCaptureService, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private suspend fun grab(projection: MediaProjection): ByteArray? {
        val handler = Handler(Looper.getMainLooper())
        // Android 14 wants a callback before the virtual display.
        projection.registerCallback(object : MediaProjection.Callback() {}, handler)
        val bounds = getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
        val width = bounds.width()
        val height = bounds.height()
        val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        var display: VirtualDisplay? = null
        try {
            display = projection.createVirtualDisplay(
                "rick-look", width, height, resources.displayMetrics.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.surface, null, handler,
            )
            // The first frames can still show the closing consent window: take the newest after a short wait.
            var bitmap: Bitmap? = null
            for (attempt in 0 until 30) {
                delay(if (attempt == 0) 250 else 100)
                val image = reader.acquireLatestImage() ?: continue
                image.use { img ->
                    val plane = img.planes[0]
                    val rowPixels = plane.rowStride / plane.pixelStride
                    val full = Bitmap.createBitmap(rowPixels, height, Bitmap.Config.ARGB_8888)
                    full.copyPixelsFromBuffer(plane.buffer)
                    bitmap = if (rowPixels == width) full else Bitmap.createBitmap(full, 0, 0, width, height)
                }
                if (bitmap != null) break
            }
            return bitmap?.let { ScreenGrab.toJpeg(it) }
        } finally {
            display?.release()
            reader.close()
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "RickScreen"
        private const val CHANNEL = "rick_screen_look"
        private const val NOTIFICATION_ID = 4711
        const val EXTRA_CODE = "code"
        const val EXTRA_DATA = "data"
    }
}
