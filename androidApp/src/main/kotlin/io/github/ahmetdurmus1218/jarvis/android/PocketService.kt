package io.github.ahmetdurmus1218.jarvis.android

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.github.ahmetdurmus1218.jarvis.core.AssistantName
import io.github.ahmetdurmus1218.jarvis.ui.CoreMode
import io.github.ahmetdurmus1218.jarvis.ui.Pocket
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Rick in the notification bar (D95): the big core flicked up puts the window away and this keeps the
 * conversation going. Rick listens for its name (if continuous listening is on), answers aloud and
 * finishes what it was saying. The notification says what Rick is doing; "Konuş" listens, "Sus" quiets
 * it, "Kapat" ends it, a tap opens Rick again. The microphone is used on the phone only, as on screen.
 */
class PocketService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var watch: Job? = null
    private val app get() = application as JarvisApplication

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val controller = app.graph.sharedController
        when (intent?.action) {
            ACTION_STOP -> {
                controller?.leavePocket()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_TALK -> controller?.toggleListening()
            ACTION_HUSH -> controller?.stopSpeaking()
        }
        show(controller?.mode?.value ?: CoreMode.IDLE, controller?.subtitle?.value.orEmpty())
        if (watch == null && controller != null) {
            watch = scope.launch {
                combine(controller.mode, controller.subtitle) { m, s -> m to s }.collect { (m, s) -> show(m, s) }
            }
        }
        return START_NOT_STICKY
    }

    private fun show(mode: CoreMode, said: String) {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "${AssistantName.SHORT} arka planda", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
            PendingIntent.FLAG_IMMUTABLE,
        )
        fun action(a: String, code: Int) = PendingIntent.getService(this, code, Intent(this, PocketService::class.java).setAction(a), PendingIntent.FLAG_IMMUTABLE)
        val handsFree = app.graph.settings.state.value.handsFree
        val title = when (mode) {
            CoreMode.LISTENING -> "${AssistantName.SHORT} dinliyor"
            CoreMode.THINKING -> "${AssistantName.SHORT} düşünüyor"
            CoreMode.SPEAKING -> "${AssistantName.SHORT} konuşuyor"
            CoreMode.IDLE -> if (handsFree) "${AssistantName.SHORT} arka planda · “${AssistantName.SHORT}, …” deyin" else "${AssistantName.SHORT} arka planda"
        }
        val b = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle(title)
            .setContentText(said.ifBlank { "Dokunun: ${AssistantName.SHORT}'i açın · Konuş: dinler" })
            .setStyle(NotificationCompat.BigTextStyle().bigText(said.ifBlank { "Dokunun: ${AssistantName.SHORT}'i açın · Konuş: dinler" }))
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
        if (mic()) b.addAction(0, if (mode == CoreMode.LISTENING) "Bitir" else "Konuş", action(ACTION_TALK, 1))
        if (mode == CoreMode.SPEAKING) b.addAction(0, "Sus", action(ACTION_HUSH, 2))
        b.addAction(0, "Kapat", action(ACTION_STOP, 3))
        val types = (if (mic()) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0) or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        runCatching { ServiceCompat.startForeground(this, NOTIFICATION_ID, b.build(), types) }
            .onFailure { stopSelf() }
    }

    private fun mic() = ContextCompat.checkSelfPermission(this, android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    override fun onCreate() {
        super.onCreate()
        active = true
    }

    override fun onDestroy() {
        active = false
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        /** Rick is in the notification bar (the conversation goes on without the window). */
        @Volatile var active = false
            private set

        private const val CHANNEL = "rick-pocket"
        private const val NOTIFICATION_ID = 44
        private const val ACTION_STOP = "io.github.ahmetdurmus1218.jarvis.POCKET_STOP"
        private const val ACTION_TALK = "io.github.ahmetdurmus1218.jarvis.POCKET_TALK"
        private const val ACTION_HUSH = "io.github.ahmetdurmus1218.jarvis.POCKET_HUSH"

        /** Rick's window came back: the notification goes. */
        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, PocketService::class.java)) }
        }
    }
}

/**
 * [Pocket] for the phone: started while Rick's window is still in front (Android lets the microphone go
 * on in the background only then), then the window steps back and the home screen shows.
 */
class AndroidPocket(private val context: Context, private val activity: () -> MainActivity?) : Pocket {
    override val label = "bildirim çubuğunda"

    override fun enter(): Boolean {
        val a = activity() ?: return false
        // Without the notification (permission never given, or notifications turned off for Rick), the window
        // would step back and Rick would simply vanish: ask first and stay on screen.
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) {
            if (android.os.Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
            ) {
                a.launchOnUi { a.ensurePermission(android.Manifest.permission.POST_NOTIFICATIONS) }
            }
            android.widget.Toast.makeText(context, "Bildirim çubuğuna gidebilmem için bildirim izni gerekiyor. İzin verip yeniden yukarı atın.", android.widget.Toast.LENGTH_LONG).show()
            return false
        }
        val started = runCatching { ContextCompat.startForegroundService(context, Intent(context, PocketService::class.java)) }.isSuccess
        if (!started) return false
        a.moveTaskToBack(true)
        return true
    }
}
