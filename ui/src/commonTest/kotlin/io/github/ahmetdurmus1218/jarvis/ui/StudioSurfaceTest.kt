package io.github.ahmetdurmus1218.jarvis.ui

import io.github.ahmetdurmus1218.jarvis.core.studio.Studio
import io.github.ahmetdurmus1218.jarvis.ui.studio.StudioEvent
import io.github.ahmetdurmus1218.jarvis.ui.studio.StudioModel
import io.github.ahmetdurmus1218.jarvis.ui.studio.WebStudioSurface
import kotlinx.coroutines.test.runTest
import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StudioSurfaceTest {
    @Test
    fun pageMessagesAreRead() {
        assertEquals(StudioEvent.Ready("187"), StudioEvent.parse("ready", """{"three":"187"}"""))
        assertEquals(StudioEvent.Stats(60, 12), StudioEvent.parse("stats", """{"fps":60,"objects":12}"""))
        assertEquals(StudioEvent.Loaded(3, "chart"), StudioEvent.parse("loaded", """{"objects":3,"mode":"chart"}"""))
        val png = assertIs<StudioEvent.Png>(StudioEvent.parse("png", Base64.encode(byteArrayOf(1, 2, 3))))
        assertContentEquals(byteArrayOf(1, 2, 3), png.bytes)
        assertEquals(StudioEvent.Error("glb-2d"), StudioEvent.parse("error", "glb-2d"))
        assertNull(StudioEvent.parse("unknown", "{}"))
        assertNull(StudioEvent.parse("stats", "not json"))
        // The PC's bridge: one JSON text, as the webview passes it (an array of the JS arguments).
        val desktop = """["{\"type\":\"stats\",\"data\":\"{\\\"fps\\\":30,\\\"objects\\\":2}\"}"]"""
        assertEquals(StudioEvent.Stats(30, 2), StudioEvent.parseEnvelope(desktop))
        assertEquals(StudioEvent.Error("x"), StudioEvent.parseEnvelope("""{"type":"error","data":"x"}"""))
    }

    @Test
    fun sceneTextReachesThePageAsAStringNeverAsCode() {
        val js = WebStudioSurface.call("load", """{"title":"a\"); alert(1); //</script>"}""")
        assertTrue(js.startsWith("window.Studio.load(\""))
        assertTrue(js.endsWith("\")"))
        assertFalse(js.contains("</script>"))
        assertFalse(Regex("[^\\\\]\"\\);").containsMatchIn(js.removeSuffix("\")")))
    }

    private class Fake : WebStudioSurface() {
        val ran = mutableListOf<String>()
        override fun evalJs(script: String) { ran += script }
        @androidx.compose.runtime.Composable override fun Content(modifier: androidx.compose.ui.Modifier) {}
        override fun dispose() {}
    }

    @Test
    fun previewUsesOnlyNumbersAndColors() {
        val f = Fake()
        f.receive(StudioEvent.Ready("187"))
        f.seek(1500, false)
        assertEquals("window.Studio.seek(1000,false)", f.ran.single())
        f.poster(listOf("#123456", "#000000"))
        f.poster(listOf("bad"))
        assertEquals(1, f.ran.size)
        f.poster(listOf("#123456"))
        assertTrue(f.ran.last().startsWith("window.Studio.poster("))
        assertEquals(StudioEvent.Playhead(250, true), StudioEvent.parse("playhead", """{"permille":250,"playing":true}"""))
    }

    @Test
    fun callsWaitUntilThePageIsReady() {
        val f = Fake()
        f.theme("{}")
        f.load("""{"title":"1"}""")
        f.load("""{"title":"2"}""")
        f.exportPng()
        assertTrue(f.ran.isEmpty())
        f.receive(StudioEvent.Ready("187"))
        assertEquals(listOf("""window.Studio.theme("{}")""", """window.Studio.load("{\"title\":\"2\"}")"""), f.ran)
        f.exportPng()
        assertEquals("window.Studio.exportPng()", f.ran.last())
    }

    @Test
    fun reopeningAnEarlierDrawingIsUndoable() = runTest {
        val m = StudioModel(Studio(model = { null }, clock = { 0L }))
        m.draw("güneş sistemini çiz")
        val first = m.scene.value!!
        m.draw("Mars'ı mavi yap")
        val second = m.scene.value!!
        assertTrue(first != second)
        m.select(first)
        assertEquals(first, m.scene.value)
        assertTrue(m.undo())
        assertEquals(second, m.scene.value)
    }

    @Test
    fun theStudioKeepsHistoryAndUndo() = runTest {
        val m = StudioModel(Studio(model = { null }, clock = { 0L }))
        m.draw("güneş sistemini çiz")
        m.draw("Mars'ı mavi yap")
        assertEquals(2, m.history.value.size)
        assertEquals(Studio.How.EDIT, m.history.value.last().how)
        assertTrue(m.undo())
        assertEquals("#D9643A", m.scene.value!!.objects.first { it.label == "Mars" }.color)
        m.draw("uzay gemisi çiz") // nothing drawn without a model: the drawing stays
        assertEquals("Güneş sistemi", m.scene.value?.title)
    }

    @Test
    fun aDrawingOutlivesRickBeingClosed() = runTest {
        val disk = mutableMapOf<String, String>()
        val store = object : io.github.ahmetdurmus1218.jarvis.core.knowledge.TextStore {
            override fun read(name: String) = disk[name]
            override fun write(name: String, text: String) { disk[name] = text }
        }
        val first = StudioModel(Studio(model = { null }, clock = { 0L }), store)
        first.draw("güneş sistemini çiz")
        assertEquals("", disk[StudioModel.PENDING], "done: nothing left half-way")
        // Android ends Rick in the background: the picture is still there at the next start.
        val again = StudioModel(Studio(model = { null }, clock = { 0L }), store)
        assertEquals("Güneş sistemi", again.scene.value?.title)
        assertNull(again.interrupted.value)
        // Rick ended in the middle of a drawing: it is offered again, not redone by itself.
        disk[StudioModel.PENDING] = "kedi resmi çiz"
        val cut = StudioModel(Studio(model = { null }, clock = { 0L }), store)
        assertEquals("kedi resmi çiz", cut.interrupted.value)
        cut.dismissInterrupted()
        assertNull(StudioModel(Studio(model = { null }, clock = { 0L }), store).interrupted.value)
        cut.clear()
        assertNull(StudioModel(Studio(model = { null }, clock = { 0L }), store).scene.value)
    }
}
