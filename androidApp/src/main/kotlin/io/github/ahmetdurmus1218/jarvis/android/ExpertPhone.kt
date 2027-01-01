package io.github.ahmetdurmus1218.jarvis.android

import android.content.Context
import android.os.PowerManager
import android.util.Log
import io.github.ahmetdurmus1218.jarvis.core.llm.ChipFailure
import io.github.ahmetdurmus1218.jarvis.core.llm.ChipLink
import io.github.ahmetdurmus1218.jarvis.core.llm.ExpertBrain
import io.github.ahmetdurmus1218.jarvis.core.llm.ExpertHost
import io.github.ahmetdurmus1218.jarvis.core.llm.ExpertProgram
import io.github.ahmetdurmus1218.jarvis.core.models.LockedItem
import java.io.File

/**
 * Runs the 26B's program beside Rick (D176): src/main/expert, built with the app. It has no more rights than Rick itself,
 * so no internet either, and it ends when Rick ends, because its input ends then.
 */
class ExpertPhone(
    private val context: Context,
    private val item: LockedItem,
    private val file: File,
    /** The other brain leaves memory first. */
    private val beforeLoad: () -> Unit,
    private val onResident: (Boolean) -> Unit,
) : ExpertHost {
    private val program = ExpertProgram(listOf(File(context.applicationInfo.nativeLibraryDir, ENGINE).path, file.path, "${ExpertBrain.WINDOW}")) { Log.i("Rick26B", it) }
    private val power = context.getSystemService(PowerManager::class.java)

    override fun connect(): ChipLink {
        if (!supported(context)) throw ChipFailure("Bu telefon 26B için uygun değil")
        if (file.length() != item.size) throw ChipFailure("26B dosyası eksik; Ayarlar → Modeller'den dosyayı denetleyin")
        beforeLoad()
        return program.connect()
    }

    override fun stop() = program.stop()
    override fun resident(inMemory: Boolean) = onResident(inMemory)
    override fun heat(): Int = runCatching { power.currentThermalStatus }.getOrDefault(0)

    companion object {
        const val ENGINE = "librick26.so"

        /** The sums are built for these two instructions, which strong phones have since 2022; less memory than 12 GB would mean minutes for a word. */
        fun supported(context: Context): Boolean {
            if (!File(context.applicationInfo.nativeLibraryDir, ENGINE).canExecute()) return false
            val memory = android.app.ActivityManager.MemoryInfo().also { context.getSystemService(android.app.ActivityManager::class.java).getMemoryInfo(it) }
            if (memory.totalMem < 11_000_000_000) return false
            val features = runCatching { File("/proc/cpuinfo").useLines { l -> l.firstOrNull { it.startsWith("Features") } } }.getOrNull().orEmpty().split(' ', '\t')
            return "asimddp" in features && "i8mm" in features
        }
    }
}
