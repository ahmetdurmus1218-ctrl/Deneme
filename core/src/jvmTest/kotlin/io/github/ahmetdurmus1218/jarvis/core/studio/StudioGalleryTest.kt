package io.github.ahmetdurmus1218.jarvis.core.studio

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * The Studio's quality gallery (D68): a fixed list of requests, drawn by the real Studio code. Every
 * request must give a scene. With RICK_GALLERY_OUT set, the scenes are also written there, and
 * tools/studio-gallery.mjs renders them, checks the pictures and compares them with the approved ones.
 */
class StudioGalleryTest {
    /** One gallery entry: [steps] are said one after another (an edit works on the drawing before it). */
    private class Entry(val id: String, val title: String, vararg val steps: String)

    private val requests = listOf(
        Entry("gunes-sistemi", "Güneş sistemi", "Güneş sistemini çiz"),
        Entry("gunes-olcekli", "Güneş sistemi, ölçekli", "Güneş sistemini çiz", "Ölçekli yap"),
        Entry("dunya-ay", "Dünya ve Ay", "Dünya ve Ay'ı çiz"),
        Entry("dna", "DNA", "DNA'yı 3D çiz"),
        Entry("atom-oksijen", "Oksijen atomu", "Oksijen atomu çiz"),
        Entry("atom-karbon", "Karbon atomu", "Karbon atomu çiz"),
        Entry("molekul-su", "Su molekülü", "Su molekülünü göster"),
        Entry("molekul-co2", "Karbondioksit", "Karbondioksit molekülü çiz"),
        Entry("molekul-metan", "Metan", "Metan molekülü çiz"),
        Entry("ev", "Ev", "Bir ev çiz"),
        Entry("ev-gece", "Ev, gece", "Bir ev çiz", "Gece yap"),
        Entry("ev-havuz", "Ev, havuzlu", "Bir ev çiz", "Bahçeye havuz ekle"),
        Entry("agac", "Ağaç", "Ağaç çiz"),
        Entry("kupler", "3 kırmızı küp", "3 kırmızı küp çiz"),
        Entry("kure", "Mavi küre", "Mavi bir küre çiz"),
        Entry("piramit", "Piramit", "Bir piramit çiz"),
        Entry("sema-fotosentez", "Fotosentez şeması", "Fotosentezi şemayla anlat"),
        Entry("sema-su-dongusu", "Su döngüsü", "Su döngüsünü şemayla çiz"),
        Entry("sema-akis", "Akış şeması", "fikir -> taslak -> test -> yayın"),
        Entry("grafik-meyve", "Meyve grafiği", "elma 3, armut 5, muz 2,5 grafiği"),
        Entry("grafik-gunler", "Gün grafiği", "Pazartesi 12, Salı 18, Çarşamba 9 grafiği"),
    )

