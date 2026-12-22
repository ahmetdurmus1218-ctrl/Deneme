package io.github.ahmetdurmus1218.jarvis.desktop

import io.github.ahmetdurmus1218.jarvis.core.map.PlaceKind
import io.github.ahmetdurmus1218.jarvis.ui.MapHub
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MapDeleteTest {
    /** "Sil" on the Models screen while the map has been used: the file is really gone (Windows keeps open files). */
    @Test
    fun theMapCanBeDeletedAfterItWasUsed() {
        val dir = java.nio.file.Files.createTempDirectory("map-delete").toFile()
        val models = File(dir, "models").apply { mkdirs() }
        val f = File(models, MapTestKit.item.fileName).also { MapTestKit.file.copyTo(it) }
        val storage = DesktopModelStorage(models, File(dir, "partial")) { emptyList() }
        val scope = CoroutineScope(SupervisorJob())
        val phone = MapTestKit.Phone(MapTestKit.Gps(), opens = f)
        val hub = MapHub(phone, listOf(MapTestKit.item), MapHub.TextFiles(phone.files::read, phone.files::write), scope)
        assertTrue(hub.ready())
        runBlocking { assertTrue(hub.desk.nearest(PlaceKind.PHARMACY, MapTestKit.clockTower).isNotEmpty()) }
        hub.leave(MapTestKit.item)
        assertFalse(hub.desk.state.value.ready)
        storage.delete(MapTestKit.item)
        assertFalse(f.exists(), "the map file is still there")
        scope.cancel()
    }
}
