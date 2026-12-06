package io.github.ahmetdurmus1218.jarvis.gate

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.pm.ServiceInfo
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.ParcelFileDescriptor
import android.os.RemoteException
import androidx.core.os.BundleCompat
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Bound service, protected by the signature permission GATE. Every message is additionally checked
 * to come from the Rick package signed with the same key. The service only acts on requests; it
 * never initiates network traffic by itself.
 */
class GateService : Service() {
    private val executor = Executors.newSingleThreadExecutor()
    /** Web searches are short and must not wait behind a multi-gigabyte download. */
    private val queryExecutor = Executors.newSingleThreadExecutor()
    private val cancelFlags = ConcurrentHashMap<String, AtomicBoolean>()
    private val downloader by lazy { GateDownloader(prefixes = PrefsPrefixStore(this)) }
    private lateinit var messenger: Messenger
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    private companion object {
        const val CHANNEL = "downloads"
        const val NOTIFICATION_ID = 1
    }

    override fun onCreate() {
        super.onCreate()
        messenger = Messenger(IncomingHandler(Looper.getMainLooper()))
    }

    override fun onBind(intent: Intent): IBinder = messenger.binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_NOT_STICKY

    private val running = AtomicInteger(0)

    /**
     * Long downloads must survive the screen turning off or Rick going to the background, so while
     * a transfer runs the gate is a foreground service with a visible notification. Allowed because
     * the (visible) Rick app is bound to it; if Android refuses, the download still runs.
     */
    private var wake: android.os.PowerManager.WakeLock? = null
    private var wifi: android.net.wifi.WifiManager.WifiLock? = null

