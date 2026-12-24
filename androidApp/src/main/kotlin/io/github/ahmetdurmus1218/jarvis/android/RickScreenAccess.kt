package io.github.ahmetdurmus1218.jarvis.android

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.accessibilityservice.GestureDescription
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.util.Log
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.TextView
import io.github.ahmetdurmus1218.jarvis.core.pc.PcRole
import io.github.ahmetdurmus1218.jarvis.core.pc.PcSeen
import io.github.ahmetdurmus1218.jarvis.core.pc.PhoneApps
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Rick's eyes and hands in other apps on the phone (D151), switched on by the user in Android's accessibility settings.
 *
 * It looks at the screen only while something the user asked for is being done ([AndroidHands]); otherwise it hears just
 * "another app came to the front" and keeps that app's package name. While the user teaches Rick ("beni izle") it also
 * hears which buttons are pressed and into which fields is typed, never what is typed.
 * Banks, payment, password, state and settings apps are never read ([PhoneApps]). Nothing leaves the phone: no INTERNET.
 */
class RickScreenAccess : AccessibilityService() {
    private var homes: Set<String> = emptySet()
    /** Keyboards have an icon of their own too, and tell of their window when it opens. */
    private var keyboards: Set<String> = emptySet()

    override fun onServiceConnected() {
        instance = this
        homes = packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0).map { it.activityInfo.packageName }
            // Android's settings app calls itself a home screen too (its FallbackHome); taken for one, the app before it was acted on.
            .filterNot { it == "com.android.settings" }.toSet()
        keyboards = runCatching { getSystemService(android.view.inputmethod.InputMethodManager::class.java).enabledInputMethodList.map { it.packageName }.toSet() }.getOrDefault(emptySet())
        Log.i(TAG, "connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        if (pkg == packageName) return
        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> if (isApp(pkg)) { lastApp = pkg; lastAppAt = android.os.SystemClock.elapsedRealtime() }
            AccessibilityEvent.TYPE_VIEW_CLICKED, AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED -> watch(event, pkg)
        }
    }

    private fun isApp(pkg: String): Boolean =
        pkg != "com.android.systemui" && pkg != "android" && pkg !in homes && pkg !in keyboards && packageManager.getLaunchIntentForPackage(pkg) != null

    /** What Android remembers of a screen is a moment old after a page moved; the next look is a new one. */
    fun forgetLooks() { if (android.os.Build.VERSION.SDK_INT >= 33) runCatching { clearCache() } }

    /** The app behind Rick, when the user left it not long ago. */
    fun behind(): String? = lastApp?.takeIf { android.os.SystemClock.elapsedRealtime() - lastAppAt < BEHIND_MS }

    fun labelOf(pkg: String): String = runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg.substringAfterLast('.'))

    /** The app windows the user sees, the one in use first; never Rick's own. */
    fun apps(): List<AccessibilityWindowInfo> = runCatching {
        windows.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }.sortedWith(compareByDescending<AccessibilityWindowInfo> { it.isActive || it.isFocused }.thenByDescending { it.layer })
    }.getOrDefault(emptyList())

    fun home(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)
    fun back(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)
    @Suppress("DEPRECATION")
    fun split(): Boolean = performGlobalAction(GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN)

    /** One stroke; true once the system says it was carried out. */
    suspend fun stroke(x1: Float, y1: Float, x2: Float, y2: Float, ms: Long): Boolean {
        val done = CompletableDeferred<Boolean>()
        val path = Path().apply { moveTo(x1, y1); if (x1 != x2 || y1 != y2) lineTo(x2, y2) }
        val sent = runCatching {
            dispatchGesture(
                GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, ms)).build(),
                object : GestureResultCallback() {
                    override fun onCompleted(g: GestureDescription?) { done.complete(true) }
                    override fun onCancelled(g: GestureDescription?) { done.complete(false) }
                },
                null,
            )
        }.getOrDefault(false)
        return sent && (withTimeoutOrNull(ms + 2_000) { done.await() } ?: false)
    }

    /** A picture of the screen, kept in memory only; null where the app forbids it. */
    suspend fun picture(): Bitmap? {
        val out = CompletableDeferred<Bitmap?>()
        runCatching {
            takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
                override fun onSuccess(shot: ScreenshotResult) {
                    out.complete(runCatching { shot.hardwareBuffer.use { b -> Bitmap.wrapHardwareBuffer(b, shot.colorSpace)?.copy(Bitmap.Config.ARGB_8888, false) } }.getOrNull())
                }
                override fun onFailure(errorCode: Int) { out.complete(null) }
            })
        }.onFailure { return null }
        return withTimeoutOrNull(4_000) { out.await() }
    }

    // ---- watching ("beni izle") ----

    private val seen = ArrayList<PcSeen>()
    @Volatile private var watching = false

    fun watchStart() {
        synchronized(seen) { seen.clear() }
        watching = true
        listen(AccessibilityEvent.TYPE_VIEW_CLICKED or AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED)
    }

    fun watchEnd(): List<PcSeen> {
        watching = false
        listen(0)
        return synchronized(seen) { seen.toList().also { seen.clear() } }
    }

    private fun listen(more: Int) {
        serviceInfo = (serviceInfo ?: AccessibilityServiceInfo()).apply { eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or more }
    }

    private fun watch(e: AccessibilityEvent, pkg: String) {
        if (!watching || e.isPassword || !isApp(pkg) && pkg !in homes) return
        val label = labelOf(pkg)
        if (PhoneApps.handsOff(pkg, label) != null) return
        val node = e.source ?: return
        if (node.isPassword) return
        // On the home screen a press opens an app; the next event names that app itself.
        if (pkg in homes) return
        val typed = e.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED
        val name = ScreenNodes.nameOf(node).ifBlank { if (typed) "" else e.contentDescription?.toString() ?: e.text.joinToString(" ") }.trim()
        if (name.isEmpty()) return
        synchronized(seen) {
            if (seen.size < 200) seen += if (typed) PcSeen.Typed(label, name) else PcSeen.Pressed(label, ScreenNodes.roleOf(node), name)
        }
    }

    // ---- what Rick draws over the app: a ring, a line of text, and the stop button ----

    private val shown = HashMap<String, View>()
    private val wm by lazy { getSystemService(Context.WINDOW_SERVICE) as WindowManager }

    private fun layout(touch: Boolean, w: Int, h: Int) = WindowManager.LayoutParams(
        w, h, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            (if (touch) WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL else WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE),
        PixelFormat.TRANSLUCENT,
    ).apply { layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES }

    private suspend fun put(key: String, v: View?, p: WindowManager.LayoutParams?) = withContext(Dispatchers.Main) {
        shown.remove(key)?.let { old -> runCatching { wm.removeViewImmediate(old) } }
        if (v != null && p != null) runCatching { wm.addView(v, p); shown[key] = v }.onFailure { Log.w(TAG, "overlay: ${it.message}") }
        Unit
    }

    @SuppressLint("ViewConstructor")
    private class Ring(context: Context, private val at: RectF, private val dp: Float) : View(context) {
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 4 * dp; color = Color.rgb(255, 176, 32) }
        private val glow = Paint(line).apply { strokeWidth = 12 * dp; alpha = 70 }
        override fun onDraw(c: Canvas) {
            val r = RectF(at).apply { inset(-7 * dp, -7 * dp) }
            c.drawRoundRect(r, 14 * dp, 14 * dp, glow)
            c.drawRoundRect(r, 14 * dp, 14 * dp, line)
        }
    }

    suspend fun ring(at: Rect?) = put("ring", at?.let { Ring(this, RectF(it), resources.displayMetrics.density) }, layout(false, WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT))

    private fun pill(text: String, back: Int): TextView {
        val dp = resources.displayMetrics.density
        return TextView(this).apply {
            this.text = text
            textSize = 15f
            setTextColor(Color.WHITE)
            setPadding((18 * dp).toInt(), (11 * dp).toInt(), (18 * dp).toInt(), (11 * dp).toInt())
            background = GradientDrawable().apply { cornerRadius = 24 * dp; setColor(back); setStroke((1.2f * dp).toInt(), Color.argb(90, 255, 255, 255)) }
        }
    }

    /** The stop button, there for as long as Rick works in another app. */
    suspend fun stopButton(onStop: (() -> Unit)?) {
        val v = onStop?.let { stop -> withContext(Dispatchers.Main) { pill("■  Rick'i durdur", Color.rgb(178, 38, 38)).apply { contentDescription = "Rick'i durdur"; setOnClickListener { stop() } } } }
        put("stop", v, layout(true, WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = (52 * resources.displayMetrics.density).toInt()
        })
    }

    /** What Rick did, told over the app he did it in. */
    suspend fun note(text: String?) {
        val v = text?.let { t -> withContext(Dispatchers.Main) { pill(t, Color.argb(238, 20, 24, 34)).apply { maxWidth = (resources.displayMetrics.widthPixels * 0.88f).toInt(); maxLines = 6 } } }
        put("note", v, layout(false, WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = (96 * resources.displayMetrics.density).toInt()
        })
    }

    private fun clear() { for (v in shown.values) runCatching { wm.removeViewImmediate(v) }; shown.clear() }

    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean { clear(); instance = null; return super.onUnbind(intent) }

    override fun onDestroy() { clear(); instance = null; super.onDestroy() }

    companion object {
        private const val TAG = "RickScreenAccess"
        private const val BEHIND_MS = 30 * 60_000L

        /** The app the user was last in, other than Rick, the home screen and the system; kept when Android starts the service anew. */
        @Volatile private var lastApp: String? = null
        @Volatile private var lastAppAt = 0L

        @Volatile
        var instance: RickScreenAccess? = null
            private set
    }
}

