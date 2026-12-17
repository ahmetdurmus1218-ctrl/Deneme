package io.github.ahmetdurmus1218.jarvis.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.layout.onSizeChanged
import io.github.ahmetdurmus1218.jarvis.core.llm.ChatMessage
import io.github.ahmetdurmus1218.jarvis.core.llm.GenerationConfig
import io.github.ahmetdurmus1218.jarvis.core.llm.LlmEngine
import io.github.ahmetdurmus1218.jarvis.core.workshop.BoxHost
import io.github.ahmetdurmus1218.jarvis.ui.AppGraph
import io.github.ahmetdurmus1218.jarvis.ui.JarvisApp
import io.github.ahmetdurmus1218.jarvis.ui.workshop.WorkshopBoxPlatform
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test

/**
 * The code workshop (D90) on a phone-sized and a PC-sized window, for the gallery. The brain is scripted
 * (its first answer has a bug, its fix does not); the closed box is real: every check and every program
 * shown runs in Chromium through tools/workshop-render.cjs, with the same page, CSP and Python runtime
 * the apps use. Skipped where node + Playwright or the bundled runtime are missing.
 */
@OptIn(ExperimentalTestApi::class)
class WorkshopUiTest {
    private val outDir = File("build/ui-screens").apply { mkdirs() }
    private val runtime = File("../build/generated/pyodide/workshop/pyodide")
    private val script = File("../tools/workshop-render.cjs")

    private fun ComposeUiTest.shot(name: String) {
        waitForIdle()
        val img = onNodeWithTag("app").captureToImage().toAwtImage()
        val rgb = BufferedImage(img.width, img.height, BufferedImage.TYPE_INT_RGB)
        rgb.createGraphics().apply { drawImage(img, 0, 0, null); dispose() }
        ImageIO.write(rgb, "jpg", File(outDir, "$name.jpg"))
    }

