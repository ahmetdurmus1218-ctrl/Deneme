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
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "İndirmeler ve programlar", NotificationManager.IMPORTANCE_LOW))
        val coding = intent?.getBooleanExtra(EXTRA_CODING, false) == true
        val downloading = intent?.getBooleanExtra(EXTRA_DOWNLOADING, true) != false
        val open = packageManager.getLaunchIntentForPackage(packageName)?.let {
            android.app.PendingIntent.getActivity(this, 0, it, android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT)
        }
        val n: Notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(if (downloading) android.R.drawable.stat_sys_download else android.R.drawable.ic_menu_edit)
            .setContentTitle(
                when {
                    downloading && coding -> "Rick indiriyor ve program yazıyor"
                    coding -> "Rick program yazıyor"
                    else -> "Rick dosya indiriyor"
                },
            )
            .setContentText(
                if (coding && !downloading) "Başka uygulamaya geçebilirsiniz; program bitince Atölye'de hazır olur."
                else "Ekranı kapatabilir, başka uygulamaya geçebilirsiniz; kopan indirme kaldığı yerden sürer.",
            )
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        val type = (if (downloading) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0) or
            (if (coding) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0)
        runCatching { ServiceCompat.startForeground(this, ID, n, type) }
            .onFailure { Log.w(TAG, "foreground refused: ${it.message}"); stopSelf() }
        return START_NOT_STICKY
    }

    companion object {
        private const val TAG = "RickDownload"
        private const val CHANNEL = "rick-downloads"
        private const val ID = 43

        private const val EXTRA_DOWNLOADING = "downloading"
        private const val EXTRA_CODING = "coding"

        /** "Program hazır": the workshop finished while Rick may be out of sight (D90). */
        fun workshopDone(context: Context, text: String) {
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
                        .setContentTitle("Rick'in programı bitti")
                        .setContentText(text)
                        .setContentIntent(open)
                        .setAutoCancel(true)
                        .build(),
                )
            }.onFailure { Log.w(TAG, "done note: ${it.message}") }
        }

        private const val DONE_ID = 44

        /** Keeps Rick in the foreground while a download runs and/or the workshop has a job (D90). */
        fun keep(context: Context, downloading: Boolean, coding: Boolean = false) {
            val i = Intent(context, DownloadKeeper::class.java).putExtra(EXTRA_DOWNLOADING, downloading).putExtra(EXTRA_CODING, coding)
            runCatching { if (downloading || coding) ContextCompat.startForegroundService(context, i) else context.stopService(i) }
                .onFailure { Log.w(TAG, "keeper: ${it.message}") }
        }
    }
}
