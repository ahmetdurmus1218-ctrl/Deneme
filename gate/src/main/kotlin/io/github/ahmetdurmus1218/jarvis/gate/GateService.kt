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
import io.github.ahmetdurmus1218.jarvis.core.models.FileBundle
import io.github.ahmetdurmus1218.jarvis.core.models.PieceSet
import io.github.ahmetdurmus1218.jarvis.core.models.listSha256
import io.github.ahmetdurmus1218.jarvis.core.net.ParallelRanges
import io.github.ahmetdurmus1218.jarvis.core.net.PieceProgress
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
    /** The phone ↔ PC link over the local network (D135): finding and opening, never behind a download. */
    private val lanExecutor = Executors.newSingleThreadExecutor()
    private val lan by lazy { GateLan(this) { GateLog(this).add(it) } }
    private val cancelFlags = ConcurrentHashMap<String, AtomicBoolean>()
    private val pieces by lazy { PrefsProgressStore(this) }
    private val downloader by lazy { GateDownloader(progressStore = pieces) }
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
        lanExecutor.shutdownNow()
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
                GateProtocol.MSG_PING -> reply(replyTo, GateProtocol.MSG_PONG) {
                    putString(GateProtocol.KEY_VERSION, BuildInfo.version(this@GateService))
                    putBoolean(GateProtocol.KEY_LAN, true)
                    putBoolean(GateProtocol.KEY_LAN_PERMITTED, lan.permitted())
                    putBoolean(GateProtocol.KEY_BUNDLES, true)
                }
                GateProtocol.MSG_BUNDLE -> startBundle(data, replyTo)
                GateProtocol.MSG_BUNDLE_FD -> {
                    val fd = BundleCompat.getParcelable(data, GateProtocol.KEY_FD, ParcelFileDescriptor::class.java)
                    val wanted = bundleFiles[data.getString(GateProtocol.KEY_ITEM_ID)]?.remove(data.getInt(GateProtocol.KEY_INDEX, -1))
                    // Nobody waits for it any more: closed at once.
                    if (wanted == null || !wanted.complete(fd)) runCatching { fd?.close() }
                }
                GateProtocol.MSG_LAN_FIND -> lanExecutor.execute { lanFind(replyTo) }
                GateProtocol.MSG_LAN_OPEN -> data.getString(GateProtocol.KEY_HOST).orEmpty().let { h -> lanExecutor.execute { lanOpen(h, replyTo) } }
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
        // The same file asked again (Rick was closed and reopened): the old transfer stops, so the new
        // one starts at once from what is already on disk instead of waiting behind it.
        cancelFlags.put(req.itemId, flag)?.set(true)
        // Rick's process died: nobody is waiting for this transfer any more, so it stops too (what is
        // done is kept and continues next time).
        val death = IBinder.DeathRecipient { flag.set(true) }
        val linked = replyTo?.binder?.let { b -> runCatching { b.linkToDeath(death, 0) }.isSuccess } ?: false
        enterForeground()
        executor.execute {
            val log = GateLog(this)
            try {
                if (flag.get()) throw GateException("İptal edildi")
                val item = downloader.validate(req)
                // Rick keeps a copy of the piece record next to its partial file, so nothing already
                // downloaded is lost if the gate's own record is gone (gate reinstalled, data cleared).
                val store = SharedProgressStore(pieces, PieceProgress.decode(data.getString(GateProtocol.KEY_PIECES)), item.size) { p ->
                    reply(replyTo, GateProtocol.MSG_PIECES) { p?.let { putString(GateProtocol.KEY_PIECES, it.encode()) } }
                }
                val result = pfd.use {
                    downloader.download(item, it.fileDescriptor, flag, store) { b, t -> reply(replyTo, GateProtocol.MSG_PROGRESS) { putLong(GateProtocol.KEY_BYTES, b); putLong(GateProtocol.KEY_TOTAL, t) } }
                }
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
                cancelFlags.remove(req.itemId, flag)
                if (linked) runCatching { replyTo?.binder?.unlinkToDeath(death, 0) }
                mainHandler.post { leaveForeground() }
            }
        }
    }

    /** The files the gate asked Rick for and waits to get, for each bundle that is being fetched. */
    private val bundleFiles = ConcurrentHashMap<String, ConcurrentHashMap<Int, java.util.concurrent.CompletableFuture<ParcelFileDescriptor?>>>()

    /** A model of many files (D169): the same rules as one file, with the list that both apps carry. */
    private fun startBundle(data: Bundle, replyTo: Messenger?) {
        val req = GateRequest(
            itemId = data.getString(GateProtocol.KEY_ITEM_ID).orEmpty(),
            url = data.getString(GateProtocol.KEY_URL).orEmpty(),
            sha256 = data.getString(GateProtocol.KEY_SHA256).orEmpty(),
            size = data.getLong(GateProtocol.KEY_SIZE),
            fileName = data.getString(GateProtocol.KEY_FILE_NAME).orEmpty(),
        )
        val flag = AtomicBoolean(false)
        cancelFlags.put(req.itemId, flag)?.set(true)
        val death = IBinder.DeathRecipient { flag.set(true) }
        val linked = replyTo?.binder?.let { b -> runCatching { b.linkToDeath(death, 0) }.isSuccess } ?: false
        enterForeground()
        executor.execute {
            val log = GateLog(this)
            val waiting = ConcurrentHashMap<Int, java.util.concurrent.CompletableFuture<ParcelFileDescriptor?>>()
            try {
                if (flag.get()) throw GateException("İptal edildi")
                val item = downloader.validate(req)
                val bundle = FileBundle.of(item) ?: throw GateException("Dosya listesi yok")
                if (bundle.listSha256() != item.sha256) throw GateException("Dosya listesi kilit dosyasıyla eşleşmiyor")
                val done = PieceSet.decode(data.getString(GateProtocol.KEY_PIECES), bundle.pieces.size) ?: PieceSet(bundle.pieces.size)
                bundleFiles[item.id] = waiting
                val host = GateBundle(downloader).download(
                    bundle, done, flag,
                    open = { file ->
                        val wanted = java.util.concurrent.CompletableFuture<ParcelFileDescriptor?>()
                        waiting[file.index] = wanted
                        reply(replyTo, GateProtocol.MSG_BUNDLE_FILE) { putInt(GateProtocol.KEY_INDEX, file.index) }
                        val fd = try {
                            wanted.get(20, java.util.concurrent.TimeUnit.SECONDS)
                        } catch (_: java.util.concurrent.TimeoutException) {
                            null
                        } finally {
                            waiting.remove(file.index)
                        } ?: throw GateException("Rick dosyayı açamadı")
                        ParcelFileDescriptor.AutoCloseOutputStream(fd)
                    },
                    onPiece = { i -> reply(replyTo, GateProtocol.MSG_BUNDLE_PIECE) { putInt(GateProtocol.KEY_INDEX, i) } },
                    progress = { b -> reply(replyTo, GateProtocol.MSG_PROGRESS) { putLong(GateProtocol.KEY_BYTES, b); putLong(GateProtocol.KEY_TOTAL, item.size) } },
                )
                log.add("${item.fileName} · ${bundle.files.size} dosya · $host · tamam")
                reply(replyTo, GateProtocol.MSG_DONE) {
                    putLong(GateProtocol.KEY_BYTES, item.size)
                    putString(GateProtocol.KEY_HOST, host)
                }
            } catch (e: Exception) {
                val bytes = (e as? GateException)?.bytes ?: 0
                log.add("${req.fileName} · hata: ${e.message}")
                reply(replyTo, GateProtocol.MSG_ERROR) {
                    putString(GateProtocol.KEY_MESSAGE, e.message ?: e.javaClass.simpleName)
                    putLong(GateProtocol.KEY_BYTES, bytes)
                }
            } finally {
                bundleFiles.remove(req.itemId, waiting)
                waiting.values.forEach { w -> w.complete(null) }
                cancelFlags.remove(req.itemId, flag)
                if (linked) runCatching { replyTo?.binder?.unlinkToDeath(death, 0) }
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

    private fun lanRefused(replyTo: Messenger?) = reply(replyTo, GateProtocol.MSG_ERROR) {
        putString(GateProtocol.KEY_CODE, GateProtocol.CODE_LAN_PERMISSION)
        putString(GateProtocol.KEY_MESSAGE, "Kapı'nın yerel ağ izni yok")
    }

    private fun lanFind(replyTo: Messenger?) {
        if (!lan.permitted()) return lanRefused(replyTo)
        val hosts = runCatching { lan.find() }.getOrDefault(emptyList())
        reply(replyTo, GateProtocol.MSG_LAN_FOUND) { putStringArrayList(GateProtocol.KEY_HOSTS, ArrayList(hosts)) }
    }

    private fun lanOpen(host: String, replyTo: Messenger?) {
        if (!lan.permitted()) return lanRefused(replyTo)
        try {
            val pfd = lan.open(host)
            reply(replyTo, GateProtocol.MSG_LAN_OPENED) {
                putString(GateProtocol.KEY_HOST, host)
                putParcelable(GateProtocol.KEY_FD, pfd)
            }
            // Rick has its own copy of the descriptor now (it went through the binder).
            runCatching { pfd.close() }
        } catch (e: Exception) {
            reply(replyTo, GateProtocol.MSG_ERROR) { putString(GateProtocol.KEY_MESSAGE, e.message ?: e.javaClass.simpleName) }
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

/** Which parts of split downloads are complete, kept across a killed gate or a reboot (see GateDownloader). */
class PrefsProgressStore(context: Context) : GateDownloader.ProgressStore {
    private val prefs = context.getSharedPreferences("gate-pieces", Context.MODE_PRIVATE)
    /** 1.6.1 kept only the gap-free length, as a number. */
    private val old = context.getSharedPreferences("gate-prefix", Context.MODE_PRIVATE)

    override fun get(sha256: String): PieceProgress? =
        PieceProgress.decode(prefs.getString(sha256, null))
            ?: old.getLong(sha256, -1L).takeIf { it >= 0 }?.let { PieceProgress(it, ParallelRanges.CHUNK_BYTES) }

    // commit(): on disk before the gate goes on, so a record never claims more than was written.
    override fun set(sha256: String, progress: PieceProgress) { prefs.edit().putString(sha256, progress.encode()).commit() }

    override fun clear(sha256: String) {
        prefs.edit().remove(sha256).apply()
        old.edit().remove(sha256).apply()
    }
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