    /**
     * What a language model typically writes for things with no ready drawing (the shapes the prompt
     * allows). Shown so that the quality of model-made drawings is judged too, not only the templates.
     */
    private val modelSamples = listOf(
        Triple("model-roket", "Roket (dil modeli örneği)", """{"say":"Bir roket çizdim.","title":"Roket","objects":[{"id":"govde","shape":"cylinder","pos":[0,2,0],"size":[0.5,3],"color":"beyaz","group":"Roket"},{"id":"burun","shape":"cone","pos":[0,4.1,0],"size":[0.5,1.2],"color":"kırmızı","group":"Roket"},{"id":"kanat1","shape":"box","pos":[0.6,0.8,0],"size":[0.5,1,0.08],"color":"kırmızı","group":"Roket"},{"id":"kanat2","shape":"box","pos":[-0.6,0.8,0],"size":[0.5,1,0.08],"color":"kırmızı","group":"Roket"},{"id":"alev","shape":"cone","pos":[0,0.1,0],"size":[0.35,0.9],"rot":[180,0,0],"color":"turuncu","glow":0.9,"group":"Alev"}]}"""),
        Triple("model-araba", "Araba (dil modeli örneği)", """{"say":"Bir araba çizdim.","title":"Araba","objects":[{"id":"kasa","shape":"box","pos":[0,0.7,0],"size":[3.6,0.8,1.6],"color":"mavi","group":"Araba"},{"id":"kabin","shape":"box","pos":[-0.2,1.4,0],"size":[2,0.7,1.4],"color":"mavi","group":"Araba"},{"id":"cam","shape":"box","pos":[-0.2,1.4,0],"size":[2.02,0.5,1.42],"color":"#9FE6FF","opacity":0.6,"group":"Araba"},{"id":"teker1","shape":"cylinder","pos":[1.1,0.35,0.8],"size":[0.38,0.3],"rot":[90,0,0],"color":"siyah","group":"Tekerler"},{"id":"teker2","shape":"cylinder","pos":[-1.1,0.35,0.8],"size":[0.38,0.3],"rot":[90,0,0],"color":"siyah","group":"Tekerler"},{"id":"teker3","shape":"cylinder","pos":[1.1,0.35,-0.8],"size":[0.38,0.3],"rot":[90,0,0],"color":"siyah","group":"Tekerler"},{"id":"teker4","shape":"cylinder","pos":[-1.1,0.35,-0.8],"size":[0.38,0.3],"rot":[90,0,0],"color":"siyah","group":"Tekerler"},{"id":"zemin","shape":"plane","size":[12],"color":"#1D2A37","group":"Zemin"}]}"""),
        Triple("model-kedi", "Kedi (dil modeli örneği)", """{"say":"Bir kedi çizdim.","title":"Kedi","objects":[{"id":"govde","shape":"capsule","pos":[0,0.8,0],"size":[0.5,1.8],"rot":[0,0,90],"color":"turuncu","group":"Kedi"},{"id":"bas","shape":"sphere","pos":[1.2,1.3,0],"size":[0.45],"color":"turuncu","group":"Kedi"},{"id":"kulak1","shape":"cone","pos":[1.25,1.8,0.2],"size":[0.15,0.3],"color":"turuncu","group":"Kedi"},{"id":"kulak2","shape":"cone","pos":[1.25,1.8,-0.2],"size":[0.15,0.3],"color":"turuncu","group":"Kedi"},{"id":"kuyruk","shape":"tube","pos":[-1,0.9,0],"to":[-1.6,1.8,0],"size":[0.08],"color":"turuncu","group":"Kedi"},{"id":"bacak1","shape":"cylinder","pos":[0.6,0.25,0.25],"size":[0.1,0.5],"color":"turuncu","group":"Kedi"},{"id":"bacak2","shape":"cylinder","pos":[-0.6,0.25,0.25],"size":[0.1,0.5],"color":"turuncu","group":"Kedi"},{"id":"bacak3","shape":"cylinder","pos":[0.6,0.25,-0.25],"size":[0.1,0.5],"color":"turuncu","group":"Kedi"},{"id":"bacak4","shape":"cylinder","pos":[-0.6,0.25,-0.25],"size":[0.1,0.5],"color":"turuncu","group":"Kedi"}]}"""),
        Triple("model-masa", "Masa ve vazo (dil modeli örneği)", """{"say":"Masanın üstünde bir vazo çizdim.","title":"Masa ve vazo","objects":[{"id":"tabla","shape":"box","pos":[0,1.5,0],"size":[3,0.12,1.8],"color":"kahverengi","group":"Masa"},{"id":"ayak1","shape":"box","pos":[1.35,0.72,0.75],"size":[0.12,1.45,0.12],"color":"kahverengi","group":"Masa"},{"id":"ayak2","shape":"box","pos":[-1.35,0.72,0.75],"size":[0.12,1.45,0.12],"color":"kahverengi","group":"Masa"},{"id":"ayak3","shape":"box","pos":[1.35,0.72,-0.75],"size":[0.12,1.45,0.12],"color":"kahverengi","group":"Masa"},{"id":"ayak4","shape":"box","pos":[-1.35,0.72,-0.75],"size":[0.12,1.45,0.12],"color":"kahverengi","group":"Masa"},{"id":"vazo","shape":"cylinder","pos":[0,1.95,0],"size":[0.25,0.8],"color":"kırmızı","group":"Vazo"},{"id":"zemin","shape":"plane","size":[10],"color":"#1D2A37","group":"Zemin"}]}"""),
    )

