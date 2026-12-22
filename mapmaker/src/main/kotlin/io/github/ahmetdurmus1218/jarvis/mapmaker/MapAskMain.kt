package io.github.ahmetdurmus1218.jarvis.mapmaker

import io.github.ahmetdurmus1218.jarvis.core.map.FileMapBytes
import io.github.ahmetdurmus1218.jarvis.core.map.LatLon
import io.github.ahmetdurmus1218.jarvis.core.map.RickMap
import io.github.ahmetdurmus1218.jarvis.core.map.RoadWords
import io.github.ahmetdurmus1218.jarvis.core.map.RouteAnswer
import io.github.ahmetdurmus1218.jarvis.core.map.RoutePlanner
import io.github.ahmetdurmus1218.jarvis.core.map.RouteWish
import io.github.ahmetdurmus1218.jarvis.core.map.Travel
import java.io.File

/** Asks a finished map from the command line: `find <words>`, `route <from> > <to> [foot|bike|free]`, `where <lat,lon>`. */
object MapAskMain {
    @JvmStatic
    fun main(args: Array<String>) {
        val map = RickMap(FileMapBytes(File(args[0])))
        fun spot(s: String): LatLon = s.split(',').mapNotNull { it.trim().toDoubleOrNull() }.takeIf { it.size == 2 }?.let { LatLon(it[0], it[1]) }
            ?: map.places.find(s).first().also { println("  $s → ${it.title} · ${it.line} ${it.at}") }.at
        for (line in args.drop(1)) {
            println("== $line")
            val t = System.nanoTime()
            val (what, rest) = line.split(' ', limit = 2)
            when (what) {
                "find" -> map.places.find(rest).take(8).forEach { println("  ${it.title} | ${it.kind} | ${it.line} | ${it.at.lat},${it.at.lon}") }
                "where" -> map.places.whereIs(spot(rest)).let { println("  ${it.text}" + (it.landmark?.let { l -> " (${l.first.title}, ${l.second.toInt()} m)" } ?: "")) }
                else -> {
                    val by = if (rest.endsWith(" foot")) Travel.FOOT else if (rest.endsWith(" bike")) Travel.BIKE else Travel.CAR
                    val (a, b) = rest.removeSuffix(" foot").removeSuffix(" bike").removeSuffix(" free").split(" > ")
                    val pa = spot(a); val pb = spot(b)
                    val t1 = System.nanoTime()
                    when (val r = RoutePlanner(map).plan(listOf(pa, pb), RouteWish(by, avoidTolls = rest.endsWith(" free")))) {
                        is RouteAnswer.None -> println("  YOK: ${r.why}")
                        is RouteAnswer.Found -> {
                            r.routes.forEach { println("  ${RoadWords.distance(it.meters)} ${RoadWords.time(it.seconds)} via ${it.via} toll=${it.toll} ferry=${it.ferry}") }
                            r.routes[0].steps.let { s -> (if (s.size > 40) s.take(20) + s.takeLast(20) else s) }.forEach { println("    ${it.turn.arrow} ${RoadWords.distance(it.atMeters)}: ${it.text}") }
                        }
                    }
                    if (System.getenv("PIECES") != null) (RoutePlanner(map).plan(listOf(pa, pb), RouteWish(by, others = 0)) as? RouteAnswer.Found)?.routes?.get(0)?.codes?.forEach { c ->
                        val e = c ushr 1; val at = map.roads.attr(e)
                        println("      $c ${io.github.ahmetdurmus1218.jarvis.core.map.Attr.roadClass(at)} ${map.roads.length(e) / 10} m ${map.roads.label(e).name} one=${(at and 96) == 32} ${map.roads.node(if (c and 1 == 0) map.roads.b(e) else map.roads.a(e))}")
                    }
                    println("  route in ${(System.nanoTime() - t1) / 1_000_000} ms")
                }
            }
            println("  ${(System.nanoTime() - t) / 1_000_000} ms")
        }
    }
}
