package io.github.ahmetdurmus1218.jarvis.core.studio

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * What the Studio draws (D61): a small description, not code. Rick (a template, a quick edit or
 * the language model) writes one of these; the renderer on the phone and the PC turns it into a 3D
 * scene, a diagram or a chart. Keeping it data means nothing the model writes is ever run.
 */
@Serializable
data class StudioScene(
    val title: String = "",
    /** [MODE_3D], [MODE_DIAGRAM], [MODE_CHART] or [MODE_PICTURE]. */
    val mode: String = MODE_3D,
    /** Background colour (#RRGGBB); null: the theme's dark background. */
    val bg: String? = null,
    /** space (dark, glowing), studio (soft light with shadows), day (bright sky) or night (moonlight, lit windows). */
    val light: String = "studio",
    /** Camera position [x, y, z]; null: chosen to fit everything. */
    val camera: List<Double>? = null,
    val target: List<Double>? = null,
    /** Whether orbits and spins move. */
    val animate: Boolean = true,
    /** Slow turn of the whole view, revolutions per minute (0: still). */
    val spin: Double = 0.0,
    val labels: Boolean = true,
    val objects: List<Obj> = emptyList(),
    val nodes: List<Node> = emptyList(),
    val edges: List<Edge> = emptyList(),
    val bars: List<Bar> = emptyList(),
    /** Unit of the chart's values ("km", "AU", …). */
    val unit: String? = null,
    /** Where the facts came from, shown on the canvas ("Vikipedi · Fotosentez", "sizin sayılarınız"). */
    val source: String? = null,
    /** [MODE_PICTURE]: the picture the image model made, a base64 JPEG (D69). */
    val image: String? = null,
    /** [MODE_PICTURE]: the English prompt the picture was made from, to change it later. */
    val prompt: String? = null,
    /** [MODE_PICTURE]: the noise seed, kept so a change keeps the same composition. */
    val seed: Long = 0,
    /** [MODE_VIDEO]: the clip's frames, base64 JPEGs in order ([image] is the first, the poster) (D76). */
    val frames: List<String>? = null,
    /** [MODE_VIDEO]: frames a second. */
    val fps: Int = 0,
    /** Optional printed text for the product template only. Never HTML. */
    val packagePrint: PackagePrint? = null,
) {
    @Serializable
    data class PackagePrint(val name: String, val line: String = "")

    @Serializable
    data class Obj(
        val id: String = "",
        /** One of [SHAPES]. */
        val shape: String = "sphere",
        val pos: List<Double> = listOf(0.0, 0.0, 0.0),
        /**
         * One number (uniform) or [x, y, z]. sphere/gem: radius; box: edges; cylinder/cone/pyramid/capsule:
         * [radius, height]; torus: [radius, tube]; ring: [outer, inner]; tube: [radius]; circle: [radius];
         * text: [height]; stars: [count, spread].
         */
        val size: List<Double> = listOf(1.0),
        /** Rotation in degrees [x, y, z]. */
        val rot: List<Double>? = null,
        val color: String = "#38D6FF",
        /** 0…1: how much it shines by itself (sun, screen, neon). */
        val glow: Double = 0.0,
        val opacity: Double = 1.0,
        val label: String? = null,
        /** Degrees per second around the vertical axis through [orbitAround] (planets). */
        val orbit: Double = 0.0,
        val orbitAround: List<Double>? = null,
        /** Degrees per second around its own axis. */
        val turn: Double = 0.0,
        /** End point for "tube" and "line". */
        val to: List<Double>? = null,
        /** Layer name shown in the layer list ("Gezegenler", "Bağlar"). */
        val group: String? = null,
        /** Faceted, low-poly look. */
        val flat: Boolean = false,
        val metal: Double = 0.0,
        /** "extrude": the outline [x0, y0, x1, y1, …] in the x-y plane, raised by size[0] along z (D64). */
        val points: List<Double>? = null,
        /** "extrude": holes in the outline, each written like [points]. */
        val holes: List<List<Double>>? = null,
        /** "relief": cells across; size is [width, height of the highest cell]. */
        val cols: Int = 0,
        /** "relief": one letter of [ImageTo3D.LEVELS] per cell, row by row from the far edge. */
        val heights: String? = null,
        /** "relief": the colour of every cell, six hex digits each, in the order of [heights]. */
        val tints: String? = null,
        /** "relief": cells of height 0 are left out (the background behind a photo's subject). */
        val cut: Boolean = false,
    )

    /** A box of a diagram. x and y run 0…100 across and down the canvas. */
    @Serializable
    data class Node(val id: String, val text: String, val x: Double, val y: Double, val color: String? = null, val main: Boolean = false)

    @Serializable
    data class Edge(val from: String, val to: String, val text: String? = null)

    /** One bar of a chart; [text] is the number exactly as the source wrote it. */
    @Serializable
    data class Bar(val label: String, val value: Double, val text: String? = null, val verified: Boolean = true)

    fun toJson(): String = json.encodeToString(this)

    /** The layers for the layer list: group name → how many objects. */
    fun layers(): List<Pair<String, Int>> = objects.groupBy { it.group ?: "Nesneler" }.map { (k, v) -> k to v.size }

    companion object {
        const val MODE_3D = "3d"
        const val MODE_DIAGRAM = "diagram"
        const val MODE_CHART = "chart"
        const val MODE_PICTURE = "picture"
        const val MODE_VIDEO = "video"
        /** Largest clip kept in a scene (base64 characters over all frames). */
        const val MAX_VIDEO = 24_000_000
        /** Largest picture kept in a scene (base64 characters). */
        const val MAX_IMAGE = 3_000_000
        private val BASE64 = Regex("^[A-Za-z0-9+/]+={0,2}$")
        val SHAPES = setOf("sphere", "box", "cylinder", "cone", "pyramid", "torus", "ring", "plane", "tube", "line", "circle", "text", "stars", "capsule", "gem", "extrude", "relief")
        const val MAX_OBJECTS = 400
        const val MAX_NODES = 30
        const val MAX_BARS = 24
        internal val json = Json { ignoreUnknownKeys = true; isLenient = true; encodeDefaults = false; explicitNulls = false }

        fun fromJson(text: String): StudioScene? = runCatching { json.decodeFromString<StudioScene>(text) }.getOrNull()?.let(::sanitize)

        const val MAX_OUTLINE = 2_400
        const val MAX_RELIEF_COLS = 128

        /** The outline of an "extrude" and the cells of a "relief" kept drawable; null drops a broken one. */
        private fun shapeData(o: Obj): Obj? {
            fun outline(l: List<Double>?): List<Double>? = l?.take(MAX_OUTLINE)?.let { it.take(it.size / 2 * 2) }
                ?.takeIf { pts -> pts.size >= 6 && pts.all { it.isFinite() } }?.map { it.coerceIn(-100.0, 100.0) }
            return when (o.shape.lowercase()) {
                "extrude" -> {
                    val pts = outline(o.points) ?: return null
                    o.copy(points = pts, holes = o.holes?.take(30)?.mapNotNull(::outline)?.ifEmpty { null }, cols = 0, heights = null, tints = null)
                }
                "relief" -> {
                    val hs = o.heights ?: return null
                    val cols = o.cols
                    if (cols !in 2..MAX_RELIEF_COLS || hs.length > MAX_RELIEF_COLS * MAX_RELIEF_COLS || hs.length % cols != 0 || hs.length / cols < 2) return null
                    if (hs.any { it !in ImageTo3D.LEVELS }) return null
                    val tints = o.tints?.takeIf { t -> t.length == hs.length * 6 && t.all { it in '0'..'9' || it in 'A'..'F' || it in 'a'..'f' } }
                    o.copy(tints = tints, points = null, holes = null)
                }
                else -> o.copy(points = null, holes = null, cols = 0, heights = null, tints = null, cut = false)
            }
        }

        /** Keeps whatever came from a model inside safe, drawable limits. */
        fun sanitize(s: StudioScene): StudioScene {
            fun v(l: List<Double>?, n: Int, lo: Double, hi: Double, def: Double): List<Double> {
                val src = l.orEmpty().filter { it.isFinite() }
                return List(n) { i -> (src.getOrNull(i) ?: src.firstOrNull() ?: def).coerceIn(lo, hi) }
            }
            val image = s.image?.takeIf { it.length in 16..MAX_IMAGE && BASE64.matches(it) }
            val frames = s.frames?.takeIf { f -> f.isNotEmpty() && f.size <= 400 && f.sumOf { it.length } <= MAX_VIDEO && f.all { it.length in 16..MAX_IMAGE && BASE64.matches(it) } }
            val mode = s.mode.takeIf {
                it == MODE_3D || it == MODE_DIAGRAM || it == MODE_CHART || (it == MODE_PICTURE && image != null) || (it == MODE_VIDEO && image != null && frames != null)
            } ?: MODE_3D
            return s.copy(
                frames = frames.takeIf { mode == MODE_VIDEO },
                fps = s.fps.coerceIn(0, 60),
                title = s.title.take(80),
                packagePrint = s.packagePrint?.takeIf {
                    mode == MODE_3D && s.objects.take(MAX_OBJECTS).any { it.id == "product-box" && it.shape == "box" }
                }?.let { PackagePrint(it.name.trim().take(24), it.line.trim().take(32)) },
                mode = mode,
                bg = s.bg?.let(Colors::hex),
                light = s.light.takeIf { it in setOf("space", "studio", "day", "night") } ?: "studio",
                camera = s.camera?.let { v(it, 3, -200.0, 200.0, 10.0) },
                target = s.target?.let { v(it, 3, -200.0, 200.0, 0.0) },
                spin = s.spin.takeIf { it.isFinite() }?.coerceIn(-10.0, 10.0) ?: 0.0,
                objects = s.objects.take(MAX_OBJECTS).mapNotNull(::shapeData).map { o ->
                    o.copy(
                        id = o.id.take(40),
                        shape = o.shape.lowercase().takeIf { it in SHAPES } ?: "sphere",
                        pos = v(o.pos, 3, -100.0, 100.0, 0.0),
                        size = v(o.size, o.size.size.coerceIn(1, 3), 0.005, 100.0, 1.0),
                        rot = o.rot?.let { v(it, 3, -720.0, 720.0, 0.0) },
                        color = Colors.hex(o.color) ?: "#38D6FF",
                        glow = o.glow.coerceIn(0.0, 1.0),
                        opacity = o.opacity.coerceIn(0.05, 1.0),
                        label = o.label?.take(40),
                        orbit = o.orbit.coerceIn(-360.0, 360.0),
                        orbitAround = o.orbitAround?.let { v(it, 3, -100.0, 100.0, 0.0) },
                        turn = o.turn.coerceIn(-720.0, 720.0),
                        to = o.to?.let { v(it, 3, -100.0, 100.0, 0.0) },
                        group = o.group?.take(30),
                        metal = o.metal.coerceIn(0.0, 1.0),
                    )
                },
                nodes = s.nodes.take(MAX_NODES).map { it.copy(text = it.text.take(60), x = it.x.coerceIn(0.0, 100.0), y = it.y.coerceIn(0.0, 100.0), color = it.color?.let(Colors::hex)) },
                edges = s.edges.take(MAX_NODES * 2).map { it.copy(text = it.text?.take(40)) },
                bars = s.bars.take(MAX_BARS).filter { it.value.isFinite() }.map { it.copy(label = it.label.take(30), text = it.text?.take(20)) },
                unit = s.unit?.take(12),
                source = s.source?.take(60),
                image = if (mode == MODE_PICTURE) image else null,
                prompt = s.prompt?.take(400),
            )
        }
    }
}

