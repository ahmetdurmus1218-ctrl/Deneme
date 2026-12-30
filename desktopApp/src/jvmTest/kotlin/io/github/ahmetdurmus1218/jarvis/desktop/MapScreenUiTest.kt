package io.github.ahmetdurmus1218.jarvis.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import io.github.ahmetdurmus1218.jarvis.core.map.LatLon
import io.github.ahmetdurmus1218.jarvis.core.map.MapEnd
import io.github.ahmetdurmus1218.jarvis.core.map.Travel
import io.github.ahmetdurmus1218.jarvis.core.models.Platform
import io.github.ahmetdurmus1218.jarvis.ui.MapHub
import io.github.ahmetdurmus1218.jarvis.ui.map.MapScreen
import io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisTheme
import org.junit.Rule
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.test.fail

/** The map screen with a real small map, used as a person would: search, place, way, drive (D146). Pictures: 60-… (phone), 61-… (PC). */
@OptIn(ExperimentalTestApi::class)
class MapScreenUiTest {
    @get:Rule
    val rule = createComposeRule()
    private val outDir = File("build/ui-screens").apply { mkdirs() }
    private lateinit var hub: MapHub

    private fun picture(): BufferedImage {
        rule.waitForIdle()
        val img = rule.onNodeWithTag("app").captureToImage().toAwtImage()
        return BufferedImage(img.width, img.height, BufferedImage.TYPE_INT_RGB).also { it.createGraphics().apply { drawImage(img, 0, 0, null); dispose() } }
    }

    /** The map is drawn in the background: two equal pictures in a row mean it is finished. */
    private fun shot(name: String): BufferedImage {
        var last = picture()
        for (i in 0 until 24) {
            Thread.sleep(250)
            val next = picture()
            // A few points may differ: the writing mark blinks.
            val same = (0 until next.width step 7).sumOf { x -> (0 until next.height step 7).count { y -> next.getRGB(x, y) != last.getRGB(x, y) } } < 12
            last = next
            if (same && i >= 2) break
        }
        ImageIO.write(last, "jpg", File(outDir, "$name.jpg"))
        val colours = HashSet<Int>(); for (x in 0 until last.width step 3) for (y in 0 until last.height step 3) colours += last.getRGB(x, y)
        assertTrue(colours.size > 150, "$name: the map is drawn (${colours.size} colours)")
        return last
    }

