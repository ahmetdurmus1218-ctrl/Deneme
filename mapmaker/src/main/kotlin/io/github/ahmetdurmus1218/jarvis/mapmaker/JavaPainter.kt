package io.github.ahmetdurmus1218.jarvis.mapmaker

import io.github.ahmetdurmus1218.jarvis.core.map.FileMapBytes
import io.github.ahmetdurmus1218.jarvis.core.map.Geo
import io.github.ahmetdurmus1218.jarvis.core.map.LatLon
import io.github.ahmetdurmus1218.jarvis.core.map.MapOverlay
import io.github.ahmetdurmus1218.jarvis.core.map.MapPainter
import io.github.ahmetdurmus1218.jarvis.core.map.MapScene
import io.github.ahmetdurmus1218.jarvis.core.map.MapStyle
import io.github.ahmetdurmus1218.jarvis.core.map.MapView
import io.github.ahmetdurmus1218.jarvis.core.map.RickMap
import io.github.ahmetdurmus1218.jarvis.core.map.RouteAnswer
import io.github.ahmetdurmus1218.jarvis.core.map.RoutePlanner
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.geom.AffineTransform
import java.awt.geom.Path2D
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/** Draws the map without the app, to look at it and to test it. */
class JavaPainter(val image: BufferedImage) : MapPainter {
    private val g = image.createGraphics().apply {
        setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
    }
    private var path = Path2D.Float(Path2D.WIND_EVEN_ODD)
    var texts = ArrayList<String>()
    override fun moveTo(x: Float, y: Float) = path.moveTo(x, y)
    override fun lineTo(x: Float, y: Float) = path.lineTo(x, y)
    override fun close() = path.closePath()
    override fun fill(color: Int) { g.color = Color(color, true); g.fill(path); path = Path2D.Float(Path2D.WIND_EVEN_ODD) }
    override fun stroke(width: Float, color: Int, dash: Float, gap: Float) {
        g.color = Color(color, true)
        g.stroke = if (dash > 0) BasicStroke(width, if (dash < width) BasicStroke.CAP_ROUND else BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 10f, floatArrayOf(dash, gap), 0f) else BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        g.draw(path); path = Path2D.Float(Path2D.WIND_EVEN_ODD)
    }
    private fun font(size: Float, bold: Boolean) = Font("DejaVu Sans", if (bold) Font.BOLD else Font.PLAIN, 1).deriveFont(size * 0.92f)
    override fun textWidth(text: String, size: Float, bold: Boolean): Float = font(size, bold).getStringBounds(text, g.fontRenderContext).width.toFloat()
    override fun text(text: String, x: Float, y: Float, size: Float, bold: Boolean, color: Int, halo: Int, angle: Float) {
        texts += text
        val f = font(size, bold); val v = f.createGlyphVector(g.fontRenderContext, text)
        val at = AffineTransform.getTranslateInstance(x.toDouble(), y.toDouble()); at.rotate(Math.toRadians(angle.toDouble())); at.translate(-v.logicalBounds.width / 2, size * 0.34)
        val s = at.createTransformedShape(v.outline)
        if (halo != 0) { g.color = Color(halo, true); g.stroke = BasicStroke(size * 0.26f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND); g.draw(s) }
        g.color = Color(color, true); g.fill(s)
    }
}

/** `<map> <out.png> <lat,lon> <zoom> <w>x<h> <density> [night|day] [turn] [from > to]` */
object MapDrawMain {
    @JvmStatic
    fun main(a: Array<String>) {
        System.setProperty("java.awt.headless", "true")
        val map = RickMap(FileMapBytes(File(a[0]))); val scene = MapScene(map)
        val (lat, lon) = a[2].split(',').map { it.toDouble() }
        val (w, h) = a[4].split('x').map { it.toInt() }
        val d = a[5].toFloat()
        var v = MapView(Geo.x(lon), Geo.y(lat), a[3].toDouble(), a.getOrElse(7) { "0" }.toDouble(), w * d, h * d, d)
        var over = MapOverlay()
        a.getOrNull(8)?.let { q ->
            val (p, t) = q.split(" > ").map { s -> s.split(',').map { it.toDouble() }.let { LatLon(it[0], it[1]) } }
            val r = (RoutePlanner(map).plan(listOf(p, t)) as RouteAnswer.Found).routes
            over = MapOverlay(r.mapIndexed { i, x -> MapOverlay.RouteLine(x.line, i == 0) }, listOf(MapOverlay.Pin(p, MapOverlay.PinLook.START, "A"), MapOverlay.Pin(t, MapOverlay.PinLook.END)))
            if (v.zoom < 1) v = v.fitting(r[0].line)
        }
        repeat(3) { i ->
            val t = System.nanoTime(); val img = BufferedImage((w * d).toInt(), (h * d).toInt(), BufferedImage.TYPE_INT_RGB)
            val spots = scene.draw(v, if (a.getOrElse(6) { "night" } == "day") MapStyle.DAY else MapStyle.NIGHT, JavaPainter(img), over)
            println("${(System.nanoTime() - t) / 1_000_000} ms, ${spots.size} signs")
            if (i == 2) ImageIO.write(img, "png", File(a[1]))
        }
    }
}
