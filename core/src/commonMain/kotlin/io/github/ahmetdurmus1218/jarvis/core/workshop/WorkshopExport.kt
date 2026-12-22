package io.github.ahmetdurmus1218.jarvis.core.workshop

/**
 * A finished program as an app of its own (v1.23): an APK on the phone, a Windows app on the PC. What
 * goes in is the program as it passed its checks: index.html with its own CSS and JS put inside it and
 * the box's rules (no network: connect-src 'none') written into the page, plus its other files (pictures,
 * sounds). The tests stay out. Python programs are not packed yet (they need the 13 MB runtime).
 */
object WorkshopExport {
    /** Why [p] cannot become an app now, or null. */
    fun problem(p: WorkshopProject): String? = when {
        p.language == CodeLanguage.PYTHON -> "Python programlarından uygulama henüz yapılamıyor; web programı (oyun, hesaplayıcı, sayfa) isteyin."
        p.stage.working -> "Program hâlâ yazılıyor; bitince uygulama yapılabilir."
        p.files.isEmpty() -> "Henüz program yok."
        p.file("index.html") == null -> "Programın açılış sayfası (index.html) yok."
        p.report?.leaves == true -> "Bu program internete çıkmaya çalıştı; uygulama yapılmaz."
        !p.playable -> "Program henüz testlerden geçmedi; kodu Ayrıntılar'da inceleyebilirsin."
        else -> null
    }

    /** The app's files, by path; index.html is the page that opens. */
    fun files(project: WorkshopProject): Map<String, ByteArray> {
        // Programs made before D143 may still lean on Rick's `$`, which an app of its own does not have.
        val p = project.copy(files = FileBlocks.standalone(project.files, project.testFile))
        val index = p.file("index.html")?.text ?: error("no index.html")
        val inlined = WorkshopBox.inline(p, index)
        val used = Regex("data-file=\"([^\"]+)\"").findAll(inlined).map { it.groupValues[1] }.toSet()
        val out = LinkedHashMap<String, ByteArray>()
        out["index.html"] = withRules(inlined).encodeToByteArray()
        for (f in p.programFiles) if (f.path != "index.html" && f.path !in used) out[f.path] = f.text.encodeToByteArray()
        return out
    }

    /** The box's rules as the page's own: no network, nothing loaded from elsewhere. */
    private fun withRules(html: String): String {
        val meta = "<meta charset=\"utf-8\"><meta http-equiv=\"Content-Security-Policy\" content=\"${WorkshopBox.WEB_CSP}\">" +
            (if (Regex("(?i)name\\s*=\\s*[\"']?viewport").containsMatchIn(html)) "" else "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">") +
            "<script>$CLIPBOARD</script>"
        val head = Regex("(?i)<head\\b[^>]*>").find(html)
        if (head != null) return html.substring(0, head.range.last + 1) + meta + html.substring(head.range.last + 1)
        val root = Regex("(?i)<html\\b[^>]*>").find(html)
        if (root != null) return html.substring(0, root.range.last + 1) + "<head>$meta</head>" + html.substring(root.range.last + 1)
        val doctype = Regex("(?i)^\\s*<!doctype[^>]*>").find(html)
        if (doctype != null) return html.substring(0, doctype.range.last + 1) + "<head>$meta</head>" + html.substring(doctype.range.last + 1)
        return "<!doctype html><head>$meta</head>$html"
    }

    /**
     * The same copying the program had in Rick (D138): the app's WebView may refuse the Clipboard API, so a "Kopyala"
     * button falls back to the old copy command instead of doing nothing.
     */
    private const val CLIPBOARD = "(function(){var n=navigator.clipboard;function l(t){try{var a=document.createElement('textarea');" +
        "a.value=t;a.setAttribute('readonly','');a.style.position='fixed';a.style.opacity='0';document.body.appendChild(a);a.select();" +
        "var o=document.execCommand('copy');a.remove();return o;}catch(e){return false;}}var m='';var c={writeText:function(t){m=String(t);" +
        "if(n&&n.writeText)return n.writeText.call(n,m).catch(function(){if(!l(m))throw new Error('Kopyalanamadı');});" +
        "return l(m)?Promise.resolve():Promise.reject(new Error('Kopyalanamadı'));},readText:function(){return n&&n.readText?" +
        "n.readText.call(n).catch(function(){return m;}):Promise.resolve(m);}};try{Object.defineProperty(navigator,'clipboard'," +
        "{value:c,configurable:true});}catch(e){}})();"

    /** A file name for the app from its title: letters, digits, spaces and dashes. */
    fun fileName(title: String): String =
        title.replace(Regex("[^\\p{L}\\p{N} _-]+"), " ").replace(Regex("\\s+"), " ").trim().take(40).trim().ifEmpty { "Rick programı" }
}
