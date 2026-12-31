package io.github.ahmetdurmus1218.jarvis.android

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.ParcelFileDescriptor
import io.github.ahmetdurmus1218.jarvis.core.models.FileBundle
import io.github.ahmetdurmus1218.jarvis.core.models.LockedItem
import io.github.ahmetdurmus1218.jarvis.core.models.listSha256
import io.github.ahmetdurmus1218.jarvis.ui.DownloadOutcome
import io.github.ahmetdurmus1218.jarvis.ui.DownloadProgress
import io.github.ahmetdurmus1218.jarvis.ui.DownloadState
import io.github.ahmetdurmus1218.jarvis.ui.Downloader
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import kotlin.coroutines.resume

/**
 * Kale's side of the gate: binds Kapı's signature-protected service, hands it a writable file
 * descriptor of the destination file and receives progress. Kale itself has no network access.
 * After the gate reports success, Kale recomputes the SHA-256 on its own copy.
 */
class GateClient(private val context: Context, private val storage: AndroidModelStorage, private val freeBytes: () -> Long = { storage.freeBytes() }) : Downloader, io.github.ahmetdurmus1218.jarvis.ui.WebGate {
    private companion object {
        const val BIND_TIMEOUT_MS = 15_000L
        const val QUERY_TIMEOUT_MS = 30_000L
        /** Left free on the phone beside a model of many files. */
        const val SPARE_BYTES = 2_000_000_000L
        const val OLD_GATE = "Rick Kapı'nın bu sürümü çok dosyalı modelleri indiremiyor. Rick Kapı'yı da (rick-kapi.apk) Rick'le aynı sürüme güncelleyin, sonra İndir'e yeniden basın."
    }

    private val _state = MutableStateFlow<DownloadState>(DownloadState.Unavailable)
    override val state: StateFlow<DownloadState> = _state
    @Volatile private var activeService: Messenger? = null
    @Volatile private var activeItem: String? = null
    @Volatile private var currentResult: CompletableDeferred<DownloadOutcome>? = null

    override fun refresh() {
        val pm = context.packageManager
        _state.value = try {
            val info = pm.getPackageInfo(GateProtocol.GATE_PACKAGE, 0)
            if (pm.checkSignatures(context.packageName, GateProtocol.GATE_PACKAGE) != PackageManager.SIGNATURE_MATCH) {
                DownloadState.Unavailable
            } else {
                DownloadState.Ready("Rick Kapı ${info.versionName}")
            }
        } catch (_: PackageManager.NameNotFoundException) {
            DownloadState.Unavailable
        }
    }

    /** An older Kapı refusing an item it does not know yet: says to update Kapı instead of a bare refusal. */
    private fun gateMessage(message: String): String = runCatching {
        val pm = context.packageManager
        val gate = pm.getPackageInfo(GateProtocol.GATE_PACKAGE, 0)
        val app = pm.getPackageInfo(context.packageName, 0)
        io.github.ahmetdurmus1218.jarvis.core.models.GateAdvice.explain(
            message, gate.versionName, androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(gate),
            app.versionName ?: "?", androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(app),
        )
    }.getOrDefault(message)

