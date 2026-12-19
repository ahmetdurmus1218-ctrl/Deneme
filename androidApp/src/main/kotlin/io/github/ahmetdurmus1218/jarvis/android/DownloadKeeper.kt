package io.github.ahmetdurmus1218.jarvis.android

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/**
 * Keeps Rick alive while an approved download runs, or while the code workshop has a job (D90), (Wikipedia is 3.7 GB and takes a long time): a
 * foreground service with a notification, so Android neither kills nor freezes Rick when the
 * screen goes off or the user switches apps, and the gate's progress and "done" messages arrive.
 * It does nothing else; the download itself runs in Rick Kapı. Rick still has no INTERNET permission.
 */
class DownloadKeeper : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_WORK) {
            // "Durdur" on the notification: the program being written stops (it can go on later from Atölye).
            runCatching { (application as JarvisApplication).graph.workshop.stopAll() }.onFailure { Log.w(TAG, "stop: ${it.message}") }
            return START_NOT_STICKY
        }
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "İndirmeler ve programlar", NotificationManager.IMPORTANCE_LOW))
        val coding = intent?.getBooleanExtra(EXTRA_CODING, false) == true
        val drawing = intent?.getBooleanExtra(EXTRA_DRAWING, false) == true
        val downloading = intent?.getBooleanExtra(EXTRA_DOWNLOADING, true) != false
        val open = packageManager.getLaunchIntentForPackage(packageName)?.let {
            android.app.PendingIntent.getActivity(this, 0, it, android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT)
        }
        val n: Notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(if (downloading) android.R.drawable.stat_sys_download else android.R.drawable.ic_menu_edit)
            .setContentTitle(
                listOfNotNull(
                    "dosya indiriyor".takeIf { downloading },
                    "resim çiziyor".takeIf { drawing },
                    "program yazıyor".takeIf { coding },
                ).let { parts -> "Rick " + parts.joinToString(", ").ifBlank { "çalışıyor" } },
            )
            .setContentText(
                when {
                    downloading -> "Ekranı kapatabilir, başka uygulamaya geçebilirsiniz; kopan indirme kaldığı yerden sürer."
                    drawing -> "Ekranı kapatabilirsiniz; çizim sürer, bitince Stüdyo'da hazır olur."
                    else -> "Başka uygulamaya geçebilirsiniz; program bitince Atölye'de hazır olur. Rick'i son kullanılanlardan kapatırsanız durur."
                },
            )
            .setContentIntent(open)
            .setOngoing(true)
            .apply {
                if (coding) {
                    val stop = android.app.PendingIntent.getService(
                        this@DownloadKeeper, 2, Intent(this@DownloadKeeper, DownloadKeeper::class.java).setAction(ACTION_STOP_WORK),
                        android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT,
                    )
                    addAction(0, "Durdur", stop)
                }
            }
            .build()
        val idle = !downloading && !coding && !drawing
        val type = (if (downloading) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0) or
            (if (coding || drawing || idle) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0)
        // Always first: a start asked with startForegroundService must reach startForeground, even when the
        // job is already over (a ready-made drawing takes milliseconds). Stopping the service before that
        // made Android close Rick (ForegroundServiceDidNotStartInTimeException, D107).
        runCatching { ServiceCompat.startForeground(this, ID, n, type) }
            .onFailure { Log.w(TAG, "foreground refused: ${it.message}"); stopSelf() }
        if (idle) {
            holdCpu(false)
            runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
            stopSelf()
            return START_NOT_STICKY
        }
        // With the screen off the CPU sleeps even for a foreground app: a picture (minutes of work)
        // would crawl or stop. A partial wake lock keeps the CPU on, never the screen, only while
        // drawing or writing a program, with a time limit in case "done" never comes.
        holdCpu(drawing || coding)
        return START_NOT_STICKY
    }

    private var cpu: android.os.PowerManager.WakeLock? = null

    private fun holdCpu(on: Boolean) {
        runCatching {
            if (on) {
                val lock = cpu ?: getSystemService(android.os.PowerManager::class.java)
                    .newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "Rick:work").also { it.setReferenceCounted(false); cpu = it }
                lock.acquire(CPU_LIMIT_MS)
            } else {
                cpu?.takeIf { it.isHeld }?.release()
            }
        }.onFailure { Log.w(TAG, "wake lock: ${it.message}") }
    }

    /**
     * Rick was swiped away from recent apps: the user closed it. The program being written stops (saved as
     * "Durduruldu", it goes on later with Devam), and the model leaves memory. A download goes on in Rick Kapı,
     * and a picture being drawn is finished, so the service stays only for those.
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        val app = application as JarvisApplication
        runCatching { app.graph.workshop.stopAll() }.onFailure { Log.w(TAG, "close: ${it.message}") }
        app.releaseOnClose("closed from recent apps")
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        holdCpu(false)
        super.onDestroy()
    }

    companion object {
        private const val TAG = "RickDownload"
        private const val CHANNEL = "rick-downloads"
        private const val ID = 43

        private const val EXTRA_DOWNLOADING = "downloading"
        private const val EXTRA_CODING = "coding"
        private const val EXTRA_DRAWING = "drawing"
        private const val ACTION_STOP_WORK = "io.github.ahmetdurmus1218.jarvis.STOP_WORK"
        /** Longest a single picture or program may keep the CPU awake (renewed on every change). */
        private const val CPU_LIMIT_MS = 45 * 60 * 1000L

        /** "Program hazır": the workshop finished while Rick may be out of sight (D90). */
        fun workshopDone(context: Context, text: String) = done(context, "Rick'in programı bitti", text)

        /** A finished job (a program, a picture) while Rick may be out of sight. */
        fun done(context: Context, title: String, text: String) {
            runCatching {
                val nm = context.getSystemService(NotificationManager::class.java)
                nm.createNotificationChannel(NotificationChannel(CHANNEL, "İndirmeler ve programlar", NotificationManager.IMPORTANCE_LOW))
                val open = context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
                    android.app.PendingIntent.getActivity(context, 1, it, android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT)
                }
                nm.notify(
                    DONE_ID,
                    NotificationCompat.Builder(context, CHANNEL)
                        .setSmallIcon(android.R.drawable.ic_menu_edit)
                        .setContentTitle(title)
                        .setContentText(text)
                        .setContentIntent(open)
                        .setAutoCancel(true)
                        .build(),
                )
            }.onFailure { Log.w(TAG, "done note: ${it.message}") }
        }

        private const val DONE_ID = 44

        /** Whether a start was asked and not yet followed by a stop. */
        @Volatile private var started = false

        /** Keeps Rick in the foreground while a download runs, a picture is drawn (D92) and/or the workshop has a job (D90). */
        fun keep(context: Context, downloading: Boolean, coding: Boolean = false, drawing: Boolean = false) {
            val i = Intent(context, DownloadKeeper::class.java)
                .putExtra(EXTRA_DOWNLOADING, downloading).putExtra(EXTRA_CODING, coding).putExtra(EXTRA_DRAWING, drawing)
            if (downloading || coding || drawing) {
                runCatching { ContextCompat.startForegroundService(context, i); started = true }
                    .onFailure { Log.w(TAG, "keeper: ${it.message}") }
            } else if (started) {
                // Not stopService: the start may still be on its way, and the service must first go to the
                // foreground (D107). It reads "nothing to keep", shows itself for a moment and stops.
                started = false
                runCatching { context.startService(i) }
                    .onFailure { Log.w(TAG, "keeper stop: ${it.message}"); runCatching { context.stopService(i) } }
            }
        }
    }
}
