package io.github.ahmetdurmus1218.jarvis.ui

import io.github.ahmetdurmus1218.jarvis.core.models.LockedItem
import io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry
import io.github.ahmetdurmus1218.jarvis.core.models.StorageCheck
import io.github.ahmetdurmus1218.jarvis.core.models.formatBytes
import io.github.ahmetdurmus1218.jarvis.core.net.DownloadPolicy
import io.github.ahmetdurmus1218.jarvis.core.netlog.NetworkEvent
import io.github.ahmetdurmus1218.jarvis.core.time.NowProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet

/** What the approval screen shows (section 3.3.1). */
data class ApprovalRequest(
    val title: String,
    val action: String,
    val hosts: List<String>,
    val totalBytes: Long?,
    val reason: String,
    val lines: List<ApprovalLine>,
    /** For web search: the full text that would leave the device. */
    val outgoingText: String? = null,
    /** File not in models.lock.json: red "Doğrulanamadı" warning; needs two approvals. */
    val unverified: Boolean = false,
    /** 1 or 2 when [unverified]. */
    val step: Int = 1,
)

data class ApprovalLine(val name: String, val size: Long?, val sha256: String?)

/** Download speed over the last few seconds (bytes per second; 0 until there is enough to tell). */
class SpeedMeter(private val now: NowProvider = NowProvider.System, private val windowMs: Long = 4_000) {
    private val samples = ArrayDeque<Pair<Long, Long>>()
    fun update(bytes: Long): Long {
        val t = now.now().epochMillis
        if (samples.isNotEmpty() && bytes < samples.last().second) samples.clear() // restarted from an earlier point
        samples.addLast(t to bytes)
        while (samples.size > 2 && t - samples.first().first > windowMs) samples.removeFirst()
        val (t0, b0) = samples.first()
        return if (t - t0 >= 1_000) (bytes - b0) * 1_000 / (t - t0) else 0
    }
}

sealed interface ItemStatus {
    data object Waiting : ItemStatus
    /** [resuming]: part of the file is already on disk and the transfer continues from there. */
    data class Downloading(val bytes: Long, val total: Long, val bytesPerSecond: Long = 0, val resuming: Boolean = false) : ItemStatus
    data object Verifying : ItemStatus
    data object Done : ItemStatus
    data class Failed(val message: String, val hashMismatch: Boolean = false) : ItemStatus
}

/**
 * Downloads and verifies locked items: policy check → user approval (one approval per request) →
 * download through the gate → SHA-256 recomputed by the app → commit or delete. Every network
 * request is written to the network log.
 */
