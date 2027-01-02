package io.github.ahmetdurmus1218.jarvis.core.studio

import io.github.ahmetdurmus1218.jarvis.core.studio.StudioScene.Bar
import io.github.ahmetdurmus1218.jarvis.core.studio.StudioScene.Edge
import io.github.ahmetdurmus1218.jarvis.core.studio.StudioScene.Node
import io.github.ahmetdurmus1218.jarvis.core.studio.StudioScene.Obj
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Ready drawings for what people ask most (D61): drawn at once, with no language model. [match]
 * reads the normalized request; null when no template fits.
 */
object StudioTemplates {

    /** A template's scene and the line Rick says about it. */
    data class Drawn(val scene: StudioScene, val said: String)

    /** A ten-second turntable. The label, palette and duration travel with the saved scene. */
    fun product(): StudioScene = StudioScene(
        title = "Ürün vitrini", bg = "#E1D7C7", camera = listOf(2.3, 2.2, 6.0),
        target = listOf(0.0, 1.12, 0.0), spin = 6.0,
        packagePrint = StudioScene.PackagePrint("ADA", "Bergamot çayı"),
        objects = listOf(
            Obj("product-box", "box", listOf(0.0, 1.20, 0.0), listOf(1.44, 2.0, 0.76), color = "#16534B", group = "Kutu"),
            Obj("kaide", "cylinder", listOf(0.0, 0.1, 0.0), listOf(1.12, 0.2), color = "#F9F3E8", group = "Zemin"),
            Obj("taban", "cylinder", listOf(0.0, 0.04, 0.0), listOf(1.15, 0.08), color = "#B38D55", group = "Zemin"),
        ),
    )

    fun match(norm: String, original: String = norm): Drawn? {
        val n = " $norm "
        return when {
            norm.trim() in setOf("3d urun kutusu ciz", "urun vitrini", "3d urun vitrini") ->
                Drawn(product(), "Ürün vitrini hazır. Adı ve fiyatı Etiket ile değiştirebilirsiniz.")
            has(n, "gunes sistem", "gezegenler", "gezegenleri") -> solar(scaled = has(n, "olcekli", "gercek boyut"))
            has(n, "dunya ve ay", "ay ve dunya", "dunya ile ay", "dunyanin uydusu") -> earthMoon()
            has(n, " dna", "cift sarmal") -> dna()
            has(n, "fotosentez") -> photosynthesis()
            has(n, "su dongusu", "suyun dongusu") -> waterCycle()
            has(n, " atom") -> atom(n)
            molecule(n) != null -> molecule(n)
            has(n, " ev ", " evi ", " evin ", " evim", " kulube", " ev ciz") -> house()
            has(n, " agac") -> tree()
            ChartFromText.parse(original) != null -> ChartFromText.parse(original)
            FlowFromText.parse(original) != null -> FlowFromText.parse(original)
            shape(n) != null -> shape(n)
            else -> null
        }
    }

    /** The names of what is ready, for "neler çizebilirsin?". */
    val ready = listOf("Güneş sistemi", "Dünya ve Ay", "DNA", "atom (ilk 20 element)", "su, CO₂, metan, amonyak, oksijen molekülü", "ev", "ağaç", "küp, küre, piramit…", "fotosentez şeması", "su döngüsü", "sayılarınızdan grafik", "A → B → C akış şeması")

    internal fun has(n: String, vararg keys: String) = keys.any { n.contains(it) }

    private fun p(x: Double, y: Double, z: Double) = listOf(x, y, z)

    // ── Space ────────────────────────────────────────────────────────────────────────────────────

    private data class Planet(val name: String, val r: Double, val d: Double, val color: String, val start: Double, val speed: Double, val earths: Double)

    private val planets = listOf(
        Planet("Merkür", 0.12, 1.7, "#A9A29A", 0.6, 40.0, 0.383),
        Planet("Venüs", 0.2, 2.25, "#E8C99A", 2.2, 30.0, 0.949),
        Planet("Dünya", 0.22, 2.9, "#3D8BFF", 3.6, 24.0, 1.0),
        Planet("Mars", 0.16, 3.5, "#D9643A", 5.2, 19.0, 0.532),
        Planet("Jüpiter", 0.5, 4.6, "#D9B38C", 0.9, 10.0, 11.21),
        Planet("Satürn", 0.42, 5.9, "#E6CF9A", 2.55, 7.0, 9.45),
        Planet("Uranüs", 0.3, 7.0, "#8FE3EC", 4.3, 5.0, 4.01),
        Planet("Neptün", 0.29, 7.9, "#4F6FFF", 5.6, 4.0, 3.88),
    )