    private suspend fun bind(): Pair<Messenger, ServiceConnection>? = suspendCancellableCoroutine { cont ->
        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                if (cont.isActive) cont.resume(service?.let { Messenger(it) to this })
            }
            override fun onServiceDisconnected(name: ComponentName?) {
                activeService = null
                currentResult?.complete(DownloadOutcome.Failed("Kapı bağlantısı koptu"))
            }
            override fun onNullBinding(name: ComponentName?) { if (cont.isActive) cont.resume(null) }
        }
        val intent = Intent().setComponent(ComponentName(GateProtocol.GATE_PACKAGE, GateProtocol.GATE_SERVICE))
        val ok = try {
            context.bindService(intent, conn, Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT)
        } catch (_: SecurityException) {
            false
        }
        if (!ok) {
            runCatching { context.unbindService(conn) }
            if (cont.isActive) cont.resume(null)
        }
        cont.invokeOnCancellation { runCatching { context.unbindService(conn) } }
    }

    /** One transfer at a time: the shared fields below belong to the running transfer. */
    private val transferLock = Mutex()

    override suspend fun download(item: LockedItem, onProgress: (DownloadProgress) -> Unit): DownloadOutcome =
        transferLock.withLock { downloadLocked(item, onProgress) }

    private suspend fun downloadLocked(item: LockedItem, onProgress: (DownloadProgress) -> Unit): DownloadOutcome {
        refresh()
        if (_state.value !is DownloadState.Ready) return DownloadOutcome.Failed("Kapı yüklü değil")
        FileBundle.of(item)?.let { return downloadBundle(item, it, onProgress) }
        val dest: File = storage.partialFile(item)
        dest.parentFile?.mkdirs()
        // A gate that is installed but never answers (crashed, disabled) must not hang the wizard.
        val (service, conn) = withTimeoutOrNull(BIND_TIMEOUT_MS) { bind() }
            ?: return DownloadOutcome.Failed("Kapı servisine bağlanılamadı")
        activeService = service
        activeItem = item.id
        val result = CompletableDeferred<DownloadOutcome>()
        currentResult = result
        val main = Handler(Looper.getMainLooper())
        val replies = Messenger(object : Handler(Looper.getMainLooper()) {
            override fun handleMessage(msg: Message) {
                val data = msg.data
                when (msg.what) {
                    GateProtocol.MSG_PROGRESS -> onProgress(DownloadProgress(data.getLong(GateProtocol.KEY_BYTES), data.getLong(GateProtocol.KEY_TOTAL)))
                    GateProtocol.MSG_PIECES -> storage.writePieces(item, data.getString(GateProtocol.KEY_PIECES))
                    GateProtocol.MSG_DONE -> result.complete(
                        DownloadOutcome.Done(dest.absolutePath, data.getLong(GateProtocol.KEY_BYTES), "", data.getString(GateProtocol.KEY_HOST) ?: item.host),
                    )
                    GateProtocol.MSG_ERROR -> result.complete(
                        DownloadOutcome.Failed(gateMessage(data.getString(GateProtocol.KEY_MESSAGE) ?: "Bilinmeyen hata"), data.getLong(GateProtocol.KEY_BYTES)),
                    )
                }
            }
        })
        val pfd = ParcelFileDescriptor.open(
            dest,
            ParcelFileDescriptor.MODE_READ_WRITE or ParcelFileDescriptor.MODE_CREATE,
        )
        try {
            val msg = Message.obtain(null, GateProtocol.MSG_DOWNLOAD).apply {
                replyTo = replies
                data = Bundle().apply {
                    putString(GateProtocol.KEY_ITEM_ID, item.id)
                    putString(GateProtocol.KEY_URL, item.url)
                    putString(GateProtocol.KEY_SHA256, item.sha256)
                    putLong(GateProtocol.KEY_SIZE, item.size)
                    putString(GateProtocol.KEY_FILE_NAME, item.fileName)
                    putLong(GateProtocol.KEY_OFFSET, dest.length())
                    // No partial file: an old record means nothing, so it is not sent.
                    if (dest.length() > 0) storage.readPieces(item)?.let { putString(GateProtocol.KEY_PIECES, it) }
                    putParcelable(GateProtocol.KEY_FD, pfd)
                }
            }
            service.send(msg)
            val outcome = result.await()
            if (outcome !is DownloadOutcome.Done) return outcome
            // Kale recomputes the hash itself; it never trusts the gate's value.
            if (!dest.isFile) return DownloadOutcome.Failed("İndirilen dosya bulunamadı; tekrar deneyin")
            val (sha, size) = withContext(Dispatchers.IO) { Hashing.sha256(dest) }
            return outcome.copy(sha256 = sha, bytes = size)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) {
                cancel()
                throw e
            }
            return DownloadOutcome.Failed(e.message ?: "Kapı hatası")
        } finally {
            runCatching { pfd.close() }
            activeService = null
            activeItem = null
            currentResult = null
            main.post { runCatching { context.unbindService(conn) } }
        }
    }

    /**
     * A model that is a folder of many files (D169). Kapı fetches the pieces and asks for each file when it needs it; the files
     * and the record of finished pieces are Rick's, so whatever ends the download early, the next one goes on from there.
     * At the end Rick reads every piece again itself.
     */
    private suspend fun downloadBundle(item: LockedItem, bundle: FileBundle, onProgress: (DownloadProgress) -> Unit): DownloadOutcome {
        val (service, conn) = withTimeoutOrNull(BIND_TIMEOUT_MS) { bind() }
            ?: return DownloadOutcome.Failed("Kapı servisine bağlanılamadı")
        // The files are opened and the record is written away from the screen's thread.
        val worker = android.os.HandlerThread("rick-bundle").apply { start() }
        val result = CompletableDeferred<DownloadOutcome>()
        val hello = CompletableDeferred<Boolean>()
        val disk = storage.partialBundle(item, bundle)
        val done = storage.finishedPieces(item, bundle)
        val replies = Messenger(object : Handler(worker.looper) {
            override fun handleMessage(msg: Message) {
                val data = msg.data
                when (msg.what) {
                    GateProtocol.MSG_PONG -> hello.complete(data.getBoolean(GateProtocol.KEY_BUNDLES))
                    GateProtocol.MSG_PROGRESS -> onProgress(DownloadProgress(data.getLong(GateProtocol.KEY_BYTES), item.size))
                    GateProtocol.MSG_BUNDLE_PIECE -> data.getInt(GateProtocol.KEY_INDEX, -1).takeIf { it in bundle.pieces.indices }?.let {
                        done[it] = true
                        storage.writePieces(item, done.encode())
                    }
                    GateProtocol.MSG_BUNDLE_FILE -> {
                        val index = data.getInt(GateProtocol.KEY_INDEX, -1)
                        val fd = runCatching { ParcelFileDescriptor.open(disk.prepare(index), ParcelFileDescriptor.MODE_READ_WRITE) }.getOrNull()
                        runCatching {
                            service.send(Message.obtain(null, GateProtocol.MSG_BUNDLE_FD).apply {
                                this.data = Bundle().apply {
                                    putString(GateProtocol.KEY_ITEM_ID, item.id)
                                    putInt(GateProtocol.KEY_INDEX, index)
                                    fd?.let { putParcelable(GateProtocol.KEY_FD, it) }
                                }
                            })
                        }
                        runCatching { fd?.close() } // Kapı has its own copy
                    }
                    GateProtocol.MSG_DONE -> result.complete(
                        DownloadOutcome.Done(disk.folder.absolutePath, item.size, "", data.getString(GateProtocol.KEY_HOST) ?: item.host),
                    )
                    GateProtocol.MSG_ERROR -> result.complete(
                        DownloadOutcome.Failed(gateMessage(data.getString(GateProtocol.KEY_MESSAGE) ?: "Bilinmeyen hata"), data.getLong(GateProtocol.KEY_BYTES)),
                    )
                }
            }
        })
        activeService = service
        activeItem = item.id
        currentResult = result
        try {
            // An older Kapı would stay silent for ever: it is asked first.
            service.send(Message.obtain(null, GateProtocol.MSG_PING).apply { replyTo = replies })
            if (withTimeoutOrNull(BIND_TIMEOUT_MS) { hello.await() } != true) return DownloadOutcome.Failed(OLD_GATE)
            // The files get their full size at once without taking the room, so a full phone would show only hours later.
            val short = withContext(Dispatchers.IO) { item.size - bundle.bytesOf(done) + SPARE_BYTES - freeBytes() }
            if (short > 0) return DownloadOutcome.Failed("Telefonda yer yetmiyor: ${io.github.ahmetdurmus1218.jarvis.core.models.formatBytes(short)} daha boşaltın, sonra İndir'e yeniden basın.", bundle.bytesOf(done))
            withContext(Dispatchers.IO) { bundle.files.forEach { disk.prepare(it.index) } }
            service.send(Message.obtain(null, GateProtocol.MSG_BUNDLE).apply {
                replyTo = replies
                data = Bundle().apply {
                    putString(GateProtocol.KEY_ITEM_ID, item.id)
                    putString(GateProtocol.KEY_URL, item.url)
                    putString(GateProtocol.KEY_SHA256, item.sha256)
                    putLong(GateProtocol.KEY_SIZE, item.size)
                    putString(GateProtocol.KEY_FILE_NAME, item.fileName)
                    putString(GateProtocol.KEY_PIECES, done.encode())
                }
            })
            val outcome = result.await()
            if (outcome !is DownloadOutcome.Done) return outcome
            val job = currentCoroutineContext()
            val damaged = withContext(Dispatchers.IO) { disk.damaged(keepGoing = { job.isActive }) } ?: throw kotlinx.coroutines.CancellationException("stopped")
            if (damaged.isEmpty()) return outcome.copy(sha256 = bundle.listSha256())
            // Only what is wrong is fetched again.
            withContext(worker) { damaged.forEach { done[it] = false }; storage.writePieces(item, done.encode()) }
            return DownloadOutcome.Failed("${damaged.size} parça bozuk indi; yalnız onlar yeniden iniyor", bundle.bytesOf(done))
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) {
                cancel()
                throw e
            }
            return DownloadOutcome.Failed(e.message ?: "Kapı hatası", bundle.bytesOf(done))
        } finally {
            activeService = null
            activeItem = null
            currentResult = null
            worker.quitSafely()
            Handler(Looper.getMainLooper()).post { runCatching { context.unbindService(conn) } }
        }
    }

    private suspend fun <T> withContext(on: android.os.HandlerThread, block: () -> T): T {
        val out = CompletableDeferred<Result<T>>()
        Handler(on.looper).post { out.complete(runCatching(block)) }
        return out.await().getOrThrow()
    }

    /**
     * One approved Wikipedia search through Kapı (Kale has no network permission). A gate older than
     * 1.1 does not know the request and stays silent: that ends in a timeout with an update hint.
     */
    override suspend fun fetch(url: String): io.github.ahmetdurmus1218.jarvis.ui.WebFetch = run {
        val failed = io.github.ahmetdurmus1218.jarvis.ui.WebFetch::Failed
        if (!io.github.ahmetdurmus1218.jarvis.core.assistant.WebSources.allowed(url)) return@run failed("İzin verilmeyen web isteği")
        refresh()
        if (_state.value !is DownloadState.Ready) return@run failed("Rick Kapı yüklü değil (rick-kapi.apk)")
        val (service, conn) = withTimeoutOrNull(BIND_TIMEOUT_MS) { bind() } ?: return@run failed("Kapı servisine bağlanılamadı")
        val result = CompletableDeferred<io.github.ahmetdurmus1218.jarvis.ui.WebFetch>()
        val replies = Messenger(object : Handler(Looper.getMainLooper()) {
            override fun handleMessage(msg: Message) {
                val data = msg.data
                when (msg.what) {
                    GateProtocol.MSG_QUERY_DONE -> result.complete(
                        io.github.ahmetdurmus1218.jarvis.ui.WebFetch.Ok(
                            data.getString(GateProtocol.KEY_TEXT).orEmpty(),
                            data.getString(GateProtocol.KEY_HOST) ?: io.github.ahmetdurmus1218.jarvis.core.assistant.WebSources.hostOf(url).orEmpty(),
                            data.getLong(GateProtocol.KEY_BYTES),
                        ),
                    )
                    GateProtocol.MSG_ERROR -> result.complete(failed(data.getString(GateProtocol.KEY_MESSAGE) ?: "Bilinmeyen hata"))
                }
            }
        })
        try {
            service.send(Message.obtain(null, GateProtocol.MSG_QUERY).apply {
                replyTo = replies
                data = Bundle().apply { putString(GateProtocol.KEY_URL, url) }
            })
            (withTimeoutOrNull(QUERY_TIMEOUT_MS) { result.await() }
                ?: failed("Kapı cevap vermedi. Rick Kapı'nın son sürümünü (rick-kapi.apk) kurun."))
                .also { r ->
                    // Only sizes and the start of a public page, never anything of the user's.
                    when (r) {
                        is io.github.ahmetdurmus1218.jarvis.ui.WebFetch.Ok -> android.util.Log.i("RickGate", "web ok ${r.host} ${r.bytes} B: ${r.body.take(160).replace('\n', ' ')}")
                        is io.github.ahmetdurmus1218.jarvis.ui.WebFetch.Failed -> android.util.Log.i("RickGate", "web failed: ${r.message}")
                    }
                }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            failed(e.message ?: "Kapı hatası")
        } finally {
            Handler(Looper.getMainLooper()).post { runCatching { context.unbindService(conn) } }
        }
    }

    override fun cancel() {
        val s = activeService ?: return
        runCatching {
            s.send(Message.obtain(null, GateProtocol.MSG_CANCEL).apply { data = Bundle().apply { putString(GateProtocol.KEY_ITEM_ID, activeItem) } })
        }
    }
}