    @Test
    fun everyGalleryRequestIsDrawn() = runTest {
        val out = System.getenv("RICK_GALLERY_OUT")?.takeIf { it.isNotBlank() }?.let { File(it).apply { mkdirs() } }
        val studio = Studio(model = { null }, clock = { 0L })
        val index = mutableListOf<Triple<String, String, Pair<String, String>>>() // id, title, (how, request)
        val scenes = mutableMapOf<String, StudioScene>()

        for (e in requests) {
            var scene: StudioScene? = null
            var how = ""
            for (step in e.steps) {
                val r = studio.draw(step, scene)
                scene = r.scene ?: fail("${e.id}: \"$step\" drew nothing (${r.how}: ${r.said})")
                how = r.how.name
            }
            scenes[e.id] = scene!!
            index += Triple(e.id, e.title, how to e.steps.joinToString(" → "))
        }
        for ((id, title, json) in modelSamples) {
            val (scene, _) = Studio.parse(json, title) ?: fail("$id: the sample does not parse")
            scenes[id] = scene
            index += Triple(id, title, "MODEL" to title)
        }
        // From a picture, without and with the depth model (D64, D65).
        val (photo, near) = photo()
        scenes["foto-derinlik"] = ImageTo3D.make(photo, "", ImageTo3D.DepthMap(photo.width, photo.height, near))!!.scene
        index += Triple("foto-derinlik", "Fotoğraftan 3D (derinlik modeli)", "DEPTH" to "fotoğraf: top")
        scenes["foto-kabartma"] = ImageTo3D.make(photo, "")!!.scene
        index += Triple("foto-kabartma", "Fotoğraftan kabartma (modelsiz)", "TRACE" to "fotoğraf: top")
        scenes["cizim-yildiz"] = ImageTo3D.make(drawing(), "")!!.scene
        index += Triple("cizim-yildiz", "Kâğıttaki çizimden 3D", "TRACE" to "çizim: yıldız")

        for ((id, s) in scenes) {
            val shown = s.objects.size + s.nodes.size + s.bars.size
            assertTrue(shown > 0, "$id: an empty scene")
        }
        if (out != null) {
            for ((id, s) in scenes) File(out, "$id.json").writeText(s.toJson())
            val json = buildJsonArray {
                for ((id, title, hr) in index) add(buildJsonObject { put("id", id); put("title", title); put("how", hr.first); put("request", hr.second) })
            }
            File(out, "index.json").writeText(Json { prettyPrint = true }.encodeToString(kotlinx.serialization.json.JsonArray.serializer(), json))
        }
    }

    /** A photo of an orange ball in front of a blue wall, and how near each pixel is. */
    private fun photo(): Pair<ImageTo3D.Pixels, FloatArray> {
        val w = 300; val h = 400
        val near = FloatArray(w * h); val px = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val dx = (x - 150) / 80.0; val dy = (y - 220) / 80.0; val r = dx * dx + dy * dy
            val i = y * w + x
            if (r < 1) {
                near[i] = (0.7 + 0.3 * sqrt(1 - r)).toFloat()
                val l = (120 + 120 * sqrt(1 - r) * (1 - dx * 0.4)).toInt().coerceIn(0, 255)
                px[i] = (0xFF shl 24) or (l shl 16) or ((l / 2) shl 8) or (l / 6)
            } else {
                near[i] = (0.1 + 0.15 * y / h).toFloat()
                val g = 90 + 60 * y / h
                px[i] = (0xFF shl 24) or ((g / 2) shl 16) or (g shl 8) or (g + 40).coerceAtMost(255)
            }
        }
        return ImageTo3D.Pixels(w, h, px) to near
    }

    /** A five-pointed star drawn in black on white paper. */
    private fun drawing(): ImageTo3D.Pixels {
        val w = 320; val h = 320
        val pts = (0 until 10).map { k ->
            val a = -Math.PI / 2 + k * Math.PI / 5
            val r = if (k % 2 == 0) 130.0 else 55.0
            160 + r * kotlin.math.cos(a) to 165 + r * kotlin.math.sin(a)
        }
        fun inside(x: Double, y: Double): Boolean {
            var c = false
            var j = pts.size - 1
            for (i in pts.indices) {
                val (xi, yi) = pts[i]; val (xj, yj) = pts[j]
                if ((yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi) + xi) c = !c
                j = i
            }
            return c
        }
        val px = IntArray(w * h) { i -> if (inside((i % w).toDouble(), (i / w).toDouble())) 0xFF202020.toInt() else 0xFFF6F4EE.toInt() }
        return ImageTo3D.Pixels(w, h, px)
    }
}
