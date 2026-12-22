package io.github.ahmetdurmus1218.jarvis.mapmaker

import io.github.ahmetdurmus1218.jarvis.core.map.FileMapBytes
import io.github.ahmetdurmus1218.jarvis.core.map.Geo
import io.github.ahmetdurmus1218.jarvis.core.map.LatLon
import io.github.ahmetdurmus1218.jarvis.core.map.PlaceKind
import io.github.ahmetdurmus1218.jarvis.core.map.RickMap
import io.github.ahmetdurmus1218.jarvis.core.map.RouteAnswer
import io.github.ahmetdurmus1218.jarvis.core.map.RoutePlanner
import io.github.ahmetdurmus1218.jarvis.core.map.RouteWish
import io.github.ahmetdurmus1218.jarvis.core.map.Travel
import java.io.File
import kotlin.system.exitProcess

/** Asks the whole country's map what everybody knows, before it is given to anyone. Exit code 1 if an answer is wrong. */
object CountryCheckMain {
    private var bad = 0
    private fun check(ok: Boolean, what: String) { println((if (ok) "  ok    " else "  WRONG ") + what); if (!ok) bad++ }

    @JvmStatic
    fun main(args: Array<String>) {
        val map = RickMap(FileMapBytes(File(args[0]))); val planner = RoutePlanner(map)
        val cities = listOf("Adana", "Adıyaman", "Afyonkarahisar", "Ağrı", "Amasya", "Ankara", "Antalya", "Artvin", "Aydın", "Balıkesir", "Bilecik", "Bingöl", "Bitlis", "Bolu", "Burdur", "Bursa", "Çanakkale",
            "Çankırı", "Çorum", "Denizli", "Diyarbakır", "Edirne", "Elazığ", "Erzincan", "Erzurum", "Eskişehir", "Gaziantep", "Giresun", "Gümüşhane", "Hakkâri", "Antakya", "Isparta", "Mersin", "İstanbul", "İzmir", "Kars",
            "Kastamonu", "Kayseri", "Kırklareli", "Kırşehir", "İzmit", "Konya", "Kütahya", "Malatya", "Manisa", "Kahramanmaraş", "Mardin", "Muğla", "Muş", "Nevşehir", "Niğde", "Ordu", "Rize", "Adapazarı", "Samsun",
            "Siirt", "Sinop", "Sivas", "Tekirdağ", "Tokat", "Trabzon", "Tunceli", "Şanlıurfa", "Uşak", "Van", "Yozgat", "Zonguldak", "Aksaray", "Bayburt", "Karaman", "Kırıkkale", "Batman", "Şırnak", "Bartın", "Ardahan",
            "Iğdır", "Yalova", "Karabük", "Kilis", "Osmaniye", "Düzce")
        println("81 cities by name")
        val at = HashMap<String, LatLon>()
        for (c in cities) { val p = map.places.find(c, null).firstOrNull(); if (p == null || !p.kind.settlement || !p.name.startsWith(c.take(4))) check(false, "$c → ${p?.name} ${p?.kind} ${p?.line}") else at[c] = p.at }
        check(at.size == cities.size, "${at.size} of ${cities.size} found")

        println("Known distances (kilometres by the usual road, ±12 %)")
        val known = listOf("Ankara|İstanbul|450", "Ankara|İzmir|585", "İstanbul|İzmir|480", "Ankara|Antalya|540", "İstanbul|Edirne|240", "Ankara|Konya|260", "Adana|Gaziantep|220", "Diyarbakır|Mardin|95", "Erzurum|Van|410",
            "Trabzon|Rize|75", "Samsun|Sinop|160", "Konya|Antalya|300", "İzmir|Muğla|220", "Kayseri|Sivas|195", "Bursa|Eskişehir|155", "Ankara|Samsun|405", "Edirne|Kars|1650", "Adana|Mersin|70", "Malatya|Elazığ|98")
        for (k in known) {
            val (a, b, km) = k.split('|'); val want = km.toDouble()
            val t = System.nanoTime(); val r = planner.plan(listOf(at.getValue(a), at.getValue(b)), RouteWish(others = 2)); val ms = (System.nanoTime() - t) / 1_000_000
            if (r !is RouteAnswer.Found) { check(false, "$a – $b: ${(r as RouteAnswer.None).why}"); continue }
            val x = r.routes[0]; val kmh = x.meters / x.seconds * 3.6
            check(x.meters / 1000 in want * 0.88..want * 1.12 && kmh in 45.0..115.0, "$a – $b: ${(x.meters / 1000).toInt()} km (expected about $km), ${(x.seconds / 60).toInt()} min, ${kmh.toInt()} km/h, ${x.via}, ${x.steps.size} steps, ${r.routes.size} ways, $ms ms")
            if (x.meters / 1000 !in want * 0.88..want * 1.12) for (y in r.routes) { println("        from ${at.getValue(a)} to ${at.getValue(b)}: ${(y.meters / 1000).toInt()} km, ${(y.seconds / 60).toInt()} min"); y.steps.zipWithNext().filter { (p, n) -> n.atMeters - p.atMeters > 8_000 }.forEach { (p, n) -> println("        ${((n.atMeters - p.atMeters) / 1000).toInt()} km after: ${p.text}") } }
        }
        println("Every city can be reached from Ankara")
        var far = 0
        for (c in cities) if (c != "Ankara") { val r = planner.plan(listOf(at.getValue("Ankara"), at.getValue(c)), RouteWish(others = 0)); if (r !is RouteAnswer.Found || r.routes[0].meters > Geo.meters(at.getValue("Ankara"), at.getValue(c)) * 2) { far++; check(false, "Ankara – $c") } }
        check(far == 0, "80 cities")

        println("Tolls, bridges, islands")
        fun way(a: LatLon, b: LatLon, w: RouteWish = RouteWish(others = 0)) = (planner.plan(listOf(a, b), w) as? RouteAnswer.Found)?.routes?.get(0)
        val taksim = LatLon(41.0370, 28.9850); val kadikoy = LatLon(40.9905, 29.0290)
        way(taksim, kadikoy).let { check(it != null && it.meters in 8_000.0..25_000.0 && !it.ferry, "Taksim – Kadıköy by car: ${it?.meters?.toInt()} m, ${it?.via}") }
        way(at.getValue("İstanbul"), at.getValue("Ankara"), RouteWish(avoidTolls = true, others = 0)).let { check(it != null && !it.toll, "İstanbul – Ankara without tolls: ${it?.meters?.toInt()} m, ${it?.via}") }
        way(LatLon(41.0370, 28.9850), LatLon(41.0256, 28.9744), RouteWish(Travel.FOOT)).let { check(it != null && it.meters in 1_200.0..2_600.0, "Taksim – Galata on foot: ${it?.meters?.toInt()} m, ${it?.let { x -> (x.seconds / 60).toInt() }} min") }
        way(LatLon(40.1467, 26.4086), LatLon(40.1964, 25.9050)).let { check(it != null && it.ferry, "Çanakkale – Gökçeada uses a ferry") }

        println("Places people ask for")
        val asked = listOf("Anıtkabir|39.925|32.837", "Ayasofya|41.0086|28.9802", "Topkapı Sarayı|41.0115|28.9834", "Galata Kulesi|41.0256|28.9742", "Kızılay|39.9208|32.8541", "Taksim|41.037|28.985", "İstanbul Havalimanı|41.262|28.742",
            "Esenboğa Havalimanı|40.128|32.995", "Sabiha Gökçen Havalimanı|40.899|29.309", "Pamukkale|37.92|29.12", "Kapadokya Havalimanı|38.77|34.53", "Bodrum|37.034|27.43", "Alanya|36.543|32.0", "Bağdat Caddesi Kadıköy|40.97|29.06",
            "istiklal caddesi beyoglu|41.034|28.978", "Ankara Şehir Hastanesi|39.9|32.76", "AŞTİ|39.918|32.812", "Konyaaltı|36.86|30.63", "Kordon İzmir|38.43|27.14", "Uludağ|40.07|29.2", "Ağrı Dağı|39.70|44.30", "Fethiye|36.65|29.12", "Mevlana Müzesi|37.8707|32.505",
            "Efes Antik Kenti|37.94|27.34", "Göbeklitepe|37.223|38.922", "Sümela Manastırı|40.69|39.658", "Beşiktaş|41.043|29.007", "Orta Doğu Teknik Üniversitesi|39.891|32.78", "Kapalıçarşı|41.0106|28.968", "Tunalı Hilmi Caddesi|39.905|32.86")
        for (q in asked) {
            val (n, la, lo) = q.split('|'); val want = LatLon(la.toDouble(), lo.toDouble())
            val t = System.nanoTime(); val got = map.places.find(n, null).take(3); val ms = (System.nanoTime() - t) / 1_000_000
            val hit = got.indexOfFirst { Geo.meters(it.at, want) < 9_000 }
            check(hit >= 0, "$n → ${got.joinToString(" / ") { "${it.name} (${it.kind.label}, ${it.area})" }} · place ${hit + 1} · $ms ms")
        }
        println("Names that many places have: the known one comes first")
        for (q in listOf("Taksim|41.037|28.985", "Kızılay|39.9208|32.8541", "Uludağ|40.07|29.2", "Ayasofya|41.0086|28.9802", "Kapalıçarşı|41.0106|28.968", "Kordon İzmir|38.43|27.14", "Kadıköy|40.99|29.03", "Çankaya|39.9|32.86",
            "Moda|40.984|29.026", "Alsancak|38.437|27.143", "Bahçelievler Ankara|39.92|32.82", "Eminönü|41.017|28.971", "Sultanahmet|41.006|28.977", "Nişantaşı|41.051|28.993", "Erciyes|38.53|35.45", "Van|38.5|43.38", "Esenboğa Havalimanı|40.128|32.995")) {
            val (n, la, lo) = q.split('|'); val got = map.places.find(n, null).take(3)
            check(got.isNotEmpty() && Geo.meters(got[0].at, LatLon(la.toDouble(), lo.toDouble())) < 12_000, "$n → ${got.joinToString(" / ") { "${it.name} (${it.kind.label}, ${it.area})" }}")
        }
        println("Asked in Kızılay: what is near counts, a famous far place is still found")
        for (q in listOf("Ulus|39.941|32.854", "Bahçelievler|39.92|32.82", "Kadıköy|40.99|29.03", "Bodrum|37.034|27.43", "Alanya|36.543|32.0", "Taksim|41.037|28.985", "İzmir|38.42|27.14", "Uludağ|40.07|29.2", "Tunalı Hilmi|39.906|32.86")) {
            val (n, la, lo) = q.split('|'); val got = map.places.find(n, LatLon(39.9208, 32.8541)).take(3)
            check(got.isNotEmpty() && Geo.meters(got[0].at, LatLon(la.toDouble(), lo.toDouble())) < 12_000, "$n → ${got.joinToString(" / ") { "${it.name} (${it.kind.label}, ${it.area})" }}")
        }
        println("Nearest, and where am I")
        for ((n, p) in listOf("Kızılay" to LatLon(39.9208, 32.8541), "Taksim" to taksim, "Van" to at.getValue("Van"), "Tuz Gölü" to LatLon(38.75, 33.35))) for (k in listOf(PlaceKind.PHARMACY, PlaceKind.HOSPITAL, PlaceKind.FUEL, PlaceKind.ASSEMBLY)) {
            val t = System.nanoTime(); val got = map.places.nearest(k, p, 3); val ms = (System.nanoTime() - t) / 1_000_000
            // Volunteers have drawn the assembly areas of only some provinces; the app says so where there is none.
            check(k == PlaceKind.ASSEMBLY || got.isNotEmpty() && got[0].second < 80_000, "$n ${k.label}: ${got.joinToString(" / ") { "${it.first.name} ${it.second.toInt()} m" }} · $ms ms")
        }
        for ((p, want) in listOf(LatLon(39.9208, 32.8541) to "Ankara", taksim to "İstanbul", LatLon(38.4237, 27.1428) to "İzmir", LatLon(37.9100, 40.2370) to "Diyarbakır", LatLon(36.8970, 30.7130) to "Antalya")) map.places.whereIs(p).let { check(want in it.text, "$p: ${it.text}") }
        println(if (bad == 0) "Everything right." else "$bad wrong")
        if (bad > 0) exitProcess(1)
    }
}