/** What a node of another app's screen is called and what it is. */
internal object ScreenNodes {
    private fun AccessibilityNodeInfo.extra(key: String): String? = runCatching { extras?.getCharSequence(key)?.toString() }.getOrNull()?.takeIf { it.isNotBlank() }

    /** Where a link of a web page leads (Chromium tells it). */
    fun url(n: AccessibilityNodeInfo): String? = n.extra("AccessibilityNodeInfo.targetUrl")

    fun roleOf(n: AccessibilityNodeInfo): PcRole {
        val cls = n.className?.toString().orEmpty().substringAfterLast('.')
        when (n.extra("AccessibilityNodeInfo.chromeRole")) {
            "link" -> return PcRole.LINK
            "button", "popUpButton", "toggleButton" -> return PcRole.BUTTON
            "textField", "searchBox", "textFieldWithComboBox" -> return PcRole.FIELD
            "checkBox", "switch" -> return PcRole.CHECK
            "radioButton" -> return PcRole.RADIO
            "tab" -> return PcRole.TAB
            "menuItem", "comboBoxSelect" -> return PcRole.MENU
        }
        return when {
            n.isEditable || cls == "EditText" -> PcRole.FIELD
            cls.contains("RadioButton") -> PcRole.RADIO
            n.isCheckable || cls.contains("CheckBox") || cls.contains("Switch") || cls.contains("ToggleButton") -> PcRole.CHECK
            cls.contains("Tab") -> PcRole.TAB
            cls == "Button" || cls == "ImageButton" || cls.endsWith("Button") -> PcRole.BUTTON
            cls == "Spinner" -> PcRole.MENU
            n.isClickable && url(n) != null -> PcRole.LINK
            n.isClickable && (cls == "ImageView" || cls == "TextView") -> PcRole.BUTTON
            n.isClickable || n.isLongClickable -> PcRole.ITEM
            else -> PcRole.OTHER
        }
    }

