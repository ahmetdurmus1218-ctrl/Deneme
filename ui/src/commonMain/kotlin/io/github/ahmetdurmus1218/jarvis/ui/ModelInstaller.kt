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

sealed interface ItemStatus {
    data object Waiting : ItemStatus
    data class Downloading(val bytes: Long, val total: Long) : ItemStatus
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

    /**
     * Installs [items] after ONE approval covering exactly these files. Returns true if all succeeded.
     */
    private val installLock = Mutex()
    private val _busy = MutableStateFlow(false)
    /** True while an approval or download is running; screens disable their download buttons. */
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    /**
     * Installs [items] after ONE approval covering exactly these files. Returns true if all succeeded.
     * Only one install runs at a time: a second request waits, then skips what is already installed
     * (two buttons of the same group must never download the same file twice).
     */
    suspend fun install(items: List<LockedItem>, reason: String): Boolean = installLock.withLock {
        _busy.value = true
        try {
            installLocked(items, reason)
        } finally {
            _busy.value = false
        }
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
    suspend fun findLocal(items: List<LockedItem>, askFolder: Boolean = false): Int = installLock.withLock {
        _busy.value = true
        try {
            if (askFolder && !bridge.models.pickSearchFolder()) return@withLock -1
            adoptLocal(items.distinctBy { it.id }.filterNot { bridge.models.isInstalled(it) })
        } finally {
            _busy.value = false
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

    private suspend fun installLocked(items: List<LockedItem>, reason: String): Boolean {
        // Already on this device (an update, a copy in Downloads)? Then it is not downloaded again.
        adoptLocal(items.distinctBy { it.id }.filterNot { bridge.models.isInstalled(it) })
        val pending = items.distinctBy { it.id }.filterNot { bridge.models.isInstalled(it) }
        if (pending.isEmpty()) return true
        if (settings.state.value.fullOffline) {
            pending.forEach { setStatus(it.id, ItemStatus.Failed("Tam offline mod açık")) }
            return false
        }
        for (item in pending) {
            val verdict = DownloadPolicy.check(item, bridge.platform)
            if (verdict is DownloadPolicy.Verdict.Denied) {
                setStatus(item.id, ItemStatus.Failed(verdict.reason))
                return false
            }
        }
        if (bridge.downloader.state.value is DownloadState.Unavailable) {
            pending.forEach { setStatus(it.id, ItemStatus.Failed(gateMissingText())) }
            return false
        }
        // Never fill the device: what is still to download must fit, with room left for the phone itself.
        storageProblem(pending)?.let { text ->
            pending.forEach { setStatus(it.id, ItemStatus.Failed(text)) }
            return false
        }
        val req = ApprovalRequest(
            title = "İnternet erişimi onayı",
            action = "${pending.size} dosya indirilecek",
            hosts = pending.map { it.host }.distinct(),
            totalBytes = pending.sumOf { it.size },
            reason = reason,
            lines = pending.map { ApprovalLine(it.fileName, it.size, it.sha256) },
        )
        val method = requestApproval(req)
        if (method == null) {
            pending.forEach { setStatus(it.id, ItemStatus.Failed(rejectionText())) }
            netLog.record(NetworkEvent(now.now().epochMillis, req.hosts.joinToString(), 0, req.action, "-", "reddedildi"))
            return false
        }
        pending.forEach { setStatus(it.id, ItemStatus.Waiting) }
        var allOk = true
        try {
            for (item in pending) {
                if (!downloadOne(item, method)) allOk = false
            }
        } finally {
            // Close the session (the PC's firewall gate) whatever happened, even on cancel.
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                runCatching { bridge.downloader.endSession(pending.filter { bridge.models.isInstalled(it) }.map { bridge.models.pathOf(it) }) }
            }
        }
        _installedVersion.value++
        return allOk
    }

    private suspend fun downloadOne(item: LockedItem, method: ApprovalMethod): Boolean {
        setStatus(item.id, ItemStatus.Downloading(0, item.size))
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
            outcome = bridge.downloader.download(item) { p -> setStatus(item.id, ItemStatus.Downloading(p.bytes, p.total)) }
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
                    bridge.models.deleteTemp(outcome.path)
                    setStatus(item.id, ItemStatus.Failed("SHA-256 uyuşmadı, dosya silindi", hashMismatch = true))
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
                val match = registry.bySha256(r.sha256)?.takeIf { bridge.platform.key in it.platforms }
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
                        ImportResult.Discarded(rejectionText() + ". Dosya silindi.")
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

    fun delete(item: LockedItem) {
        bridge.models.delete(item)
        _status.value = _status.value - item.id
        _installedVersion.value++
    }

    /** Bytes still to download for [items] (an interrupted transfer resumes where it stopped). */
    fun bytesToDownload(items: List<LockedItem>): Long =
        items.distinctBy { it.id }.sumOf { (it.size - runCatching { bridge.models.partialBytes(it) }.getOrDefault(0L)).coerceAtLeast(0L) }

    /** Why [items] cannot be downloaded for lack of space, or null when they fit. */
    fun storageProblem(items: List<LockedItem>): String? {
        val free = runCatching { bridge.freeStorageBytes() }.getOrDefault(0L)
        val needed = bytesToDownload(items)
        return if (StorageCheck.fits(free, needed)) null else StorageCheck.notEnoughText(free, needed)
    }

    fun gateMissingText(): String = when (bridge.platform) {
        io.github.ahmetdurmus1218.jarvis.core.models.Platform.ANDROID ->
            "Kapı yüklü değil. İndirmek için rick-kapi.apk kurun ya da dosyaları PC'den kopyalayıp 'Dosyadan yükle'yi kullanın."
        io.github.ahmetdurmus1218.jarvis.core.models.Platform.DESKTOP -> "İndirme bileşeni kullanılamıyor."
    }

    fun describe(items: List<LockedItem>): String = "${items.size} dosya, toplam ${formatBytes(items.sumOf { it.size })}"
}
