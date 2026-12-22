package io.github.ahmetdurmus1218.jarvis.android

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Why Rick closed the last few times, from Android's own record (crash, out of memory, stopped by
 * the system or the user), plus the first lines of a Kotlin crash Rick saw itself. Shown in Settings
 * so a closing app can be explained; it never leaves the phone.
 */
object ExitLog {
    private const val CRASH_FILE = "last-crash.txt"

    /** Writes an uncaught crash to the app's own files, then lets Android handle it as before. */
    fun install(context: Context) {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        val file = File(context.filesDir, CRASH_FILE)
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            runCatching {
                val stamp = SimpleDateFormat("dd.MM HH:mm", Locale.ROOT).format(Date())
                val trace = e.stackTraceToString().lineSequence().take(12).joinToString("\n")
                file.writeText("$stamp · ${thread.name}\n$trace")
            }
            previous?.uncaughtException(thread, e)
        }
    }

    fun entries(context: Context): List<String> {
        val out = mutableListOf<String>()
        runCatching { File(context.filesDir, CRASH_FILE).takeIf { it.exists() }?.readText()?.let { out += "Son hata: $it" } }
        val am = context.getSystemService(ActivityManager::class.java) ?: return out
        val fmt = SimpleDateFormat("dd.MM HH:mm", Locale.ROOT)
        runCatching {
            am.getHistoricalProcessExitReasons(context.packageName, 0, 6).forEach { info ->
                val mb = info.pss / 1024
                val detail = info.description?.takeIf { it.isNotBlank() }?.let { " · ${it.take(120)}" }.orEmpty()
                out += "${fmt.format(Date(info.timestamp))} · ${reason(info.reason)}${if (mb > 0) " · $mb MB" else ""}$detail"
            }
        }
        return out
    }

    fun clear(context: Context) {
        File(context.filesDir, CRASH_FILE).delete()
    }

    private fun reason(r: Int): String = when (r) {
        ApplicationExitInfo.REASON_CRASH -> "çöktü (uygulama hatası)"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "çöktü (yerel kütüphane hatası)"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "bellek yetmedi, Android kapattı"
        ApplicationExitInfo.REASON_ANR -> "yanıt vermedi, Android kapattı"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "fazla kaynak kullandı, Android kapattı"
        ApplicationExitInfo.REASON_SIGNALED -> "sistem durdurdu (çoğu zaman bellek için)"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "kullanıcı kapattı / durdurdu"
        ApplicationExitInfo.REASON_USER_STOPPED -> "kullanıcı durdurdu"
        ApplicationExitInfo.REASON_EXIT_SELF -> "kendisi kapandı"
        ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "izin değişti"
        ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "bağlı olduğu süreç kapandı"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "açılamadı"
        ApplicationExitInfo.REASON_FREEZER -> "Android dondurdu"
        io.github.ahmetdurmus1218.jarvis.core.llm.PhoneMemory.REASON_MEMORY_LIMITER -> "Rick'in bellek sınırı doldu, Android kapattı"
        else -> "diğer ($r)"
    }
}
