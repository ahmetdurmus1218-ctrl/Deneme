package io.github.ahmetdurmus1218.jarvis.core.pc

/** Picks a file by the words the user remembers of its name. Programs are never opened, whatever they are called. */
object PcFiles {
    /** Only kinds of files that are read or watched. Anything that can run, or carries macros, is not in the list. */
    val OPENABLE: Set<String> = PcFileKind.entries.flatMap { it.extensions }.toSet() + setOf("epub", "log", "json", "xml", "srt", "vtt", "psd", "dwg", "dxf", "ai", "svg", "zip", "rar", "7z", "ics", "stl", "3mf")

    fun openable(name: String): Boolean = name.substringAfterLast('.', "").lowercase() in OPENABLE

    /** What the search found: the best hits, at most [MAX], best first; more than one means "hangisi?". */
    fun pick(words: String, kind: PcFileKind?, newest: Boolean, all: List<PcFile>): List<PcFile> {
        val right = all.filter { f ->
            if (kind == PcFileKind.FOLDER) f.isFolder
            else !f.isFolder && openable(f.name) && (kind == null || f.name.substringAfterLast('.', "").lowercase() in kind.extensions)
        }
        val want = PcNames.fold(words)
        if (want.isEmpty()) return if (newest) listOfNotNull(right.maxByOrNull { it.modified }) else emptyList()
        val scored = right.mapNotNull { f -> score(want, f).takeIf { it >= ENOUGH }?.let { f to it } }
        if (scored.isEmpty()) return emptyList()
        val top = scored.maxOf { it.second }
        val close = scored.filter { top - it.second < 0.06 }.map { it.first }.sortedByDescending { it.modified }
        return if (newest) close.take(1) else close.take(MAX + 1)
    }

    /** Every said word has to be in the name (its endings aside): "vergi beyannamesi" finds "2025_Vergi-Beyanname.pdf". */
    internal fun score(want: String, f: PcFile): Double {
        val name = PcNames.fold((if (f.isFolder) f.name else f.name.substringBeforeLast('.')).replace(Regex("([a-zçğıöşü])([A-ZÇĞİÖŞÜ])"), "$1 $2").replace(Regex("(\\p{L})(\\d)|(\\d)(\\p{L})"), "$1$3 $2$4"))
        if (name.isEmpty()) return 0.0
        if (want == name || want.replace(" ", "") == name.replace(" ", "")) return 1.0
        val n = name.split(' ')
        val w = PcNames.fold(want.replace(Regex("([a-z])(\\d)|(\\d)([a-z])"), "$1$3 $2$4")).split(' ')
        var sum = 0.0
        for (word in w) {
            val best = n.maxOf { part ->
                when {
                    part == word -> 1.0
                    word.length >= 4 && part.length >= 4 && (part.startsWith(word) || word.startsWith(part)) -> 0.92
                    word.length >= 5 && part.length >= 4 && common(word, part) >= 4 && common(word, part) >= word.length - 4 -> 0.85
                    word.length >= 5 && 1.0 - PcNames.distance(word, part).toDouble() / maxOf(word.length, part.length) >= 0.8 -> 0.8
                    else -> 0.0
                }
            }
            if (best == 0.0) return 0.0
            sum += best
        }
        return 0.75 * (sum / w.size) + 0.2 * (w.size.toDouble() / maxOf(n.size, w.size))
    }

    private fun common(a: String, b: String): Int { var i = 0; while (i < a.length && i < b.length && a[i] == b[i]) i++; return i }

    const val ENOUGH = 0.6
    const val MAX = 5
}

/** Whether the program in front is a game: the brain then leaves the graphics card to it. */
object PcGames {
    private val PLACES = listOf(
        "\\steamapps\\common\\", "\\epic games\\", "\\riot games\\", "\\xboxgames\\", "\\ea games\\", "\\origin games\\", "\\ubisoft game launcher\\games\\", "\\ubisoft\\games\\",
        "\\gog galaxy\\games\\", "\\gog games\\", "\\rockstar games\\", "\\battle.net\\games\\", "\\world of warcraft\\", "\\overwatch\\", "\\diablo iv\\", "\\call of duty\\",
        "\\minecraft launcher\\", "\\.minecraft\\", "\\roblox\\versions\\", "\\hoyoplay\\games\\",
    )
    private val NOT_GAMES = listOf("launcher", "wallpaper", "steamwebhelper", "epicwebhelper", "riotclient", "socialclub", "crashhandler", "crashreport", "vrmonitor", "soundpad", "blender")

