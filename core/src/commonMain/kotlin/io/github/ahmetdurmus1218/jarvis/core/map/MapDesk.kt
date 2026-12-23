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
        is MapAsk.Go -> a.from == null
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
                val p = resolve(a.place) ?: return Reply("Haritada \"${a.place.said}\" bulamadım. Adını biraz değiştirip deneyin, örneğin ilçesiyle birlikte.")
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

    private suspend fun go(a: MapAsk.Go, here: LatLon?): Reply? {
        val own = a.to.own
        val to = if (own != null) places[own]?.let(::placeOf) ?: return Reply("${if (own == Saved.Kind.HOME) "Evinizin" else if (own == Saved.Kind.WORK) "İş yerinizin" else "Park yerinizin"} yeri kayıtlı değil. Haritada seçip kaydedin ya da oradayken ${if (own == Saved.Kind.HOME) "\"burası evim\"" else if (own == Saved.Kind.WORK) "\"burası iş yerim\"" else "\"buraya park ettim\""} deyin.")
        else resolve(a.to, strict = !a.sure)
        if (to == null) return if (a.sure) Reply("Haritada \"${a.to.said}\" bulamadım. Adını biraz değiştirip deneyin, örneğin ilçesiyle birlikte.") else null
        val from = a.from?.let { f -> f.own?.let { places[it]?.let(::placeOf) } ?: resolve(f, strict = !a.sure) }
        if (a.from != null && from == null) return if (a.sure) Reply("Haritada \"${a.from.said}\" bulamadım.") else null
        wayTo(MapEnd(to.title, to.at), if (from != null) MapEnd(from.title, from.at) else MapEnd.HERE, a.by, a.avoidTolls)
        val why = settle()
        val r = _state.value.route ?: return Reply("${to.title}${if (to.area.isNotEmpty()) " (${to.area})" else ""}: ${why ?: "yol bulamadım."}")
        val names = if (from != null) "${from.title} – ${to.title}" else to.title + (if (to.area.isNotEmpty() && !to.kind.settlement && own == null) " (${to.area})" else "")
        return Reply("$names: ${summary(r)}", drive = a.start && a.from == null && here != null)
    }

    /** The place meant: an exact name in any of its forms before a similar one. [strict]: only an exact one. */
    private suspend fun resolve(n: MapAsk.Named, strict: Boolean = false): Place? = withContext(worker) {
        val m = map ?: return@withContext null
        val near = _state.value.fix?.at
        var similar: Place? = null
        for (f in n.forms) {
            val p = runCatching { m.places.find("$f ", near, 5) }.getOrDefault(emptyList()).ifEmpty { null } ?: continue
            val asked = PlaceWords.tokens(f)
            p.firstOrNull { val own = PlaceWords.tokens(it.name); own.isNotEmpty() && (own == asked || asked.containsAll(own) || own.containsAll(asked)) }?.let { return@withContext it }
            if (similar == null) similar = p.first()
        }
        if (strict) null else similar
    }

    companion object {
        const val NO_ASSEMBLY = "Haritamda yakınınızda kayıtlı bir toplanma alanı yok; harita bu konuda eksik olabilir. Resmî listeyi internetiniz varken e-Devlet'te \"Acil Toplanma Alanı Sorgulama\" ile öğrenip burada kaydedin. Deprem anında binalardan, direklerden ve duvarlardan uzak açık bir alana gidin."
        const val NO_FIX = "Konumunuzu henüz bilmiyorum. Konum iznini ve telefonun konum ayarını açın ya da başlangıcı haritadan seçin."
        private val COORDINATES = Regex("^(-?\\d{1,2}[.,]\\d{2,})\\s*[,; ]\\s*(-?\\d{1,3}[.,]\\d{2,})$")
        fun coordinatesText(p: LatLon): String { fun f(d: Double): String { val x = kotlin.math.abs(kotlin.math.round(d * 1e5).toLong()); return (if (d < 0) "-" else "") + "${x / 100_000}.${(x % 100_000).toString().padStart(5, '0')}" }; return "${f(p.lat)}, ${f(p.lon)}" }
    }
}