    fun solar(scaled: Boolean = false): Drawn {
        val o = mutableListOf(
            Obj("gunes", "sphere", p(0.0, 0.0, 0.0), listOf(1.05), color = "#FFB547", glow = 1.0, label = "Güneş", group = "Güneş", turn = 6.0),
            Obj("yildizlar", "stars", p(0.0, 0.0, 0.0), listOf(1400.0, 60.0), color = "#FFFFFF", group = "Yıldızlar"),
        )
        // Scaled: radii relative to the Earth (the Sun stays out of scale, it would fill the view).
        val earthR = 0.16
        var dist = 1.7
        for (pl in planets) {
            val r = if (scaled) earthR * pl.earths.coerceAtLeast(0.35) * if (pl.earths > 5) 0.55 else 1.0 else pl.r
            val d = if (scaled) dist.also { dist += r * 2 + 0.55 } + r else pl.d
            val x = cos(pl.start) * d
            val z = sin(pl.start) * d
            o += Obj("yorunge-${pl.name}", "circle", p(0.0, 0.0, 0.0), listOf(d), color = "#38D6FF", opacity = 0.22, group = "Yörüngeler")
            o += Obj(pl.name.lowercase(), "sphere", p(x, 0.0, z), listOf(r), color = pl.color, label = pl.name, orbit = pl.speed, turn = 30.0, group = "Gezegenler")
            if (pl.name == "Satürn") o += Obj("saturn-halka", "ring", p(x, 0.0, z), listOf(r * 2.25, r * 1.35), rot = listOf(-64.0, 14.0, 0.0), color = "#D8C08E", opacity = 0.85, orbit = pl.speed, group = "Gezegenler")
            if (pl.name == "Dünya") o += Obj("ay", "sphere", p(x + 0.38, 0.05, z + 0.1), listOf(r * 0.27), color = "#CCCCCC", orbit = pl.speed, label = null, group = "Gezegenler")
        }
        val said = if (scaled) "Boyutlar Dünya'ya göre ölçekli; Güneş sığmayacağı için ölçek dışı. Uzaklıklar ölçekli değil."
        else "Çizdim: 8 gezegen gerçek sırasıyla. Boyutlar ölçekli değil; isterseniz \"ölçekli yap\" deyin."
        return Drawn(StudioScene("Güneş sistemi", light = "space", camera = p(0.0, 12.5, 18.5), target = p(0.0, -1.2, 0.0), objects = o), said)
    }

    fun earthMoon(): Drawn = Drawn(
        StudioScene(
            "Dünya ve Ay", light = "space", camera = p(0.0, 2.5, 9.0),
            objects = listOf(
                Obj("dunya", "sphere", p(0.0, 0.0, 0.0), listOf(1.6), color = "#3D8BFF", label = "Dünya", turn = 20.0, group = "Gezegenler"),
                Obj("atmosfer", "sphere", p(0.0, 0.0, 0.0), listOf(1.7), color = "#7DC8FF", opacity = 0.18, glow = 0.3, group = "Gezegenler"),
                Obj("ay-yorunge", "circle", p(0.0, 0.0, 0.0), listOf(4.2), color = "#38D6FF", opacity = 0.25, group = "Yörüngeler"),
                Obj("ay", "sphere", p(4.2, 0.0, 0.0), listOf(0.44), color = "#C9C9C9", label = "Ay", orbit = 12.0, group = "Gezegenler"),
                Obj("yildizlar", "stars", p(0.0, 0.0, 0.0), listOf(1200.0, 60.0), color = "#FFFFFF", group = "Yıldızlar"),
            ),
        ),
        "Dünya ve Ay. Ay'ın boyu Dünya'nın yaklaşık dörtte biri kadar çizildi; uzaklık ölçekli değil.",
    )

    // ── Science ──────────────────────────────────────────────────────────────────────────────────

