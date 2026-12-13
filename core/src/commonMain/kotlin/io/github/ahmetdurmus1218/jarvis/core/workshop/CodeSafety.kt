package io.github.ahmetdurmus1218.jarvis.core.workshop

/**
 * Reads the code before it runs. The closed box blocks the network anyway (no INTERNET permission on
 * the phone, firewall on the PC, CSP in the page), so a program that tries to go online would simply
 * break: these checks tell the model to keep everything inside the files instead. They also make sure
 * the program has its start file and its tests.
 */
object CodeSafety {
    const val NO_TESTS = "Test dosyası yok"

    private data class Rule(val pattern: Regex, val text: String)

    private val web = listOf(
        Rule(Regex("""\bfetch\s*\("""), "fetch() ile internete çıkmaya çalışıyor; veriyi dosyaların içine koyun"),
        Rule(Regex("""\bXMLHttpRequest\b"""), "XMLHttpRequest ile internete çıkmaya çalışıyor"),
        Rule(Regex("""\bnew\s+WebSocket\b"""), "WebSocket ile internete çıkmaya çalışıyor"),
        Rule(Regex("""\bEventSource\b"""), "EventSource ile internete çıkmaya çalışıyor"),
        Rule(Regex("""\bsendBeacon\b"""), "sendBeacon ile internete veri göndermeye çalışıyor"),
        Rule(Regex("""(?i)<(script|link|img|iframe|audio|video|source)[^>]+(src|href)\s*=\s*["']?\s*(https?:)?//"""),
            "dışarıdan dosya yüklüyor (CDN vb.); kütüphane kullanmadan, her şeyi dosyalara yazın"),
        Rule(Regex("""(?i)@import\s+url\(\s*["']?(https?:)?//"""), "CSS'te dışarıdan dosya yüklüyor"),
        Rule(Regex("""(?i)\bimport\s[^;\n]*from\s*["'](https?:)?//"""), "JavaScript'te dışarıdan modül yüklüyor"),
        Rule(Regex("""(?i)url\(\s*["']?https?://"""), "dışarıdan resim/yazı tipi yüklüyor"),
    )

    private val python = listOf(
        Rule(Regex("""(?m)^\s*(import|from)\s+(requests|urllib3|httpx|aiohttp|socket|http\.client|ftplib|smtplib)\b"""), "internete çıkan bir modül kullanıyor"),
        Rule(Regex("""(?m)^\s*(import|from)\s+urllib(\.request)?\b"""), "urllib ile internete çıkmaya çalışıyor"),
        Rule(Regex("""\bpyodide\.http\b|\bpyfetch\b|from\s+js\s+import\s+fetch"""), "tarayıcı üzerinden internete çıkmaya çalışıyor"),
        Rule(Regex("""\bmicropip\b"""), "micropip internetten paket indirir; yalnız kurulu paketleri kullanın"),
        Rule(Regex("""(?m)^\s*(import|from)\s+subprocess\b|\bos\.system\s*\("""), "başka program çalıştırmaya çalışıyor (kapalı kutuda yok)"),
        Rule(Regex("""\binput\s*\("""), "input() kullanıyor; kapalı kutuda klavyeden okuma yok, değerleri koda yazın"),
    )

    /** What is wrong with [project] before running it; empty when nothing. */
    fun check(project: WorkshopProject): List<String> = buildList {
        val files = project.files
        if (project.file(project.entry) == null) add("${project.entry} yok (program buradan başlar)")
        if (project.file(project.testFile) == null) add("$NO_TESTS (${project.testFile})")
        val rules = if (project.language == CodeLanguage.PYTHON) python else web
        for (f in files) {
            // Comments are code too here: a fetch() in a comment is harmless but rare; keep it simple and strict.
            for (r in rules) if (r.pattern.containsMatchIn(f.text)) add("${f.path}: ${r.text}")
        }
        if (project.language == CodeLanguage.WEB) {
            val index = project.file("index.html")?.text
            if (index != null && !Regex("(?i)<html|<body|<!doctype").containsMatchIn(index)) add("index.html bir HTML sayfası değil")
        }
    }.distinct()
}