class ModelInstaller(
    private val bridge: PlatformBridge,
    private val registry: ModelRegistry,
    private val settings: SettingsStore,
    private val netLog: NetworkLogStore,
    private val now: NowProvider = NowProvider.System,
    /** Downloads live here, not in a screen's scope: leaving the screen must not cancel them. */
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {
    /** Told before a file is deleted, so that whoever has it open lets it go. */
    var beforeDelete: (LockedItem) -> Unit = {}

    private val _approval = MutableStateFlow<ApprovalRequest?>(null)
    val approval: StateFlow<ApprovalRequest?> = _approval.asStateFlow()
    private var approvalAnswer: CompletableDeferred<Boolean>? = null

    private val _status = MutableStateFlow<Map<String, ItemStatus>>(emptyMap())
    val status: StateFlow<Map<String, ItemStatus>> = _status.asStateFlow()

    private val _installedVersion = MutableStateFlow(0)
    /** Bumps whenever installed files change, so screens can refresh. */
    val installedVersion: StateFlow<Int> = _installedVersion.asStateFlow()

    /** Called by the approval screen. */
    fun answerApproval(approved: Boolean) {
        approvalAnswer?.complete(approved)
    }

    private suspend fun askOnScreen(req: ApprovalRequest): Boolean {
        val answer = CompletableDeferred<Boolean>()
        approvalAnswer = answer
        _approval.value = req
        return try {
            answer.await()
        } finally {
            _approval.value = null
            approvalAnswer = null
        }
    }

    /** Why the last approval was not given (shown to the user). */
    var lastRejection: String? = null
        private set

    /** Shows the approval screen, then asks for strong authentication. Returns the method or null. */
    suspend fun requestApproval(req: ApprovalRequest): ApprovalMethod? {
        if (!askOnScreen(req)) {
            lastRejection = "Onay ekranında reddedildi"
            return null
        }
        return when (val r = bridge.approver.confirm(req.title, req.action)) {
            is ApprovalResult.Approved -> {
                lastRejection = null
                r.method
            }
            is ApprovalResult.Rejected -> {
                lastRejection = r.reason
                null
            }
        }
    }

    private fun rejectionText() = "Onay verilmedi" + (lastRejection?.let { ": $it" } ?: "")

    fun setStatus(id: String, s: ItemStatus) {
        _status.value = _status.value + (id to s)
    }

    /** One approval screen at a time (and "Bul" never runs beside it). */
    private val approvalLock = Mutex()
    /** One transfer at a time: approved requests wait here in order (the download queue). */
    private val downloadLock = Mutex()
    /** Items approved and waiting or downloading, with their result: a second request never fetches them twice. */
    private val inFlight = MutableStateFlow<Map<String, CompletableDeferred<Boolean>>>(emptyMap())
    private val _active = MutableStateFlow(0)
    private val _busy = MutableStateFlow(false)
    /**
     * True while an approval or download is running (keeps the app alive, shows "hazırlanıyor"). Download
     * buttons stay usable: a new request is approved right away and joins the queue.
     */
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    /** Ids approved and not finished yet (waiting in the queue or downloading). */
    val queued: StateFlow<Map<String, CompletableDeferred<Boolean>>> = inFlight.asStateFlow()

    private fun activity(delta: Int) {
        val n = _active.updateAndGet { it + delta }
        _busy.value = n > 0
    }

    // The PC opens its firewall gate with an approval and closes it when the session ends: with a
    // queue, the session ends only when no approved request is left (approving or downloading).
    private val sessionLock = Mutex()
    private var openRequests = 0
    private val sessionInstalled = mutableListOf<String>()

    private suspend fun requestOpened() = sessionLock.withLock { openRequests++ }

    // Runs to the end even when cancelled: a request that is never counted out would keep the PC's gate open.
    private suspend fun requestClosed(installedPaths: List<String>) = kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
        sessionLock.withLock {
            sessionInstalled += installedPaths
            openRequests--
            if (openRequests == 0) {
                val paths = sessionInstalled.toList()
                sessionInstalled.clear()
                // Close the session (the PC's firewall gate) whatever happened.
                runCatching { bridge.downloader.endSession(paths) }
            }
        }
    }

    /**
     * Installs [items] after ONE approval covering exactly these files. Returns true if all succeeded.
     * While another download runs, the approval is asked right away and the files wait in the queue;
     * files that another request already queued are not downloaded twice (this one waits for them).
     */
    suspend fun install(items: List<LockedItem>, reason: String): Boolean {
        activity(+1)
        try {
            val wanted = items.distinctBy { it.id }
            val prepared = approvalLock.withLock { prepare(wanted, reason) }
            var allOk = prepared.ok
            if (prepared.claimed.isNotEmpty()) {
                val installed = mutableListOf<String>()
                try {
                    downloadLock.withLock {
                        for (item in prepared.claimed) {
                            val ok = try {
                                downloadOne(item, prepared.method!!)
                            } finally {
                                inFlight.value[item.id]?.let { d -> if (!d.isCompleted) d.complete(bridge.models.isInstalled(item)) }
                                inFlight.update { it - item.id }
                            }
                            if (ok) installed += bridge.models.pathOf(item) else allOk = false
                        }
                    }
                } finally {
                    // Cancelled while waiting in the queue: release what this request claimed.
                    for (item in prepared.claimed) {
                        inFlight.value[item.id]?.let { d -> if (!d.isCompleted) d.complete(false) }
                        inFlight.update { it - item.id }
                    }
                    _installedVersion.value++
                    requestClosed(installed)
                }
            }
            for (d in prepared.others) if (!d.await()) allOk = false
            return allOk
        } finally {
            activity(-1)
        }
    }

    private class Prepared(
        val ok: Boolean,
        val claimed: List<LockedItem> = emptyList(),
        val method: ApprovalMethod? = null,
        val others: List<CompletableDeferred<Boolean>> = emptyList(),
    )

    /** Checks, the approval screen, then claims the files for this request (under [approvalLock]). */
    private suspend fun prepare(wanted: List<LockedItem>, reason: String): Prepared {
        val queuedNow = inFlight.value
        val others = wanted.mapNotNull { queuedNow[it.id] }
        val free = wanted.filter { it.id !in queuedNow }
        // Already on this device (an update, a copy in Downloads)? Then it is not downloaded again.
        adoptLocal(free.filterNot { bridge.models.isInstalled(it) })
        val pending = free.filterNot { bridge.models.isInstalled(it) }
        if (pending.isEmpty()) return Prepared(true, others = others)
        if (settings.state.value.fullOffline) {
            pending.forEach { setStatus(it.id, ItemStatus.Failed("Tam offline mod açık")) }
            return Prepared(false, others = others)
        }
        for (item in pending) {
            val verdict = DownloadPolicy.check(item, bridge.platform)
            if (verdict is DownloadPolicy.Verdict.Denied) {
                setStatus(item.id, ItemStatus.Failed(verdict.reason))
                return Prepared(false, others = others)
            }
        }
        if (bridge.downloader.state.value is DownloadState.Unavailable) {
            pending.forEach { setStatus(it.id, ItemStatus.Failed(gateMissingText())) }
            return Prepared(false, others = others)
        }
        // Never fill the device: what is still to download (queued files included) must fit, with room left for the phone itself.
        storageProblem(pending)?.let { text ->
            pending.forEach { setStatus(it.id, ItemStatus.Failed(text)) }
            return Prepared(false, others = others)
        }
        val req = ApprovalRequest(
            title = "İnternet erişimi onayı",
            action = "${pending.size} dosya indirilecek",
            hosts = pending.map { it.host }.distinct(),
            totalBytes = pending.sumOf { it.size },
            reason = reason,
            lines = pending.map { ApprovalLine(it.fileName, it.size, it.sha256) },
        )
        requestOpened()
        val method = try {
            requestApproval(req)
        } catch (e: Throwable) {
            requestClosed(emptyList())
            throw e
        }
        if (method == null) {
            requestClosed(emptyList())
            pending.forEach { setStatus(it.id, ItemStatus.Failed(rejectionText())) }
            netLog.record(NetworkEvent(now.now().epochMillis, req.hosts.joinToString(), 0, req.action, "-", "reddedildi"))
            return Prepared(false, others = others)
        }
        inFlight.update { m -> m + pending.associate { it.id to CompletableDeferred<Boolean>() } }
        pending.forEach { setStatus(it.id, ItemStatus.Waiting) }
        return Prepared(true, pending, method, others)
    }

    /**
     * Starts [install] in the installer's own scope, so switching tabs or closing the wizard does not
     * cancel a running download. [onDone] receives the result.
     */
    fun installInBackground(items: List<LockedItem>, reason: String, onDone: (Boolean) -> Unit = {}): Job =
        scope.launch { onDone(install(items, reason)) }

    /**
     * "Bul": takes over files that are already on this device (an older installation, the Downloads
     * folder, a folder the user picks with [askFolder]) once their SHA-256 matched the lock. No
     * approval is needed because nothing leaves the device. Returns how many were taken over.
     */
    suspend fun findLocal(items: List<LockedItem>, askFolder: Boolean = false): Int = approvalLock.withLock {
        activity(+1)
        try {
            if (askFolder && !bridge.models.pickSearchFolder()) return@withLock -1
            val queuedNow = inFlight.value
            adoptLocal(items.distinctBy { it.id }.filterNot { it.id in queuedNow || bridge.models.isInstalled(it) })
        } finally {
            activity(-1)
        }
    }

    private suspend fun adoptLocal(items: List<LockedItem>): Int {
        if (items.isEmpty()) return 0
        val checking = mutableSetOf<String>()
        val adopted = runCatching {
            bridge.models.adoptExisting(items) { item -> checking += item.id; setStatus(item.id, ItemStatus.Verifying) }
        }.getOrDefault(emptySet())
        for (item in items) {
            when {
                item.id in adopted -> setStatus(item.id, ItemStatus.Done)
                item.id in checking -> _status.value = _status.value - item.id // found a file, but not the right one
            }
        }
        if (adopted.isNotEmpty()) _installedVersion.value++
        return adopted.size
    }

    private suspend fun downloadOne(item: LockedItem, method: ApprovalMethod): Boolean {
        val onDisk = runCatching { bridge.models.partialBytes(item) }.getOrDefault(0L)
        setStatus(item.id, ItemStatus.Downloading(0, item.size, resuming = onDisk > 0))
        // Mobile networks drop connections (Wi-Fi ↔ LTE switch, the screen going off). The gate resumes
        // with Range, so a dropped transfer continues where it stopped — as many times as needed while
        // it keeps moving (a 3.7 GB Wikipedia drops more than a few times); it gives up only after
        // MAX_ATTEMPTS tries in a row without a single new byte.
        var outcome: DownloadOutcome = DownloadOutcome.Failed("başlamadı")
        var stalls = 0
        var lastBytes = -1L
        var tries = 0
        while (true) {
            tries++
            val speed = SpeedMeter(now)
            outcome = bridge.downloader.download(item) { p -> setStatus(item.id, ItemStatus.Downloading(p.bytes, p.total, speed.update(p.bytes))) }
            if (outcome is DownloadOutcome.Done || bridge.downloader.state.value is DownloadState.Unavailable) break
            val got = (outcome as DownloadOutcome.Failed).bytes
            if (got > lastBytes) { lastBytes = got; stalls = 0 } else stalls++
            if (stalls >= MAX_ATTEMPTS || tries >= MAX_TRIES) break
            val pct = if (item.size > 0) (got * 100 / item.size).coerceIn(0, 99) else 0
            setStatus(item.id, ItemStatus.Failed("Bağlantı koptu; %$pct'ten devam ediyor…"))
            delay(RETRY_DELAY_MS * (stalls + 1))
        }
        return when (outcome) {
            is DownloadOutcome.Failed -> {
                setStatus(item.id, ItemStatus.Failed(outcome.message))
                netLog.record(NetworkEvent(now.now().epochMillis, item.host, outcome.bytes, item.fileName, method.label, "hata: ${outcome.message}"))
                false
            }
            is DownloadOutcome.Done -> {
                setStatus(item.id, ItemStatus.Verifying)
                val ok = outcome.sha256.equals(item.sha256, ignoreCase = true) && outcome.bytes == item.size
                if (ok) {
                    bridge.models.commit(item, outcome.path)
                    setStatus(item.id, ItemStatus.Done)
                } else {
                    // Never deleted (D91): set aside, the user decides on the Models screen.
                    bridge.models.quarantine(item, outcome.path)
                    _installedVersion.value++
                    setStatus(item.id, ItemStatus.Failed(HASH_MISMATCH, hashMismatch = true))
                }
                netLog.record(
                    NetworkEvent(now.now().epochMillis, outcome.host, outcome.bytes, item.fileName, method.label, if (ok) "tamam" else "hash uyuşmadı"),
                )
                ok
            }
        }
    }

    companion object {
        const val MAX_ATTEMPTS = 4
        /** Upper bound on resumes for one file, however much it moves. */
        const val MAX_TRIES = 200
        const val RETRY_DELAY_MS = 3_000L
        const val HASH_MISMATCH = "SHA-256 uyuşmadı; dosya kullanılmıyor. Silinmedi, Modeller ekranında \"Hatalı dosyalar\" altında duruyor"
    }

    sealed interface ImportResult {
        data class Installed(val item: LockedItem) : ImportResult
        data class KeptUnverified(val fileName: String) : ImportResult
        data class Discarded(val reason: String) : ImportResult
        data object Cancelled : ImportResult
    }

    /** "Dosyadan yükle": hash is checked against the lock; unknown files need two approvals. */
    suspend fun importFromFile(): ImportResult {
        return when (val r = bridge.models.pickAndImport()) {
            ImportOutcome.Cancelled -> ImportResult.Cancelled
            is ImportOutcome.Failed -> ImportResult.Discarded(r.message)
            is ImportOutcome.Imported -> {
                // The PC may use the same file under another name.
                val match = registry.forPlatform(bridge.platform).firstOrNull { it.sha256 == r.sha256 }
                if (match != null && match.size == r.bytes) {
                    bridge.models.commit(match, r.tempPath)
                    setStatus(match.id, ItemStatus.Done)
                    _installedVersion.value++
                    ImportResult.Installed(match)
                } else {
                    val base = ApprovalRequest(
                        title = "Doğrulanamadı",
                        action = "Kilit dosyasında olmayan bir dosya eklenecek: ${r.fileName}",
                        hosts = emptyList(),
                        totalBytes = r.bytes,
                        reason = "Bu dosyanın SHA-256 özeti models.lock.json içindeki hiçbir kayıtla eşleşmiyor. Kaynağından emin değilseniz reddedin.",
                        lines = listOf(ApprovalLine(r.fileName, r.bytes, r.sha256)),
                        unverified = true,
                    )
                    val first = requestApproval(base)
                    val second = first?.let { requestApproval(base.copy(step = 2, title = "Doğrulanamadı — ikinci onay")) }
                    if (first != null && second != null) {
                        bridge.models.keepUnverified(r.tempPath, r.fileName)
                        _installedVersion.value++
                        ImportResult.KeptUnverified(r.fileName)
                    } else {
                        bridge.models.deleteTemp(r.tempPath)
                        // Only Rick's temporary copy goes; the user's own file stays where it was.
                        ImportResult.Discarded(rejectionText() + ". Geçici kopya silindi; asıl dosyanız yerinde duruyor.")
                    }
                }
            }
        }
    }

    /**
     * Asks the operating system to fetch its own Turkish on-device speech pack (Android 13+), after the
     * same approval as any download. Returns the text to show.
     */
    suspend fun downloadSpeechPack(): String {
        val stt = bridge.speechInput ?: return "Bu cihazda ses tanıma yok."
        if (settings.state.value.fullOffline) return "Tam offline mod açık; önce Ayarlar'dan kapatın."
        val req = ApprovalRequest(
            title = "İnternet erişimi onayı",
            action = "Android'in Türkçe cihaz içi ses tanıma paketi indirilecek",
            hosts = listOf("Android sistemi (Google ses servisleri)"),
            totalBytes = null,
            reason = "Mikrofonla konuşabilmek için telefonun kendi Türkçe ses tanıma paketi gerekiyor. İndirmeyi Rick değil Android sistemi yapar; Rick hiçbir ses ya da metin göndermez. Paket kurulduktan sonra ses tanıma tamamen internetsiz çalışır.",
            lines = emptyList(),
        )
        val method = requestApproval(req)
        if (method == null) {
            netLog.record(NetworkEvent(now.now().epochMillis, req.hosts.first(), 0, "Türkçe ses paketi", "-", "reddedildi"))
            return rejectionText()
        }
        val ok = stt.downloadLanguagePack()
        netLog.record(NetworkEvent(now.now().epochMillis, req.hosts.first(), 0, "Türkçe ses paketi (sistem indirir)", method.label, if (ok) "istendi" else "hata"))
        return if (ok) {
            "İndirme Android'e iletildi. Birkaç dakika sürebilir; bitince mikrofon Türkçe çalışır."
        } else {
            "Android bu indirmeyi başlatamadı. Telefon Ayarları → Sistem → Diller → Konuşma tanıma bölümünden Türkçe'yi ekleyin."
        }
    }

    /**
     * "Dosyaları denetle" (D145): every installed file is read again and compared with the lock. A damaged one is set
     * aside, so nothing uses it. [onProgress]: the file being read, bytes read and bytes in all.
     */
    suspend fun checkFiles(onProgress: (LockedItem, Long, Long) -> Unit = { _, _, _ -> }): io.github.ahmetdurmus1218.jarvis.core.models.FileCheck.Report {
        val items = registry.forPlatform(bridge.platform).distinctBy { it.fileName.lowercase() }.filter { it.id !in inFlight.value && runCatching { bridge.models.isInstalled(it) }.getOrDefault(false) }
        val total = items.sumOf { it.size }
        val damaged = mutableListOf<LockedItem>()
        var before = 0L
        for (item in items) {
            onProgress(item, before, total)
            if (bridge.models.check(item) { onProgress(item, before + it, total) } == io.github.ahmetdurmus1218.jarvis.core.models.FileState.DAMAGED) {
                bridge.models.setAsideDamaged(item)
                damaged += item
                setStatus(item.id, ItemStatus.Failed(HASH_MISMATCH, hashMismatch = true))
                _installedVersion.value++
            }
            before += item.size
        }
        return io.github.ahmetdurmus1218.jarvis.core.models.FileCheck.Report(items.size, total, damaged)
    }

    fun delete(item: LockedItem) {
        // One file can serve two groups (D125: the Qwen3 text encoder of Z-Image and FLUX.2 klein); it stays while
        // the other group is still installed (any of its own files is there).
        val items = registry.lock.items
        val shared = items.filter { it.id != item.id && it.fileName.equals(item.fileName, ignoreCase = true) }.any { other ->
            items.any { g -> g.group == other.group && !g.fileName.equals(item.fileName, ignoreCase = true) && runCatching { bridge.models.isInstalled(g) }.getOrDefault(false) }
        }
        if (!shared) { beforeDelete(item); bridge.models.delete(item) }
        _status.value = _status.value - item.id
        _installedVersion.value++
    }

    /** Bytes still to download for [items] (an interrupted transfer resumes where it stopped). */
    fun bytesToDownload(items: List<LockedItem>): Long =
        items.distinctBy { it.id }.sumOf { (it.size - runCatching { bridge.models.partialBytes(it) }.getOrDefault(0L)).coerceAtLeast(0L) }

    /** Why [items] cannot be downloaded for lack of space, or null when they fit. */
    fun storageProblem(items: List<LockedItem>): String? {
        val free = runCatching { bridge.freeStorageBytes() }.getOrDefault(0L)
        // Files already waiting in the queue will take their space too.
        val queuedIds = inFlight.value.keys
        val queuedItems = registry.forPlatform(bridge.platform).filter { it.id in queuedIds && it.id !in items.map { i -> i.id } }
        val needed = bytesToDownload(items + queuedItems)
        return if (StorageCheck.fits(free, needed)) null else StorageCheck.notEnoughText(free, needed)
    }

    fun gateMissingText(): String = when (bridge.platform) {
        io.github.ahmetdurmus1218.jarvis.core.models.Platform.ANDROID ->
            "Kapı yüklü değil. İndirmek için rick-kapi.apk kurun ya da dosyaları PC'den kopyalayıp 'Dosyadan yükle'yi kullanın."
        io.github.ahmetdurmus1218.jarvis.core.models.Platform.DESKTOP -> "İndirme bileşeni kullanılamıyor."
    }

    fun describe(items: List<LockedItem>): String = "${items.size} dosya, toplam ${formatBytes(items.sumOf { it.size })}"
}
