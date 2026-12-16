package io.github.ahmetdurmus1218.jarvis.desktop.workshop

import io.github.ahmetdurmus1218.jarvis.core.workshop.WorkshopExport
import io.github.ahmetdurmus1218.jarvis.core.workshop.WorkshopProject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * A finished workshop program as a Windows app of its own (v1.23), made offline: its files go to
 * %LOCALAPPDATA%\RickVeri\Programlar\<name>, and a shortcut on the desktop and in the Start menu
 * (Rick Programları) opens it in its own window (Edge's app window, which every Windows 10/11 has).
 * Not an MSI: building one needs the WiX toolset, which a user's PC does not have; the shortcut gives
 * the same thing (an icon that opens the program) without installing anything. The page keeps the
 * box's rules: it cannot reach the network (connect-src 'none').
 */
class WindowsAppExporter(private val root: File, private val windows: Boolean = isWindows()) {

    suspend fun export(project: WorkshopProject): String = withContext(Dispatchers.IO) {
        WorkshopExport.problem(project)?.let { return@withContext it }
        val name = WorkshopExport.fileName(project.title)
        val dir = File(root, name)
        write(dir, WorkshopExport.files(project))
        val page = File(dir, "index.html")
        if (!windows) return@withContext "Program kaydedildi: ${page.path}"
        val made = shortcuts(name, page)
        if (made) "Windows uygulaması hazır: masaüstünde ve Başlat menüsünde (Rick Programları) \"$name\". Kendi penceresinde açılır, internete çıkmaz. Dosyaları: ${dir.path}"
        else "Program kaydedildi (${page.path}) ama kısayol yapılamadı; dosyaya çift tıklayarak açabilirsiniz."
    }

    /** The app's files, replacing an older copy of the same program (only that folder is touched). */
    private fun write(dir: File, files: Map<String, ByteArray>) {
        if (dir.isDirectory) dir.deleteRecursively()
        for ((path, bytes) in files) {
            val f = File(dir, path)
            require(f.canonicalPath.startsWith(dir.canonicalPath + File.separator)) { "bad path: $path" }
            f.parentFile.mkdirs()
            f.writeBytes(bytes)
        }
    }

    /** What PowerShell said when the last shortcut failed (for the log and the tests). */
    @Volatile var lastError: String? = null
        private set

    /** Desktop and Start menu shortcuts, made with Windows' own shell object; the paths go in as variables. */
    private fun shortcuts(name: String, page: File): Boolean {
        val edge = listOfNotNull(System.getenv("ProgramFiles(x86)"), System.getenv("ProgramFiles"))
            .map { File(it, "Microsoft\\Edge\\Application\\msedge.exe") }.firstOrNull { it.isFile }
        val url = page.toURI().toASCIIString()
        val (target, args) = if (edge != null) edge.path to "--app=\"$url\"" else page.path to ""
        val icon = System.getProperty("jpackage.app-path")?.takeIf { File(it).isFile } ?: edge?.path ?: ""
        val script = """
            ${'$'}ErrorActionPreference = 'Stop'
            ${'$'}shell = New-Object -ComObject WScript.Shell
            ${'$'}start = Join-Path ([Environment]::GetFolderPath('Programs')) 'Rick Programları'
            New-Item -ItemType Directory -Force -Path ${'$'}start | Out-Null
            foreach (${'$'}dir in @([Environment]::GetFolderPath('Desktop'), ${'$'}start)) {
              # The shell object saves only to paths the system code page can spell ("ı" is not in an English
              # Windows' one): it saves under a plain name, and Move-Item, which takes any letters, puts it in place.
              ${'$'}tmp = Join-Path ([IO.Path]::GetTempPath()) ('rick-' + [guid]::NewGuid().ToString('N') + '.lnk')
              ${'$'}s = ${'$'}shell.CreateShortcut(${'$'}tmp)
              ${'$'}s.TargetPath = ${'$'}env:RICK_APP_TARGET
              ${'$'}s.Arguments = ${'$'}env:RICK_APP_ARGS
              ${'$'}s.WorkingDirectory = ${'$'}env:RICK_APP_DIR
              if (${'$'}env:RICK_APP_ICON) { ${'$'}s.IconLocation = ${'$'}env:RICK_APP_ICON }
              ${'$'}s.Description = 'Rick ile yapılan program'
              ${'$'}s.Save()
              Move-Item -Force -LiteralPath ${'$'}tmp -Destination (Join-Path ${'$'}dir (${'$'}env:RICK_APP_NAME + '.lnk'))
            }
        """.trimIndent()
        return runCatching {
            // -EncodedCommand (UTF-16LE, Base64): no quoting, and "Programları" survives any code page.
            val encoded = java.util.Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
            val pb = ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass", "-EncodedCommand", encoded)
                .redirectErrorStream(true)
            pb.environment().apply {
                put("RICK_APP_NAME", name); put("RICK_APP_TARGET", target); put("RICK_APP_ARGS", args)
                put("RICK_APP_DIR", page.parentFile.path); put("RICK_APP_ICON", icon)
            }
            val p = pb.start()
            val log = p.inputStream.bufferedReader().readText()
            val done = p.waitFor(60, TimeUnit.SECONDS)
            if (!done) p.destroyForcibly()
            if (!done || p.exitValue() != 0) {
                lastError = log.takeLast(600)
                System.err.println("Rick app shortcut failed: $log")
            }
            done && p.exitValue() == 0
        }.getOrDefault(false)
    }

    companion object {
        fun isWindows() = System.getProperty("os.name").orEmpty().startsWith("Windows")
    }
}