    fun dna(): Drawn {
        val o = mutableListOf<Obj>()
        val pairs = listOf(Triple("#3DDC97", "#FF5A5F", "A–T çiftleri"), Triple("#FF5A5F", "#3DDC97", "A–T çiftleri"), Triple("#FFB547", "#38D6FF", "G–C çiftleri"), Triple("#38D6FF", "#FFB547", "G–C çiftleri"))
        val n = 30
        val r = 1.55
        for (i in 0 until n) {
            val a = i * 0.55
            val y = (i - n / 2.0) * 0.34
            val a1 = p(cos(a) * r, y, sin(a) * r)
            val a2 = p(-cos(a) * r, y, -sin(a) * r)
            val mid = p(0.0, y, 0.0)
            o += Obj("a$i", "sphere", a1, listOf(0.24), color = "#7DF3FF", group = "Omurga A", metal = 0.2)
            o += Obj("b$i", "sphere", a2, listOf(0.24), color = "#B9A3FF", group = "Omurga B", metal = 0.2)
            val (c1, c2, g) = pairs[i % 4]
            o += Obj("p$i-1", "tube", a1, listOf(0.07), color = c1, to = mid, group = g)
            o += Obj("p$i-2", "tube", a2, listOf(0.07), color = c2, to = mid, group = g)
        }
        o += Obj("e1", "text", p(3.6, 3.2, 1.0), listOf(0.5), label = "Adenin – Timin", group = "Etiketler")
        o += Obj("e2", "text", p(-3.8, -2.2, 1.0), listOf(0.5), label = "Guanin – Sitozin", group = "Etiketler")
        o += Obj("e3", "text", p(3.2, -4.2, 1.0), listOf(0.5), label = "Şeker-fosfat omurgası", group = "Etiketler")
        return Drawn(StudioScene("DNA çift sarmalı", light = "space", camera = p(0.0, 0.0, 21.0), spin = 2.0, objects = o), "DNA çift sarmalını çizdim: iki omurga ve aralarında baz çiftleri.")
    }

    private data class Element(val name: String, val symbol: String, val z: Int, val neutrons: Int)

    private val elements = listOf(
        Element("hidrojen", "H", 1, 0), Element("helyum", "He", 2, 2), Element("lityum", "Li", 3, 4), Element("berilyum", "Be", 4, 5),
        Element("bor", "B", 5, 6), Element("karbon", "C", 6, 6), Element("azot", "N", 7, 7), Element("oksijen", "O", 8, 8),
        Element("flor", "F", 9, 10), Element("neon", "Ne", 10, 10), Element("sodyum", "Na", 11, 12), Element("magnezyum", "Mg", 12, 12),
        Element("aluminyum", "Al", 13, 14), Element("silisyum", "Si", 14, 14), Element("fosfor", "P", 15, 16), Element("kukurt", "S", 16, 16),
        Element("klor", "Cl", 17, 18), Element("argon", "Ar", 18, 22), Element("potasyum", "K", 19, 20), Element("kalsiyum", "Ca", 20, 20),
    )

    fun atom(n: String): Drawn {
        val el = elements.firstOrNull { n.contains(" ${it.name}") } ?: elements.first { it.name == "karbon" }
        val o = mutableListOf<Obj>()
        // Nucleus: protons and neutrons packed in a small ball (a golden-angle spiral).
        val count = el.z + el.neutrons
        val rad = 0.16 * kotlin.math.cbrt(count.toDouble()) + 0.05
        var protonsLeft = el.z
        var neutronsLeft = el.neutrons
        for (i in 0 until count) {
            val proton = (i % 2 == 0 && protonsLeft > 0) || neutronsLeft == 0
            if (proton) protonsLeft-- else neutronsLeft--
            val t = (i + 0.5) / count
            val phi = kotlin.math.acos(1 - 2 * t)
            val th = PI * (1 + sqrt(5.0)) * i
            val rr = if (count == 1) 0.0 else rad
            o += Obj("n$i", "sphere", p(rr * sin(phi) * cos(th), rr * cos(phi), rr * sin(phi) * sin(th)), listOf(0.16), color = if (proton) "#FF5A5F" else "#B8C2CC", group = if (proton) "Protonlar" else "Nötronlar")
        }
        // Electron shells: 2, 8, 8, 2 (the first 20 elements).
        var left = el.z
        val caps = listOf(2, 8, 8, 2)
        for ((k, cap) in caps.withIndex()) {
            if (left <= 0) break
            val e = minOf(cap, left).also { left -= it }
            val d = 1.4 + k * 1.1
            o += Obj("kabuk$k", "circle", p(0.0, 0.0, 0.0), listOf(d), color = "#38D6FF", opacity = 0.35, group = "Kabuklar")
            for (j in 0 until e) {
                val a = 2 * PI * j / e
                o += Obj("e$k-$j", "sphere", p(cos(a) * d, 0.0, sin(a) * d), listOf(0.09), color = "#7DF3FF", glow = 0.9, orbit = 60.0 / (k + 1), group = "Elektronlar")
            }
        }
        o += Obj("ad", "text", p(0.0, 1.3 + caps.size * 0.4, 0.0), listOf(0.6), label = "${el.symbol} · ${el.name.replaceFirstChar { it.uppercase() }}", group = "Etiketler")
        return Drawn(
            StudioScene("${el.name.replaceFirstChar { it.uppercase() }} atomu", light = "space", camera = p(0.0, 6.5, 9.5), objects = o),
            "${el.name.replaceFirstChar { it.uppercase() }} atomu: ${el.z} proton, ${el.neutrons} nötron, ${el.z} elektron. Bohr modeliyle, basitleştirilmiş çizdim.",
        )
    }

