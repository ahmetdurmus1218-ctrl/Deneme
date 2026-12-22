package io.github.ahmetdurmus1218.jarvis.android

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat

/** Keeps the guidance of the offline map going with the screen off or another app in front (D146). */
class NavigationService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_END) { end(); return START_NOT_STICKY }
        // Started with startService while Rick is in front, so a refusal here only means no notification.
        runCatching { ServiceCompat.startForeground(this, ID, note(this, text ?: "Yol tarifi sürüyor"), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION); running = true }
            .onFailure { Log.w(TAG, "foreground refused: ${it.message}"); stopSelf() }
        if (text == null) stopSelf() // it ended while the service was starting
        return START_NOT_STICKY
    }

    private fun end() = runCatching { (application as JarvisApplication).graph.mapHub?.let { it.endDrive(); it.desk.closeWay() } }.onFailure { Log.w(TAG, "end: ${it.message}") }

    /** Swiped away from recent apps: the user closed Rick, so the guidance ends too. */
    override fun onTaskRemoved(rootIntent: Intent?) { end(); super.onTaskRemoved(rootIntent) }

    override fun onDestroy() { running = false; super.onDestroy() }

    companion object {
        private const val TAG = "RickMap"
        private const val CHANNEL = "rick-map"
        private const val ID = 47
        private const val ACTION_END = "io.github.ahmetdurmus1218.jarvis.END_DRIVE"
        @Volatile private var running = false
        @Volatile private var text: String? = null

        private fun note(c: Context, text: String): Notification {
            val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            val open = c.packageManager.getLaunchIntentForPackage(c.packageName)?.let { PendingIntent.getActivity(c, 4, it, flags) }
            val end = PendingIntent.getService(c, 5, Intent(c, NavigationService::class.java).setAction(ACTION_END), flags)
            return NotificationCompat.Builder(c, CHANNEL).setSmallIcon(android.R.drawable.ic_menu_directions).setContentTitle("Rick yol tarifi").setContentText(text)
                .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true).setCategory(NotificationCompat.CATEGORY_NAVIGATION).addAction(0, "Bitir", end).build()
        }

        fun keep(c: Context, activity: MainActivity?, now: String?) {
            val before = text
            text = now
            if (now == null) { c.stopService(Intent(c, NavigationService::class.java)); return }
            val nm = c.getSystemService(NotificationManager::class.java)
            if (before == null) {
                nm.createNotificationChannel(NotificationChannel(CHANNEL, "Yol tarifi", NotificationManager.IMPORTANCE_LOW))
                activity?.launchOnUi { activity.ensurePermission(android.Manifest.permission.POST_NOTIFICATIONS) }
                runCatching { c.startService(Intent(c, NavigationService::class.java)) }.onFailure { Log.w(TAG, "service: ${it.message}") }
            } else if (running && before != now) runCatching { nm.notify(ID, note(c, now)) }
        }
    }
}
