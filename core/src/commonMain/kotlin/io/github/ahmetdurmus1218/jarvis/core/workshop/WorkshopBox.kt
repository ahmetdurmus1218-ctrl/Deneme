package io.github.ahmetdurmus1218.jarvis.core.workshop

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/**
 * The closed box's page (D90): one HTML document that holds the whole program, a small harness that
 * catches its errors and runs its tests, and a strict Content-Security-Policy (no fetch, no outside
 * file, no form, no frame). Platforms load it in a WebView whose network is off as well (the phone app
 * has no INTERNET permission; on the PC the WebView's proxy is a dead port and the firewall holds Rick).
 *
 * Python programs run in Pyodide (CPython in WebAssembly) served by the platform from the bundled
 * runtime under [PYODIDE] next to the page; nothing else is served.
 *
 * The page tells the app what happened through one bridge call per message (a JSON text, see [parse]).
 * Every message carries a nonce the program cannot read (the harness removes its own script element),
 * so a program cannot fake its own test results by accident.
 */
object WorkshopBox {
    /** Part of a failed test's message when it clicked something nobody listens to (see the page's listens()). */
    const val DEAD_CLICK = "ona bağlı bir tıklama işleyicisi yok"

    /** The same for a button that was switched off when the test needed it. */
    const val OFF_CLICK = "kapalı (disabled) olduğu için tıklama hiçbir şey yapmadı"

    enum class Mode { CHECK, USE }

    /** The page's own name and the runtime's folder, both relative to the page. */
    const val PAGE = "run.html"
    const val PYODIDE = "pyodide/"

    /** The runtime files a platform may serve (nothing else; see [mime]). */
    val pyodideFiles = listOf("pyodide.js", "pyodide.mjs", "pyodide.asm.mjs", "pyodide.asm.wasm", "python_stdlib.zip", "pyodide-lock.json")

    fun mime(name: String): String = when (name.substringAfterLast('.')) {
        "html" -> "text/html"
        "js", "mjs" -> "text/javascript"
        "wasm" -> "application/wasm"
        "zip" -> "application/zip"
        "json" -> "application/json"
        else -> "application/octet-stream"
    }

    /** Also sent as a real header by the platforms (a header cannot be removed by the page). */
    /** The check Rick adds after the program's own tests in a web check: every button and the usual keys (D138). */
    const val SMOKE_TEST = "Rick: düğmeler ve tuşlar hatasız çalışıyor"

    const val WEB_CSP = "default-src 'none'; script-src 'unsafe-inline' 'unsafe-eval'; style-src 'unsafe-inline'; " +
        "img-src data: blob:; font-src data:; media-src data: blob:; worker-src blob:; child-src blob:; " +
        "connect-src 'none'; frame-src 'none'; form-action 'none'; base-uri 'none'; manifest-src 'none'"

    const val PYTHON_CSP = "default-src 'none'; script-src 'self' 'unsafe-inline' 'unsafe-eval' 'wasm-unsafe-eval'; " +
        "connect-src 'self'; style-src 'unsafe-inline'; img-src data: blob:; worker-src 'self' blob:; " +
        "frame-src 'none'; form-action 'none'; base-uri 'none'"

    fun csp(language: CodeLanguage) = if (language == CodeLanguage.PYTHON) PYTHON_CSP else WEB_CSP

    /** [only]: in a check, run just the test at this position (a fresh page for it); -1 runs them all. */
    fun page(project: WorkshopProject, mode: Mode, nonce: String, only: Int = -1): String =
        if (project.language == CodeLanguage.PYTHON) python(project, mode, nonce) else web(project, mode, nonce, only)

    // ---- web ----

    private val linkTag = Regex("""(?is)<link\b([^>]*)>""")
    private val hrefAttr = Regex("""(?is)\bhref\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))""")
    private val scriptTag = Regex("""(?is)<script\b([^>]*)\bsrc\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))([^>]*)>\s*</script\s*>""")
    private val headOpen = Regex("""(?i)<head\b[^>]*>""")
    private val htmlOpen = Regex("""(?i)<html\b[^>]*>""")
    private val doctype = Regex("""(?i)^\s*<!doctype[^>]*>""")
    private val bodyClose = Regex("""(?i)</body\s*>""")

    private fun local(project: WorkshopProject, ref: String): CodeFile? {
        val path = ref.trim().removePrefix("./").substringBefore('?').substringBefore('#')
        if (path.isEmpty() || path.contains("//") || path.startsWith("/")) return null
        return project.file(path)
    }

    /** index.html with its local CSS and JS put inside it (the box serves no other file). */
    private val topLevel = Regex("""(?m)^(?:let|const|var)\s+([A-Za-z_$][\w$]*)\s*=""")

    /**
     * A test reads window.appState while the program declared `let appState` at the top: the name is reachable from
     * the tests' script but not as a property of window, so every test failed with "undefined" (gider). For each
     * such name the tests ask for, window gets a property that reads and writes the program's own variable.
     */
    fun bridge(project: WorkshopProject, tests: String): String {
        val code = project.programFiles.filter { it.path.endsWith(".js") }.joinToString("\n") { it.text }
        val names = topLevel.findAll(code).map { it.groupValues[1] }.distinct()
            .filter { tests.contains("window.$it") }.take(8).toList()
        if (names.isEmpty()) return ""
        return "<script>" + names.joinToString("") { n ->
            "try{if(!(\"$n\" in window))Object.defineProperty(window,\"$n\",{configurable:true," +
                "get:function(){try{return $n;}catch(e){return undefined;}},set:function(v){$n=v;}});}catch(e){}"
        } + "</script>"
    }