    private fun ComposeUiTest.waitForText(text: String, timeout: Long = 60_000) {
        try {
            waitUntil(timeoutMillis = timeout) { onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
        } catch (e: Throwable) {
            shot("fail-workshop-${text.filter { it.isLetterOrDigit() }.take(20)}")
            throw e
        }
    }

    /** Runs a page in Chromium; returns its messages and, if [png] is given, a picture of it. */
    private fun chromium(html: String, csp: String, png: File?, w: Int, h: Int): List<String> {
        val dir = File("build/workshop-render").apply { mkdirs() }
        val page = File.createTempFile("page", ".html", dir).apply { writeText(html) }
        val cspFile = File.createTempFile("csp", ".txt", dir).apply { writeText(csp) }
        val p = ProcessBuilder("node", script.absolutePath, page.absolutePath, cspFile.absolutePath, png?.absolutePath ?: "-", "$w", "$h", runtime.absolutePath)
            .redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readLines()
        p.waitFor()
        page.delete(); cspFile.delete()
        return out.filter { it.startsWith("MSG ") }.map { it.removePrefix("MSG ") }
    }

    private inner class ChromiumBox : WorkshopBoxPlatform {
        override val host = object : BoxHost {
            override fun pythonInstalled() = true
            override suspend fun open(html: String, csp: String, onMessage: (String) -> Unit) {
                val messages = withContext(Dispatchers.IO) { chromium(html, csp, null, 412, 800) }
                messages.forEach(onMessage)
            }
            override suspend fun close() {}
        }

        @Composable
        override fun ProgramView(html: String, csp: String, onMessage: (String) -> Unit, modifier: Modifier) {
            val size = remember { androidx.compose.runtime.mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
            val picture = remember(html, size.value) {
                if (size.value.width < 50) null
                else File(outDir, "program-${html.hashCode()}.png").let { f ->
                    chromium(html, csp, f, size.value.width, size.value.height)
                    runCatching { ImageIO.read(f).toComposeImageBitmap() }.getOrNull()
                }
            }
            Box(modifier.background(androidx.compose.ui.graphics.Color.Black).onSizeChanged { size.value = it }, contentAlignment = Alignment.Center) {
                if (picture != null) Image(picture, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                else Text("…")
            }
        }
    }

    /** A brain that writes [answers] in turn, waiting for [gate] before the first one. */
    private class ScriptedBrain(private val answers: List<String>, val gate: CompletableDeferred<Unit> = CompletableDeferred()) : LlmEngine {
        override val id = "script"
        var calls = 0
        override fun stream(messages: List<ChatMessage>, config: GenerationConfig): Flow<String> = flow {
            if (calls == 0) gate.await()
            val a = answers[minOf(calls, answers.lastIndex)]
            calls++
            a.chunked(400).forEach { emit(it) }
        }
    }

    private fun ready(): Boolean = runtime.isDirectory && script.isFile && runCatching {
        ProcessBuilder("node", "-e", "require('playwright')").start().waitFor() == 0
    }.getOrDefault(false)

    private fun graph(brain: LlmEngine): AppGraph {
        val bridge = AppUiTest.UiTestBridge().apply { box = ChromiumBox() }
        val g = AppGraph(bridge, brain, realEngine = { brain })
        g.settings.update { it.copy(wizardDone = true, handsFree = false, city = "Manisa") }
        return g
    }

    @Test
    fun aShoppingListIsWrittenFixedAndUsedOnAPhone() {
        if (!ready()) { println("skipped: no node/Playwright or runtime"); return }
        val brain = ScriptedBrain(listOf(ShoppingList.buggy, ShoppingList.fixed))
        runDesktopComposeUiTest(412, 880) {
            val graph = graph(brain)
            setContent { Box(Modifier.fillMaxSize().testTag("app")) { JarvisApp(graph) { "14:05" } } }
            waitForText("Hazır · internetsiz")
            onNodeWithContentDescription("Araçlar").performClick()
            onNodeWithText("Atölye").performClick()
            waitForText("Ne yapalım?")
            shot("31a-atolye-telefon-bos")
            onNodeWithContentDescription("Örn: market listesi, KDV hesaplayıcı, çarpım tablosu oyunu")
                .performTextInput("Market listesi yap: ürün ekleyeyim, alınanları işaretleyeyim, alınanları temizleyeyim")
            onNodeWithText("Yaz").performClick()
            waitForText("Yazıyor…")
            shot("31b-atolye-telefon-yaziyor")
            brain.gate.complete(Unit)
            waitForText("Hazır", timeout = 180_000)
            shot("31c-atolye-telefon-program")
            onNodeWithText("Ayrıntılar").performClick()
            waitForText("Kontroller")
            shot("31d-atolye-telefon-ayrintilar")
            onNodeWithContentDescription("Geri").performClick()
            waitForText("Ne yapalım?")
            shot("31e-atolye-telefon-liste")
        }
    }

    @Test
    fun chatCreatesASavedWorkshopProjectAndReopensItsCheckedProgram() {
        if (!ready()) { println("skipped: no node/Playwright or runtime"); return }
        val brain = ScriptedBrain(listOf(ShoppingList.buggy, ShoppingList.fixed))
        runDesktopComposeUiTest(412, 880) {
            val graph = graph(brain)
            graph.settings.update { it.copy(saveChats = true) }
            setContent { Box(Modifier.fillMaxSize().testTag("app")) { JarvisApp(graph) { "14:05" } } }
            waitForText("Hazır · internetsiz")
            runOnIdle {
                graph.shownController!!.sendTyped("Market listesi uygulaması yap")
            }
            waitForText("Atölye'de incele")
            onNodeWithText("Atölye'de incele").performClick()
            waitForText("Yazıyor…")
            val id = graph.workshop.open.value!!.id
            waitUntil(timeoutMillis = 10_000) { graph.shownController?.chatId?.value != null }
            val chatId = graph.shownController!!.chatId.value!!
            onNodeWithContentDescription("Geri").performClick()
            waitForText("Ne yapalım?")
            onNodeWithContentDescription("Geri").performClick()
            waitForText("Atölye'de incele")
            brain.gate.complete(Unit)
            waitForText("Aç", timeout = 180_000)
            runOnIdle { graph.shownController!!.openChat(chatId) }
            waitForText("Aç")
            onNodeWithText("Aç").performClick()
            waitForText("Hazır")
            kotlin.test.assertEquals(id, graph.workshop.open.value?.id)
            onNodeWithText("Ayrıntılar").performClick()
            waitForText("Kontroller")
        }
    }

    @Test
    fun aPythonProgramOnThePc() {
        if (!ready()) { println("skipped: no node/Playwright or runtime"); return }
        val brain = ScriptedBrain(listOf(Budget.files), CompletableDeferred(Unit))
        runDesktopComposeUiTest(1280, 800) {
            val graph = graph(brain)
            setContent { Box(Modifier.fillMaxSize().testTag("app")) { JarvisApp(graph) { "14:05" } } }
            waitForText("Hazır · internetsiz")
            onNodeWithContentDescription("Araçlar").performClick()
            onNodeWithText("Atölye").performClick()
            waitForText("Ne yapalım?")
            onNodeWithText("Python").performClick()
            onNodeWithContentDescription("Örn: market listesi, KDV hesaplayıcı, çarpım tablosu oyunu")
                .performTextInput("Aylık bütçemi özetleyen bir Python programı yaz")
            onNodeWithText("Yaz").performClick()
            waitForText("Hazır", timeout = 180_000)
            shot("31f-atolye-pc-python")
            onNodeWithText("Ayrıntılar").performClick()
            waitForText("Kontroller")
            shot("31g-atolye-pc-ayrintilar")
        }
    }

    /** What a brain might write for "market listesi": the first answer counts the bought items wrong. */
    private object ShoppingList {
        private val html = """
            <!doctype html>
            <html lang="tr">
            <head>
              <meta charset="utf-8">
              <title>Market listesi</title>
              <link rel="stylesheet" href="style.css">
            </head>
            <body>
              <main>
                <h1>Market listesi</h1>
                <form id="form">
                  <input id="urun" placeholder="Ürün ekleyin…" autocomplete="off">
                  <button id="ekle" type="submit">Ekle</button>
                </form>
                <ul id="liste"></ul>
                <p id="ozet"></p>
                <button id="temizle" class="ikincil">Alınanları temizle</button>
              </main>
              <script src="app.js"></script>
            </body>
            </html>
        """.trimIndent()

        private val css = """
            * { box-sizing: border-box; }
            body { margin: 0; background: #0E0F11; color: #F5F5F7; font: 17px/1.4 system-ui, sans-serif; }
            main { max-width: 560px; margin: 0 auto; padding: 24px 18px; }
            h1 { font-size: 28px; margin: 4px 0 18px; }
            form { display: flex; gap: 10px; }
            input { flex: 1; background: #17181B; color: #F5F5F7; border: 1px solid #2A2B30; border-radius: 14px; padding: 14px; font-size: 17px; }
            button { background: #EF2D38; color: #fff; border: 0; border-radius: 14px; padding: 14px 18px; font-size: 17px; font-weight: 600; }
            button.ikincil { background: #202125; color: #F5F5F7; width: 100%; margin-top: 8px; }
            ul { list-style: none; padding: 0; margin: 18px 0 8px; }
            li { display: flex; align-items: center; gap: 12px; background: #17181B; border-radius: 14px; padding: 14px; margin-bottom: 8px; }
            li input { flex: none; width: 22px; height: 22px; accent-color: #EF2D38; }
            li.alindi span { color: #9A9BA3; text-decoration: line-through; }
            #ozet { color: #9A9BA3; }
        """.trimIndent()

        private fun js(bug: Boolean) = """
            const liste = JSON.parse(localStorage.getItem('liste') || '[]');
            if (liste.length === 0) liste.push({ ad: 'Ekmek', alindi: true }, { ad: 'Süt', alindi: false }, { ad: 'Domates', alindi: false });

            function kaydet() { localStorage.setItem('liste', JSON.stringify(liste)); }

            function ciz() {
              const ul = document.getElementById('liste');
              ul.innerHTML = '';
              liste.forEach((u, i) => {
                const li = document.createElement('li');
                li.className = u.alindi ? 'alindi' : '';
                const kutu = document.createElement('input');
                kutu.type = 'checkbox'; kutu.checked = u.alindi; kutu.id = 'k' + i;
                kutu.addEventListener('change', () => { u.alindi = kutu.checked; kaydet(); ciz(); });
                const ad = document.createElement('span'); ad.textContent = u.ad;
                li.append(kutu, ad); ul.append(li);
              });
              const alinan = ${if (bug) "liste.length" else "liste.filter(u => u.alindi).length"};
              document.getElementById('ozet').textContent = liste.length + ' ürün · ' + alinan + ' alındı';
            }

            document.getElementById('form').addEventListener('submit', e => {
              e.preventDefault();
              const kutu = document.getElementById('urun');
              const ad = kutu.value.trim();
              if (!ad) return;
              liste.push({ ad, alindi: false }); kutu.value = ''; kaydet(); ciz();
            });
            document.getElementById('temizle').addEventListener('click', () => {
              for (let i = liste.length - 1; i >= 0; i--) if (liste[i].alindi) liste.splice(i, 1);
              kaydet(); ciz();
            });
            ciz();
        """.trimIndent()

        private val tests = """
            test('Başta üç ürün var', () => { expect($$('#liste li')).toHaveLength(3); });
            test('Özet alınanları doğru sayar', () => { expect(text('#ozet')).toBe('3 ürün · 1 alındı'); });
            test('Ürün eklenir', () => { type('#urun', 'Peynir'); click('#ekle'); expect(text('#liste')).toContain('Peynir'); expect(val('#urun')).toBe(''); });
            test('Boş ürün eklenmez', () => { type('#urun', '   '); click('#ekle'); expect($$('#liste li')).toHaveLength(4); });
            test('İşaretlenen ürün alındı olur', () => { click('#k1'); expect(text('#ozet')).toBe('4 ürün · 2 alındı'); });
            test('Alınanlar temizlenir', () => { click('#temizle'); expect($$('#liste li')).toHaveLength(2); expect(text('#ozet')).toBe('2 ürün · 0 alındı'); });
        """.trimIndent()

        private fun files(bug: Boolean) = listOf("index.html" to html, "style.css" to css, "app.js" to js(bug), "tests.js" to tests)
            .joinToString("\n") { (n, t) -> "<<<FILE $n>>>\n$t\n<<<END>>>" }

        val buggy = files(bug = true)
        val fixed = "<<<FILE app.js>>>\n${js(bug = false)}\n<<<END>>>"
    }

    private object Budget {
        val files = """
            <<<FILE main.py>>>
            GELIRLER = {"Maaş": 42000, "Kira geliri": 6500}
            GIDERLER = {"Kira": 15000, "Market": 9200, "Faturalar": 3100, "Ulaşım": 2400, "Eğlence": 1800}


            def toplam(kalemler):
                return sum(kalemler.values())


            def oran(parca, butun):
                return round(parca * 100 / butun, 1) if butun else 0.0


            def tablo(baslik, kalemler, butun):
                satirlar = [baslik, "-" * 36]
                for ad, tutar in sorted(kalemler.items(), key=lambda p: -p[1]):
                    satirlar.append(f"{ad:<14}{tutar:>10,.0f} TL  %{oran(tutar, butun):>5}".replace(",", "."))
                return "\n".join(satirlar)


            if __name__ == "__main__":
                gelir, gider = toplam(GELIRLER), toplam(GIDERLER)
                print("AYLIK BÜTÇE ÖZETİ\n")
                print(tablo("Gelirler", GELIRLER, gelir))
                print()
                print(tablo("Giderler", GIDERLER, gelir))
                print("-" * 36)
                print(f"Kalan: {gelir - gider:,.0f} TL (gelirin %{oran(gelir - gider, gelir)}'i)".replace(",", "."))
            <<<END>>>
            <<<FILE tests.py>>>
            from main import toplam, oran, GELIRLER, GIDERLER


            def test_gelir():
                ""${'"'}Gelirler toplanır""${'"'}
                assert toplam(GELIRLER) == 48500


            def test_gider():
                ""${'"'}Giderler toplanır""${'"'}
                assert toplam(GIDERLER) == 31500


            def test_oran():
                ""${'"'}Yüzde doğru hesaplanır""${'"'}
                assert oran(15000, 48500) == 30.9


            def test_sifir():
                ""${'"'}Sıfıra bölme olmaz""${'"'}
                assert oran(5, 0) == 0.0
            <<<END>>>
        """.trimIndent()
    }
}
