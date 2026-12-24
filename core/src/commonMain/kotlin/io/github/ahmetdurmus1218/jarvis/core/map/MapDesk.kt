package io.github.ahmetdurmus1218.jarvis.core.map

import io.github.ahmetdurmus1218.jarvis.core.text.Turkish
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A place of the user's own. Kept in a small file on the device. */
data class Saved(val kind: Kind, val name: String, val at: LatLon) {
    enum class Kind(val label: String) { HOME("Ev"), WORK("İş"), CAR("Park yeri"), MARK("İşaretim"), STAR("Kayıtlı yer"), RECENT("Son aranan") }
}

/** The user's own places and last searches, one a line. */
class SavedPlaces(private val read: () -> String?, private val write: (String) -> Unit) {
    fun all(): List<Saved> = read().orEmpty().lines().mapNotNull { l ->
        val p = l.split('\t')
        if (p.size != 4) return@mapNotNull null
        val kind = Saved.Kind.entries.firstOrNull { it.name == p[0] } ?: return@mapNotNull null
        Saved(kind, p[3], LatLon(p[1].toDoubleOrNull() ?: return@mapNotNull null, p[2].toDoubleOrNull() ?: return@mapNotNull null))
    }

    private fun put(l: List<Saved>) = write(l.joinToString("\n") { "${it.kind.name}\t${it.at.lat}\t${it.at.lon}\t${it.name.replace('\t', ' ').replace('\n', ' ')}" })

    /** Home, work, the car and the mark exist once; the newest wins. */
    fun keep(s: Saved) {
        val old = all().filter { o -> if (s.kind == Saved.Kind.STAR || s.kind == Saved.Kind.RECENT) !(o.kind == s.kind && Geo.meters(o.at, s.at) < 30 && o.name == s.name) else o.kind != s.kind }
        val next = listOf(s) + old
        val recent = next.filter { it.kind == Saved.Kind.RECENT }.drop(15).toSet()
        put(next.filter { it !in recent })
    }

    fun drop(s: Saved) = put(all().filter { it != s })
    fun forgetRecent() = put(all().filter { it.kind != Saved.Kind.RECENT })
    operator fun get(k: Saved.Kind): Saved? = all().firstOrNull { it.kind == k }
}

/** One end of a way, or a stop on it. */
data class MapEnd(val name: String, val at: LatLon?, val here: Boolean = false) {
    companion object { val HERE = MapEnd("Konumunuz", null, true) }
}

data class MapState(
    /** The map file is there and readable. */
    val ready: Boolean = false,
    val date: String = "",
    val problem: String? = null,
    val fix: Fix? = null,
    /** The place whose card is open. */
    val picked: Place? = null,
    /** What a search or "en yakın …" found, shown on the map. */
    val found: List<Place> = emptyList(),
    val foundTitle: String = "",
    /** Start, stops, destination; empty: no way asked for. */
    val ends: List<MapEnd> = emptyList(),
    val wish: RouteWish = RouteWish(),
    val routes: List<Route> = emptyList(),
    val chosen: Int = 0,
    val busy: Boolean = false,
    val notice: String? = null,
    val guidance: Guidance? = null,
    val driving: Boolean = false,
    val muted: Boolean = false,
    val saved: List<Saved> = emptyList(),
) {
    val route: Route? get() = routes.getOrNull(chosen)
    val missing: Boolean get() = ends.isNotEmpty() && ends.any { it.at == null && !it.here }
}

/**
 * Everything the map can do, without its picture: search, ways, guidance, the user's own places and the answers
 * to what is asked in the chat. The screen shows [state]; the platform gives positions to [onFix]; so the whole of
 * it, a drive included, is tested without a phone.
 */
