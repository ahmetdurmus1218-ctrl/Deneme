package io.github.ahmetdurmus1218.jarvis.core.map

import io.github.ahmetdurmus1218.jarvis.core.text.Turkish
import kotlin.math.roundToInt

/** The Turkish of the road: names with their endings, distances and times. */
object RoadWords {
    private const val BACK = "aıou"
    private const val FRONT = "eiöü"

    /** "Atatürk Caddesi" → "Atatürk Caddesi'ne", "Ankara" → "Ankara'ya", "1453. Sokak" → "1453. Sokak'a". */
    fun toward(name: String): String {
        val low = Turkish.lowercase(name).trimEnd(')', '.', ' ')
        val v = low.lastOrNull { it in BACK || it in FRONT || it.isDigit() } ?: return "$name yönüne"
        if (low.last().isDigit()) return "$name yoluna"
        val a = if (v in BACK) "a" else "e"
        return when {
            low.last() !in BACK && low.last() !in FRONT -> "$name'$a"
            possessive(low) -> "$name'n$a"
            else -> "$name'y$a"
        }
    }

    /** "Atatürk Caddesi" → "Atatürk Caddesi'nde", "Ankara" → "Ankara'da". */
    fun on(name: String): String {
        val low = Turkish.lowercase(name).trimEnd(')', '.', ' ')
        val v = low.lastOrNull { it in BACK || it in FRONT || it.isDigit() } ?: return "$name yolunda"
        if (low.last().isDigit()) return "$name yolunda"
        val a = if (v in BACK) "a" else "e"
        val d = if (low.last() in "fstkçşhp") "t" else "d"
        return if (possessive(low)) "$name'n$d$a" else "$name'$d$a"
    }

    private val OWNED = listOf(
        "caddesi", "sokağı", "bulvarı", "yolu", "meydanı", "köprüsü", "tüneli", "kavşağı", "çıkmazı", "geçidi", "mahallesi", "köyü", "parkı",
        "hastanesi", "havalimanı", "istasyonu", "durağı", "iskelesi", "otogarı", "üniversitesi", "okulu", "lisesi", "camii", "camisi", "müzesi",
        "çarşısı", "merkezi", "sitesi", "kampüsü", "sahili", "plajı", "ormanı", "gölü", "dağı", "kalesi", "eczanesi", "binası", "müdürlüğü",
        "stadyumu", "stadı", "limanı", "vadisi", "tepesi", "viyadüğü", "altgeçidi", "üstgeçidi", "bağlantısı", "alanı", "ilçesi", "ili", "mevkii",
    )
    private fun possessive(low: String): Boolean = OWNED.any { low.endsWith(it) && (low.length == it.length || low[low.length - it.length - 1] == ' ') }

    /** "2,4 km", "350 m", "40 m". */
    fun distance(meters: Double): String = when {
        meters < 95 -> "${((meters / 10).roundToInt() * 10).coerceAtLeast(if (meters < 1) 0 else 10)} m"
        meters < 975 -> "${(meters / 50).roundToInt() * 50} m"
        meters < 9_950 -> (meters / 100).roundToInt().let { if (it % 10 == 0) "${it / 10} km" else "${it / 10},${it % 10} km" }
        else -> "${(meters / 1000).roundToInt()} km"
    }

    fun spokenDistance(meters: Double): String = distance(meters).let { if (it.endsWith(" km")) it.dropLast(2) + "kilometre" else it.dropLast(1) + "metre" }

    /** "1 sa 25 dk", "12 dk". */
    fun time(seconds: Double): String {
        val m = (seconds / 60).roundToInt().coerceAtLeast(1)
        return when {
            m < 60 -> "$m dk"
            m % 60 == 0 -> "${m / 60} sa"
            else -> "${m / 60} sa ${m % 60} dk"
        }
    }

    fun spokenTime(seconds: Double): String = time(seconds).replace(" sa", " saat").replace(" dk", " dakika")
}