    private fun sees(t: String) = rule.onAllNodesWithText(t, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun seesSign(t: String) = rule.onAllNodesWithContentDescription(t).fetchSemanticsNodes().isNotEmpty()
    private fun wait(t: String, what: () -> Boolean) {
        val until = System.currentTimeMillis() + 15_000
        while (true) {
            rule.waitForIdle()
            if (what()) return
            if (System.currentTimeMillis() > until) break
            rule.mainClock.advanceTimeByFrame(); Thread.sleep(20)
        }
        runCatching { ImageIO.write(picture(), "jpg", File(outDir, "fail-harita.jpg")) }
        fail("$t: ${hub.desk.state.value.let { s -> "ready ${s.ready} ends ${s.ends} notice ${s.notice} routes ${s.routes.size} found ${s.found.size}" }}")
    }
    private fun press(t: String) { wait(t) { sees(t) }; rule.onAllNodesWithText(t, substring = true)[0].performClick() }
    private fun sign(t: String) { wait(t) { seesSign(t) }; rule.onAllNodesWithContentDescription(t)[0].performClick() }

    private fun show(phone: MapTestKit.Phone, width: Int, height: Int, theme: String = "") {
        rule.setContent {
            JarvisTheme(theme) {
                val scope = rememberCoroutineScope()
                val h = remember { MapHub(phone, listOf(MapTestKit.item), MapHub.TextFiles(phone.files::read, phone.files::write), scope).also { hub = it } }
                Box(Modifier.size(width.dp, height.dp).testTag("app")) {
                    MapScreen(h, phone.platform == Platform.ANDROID, { "22 Ara 2026 14:35:07" }, { 0L }, {}, null, if (phone.platform == Platform.ANDROID) ({ _ -> }) else null, {}) {}
                }
            }
        }
    }

    @Test
    fun onThePhone() {
        val gps = MapTestKit.Gps()
        show(MapTestKit.Phone(gps), 411, 760)
        wait("position") { hub.desk.state.value.fix != null }
        shot("60-harita-a-konum")

        // Searching with a typing slip.
        sign("Ara")
        rule.onNode(hasSetTextAction()).performTextInput("seramk muz")
        wait("search") { sees("Seramik Müzesi") }
        shot("60-harita-b-arama")
        rule.onAllNodesWithText("Seramik Müzesi")[0].performClick()
        wait("place card") { hub.desk.state.value.picked != null && sees("Yol tarifi") }
        shot("60-harita-c-yer")

        press("Yol tarifi")
        wait("ways") { hub.desk.state.value.route != null && sees("Başlat") }
        shot("60-harita-d-rota")
        assertTrue(sees("varış 14:35"), "the time of arrival, not its seconds")
        press("Adımlar")
        shot("60-harita-e-adimlar")
        press("Yolları göster")
        // "Yolu üç boyutlu göster": the flight comes up without a tap (D166), and goes with one.
        rule.runOnIdle { hub.flyNow.value = true }
        wait("flight") { rule.onAllNodesWithContentDescription("Yolun üç boyutlu uçuşu", substring = true).fetchSemanticsNodes().isNotEmpty() }
        rule.runOnIdle { hub.flight.value = null }
        assertFalse(hub.flyNow.value)
        // On foot is another way.
        val byCar = hub.desk.state.value.route!!
        press("Yaya")
        wait("on foot") { hub.desk.state.value.route.let { it != null && it.by == Travel.FOOT } }
        assertTrue(hub.desk.state.value.route!!.seconds > byCar.seconds)
        press("Araç")
        wait("by car") { hub.desk.state.value.route?.by == Travel.CAR && !hub.desk.state.value.busy }

        press("Başlat")
        wait("driving") { hub.desk.state.value.driving && seesSign("Yol tarifini bitir") }
        val r = hub.desk.state.value.route!!
        fun drive(from: Double, to: Double) = gps.driveIn(r, 45.0, from, to) { step -> rule.runOnUiThread { step() }; rule.mainClock.advanceTimeByFrame() }
        drive(0.0, 350.0)
        shot("60-harita-f-surus")
        assertTrue(sees("km/sa"))
        sign("Gündüz görünümü")
        drive(350.0, 700.0)
        shot("60-harita-g-surus-gunduz")
        // Moving the map by hand stops following; "Ortala" goes back to the car.
        rule.onNodeWithTag("app").performTouchInput { down(Offset(200f, 420f)); repeat(12) { moveBy(Offset(9f, 9f)) }; up() }
        wait("free map") { sees("Ortala") }
        press("Ortala")
        drive(700.0, r.meters + 5)
        wait("arrived") { sees("Hedefinize vardınız") }
        shot("60-harita-h-varis")
        sign("Yol tarifini bitir")
        wait("ended") { !hub.desk.state.value.driving && hub.desk.state.value.routes.isEmpty() && seesSign("Haritada ara") }
        rule.waitForIdle()
        press("Eczane")
        wait("pharmacies") { hub.desk.state.value.found.isNotEmpty() && sees("en yakınlar") }
        shot("60-harita-i-eczane")
    }

    @Test
    fun onThePc() {
        show(MapTestKit.Phone(null, platform = Platform.DESKTOP), 1020, 760)
        wait("map") { seesSign("Haritada ara") }
        val before = shot("61-harita-a-pc")
        rule.onNodeWithTag("app").performMouseInput { moveTo(Offset(800f, 380f)); scroll(-6f) }
        val after = shot("61-harita-b-yakin")
        assertTrue((0 until after.width step 11).any { x -> before.getRGB(x, 380) != after.getRGB(x, 380) }, "the wheel zooms")
        // There is no position on the PC: both ends are chosen.
        rule.runOnIdle { hub.desk.setEnds(listOf(MapEnd("Saat Kulesi", MapTestKit.clockTower), MapEnd("Gelibolu Yarımadası Tanıtım Merkezi", LatLon(40.1912, 26.3500)))) }
        wait("ways") { hub.desk.state.value.route != null }
        assertTrue(hub.desk.state.value.route!!.ferry, "over the strait")
        shot("61-harita-c-rota")
        assertFalse(sees("Başlat"), "a PC does not drive")
        rule.onNodeWithTag("app").performTouchInput { down(Offset(820f, 420f)); advanceEventTime(900); up() }
        wait("a held point is chosen") { hub.desk.state.value.picked != null }
    }

    /** The file is looked at again just when the map opens (2026-12-23): two drawings at once drew each other's roads. */
    @Test
    fun openedAnewWhileItIsDrawn() {
        show(MapTestKit.Phone(MapTestKit.Gps()), 411, 760)
        wait("position") { hub.desk.state.value.fix != null }
        val calm = shot("60-harita-j-sakin")
        fun differ(now: BufferedImage) = (0 until now.width step 3).sumOf { x -> (0 until now.height step 3).count { y -> now.getRGB(x, y) != calm.getRGB(x, y) } }
        repeat(14) { round ->
            repeat(2) { i -> rule.runOnUiThread { hub.refresh(); hub.desk.show(emptyList(), "$round $i") }; rule.mainClock.advanceTimeByFrame(); rule.waitForIdle(); Thread.sleep(round * 2L) }
            // Finished when it looks as before; a picture with foreign roads would stay as it is.
            val until = System.currentTimeMillis() + 3_000
            while (differ(picture()) >= calm.width * calm.height / 900 && System.currentTimeMillis() < until) Thread.sleep(60)
            val now = picture()
            if (differ(now) >= calm.width * calm.height / 900) { ImageIO.write(now, "jpg", File(outDir, "fail-harita-k.jpg")); fail("round $round: ${differ(now)} points differ") }
        }
    }

    @Test
    fun withoutTheFileItIsOffered() {
        show(MapTestKit.Phone(MapTestKit.Gps(), installed = false), 411, 760)
        wait("offer") { sees("Haritayı indir · 1,1 GB") }
        assertNotNull(MapTestKit.item)
        assertEquals(false, hub.desk.state.value.ready)
    }
}
