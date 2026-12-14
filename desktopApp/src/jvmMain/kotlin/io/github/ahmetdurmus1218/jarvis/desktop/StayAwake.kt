package io.github.ahmetdurmus1218.jarvis.desktop

/**
 * Keeps Windows from going to sleep while Rick draws a picture or writes a program (D92); the screen
 * may still turn off. There is no JNA here, so a small PowerShell child asks for it with
 * SetThreadExecutionState(ES_CONTINUOUS | ES_SYSTEM_REQUIRED) and holds it while its input stays
 * open: when Rick closes the input or ends, the request ends with it. No network, no admin rights.
 */
object StayAwake {
    private var child: Process? = null

    @Synchronized
    fun set(on: Boolean) {
        if (!System.getProperty("os.name").orEmpty().lowercase().contains("windows")) return
        if (on == (child?.isAlive == true)) return
        if (on) {
            child = runCatching {
                ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass", "-Command", SCRIPT)
                    .redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .start()
            }.getOrNull()
        } else {
            child?.let { p ->
                runCatching { p.outputStream.close() }
                if (!p.waitFor(2, java.util.concurrent.TimeUnit.SECONDS)) p.destroy()
            }
            child = null
        }
    }

    /** Waits on its input; the request is per thread and ends when the process does. */
    internal const val SCRIPT =
        "\$t = Add-Type -Name P -Namespace RickAwake -PassThru -MemberDefinition " +
            "'[DllImport(\"kernel32.dll\")] public static extern uint SetThreadExecutionState(uint f);'; " +
            "[void]\$t::SetThreadExecutionState([uint32]2147483649); " +
            "[void][Console]::In.ReadLine()"
}