    private data class Atom(val sym: String, val pos: List<Double>)

    fun molecule(n: String): Drawn? {
        val (title, atoms) = when {
            has(n, " su molekul", "h2o", "su molekulu") -> "Su (H₂O)" to run {
                val a = 104.5 / 2 * PI / 180
                listOf(Atom("O", p(0.0, 0.0, 0.0)), Atom("H", p(sin(a) * 1.2, -cos(a) * 1.2, 0.0)), Atom("H", p(-sin(a) * 1.2, -cos(a) * 1.2, 0.0)))
            }
            has(n, "karbondioksit", "co2") -> "Karbondioksit (CO₂)" to listOf(Atom("C", p(0.0, 0.0, 0.0)), Atom("O", p(1.3, 0.0, 0.0)), Atom("O", p(-1.3, 0.0, 0.0)))
            has(n, "metan", "ch4") -> "Metan (CH₄)" to listOf(Atom("C", p(0.0, 0.0, 0.0))) + listOf(p(1.0, 1.0, 1.0), p(-1.0, -1.0, 1.0), p(-1.0, 1.0, -1.0), p(1.0, -1.0, -1.0)).map { v -> Atom("H", v.map { it * 0.7 }) }
            has(n, "amonyak", "nh3") -> "Amonyak (NH₃)" to listOf(Atom("N", p(0.0, 0.3, 0.0))) + (0 until 3).map { i -> val a = 2 * PI * i / 3; Atom("H", p(cos(a) * 1.0, -0.15, sin(a) * 1.0)) }
            has(n, "oksijen molekul", " o2 ") -> "Oksijen (O₂)" to listOf(Atom("O", p(-0.6, 0.0, 0.0)), Atom("O", p(0.6, 0.0, 0.0)))
            else -> return null
        }
        val colors = mapOf("O" to "#FF4D4D", "H" to "#F4F7FA", "C" to "#3A3F46", "N" to "#3D8BFF")
        val sizes = mapOf("O" to 0.48, "H" to 0.3, "C" to 0.5, "N" to 0.48)
        val names = mapOf("O" to "Oksijen", "H" to "Hidrojen", "C" to "Karbon", "N" to "Azot")
        val o = mutableListOf<Obj>()
        atoms.forEachIndexed { i, a ->
            o += Obj("${a.sym}$i", "sphere", a.pos, listOf(sizes.getValue(a.sym)), color = colors.getValue(a.sym), label = a.sym, group = names.getValue(a.sym), metal = 0.1)
            if (i > 0) o += Obj("bag$i", "tube", atoms[0].pos, listOf(0.09), color = "#9AA7B4", to = a.pos, group = "Bağlar")
        }
        return Drawn(StudioScene(title, light = "studio", camera = p(0.0, 1.0, 6.0), spin = 3.0, objects = o), "$title molekülünü çizdim; atomlar renkleriyle, bağlar gri.")
    }

    // ── Everyday ─────────────────────────────────────────────────────────────────────────────────

