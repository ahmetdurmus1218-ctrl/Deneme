package io.github.ahmetdurmus1218.jarvis.android

import android.app.ActivityManager
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.net.Uri
import android.os.BatteryManager
import android.os.Bundle
import android.os.StatFs
import android.provider.DocumentsContract
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import io.github.ahmetdurmus1218.jarvis.core.pc.PcDisk
import io.github.ahmetdurmus1218.jarvis.core.pc.PcElement
import io.github.ahmetdurmus1218.jarvis.core.pc.PcFile
import io.github.ahmetdurmus1218.jarvis.core.pc.PcFiles
import io.github.ahmetdurmus1218.jarvis.core.pc.PcHands
import io.github.ahmetdurmus1218.jarvis.core.pc.PcKey
import io.github.ahmetdurmus1218.jarvis.core.pc.PcMove
import io.github.ahmetdurmus1218.jarvis.core.pc.PcResult
import io.github.ahmetdurmus1218.jarvis.core.pc.PcRole
import io.github.ahmetdurmus1218.jarvis.core.pc.PcScreen
import io.github.ahmetdurmus1218.jarvis.core.pc.PcScroll
import io.github.ahmetdurmus1218.jarvis.core.pc.PcSeen
import io.github.ahmetdurmus1218.jarvis.core.pc.PcState
import io.github.ahmetdurmus1218.jarvis.core.pc.PcWindow
import io.github.ahmetdurmus1218.jarvis.core.pc.PhoneApps
import io.github.ahmetdurmus1218.jarvis.core.vision.PhotoText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Rick's hands on the phone (D151): the same work as on the PC, done through [RickScreenAccess]. What may be done and
 * what is asked first is decided in :core (PcDesk); here the target is only found again and checked right before acting.
 * Places are in dp, so "on the same line" means the same on every phone.
 */
