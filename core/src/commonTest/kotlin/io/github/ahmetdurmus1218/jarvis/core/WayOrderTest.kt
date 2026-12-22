package io.github.ahmetdurmus1218.jarvis.core

import io.github.ahmetdurmus1218.jarvis.core.map.LatLon
import io.github.ahmetdurmus1218.jarvis.core.map.Route
import io.github.ahmetdurmus1218.jarvis.core.map.Travel
import io.github.ahmetdurmus1218.jarvis.core.map.WayOrder
import kotlin.test.Test
import kotlin.test.assertEquals

/** Which of several ways is offered first (D146). */
class WayOrderTest {
    private fun way(km: Int, minutes: Int, toll: Boolean = false) = Route(
        Travel.CAR, IntArray(4), doubleArrayOf(0.0, km * 1000.0), doubleArrayOf(0.0, minutes * 60.0), IntArray(1), emptyList(), toll, false, "", LatLon(0.0, 0.0), LatLon(0.0, 0.0),
    )
    private fun first(vararg w: Route) = w.indexOf(WayOrder.sensible(w.toList()).first())

    @Test
    fun aClearlyShorterWayThatTakesAsLongComesFirst() {
        assertEquals(1, first(way(90, 58, toll = true), way(68, 60))) // Adana – Mersin
        assertEquals(0, first(way(90, 58), way(68, 70))) // twelve minutes slower
        assertEquals(0, first(way(537, 375), way(520, 377))) // hardly shorter
        assertEquals(0, first(way(500, 300), way(400, 312))) // twelve minutes matter on a long way too
        assertEquals(0, first(way(90, 58), way(68, 60, toll = true))) // nobody is sent onto a toll road for it
        assertEquals(0, first(way(5, 9)))
        assertEquals(3, WayOrder.sensible(listOf(way(90, 58), way(95, 59), way(68, 60))).size)
    }
}
