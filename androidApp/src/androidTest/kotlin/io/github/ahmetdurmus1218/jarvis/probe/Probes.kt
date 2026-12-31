package io.github.ahmetdurmus1218.jarvis.probe

import android.app.Activity
import android.app.Instrumentation
import android.os.Bundle
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.File
import io.github.ahmetdurmus1218.jarvis.android.AndroidModelStorage
import io.github.ahmetdurmus1218.jarvis.android.AndroidCamera
import io.github.ahmetdurmus1218.jarvis.android.AndroidZim
import io.github.ahmetdurmus1218.jarvis.android.PiperSpeechOutput
import io.github.ahmetdurmus1218.jarvis.android.YazgiFiles
import io.github.ahmetdurmus1218.jarvis.core.vision.Gesture
import io.github.ahmetdurmus1218.jarvis.core.vision.GestureClassifier
import io.github.ahmetdurmus1218.jarvis.core.knowledge.Wikipedia
import io.github.ahmetdurmus1218.jarvis.android.WhisperSpeechInput
import io.github.ahmetdurmus1218.jarvis.android.WhisperTranscriber
import io.github.ahmetdurmus1218.jarvis.core.models.ModelRegistry
import io.github.ahmetdurmus1218.jarvis.core.stt.SpeechEndpointer
import io.github.ahmetdurmus1218.jarvis.core.stt.UtteranceCapture
import io.github.ahmetdurmus1218.jarvis.core.stt.UtteranceCapture.END_OF_AUDIO
import io.github.ahmetdurmus1218.jarvis.core.text.Turkish
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * On-device checks run by the CI emulator test (no test framework needed):
 *   adb shell am instrument -w -e probe whisper io.github.ahmetdurmus1218.jarvis.test/io.github.ahmetdurmus1218.jarvis.probe.Probes
 *   adb shell am instrument -w -e probe wiki -e zim /data/local/tmp/test.zim io.github.ahmetdurmus1218.jarvis.test/...Probes
 *
 * whisper: a Turkish recording ("Merhaba Rick, bugün hava nasıl?", 0.8 s noise before, 2 s after)
 *   goes through the SAME capture loop and Whisper decoder the microphone uses, with the model files
 *   the app installed and verified through Kapı.
 * libraries: PDF text, text in a photo, a QR code and Turkish roots, which R8 (D149) could break.
 * brain: a small LiteRT-LM model answers through the engine class the real Gemma uses.
 * depth: the Studio's depth model on a real portrait: the person must come out nearer than the corners behind it.
 * meaning: the document search's model: a question must lie closer to its answer than to another sentence.
 * bundle: the 35B's real files start to come through Kapı, are stopped, and go on from there (D169).
 * chip: Rick's side of the chip's engine with the stand-in program: started, asked, stopped, fallen over, ended.
 * wiki: a real Wikipedia ZIM is opened with the app's AndroidZim (libzim on the device) and searched
 *   and read through the shared core Wikipedia logic, as wiki_ara / wiki_oku do.
 */