    fun inline(project: WorkshopProject, html: String): String {
        var out = linkTag.replace(html) { m ->
            val attrs = m.groupValues[1]
            if (!Regex("(?i)\\brel\\s*=\\s*[\"']?stylesheet").containsMatchIn(attrs)) return@replace m.value
            val href = hrefAttr.find(attrs)?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() } ?: return@replace m.value
            val f = local(project, href) ?: return@replace m.value
            "<style data-file=\"${f.path}\">\n" + f.text.replace(Regex("(?i)</style")) { "<\\/style" } + "\n</style>"
        }
        out = scriptTag.replace(out) { m ->
            val src = m.groupValues.subList(2, 5).firstOrNull { it.isNotEmpty() } ?: return@replace m.value
            // Rick adds the tests itself in a check; a page that links them too ran every test twice (or, with no
            // tests.js written yet, failed to load it as if the program were broken), and a program in use (or packed
            // as an app) must not carry them at all.
            if (src.trim().removePrefix("./").substringBefore('?').substringBefore('#') == project.testFile) return@replace ""
            val f = local(project, src) ?: return@replace m.value
            val attrs = (m.groupValues[1] + " " + m.groupValues[5]).trim().replace(Regex("\\s+"), " ")
            "<script${if (attrs.isEmpty()) "" else " $attrs"} data-file=\"${f.path}\">\n" + scriptSafe(f.text) + "\n</script>"
        }
        return out
    }

    /** "</script" inside code would end the tag early; "<\/script" means the same to JavaScript. */
    fun scriptSafe(code: String): String = code.replace(Regex("(?i)</(script)")) { "<\\/" + it.groupValues[1] }.replace("<!--", "<\\!--")

    private fun web(project: WorkshopProject, mode: Mode, nonce: String, only: Int = -1): String {
        val index = project.file("index.html")?.text ?: "<!doctype html><html><head></head><body></body></html>"
        val head = "<meta charset=\"utf-8\">" +
            "<meta http-equiv=\"Content-Security-Policy\" content=\"$WEB_CSP\">" +
            (if (Regex("(?i)name\\s*=\\s*[\"']?viewport").containsMatchIn(index)) "" else "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">") +
            "<script>" + harness(mode, nonce, project.id, only = only, clock = mode == Mode.CHECK) + "</script>"
        var html = inline(project, index)
        fun after(m: MatchResult, add: String) = html.substring(0, m.range.last + 1) + add + html.substring(m.range.last + 1)
        html = headOpen.find(html)?.let { after(it, head) }
            ?: htmlOpen.find(html)?.let { after(it, "<head>$head</head>") }
            ?: doctype.find(html)?.let { after(it, "<head>$head</head>") }
            ?: "<!doctype html><head>$head</head>$html"
        if (mode == Mode.CHECK) {
            val tests = project.file(project.testFile)?.text.orEmpty()
            val block = bridge(project, tests) + "<script data-file=\"${project.testFile}\">\n" + scriptSafe(tests) + "\n</script>"
            html = if (bodyClose.containsMatchIn(html)) {
                val last = bodyClose.findAll(html).last()
                html.substring(0, last.range.first) + block + html.substring(last.range.first)
            } else html + block
        }
        // Browser errors name run.html because JS was inlined. Translate its line back to the file
        // the repair model (and the user in Ayrıntılar) can actually find.
        val scripts = Regex("""(?is)<script\b[^>]*\bdata-file="([^"]+)"[^>]*>\n(.*?)</script\s*>""")
        html = html.replace("\r\n", "\n").replace('\r', '\n')
        val scriptLines = buildJsonArray {
            scripts.findAll(html).forEach { m ->
                val path = m.groupValues[1]
                if (project.file(path) == null) return@forEach
                val body = m.groups[2] ?: return@forEach
                val start = html.take(body.range.first).count { it == '\n' } + 1
                val count = body.value.count { it == '\n' } + 1
                add(buildJsonArray { add(JsonPrimitive(path)); add(JsonPrimitive(start)); add(JsonPrimitive(start + count - 1)) })
            }
        }.toString().replace("<", "\\u003c")
        return html.replaceFirst("var RICK_LINES=[];", "var RICK_LINES=$scriptLines;")
    }

    private fun jsString(s: String) = JsonPrimitive(s).toString().replace("<", "\\u003c")

    /** The harness: errors, console, blocked requests, dialogs, test helpers and the test run. */
    fun harness(mode: Mode, nonce: String, scope: String, only: Int = -1, clock: Boolean = false): String = HARNESS
        .replace("__RICK_MODE__", jsString(mode.name.lowercase()))
        .replace("__RICK_NONCE__", jsString(nonce))
        .replace("__RICK_SCOPE__", jsString(scope))
        .replace("__RICK_ONLY__", only.toString())
        .replace("__RICK_CLOCK__", clock.toString())

    // ---- python ----

    private fun python(project: WorkshopProject, mode: Mode, nonce: String): String {
        val files = buildJsonArray {
            for (f in project.files) {
                if (mode == Mode.USE && f.path == project.testFile) continue
                add(buildJsonObject { put("path", f.path); put("text", f.text) })
            }
        }.toString().replace("</", "<\\/").replace("<!--", "<\\u0021--")
        val title = htmlText(project.title)
        return """<!doctype html><html lang="tr"><head><meta charset="utf-8">
<meta http-equiv="Content-Security-Policy" content="$PYTHON_CSP">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>$title</title>
<script>${harness(mode, nonce, project.id)}</script>
<style>
html,body{margin:0;background:#0E0F11;color:#F5F5F7;font:15px/1.45 ui-monospace,Consolas,"Cascadia Mono",Menlo,monospace}
header{display:flex;align-items:center;gap:12px;padding:12px 16px;border-bottom:1px solid #202125;font-family:system-ui,sans-serif}
header b{flex:1;font-weight:600}
button{background:#EF2D38;color:#fff;border:0;border-radius:10px;padding:10px 16px;font:600 14px system-ui,sans-serif}
#state{color:#9A9BA3;font:13px system-ui,sans-serif}
pre{margin:0;padding:14px 16px;white-space:pre-wrap;word-break:break-word}
.err{color:#FF4D57}
</style></head><body>
<header><b>$title</b><span id="state">Python hazırlanıyor…</span><button id="again" hidden>Tekrar çalıştır</button></header>
<pre id="out"></pre>
<script type="application/json" id="rick-files">$files</script>
<script src="${PYODIDE}pyodide.js"></script>
<script>${PY_DRIVER.replace("__RICK_PY__", jsString(if (mode == Mode.CHECK) PY_CHECK else PY_USE))}</script>
</body></html>"""
    }

    private fun htmlText(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    // ---- messages from the page ----

    sealed interface Message {
        data object Ready : Message
        data object CheckStarted : Message
        data class Error(val text: String) : Message
        data class Report(val report: RunReport) : Message
        /** The box itself could not start (e.g. Python's runtime failed to load). */
        data class Unavailable(val text: String) : Message
    }

    private val json = Json { ignoreUnknownKeys = true }

    /** One bridge message; null when it is not for this run ([nonce]) or not understood. */
    fun parse(text: String, nonce: String): Message? = runCatching {
        var el = json.parseToJsonElement(text)
        // the PC's webview passes callback arguments as a JSON array of JS strings
        if (el is JsonArray) el = json.parseToJsonElement((el[0] as JsonPrimitive).content)
        val o = el as JsonObject
        if (o.str("nonce") != nonce) return null
        when (o.str("type")) {
            "ready" -> Message.Ready
            "check_started" -> Message.CheckStarted
            "error" -> Message.Error(o.str("message").orEmpty().take(MAX_LINE))
            "unavailable" -> Message.Unavailable(o.str("message").orEmpty().take(MAX_LINE))
            "report" -> Message.Report(
                RunReport(
                    errors = o.list("errors").take(MAX_ITEMS).map { it.take(MAX_LINE) },
                    testIssues = o.list("testIssues").take(MAX_ITEMS).map { it.take(MAX_LINE) },
                    tests = (o["tests"] as? JsonArray).orEmpty().take(MAX_TESTS).mapNotNull { t ->
                        val to = t as? JsonObject ?: return@mapNotNull null
                        TestResult(
                            to.str("name").orEmpty().take(200).ifBlank { "Adsız test" },
                            (to["passed"] as? JsonPrimitive)?.booleanOrNull == true,
                            to.str("message").orEmpty().take(MAX_LINE),
                            incompatible = to["incompatible"]?.let { (it as? JsonPrimitive)?.booleanOrNull } == true,
                        )
                    },
                    output = o.str("output").orEmpty().takeLast(MAX_OUTPUT),
                    blocked = o.list("blocked").take(MAX_ITEMS).map { it.take(MAX_LINE) },
                ),
            )
            else -> null
        }
    }.getOrNull()

    private fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.list(k: String) = (this[k] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }

    const val MAX_LINE = 800
    const val MAX_ITEMS = 30
    const val MAX_TESTS = 60
    const val MAX_OUTPUT = 4000

    // The harness runs first in the page, before any of the program's code.
    private val HARNESS = """
(function(){
"use strict";
var MODE=__RICK_MODE__, NONCE=__RICK_NONCE__, SCOPE=__RICK_SCOPE__, ONLY=__RICK_ONLY__, CLOCK=__RICK_CLOCK__;
// The harness's own timers stay real; a web check gives the program a clock that only moves when the
// tests move it (advance/wait), so a game's loop cannot race the tests.
var RT=window.setTimeout.bind(window), RCT=window.clearTimeout.bind(window), realNow=Date.now.bind(Date);
var vnow=0, vq=[], vid=0, rafq=[], vbase=realNow(), pbase=0, vdepth=0;
function vset(fn,ms,args,rep){ var id=++vid, d=Math.max(0,+ms||0); vq.push({id:id,at:vnow+d,fn:fn,args:args,rep:rep?Math.max(1,d):0}); return id; }
function vclear(id){ vq=vq.filter(function(t){ return t.id!==id; }); }
function vcall(f,args){ if(typeof f!=="function") return; try{ f.apply(window,args); }catch(e){ addErr("Zamanlayıcıda hata: "+msg(e)); } }
function advance(ms){
  var end=vnow+Math.max(0,+ms||0), guard=0;
  vdepth++;
  try{
    while(vnow<end&&guard<200000){
      var frame=Math.min(end,(Math.floor(vnow/16)+1)*16);
      for(;;){
        var due=null; for(var i=0;i<vq.length;i++){ if(vq[i].at<=frame&&(!due||vq[i].at<due.at)) due=vq[i]; }
        if(!due||++guard>200000) break;
        if(due.at>vnow) vnow=due.at;
        if(due.rep) due.at+=due.rep; else vclear(due.id);
        vcall(due.fn,due.args);
      }
      vnow=frame;
      if(vnow%16===0){ var fr=rafq; rafq=[]; fr.forEach(function(r){ vcall(r.fn,[pbase+vnow]); }); }
    }
  }finally{ vdepth--; }
  vnow=end;
}
if(CLOCK){
  try{ var P=window.performance; if(P&&P.now){ pbase=P.now(); P.now=function(){ return pbase+vnow; }; } }catch(e){}
  window.setTimeout=function(f,ms){ return vset(f,ms,[].slice.call(arguments,2),false); };
  window.setInterval=function(f,ms){ return vset(f,ms,[].slice.call(arguments,2),true); };
  window.clearTimeout=vclear; window.clearInterval=vclear;
  window.requestAnimationFrame=function(f){ var id=++vid; rafq.push({id:id,fn:f}); return id; };
  window.cancelAnimationFrame=function(id){ rafq=rafq.filter(function(r){ return r.id!==id; }); };
  Date.now=function(){ return vbase+vnow; };
}
var me=document.currentScript; if(me&&me.parentNode) me.parentNode.removeChild(me);
// WebRTC is not covered by the CSP: it is taken out, here and in any frame's window.
["RTCPeerConnection","webkitRTCPeerConnection","RTCDataChannel","RTCSessionDescription","RTCIceCandidate","RTCRtpSender","RTCRtpReceiver"].forEach(function(n){
  try{ Object.defineProperty(window,n,{value:undefined,configurable:false,writable:false}); }catch(e){} });
try{ ["contentWindow","contentDocument"].forEach(function(p){ Object.defineProperty(HTMLIFrameElement.prototype,p,{get:function(){ return null; },configurable:false}); }); }catch(e){}
try{ HTMLIFrameElement.prototype.getSVGDocument=function(){ return null; }; }catch(e){}
var A=window.RickWorkshop, B=window.rickPost, sent=[], pending=[];
function post(o){ o.nonce=NONCE; var s=JSON.stringify(o);
  var a=A||window.RickWorkshop, b=B||window.rickPost;
  if(MODE==="check" && pending.length<64) pending.push(s);
  try {
    if(a&&a.post) a.post(s);
    else if(typeof b==="function") b(s);
    else if(sent.length<64) sent.push(s);
  } catch(e){ if(sent.length<64 && !a && typeof b!=="function") sent.push(s); }
}
Object.defineProperty(window,"__rickSent",{value:function(){ return sent.splice(0); }});
// The platform gets the fresh run token out of band; generated files cannot pull a live run's results.
Object.defineProperty(window,"__rickDrain",{value:function(token){ return token===NONCE ? pending.splice(0) : []; }});
// Storage: a check gets an empty one of its own (tests never touch the user's data); a program in use
// gets its own corner of the real one (programs do not see each other's data).
(function(){
  function make(real,prefix){
    var mem={};
    function k(x){ return prefix+String(x); }
    var api={
      getItem:function(x){ if(!real) return Object.prototype.hasOwnProperty.call(mem,x)?mem[x]:null; var v=real.getItem(k(x)); return v; },
      setItem:function(x,v){ if(!real){ mem[x]=String(v); return; } real.setItem(k(x),String(v)); },
      removeItem:function(x){ if(!real){ delete mem[x]; return; } real.removeItem(k(x)); },
      clear:function(){ if(!real){ mem={}; return; } keys().forEach(function(x){ real.removeItem(k(x)); }); },
      key:function(i){ return keys()[i]===undefined?null:keys()[i]; }
    };
    function keys(){ if(!real) return Object.keys(mem); var out=[]; for(var i=0;i<real.length;i++){ var n=real.key(i); if(n&&n.indexOf(prefix)===0) out.push(n.slice(prefix.length)); } return out; }
    Object.defineProperty(api,"length",{get:function(){ return keys().length; }});
    return api;
  }
  var real=null; try{ real=window.localStorage; }catch(e){}
  var local=MODE==="check"||!real?make(null,""):make(real,"rick:"+SCOPE+":");
  try{ Object.defineProperty(window,"localStorage",{value:local,configurable:false}); }catch(e){}
  try{ Object.defineProperty(window,"sessionStorage",{value:make(null,""),configurable:false}); }catch(e){}
})();
// Copying: programs often have a "Kopyala" button. In a check the box has no real clipboard (the promise of
// navigator.clipboard never settled in headless runs, so a working password maker failed its copy test three
// rounds in a row); a check gets a clipboard of its own, and a program in use falls back to execCommand when the
// WebView refuses the Clipboard API.
(function(){
  var mem="", nav=navigator.clipboard;
  function legacy(t){ try{ var ta=document.createElement("textarea"); ta.value=t; ta.setAttribute("readonly",""); ta.style.position="fixed"; ta.style.opacity="0"; document.body.appendChild(ta); ta.select(); var ok=document.execCommand("copy"); ta.remove(); return ok; }catch(e){ return false; } }
  var cb={
    writeText:function(t){ mem=String(t); if(MODE==="check") return Promise.resolve();
      if(nav&&nav.writeText){ return nav.writeText.call(nav,mem).catch(function(){ if(!legacy(mem)) throw new Error("Kopyalanamadı"); }); }
      return legacy(mem)?Promise.resolve():Promise.reject(new Error("Kopyalanamadı")); },
    readText:function(){ if(MODE!=="check"&&nav&&nav.readText) return nav.readText.call(nav).catch(function(){ return mem; }); return Promise.resolve(mem); }
  };
  try{ Object.defineProperty(navigator,"clipboard",{value:cb,configurable:true}); }catch(e){}
  // Notifications ask for a permission no box can give: answered at once instead of waiting for ever.
  if(MODE==="check"){ try{ window.Notification=function(){}; window.Notification.permission="denied"; window.Notification.requestPermission=function(){ return Promise.resolve("denied"); }; }catch(e){} }
})();
var RICK_LINES=[];
var errors=[], testIssues=[], logs=[], blocked=[], outLen=0, tests=[], checksDone=0;
function str(v){ if(typeof v==="string"||typeof v==="number") return String(v); try{ var j=JSON.stringify(v); return j===undefined?String(v):j; }catch(e){ return String(v); } }
function addErr(m){ m=String(m).slice(0,800); if(errors.indexOf(m)<0&&errors.length<30){ errors.push(m); if(MODE==="use") post({type:"error",message:m}); } }
function addTestIssue(m){ m=String(m).slice(0,800); if(testIssues.indexOf(m)<0&&testIssues.length<30) testIssues.push(m); }
function log(s){ if(outLen>8000) return; s=String(s); outLen+=s.length+1; logs.push(s); }
window.addEventListener("error",function(e){
  var t=e.target;
  if(t&&t!==window&&t.getAttribute){ addErr("Dosya yüklenemedi: "+(t.getAttribute("src")||t.getAttribute("href")||t.tagName)); return; }
  var m=e.message||"Hata"; if(e.error&&e.error.name&&m.indexOf(e.error.name)<0) m=e.error.name+": "+m;
  var line=e.lineno||0, col=e.colno||0;
  if(line){
    var item=RICK_LINES.find(function(r){ return line>=r[1]&&line<=r[2]; });
    m=(item?item[0]+":"+(line-item[1]+1):"run.html:"+line)+(col?":"+col:"")+": "+m;
    if(MODE==="check"&&item&&item[0]==="tests.js"){ addTestIssue(m); return; }
  }
  addErr(m);
},true);
window.addEventListener("unhandledrejection",function(e){ var r=e.reason; addErr("Yakalanmamış hata (async): "+(r&&r.message||str(r))); });
document.addEventListener("securitypolicyviolation",function(e){
  // A file of the program's own that does not exist (a script tag for a file it never wrote) is blocked as well,
  // because the box serves only the page: that is a missing file, not the program trying to go online.
  var u=String(e.blockedURI||"");
  // The page's own error event already says "Dosya yüklenemedi: <file>" for it.
  if(u&&location.origin&&location.origin!=="null"&&u.indexOf(location.origin+"/")===0) return;
  var m=(e.blockedURI||"?")+" ("+(e.effectiveDirective||e.violatedDirective)+")";
  if(blocked.indexOf(m)<0&&blocked.length<20) blocked.push(m);
});
["log","info","warn","error","debug"].forEach(function(k){
  var o=console[k];
  console[k]=function(){ var s=[].map.call(arguments,str).join(" "); if(k==="error") addErr(s); else log(s); try{ o.apply(console,arguments); }catch(e){} };
});
function toast(s){
  if(MODE!=="use"||!document.body) return;
  var d=document.createElement("div"); d.textContent=String(s);
  d.style.cssText="position:fixed;left:50%;bottom:24px;transform:translateX(-50%);max-width:86%;background:#202125;color:#F5F5F7;padding:12px 16px;border-radius:12px;font:15px system-ui,sans-serif;z-index:2147483647;box-shadow:0 8px 30px #0008";
  document.body.appendChild(d); RT(function(){ d.remove(); },3500);
}
window.alert=function(m){ log("alert: "+str(m)); toast(m); };
window.confirm=function(m){ log("confirm: "+str(m)); return true; };
window.prompt=function(m,d){ log("prompt: "+str(m)); return d===undefined?"":String(d); };
function fail(m){ var e=new Error(m); e.rick=true; throw e; }
// Where a test stopped, with that line: "yanlış değer bekleniyordu, gelen true" alone did not say which of a countdown
// test's four checks had failed, and four repair rounds changed the wrong place (D143).
function at(e){ try{
  var st=String(e&&e.stack||""), re=/:(\d+):\d+\)?\s*$/gm, f;
  while((f=re.exec(st))){ var n=+f[1], r=RICK_LINES.find(function(r){ return n>=r[1]&&n<=r[2]; }); if(!r) continue;
    var sc=[].find.call(document.querySelectorAll("script[data-file]"),function(x){ return x.getAttribute("data-file")===r[0]; });
    var code=sc?(sc.textContent.split("\n")[n-r[1]+1]||"").trim():"";
    return " ("+r[0]+":"+(n-r[1]+1)+(code?": "+code.slice(0,160):"")+")"; }
}catch(x){} return ""; }
function show(v){ return v===""?"\"\"":str(v); }
var lastText=null;
var contractErrors=new WeakSet();
function incompatible(m){ var e=new Error(m); contractErrors.add(e); throw e; }
function isIncompatible(e){ return !!e&&(typeof e==="object"||typeof e==="function")&&contractErrors.has(e); }
function finitePair(a,b){ if(!Number.isFinite(a)||!Number.isFinite(b)) incompatible("Sayı karşılaştırması iki sonlu sayı ister; gelen "+show(a)+" ("+typeof a+"), beklenen "+show(b)+" ("+typeof b+")."); }
function visible(e){
  if(!e||e.nodeType!==1||!document.contains(e)||!e.getClientRects().length) return false;
  for(var p=e;p&&p.nodeType===1;p=p.parentElement){ if(getComputedStyle(p).opacity==="0") return false; }
  return getComputedStyle(e).visibility==="visible";
}
function fold(s){ return String(s).toLocaleLowerCase("tr").replace(/\s+/g," ").trim(); }
function check(a,neg){
  // An empty text read from the page usually means the app never writes to that element; say which one, so the fix
  // looks at the code that should fill it instead of rewriting the test.
  var hint=(a===""&&lastText&&lastText.v==="")?" — \""+lastText.s+"\" öğesinin metni boş; uygulama bu öğeye hiç yazmıyor olabilir":"";
  function t(ok,m){ checksDone++; if(ok===!!neg) fail((neg?"değil bekleniyordu: ":"")+m+hint); }
  var x={
    toBe:function(b){ t(Object.is(a,b),"beklenen "+show(b)+", gelen "+show(a)); },
    toEqual:function(b){ t(Object.is(a,b)||(a!=null&&b!=null&&typeof a==="object"&&typeof b==="object"&&show(a)===show(b)),"beklenen "+show(b)+", gelen "+show(a)); },
    toBeTruthy:function(){ t(!!a,"doğru değer bekleniyordu, gelen "+show(a)); },
    toBeFalsy:function(){ t(!a,"yanlış değer bekleniyordu, gelen "+show(a)); },
    toBeDefined:function(){ t(a!==undefined,"tanımlı değil"); },
    toBeUndefined:function(){ t(a===undefined,"tanımsız bekleniyordu, gelen "+show(a)); },
    toBeNull:function(){ t(a===null,"null bekleniyordu, gelen "+show(a)); },
    // On text, upper/lower case and spacing do not decide whether a message is there: a test looking for "en az bir
    // karakter" failed three repair rounds against a page that said "En az bir karakter".
    toContain:function(b){ if(typeof a==="string"&&typeof b==="string"){ var na=fold(a), nb=fold(b); t(na.indexOf(nb)>=0,show(a)+" içinde "+show(b)+" yok"); return; } t(a!=null&&a.indexOf(b)>=0,show(a)+" içinde "+show(b)+" yok"); },
    toHaveClass:function(n){
      if(typeof n!=="string"||!n.trim()) incompatible("toHaveClass boş olmayan sınıf adı ister; örnek: expect($('#oyun')).toHaveClass('hazir').");
      if(a==null) fail("Sınıf kontrolünde öğe bulunamadı");
      if(!a.classList||typeof a.classList.contains!=="function") incompatible("toHaveClass bir HTML öğesi ister; öğeyi seçmek için Rick’in $() aracı kullanılabilir.");
      t(n.trim().split(/\s+/).every(function(word){return a.classList.contains(word);}),"öğede sınıf bulunamadı: "+show(n));
    },
    toBeFinite:function(){ t(Number.isFinite(a),"sonlu sayı bekleniyordu, gelen "+show(a)+" ("+typeof a+")"); },
    // expect($('#liste')).toHaveLength(1): one element has no length; six rounds went by with "gelen undefined" (D143).
    toHaveLength:function(n){ if(a&&a.nodeType===1&&a.length===undefined) incompatible(ONE+" Saymak için: expect($$('#liste li')).toHaveLength("+n+")."); t(a!=null&&a.length===n,"uzunluk "+n+" bekleniyordu, gelen "+(a&&a.length)); },
    toBeGreaterThan:function(n){ finitePair(a,n); t(a>n,show(a)+" > "+n+" değil"); },
    toBeGreaterThanOrEqual:function(n){ finitePair(a,n); t(a>=n,show(a)+" >= "+n+" değil"); },
    toBeLessThan:function(n){ finitePair(a,n); t(a<n,show(a)+" < "+n+" değil"); },
    toBeLessThanOrEqual:function(n){ finitePair(a,n); t(a<=n,show(a)+" <= "+n+" değil"); },
    toBeCloseTo:function(n,d){ finitePair(a,n); if(d!==undefined&&(!Number.isInteger(d)||d<0||d>15)) incompatible("toBeCloseTo hassasiyeti 0 ile 15 arasında bir tamsayı olmalı."); var p=Math.pow(10,-(d===undefined?2:d))/2; t(Math.abs(a-n)<p,show(a)+" ≈ "+n+" değil"); },
    toMatch:function(r){ t(new RegExp(r).test(String(a)),show(a)+" "+r+" ile eşleşmiyor"); },
    toThrow:function(){ if(typeof a!=="function") incompatible("toThrow bir fonksiyon ister: expect(() => islem()).toThrow()."); var th=false; try{ a(); }catch(e){ th=true; } t(th,"hata fırlatmadı"); },
    // Names models know from other test libraries; each means exactly one of the checks above.
    toBeTrue:function(){ t(a===true,"true bekleniyordu, gelen "+show(a)); },
    toBeFalse:function(){ t(a===false,"false bekleniyordu, gelen "+show(a)); },
    toBeNaN:function(){ t(typeof a==="number"&&isNaN(a),"NaN bekleniyordu, gelen "+show(a)); },
    toStrictEqual:function(b){ return x.toEqual(b); },
    toBeInstanceOf:function(c){ t(typeof c==="function"&&a instanceof c,show(a)+" beklenen türde değil"); },
    toHaveProperty:function(k){ t(a!=null&&Object.prototype.hasOwnProperty.call(Object(a),k),"özellik yok: "+show(k)); },
    toBeEmpty:function(){ t(a!=null&&(a.nodeType===1?!a.textContent.trim()&&!a.children.length:(a.length===undefined?Object.keys(Object(a)).length:a.length)===0),"boş bekleniyordu, gelen "+show(a)); },
    toBeOneOf:function(l){ if(!l||typeof l.indexOf!=="function") incompatible("toBeOneOf bir liste ister: expect(x).toBeOneOf(['a','b'])."); t(l.indexOf(a)>=0,show(a)+" listede yok: "+show(l)); },
    // The page's elements, as other test libraries ask for them (E4B lost a repair round to toBeDisabled, D143).
    toBeDisabled:function(){ var e=node("toBeDisabled"); t(e.matches(":disabled"),"öğe kapalı (disabled) değil"); },
    toBeEnabled:function(){ var e=node("toBeEnabled"); t(!e.matches(":disabled"),"öğe kapalı (disabled)"); },
    toBeChecked:function(){ var e=node("toBeChecked"); t(!!e.checked,"kutu işaretli değil"); },
    toBeVisible:function(){ t(visible(a),"öğe ekranda görünmüyor"); },
    toBeHidden:function(){ t(!visible(a),"öğe ekranda görünüyor"); },
    toBeInTheDocument:function(){ t(!!a&&a.nodeType===1&&document.contains(a),"öğe sayfada yok"); },
    toHaveFocus:function(){ var e=node("toHaveFocus"); t(document.activeElement===e,"öğe seçili (odakta) değil"); },
    toHaveValue:function(v){ var e=node("toHaveValue"); var g=e.type==="number"&&typeof v==="number"?Number(e.value):e.value; t(Object.is(g,typeof v==="number"&&e.type!=="number"?String(v):v),"beklenen değer "+show(v)+", gelen "+show(e.value)); },
    toHaveAttribute:function(n,v){ var e=node("toHaveAttribute"); t(e.hasAttribute(n)&&(arguments.length<2||e.getAttribute(n)===String(v)),"öznitelik beklenen gibi değil: "+show(n)+" = "+show(e.getAttribute(n))); },
    toHaveTextContent:function(v){ var e=node("toHaveTextContent"), g=String(/^(INPUT|TEXTAREA)$/.test(e.tagName)?shown(e):e.textContent).replace(/\s+/g," ").trim(); t(v instanceof RegExp?v.test(g):fold(g).indexOf(fold(v))>=0,show(g)+" içinde "+show(v)+" yok"); },
    toHaveText:function(v){ return x.toHaveTextContent(v); },
    toContainText:function(v){ return x.toHaveTextContent(v); }
  };
  function node(n){
    if(a==null) fail("Öğe bulunamadı ("+n+")");
    if(a.nodeType!==1) incompatible(n+" bir HTML öğesi ister; örnek: expect($('#dugme'))."+n+"().");
    return a;
  }
  if(!neg) x.not=check(a,true);
  return new Proxy(x,{get:function(o,k){
    if(k in o) return o[k];
    if(typeof k!=="string"||k==="then") return undefined;
    return function(){ incompatible("Rick bu test aracını desteklemiyor: "+k+". Listelenen expect() araçlarından biriyle aynı davranışı kontrol edin."); };
  }});
}
// A bare id ("player-score" for "#player-score") is a common slip; it is looked up as an id when no tag of that name exists.
function find(s){ if(typeof s!=="string") return s&&s.nodeType===1?s:null; var e=null; try{ e=document.querySelector(s); }catch(x){} if(!e&&/^[A-Za-z][\w-]*$/.test(s)) e=document.getElementById(s); return e; }
function el(s){ var e=find(s); if(!e) fail("Öğe bulunamadı: "+s); return e; }
// In a check, the test tools cannot be replaced by the program: a home-made expect() would hide Rick's
// (and its matchers) and its "tests" would never be counted.
var LOCKED=["test","it","describe","expect","assert"];
function def(n,f){
  if(MODE==="check"&&LOCKED.indexOf(n)>=0){ try{ Object.defineProperty(window,n,{value:f,writable:false,configurable:false,enumerable:true}); return; }catch(e){} }
  window[n]=f;
}
function register(n,f){
  if(typeof n!=="string"||!n.trim()){ addTestIssue("test(ad, fonksiyon) boş olmayan bir ad ister."); return; }
  tests.push({name:n,fn:f});
}
def("test",register);
def("it",register);
def("describe",function(n,f){ try{ if(typeof f!=="function") incompatible("describe(ad, fonksiyon) bir fonksiyon ister."); f(); }catch(e){ addTestIssue("describe("+n+"): "+msg(e)); } });
def("expect",function(a){ if(pend&&a===pend.has) pend=null; return check(a,false); });
def("assert",function(c,m){ checksDone++; if(!c) fail(m||"assert tutmadı"); });
// A matcher called on the value itself, without expect(): window.app.bullets.toHaveLength(1) (12B, a space game; the
// "expect() eksik" hint did not help it in the fix rounds). In a check every value answers the matchers as expect() would.
if(MODE==="check"){ try{ Object.keys(check(0,true)).forEach(function(k){
  if(k==="not"||k in Object.prototype) return;
  Object.defineProperty(Object.prototype,k,{configurable:true,writable:true,enumerable:false,value:function(){ var c=check(this,false); return c[k].apply(c,arguments); }});
}); }catch(e){} }
// A model often writes $(document.body).querySelectorAll(...): an element passes through instead of throwing.
def("$",function(s){ return find(s); });
// $('#panel').toHaveClass('open') without expect(): Gemma 4 12B wrote it in three suites and lost every repair round to
// it. Alone it means expect($('#panel')).toHaveClass('open'); but 12B also wrote
// expect($('#over').toHaveClass('hidden')).toBeFalsy(), reading it as "has the class?". So it answers true/false, and
// an answer that no expect() took is checked when the test ends.
// $('#over').not.toHaveClass('hidden') the same way, the other way round.
var pend=null;
function hasClass(e,n){ return typeof n==="string"&&!!n.trim()&&n.trim().split(/\s+/).every(function(w){ return e.classList.contains(w); }); }
if(MODE==="check"){ try{
  Object.defineProperty(Element.prototype,"toHaveClass",{configurable:true,writable:true,enumerable:false,value:function(n){
    var has=hasClass(this,n); pend={n:n,has:has,neg:false}; return has; }});
  Object.defineProperty(Element.prototype,"not",{configurable:true,enumerable:false,get:function(){ var e=this; return {toHaveClass:function(n){
    var r=!hasClass(e,n); pend={n:n,has:r,neg:true}; return r; }}; }});
  // el.classList.toContain('hidden') (12B, a snake game) is read the same way.
  Object.defineProperty(DOMTokenList.prototype,"toContain",{configurable:true,writable:true,enumerable:false,value:function(n){
    var has=typeof n==="string"&&this.contains(n); pend={n:n,has:has,neg:false}; return has; }});
}catch(e){} }
def("$$",function(s){ return [].slice.call(document.querySelectorAll(s)); });
// A button nobody listens to: the snake's init() was written and never called, and six repair rounds went by with
// only "gelen false" to go on (D143). The failed test then says what the click met.
var deadClick=null, offClick=null;
function listens(e){ if(/^(A|LABEL|SUMMARY|SELECT|OPTION)$/.test(e.tagName)||(e.tagName==="INPUT"&&/^(checkbox|radio|file|color)$/.test(e.type))||(e.form&&/^(submit|reset)$/.test(e.type))) return true;
  for(var p=e;p;p=p.parentNode){ if((clicks.get(p)||[]).length||p.onclick||p.onmousedown||p.onpointerdown||p.ontouchstart) return true; }
  return !!((clicks.get(window)||[]).length||window.onclick); }
def("click",function(s){ var e=el(s); if(MODE==="check"){ if(e.matches(":disabled")) offClick=offClick||String(s); else if(!deadClick&&!listens(e)) deadClick=String(s); } e.click(); });
def("type",function(s,v){
  var e=el(s); if(e.focus) e.focus();
  var d=Object.getOwnPropertyDescriptor(Object.getPrototypeOf(e),"value");
  if(d&&d.set) d.set.call(e,String(v)); else e.value=String(v);
  e.dispatchEvent(new Event("input",{bubbles:true})); e.dispatchEvent(new Event("change",{bubbles:true}));
});
def("key",function(s,k){ var e=el(s); ["keydown","keypress","keyup"].forEach(function(t){ e.dispatchEvent(new KeyboardEvent(t,{key:k,code:k,bubbles:true,cancelable:true})); }); });
def("wait",function(ms){ if(CLOCK) advance(ms||0); return new Promise(function(r){ RT(r,CLOCK?0:(ms||0)); }); });
if(CLOCK) def("advance",function(ms){ advance(ms); });
// What stands in an input is its value: text('#sifre') read "" from a password maker that worked, and six repair rounds
// looked for a fault that was not there (D143).
function shown(e){ return /^(INPUT|TEXTAREA|SELECT|OUTPUT)$/.test(e.tagName)&&e.value!==undefined&&!/^(checkbox|radio|file)$/.test(e.type)?(e.tagName==="SELECT"&&e.selectedOptions&&e.selectedOptions[0]?e.selectedOptions[0].text:e.value):(e.innerText!==undefined?e.innerText:e.textContent); }
def("text",function(s){ var v=String(shown(el(s))).trim(); lastText={s:String(s),v:v}; return v; });
// val() on an element with no value (12B read a snake's score from a <span> with it, three rounds): its text.
def("val",function(s){ var e=el(s); return e.value!==undefined?e.value:String(e.innerText!==undefined?e.innerText:e.textContent).trim(); });
// Checkboxes: a click toggles, so a test that does not know the start state got the opposite (password generator).
def("setChecked",function(s,on){ var e=el(s); if(!!e.checked!==!!on){ e.checked=!!on; e.dispatchEvent(new Event("input",{bubbles:true})); e.dispatchEvent(new Event("change",{bubbles:true})); } });
// "$(...).toHaveClass is not a function": a matcher called on the value itself, without expect() (12B, twice).
var ONE="$('…') tek bir öğe verir, liste değildir.";
function msg(e){ var m=e&&e.message?String(e.message):str(e); if(/\$\(\.\.\.\)\.(first|last|nth|eq|each|forEach|map|filter) is not a function/.test(m)) return m+" — "+ONE+" Birincisi için: $$('#liste li')[0]"; var k=/\.(to[A-Z]\w*) is not a function/.exec(m); if(k) return m+" — expect() eksik: expect(değer)."+k[1]+"(...) biçiminde yazılmalı"; var w=/window\.(app|game)\.(\w+) is not a function/.exec(m); if(w){ var o=window[w[1]]; if(typeof window[w[2]]==="function") return m+" — program "+w[2]+"() fonksiyonunu window."+w[1]+" üzerinde değil, tek başına tanımlıyor; testte "+w[2]+"() olarak çağrılmalı ya da programda window."+w[1]+"."+w[2]+" = "+w[2]+" eklenmeli"; return m+" — program window."+w[1]+" üzerinde "+w[2]+"() tanımlamıyor"+(o&&typeof o==="object"?" (var olanlar: "+Object.keys(o).filter(function(n){ return typeof o[n]==="function"; }).slice(0,12).join(", ")+")":""); } var u=/^(\w+) is not defined$/.exec(m); if(u){ var hit=["app","game"].filter(function(o){ return window[o]&&typeof window[o][u[1]]==="function"; })[0]; if(hit) return m+" — program bunu window."+hit+"."+u[1]+"() olarak sunuyor; testte öyle çağrılmalı"; } return m; }
// Rick's own check (not the model's): press every button and the usual game keys, let the clock run, and see
// that nothing breaks. It runs last, so the program's own tests see a fresh page.
var SMOKE="Rick: düğmeler ve tuşlar hatasız çalışıyor";
// A button that reloads or leaves the page (a "play again" that calls location.reload()) works for its user, but
// pressed in a check it throws the check away. Such buttons are left out of the smoke check.
var clicks=new WeakMap();
if(MODE==="check"){ try{ var AEL=EventTarget.prototype.addEventListener; EventTarget.prototype.addEventListener=function(ty,fn){
  try{ if(/^(click|mousedown|mouseup|pointerdown|pointerup|touchstart|touchend)$/.test(ty)&&fn){ var l=clicks.get(this)||[]; l.push(fn); clicks.set(this,l); } }catch(e){}
  return AEL.apply(this,arguments); }; }catch(e){} }
function leaves(b){ var fs=(clicks.get(b)||[]).concat([b.onclick,b.onmousedown,b.onmouseup,b.onpointerdown,b.onpointerup,b.ontouchstart,b.ontouchend]);
  return fs.some(function(f){ try{ return !!f&&/location\s*(\.\s*(reload|assign|replace|href)\b|=[^=])|history\s*\.\s*(go|back)\b/.test(String(typeof f==="function"?f:f.handleEvent)); }catch(e){ return false; } }); }
function smoke(){
  var before=errors.length, n=0;
  var stop=function(e){ e.preventDefault(); };
  window.addEventListener("submit",stop);
  try{
    [].slice.call(document.querySelectorAll("button,input[type=button],input[type=submit],[role=button]")).forEach(function(b){
      if(n>=25||b.disabled) return;
      if(leaves(b)){ log("Rick: sayfayı yeniden yükleyen düğme denenmedi ("+String(b.id||b.textContent||"").trim().slice(0,30)+")"); return; }
      n++;
      try{ b.click(); }catch(e){ addErr("Düğmeye basınca hata ("+String(b.id||b.textContent||"").trim().slice(0,30)+"): "+msg(e)); }
      if(CLOCK) advance(120);
    });
    ["ArrowUp","ArrowRight","ArrowDown","ArrowLeft"," ","Enter"].forEach(function(k){
      ["keydown","keyup"].forEach(function(ty){ try{ document.dispatchEvent(new KeyboardEvent(ty,{key:k,code:k===" "?"Space":k,bubbles:true,cancelable:true})); }catch(e){ addErr("Tuşa basınca hata ("+k+"): "+msg(e)); } });
      if(CLOCK) advance(120);
    });
    if(CLOCK) advance(2000);
  } finally { window.removeEventListener("submit",stop); }
  assert(errors.length===before,"Düğmelere ya da tuşlara basınca hata çıktı: "+errors.slice(before).join(" | "));
}
function run(){
  if(tests.length&&!tests.some(function(x){ return x.name===SMOKE; })) tests.push({name:SMOKE,fn:smoke});
  post({type:"check_started"});
  var res=[], i=0, t0=realNow();
  if(ONLY>=0){ var pick=tests[ONLY]; tests=pick?[pick]:[]; }
  var sentReport=false, cur=null;
  function done(){ if(sentReport) return; sentReport=true; post({type:"report",errors:errors,testIssues:testIssues,tests:res,output:logs.join("\n").slice(-4000),blocked:blocked}); }
  // A test that reloads the page or leaves it would end the check with no report: say what happened instead.
  window.addEventListener("pagehide",leave); window.addEventListener("beforeunload",leave);
  function leave(){ if(sentReport) return;
    if(cur) res.push({name:cur.name,passed:false,message:"Sayfa bu test sırasında yeniden yüklendi ya da başka sayfaya gitti (location.reload/href). Oyunu ya da formu baştan başlatmak için sayfayı yenileme; durumu sıfırlayan bir fonksiyon yaz ve onu çağır."});
    for(;i<tests.length;i++) res.push({name:tests[i].name,passed:false,message:"Sıra gelmedi (sayfa yeniden yüklendi)"});
    done(); }
  function next(){
    if(i>=tests.length) return done();
    if(realNow()-t0>40000){ for(;i<tests.length;i++) res.push({name:tests[i].name,passed:false,message:"Sıra gelmedi (süre doldu)"}); return done(); }
    var t=tests[i++], fin=false, tm, pump, c0=checksDone; lastText=null; deadClick=null; offClick=null; cur=t; pend=null;
    function end(ok,m,c){ if(fin) return; fin=true;
      if(pend){ var pd=pend; pend=null; checksDone++; if(ok&&!pd.has){ ok=false; m=pd.neg?"değil bekleniyordu: öğede sınıf var: "+show(pd.n):"öğede sınıf bulunamadı: "+show(pd.n); } }
      // A test that checks nothing proves nothing: an emptied test must not count as passed.
      if(ok&&checksDone===c0){ ok=false; m="Test hiçbir şeyi kontrol etmedi: içinde en az bir expect() ya da assert() olmalı"; c=true; }
      // A button switched off while it is needed looked like "beklenen tas, gelen null" to the brain (D143).
      if(!ok&&offClick) m=(m||"")+" — \""+offClick+"\" düğmesi o anda kapalı (disabled) olduğu için tıklama hiçbir şey yapmadı: düğmeyi kapatan koşul yanlış ya da ters olabilir";
      if(!ok&&deadClick) m=(m||"")+" — \""+deadClick+"\" öğesine tıklandı ama ona bağlı bir tıklama işleyicisi yok: addEventListener hiç çalışmıyor olabilir (kurulum fonksiyonu, örneğin init(), app.js'in sonunda çağrılmalı)";
      RCT(tm); RCT(pump); res.push({name:t.name,passed:ok,message:m||"",incompatible:!!c}); cur=null; RT(next,0); }
    tm=RT(function(){ end(false,"Süre doldu (5 sn)"); },5000);
    try{ if(typeof t.fn!=="function") incompatible("test(ad, fonksiyon) bir fonksiyon ister; örnek: test('Başlar', () => { ... })."); var r=t.fn();
      if(r&&typeof r.then==="function"){
        // A test awaiting the program's own timers: its clock runs on (faster than real time) until the test ends.
        if(CLOCK){ (function tick(){ if(fin) return; if(!vdepth) advance(25); pump=RT(tick,5); })(); }
        r.then(function(){ end(true); },function(e){ end(false,msg(e)+at(e),isIncompatible(e)); });
      } else end(true); }
    catch(e){ end(false,msg(e)+at(e),isIncompatible(e)); }
  }
  next();
}
Object.defineProperty(window,"__rickPython",{value:{
  done:function(r){ r.errors=errors.concat(r.errors||[]); r.blocked=blocked; post(r); },
  unavailable:function(m){ post({type:"unavailable",message:String(m)}); },
  error:addErr, log:log, mode:MODE
}});
if(MODE==="check") post({type:"ready"});
window.addEventListener("load",function(){
  if(document.getElementById("rick-files")) return;
  if(MODE==="check"){ if(CLOCK) advance(300); RT(run,CLOCK?0:300); } else post({type:"ready"});
});
})();
""".trimIndent()

    // Python: load the runtime, write the files, run main.py (and the tests when checking).
    private val PY_DRIVER = """
(async function(){
var H=window.__rickPython, out=document.getElementById("out"), state=document.getElementById("state"), again=document.getElementById("again");
function put(s,c){ var sp=document.createElement("span"); if(c) sp.className=c; sp.textContent=s+"\n"; out.appendChild(sp); H.log(s); }
again.onclick=function(){ location.reload(); };
var py;
try{
  py=await loadPyodide({indexURL:new URL("${PYODIDE}",location.href).href,stdout:function(s){ put(s); },stderr:function(s){ put(s,"err"); }});
}catch(e){ state.textContent="Python başlatılamadı"; put(String(e&&e.message||e),"err"); H.unavailable(e&&e.message||e); return; }
try{
  var files=JSON.parse(document.getElementById("rick-files").textContent);
  files.forEach(function(f){
    var p="/home/pyodide/"+f.path, parts=p.split("/"), d="";
    for(var i=1;i<parts.length-1;i++){ d+="/"+parts[i]; try{ py.FS.mkdir(d); }catch(e){} }
    py.FS.writeFile(p,f.text);
  });
  state.textContent="Çalışıyor…";
  await new Promise(function(r){ setTimeout(r,30); });
  var res=JSON.parse(py.runPython(__RICK_PY__));
  state.textContent=res.errors.length?"Hata verdi":"Bitti";
  res.errors.forEach(function(e){ put(e,"err"); });
  if(H.mode==="check") H.done({type:"report",errors:res.errors,tests:res.tests,output:out.textContent.slice(-4000)});
  else { again.hidden=false; res.errors.forEach(H.error); H.done({type:"ready"}); }
}catch(e){ state.textContent="Hata verdi"; put(String(e&&e.message||e),"err"); H.error(String(e&&e.message||e));
  H.done({type:H.mode==="check"?"report":"ready",errors:[],tests:[],output:out.textContent.slice(-4000)}); }
})();
""".trimIndent()

    private val PY_COMMON = """
import sys, os, runpy, traceback, json
os.chdir("/home/pyodide")
if "/home/pyodide" not in sys.path: sys.path.insert(0, "/home/pyodide")
_errors = []
def _short(e):
    lines = traceback.format_exception(type(e), e, e.__traceback__)
    keep = [l for l in lines if "/lib/python" not in l and "<exec>" not in l and "runpy" not in l]
    return "".join(keep).strip()[-800:]
def _main():
    try:
        runpy.run_path("main.py", run_name="__main__")
    except SystemExit:
        pass
    except BaseException as e:
        _errors.append("main.py: " + _short(e))
""".trimIndent()

    private val PY_CHECK = PY_COMMON + "\n" + """
_main()
_tests = []
try:
    import tests as _t
    _fns = [(n, getattr(_t, n)) for n in dir(_t) if n.startswith("test") and callable(getattr(_t, n))]
    _fns.sort(key=lambda p: getattr(getattr(p[1], "__code__", None), "co_firstlineno", 0))
    for _n, _f in _fns:
        _name = ((_f.__doc__ or "").strip().splitlines() or [_n])[0][:200]
        try:
            _f()
            _tests.append({"name": _name, "passed": True, "message": ""})
        except AssertionError as e:
            tb = traceback.extract_tb(e.__traceback__)
            line = (tb[-1].line or "") if tb else ""
            m = str(e) or "assert tutmadı"
            _tests.append({"name": _name, "passed": False, "message": (m + (" — " + line if line else ""))[:800]})
        except BaseException as e:
            _tests.append({"name": _name, "passed": False, "message": _short(e)})
except BaseException as e:
    _errors.append("tests.py: " + _short(e))
json.dumps({"errors": _errors, "tests": _tests})
""".trimIndent()

    private val PY_USE = PY_COMMON + "\n" + """
_main()
json.dumps({"errors": _errors, "tests": []})
""".trimIndent()
}
