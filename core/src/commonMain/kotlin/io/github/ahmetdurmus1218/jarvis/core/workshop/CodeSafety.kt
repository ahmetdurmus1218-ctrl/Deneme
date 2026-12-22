package io.github.ahmetdurmus1218.jarvis.core.workshop

/**
 * Reads the code before it runs. The closed box blocks the network anyway (no INTERNET permission on
 * the phone, firewall on the PC, CSP in the page), so a program that tries to go online would simply
 * break: these checks tell the model to keep everything inside the files instead. They also make sure
 * the program has its start file and its tests.
 */
object CodeSafety {
    const val NO_TESTS = "Test dosyası yok"
    const val OWN_TOOLS = "Rick'in test araçlarını (test/expect) kendisi yeniden yazıyor; kendi test düzenini yazmayın, Rick'in test() ve expect() araçlarını kullanın"
    const val NO_TEST_CALLS = "Rick'in test() aracını hiç kullanmıyor; her kontrol test('ad', () => { ... }) içinde olmalı, sonucu console ile yazmak sayılmaz"

    /**
     * A web program's own test(), expect(), it(), describe() or assert() at the top level of a file: it would replace
     * Rick's and hide its tests. A local variable inside a function (`const it = list.find(…)`, common in small
     * models' code) replaces nothing, and flagging it sent a working to-do list back for repairs.
     */
    private val ownTools = Regex("""(?m)^(?:function\s+(?:test|it|expect|describe|assert)\s*\(|(?:const|let|var)\s+(?:test|it|expect|describe|assert)\s*=)|(?:^|[^\w.$])window\.(?:test|it|expect|describe|assert)\s*=""")
    /** In the test file any declaration counts, nested too: a test file has no reason to shadow Rick's tools. */
    private val ownToolsInTests = Regex("""(?m)(?:^|[\s;{}(])(?:function\s+(?:test|it|expect|describe|assert)\s*\(|(?:const|let|var)\s+(?:test|it|expect|describe|assert)\s*=|window\.(?:test|it|expect|describe|assert)\s*=)""")
    const val JQUERY = "jQuery yazımı kullanıyor ama jQuery yok (.val(), .on('click', …), .click(fonksiyon), .addClass() çalışmaz); düz JavaScript kullanın: document.getElementById('x'), .value, .textContent, .classList.add(), addEventListener('click', …)"
    const val TEST_HELPERS = "Rick'in test araçlarını (click, type, text, val …) programın içinde kullanıyor; bunlar yalnız testlerde var, program dışarı verilince bozulur. document.getElementById(...) ile yazın"

    const val FAKE_COPY = "\"kopyalandı\" yazıyor ama hiçbir şey kopyalamıyor; metni navigator.clipboard.writeText(metin) ile gerçekten kopyalayın ve mesajı ondan sonra gösterin"
    const val FAKE_DOWNLOAD = "\"indirildi\" yazıyor ama dosya oluşturmuyor; Blob, URL.createObjectURL ve download özellikli bir bağlantıyla gerçekten indirin ya da düğmeyi kaldırın"

    /**
     * A message for something the program never does: a password maker passed all seven tests while its "Kopyala" only
     * wrote "Şifre kopyalandı!" (D143). Tests read the message, so only the code can tell.
     */
    private val claims = listOf(
        Triple(Regex("(?i)kopyaland[ıi]"), Regex("clipboard|execCommand"), FAKE_COPY),
        Triple(Regex("(?i)\\bindirildi"), Regex("createObjectURL|\\bdownload\\b|data:"), FAKE_DOWNLOAD),
    )

    /** jQuery's own words, which plain elements do not have: a page wired with them does nothing. */
    private val jquery = Regex("""\.(?:val|html)\(|\.(?:text)\(\s*[^)\s]|\.on\(\s*["'](?:click|input|change|submit|key\w+)["']|\.(?:click|submit|change|keydown|keyup)\(\s*(?:async\s+)?(?:function\b|\(?[\w\s,]*\)?\s*=>)|\.(?:addClass|removeClass|toggleClass|hasClass|fadeIn|fadeOut|slideUp|slideDown)\(""")
    private val ownWord = Regex("""(?<![.\w])(?:val|html|text|on|click|submit|change|keydown|keyup|addClass|removeClass|toggleClass|hasClass)\s*\([^)]*\)\s*\{|\b(?:val|html|text|on|click|submit|change|keydown|keyup|addClass|removeClass|toggleClass|hasClass)\s*[:=]\s*(?:async\s*)?(?:function|\()""")
    private val helperCall = Regex("""(?<![\w$.])(?:click|type|text|val|key|setChecked)\(\s*["'`][#.]""")
    private val ownHelper = Regex("""(?:function\s+|(?:const|let|var)\s+)(?:click|type|text|val|key|setChecked)\b""")