class MapDesk(
    private val scope: CoroutineScope,
    private val open: () -> MapBytes?,
    val places: SavedPlaces,
    private val worker: CoroutineDispatcher,
    /** Spoken guidance. */
    private val say: (String) -> Unit = {},
) {
    private val _state = MutableStateFlow(MapState(saved = places.all()))
    val state: StateFlow<MapState> = _state.asStateFlow()

    var map: RickMap? = null
        private set
    private var planner: RoutePlanner? = null
    private var navigator: Navigator? = null
    private var planning: Job? = null
    private var searches = 0
    private var planned = 0
    private var lastReroute = -100_000L

    /** Looks for the map file (again): at the start, and after it was installed or removed. */
    /** Lets go of the file (it is about to be deleted). */
    fun shut() {
        planning?.cancel(); planned++
        if (_state.value.driving) endDrive()
        map = null; planner = null; navigator = null
        _state.update { MapState(saved = places.all(), fix = it.fix) }
    }

    fun reopen() {
        val bytes = runCatching(open).getOrNull()
        if (bytes == null) { map = null; planner = null; navigator = null; _state.update { MapState(saved = places.all(), fix = it.fix) }; return }
        try {
            val m = RickMap(bytes)
            map = m; planner = null
            _state.update { it.copy(ready = true, date = m.date, problem = null) }
        } catch (e: Exception) {
            map = null; planner = null
            _state.update { it.copy(ready = false, problem = (e as? RickMap.Broken)?.message ?: "Harita dosyası okunamadı") }
        }
    }

    private fun planner(): RoutePlanner? = planner ?: map?.let { RoutePlanner(it).also { p -> planner = p } }

    // ---- searching ----

    /** "39.92, 32.85" typed or pasted. */
    private fun coordinates(text: String): LatLon? {
        val m = COORDINATES.matchEntire(text.trim()) ?: return null
        val a = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
        val b = m.groupValues[2].replace(',', '.').toDoubleOrNull() ?: return null
        return LatLon(a, b).takeIf { a in -90.0..90.0 && b in -180.0..180.0 }
    }

    /** Places for what is typed. [near]: the middle of the screen. An answer that comes too late is null. */
    suspend fun search(text: String, near: LatLon?): List<Place>? {
        val m = map ?: return emptyList()
        val number = ++searches
        coordinates(text)?.let { c -> return listOf(spotAt(c)) }
        val found = withContext(worker) { if (number != searches) null else runCatching { m.places.find(text, near ?: _state.value.fix?.at, 25) }.getOrDefault(emptyList()) } ?: return null
        val t = Turkish.normalize(text)
        val own = places.all().filter { it.kind != Saved.Kind.RECENT && t.length >= 2 && (Turkish.normalize(it.name).startsWith(t) || Turkish.normalize(it.kind.label).startsWith(t)) }.map(::placeOf)
        return if (number == searches) own + found else null
    }

    fun placeOf(s: Saved): Place = Place(if (s.kind == Saved.Kind.STAR || s.kind == Saved.Kind.RECENT) s.name else s.kind.label, PlaceKind.OTHER, s.at, if (s.kind == Saved.Kind.STAR || s.kind == Saved.Kind.RECENT) "" else s.name)

    /** A touched spot: named after its street. */
    suspend fun spotAt(p: LatLon): Place {
        val m = map ?: return Place("İşaretlenen yer", PlaceKind.OTHER, p)
        val w = withContext(worker) { runCatching { m.places.whereIs(p) }.getOrNull() }
        return Place(w?.street?.ifEmpty { null } ?: "İşaretlenen yer", PlaceKind.OTHER, p, w?.text?.removePrefix(w.street)?.trim(',', ' ').orEmpty())
    }

    /** The sign touched on the map, with everything the file knows about it. */
    suspend fun pickSign(name: String, kind: PlaceKind, at: LatLon) {
        val m = map ?: return
        val full = withContext(worker) {
            runCatching {
                val near = if (name.isEmpty()) emptyList() else m.places.find("$name ", at, 8)
                near.firstOrNull { it.name == name && Geo.meters(it.at, at) < (if (kind.settlement) 5_000 else 150) } ?: m.places.nearest(kind, at, 1, 150.0).firstOrNull()?.first
            }.getOrNull()
        }
        pick(full ?: Place(name, kind, at))
    }

    fun pick(p: Place?) = _state.update { it.copy(picked = p, notice = null) }
    fun show(list: List<Place>, title: String) = _state.update { it.copy(found = list, foundTitle = title, picked = null) }
    fun clearFound() = _state.update { it.copy(found = emptyList(), foundTitle = "") }
    fun forgetNotice() = _state.update { it.copy(notice = null) }

    suspend fun nearest(kind: PlaceKind, around: LatLon, limit: Int = 10): List<Pair<Place, Double>> {
        val m = map ?: return emptyList()
        val got = withContext(worker) { runCatching { m.places.nearest(kind, around, limit) }.getOrDefault(emptyList()) }
        show(got.map { it.first }, kind.label)
        return got
    }

    // ---- the user's places ----

    fun keep(s: Saved) { places.keep(s); _state.update { it.copy(saved = places.all()) } }
    fun drop(s: Saved) { places.drop(s); _state.update { it.copy(saved = places.all()) } }
    fun forgetRecent() { places.forgetRecent(); _state.update { it.copy(saved = places.all()) } }

    // ---- ways ----

    /** Opens the way to [to], from here unless [from] is given, and works it out. */
    fun wayTo(to: MapEnd, from: MapEnd = MapEnd.HERE, by: Travel? = null, avoidTolls: Boolean? = null) {
        if (_state.value.driving) endDrive()
        _state.update { it.copy(ends = listOf(from, to), picked = null, found = emptyList(), wish = it.wish.copy(by = by ?: it.wish.by, avoidTolls = avoidTolls ?: it.wish.avoidTolls)) }
        plan()
    }

    fun setEnds(ends: List<MapEnd>) { _state.update { it.copy(ends = ends) }; plan() }
    fun setWish(w: RouteWish) { _state.update { it.copy(wish = w) }; plan() }
    fun choose(i: Int) = _state.update { it.copy(chosen = i.coerceIn(0, (it.routes.size - 1).coerceAtLeast(0))) }
    fun closeWay() { planning?.cancel(); planned++; if (_state.value.driving) endDrive(); _state.update { it.copy(ends = emptyList(), routes = emptyList(), chosen = 0, busy = false, notice = null) } }

    fun plan() {
        planning?.cancel()
        planning = scope.launch { planNow() }
    }

    /** Works out the ways between the chosen ends; the result is in [state]. Null when it worked, else why not. */
    suspend fun planNow(): String? {
        val number = ++planned
        val s = _state.value
        val points = s.ends.map { if (it.here) s.fix?.at else it.at }
        if (s.ends.size < 2) return null
        if (points.any { it == null }) {
            val why = if (s.ends.withIndex().any { (i, e) -> e.here && points[i] == null }) NO_FIX else null
            _state.update { it.copy(routes = emptyList(), chosen = 0, busy = false, notice = why) }
            return why ?: "Başlangıç ve varış yerini seçin."
        }
        _state.update { it.copy(busy = true, notice = null) }
        val answer = withContext(worker) {
            if (number != planned) return@withContext null
            runCatching { planner()?.plan(points.filterNotNull(), s.wish, s.fix?.takeIf { s.ends[0].here && (it.speed ?: 0.0) > 3 }?.bearing) { number != planned } }.getOrNull() ?: RouteAnswer.None("Yol hesaplanamadı.")
        }
        if (number != planned || answer == null) return null
        return when (answer) {
            is RouteAnswer.Found -> { _state.update { it.copy(routes = answer.routes, chosen = 0, busy = false, notice = null) }; null }
            is RouteAnswer.None -> { _state.update { it.copy(routes = emptyList(), chosen = 0, busy = false, notice = answer.why) }; answer.why }
        }
    }

    // ---- driving ----

    fun beginDrive(): Boolean {
        val s = _state.value
        val r = s.route ?: return false
        if (!s.ends.first().here) return false
        navigator = Navigator(r)
        lastReroute = -100_000L
        _state.update { it.copy(driving = true, picked = null, found = emptyList(), guidance = null, notice = null) }
        s.fix?.let(::onFix)
        return true
    }

    fun endDrive() {
        navigator = null
        _state.update { it.copy(driving = false, guidance = null) }
    }

    fun mute(on: Boolean) = _state.update { it.copy(muted = on) }

    /** The position is too old to be "here". */
    fun forgetFix() = _state.update { it.copy(fix = null) }

    /** A position from the phone, on the caller's thread; the caller sends them one after the other. */
    fun onFix(fix: Fix) {
        _state.update { it.copy(fix = fix) }
        val nav = navigator ?: return
        val g = nav.update(fix)
        _state.update { it.copy(guidance = g) }
        g.say?.let { if (!_state.value.muted) say(it) }
        if (g.arrived) { navigator = null; return }
        if (g.offRoute && fix.timeMs - lastReroute > 5_000) { lastReroute = fix.timeMs; reroute(fix) }
    }

    private fun reroute(fix: Fix) {
        val s = _state.value
        val number = ++planned
        // Stops that are already behind are not visited again.
        val gone = navigator?.route?.let { r -> val done = s.guidance?.done ?: 0.0; r.steps.count { it.turn == Maneuver.ARRIVE && it.atMeters <= done + 30 } } ?: 0
        val rest = s.ends.drop(1).drop(gone.coerceAtMost(s.ends.size - 2)).mapNotNull { it.at }
        if (rest.isEmpty()) return
        planning?.cancel()
        planning = scope.launch {
            _state.update { it.copy(busy = true) }
            val a = withContext(worker) { if (number != planned) null else runCatching { planner()?.plan(listOf(fix.at) + rest, s.wish.copy(others = 0), fix.bearing.takeIf { (fix.speed ?: 0.0) > 2 }) { number != planned } }.getOrNull() }
            if (number != planned) return@launch
            _state.update { it.copy(busy = false) }
            if (a is RouteAnswer.Found && _state.value.driving) {
                val left = s.ends.drop(1).drop(gone.coerceAtMost(s.ends.size - 2))
                navigator = Navigator(a.routes.first())
                _state.update { it.copy(routes = a.routes, chosen = 0, ends = listOf(MapEnd.HERE) + left) }
                if (!_state.value.muted) say("Yeni rota hesaplandı.")
            }
        }
    }

    // ---- asked in the chat ----

    /** [text] is shown and said. [screen]: the map comes to the front. */
    class Reply(val text: String, val screen: Boolean = true, val drive: Boolean = false)

    /** Whether the answer needs to know where the user is (then the permission is asked first). */
    fun needsPlace(a: MapAsk): Boolean = when (a) {
        MapAsk.WhereAmI, is MapAsk.Nearest, is MapAsk.Keep, is MapAsk.BackTo -> true
        is MapAsk.Go -> a.from == null && !a.to.here && !(a.to.pointed && _state.value.picked == null) && !(a.to.own?.let { places[it] == null } ?: false)
        MapAsk.Begin -> !_state.value.driving && _state.value.ends.size >= 2
        else -> false
    }

    /** The answer to [a]; null when it was not meant for the map after all, so the chat answers it. */
    suspend fun answer(a: MapAsk): Reply? {
        if (map == null) return null
        val here = _state.value.fix?.at
        return when (a) {
            MapAsk.Open -> Reply("Haritayı açıyorum.")
            MapAsk.WhereAmI -> here?.let { p ->
                val w = withContext(worker) { map!!.places.whereIs(p) }
                val by = w.landmark?.takeIf { it.second < 400 }?.let { (l, d) -> " ${l.title} ${RoadWords.spokenDistance(d)} uzağınızda." }.orEmpty()
                if (w.text.isEmpty()) Reply("Konumunuz ${coordinatesText(p)}; bu nokta haritanın dışında ya da yakınında adı olan bir yer yok.")
                else Reply("${RoadWords.on(w.text)}siniz.$by".let { t -> t.replace("dasiniz", "dasınız").replace("tasiniz", "tasınız") })
            } ?: Reply(NO_FIX)
            is MapAsk.Nearest -> {
                if (here == null) return Reply(NO_FIX)
                val got = nearest(a.kind, here)
                val urgent = if (a.urgent) " Acil bir durumsa önce 112'yi arayın." else ""
                if (a.kind == PlaceKind.ASSEMBLY && (got.firstOrNull()?.second ?: 1e9) > 15_000) { clearFound(); return Reply(NO_ASSEMBLY + urgent) }
                val (p, d) = got.firstOrNull() ?: return Reply("Yakınınızda ${Turkish.lowercase(a.kind.label)} bulamadım.$urgent")
                val open = if (a.kind == PlaceKind.PHARMACY) " Nöbetçi olup olmadığını internetsiz bilemem." else ""
                if (a.go) {
                    wayTo(MapEnd(p.title, p.at), by = a.by)
                    val why = settle()
                    val r = _state.value.route ?: return Reply("${p.title}: ${why ?: "yol bulamadım."}$urgent")
                    return Reply("En yakın ${Turkish.lowercase(a.kind.label)}: ${p.title}. ${summary(r)}$open$urgent", drive = true)
                }
                Reply("En yakın ${Turkish.lowercase(a.kind.label)}: ${p.title}, ${Geo.word(Geo.bearing(here, p.at))} yönünde ${RoadWords.spokenDistance(d)} uzakta${if (p.street.isNotEmpty()) ", ${RoadWords.on(p.street)}" else ""}.$open$urgent")
            }
            is MapAsk.Show -> {
                val p = fixed(a.place) { } ?: resolve(a.place, here) ?: return Reply(notFound(a.place.said))
                closeWay(); clearFound(); pick(p)
                Reply("${p.title}${if (p.area.isNotEmpty()) " (${p.area})" else ""} haritada.")
            }
            is MapAsk.Go -> go(a, here)
            is MapAsk.Keep -> {
                if (here == null) return Reply(NO_FIX)
                val name = spotAt(here).let { listOf(it.name, it.area).filter { s -> s.isNotEmpty() }.joinToString(", ") }
                keep(Saved(a.what, name, here))
                Reply(when (a.what) {
                    Saved.Kind.HOME -> "Burayı eviniz olarak kaydettim. \"Eve götür\" demeniz yeter."
                    Saved.Kind.WORK -> "Burayı iş yeriniz olarak kaydettim. \"İşe götür\" demeniz yeter."
                    Saved.Kind.CAR -> "Park yerinizi kaydettim. \"Arabam nerede?\" diye sorun, sizi geri götürürüm."
                    else -> "Burayı işaretledim. \"İşaretime götür\" demeniz yeter."
                }, screen = false)
            }
            is MapAsk.BackTo -> {
                val s = places[a.what] ?: return Reply(if (a.what == Saved.Kind.CAR) "Park yeriniz kayıtlı değil. Park edince \"arabayı buraya park ettim\" deyin." else "Kayıtlı bir işaretiniz yok. \"Burayı işaretle\" deyin.", screen = false)
                if (here == null) { pick(placeOf(s)); return Reply("${s.kind.label}: ${s.name}. $NO_FIX") }
                wayTo(MapEnd(s.kind.label, s.at), by = if (Geo.meters(here, s.at) < 3_000) Travel.FOOT else Travel.CAR)
                val why = settle()
                val r = _state.value.route ?: return Reply(why ?: "Yol bulamadım.")
                Reply("${s.kind.label}: ${s.name}. ${summary(r)}")
            }
            MapAsk.Begin -> begin(here)
            MapAsk.EndDrive -> if (_state.value.driving) { closeWay(); Reply("Navigasyon bitti.", screen = false) } else if (_state.value.ends.isNotEmpty()) { closeWay(); Reply("Rotayı kapattım.", screen = false) } else null
            MapAsk.HowFar -> _state.value.guidance?.takeIf { _state.value.driving }?.let { Reply("${RoadWords.spokenDistance(it.metersLeft)}, yaklaşık ${RoadWords.spokenTime(it.secondsLeft)} kaldı.") }
        }
    }

    private suspend fun settle(): String? { planning?.cancel(); return planNow() }

    private fun summary(r: Route): String {
        val how = when (r.by) { Travel.CAR -> "Araçla"; Travel.FOOT -> "Yürüyerek"; Travel.BIKE -> "Bisikletle" }
        return "$how ${RoadWords.spokenDistance(r.meters)}, yaklaşık ${RoadWords.spokenTime(r.seconds)}" + (if (r.via.isNotEmpty() && r.meters > 3_000) ", ${r.via} üzerinden" else "") + "." +
            (if (r.ferry) " Yolda feribot var." else "") + (if (r.toll) " Paralı yol içeriyor." else "") + (if (r.by == Travel.CAR && r.meters > 3_000) " Trafik durumu hesaba katılmadı." else "")
    }

    /** Whether [a] names something the map has; asked before anything waits for the position ("ana ekrana dön" does not). */
    suspend fun knows(a: MapAsk.Go): Boolean = a.sure || resolve(a.to, _state.value.fix?.at, strict = true) != null

    /** The place of an end that is not looked up by name; null when it is, [missing] when it has none yet. */
    private fun fixed(n: MapAsk.Named, missing: (String) -> Unit): Place? {
        val own = n.own
        if (own != null) return places[own]?.let(::placeOf) ?: null.also {
            val (whose, how) = when (own) { Saved.Kind.HOME -> "Evinizin" to "burası evim"; Saved.Kind.WORK -> "İş yerinizin" to "burası iş yerim"; Saved.Kind.CAR -> "Park yerinizin" to "buraya park ettim"; else -> "İşaretinizin" to "burayı işaretle" }
            missing("$whose yeri kayıtlı değil. Haritada seçip kaydedin ya da oradayken \"$how\" deyin.")
        }
        if (n.pointed) return _state.value.picked ?: null.also { missing(WHICH) }
        return null
    }

    private suspend fun go(a: MapAsk.Go, here: LatLon?): Reply? {
        var missing: String? = null
        if (!a.sure && (a.to.own != null || a.to.pointed)) return null
        if (a.to.here) return Reply(if (a.from == null) WHICH else "Şu an olduğunuz yere yol tarifi vermem için konumunuzu bilmem gerekir.".takeIf { here == null } ?: WHICH)
        val start = a.from?.let { f -> fixed(f) { missing = it } }
        val end = fixed(a.to) { missing = it }
        missing?.let { return Reply(it) }
        val from: Place?; val to: Place?
        if (a.from != null && start == null && end == null && !a.from.said.isBlank()) {
            val pair = pair(a.from, a.to, here, strict = !a.sure)
            from = pair.first; to = pair.second
        } else {
            from = start ?: a.from?.let { resolve(it, here ?: end?.at, strict = !a.sure) }
            to = end ?: resolve(a.to, from?.at ?: here, strict = !a.sure)
        }
        if (a.from != null && from == null) return if (a.sure) Reply(notFound(a.from.said)) else null
        if (to == null) {
            // "rota Kadıköy Taksim", "Ankara İzmir arası": two names with nothing between them.
            if (a.sure && a.from == null && !a.fromHere) twoIn(a.to, here)?.let { (x, y) -> return drawn(a, listOf(MapEnd(x.title, x.at), MapEnd(y.title, y.at)), x, y, here) }
            return if (a.sure) Reply(notFound(a.to.said)) else null
        }
        val stops = ArrayList<Place>()
        for (v in a.via) { val p = fixed(v) { missing = it } ?: resolve(v, stops.lastOrNull()?.at ?: from?.at ?: here, strict = false); missing?.let { return Reply(it) }; stops += p ?: return Reply(notFound(v.said)) }
        // Already standing at the start that was named: then it is "from here", and it can be driven.
        val first = if (from == null || here != null && Geo.meters(here, from.at) < AT_START_M) MapEnd.HERE else MapEnd(from.title, from.at)
        return drawn(a, listOf(first) + stops.map { MapEnd(it.title, it.at) } + MapEnd(to.title, to.at), from, to, here)
    }

    private suspend fun drawn(a: MapAsk.Go, ends: List<MapEnd>, from: Place?, to: Place, here: LatLon?): Reply {
        wayTo(ends.last(), ends.first(), a.by, a.avoidTolls)
        if (ends.size > 2) { planning?.cancel(); _state.update { it.copy(ends = ends) } }
        val why = settle()
        fun full(p: Place) = p.title + (if (p.area.isNotEmpty() && !p.kind.settlement && p.id >= 0) " (${p.area})" else "")
        val r = _state.value.route ?: return Reply("${full(to)}: ${why ?: "yol bulamadım."}")
        val names = (listOfNotNull(from?.let(::full)) + ends.drop(1).dropLast(1).map { it.name } + full(to)).joinToString(" – ")
        return Reply("$names: ${summary(r)}", drive = a.start && ends.first().here && here != null)
    }

    /** "başlat": the way on the map, from where the user is. Null when there is none to start. */
    private suspend fun begin(here: LatLon?): Reply? {
        val s = _state.value
        if (s.driving) return Reply("Yol tarifi zaten sürüyor.")
        if (s.ends.size < 2 || s.ends.last().at == null) return null
        if (here == null) return Reply(NO_FIX)
        if (!s.ends.first().here) {
            // The start that was named stays on the way when the user is not there yet.
            _state.update { it.copy(ends = listOf(MapEnd.HERE) + s.ends.drop(1)) }
            val why = settle()
            if (_state.value.route == null) return Reply(why ?: "Yol bulamadım.")
        }
        val r = _state.value.route ?: run { val why = settle(); _state.value.route ?: return Reply(why ?: "Yol bulamadım.") }
        return Reply("${s.ends.last().name}: ${summary(r)} Yola çıkıyoruz.", drive = true)
    }

    private fun notFound(said: String) = "Haritada \"$said\" bulamadım. Adını biraz değiştirip deneyin, örneğin ilçesiyle birlikte."

    /** How well [p] is the place that was said: 3 its name exactly, 2 every word is in its name or area, 1 a slip of the finger away, 0 another place. */
    private fun fits(p: Place, said: String, strict: Boolean): Int {
        val asked = PlaceWords.tokens(said).filter { it !in GENERAL }.ifEmpty { return 0 }
        val own = PlaceWords.tokens(p.name)
        // "Güneş'ten Dünya'ya kaç km" is not about a statue called "Dünya Heykeli".
        if (strict && own.any { it !in asked && it !in OF_KIND }) return 0
        if (own.isEmpty()) return if (PlaceKind.ofWords(Turkish.normalize(said)) == p.kind) 2 else 0
        // The name and nothing else: "Van" before a shop called "VA-KO".
        if (own.toSet() == asked.toSet()) return 3
        val around = own + PlaceWords.tokens("${p.kind.label} ${p.street} ${p.area}")
        if (own.none { o -> asked.any { a -> near(o, a) > 0 } }) return 0
        return asked.minOf { a -> around.maxOf { near(it, a) } }
    }

    private fun near(own: String, asked: String): Int = when {
        own == asked -> 2
        asked.length >= 5 && (own.startsWith(asked) && asked.length * 10 >= own.length * 6 || io.github.ahmetdurmus1218.jarvis.core.router.Addressed.oneSlip(own, asked)) -> 1
        else -> 0
    }

    private fun candidates(n: MapAsk.Named, near: LatLon?, strict: Boolean, most: Int): List<Place> {
        val m = map ?: return emptyList()
        val found = n.forms.map { f -> runCatching { m.places.find("$f ", near, 8) }.getOrDefault(emptyList()).map { it to fits(it, f, strict) } }
        for (want in if (strict) listOf(3, 2) else listOf(3, 2, 1)) for (l in found) l.filter { it.second == want || want == 2 && it.second == 3 }.ifEmpty { null }?.let { return it.take(most).map { x -> x.first } }
        return emptyList()
    }

    /** The place meant: an exact name in any of its forms before a similar one. [strict]: only an exact one. */
    private suspend fun resolve(n: MapAsk.Named, near: LatLon?, strict: Boolean = false): Place? = withContext(worker) { candidates(n, near, strict, 1).firstOrNull() }

    /** Both ends together: "Kızılay'dan Ulus'a" is said of the two in Ankara, wherever the user is. */
    private suspend fun pair(from: MapAsk.Named, to: MapAsk.Named, here: LatLon?, strict: Boolean): Pair<Place?, Place?> = withContext(worker) {
        // Those around the user first, then the best known ones ("Ulus'tan Kızılay'a" asked in İstanbul).
        val starts = (candidates(from, here, strict, 4) + if (here != null) candidates(from, null, strict, 3) else emptyList()).distinctBy { it.id }.ifEmpty { return@withContext null to candidates(to, here, strict, 1).firstOrNull() }
        val ways = starts.take(if (starts[0].kind == PlaceKind.CITY || starts[0].kind == PlaceKind.PROVINCE) 1 else 7).mapIndexedNotNull { i, s ->
            val e = candidates(to, s.at, strict, 1).firstOrNull() ?: return@mapIndexedNotNull null
            val odd = listOf(s, e).sumOf { p -> if (p.kind.settlement) 0 else if (p.kind == PlaceKind.OFFICE || p.kind == PlaceKind.BUS_STOP) 25 else 6 }
            Triple(s, e, i * 7 + odd + 9 * kotlin.math.ln(1 + minOf(Geo.meters(s.at, e.at), 100_000.0) / 1_500))
        }
        ways.minByOrNull { it.third }?.let { it.first to it.second } ?: (starts[0] to null)
    }

    private suspend fun twoIn(n: MapAsk.Named, here: LatLon?): Pair<Place, Place>? {
        for (f in n.forms) {
            val w = f.split(' ').filter { it.isNotBlank() }
            if (w.size !in 2..8) continue
            for (k in 1 until w.size) {
                fun named(l: List<String>) = l.joinToString(" ").let { MapAsk.Named(it, listOf(it)) }
                val (a, b) = pair(named(w.take(k)), named(w.drop(k)), here, strict = true)
                if (a != null && b != null) return a to b
            }
        }
        return null
    }

    companion object {
        const val NO_ASSEMBLY = "Haritamda yakınınızda kayıtlı bir toplanma alanı yok; harita bu konuda eksik olabilir. Resmî listeyi internetiniz varken e-Devlet'te \"Acil Toplanma Alanı Sorgulama\" ile öğrenip burada kaydedin. Deprem anında binalardan, direklerden ve duvarlardan uzak açık bir alana gidin."
        const val NO_FIX = "Konumunuzu henüz bilmiyorum. Konum iznini ve telefonun konum ayarını açın ya da başlangıcı haritadan seçin."
        const val WHICH = "Nereden nereye gidelim? Yer adıyla söyleyin, örneğin \"Kadıköy'den Taksim'e gitmek istiyorum\" ya da \"buradan Taksim'e\". Haritada bir yere dokunup \"buraya götür\" de diyebilirsiniz."
        /** This close to the start that was named the user is taken to be there. */
        private const val AT_START_M = 400.0
        /** What a square, a mountain … is called after its own name; it may be left out. */
        private val OF_KIND = setOf("meydan", "dagi", "gol", "havalimani", "istasyon", "kale", "belediye", "merkez", "ili", "ilcesi")
        /** Words that say what a place is, not which. */
        private val GENERAL = setOf("semti", "ilcesi", "ili", "sehri", "sehir", "merkez", "merkezi", "tarafi", "civari", "taraf", "ilce", "semt", "bolgesi", "yakini")
        private val COORDINATES = Regex("^(-?\\d{1,2}[.,]\\d{2,})\\s*[,; ]\\s*(-?\\d{1,3}[.,]\\d{2,})$")
        fun coordinatesText(p: LatLon): String { fun f(d: Double): String { val x = kotlin.math.abs(kotlin.math.round(d * 1e5).toLong()); return (if (d < 0) "-" else "") + "${x / 100_000}.${(x % 100_000).toString().padStart(5, '0')}" }; return "${f(p.lat)}, ${f(p.lon)}" }
    }
}
