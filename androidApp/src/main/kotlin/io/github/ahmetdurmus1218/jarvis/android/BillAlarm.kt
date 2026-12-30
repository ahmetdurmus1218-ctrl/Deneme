package io.github.ahmetdurmus1218.jarvis.android

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import io.github.ahmetdurmus1218.jarvis.core.bills.BillReminder
import io.github.ahmetdurmus1218.jarvis.core.bills.Days
import io.github.ahmetdurmus1218.jarvis.core.time.NowProvider

/**
 * The phone reminds of a bill with Rick closed (D165): three days before, the day before and on the last day, about ten in
 * the morning. The phone's own alarm list is used, nothing runs in between; the bills never leave the phone, and on the
 * lock screen only "Rick'ten bir hatırlatma" is seen.
 */
class BillAlarm : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? JarvisApplication ?: return
        val pending = goAsync()
        // The sealed list is read here, not on the main thread; the words are those of this moment, not of the day it was set.
        kotlin.concurrent.thread(name = "rick-bills") {
            runCatching {
                val open = app.graph.bills.open()
                val now = NowProvider.System.now()
                if (intent.action == ACTION) BillReminder.text(open, Days.of(now))?.let { show(app, it) }
                set(app, null, BillReminder.next(open, now))
            }.onFailure { Log.w(TAG, "bills: ${it.message}") }
            pending.finish()
        }
    }

    companion object {
        private const val TAG = "RickBills"
        private const val CHANNEL = "rick-bills"
        private const val ID = 48
        private const val ACTION = "io.github.ahmetdurmus1218.jarvis.BILL_DUE"

        /** Sets the next reminder, or takes it away ([atMs] null). About that time is enough: no exact-alarm permission. */
        fun set(c: Context, activity: MainActivity?, atMs: Long?) {
            val am = c.getSystemService(AlarmManager::class.java) ?: return
            val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            val what = PendingIntent.getBroadcast(c, 6, Intent(c, BillAlarm::class.java).setAction(ACTION), flags)
            if (atMs == null) { am.cancel(what); return }
            activity?.launchOnUi { activity.ensurePermission(android.Manifest.permission.POST_NOTIFICATIONS) }
            runCatching { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, what) }.onFailure { Log.w(TAG, "alarm: ${it.message}") }
        }

        private fun show(c: Context, text: String) {
            val nm = c.getSystemService(NotificationManager::class.java) ?: return
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Fatura hatırlatması", NotificationManager.IMPORTANCE_DEFAULT))
            val open = c.packageManager.getLaunchIntentForPackage(c.packageName)
                ?.let { PendingIntent.getActivity(c, 7, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT) }
            fun note() = NotificationCompat.Builder(c, CHANNEL).setSmallIcon(android.R.drawable.ic_menu_my_calendar).setContentIntent(open).setAutoCancel(true)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
            val hidden: Notification = note().setContentTitle("Rick").setContentText("Rick'ten bir hatırlatma").build()
            nm.notify(ID, note().setContentTitle("Yaklaşan fatura").setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(hidden).build())
        }
    }
}