    private val testCall = Regex("""(?m)(?:^|[^\w.$])(?:test|it)\s*\(\s*["'`]""")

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
        Rule(Regex("""\b(RTCPeerConnection|webkitRTCPeerConnection|RTCDataChannel)\b"""), "WebRTC ile dışarıya bağlanmaya çalışıyor"),
        Rule(Regex("""\bwindow\.open\s*\("""), "yeni pencere açmaya çalışıyor; her şey tek sayfada kalsın"),
        Rule(Regex("""(?i)\b(location(\.href)?\s*=|location\.(assign|replace)\s*\()\s*["'`]?\s*(https?:)?//"""), "başka bir siteye gitmeye çalışıyor"),
        Rule(Regex("""(?i)<(a|form)[^>]+(href|action)\s*=\s*["']?\s*(https?:)?//"""), "dışarıdaki bir siteye bağlantı veriyor"),
        Rule(Regex("""\b(navigator\.serviceWorker|importScripts)\b"""), "kapalı kutuda çalışmayan bir özellik kullanıyor"),
        Rule(Regex("""(?i)<\s*(iframe|frame|object|embed)\b|createElement\s*\(\s*["'`](iframe|frame|object|embed)|\bcontentWindow\b|\bwindow\.frames\b"""),
            "sayfanın içinde başka bir sayfa (iframe) açıyor; kapalı kutuda yasak, dışarıya kapı olabilir"),
    )

    private val python = listOf(
        Rule(Regex("""(?m)^\s*(import|from)\s+(requests|urllib3|httpx|aiohttp|socket|http\.client|ftplib|smtplib)\b"""), "internete çıkan bir modül kullanıyor"),
        Rule(Regex("""(?m)^\s*(import|from)\s+urllib(\.request)?\b"""), "urllib ile internete çıkmaya çalışıyor"),
        Rule(Regex("""\bpyodide\.http\b|\bpyfetch\b|from\s+js\s+import\s+fetch"""), "tarayıcı üzerinden internete çıkmaya çalışıyor"),
        Rule(Regex("""\bmicropip\b"""), "micropip internetten paket indirir; yalnız kurulu paketleri kullanın"),
        Rule(Regex("""(?m)^\s*(import|from)\s+subprocess\b|\bos\.system\s*\("""), "başka program çalıştırmaya çalışıyor (kapalı kutuda yok)"),
        Rule(Regex("""\binput\s*\("""), "input() kullanıyor; kapalı kutuda klavyeden okuma yok, değerleri koda yazın"),
    )

    /**
     * The findings that mean "this code tries to leave the box": such a program is never opened for the user
     * (D90), whatever its tests say. Missing files and input() are ordinary problems, not this.
     */
    fun leaves(findings: List<String>): Boolean = findings.any { f -> outward.any { f.endsWith(it) } }

    private val outward: List<String> by lazy {
        (web + python).map { it.text }.filter { "internet" in it || "dışarı" in it || "başka bir site" in it || "başka program" in it }
    }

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
            for (f in files) {
                if (!(f.path.endsWith(".js") || f.path.endsWith(".html"))) continue
                val rule = if (f.path == project.testFile) ownToolsInTests else ownTools
                if (rule.containsMatchIn(f.text)) add("${f.path}: $OWN_TOOLS")
            }
            FileBlocks.initOnlyInTests(files, project.testFile)?.let { add("app.js: $it yalnız testlerde çağrılıyor; program açılınca hiç başlamaz. Çağrıyı app.js'in son satırına koyun, testlerden çıkarın") }
            // Only the program: Rick's helpers belong to the tests, and jQuery is nowhere (D143).
            val program = project.programFiles.filter { it.path.endsWith(".js") || it.path.endsWith(".html") }
            if (program.none { ownWord.containsMatchIn(it.text) }) program.filter { jquery.containsMatchIn(it.text) }.forEach { add("${it.path}: $JQUERY") }
            for ((says, does, text) in claims) if (program.none { does.containsMatchIn(it.text) }) program.firstOrNull { says.containsMatchIn(it.text) }?.let { add("${it.path}: $text") }
            if (program.none { ownHelper.containsMatchIn(it.text) }) program.filter { helperCall.containsMatchIn(it.text) }.forEach { add("${it.path}: $TEST_HELPERS") }
            project.file(project.testFile)?.text?.let { t -> if (t.isNotBlank() && !testCall.containsMatchIn(t)) add("${project.testFile}: $NO_TEST_CALLS") }
            val index = project.file("index.html")?.text
            if (index != null && !Regex("(?i)<html|<body|<!doctype").containsMatchIn(index)) add("index.html bir HTML sayfası değil")
        }
    }.distinct()
}