    fun house(): Drawn {
        val o = mutableListOf(
            Obj("zemin", "cylinder", p(0.0, -0.15, 0.0), listOf(6.5, 0.3), color = "#3E7A4A", flat = true, group = "Bahçe"),
            Obj("duvarlar", "box", p(0.0, 1.1, 0.0), listOf(3.2, 2.2, 2.6), color = "#E9E2D4", flat = true, group = "Ev"),
            Obj("cati", "pyramid", p(0.0, 2.95, 0.0), listOf(2.6, 1.5), rot = listOf(0.0, 45.0, 0.0), color = "#C2513A", flat = true, group = "Ev"),
            Obj("baca", "box", p(0.85, 3.2, -0.4), listOf(0.4, 1.0, 0.4), color = "#8A4B3A", flat = true, group = "Ev"),
            Obj("kapi", "box", p(0.0, 0.65, 1.31), listOf(0.7, 1.3, 0.08), color = "#6B3F2A", flat = true, label = null, group = "Kapı ve pencereler"),
            Obj("pencere1", "box", p(-0.98, 1.35, 1.31), listOf(0.62, 0.62, 0.08), color = "#9FE6FF", glow = 0.3, group = "Kapı ve pencereler"),
            Obj("pencere2", "box", p(0.98, 1.35, 1.31), listOf(0.62, 0.62, 0.08), color = "#9FE6FF", glow = 0.3, group = "Kapı ve pencereler"),
            Obj("pencere3", "box", p(1.61, 1.35, 0.3), listOf(0.08, 0.62, 0.62), color = "#9FE6FF", glow = 0.3, group = "Kapı ve pencereler"),
            Obj("yol", "box", p(0.0, 0.02, 2.3), listOf(1.2, 0.06, 1.6), color = "#9AA3AD", flat = true, group = "Bahçe"),
        )
        listOf(Triple(-3.6, -1.6, 1.0), Triple(-4.2, 1.4, 0.8), Triple(3.8, -2.4, 1.15), Triple(3.2, 2.8, 0.7)).forEachIndexed { i, (x, z, s) -> o += treeParts("agac$i", x, z, s) }
        return Drawn(StudioScene("Ev", light = "day", camera = p(9.6, 6.6, 11.0), target = p(0.0, 1.0, 0.0), objects = o), "Bir ev çizdim: kapı, üç pencere, baca ve bahçe. \"Bahçeye havuz ekle\" ya da \"çatıyı mavi yap\" diyebilirsiniz.")
    }

    private fun treeParts(id: String, x: Double, z: Double, s: Double) = listOf(
        Obj("$id-govde", "cylinder", p(x, 0.35 * s, z), listOf(0.14 * s, 0.7 * s), color = "#6B4A2F", flat = true, group = "Ağaçlar"),
        Obj("$id-yaprak1", "cone", p(x, 1.4 * s, z), listOf(0.75 * s, 1.6 * s), color = "#2F8F57", flat = true, group = "Ağaçlar"),
        Obj("$id-yaprak2", "cone", p(x, 2.05 * s, z), listOf(0.55 * s, 1.2 * s), color = "#37A764", flat = true, group = "Ağaçlar"),
    )

    fun tree(): Drawn = Drawn(
        StudioScene(
            "Ağaç", light = "day", camera = p(4.0, 3.0, 6.0), target = p(0.0, 1.4, 0.0),
            objects = listOf(Obj("zemin", "cylinder", p(0.0, -0.1, 0.0), listOf(3.0, 0.2), color = "#3E7A4A", flat = true, group = "Zemin")) + treeParts("agac", 0.0, 0.0, 1.6),
        ),
        "Bir çam ağacı çizdim.",
    )

    private val shapeWords = linkedMapOf(
        "kup" to "box", "kutu" to "box", "kure" to "sphere", "top" to "sphere", "piramit" to "pyramid", "silindir" to "cylinder",
        "koni" to "cone", "simit" to "torus", "halka" to "torus", "torus" to "torus", "kapsul" to "capsule", "elmas" to "gem", "mucevher" to "gem",
    )
    private val shapeNames = mapOf("box" to "Küp", "sphere" to "Küre", "pyramid" to "Piramit", "cylinder" to "Silindir", "cone" to "Koni", "torus" to "Simit", "capsule" to "Kapsül", "gem" to "Elmas")
    private val shapeAcc = mapOf("box" to "Küpü", "sphere" to "Küreyi", "pyramid" to "Piramidi", "cylinder" to "Silindiri", "cone" to "Koniyi", "torus" to "Simidi", "capsule" to "Kapsülü", "gem" to "Elması")
    private val shapePlural = mapOf("box" to "Küpler", "sphere" to "Küreler", "pyramid" to "Piramitler", "cylinder" to "Silindirler", "cone" to "Koniler", "torus" to "Simitler", "capsule" to "Kapsüller", "gem" to "Elmaslar")