    private fun enterForeground() {
        if (running.getAndIncrement() > 0) return
        // A multi-gigabyte file takes a long time: without these the CPU and Wi-Fi sleep when the
        // screen goes off and the connection times out. Held only while a transfer runs.
        runCatching {
            wake = getSystemService(android.os.PowerManager::class.java)
                .newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "RickKapi:download").apply { setReferenceCounted(false); acquire(6 * 60 * 60_000L) }
            @Suppress("DEPRECATION")
            wifi = applicationContext.getSystemService(android.net.wifi.WifiManager::class.java)
                ?.createWifiLock(android.net.wifi.WifiManager.WIFI_MODE_FULL_HIGH_PERF, "RickKapi:download")?.apply { setReferenceCounted(false); acquire() }
        }
        try {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "İndirmeler", NotificationManager.IMPORTANCE_LOW))
            val n = Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle("Rick Kapı")
                .setContentText("Onayladığınız dosya indiriliyor…")
                .setOngoing(true)
                .build()
            startForegroundService(Intent(this, GateService::class.java))
            startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } catch (e: Exception) {
            GateLog(this).add("ön plan servisi açılamadı: ${e.javaClass.simpleName}")
        }
    }

    private fun leaveForeground() {
        if (running.decrementAndGet() > 0) return
        runCatching { wake?.takeIf { it.isHeld }?.release() }
        runCatching { wifi?.takeIf { it.isHeld }?.release() }
        wake = null
        wifi = null
        runCatching {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    override fun onDestroy() {
        cancelFlags.values.forEach { it.set(true) }
        executor.shutdownNow()
        queryExecutor.shutdownNow()
        super.onDestroy()
    }

    private fun callerAllowed(uid: Int): Boolean {
        val pm = packageManager
        val pkgs = pm.getPackagesForUid(uid) ?: return false
        return GateProtocol.KALE_PACKAGE in pkgs &&
            pm.checkSignatures(packageName, GateProtocol.KALE_PACKAGE) == PackageManager.SIGNATURE_MATCH
    }

    private inner class IncomingHandler(looper: Looper) : Handler(looper) {
        override fun handleMessage(msg: Message) {
            val replyTo = msg.replyTo
            if (!callerAllowed(msg.sendingUid)) {
                reply(replyTo, GateProtocol.MSG_ERROR) { putString(GateProtocol.KEY_MESSAGE, "Yetkisiz istek") }
                return
            }
            val data = Bundle(msg.data).apply { classLoader = ParcelFileDescriptor::class.java.classLoader }
            when (msg.what) {
                GateProtocol.MSG_PING -> reply(replyTo, GateProtocol.MSG_PONG) { putString(GateProtocol.KEY_VERSION, BuildInfo.version(this@GateService)) }
                GateProtocol.MSG_CANCEL -> data.getString(GateProtocol.KEY_ITEM_ID)?.let { cancelFlags[it]?.set(true) }
                GateProtocol.MSG_DOWNLOAD -> startDownload(data, replyTo)
                GateProtocol.MSG_QUERY -> startQuery(data.getString(GateProtocol.KEY_URL).orEmpty(), replyTo)
            }
        }
    }

    private fun startDownload(data: Bundle, replyTo: Messenger?) {
        val pfd = BundleCompat.getParcelable(data, GateProtocol.KEY_FD, ParcelFileDescriptor::class.java)
        val req = GateRequest(
            itemId = data.getString(GateProtocol.KEY_ITEM_ID).orEmpty(),
            url = data.getString(GateProtocol.KEY_URL).orEmpty(),
            sha256 = data.getString(GateProtocol.KEY_SHA256).orEmpty(),
            size = data.getLong(GateProtocol.KEY_SIZE),
            fileName = data.getString(GateProtocol.KEY_FILE_NAME).orEmpty(),
        )
        if (pfd == null) {
            reply(replyTo, GateProtocol.MSG_ERROR) { putString(GateProtocol.KEY_MESSAGE, "Hedef dosya verilmedi") }
            return
        }
        val flag = AtomicBoolean(false)
        cancelFlags[req.itemId] = flag
        enterForeground()
        executor.execute {
            val log = GateLog(this)
            try {
                val item = downloader.validate(req)
                val result = pfd.use { downloader.download(item, it.fileDescriptor, flag) { b, t -> reply(replyTo, GateProtocol.MSG_PROGRESS) { putLong(GateProtocol.KEY_BYTES, b); putLong(GateProtocol.KEY_TOTAL, t) } } }
                log.add("${item.fileName} · ${result.host} · tamam")
                reply(replyTo, GateProtocol.MSG_DONE) {
                    putLong(GateProtocol.KEY_BYTES, result.bytes)
                    putString(GateProtocol.KEY_HOST, result.host)
                    putString(GateProtocol.KEY_SHA256, result.sha256)
                }
            } catch (e: Exception) {
                runCatching { pfd.close() }
                val bytes = (e as? GateException)?.bytes ?: 0
                log.add("${req.fileName} · hata: ${e.message}")
                reply(replyTo, GateProtocol.MSG_ERROR) {
                    putString(GateProtocol.KEY_MESSAGE, e.message ?: e.javaClass.simpleName)
                    putLong(GateProtocol.KEY_BYTES, bytes)
                }
            } finally {
                cancelFlags.remove(req.itemId)
                mainHandler.post { leaveForeground() }
            }
        }
    }

    private val query by lazy { GateQuery() }

    /** One approved web search (Rick asked the user first); short, so no foreground notification. */
    private fun startQuery(url: String, replyTo: Messenger?) {
        queryExecutor.execute {
            val log = GateLog(this)
            try {
                val r = query.fetch(url)
                log.add("web araması · ${r.host} · ${r.bytes} bayt · tamam")
                reply(replyTo, GateProtocol.MSG_QUERY_DONE) {
                    putString(GateProtocol.KEY_TEXT, r.body)
                    putString(GateProtocol.KEY_HOST, r.host)
                    putLong(GateProtocol.KEY_BYTES, r.bytes)
                }
            } catch (e: Exception) {
                log.add("web araması · hata: ${e.message}")
                reply(replyTo, GateProtocol.MSG_ERROR) { putString(GateProtocol.KEY_MESSAGE, e.message ?: e.javaClass.simpleName) }
            }
        }
    }

    private fun reply(to: Messenger?, what: Int, fill: Bundle.() -> Unit) {
        to ?: return
        try {
            to.send(Message.obtain(null, what).apply { data = Bundle().apply(fill) })
        } catch (_: RemoteException) {
        }
    }
}

object BuildInfo {
    fun version(context: Context): String =
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"
}

/** Gap-free length of split downloads, kept across a killed gate or a reboot (see GateDownloader). */
class PrefsPrefixStore(context: Context) : GateDownloader.PrefixStore {
    private val prefs = context.getSharedPreferences("gate-prefix", Context.MODE_PRIVATE)
    override fun get(sha256: String): Long? = prefs.getLong(sha256, -1L).takeIf { it >= 0 }
    override fun set(sha256: String, prefix: Long) { prefs.edit().putLong(sha256, prefix).commit() } // on disk before pieces past it are written
    override fun clear(sha256: String) { prefs.edit().remove(sha256).apply() }
}

/** Last 50 gate events, shown on the status screen. Kale keeps the authoritative network log. */
class GateLog(context: Context) {
    private val prefs = context.getSharedPreferences("gate-log", Context.MODE_PRIVATE)
    fun entries(): List<String> = prefs.getString("log", "").orEmpty().lines().filter { it.isNotBlank() }
    fun add(line: String) {
        val stamp = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.ROOT).format(java.util.Date())
        val next = (entries() + "$stamp · $line").takeLast(50)
        prefs.edit().putString("log", next.joinToString("\n")).apply()
    }
}