    fun isGame(path: String?): Boolean {
        val p = path?.replace('/', '\\')?.lowercase() ?: return false
        if (PLACES.none { it in p }) return false
        val file = p.substringAfterLast('\\')
        if (file == "javaw.exe" || file == "minecraft.windows.exe") return true
        return NOT_GAMES.none { it in file || "\\common\\${it}" in p }
    }
}

/** "Bilgisayarın durumu": only what Windows reported; a value it did not give is left out, never guessed. */
object PcStateText {
    fun say(s: PcState, what: Set<PcStateKind>, phone: Boolean = false): String {
        if (phone) return phoneSay(s, what)
        val out = mutableListOf<String>()
        if (PcStateKind.DISK in what) {
            if (s.disks.isEmpty()) out += "Disk bilgisini okuyamadım."
            s.disks.forEach { d ->
                val full = if (d.totalBytes > 0) ((d.totalBytes - d.freeBytes) * 100 / d.totalBytes).toInt() else 0
                out += "${d.name} diskinde ${size(d.freeBytes)} boş yer var (${size(d.totalBytes)} içinde, %$full dolu)." + if (full >= 92) " Yer azalmış." else ""
            }
        }
        if (PcStateKind.MEMORY in what) {
            val used = s.memoryUsed
            val total = s.memoryTotal
            out += if (used == null || total == null || total <= 0) "Bellek bilgisini okuyamadım."
            else "Belleğin ${size(total)} kadarından ${size(used)} kullanılıyor (%${used * 100 / total})." + if (used * 100 / total >= 90) " Neredeyse dolu; açık programlardan birkaçını kapatmak hızlandırır." else ""
        }
        if (PcStateKind.GPU in what) {
            val name = s.gpuName ?: "Ekran kartı"
            val used = s.gpuMemoryUsed
            val total = s.gpuMemoryTotal
            out += when {
                used == null && s.gpuLoad == null -> "Ekran kartının ne kadar kullanıldığını Windows'tan okuyamadım." + (s.gpuName?.let { " Kart: $it." } ?: "")
                else -> name + ":" + listOfNotNull(
                    s.gpuLoad?.let { " %$it meşgul" },
                    used?.let { u -> if (total != null && total > 0) " belleğinin ${size(total)} kadarından ${size(u)} dolu" else " belleğinde ${size(u)} dolu" },
                ).joinToString(",") + "."
            }
        }
        return out.joinToString(" ")
    }

    private fun phoneSay(s: PcState, what: Set<PcStateKind>): String {
        val out = mutableListOf<String>()
        if (PcStateKind.DISK in what) out += s.disks.firstOrNull()?.let { d ->
            val full = if (d.totalBytes > 0) ((d.totalBytes - d.freeBytes) * 100 / d.totalBytes).toInt() else 0
            "Telefonda ${size(d.freeBytes)} boş yer var (%$full dolu)." + if (full >= 92) " Yer azalmış." else ""
        } ?: "Telefonda ne kadar yer kaldığını okuyamadım."
        if (PcStateKind.MEMORY in what) {
            val used = s.memoryUsed; val total = s.memoryTotal
            out += if (used == null || total == null || total <= 0) "Bellek bilgisini okuyamadım." else "Belleğin (RAM) ${size(total)} kadarından ${size(used)} kullanılıyor (%${used * 100 / total})."
        }
        if (PcStateKind.BATTERY in what) out += s.battery?.let { "Şarj %$it" + (if (s.charging == true) ", şarj oluyor." else ".") } ?: "Şarj bilgisini okuyamadım."
        if (what == setOf(PcStateKind.GPU)) out += "Telefonun ekran kartının ne kadar kullanıldığını Android uygulamalara söylemiyor."
        return out.joinToString(" ")
    }

    /** "465 GB", "7,9 GB", "512 MB" (as Windows counts them). */
    fun size(bytes: Long): String {
        val gb = bytes / 1073741824.0
        return when {
            gb >= 100 -> "${kotlin.math.round(gb).toLong()} GB"
            gb >= 1 -> { val t = kotlin.math.round(gb * 10).toLong(); if (t % 10 == 0L) "${t / 10} GB" else "${t / 10},${t % 10} GB" }
            else -> "${bytes / 1048576} MB"
        }
    }
}
