package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.studio.Studio
import kotlinx.coroutines.test.runTest
import kotlin.test.Test

/** Writes the ready drawings as JSON when STUDIO_DUMP is set (to look at them in the real renderer). */
class StudioDump {
    @Test
    fun dump() = runTest {
        val dir = System.getenv("STUDIO_DUMP") ?: return@runTest
        val studio = Studio(model = { null }, clock = { 0L })
        val asks = linkedMapOf(
            "solar" to "güneş sistemini çiz", "dna" to "DNA çiz", "atom" to "oksijen atomu çiz", "water" to "su molekülü çiz",
            "methane" to "metan molekülü çiz", "house" to "ev çiz", "cubes" to "3 kırmızı küp çiz", "photo" to "fotosentez şeması",
            "cycle" to "su döngüsü şeması", "chart" to "elma 3, armut 5, muz 2,5 grafiği", "flow" to "fikir -> taslak -> test -> yayın", "earth" to "dünya ve ay çiz",
        )
        java.io.File(dir).mkdirs()
        for ((k, q) in asks) studio.draw(q, null).scene?.let { java.io.File(dir, "$k.json").writeText(it.toJson()) }
        val house = studio.draw("ev çiz", null).scene!!
        studio.draw("bahçeye havuz ekle", house).scene?.let { java.io.File(dir, "house-pool.json").writeText(it.toJson()) }
    }
}
