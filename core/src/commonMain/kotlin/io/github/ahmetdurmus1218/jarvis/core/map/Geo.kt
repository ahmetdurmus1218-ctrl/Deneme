package io.github.ahmetdurmus1218.jarvis.core.map

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** A place on the earth, in degrees. */
data class LatLon(val lat: Double, val lon: Double) {
    val latE6: Int get() = (lat * 1e6).roundToInt()
    val lonE6: Int get() = (lon * 1e6).roundToInt()

    companion object {
        fun e6(lat: Int, lon: Int) = LatLon(lat / 1e6, lon / 1e6)
    }
}

object Geo {
    const val EARTH_M = 6_371_008.8
    /** Metres of one degree north–south. */
    const val DEGREE_M = EARTH_M * PI / 180

    fun meters(a: LatLon, b: LatLon): Double {
        val dLat = (b.lat - a.lat) * PI / 180
        val dLon = (b.lon - a.lon) * PI / 180
        val h = sin(dLat / 2).let { it * it } + cos(a.lat * PI / 180) * cos(b.lat * PI / 180) * sin(dLon / 2).let { it * it }
        return 2 * EARTH_M * asin(sqrt(h.coerceIn(0.0, 1.0)))
    }

    /** Good to a few centimetres on the short pieces of a road. */
    fun shortMeters(lat1: Int, lon1: Int, lat2: Int, lon2: Int): Double {
        val k = DEGREE_M / 1e6
        return hypot((lat2 - lat1) * k, (lon2 - lon1) * k * cos((lat1 + (lat2 - lat1) / 2) * 1e-6 * PI / 180))
    }

    /** Compass direction from [a] to [b]: 0 north, 90 east. */
    fun bearing(a: LatLon, b: LatLon): Double {
        val k = cos((a.lat + b.lat) / 2 * PI / 180)
        val d = atan2((b.lon - a.lon) * k, b.lat - a.lat) * 180 / PI
        return (d + 360) % 360
    }

    /** From direction [from] to [to], -180..180; positive is to the right. */
    fun turn(from: Double, to: Double): Double = ((to - from + 540) % 360 + 360) % 360 - 180

    // Web Mercator, 0..1 across the world, y down.
    fun x(lon: Double): Double = (lon + 180) / 360
    fun y(lat: Double): Double = (1 - ln(tan(lat * PI / 180) + 1 / cos(lat * PI / 180)) / PI) / 2
    fun lon(x: Double): Double = x * 360 - 180
    fun lat(y: Double): Double = (2 * atan(exp(PI * (1 - 2 * y))) - PI / 2) * 180 / PI

    fun word(bearing: Double): String =
        listOf("kuzey", "kuzeydoğu", "doğu", "güneydoğu", "güney", "güneybatı", "batı", "kuzeybatı")[((bearing + 22.5) % 360 / 45).toInt()]
}

/** The nearest point of a segment to a position, in a flat picture of the neighbourhood. */
class SegmentHit(val meters: Double, val part: Double) {
    companion object {
        fun of(p: LatLon, lat1: Int, lon1: Int, lat2: Int, lon2: Int): SegmentHit {
            val k = Geo.DEGREE_M / 1e6
            val c = cos(p.lat * PI / 180)
            val ax = (lon1 - p.lon * 1e6) * k * c; val ay = (lat1 - p.lat * 1e6) * k
            val bx = (lon2 - p.lon * 1e6) * k * c; val by = (lat2 - p.lat * 1e6) * k
            val dx = bx - ax; val dy = by - ay
            val len = dx * dx + dy * dy
            val t = if (len == 0.0) 0.0 else (-(ax * dx + ay * dy) / len).coerceIn(0.0, 1.0)
            return SegmentHit(hypot(ax + t * dx, ay + t * dy), t)
        }
    }
}