/** Colour words and hex codes. */
object Colors {
    /** Normalized Turkish colour word → hex. */
    val words: Map<String, String> = linkedMapOf(
        "kirmizi" to "#FF4D4D", "mavi" to "#3D8BFF", "lacivert" to "#1F3C88", "yesil" to "#3DDC97", "sari" to "#FFD84D",
        "turuncu" to "#FF9F43", "mor" to "#9D7CFF", "pembe" to "#FF7EB6", "beyaz" to "#F4F7FA", "siyah" to "#15181C",
        "gri" to "#8A97A6", "kahverengi" to "#8B5A3C", "kahve" to "#8B5A3C", "turkuaz" to "#38D6FF", "camgobegi" to "#38D6FF",
        "altin" to "#E6B84D", "gumus" to "#C8D0D8", "bordo" to "#8A1B2E", "eflatun" to "#C58CFF",
        "red" to "#FF4D4D", "blue" to "#3D8BFF", "green" to "#3DDC97", "yellow" to "#FFD84D", "orange" to "#FF9F43",
        "purple" to "#9D7CFF", "pink" to "#FF7EB6", "white" to "#F4F7FA", "black" to "#15181C", "gray" to "#8A97A6", "grey" to "#8A97A6",
        "brown" to "#8B5A3C", "cyan" to "#38D6FF", "gold" to "#E6B84D", "silver" to "#C8D0D8",
    )

    private val hexRe = Regex("^#?([0-9a-fA-F]{6})$")
    private val shortRe = Regex("^#?([0-9a-fA-F]{3})$")

    fun hex(c: String): String? {
        val t = c.trim()
        hexRe.find(t)?.let { return "#" + it.groupValues[1].uppercase() }
        shortRe.find(t)?.let { m -> return "#" + m.groupValues[1].map { "$it$it" }.joinToString("").uppercase() }
        return words[io.github.ahmetdurmus1218.jarvis.core.text.Turkish.normalize(t)]
    }

    /** The first colour word in normalized text (with its Turkish endings: "kırmızıya", "maviyi"). */
    fun find(norm: String): String? {
        for (w in norm.split(' ')) for ((k, v) in words) if (w == k || (w.startsWith(k) && w.length - k.length <= 3)) return v
        return null
    }
}