    /** The shape word in [n] ("küp", "küreler"), or null. */
    internal fun shapeIn(n: String): String? = n.split(' ').firstNotNullOfOrNull { w -> shapeWords.entries.firstOrNull { (k, _) -> w == k || (w.startsWith(k) && w.length - k.length <= 4) }?.value }

    /** Default size of a single shape (see [StudioScene.Obj.size]). */
    internal fun sizeOf(shape: String): List<Double> = when (shape) {
        "box" -> listOf(1.4)
        "sphere", "gem" -> listOf(0.9)
        "cylinder", "cone", "pyramid", "capsule" -> listOf(0.8, 1.6)
        "torus" -> listOf(0.9, 0.3)
        else -> listOf(1.0)
    }

    fun shape(n: String): Drawn? {
        if (!has(n, " ciz", " yap", " olustur", " goster", " modelle", " 3d", " uc boyut")) return null
        val shape = shapeIn(n) ?: return null
        val count = Regex(" (\\d{1,2}) ").find(n)?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(1, 12) ?: 1
        val color = Colors.find(n) ?: "#38D6FF"
        val gap = 2.2
        val name = shapeNames.getValue(shape)
        val objs = (0 until count).map { i ->
            val x = (i - (count - 1) / 2.0) * gap
            Obj("${shape}$i", shape, p(x, 0.9, 0.0), sizeOf(shape), color = color, metal = 0.2, group = if (count > 1) shapePlural.getValue(shape) else name)
        } + Obj("zemin", "plane", p(0.0, 0.0, 0.0), listOf(8.0 + count * gap), color = "#1D2A37", group = "Zemin")
        return Drawn(StudioScene(name, light = "studio", camera = p(0.0, 3.2, 5.5 + count * 1.2), target = p(0.0, 0.8, 0.0), spin = 2.0, objects = objs), if (count > 1) "$count tane ${name.lowercase()} çizdim." else "${shapeAcc.getValue(shape)} çizdim.")
    }

    // ── Diagrams ─────────────────────────────────────────────────────────────────────────────────

    fun photosynthesis(): Drawn = Drawn(
        StudioScene(
            "Fotosentez", mode = StudioScene.MODE_DIAGRAM,
            nodes = listOf(
                Node("isik", "☀ Güneş ışığı", 15.0, 15.0), Node("su", "💧 Su (H₂O)", 15.0, 50.0), Node("co2", "CO₂", 15.0, 85.0),
                Node("klo", "Kloroplast", 50.0, 50.0, "#3DDC97", main = true),
                Node("glikoz", "Glikoz", 85.0, 32.0), Node("o2", "O₂ (oksijen)", 85.0, 68.0),
            ),
            edges = listOf(Edge("isik", "klo"), Edge("su", "klo"), Edge("co2", "klo"), Edge("klo", "glikoz"), Edge("klo", "o2")),
        ),
        "Fotosentez: bitki ışık, su ve karbondioksitle glikoz ve oksijen üretir.",
    )

    fun waterCycle(): Drawn = Drawn(
        StudioScene(
            "Su döngüsü", mode = StudioScene.MODE_DIAGRAM,
            nodes = listOf(
                Node("buhar", "Buharlaşma", 20.0, 25.0), Node("yogun", "Yoğunlaşma (bulut)", 75.0, 20.0, main = true),
                Node("yagis", "Yağış", 80.0, 75.0), Node("toplanma", "Toplanma (deniz, göl)", 25.0, 80.0),
            ),
            edges = listOf(Edge("buhar", "yogun", "ısınan su yükselir"), Edge("yogun", "yagis", "damlalar ağırlaşır"), Edge("yagis", "toplanma"), Edge("toplanma", "buhar", "Güneş ısıtır")),
        ),
        "Su döngüsü dört adımda: buharlaşma, yoğunlaşma, yağış ve toplanma.",
    )
}

