package io.github.ahmetdurmus1218.jarvis.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import io.github.ahmetdurmus1218.jarvis.core.map.CityAhead
import io.github.ahmetdurmus1218.jarvis.core.map.FileMapBytes
import io.github.ahmetdurmus1218.jarvis.core.map.LatLon
import io.github.ahmetdurmus1218.jarvis.core.map.RickMap
import io.github.ahmetdurmus1218.jarvis.core.map.RouteAnswer
import io.github.ahmetdurmus1218.jarvis.core.map.RoutePlanner
import io.github.ahmetdurmus1218.jarvis.core.llm.MockLlmEngine
import io.github.ahmetdurmus1218.jarvis.ui.AppGraph
import io.github.ahmetdurmus1218.jarvis.ui.JarvisApp
import io.github.ahmetdurmus1218.jarvis.ui.PlatformBridge
import io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisUi
import org.junit.Rule
import org.junit.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The trial app ("Rick Deneme", D164): every new thing can be opened, tried and closed with the samples inside it. */
class TrialUiTest {
    @get:Rule
    val rule = createComposeRule()

    private class Trial(real: PlatformBridge) : PlatformBridge by real {
        override val trial = true
        override fun trialMap() = FileMapBytes(MAP)
        override fun bundledImage(path: String) = File(ASSETS, path).takeIf { path.startsWith("trial/") && it.exists() }
            ?.let { org.jetbrains.skia.Image.makeFromEncoded(it.readBytes()) }?.toComposeImageBitmap() ?: testImage(path)
    }

    private fun seen(text: String) = rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun waitFor(text: String, ms: Long = 15_000) = rule.waitUntil(ms) { seen(text) }
    private fun tap(text: String) { val n = rule.onAllNodesWithText(text).onFirst(); runCatching { n.performScrollTo() }; n.performClick(); rule.waitForIdle() }

    @Test
    fun everySampleOpensAndCloses() {
        val graph = AppGraph(Trial(AppUiTest.UiTestBridge()), MockLlmEngine(tokenDelayMs = 0))
        rule.setContent { Box(Modifier.size(420.dp, 860.dp).testTag("app")) { JarvisApp(graph) { "2 Kas 2026 14:05" } } }
        // The trial app opens with the list, not with the wizard: there is nothing to install in it.
        waitFor("Yenilikleri dene")
        assertTrue(!seen("Kurulum sihirbazı"))

        tap("Mars")
        waitFor("Phobos ve Deimos.")
        waitFor("Kopyala")
        tap("Başka bir soru")
        waitFor("100 °C")

        // The puzzle with one square left, and the bills that are only samples.
        tap("Bulmacayı aç")
        waitFor("Kare karalamaca")
        tap("KAPAT")
        tap("Cüzdanı aç")
        waitFor("Elektrik")
        assertTrue(graph.bills.items().isEmpty(), "the user's own bills are not touched")
        // The back key closes the wallet, not the whole list.
        rule.runOnIdle { JarvisUi.backHandler!!.invoke() }
        rule.waitUntil(5_000) { !seen("FATURALARIM") }
        assertTrue(seen("Yenilikleri dene"))
        rule.runOnIdle { JarvisUi.backHandler!!.invoke() }
        rule.waitUntil(5_000) { !seen("Yenilikleri dene") }
    }

    /** The sheet once opened behind the list: a real tap on it is the proof that it lies on top. */
    @Test
    fun theWheelOpensOverTheList() {
        val graph = AppGraph(Trial(AppUiTest.UiTestBridge()), MockLlmEngine(tokenDelayMs = 0))
        rule.setContent { Box(Modifier.size(420.dp, 860.dp).testTag("app")) { JarvisApp(graph) { "2 Kas 2026 14:05" } } }
        waitFor("Yenilikleri dene")
        tap("Çarkı aç")
        waitFor("Diğer")
        tap("Yapılacaklar")
        waitFor("YAPILACAKLAR")
        assertTrue(!seen("Yenilikleri dene"), "what was chosen must not stay behind the list")
    }

    @Test
    fun theWayFliesThroughTheCityOfTheMapInside() {
        val graph = AppGraph(Trial(AppUiTest.UiTestBridge()), MockLlmEngine(tokenDelayMs = 0))
        rule.setContent { Box(Modifier.size(420.dp, 860.dp).testTag("app")) { JarvisApp(graph) { "2 Kas 2026 14:05" } } }
        waitFor("Yenilikleri dene")
        tap("Haritada göster")
        waitFor("3B uçuş", 30_000)
        rule.waitUntil(15_000) { rule.onAllNodesWithText("3B uçuş").onFirst().performClick(); seen("Haritaya dön") }
        assertTrue(seen("temsilidir"), "the heights are not the real ones, and it says so")
        tap("Haritaya dön")
        rule.waitUntil(5_000) { !seen("Haritaya dön") }
    }

    @Test
    fun theCityComesFromTheMap() {
        val map = RickMap(FileMapBytes(MAP))
        val r = (RoutePlanner(map).plan(listOf(LatLon(40.1420, 26.4060), LatLon(40.1553, 26.4142))) as RouteAnswer.Found).routes.first()
        val c = assertNotNull(CityAhead.of(map, r))
        assertTrue(c.blocks.size in 50..340, "${c.blocks.size}")
        assertTrue(c.streets.size > 50)
        assertTrue(!c.whole && c.meters in 700.0..1000.0, "${c.meters}")
        // A short way is shown whole.
        val short = (RoutePlanner(map).plan(listOf(LatLon(40.1520, 26.4100), LatLon(40.1553, 26.4142))) as RouteAnswer.Found).routes.first()
        assertEquals(true, CityAhead.of(map, short)?.whole)
    }

    private companion object {
        val ASSETS: File = listOf(File("../trial/assets"), File("trial/assets")).first { it.isDirectory }
        val MAP = File(ASSETS, "trial/canakkale.rickmap")
    }
}