class Probes : Instrumentation() {
    private var args: Bundle = Bundle()

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        args = arguments ?: Bundle()
        start()
    }

    override fun onStart() {
        super.onStart()
        val out = Bundle()
        val ok = try {
            when (val probe = args.getString("probe") ?: "whisper") {
                "whisper" -> whisper(out)
                "balbal" -> balbal(out)
                "wiki" -> wiki(out)
                "map" -> map(out)
                "tracking" -> tracking(out)
                "piper" -> piper(out)
                "yazgi" -> yazgi(out)
                "files" -> files(out)
                "app" -> app(out)
                "onnx" -> onnx(out)
                "libraries" -> libraries(out)
                "brain" -> brain(out)
                "depth" -> depth(out)
                "meaning" -> meaning(out)
                "bundle" -> bundle(out)
                "chip" -> chip(out)
                else -> error("unknown probe $probe")
            }
        } catch (t: Throwable) {
            out.putString("error", t.stackTraceToString().take(3000))
            false
        }
        out.putString("result", if (ok) "PASS" else "FAIL")
        finish(if (ok) Activity.RESULT_OK else Activity.RESULT_CANCELED, out)
    }

    /**
     * balbal-v2 ON the device (D123): the files the app installed through Kapı (graph, renamed weights, pieces)
     * hear the Turkish test sentence, the way the microphone's Turkish goes.
     */
    private fun balbal(out: Bundle): Boolean {
        val storage = AndroidModelStorage(targetContext) { null }
        val engine = io.github.ahmetdurmus1218.jarvis.android.BalbalOnnx(storage, ModelRegistry.bundled)
        if (!engine.isInstalled()) error("balbal files are not installed in the app")
        val pcm = readWav16kMono(context.assets.open("tr-merhaba.wav").use { it.readBytes() })
        val samples = FloatArray(pcm.size) { pcm[it] / 32768f }
        val t0 = System.nanoTime()
        val text = try { engine.transcribe(samples) } finally { engine.close() } ?: error("balbal gave no text (see logcat RickBalbal)")
        out.putString("text", text)
        out.putString("ms", ((System.nanoTime() - t0) / 1_000_000).toString())
        val n = Turkish.normalize(text)
        return "merhaba" in n && "hava" in n
    }

    private fun whisper(out: Bundle): Boolean {
        val app = targetContext
        val storage = AndroidModelStorage(app) { null }
        val paths = WhisperSpeechInput(storage, ModelRegistry.bundled) { true }.installedFiles()
            ?: error("Whisper files are not installed in the app")

        val pcm = readWav16kMono(context.assets.open("tr-merhaba.wav").use { it.readBytes() })
        out.putString("audio_ms", (pcm.size / 16).toString())

        var pos = 0
        val utterance = UtteranceCapture.capture(
            // Deliver odd-sized pieces like a real microphone does, to exercise chunk reassembly.
            read = { buf, off, len ->
                if (pos >= pcm.size) END_OF_AUDIO
                else {
                    val n = minOf(len, 337, pcm.size - pos)
                    System.arraycopy(pcm, pos, buf, off, n)
                    pos += n
                    n
                }
            },
            isStopped = { false },
            onLevel = {},
            waitForData = {},
        )
        val samples = utterance.samples ?: error("end-of-speech detector heard nothing")
        out.putString("endpointer", "${utterance.decision} after ${samples.size / 16} ms")

        val t0 = System.nanoTime()
        val t = WhisperTranscriber(paths)
        val t1 = System.nanoTime()
        val text = try { t.transcribe(samples) } finally { t.close() }
        val t2 = System.nanoTime()
        out.putString("text", text)
        out.putString("load_ms", ((t1 - t0) / 1_000_000).toString())
        out.putString("decode_ms", ((t2 - t1) / 1_000_000).toString())

        val n = Turkish.normalize(text)
        val stoppedAfterSpeech = utterance.decision == SpeechEndpointer.Decision.END && samples.size < pcm.size
        return "merhaba" in n && "hava" in n && "nasil" in n && stoppedAfterSpeech
    }

    /**
     * Rick's own voice ON the device: the Piper archive the app installed through Kapı is unpacked
     * and speaks a sentence (phonemes from the core Turkish phonemizer); Whisper must hear it.
     */
    /**
     * File jobs with the phone's own codecs (D100), no models needed: a two-card slide video with a
     * voice is made first, then given back as the user's file to every job; each result is opened again
     * and its tracks and length checked.
     */
    /**
     * app (v1.23): a finished web program becomes an APK on the phone, twice; both are signed with the same
     * key (kept between runs), ask for no permission, and carry the program. The smoke test then installs
     * the first one and opens it.
     */
    private fun app(out: Bundle): Boolean = runBlocking {
        val app = targetContext
        val project = io.github.ahmetdurmus1218.jarvis.core.workshop.WorkshopProject(
            id = "probe-app", title = "Rick APK testi", request = "test", language = io.github.ahmetdurmus1218.jarvis.core.workshop.CodeLanguage.WEB,
            files = listOf(
                io.github.ahmetdurmus1218.jarvis.core.workshop.CodeFile("index.html", "<!doctype html><html><head><title>Test</title></head><body><h1 id=t>Rick APK testi</h1><p id=n>0</p><script src=\"app.js\"></script></body></html>"),
                io.github.ahmetdurmus1218.jarvis.core.workshop.CodeFile("app.js", "document.getElementById('n').textContent = 'Program çalışıyor: ' + (6 * 7);"),
                io.github.ahmetdurmus1218.jarvis.core.workshop.CodeFile(
                    "tests.js",
                    "test('Program çalışıyor', () => { expect(text('#n')).toBe('Program çalışıyor: 42'); });",
                ),
            ),
            stage = io.github.ahmetdurmus1218.jarvis.core.workshop.Stage.READY,
            // Since 1.26.3 only a program whose tests passed becomes an app (WorkshopProject.playable). This probe checks
            // packaging, signing and install, not the test box, so it carries the report such a run gives.
            report = io.github.ahmetdurmus1218.jarvis.core.workshop.RunReport(
                tests = listOf(io.github.ahmetdurmus1218.jarvis.core.workshop.TestResult("Program çalışıyor", passed = true)),
            ),
        )
        val runner = io.github.ahmetdurmus1218.jarvis.core.workshop.BoxRunner(
            io.github.ahmetdurmus1218.jarvis.android.AndroidBox(app).host, webTimeoutMs = 30_000L,
        )
        val actual = runner.run(project)
        out.putString("workshop_report", actual.summary())
        // Rick's own button-and-key check (D138) runs after the program's tests and is not counted here.
        fun own(r: io.github.ahmetdurmus1218.jarvis.core.workshop.RunReport) =
            r.tests.count { it.passed && !it.incompatible && it.name != io.github.ahmetdurmus1218.jarvis.core.workshop.WorkshopBox.SMOKE_TEST }
        check(actual.ok && own(actual) == 1) { "Android Atölye: " + actual.problems().joinToString("; ") }
        val snake = project.copy(id = "probe-snake", title = "Yılan", files = listOf(
                    io.github.ahmetdurmus1218.jarvis.core.workshop.CodeFile("index.html", """<!doctype html><html><body><button id="start">Başla</button><p id="score">0</p><p id="status">Bekliyor</p><script src="app.js"></script></body></html>"""),
                    io.github.ahmetdurmus1218.jarvis.core.workshop.CodeFile("app.js", """
                        let snake=[[2,2]], dir=[1,0], food=[3,2], score=0, timer;
                        function step(){
                            const next=[snake[0][0]+dir[0],snake[0][1]+dir[1]];
                            if(next.some(n=>n<0||n>=6)||snake.some(p=>p[0]===next[0]&&p[1]===next[1])){
                                clearInterval(timer);
                                document.querySelector('#status').textContent='Bitti';
                                return;
                            }
                            snake.unshift(next);
                            if(next[0]===food[0]&&next[1]===food[1]){score++;food=[3,3];}else snake.pop();
                            document.querySelector('#score').textContent=score;
                        }
                        document.querySelector('#start').onclick=()=>{
                            clearInterval(timer);snake=[[2,2]];dir=[1,0];food=[3,2];score=0;
                            document.querySelector('#score').textContent='0';
                            document.querySelector('#status').textContent='Oynanıyor';
                            timer=setInterval(step,10000);
                        };
                        document.addEventListener('keydown',e=>{if(e.key==='ArrowDown')dir=[0,1];});
                    """.trimIndent()),
                    io.github.ahmetdurmus1218.jarvis.core.workshop.CodeFile("tests.js", """
                        test('Başlatma',()=>{click('#start');expect(text('#status')).toBe('Oynanıyor');});
                        test('Yemi toplama',()=>{step();expect(text('#score')).toBe('1');expect(snake.length).toBe(2);});
                        test('Yön değiştirme',()=>{key(document.body,'ArrowDown');step();expect(snake[0]).toEqual([3,3]);});
                        test('Duvara çarpma',()=>{step();step();step();expect(text('#status')).toBe('Bitti');});
                    """.trimIndent()),
        ))
        val game = runner.run(snake)
        out.putString("workshop_snake", game.summary())
        check(game.ok && own(game) == 4) { "Android yılan oyunu: " + game.problems().joinToString("; ") }
        // 1.26.11: a program that loops while it loads is told apart from a broken test window, and the page process
        // it blocked does not hold up the next test.
        val stuck = io.github.ahmetdurmus1218.jarvis.core.workshop.BoxRunner(io.github.ahmetdurmus1218.jarvis.android.AndroidBox(app).host, webTimeoutMs = 20_000L)
        val hung = stuck.run(project.copy(id = "probe-hang", files = project.files.map { if (it.path == "app.js") it.copy(text = "while (true) {}") else it }))
        out.putString("workshop_hang", hung.summary())
        check(hung.errors == listOf(io.github.ahmetdurmus1218.jarvis.core.workshop.BoxRunner.HUNG_LOADING)) { "Android takılan program: " + hung.problems().joinToString("; ") }
        val after = stuck.run(project)
        check(after.ok) { "Android, takılan programdan sonra: " + after.problems().joinToString("; ") }
        val exporter = io.github.ahmetdurmus1218.jarvis.android.AppExporter(app)
        val t = System.nanoTime()
        val first = exporter.export(project.copy(report = actual))
        out.putString("first_ms", ((System.nanoTime() - t) / 1_000_000).toString())
        val second = exporter.export(project.copy(report = actual))
        out.putString("first", first)
        out.putString("second", second)
        fun path(line: String) = Regex("İndirilenler/Rick/([^\\s].*?\\.apk)").find(line)?.groupValues?.get(1)?.let { "/sdcard/Download/Rick/$it" }
        val a = path(first) ?: error("no APK: $first")
        val b = path(second) ?: error("no APK: $second")
        out.putString("apk", a)
        val pm = app.packageManager
        fun info(p: String) = pm.getPackageArchiveInfo(p, android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES or android.content.pm.PackageManager.GET_PERMISSIONS)
            ?: error("Android cannot read $p")
        val ia = info(a); val ib = info(b)
        val sa = ia.signingInfo?.apkContentsSigners?.toList().orEmpty()
        val sb = ib.signingInfo?.apkContentsSigners?.toList().orEmpty()
        out.putString("package", ia.packageName)
        out.putString("permissions", ia.requestedPermissions?.joinToString().orEmpty())
        out.putString("same_key", (sa.isNotEmpty() && sa == sb).toString())
        sa.isNotEmpty() && sa == sb && ia.packageName == io.github.ahmetdurmus1218.jarvis.packager.AppPackager.packageNameFor("probe-app") &&
            ia.requestedPermissions.isNullOrEmpty()
    }

    /**
     * D109: the official ONNX Runtime (1.32, pictures and voice cloning) and sherpa-onnx's own renamed copy
     * (speech) load in one process, and ONNX Runtime runs.
     */
    private fun onnx(out: Bundle): Boolean {
        val env = ai.onnxruntime.OrtEnvironment.getEnvironment()
        out.putString("ort", env.version)
        System.loadLibrary("sherpa-onnx-jni")
        val sum = ai.onnxruntime.OnnxTensor.createTensor(env, java.nio.FloatBuffer.wrap(floatArrayOf(1f, 2f, 3f)), longArrayOf(3)).use { t ->
            val b = t.floatBuffer
            (0 until b.remaining()).sumOf { b.get(it).toDouble() }
        }
        out.putString("sum", sum.toString())
        // The voice model's own text side, on the phone: the golden ids from the reference tokenizer.
        val text = io.github.ahmetdurmus1218.jarvis.voiceclone.ChatterboxText(context.assets.open("chatterbox-tokenizer.json").use { it.readBytes().decodeToString() })
        val ids = text.ids("Merhaba efendim, Jarvis hazır.").toList()
        out.putString("ids", ids.take(12).joinToString(","))
        return env.version.startsWith("1.32") && sum == 6.0 &&
            ids.take(12) == listOf(6563L, 255L, 712L, 26L, 44L, 102L, 15L, 14L, 2L, 18L, 19L, 204L)
    }

    private fun files(out: Bundle): Boolean = runBlocking {
        val app = targetContext
        val dir = File(app.cacheDir, "files-probe").apply { deleteRecursively(); mkdirs() }
        val works = io.github.ahmetdurmus1218.jarvis.android.AndroidFileWorks(app, null, { null }, outDir = File(dir, "out"))
        val rate = 24_000
        val voice = io.github.ahmetdurmus1218.jarvis.ui.Recorded(FloatArray(rate * 5) { (kotlin.math.sin(it * 2 * Math.PI * 220 / rate) * 0.3).toFloat() }, rate, "tone")
        val cards = listOf(
            io.github.ahmetdurmus1218.jarvis.ui.SlideCard("Ay", "Dünya'nın uydusu\nÇapı 3474 km", null, 3.0),
            io.github.ahmetdurmus1218.jarvis.ui.SlideCard("Gelgit", "Denizleri çeker", null, 2.5),
        )
        val log = StringBuilder()
        fun info(f: File): Triple<Boolean, Boolean, Double> {
            val ex = android.media.MediaExtractor()
            try {
                ex.setDataSource(f.path)
                var v = false; var a = false; var d = 0L
                for (i in 0 until ex.trackCount) {
                    val fm = ex.getTrackFormat(i)
                    val mime = fm.getString(android.media.MediaFormat.KEY_MIME).orEmpty()
                    if (mime.startsWith("video/")) v = true
                    if (mime.startsWith("audio/")) a = true
                    if (fm.containsKey(android.media.MediaFormat.KEY_DURATION)) d = maxOf(d, fm.getLong(android.media.MediaFormat.KEY_DURATION))
                }
                return Triple(v, a, d / 1e6).also { log.append("${f.name}: video=$v audio=$a ${"%.2f".format(it.third)} s, ${f.length()} B\n") }
            } finally { ex.release() }
        }
        fun t0() = System.nanoTime()
        fun ms(t: Long) = (System.nanoTime() - t) / 1_000_000

        var t = t0()
        val slides = File(works.slides("ay-slayt.mp4", cards, voice) {}.where)
        log.append("slides ${ms(t)} ms\n")
        val (sv, sa, sd) = info(slides)
        check(sv && sa && sd in 5.0..6.5) { "slides: $log" }

        val given = io.github.ahmetdurmus1218.jarvis.ui.GivenFile("tatil.mp4", "video/mp4", android.net.Uri.fromFile(slides).toString())
        for (f in io.github.ahmetdurmus1218.jarvis.core.media.FileTasks.AudioFormat.entries) {
            t = t0()
            val m = File(works.extractAudio(given, f) {}.where)
            log.append("${f.ext} ${ms(t)} ms\n")
            val (v, a, d) = info(m)
            check(!v && a && d in 4.5..6.5) { "${f.ext}: $log" }
        }
        t = t0()
        val mp4 = File(works.toMp4(given) {}.where)
        log.append("mp4 ${ms(t)} ms\n")
        info(mp4).let { (v, a, d) -> check(v && a && d in 5.0..6.5) { "mp4: $log" } }

        t = t0()
        val cues = listOf(
            io.github.ahmetdurmus1218.jarvis.core.media.Subtitles.Cue(0, 2500, "Merhaba efendim."),
            io.github.ahmetdurmus1218.jarvis.core.media.Subtitles.Cue(2600, 5000, "Çğıöşü ÇĞİÖŞÜ\nikinci satır"),
        )
        val burned = File(works.burn(given, cues) {}.where)
        log.append("burn ${ms(t)} ms\n")
        info(burned).let { (v, a, d) -> check(v && a && d in 5.0..6.5) { "burn: $log" } }
        // The words are really in the picture: the bottom of a frame at 1 s is not the card's plain dark.
        val r = android.media.MediaMetadataRetriever()
        val bright = try {
            r.setDataSource(burned.path)
            val bmp = r.getFrameAtTime(1_000_000, android.media.MediaMetadataRetriever.OPTION_CLOSEST) ?: error("no frame")
            var n = 0
            for (y in (bmp.height * 0.8).toInt() until bmp.height) for (x in 0 until bmp.width step 2) {
                val c = bmp.getPixel(x, y)
                if ((c shr 16 and 0xff) > 200 && (c shr 8 and 0xff) > 200 && (c and 0xff) > 200) n++
            }
            n
        } finally { r.release() }
        log.append("white subtitle pixels: $bright\n")
        check(bright > 300) { "no subtitle drawn: $log" }

        t = t0()
        val dub = File(works.dub(given, voice) {}.where)
        log.append("dub ${ms(t)} ms\n")
        info(dub).let { (v, a, d) -> check(v && a && d >= 5.0) { "dub: $log" } }

        // A PNG selected in chat becomes a real one-page PDF. Render it and check the original stays intact.
        val source = File(dir, "ornek.png")
        val png = android.graphics.Bitmap.createBitmap(300, 200, android.graphics.Bitmap.Config.ARGB_8888)
        png.eraseColor(android.graphics.Color.RED)
        source.outputStream().use { png.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        png.recycle()
        val original = source.readBytes()
        val image = io.github.ahmetdurmus1218.jarvis.ui.GivenFile(source.name, "image/png", android.net.Uri.fromFile(source).toString())
        val pdf = File(works.imageToPdf(image).where)
        check(pdf.name == "ornek.pdf" && source.readBytes().contentEquals(original))
        val fd = android.os.ParcelFileDescriptor.open(pdf, android.os.ParcelFileDescriptor.MODE_READ_ONLY)
        val renderer = android.graphics.pdf.PdfRenderer(fd)
        try {
            check(renderer.pageCount == 1)
            val page = renderer.openPage(0)
            try {
                check(page.width > page.height)
                val raster = android.graphics.Bitmap.createBitmap(page.width, page.height, android.graphics.Bitmap.Config.ARGB_8888)
                try {
                    page.render(raster, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    val color = raster.getPixel(raster.width / 2, raster.height / 2)
                    check(android.graphics.Color.red(color) > 220 && android.graphics.Color.green(color) < 30)
                } finally {
                    raster.recycle()
                }
            } finally {
                page.close()
            }
        } finally {
            renderer.close()
        }
        log.append("image→PDF: one rendered page, PNG unchanged\n")

        // One file through MediaStore, as the user gets them: İndirilenler/Rick.
        val store = io.github.ahmetdurmus1218.jarvis.android.AndroidFileWorks(app, null, { null })
        val srt = store.saveText("rick-probe.srt", io.github.ahmetdurmus1218.jarvis.core.media.Subtitles.srt(cues))
        log.append("saved: ${srt.where}\n")
        check(srt.where.startsWith("İndirilenler/Rick/")) { log.toString() }
        out.putString("log", log.toString())
        dir.deleteRecursively()
        true
    }

    /**
     * What no other step of the walk touches and R8 (D149) could break: libraries that find their own parts by name.
     * Every one goes through Rick's own code: PDF text, text in a photo, QR codes, Turkish roots and letters.
     */
    private fun libraries(out: Bundle): Boolean = runBlocking {
        val app = targetContext
        val log = StringBuilder()
        val wrong = ArrayList<String>()
        fun part(name: String, right: Boolean, got: String) {
            log.append(if (right) "OK " else "WRONG ").append(name).append(": ").append(got.replace('\n', ' ').take(160)).append('\n')
            if (!right) wrong += name
        }
        fun page(w: Int, h: Int, draw: (android.graphics.Canvas) -> Unit): ByteArray {
            val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
            bmp.eraseColor(android.graphics.Color.WHITE)
            draw(android.graphics.Canvas(bmp))
            val bytes = java.io.ByteArrayOutputStream()
            bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, bytes)
            bmp.recycle()
            return bytes.toByteArray()
        }
        val black = android.graphics.Paint().apply { color = android.graphics.Color.BLACK; textSize = 56f; isAntiAlias = true }

        val pdf = File(app.cacheDir, "libraries-probe.pdf")
        try {
            val doc = android.graphics.pdf.PdfDocument()
            val sheet = doc.startPage(android.graphics.pdf.PdfDocument.PageInfo.Builder(595, 842, 1).create())
            sheet.canvas.drawText("Çalışma saatleri dokuz", 60f, 100f, android.graphics.Paint().apply { textSize = 18f })
            doc.finishPage(sheet)
            pdf.outputStream().use { doc.writeTo(it) }
            doc.close()
            val read = io.github.ahmetdurmus1218.jarvis.android.AndroidDocuments.javaClass
                .getDeclaredMethod("pdfText", android.content.Context::class.java, File::class.java).apply { isAccessible = true }
            val text = read.invoke(io.github.ahmetdurmus1218.jarvis.android.AndroidDocuments, app, pdf) as String
            part("PDF text", "Çalışma saatleri dokuz" in text, text)
        } catch (t: Throwable) {
            part("PDF text", false, (t.cause ?: t).stackTraceToString().take(900))
        } finally {
            pdf.delete()
        }

        val photo = page(1200, 500) { c -> c.drawText("Toplam tutar 1453 lira", 60f, 160f, black); c.drawText("Güneşli bir gün", 60f, 300f, black) }
        val seen = runCatching { io.github.ahmetdurmus1218.jarvis.android.AndroidTextReader(app).read(photo) }
        val words = seen.getOrNull()?.text.orEmpty()
        part("text in a photo", "1453" in words && "Güneşli" in words, seen.exceptionOrNull()?.stackTraceToString()?.take(900) ?: words)

        // Signs of other languages, each with its own language file from the APK (D152).
        for ((name, lines) in listOf("German" to listOf("Vor Öffnen der Tür", "Gerät ausschalten"), "Russian" to listOf("Не курить", "Посторонним вход воспрещён"))) {
            val sign = page(1200, 500) { c -> lines.forEachIndexed { i, l -> c.drawText(l, 60f, 160f + i * 140, black) } }
            val got = runCatching { io.github.ahmetdurmus1218.jarvis.android.AndroidTextReader(app).readSign(sign) }
            val said = got.getOrNull()?.reading?.text.orEmpty()
            part("a $name sign", lines.all { it in said } && got.getOrNull()!!.picture.size > 1_000, got.exceptionOrNull()?.stackTraceToString()?.take(900) ?: said)
        }

        // Where the words stand, for the hands (D151): two buttons on one line are two places.
        val bar = page(1200, 300) { c -> c.drawText("Kaydet", 60f, 160f, black); c.drawText("Paylaş", 800f, 160f, black) }
        val shot = android.graphics.BitmapFactory.decodeByteArray(bar, 0, bar.size)
        val at = runCatching { io.github.ahmetdurmus1218.jarvis.android.AndroidTextReader(app).places(shot) }
        val spots = at.getOrNull().orEmpty()
        val save = spots.firstOrNull { it.text == "Kaydet" }
        val share = spots.firstOrNull { it.text == "Paylaş" }
        part("words of a screen picture and their places", save != null && share != null && save.x in 40..80 && share.x in 780..820, at.exceptionOrNull()?.stackTraceToString()?.take(900) ?: spots.toString())

        val dots = QR.trim().lines()
        val code = page(dots.size * 12 + 120, dots.size * 12 + 120) { c ->
            for ((y, row) in dots.withIndex()) for ((x, dot) in row.withIndex()) {
                if (dot == '#') c.drawRect(60f + x * 12, 60f + y * 12, 72f + x * 12, 72f + y * 12, android.graphics.Paint())
            }
        }
        val codes = runCatching { io.github.ahmetdurmus1218.jarvis.android.AndroidCodes.read(code) }
        part("QR code", codes.getOrNull()?.any { "Merhaba Rick 1453" in it.toString() } == true, codes.toString())

        val turkish = runCatching {
            val z = io.github.ahmetdurmus1218.jarvis.core.text.ZemberekWords.load()
            listOf(z.root("kitaplarımızdan"), z.root("gidiyorduk"), z.restoreLetters("aksam yemegi")).joinToString(" ")
        }
        part("Turkish roots and letters", turkish.getOrNull() == "kitap git akşam yemeği", turkish.toString())

        out.putString("log", log.toString())
        wrong.isEmpty()
    }

    /**
     * Rick's brain engine (LiteRT-LM) ON the device with a small model the CI pushes to -e model: loaded, asked and
     * answered through the same class the real Gemma goes through.
     */
    private fun brain(out: Bundle): Boolean = runBlocking {
        val path = args.getString("model") ?: error("-e model <path> missing")
        val item = ModelRegistry.bundled.forPlatform(io.github.ahmetdurmus1218.jarvis.core.models.Platform.ANDROID).first { it.id == "llm-gemma4-e2b-litertlm" }.copy(id = "llm-probe", title = "Probe")
        val engine = io.github.ahmetdurmus1218.jarvis.android.LiteRtLmEngine(targetContext, item, path, { _, t -> out.putString("load", t.stackTraceToString().take(1500)) }, maxNumTokens = 1024)
        val t0 = System.nanoTime()
        val said = StringBuilder()
        var pieces = 0
        engine.stream(
            listOf(
                io.github.ahmetdurmus1218.jarvis.core.llm.ChatMessage(io.github.ahmetdurmus1218.jarvis.core.llm.Role.SYSTEM, "You are a helpful assistant."),
                io.github.ahmetdurmus1218.jarvis.core.llm.ChatMessage(io.github.ahmetdurmus1218.jarvis.core.llm.Role.USER, "What is the capital of France?"),
            ),
            io.github.ahmetdurmus1218.jarvis.core.llm.GenerationConfig(maxTokens = 200, temperature = 0.1f),
        ).collect { said.append(it); pieces++ }
        out.putString("answer", said.toString().take(600))
        out.putString("engine", engine.id)
        out.putString("ms", ((System.nanoTime() - t0) / 1_000_000).toString())
        engine.release()
        out.putString("pieces", pieces.toString())
        // 135 million parameters know little: the engine is tested, not the knowledge. Whole words on the question's
        // subject, arriving piece by piece, need the model, its tokenizer, the sampler and the callbacks to work.
        val words = said.split(Regex("\\s+")).count { w -> w.any(Char::isLetter) }
        pieces >= 3 && words >= 4 && ("Paris" in said || "France" in said)
    }

    private val chipItem get() = ModelRegistry.bundled.byId("llm-qwen4-35b-chip")!!

    private fun bundle(out: Bundle): Boolean = runBlocking {
        val storage = AndroidModelStorage(targetContext) { null }
        val list = io.github.ahmetdurmus1218.jarvis.core.models.FileBundle.of(chipItem)!!
        storage.delete(chipItem)
        // A phone without room is told before anything comes; the rest runs whatever the emulator's own disk is.
        val full = io.github.ahmetdurmus1218.jarvis.android.GateClient(targetContext, storage) { 5_000_000_000L }.download(chipItem) { }
        out.putString("full", "$full")
        check("yer yetmiyor" in (full as io.github.ahmetdurmus1218.jarvis.ui.DownloadOutcome.Failed).message && storage.partialBytes(chipItem) == 0L) { "no word about the room" }
        val gate = io.github.ahmetdurmus1218.jarvis.android.GateClient(targetContext, storage) { Long.MAX_VALUE }
        /** Downloads until [enough] pieces are recorded, then stops it as the user would. */
        suspend fun some(enough: Int): io.github.ahmetdurmus1218.jarvis.ui.DownloadOutcome = kotlinx.coroutines.coroutineScope {
            val stop = launch {
                val until = System.currentTimeMillis() + 120_000
                while (list.pieces.count { storage.finishedPieces(chipItem, list)[it.index] } < enough && System.currentTimeMillis() < until) kotlinx.coroutines.delay(200)
                gate.cancel()
            }
            gate.download(chipItem) { }.also { stop.cancel(null) }
        }
        try {
            val first = some(12)
            val had = storage.partialBytes(chipItem)
            out.putString("first", "$first, on disk $had")
            val again = some(24)
            val now = storage.partialBytes(chipItem)
            out.putString("again", "$again, on disk $now")
            val done = storage.finishedPieces(chipItem, list)
            val disk = storage.partialBundle(chipItem, list)
            val bad = disk.damaged({ done[it] })
            out.putString("damaged", "$bad of ${list.pieces.count { done[it.index] }}")
            // Room on the phone is taken only by what came: the files' empty parts take none.
            val taken = disk.folder.listFiles()!!.sumOf { android.system.Os.stat(it.path).st_blocks * 512 }
            out.putString("taken", "$taken for $now")
            !storage.isInstalled(chipItem) && had > 0 && now > had && bad == emptySet<Int>() && taken < now + (300L shl 20) &&
                "İptal" in (first as io.github.ahmetdurmus1218.jarvis.ui.DownloadOutcome.Failed).message
        } finally {
            storage.delete(chipItem)
        }
    }

    private fun chip(out: Bundle): Boolean = runBlocking {
        val phone = io.github.ahmetdurmus1218.jarvis.android.ChipPhone
        check(phone.supported(targetContext)) { "this build has no stand-in engine (-Pjarvis.chipToy=true)" }
        val storage = AndroidModelStorage(targetContext) { null }
        val list = io.github.ahmetdurmus1218.jarvis.core.models.FileBundle.of(chipItem)!!
        // The files are empty but have their names and sizes; the word list knows single bytes, filled up to its real size.
        val disk = storage.partialBundle(chipItem, list)
        list.files.forEach { disk.prepare(it.index) }
        fun b64(b: ByteArray) = android.util.Base64.encodeToString(b, android.util.Base64.NO_WRAP)
        val words = StringBuilder()
        for (i in 0..255) words.append(b64(byteArrayOf(i.toByte()))).append(' ').append(i).append('\n')
        val size = list.files.first { it.name == phone.WORDS }.size.toInt()
        val extra = (size - words.length) % 4 + 4
        for (n in 0 until extra) {
            // Each line has 4 letters for 3 bytes, a space, three digits and the end of the line.
            val letters = if (n < extra - 1) 8 else size - words.length - 5
            words.append(b64(ByteArray(letters / 4 * 3) { -1 }.also { it[0] = n.toByte() })).append(' ').append(256 + n).append('\n')
        }
        check(words.length == size) { "${words.length} != $size" }
        File(disk.folder, phone.WORDS).writeText(words.toString())
        fun n(t: String) = t.encodeToByteArray().joinToString(" ") { (it.toInt() and 0xFF).toString() }
        val end = io.github.ahmetdurmus1218.jarvis.core.llm.Qwen4Words.IM_END
        File(disk.folder, "toy.words").writeText("${n("Merhaba")} $end\n${n("bir ")} slow slow slow slow slow slow ${n("iki")} $end\n${n("üç")} $end\ncrash\n${n("beş")} $end\n")
        storage.commit(chipItem, disk.folder.absolutePath)
        val llm = io.github.ahmetdurmus1218.jarvis.android.AndroidLlm(targetContext, storage)
        fun engine() = llm.pick(ModelRegistry.bundled, chipItem.id)!!
        val config = io.github.ahmetdurmus1218.jarvis.core.llm.GenerationConfig(maxTokens = 200)
        fun ask(q: String) = engine().stream(
            listOf(
                io.github.ahmetdurmus1218.jarvis.core.llm.ChatMessage(io.github.ahmetdurmus1218.jarvis.core.llm.Role.SYSTEM, "Sen Rick'sin."),
                io.github.ahmetdurmus1218.jarvis.core.llm.ChatMessage(io.github.ahmetdurmus1218.jarvis.core.llm.Role.USER, q),
            ),
            config,
        )
        suspend fun answer(q: String): String = StringBuilder().also { b -> ask(q).collect { b.append(it) } }.toString()
        /** The programs that run from Rick's library folder now. */
        fun programs() = File("/proc").listFiles()!!.count { p -> runCatching { android.system.Os.readlink("${p.path}/exe").endsWith(phone.ENGINE) }.getOrDefault(false) }
        try {
            check(storage.isInstalled(chipItem)) { "not installed" }
            out.putString("brain", "${engine().id} / ${engine().brainId}")
            val one = answer("Selam")
            out.putString("one", "$one, programs ${programs()}")
            check(one == "Merhaba" && programs() == 2 && llm.loaded()) { "first answer" }
            // Stopped in the middle by the user (the toy sends one word, then three at a time: "bir " is out before it waits); the next question is answered.
            val heard = StringBuilder()
            val job = launch { ask("say").collect { synchronized(heard) { heard.append(it) } } }
            while ("bir " !in synchronized(heard) { heard.toString() }) kotlinx.coroutines.delay(20)
            job.cancel(null)
            job.join()
            val three = answer("devam")
            out.putString("three", three)
            // It falls over: Rick stands, says why (no other brain is installed here), and the next question works.
            val fell = runCatching { answer("çök") }.exceptionOrNull()?.message
            out.putString("fell", "$fell")
            val five = answer("yine")
            out.putString("five", five)
            check(llm.release(0) && programs() == 0) { "still running: ${programs()}" }
            out.putString("left", "${programs()} programs")
            three == "üç" && fell != null && five == "beş" && "iki" !in heard
        } finally {
            llm.release(0)
            storage.delete(chipItem)
        }
    }

    private fun depth(out: Bundle): Boolean = runBlocking {
        val dir = args.getString("dir") ?: error("-e dir <path> missing")
        val storage = AndroidModelStorage(targetContext) { null }
        val item = ModelRegistry.bundled.lock.items.first { it.id == io.github.ahmetdurmus1218.jarvis.android.AndroidDepth.MODEL }
        val copy = File(targetContext.cacheDir, "depth-probe").also { File(dir, "depth.tflite").copyTo(it, overwrite = true) }
        check(io.github.ahmetdurmus1218.jarvis.android.Hashing.sha256(copy).first == item.sha256) { "not the locked depth model" }
        storage.commit(item, copy.absolutePath)
        try {
            val t0 = System.nanoTime()
            val map = io.github.ahmetdurmus1218.jarvis.android.AndroidDepth(storage, ModelRegistry.bundled)
                .estimate(File(dir, "portrait.jpg").readBytes()) ?: error("no depth came out (logcat: RickDepth)")
            out.putString("ms", ((System.nanoTime() - t0) / 1_000_000).toString())
            val w = map.width
            val h = map.height
            fun mean(xs: IntRange, ys: IntRange) = ys.flatMap { y -> xs.map { x -> map.near[y * w + x] } }.average()
            val person = mean(w * 2 / 5..w * 3 / 5, h * 2 / 5..h * 3 / 5)
            val behind = (mean(0..w / 10, 0..h / 10) + mean(w * 9 / 10 until w, 0..h / 10)) / 2
            out.putString("size", "$w x $h")
            out.putString("near", "person $person, behind $behind")
            person > behind + 0.1
        } finally {
            storage.delete(item)
        }
    }

    private fun meaning(out: Bundle): Boolean {
        val dir = args.getString("dir") ?: error("-e dir <path> missing")
        val stored = io.github.ahmetdurmus1218.jarvis.core.knowledge.EmbeddingGemma.STORED_WEIGHTS
        val embedder = io.github.ahmetdurmus1218.jarvis.android.GemmaEmbedder {
            io.github.ahmetdurmus1218.jarvis.android.GemmaEmbedder.Files("$dir/meaning.onnx", "$dir/$stored", "$dir/meaning.json")
        }
        fun of(text: String, query: Boolean = false) = embedder.embed(text, query) ?: error("no vector for: $text")
        val question = of("Kedim neden sürekli uyuyor?", query = true)
        val near = io.github.ahmetdurmus1218.jarvis.core.knowledge.MeaningVectors.cosine(question, of("Evcil kediler günün büyük bölümünü uykuda geçirir."))
        val far = io.github.ahmetdurmus1218.jarvis.core.knowledge.MeaningVectors.cosine(question, of("Kira sözleşmesi her yıl ocak ayında yenilenir."))
        out.putString("cosine", "answer $near, other $far")
        return near > far + 0.05
    }

    private fun piper(out: Bundle): Boolean = runBlocking {
        val app = targetContext
        val storage = AndroidModelStorage(app) { null }
        val tts = PiperSpeechOutput(storage, ModelRegistry.bundled, NoSpeech)
        if (!tts.installed()) error("Piper voice is not installed in the app")
        val t0 = System.nanoTime()
        val (samples, rate) = tts.render("Merhaba efendim, ben Rick. Her şey hazır. Saat on dört otuz beş.") ?: error("Piper did not load: ${tts.engineName}")
        val t1 = System.nanoTime()
        out.putString("tts_ms", ((t1 - t0) / 1_000_000).toString())
        out.putString("audio_ms", (samples.size * 1000L / rate).toString())
        out.putString("engine", tts.engineName)
        val n = (samples.size.toLong() * 16000 / rate).toInt()
        val pcm = FloatArray(n) { i ->
            val x = i * (samples.size - 1).toDouble() / (n - 1)
            val a = x.toInt()
            val f = (x - a).toFloat()
            samples[a] * (1 - f) + samples[minOf(a + 1, samples.lastIndex)] * f
        }
        val paths = WhisperSpeechInput(storage, ModelRegistry.bundled) { true }.installedFiles() ?: error("Whisper files are not installed")
        val t = WhisperTranscriber(paths)
        val text = try { t.transcribe(pcm) } finally { t.close() }
        out.putString("heard", text)
        val norm = Turkish.normalize(text)
        "merhaba" in norm && "hazir" in norm
    }

    /**
     * yazgı-tts-1 ON the device (the user heard nothing on ▶, 2026-12-14). The CI pushes the two weight
     * files (the locked byte ranges, SHA-256 checked) to [dir]. First the synth itself: a man's and a
     * woman's voice must be heard by Whisper on the phone. Then every voice in Settings goes through
     * the app's own path (choose, then speak to the speaker) and must report sound.
     */
    private fun yazgi(out: Bundle): Boolean = runBlocking {
        val src = args.getString("dir") ?: error("-e dir <path> missing")
        val folder = File(targetContext.cacheDir, "yazgi-probe").apply { mkdirs() }
        val ids = listOf(YazgiFiles.MODEL, YazgiFiles.CODEC)
        val items = ids.map { ModelRegistry.bundled.byId(it) ?: error("$it not in the lock") }
        val files = items.associate { it.id to File(folder, it.fileName) }
        for (item in items) {
            val f = files.getValue(item.id)
            if (f.length() != item.size) {
                ParcelFileDescriptor.AutoCloseInputStream(uiAutomation.executeShellCommand("cat $src/${item.fileName}")).use { input ->
                    f.outputStream().use { input.copyTo(it, 1 shl 20) }
                }
            }
            if (f.length() != item.size) error("${item.fileName}: ${f.length()} bytes, expected ${item.size}")
        }
        val storage = object : io.github.ahmetdurmus1218.jarvis.ui.ModelStorage {
            override fun isInstalled(item: io.github.ahmetdurmus1218.jarvis.core.models.LockedItem) = files[item.id]?.isFile == true
            override fun pathOf(item: io.github.ahmetdurmus1218.jarvis.core.models.LockedItem) = files.getValue(item.id).absolutePath
            override fun commit(item: io.github.ahmetdurmus1218.jarvis.core.models.LockedItem, tempPath: String) {}
            override fun delete(item: io.github.ahmetdurmus1218.jarvis.core.models.LockedItem) {}
            override fun deleteTemp(tempPath: String) {}
            override fun importedUnverifiedFiles() = emptyList<String>()
            override fun keepUnverified(tempPath: String, fileName: String) {}
            override suspend fun pickAndImport() = io.github.ahmetdurmus1218.jarvis.ui.ImportOutcome.Cancelled
        }
        val whisper = WhisperSpeechInput(AndroidModelStorage(targetContext) { null }, ModelRegistry.bundled) { true }.installedFiles()
            ?: error("Whisper files are not installed")
        val sentence = "Merhaba efendim, ben Rick. Her şey hazır."
        var heardOk = true
        YazgiFiles.open(targetContext.assets, folder, threads = 2).use { synth ->
            for (who in listOf("male-01", "female-02")) {
                val t0 = System.nanoTime()
                val samples = synth.render(sentence, who)
                val ms = (System.nanoTime() - t0) / 1_000_000
                out.putString("render_$who", "${samples.size * 1000L / synth.sampleRate} ms of speech in $ms ms")
                val n = (samples.size.toLong() * 16000 / synth.sampleRate).toInt()
                val pcm = FloatArray(n) { i -> samples[minOf(samples.lastIndex, (i.toLong() * samples.size / n).toInt())] }
                val t = WhisperTranscriber(whisper)
                val text = try { t.transcribe(pcm) } finally { t.close() }
                out.putString("heard_$who", text)
                val norm = Turkish.normalize(text)
                if (!("merhaba" in norm && "hazir" in norm)) heardOk = false
            }
        }
        val tts = PiperSpeechOutput(storage, ModelRegistry.bundled, NoSpeech, openYazgi = { YazgiFiles.open(targetContext.assets, it, threads = 2) })
        val voices = tts.voices()
        out.putString("voices", voices.joinToString { it.id })
        var allSpoke = voices.size == 8
        for (v in voices) {
            tts.choose(v.id)
            tts.speak("Merhaba, ben Rick. Sesim böyle.", 1f)
            val report = tts.lastReport ?: "-"
            out.putString("speak_${v.id}", report)
            if (!report.startsWith("yazgı · ") || "sn ses yapıldı" !in report || report.startsWith("yazgı · ${v.label.removePrefix("yazgı · ")}: 0,")) allSpoke = false
        }
        heardOk && allSpoke
    }

    private object NoSpeech : io.github.ahmetdurmus1218.jarvis.ui.SpeechOutput {
        override val engineName = "-"
        override suspend fun speak(text: String, rate: Float) {}
        override fun stop() {}
    }

    /** The offline map (D146) ON the device: opened from storage without loading it, searched, asked for ways by car and on foot. */
    private fun map(out: Bundle): Boolean {
        val src = args.getString("map") ?: error("-e map <path> missing")
        val dst = File(targetContext.cacheDir, "probe.rickmap")
        ParcelFileDescriptor.AutoCloseInputStream(uiAutomation.executeShellCommand("cat $src")).use { input ->
            dst.outputStream().use { input.copyTo(it) }
        }
        out.putString("map_bytes", dst.length().toString())
        fun <T> timed(name: String, work: () -> T): T { val t = System.nanoTime(); return work().also { out.putString("${name}_ms", ((System.nanoTime() - t) / 1_000_000).toString()) } }
        val tower = io.github.ahmetdurmus1218.jarvis.core.map.LatLon(40.14627, 26.40289)
        val map = timed("open") { io.github.ahmetdurmus1218.jarvis.core.map.RickMap(io.github.ahmetdurmus1218.jarvis.core.map.FileMapBytes(dst)) }
        val found = timed("search") { map.places.find("eceabat", tower) }.firstOrNull() ?: error("Eceabat not found")
        out.putString("found", "${found.title} (${found.line})")
        val near = timed("nearest") { map.places.nearest(io.github.ahmetdurmus1218.jarvis.core.map.PlaceKind.PHARMACY, tower, 3) }
        out.putString("near", near.joinToString(" | ") { "${it.first.title} ${it.second.toInt()} m" })
        val planner = io.github.ahmetdurmus1218.jarvis.core.map.RoutePlanner(map)
        val ways = listOf(io.github.ahmetdurmus1218.jarvis.core.map.Travel.CAR, io.github.ahmetdurmus1218.jarvis.core.map.Travel.FOOT).map { by ->
            val end = if (by == io.github.ahmetdurmus1218.jarvis.core.map.Travel.CAR) found.at else near.first().first.at
            val r = timed("way_$by") { planner.plan(listOf(tower, end), io.github.ahmetdurmus1218.jarvis.core.map.RouteWish(by)) }
            (r as? io.github.ahmetdurmus1218.jarvis.core.map.RouteAnswer.Found)?.routes?.first() ?: error("no way by $by: $r")
        }
        out.putString("ways", ways.joinToString(" | ") { "${it.meters.toInt()} m, ${it.steps.size} steps, ferry ${it.ferry}" })
        dst.delete()
        return ways[0].ferry && ways[0].steps.size > 2 && near.size == 3
    }

    private fun wiki(out: Bundle): Boolean = runBlocking {
        val src = args.getString("zim") ?: error("-e zim <path> missing")
        // The shell (not the app) can read /data/local/tmp: stream the file through it into the app's cache.
        val dst = File(targetContext.cacheDir, "probe.zim")
        ParcelFileDescriptor.AutoCloseInputStream(uiAutomation.executeShellCommand("cat $src")).use { input ->
            dst.outputStream().use { input.copyTo(it) }
        }
        out.putString("zim_bytes", dst.length().toString())
        val wiki = Wikipedia(AndroidZim { dst.absolutePath })
        val t0 = System.nanoTime()
        val hits = wiki.search("Greenhouse gas emissions nedir?")
        val t1 = System.nanoTime()
        out.putString("search_ms", ((t1 - t0) / 1_000_000).toString())
        out.putString("hits", hits.joinToString(" | ") { it.title })
        val titleHit = wiki.search("global warming").firstOrNull()
        out.putString("title_hit", titleHit?.title ?: "-")
        val article = hits.firstOrNull()?.let { wiki.read(it.path) }
        out.putString("article_title", article?.title ?: "-")
        out.putString("article_start", article?.text?.take(200) ?: "-")
        hits.any { it.title == "Greenhouse gas emissions" } &&
            titleHit?.title?.contains("global warming", ignoreCase = true) == true &&
            article != null && "greenhouse" in article.text.lowercase() && "<" !in article.text.take(500)
    }

    /**
     * MediaPipe on the device with the tracking models the app installed through Kapı: real hand
     * photos (MediaPipe's own gesture test images, pushed to /data/local/tmp) must be classified as
     * the right gesture by Rick's core classifier, and the portrait must show exactly one face.
     */
    private fun tracking(out: Bundle): Boolean {
        val dir = args.getString("dir") ?: error("-e dir <path> missing")
        val app = targetContext
        val storage = AndroidModelStorage(app) { null }
        val reg = ModelRegistry.bundled
        fun path(id: String) = reg.lock.items.first { it.id == id }.takeIf { storage.isInstalled(it) }?.let(storage::pathOf)
            ?: error("$id is not installed in the app")
        val trackers = AndroidCamera.Trackers.create(app, path(AndroidCamera.HAND_MODEL), path(AndroidCamera.FACE_MODEL))
            ?: error("tracking models failed to load")
        fun image(name: String): android.graphics.Bitmap {
            val bytes = ParcelFileDescriptor.AutoCloseInputStream(uiAutomation.executeShellCommand("cat $dir/$name")).use { it.readBytes() }
            return android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: error("cannot decode $name")
        }
        val expected = mapOf(
            "thumb_up.jpg" to Gesture.THUMBS_UP, "pointing_up.jpg" to Gesture.POINTING,
            "victory.jpg" to Gesture.VICTORY, "fist.jpg" to Gesture.FIST,
        )
        var ts = 1L
        var ok = true
        trackers.use { t ->
            for ((name, want) in expected) {
                val hands = t.hands(image(name), ts++)
                val got = hands.firstOrNull()?.let(GestureClassifier::classify)
                out.putString(name, "${hands.size} el → ${got ?: "-"}")
                if (got != want) ok = false
            }
            val faces = t.faces(image("portrait.jpg"), ts++)
            out.putString("portrait.jpg", "${faces.size} yüz")
            if (faces.size != 1) ok = false
        }
        return ok
    }

    /** Minimal RIFF reader: finds the "data" chunk of a 16-bit mono 16 kHz WAV. */
    private fun readWav16kMono(bytes: ByteArray): ShortArray {
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        require(String(bytes, 0, 4) == "RIFF" && String(bytes, 8, 4) == "WAVE") { "not a WAV file" }
        var p = 12
        while (p + 8 <= bytes.size) {
            val id = String(bytes, p, 4)
            val len = b.getInt(p + 4)
            if (id == "fmt ") {
                require(b.getShort(p + 10).toInt() == 1 && b.getInt(p + 12) == 16_000 && b.getShort(p + 22).toInt() == 16) {
                    "expected 16 kHz mono 16-bit"
                }
            }
            if (id == "data") {
                val samples = ShortArray(len / 2)
                b.position(p + 8)
                b.asShortBuffer().get(samples)
                return samples
            }
            p += 8 + len + (len and 1)
        }
        error("no data chunk")
    }

    private companion object {
        /** "Merhaba Rick 1453". */
        val QR = """
            #######.###...#...#######
            #.....#..####...#.#.....#
            #.###.#..#.#.#..#.#.###.#
            #.###.#.###...##..#.###.#
            #.###.#.#.#..###..#.###.#
            #.....#.####.##.#.#.....#
            #######.#.#.#.#.#.#######
            ........##.#..##.........
            #...#.###.#####.######..#
            ####.#..#.#....#....#..#.
            .#..#.##.###.######.##...
            ...#...#...###.#......#..
            ##############..###.#.###
            #####...#.#..###....#.#..
            ..#.###.##.....#.#...##..
            ..#..#.#.##.#.###.#...#..
            ##.##.####.#.##.#####.##.
            ........###.#..##...#...#
            #######.#######.#.#.#.#..
            #.....#....#.#.##...#.#..
            #.###.#.#.#.##..#####.#.#
            #.###.#...#..##..###...##
            #.###.#..#.....####..#.#.
            #.....#...#.#.##.###..##.
            #######.####.##..#.##.###
        """.trimIndent()
    }
}