class AndroidHands(
    private val app: Context,
    private val reader: AndroidTextReader,
    /** The app the user calls so, as Android opens it. */
    private val launcher: (String) -> Intent?,
    /** Rick's own window comes back to the front. */
    private val showRick: () -> Unit,
) : PcHands {
    override val phone: Boolean get() = true

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val service get() = RickScreenAccess.instance
    private val density get() = app.resources.displayMetrics.density
    @Volatile private var stopped = false
    /** Rick stepped aside for this work, so he is the one to come back. */
    @Volatile private var aside = false

    override fun missing(): String? = when {
        service == null -> NOT_ON
        locked() -> "Telefon kilitliyken başka uygulamalarda bir şey yapmıyorum."
        else -> null
    }

    override val permissionOff: Boolean get() = service == null
    override fun openPermission() { runCatching { app.startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }

    private fun locked() = (app.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager)?.isKeyguardLocked == true

    override fun rickInFront(): Boolean = BubbleService.appInFront.value

    // ---- which app ----

    private fun window(pkg: String, title: String = "", at: Rect? = null) = PcWindow(
        id = pkg, title = title, exe = pkg, label = service?.labelOf(pkg) ?: pkg,
        x = dp(at?.left ?: 0), y = dp(at?.top ?: 0), w = dp(at?.width() ?: app.resources.displayMetrics.widthPixels), h = dp(at?.height() ?: app.resources.displayMetrics.heightPixels),
    )

    private fun dp(px: Int) = (px / density).toInt()

    override suspend fun front(): PcWindow? {
        val s = service ?: return null
        if (rickInFront()) return s.behind()?.let { window(it) }
        return windows().firstOrNull() ?: s.behind()?.let { window(it) }
    }

    override suspend fun windows(): List<PcWindow> = withContext(Dispatchers.Default) {
        val s = service ?: return@withContext emptyList()
        s.apps().mapNotNull { w ->
            val pkg = w.root?.packageName?.toString() ?: return@mapNotNull null
            if (pkg == app.packageName) null else window(pkg, w.title?.toString().orEmpty(), Rect().also(w::getBoundsInScreen))
        }.distinctBy { it.exe }
    }

    /** Rick's window makes room for the app the work is in. False: that app did not come. */
    private suspend fun stepAside(): Boolean {
        val s = service ?: return false
        if (!rickInFront()) return true
        val pkg = s.behind() ?: return false
        if (PhoneApps.handsOff(pkg, s.labelOf(pkg)) != null) return false
        val open = app.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        aside = true
        withContext(Dispatchers.Main) { runCatching { s.startActivity(open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
        repeat(40) {
            delay(100)
            if (!rickInFront() && rootOf(pkg) != null) { delay(350); return true }
        }
        return false
    }

    private fun rootOf(pkg: String?): AccessibilityNodeInfo? = service?.apps()?.firstNotNullOfOrNull { w -> w.root?.takeIf { r -> r.packageName != app.packageName && (pkg == null || r.packageName == pkg) } }

    /** The app in use, when it may be looked at. */
    private suspend fun root(): AccessibilityNodeInfo? {
        if (locked() || !stepAside()) return null
        // An app that is just opening has no window for a moment.
        repeat(8) {
            val r = rootOf(null)
            if (r != null) return r.takeIf { PhoneApps.handsOff(it.packageName.toString(), service?.labelOf(it.packageName.toString()).orEmpty()) == null }
            delay(150)
        }
        return null
    }

    // ---- looking ----

    private var looks = 0
    private var held: Map<String, AccessibilityNodeInfo> = emptyMap()
    private var heldLook = ""

    override suspend fun look(links: Boolean): PcScreen? = withContext(Dispatchers.Default) {
        service?.forgetLooks()
        val root = root() ?: return@withContext null
        val pkg = root.packageName.toString()
        val look = "s${++looks}"
        val nodes = HashMap<String, AccessibilityNodeInfo>()
        val out = ArrayList<PcElement>()
        val box = Rect()
        var visited = 0
        fun walk(n: AccessibilityNodeInfo, depth: Int) {
            if (depth > 60 || visited++ > MAX_NODES || out.size >= MAX_ELEMENTS) return
            if (depth > 0 && !n.isVisibleToUser) return
            val role = ScreenNodes.roleOf(n)
            val acts = role != PcRole.OTHER
            var name = ScreenNodes.nameOf(n)
            if (acts && name.isBlank()) name = ScreenNodes.inside(n).ifBlank { ScreenNodes.idWords(n) }
            if (name.isNotBlank()) {
                n.getBoundsInScreen(box)
                if (box.width() > 1 && box.height() > 1) {
                    val id = "$look:${out.size}"
                    nodes[id] = n
                    out += PcElement(
                        id = id, role = role, name = name.replace(Regex("\\s+"), " ").take(200), x = dp(box.left), y = dp(box.top), w = dp(box.width()), h = dp(box.height()), enabled = n.isEnabled,
                        on = @Suppress("DEPRECATION") if (role == PcRole.CHECK || role == PcRole.RADIO) n.isChecked else if (role == PcRole.TAB) n.isSelected else null,
                        url = ScreenNodes.url(n), secret = n.isPassword,
                    )
                }
            }
            for (i in 0 until n.childCount) n.getChild(i)?.let { walk(it, depth + 1) }
        }
        runCatching { walk(root, 0) }.onFailure { Log.w(TAG, "look: ${it.message}") }
        if (out.isEmpty()) return@withContext null
        held = nodes
        heldLook = look
        Log.i(TAG, "look: ${out.size} named of $visited") // never what is written on it
        val at = Rect().also(root::getBoundsInScreen)
        PcScreen(look, window(pkg, titleOf(pkg), at), out)
    }

    private fun titleOf(pkg: String): String = service?.apps()?.firstOrNull { it.root?.packageName == pkg }?.title?.toString().orEmpty()

    override suspend fun lookAtPicture(): PcScreen? = withContext(Dispatchers.Default) {
        val root = root() ?: return@withContext null
        val pkg = root.packageName.toString()
        val shot = service?.picture() ?: return@withContext null
        try {
            val lines = reader.places(shot).ifEmpty { return@withContext null }
            val look = "p${++looks}"
            PcScreen(look, window(pkg, titleOf(pkg)), lines.mapIndexed { i, l -> PcElement("$look:$i", PcRole.OTHER, l.text, dp(l.x), dp(l.y), dp(l.w), dp(l.h), fromPicture = true) })
        } finally {
            shot.recycle()
        }
    }

    override suspend fun pageText(max: Int): String? = withContext(Dispatchers.Default) {
        val first = root() ?: return@withContext null
        val lines = LinkedHashSet<String>()
        var chars = 0
        var web = false
        fun read(n: AccessibilityNodeInfo, depth: Int, inWeb: Boolean) {
            if (depth > 60 || chars >= max || n.isPassword) return
            // A web page tells all of itself; an app only what is on the screen.
            val here = inWeb || n.className?.toString()?.endsWith("WebView") == true
            if (here) web = true
            if (!here && depth > 0 && !n.isVisibleToUser) return
            val t = (n.text ?: n.contentDescription)?.toString()?.trim().orEmpty()
            if (t.length > 1 && !(n.isEditable && n.isShowingHintText) && lines.add(t)) chars += t.length + 1
            for (i in 0 until n.childCount) n.getChild(i)?.let { read(it, depth + 1, here) }
        }
        read(first, 0, false)
        // A long list or article in an app: a few screens further, then back to where the user was.
        var down = 0
        while (!web && !stopped && down < READ_SCREENS && chars < max) {
            val r = rootOf(null) ?: break
            val before = lines.size
            if (scrollerOf(r)?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) != true) break
            down++
            delay(450)
            service?.forgetLooks()
            rootOf(null)?.let { read(it, 0, false) }
            if (lines.size == before) break
        }
        repeat(down) { rootOf(null)?.let { scrollerOf(it) }?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD); delay(180) }
        lines.joinToString("\n").take(max)
    }

    // ---- acting ----

    /** The same control still where it was, right before it is used. */
    private fun again(screen: PcScreen, e: PcElement): AccessibilityNodeInfo? {
        if (screen.look != heldLook) return null
        val n = held[e.id] ?: return null
        if (!n.refresh() || !n.isVisibleToUser || !n.isEnabled || n.packageName != screen.window.exe) return null
        val name = ScreenNodes.nameOf(n).ifBlank { ScreenNodes.inside(n).ifBlank { ScreenNodes.idWords(n) } }
        return n.takeIf { name.replace(Regex("\\s+"), " ").take(200) == e.name }
    }

    override suspend fun press(screen: PcScreen, element: PcElement): PcResult = withContext(Dispatchers.Default) {
        val s = service ?: return@withContext PcResult.Refused(NOT_ON)
        if (stopped) return@withContext PcResult.Stopped
        if (locked()) return@withContext PcResult.Refused("Telefon kilitli.")
        if (element.fromPicture) {
            if (rootOf(null)?.packageName != screen.window.exe) return@withContext CHANGED
            val x = (element.x + element.w / 2f) * density
            val y = (element.y + element.h / 2f) * density
            return@withContext if (s.stroke(x, y, x, y, TAP_MS)) PcResult.Done() else PcResult.Failed("Dokunamadım.", sent = false)
        }
        val n = again(screen, element) ?: return@withContext CHANGED
        var t: AccessibilityNodeInfo? = n
        var up = 0
        while (t != null && !t.isClickable && up++ < 6) t = t.parent
        if (t?.isClickable == true && t.performAction(AccessibilityNodeInfo.ACTION_CLICK)) { delay(AFTER_MS); return@withContext PcResult.Done() }
        // Some apps only take a real touch: in the middle of what was named, if nothing of Rick's lies over it.
        val box = Rect().also(n::getBoundsInScreen)
        val x = box.exactCenterX()
        val y = box.exactCenterY()
        if (box.isEmpty) return@withContext CHANGED
        if (s.stroke(x, y, x, y, TAP_MS)) { delay(AFTER_MS); PcResult.Done() } else PcResult.Failed("“${element.name.take(40)}” dokunmama cevap vermedi.")
    }

    /** What the field held before Rick wrote, for "geri al". */
    private var before: Pair<AccessibilityNodeInfo, String>? = null

    override suspend fun type(window: PcWindow, screen: PcScreen?, field: PcElement?, text: String, replace: Boolean): PcResult = withContext(Dispatchers.Default) {
        if (service == null) return@withContext PcResult.Refused(NOT_ON)
        if (stopped) return@withContext PcResult.Stopped
        val n = if (field != null && screen != null) again(screen, field) ?: return@withContext CHANGED
        else {
            val r = root() ?: return@withContext CHANGED
            r.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf { it.isEditable } ?: onlyField(r)
                ?: return@withContext PcResult.Refused("Nereye yazacağımı göremiyorum. Yazılacak yere bir kez dokunun ya da alanın adını söyleyin.")
        }
        if (n.isPassword) return@withContext PcResult.Refused("Şifre alanına yazmıyorum; onu siz yazın.")
        if (n.packageName != window.exe) return@withContext CHANGED
        val old = if (n.isShowingHintText) "" else n.text?.toString().orEmpty()
        val want = if (replace || old.isEmpty()) text else "$old$text"
        n.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val ok = set(n, want)
        if (!ok) return@withContext PcResult.Failed("Bu alana yazamadım.")
        before = n to old
        delay(READ_BACK_MS)
        if (!n.refresh()) return@withContext PcResult.Done(null)
        val now = n.text?.toString().orEmpty()
        PcResult.Done(now.trim() == want.trim())
    }

    private fun set(n: AccessibilityNodeInfo, text: String): Boolean =
        n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) })

    /** The one field on the screen; null when there are none or several. */
    private fun onlyField(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val out = ArrayList<AccessibilityNodeInfo>()
        fun walk(n: AccessibilityNodeInfo, depth: Int) {
            if (depth > 60 || out.size > 1 || !n.isVisibleToUser && depth > 0) return
            if (n.isEditable && n.isEnabled) out += n
            for (i in 0 until n.childCount) n.getChild(i)?.let { walk(it, depth + 1) }
        }
        walk(root, 0)
        return out.singleOrNull()
    }

    /** The part of the screen that moves up and down: the largest one. */
    private fun scrollerOf(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var best: AccessibilityNodeInfo? = null
        var area = 0L
        val box = Rect()
        fun walk(n: AccessibilityNodeInfo, depth: Int) {
            if (depth > 60 || !n.isVisibleToUser && depth > 0) return
            if (n.isScrollable) {
                val cls = n.className?.toString().orEmpty()
                val sideways = cls.contains("ViewPager") || cls.contains("Horizontal") || n.actionList.let { a ->
                    a.any { it.id == AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_RIGHT.id || it.id == AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_LEFT.id } &&
                        a.none { it.id == AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN.id || it.id == AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_UP.id }
                }
                n.getBoundsInScreen(box)
                val a = box.width().toLong() * box.height()
                if (!sideways && a > area) { best = n; area = a }
            }
            for (i in 0 until n.childCount) n.getChild(i)?.let { walk(it, depth + 1) }
        }
        walk(root, 0)
        return best
    }

    override suspend fun scroll(window: PcWindow, how: PcScroll): PcResult = withContext(Dispatchers.Default) {
        val s = service ?: return@withContext PcResult.Refused(NOT_ON)
        if (stopped) return@withContext PcResult.Stopped
        val root = root() ?: return@withContext CHANGED
        val down = how == PcScroll.DOWN || how == PcScroll.BOTTOM
        val times = if (how == PcScroll.DOWN || how == PcScroll.UP) 1 else FAR
        val action = if (down) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        val from = android.os.SystemClock.elapsedRealtime()
        var moved = 0
        var node = scrollerOf(root)
        while (moved < times && android.os.SystemClock.elapsedRealtime() - from < FAR_MS) {
            if (stopped) return@withContext PcResult.Stopped
            val n = node ?: break
            if (!n.performAction(action)) break
            moved++
            delay(if (times == 1) 350 else 140)
            if (!n.refresh()) node = rootOf(window.exe)?.let { scrollerOf(it) }
        }
        if (moved > 0) return@withContext PcResult.Done(true)
        if (node != null) return@withContext PcResult.Done(false)
        // Nothing says it can be scrolled (a short-video feed, a game's list): a swipe, whose effect cannot be told.
        val m = app.resources.displayMetrics
        val x = m.widthPixels / 2f
        val a = m.heightPixels * 0.72f
        val b = m.heightPixels * 0.28f
        if (s.stroke(x, if (down) a else b, x, if (down) b else a, 260)) { delay(350); PcResult.Done(null) } else PcResult.Failed("Kaydıramadım.")
    }

    override suspend fun key(window: PcWindow, key: PcKey): PcResult = withContext(Dispatchers.Default) {
        val s = service ?: return@withContext PcResult.Refused(NOT_ON)
        if (stopped) return@withContext PcResult.Stopped
        when (key) {
            PcKey.BACK -> { if (!stepAside()) return@withContext CHANGED; if (s.back()) { delay(AFTER_MS); PcResult.Done() } else PcResult.Failed("Geri gidemedim.") }
            PcKey.ENTER -> {
                val n = root()?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf { it.isEditable && !it.isPassword } ?: return@withContext PcResult.Refused("Yazı alanı seçili değil.")
                if (n.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)) { delay(AFTER_MS); PcResult.Done() } else PcResult.Failed("Klavyenin gönder tuşu bu alanda çalışmıyor. Ekrandaki düğmenin adını söyleyin.")
            }
            PcKey.UNDO -> {
                val (n, old) = before ?: return@withContext PcResult.Refused("Geri alacak bir yazı yok.")
                if (!stepAside() || !n.refresh() || !set(n, old)) return@withContext PcResult.Refused("Yazdığım alan artık ekranda değil, geri alamadım.")
                before = null
                PcResult.Done(true)
            }
            else -> PcResult.Refused(PhoneApps.NO_KEYS)
        }
    }

    override suspend fun move(window: PcWindow, how: PcMove): PcResult = PcResult.Refused("Telefonda pencere yok.")

    override suspend fun showDesktop(): PcResult {
        val s = service ?: return PcResult.Refused(NOT_ON)
        aside = aside || rickInFront()
        return if (s.home()) PcResult.Done() else PcResult.Failed("Ana ekrana dönemedim.")
    }

    override suspend fun point(screen: PcScreen, element: PcElement): PcResult {
        val s = service ?: return PcResult.Refused(NOT_ON)
        val at = if (element.fromPicture) Rect((element.x * density).toInt(), (element.y * density).toInt(), ((element.x + element.w) * density).toInt(), ((element.y + element.h) * density).toInt())
        else again(screen, element)?.let { n -> Rect().also(n::getBoundsInScreen) } ?: return CHANGED
        s.ring(at)
        scope.launch { delay(RING_MS); s.ring(null) }
        return PcResult.Done()
    }

    override suspend fun together(first: String, second: String): PcResult? {
        val s = service ?: return PcResult.Refused(NOT_ON)
        val a = launcher(first) ?: return PcResult.Refused("“$first” adında bir uygulama bulamadım.")
        val b = launcher(second) ?: return PcResult.Refused("“$second” adında bir uygulama bulamadım.")
        val pa = a.`package` ?: a.component?.packageName
        val pb = b.`package` ?: b.component?.packageName
        fun both() = s.apps().mapNotNull { it.root?.packageName?.toString() }.toSet().let { pa in it && pb in it }
        suspend fun open(i: Intent, flags: Int) = withContext(Dispatchers.Main) { runCatching { s.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or flags)) }.isSuccess }
        aside = true
        if (!open(a, 0)) return null
        delay(1_400)
        for (tryNo in 0..1) {
            if (stopped) return PcResult.Stopped
            if (tryNo == 1) { s.split(); delay(1_200) }
            open(b, Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT)
            repeat(25) { delay(120); if (both()) return PcResult.Done(true) }
        }
        return null
    }

    // ---- the phone itself and the user's folders ----

    override suspend fun state(): PcState = withContext(Dispatchers.IO) {
        val disk = runCatching { StatFs(app.filesDir.path).let { PcDisk("Telefon", it.availableBytes, it.totalBytes) } }.getOrNull()
        val mem = runCatching { ActivityManager.MemoryInfo().also { (app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(it) } }.getOrNull()
        val bat = app.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        PcState(
            disks = listOfNotNull(disk), memoryUsed = mem?.let { it.totalMem - it.availMem }, memoryTotal = mem?.totalMem,
            battery = bat?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 0..100 }, charging = bat?.isCharging,
        )
    }

    /** The folders the user gave Rick to look in; Android remembers them. */
    fun folders(): List<Uri> = app.contentResolver.persistedUriPermissions.filter { it.isReadPermission && DocumentsContract.isTreeUri(it.uri) }.map { it.uri }

    fun folderName(tree: Uri): String = runCatching { DocumentsContract.getTreeDocumentId(tree).substringAfterLast('/').substringAfterLast(':') }.getOrNull()?.ifEmpty { null } ?: "Klasör"

    override fun filesMissing(): String? = if (folders().isEmpty()) NO_FOLDER else null

    override suspend fun files(folder: String?): List<PcFile> = withContext(Dispatchers.IO) {
        val out = ArrayList<PcFile>()
        val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_LAST_MODIFIED)
        for (tree in folders()) {
            val queue = ArrayDeque(listOf(DocumentsContract.getTreeDocumentId(tree) to folderName(tree)))
            var dirs = 0
            while (queue.isNotEmpty() && dirs++ < MAX_FOLDERS && out.size < MAX_FILES) {
                val (id, name) = queue.removeFirst()
                runCatching {
                    app.contentResolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, id), columns, null, null, null)?.use { c ->
                        while (c.moveToNext() && out.size < MAX_FILES) {
                            val file = c.getString(1) ?: continue
                            val isFolder = c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR
                            if (isFolder) { if (!file.startsWith(".")) queue += c.getString(0) to file }
                            else out += PcFile(DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0)).toString(), file, name, c.getLong(3))
                        }
                    }
                }.onFailure { Log.w(TAG, "folder: ${it.message}") }
            }
        }
        out
    }

    override suspend fun open(file: PcFile): String? {
        if (!PcFiles.openable(file.name)) return "Bu tür dosyaları açmıyorum."
        val uri = Uri.parse(file.path)
        val type = app.contentResolver.getType(uri) ?: "*/*"
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri, type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        return withContext(Dispatchers.Main) {
            runCatching { (service ?: app).startActivity(i) }.fold({ null }, { "“${file.name}” dosyasını açacak bir uygulama bulamadım." })
        }
    }

    // ---- the stop button, and coming back ----

    private var button: Job? = null

    override suspend fun begin(mouse: Boolean) {
        stopped = false
        aside = false
        // A single press is over before a button could be read; longer work can be stopped at any time.
        button = scope.launch { delay(if (mouse) 0 else 900); service?.stopButton { stop() } }
    }

    override suspend fun end() {
        button?.cancel()
        button = null
        service?.stopButton(null)
    }

    fun stop() { stopped = true }

    override suspend fun done(text: String, needed: Boolean, byHand: Boolean) {
        val was = aside
        aside = false
        if (needed && was || byHand && !rickInFront()) { withContext(Dispatchers.Main) { runCatching(showRick) }; return }
        if (!rickInFront()) service?.let { s ->
            s.note(text.take(260))
            scope.launch { delay((2_500L + text.length * 45L).coerceAtMost(9_000)); s.note(null) }
        }
    }

    override suspend fun watchStart(): Boolean = service?.watchStart() != null
    override suspend fun watchEnd(): List<PcSeen> = service?.watchEnd().orEmpty()

    private companion object {
        const val TAG = "RickHands"
        const val MAX_NODES = 4_000
        const val MAX_ELEMENTS = 900
        const val READ_SCREENS = 5
        const val TAP_MS = 60L
        const val AFTER_MS = 300L
        const val READ_BACK_MS = 350L
        const val RING_MS = 5_000L
        const val FAR = 60
        const val FAR_MS = 12_000L
        const val MAX_FOLDERS = 400
        const val MAX_FILES = 6_000

        val CHANGED = PcResult.Refused("Ekran bu arada değişti, o yüzden dokunmadım. Bir daha söyler misiniz?")
        const val NO_FOLDER = "Dosyalarınızı görmem için önce bir klasör göstermeniz gerekiyor: Rick'te Ayarlar → İnternet ve güvenlik → “Dosya klasörü ekle”. Yalnız seçtiğiniz klasöre bakarım."
        const val NOT_ON = "Bunun için Android'in bir iznini elinizle açmanız gerekiyor: “Rick ekran kontrolü”. Yalnız siz isteyince ekrana bakarım; okuduğum telefondan çıkmaz, banka ve şifre uygulamalarına hiç bakmam. İzin ekranını açayım mı?"
    }
}