/** "Elma 3, armut 5, muz 2 grafiği" → a bar chart of the user's own numbers. */
object ChartFromText {
    private val pair = Regex("([\\p{L}][\\p{L} ]{0,24}?)\\s*[:=]?\\s*(-?\\d{1,3}(?:\\.\\d{3})+(?:,\\d+)?|-?\\d+(?:[.,]\\d+)?)")

    fun parse(text: String): StudioTemplates.Drawn? {
        val n = io.github.ahmetdurmus1218.jarvis.core.text.Turkish.normalize(text)
        if (!Regex("grafi|cubuk|sutun|chart").containsMatchIn(n)) return null
        val body = text.substringAfter(':', text)
        val bars = pair.findAll(body).mapNotNull { m ->
            val label = m.groupValues[1].trim().trimEnd(',', ';').split(' ').filterNot { io.github.ahmetdurmus1218.jarvis.core.text.Turkish.normalize(it) in skip }.joinToString(" ").trim()
            val raw = m.groupValues[2]
            val value = number(raw) ?: return@mapNotNull null
            if (label.isBlank()) null else StudioScene.Bar(label.replaceFirstChar { it.uppercase() }, value, raw)
        }.toList()
        if (bars.size < 2) return null
        return StudioTemplates.Drawn(
            StudioScene("Grafik", mode = StudioScene.MODE_CHART, bars = bars, source = "sizin sayılarınız"),
            "Verdiğiniz ${bars.size} sayıyı grafiğe döktüm. En büyüğü: ${bars.maxBy { it.value }.label}.",
        )
    }

    private val skip = setOf("grafik", "grafigi", "grafigini", "ciz", "yap", "bir", "ve", "ile", "cubuk", "sutun", "bunlarin", "su", "sunlarin", "sayilarla", "olarak", "olsun")

    /** "1.234,5" (Turkish) or "1234.5" → 1234.5. */
    fun number(raw: String): Double? {
        val t = raw.trim()
        return when {
            Regex("^-?\\d{1,3}(\\.\\d{3})+(,\\d+)?$").matches(t) -> t.replace(".", "").replace(',', '.').toDoubleOrNull()
            t.contains(',') -> t.replace(',', '.').toDoubleOrNull()
            else -> t.toDoubleOrNull()
        }
    }
}

/** "Fikir -> taslak -> test -> yayın şeması" → a flow diagram of the user's own steps. */
object FlowFromText {
    fun parse(text: String): StudioTemplates.Drawn? {
        val n = io.github.ahmetdurmus1218.jarvis.core.text.Turkish.normalize(text)
        val steps = when {
            text.contains("->") || text.contains("→") -> text.split("->", "→")
            Regex("sema|diyagram|akis").containsMatchIn(n) && Regex(",\\s*sonra\\s|\\ssonra\\s").containsMatchIn(text.lowercase()) -> text.split(Regex(",?\\s*sonra\\s+"))
            else -> return null
        }.map { cleanStep(it) }.filter { it.isNotBlank() }
        if (steps.size < 2) return null
        val shown = steps.take(8)
        val nodes = shown.mapIndexed { i, s ->
            val cols = if (shown.size <= 4) shown.size else (shown.size + 1) / 2
            val row = i / cols
            val col = if (row % 2 == 0) i % cols else cols - 1 - i % cols
            StudioScene.Node("s$i", s, 12.0 + col * (76.0 / (cols - 1).coerceAtLeast(1)), if (shown.size <= 4) 50.0 else 30.0 + row * 40.0, main = i == 0)
        }
        val edges = (1 until shown.size).map { StudioScene.Edge("s${it - 1}", "s$it") }
        return StudioTemplates.Drawn(StudioScene("Akış", mode = StudioScene.MODE_DIAGRAM, nodes = nodes, edges = edges, source = "sizin adımlarınız"), "${shown.size} adımlı akış şemasını çizdim.")
    }

    private fun cleanStep(s: String): String {
        var t = s.trim().trim('.', ',', ';', ':')
        for (w in listOf("şemasını çiz", "şeması çiz", "şemasını", "akış şeması", "diyagramını çiz", "diyagramı", "çiz", "ilk önce", "önce", "en son", "sonra")) {
            t = t.replace(Regex("(?i)\\b" + Regex.escape(w) + "\\b"), " ")
        }
        return t.replace(Regex("\\s+"), " ").trim().replaceFirstChar { it.uppercase() }.take(40)
    }
}