    /** The node's own words; a field is called by its label or hint, never by what is written in it. */
    fun nameOf(n: AccessibilityNodeInfo): String {
        val said = n.contentDescription?.toString()?.trim().orEmpty()
        if (n.isPassword) return said.ifEmpty { "Şifre" }
        if (n.isEditable) {
            return listOf(said, n.hintText?.toString().orEmpty(), n.labeledBy?.text?.toString().orEmpty(), if (n.isShowingHintText) n.text?.toString().orEmpty() else "", idWords(n))
                .firstOrNull { it.isNotBlank() }?.trim() ?: "Yazı alanı"
        }
        return said.ifEmpty { n.text?.toString()?.trim().orEmpty() }
    }

    /** "com.app:id/send_button" → "send button", for a button that has no words at all. */
    fun idWords(n: AccessibilityNodeInfo): String =
        n.viewIdResourceName?.substringAfter(":id/", "")?.replace(Regex("([a-z])([A-Z])"), "$1 $2")?.replace('_', ' ')?.takeIf { it.count(Char::isLetter) >= 4 }.orEmpty()

    /** A row's words: what is written inside it, when it has no name of its own. */
    fun inside(n: AccessibilityNodeInfo, limit: Int = 5): String {
        val out = LinkedHashSet<String>()
        fun walk(x: AccessibilityNodeInfo, depth: Int) {
            for (i in 0 until x.childCount) {
                if (out.size >= limit || depth > 8) return
                val c = x.getChild(i) ?: continue
                if (!c.isVisibleToUser || c.isEditable || c.isPassword) continue
                val name = nameOf(c)
                if (name.isNotEmpty()) out += name.take(90)
                if (c.contentDescription.isNullOrBlank()) walk(c, depth + 1)
            }
        }
        walk(n, 0)
        return out.joinToString(" ").take(200)
    }


}
