package io.github.ahmetdurmus1218.jarvis.ui.map

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.geometry.Offset
import io.github.ahmetdurmus1218.jarvis.core.map.CityAhead
import io.github.ahmetdurmus1218.jarvis.ui.fx.moving
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import io.github.ahmetdurmus1218.jarvis.core.map.Fix
import io.github.ahmetdurmus1218.jarvis.core.map.Geo
import io.github.ahmetdurmus1218.jarvis.core.map.LatLon
import io.github.ahmetdurmus1218.jarvis.core.map.Maneuver
import io.github.ahmetdurmus1218.jarvis.core.map.MapAsk
import io.github.ahmetdurmus1218.jarvis.core.map.MapDesk
import io.github.ahmetdurmus1218.jarvis.core.map.MapEnd
import io.github.ahmetdurmus1218.jarvis.core.map.MapIcons
import io.github.ahmetdurmus1218.jarvis.core.map.MapOverlay
import io.github.ahmetdurmus1218.jarvis.core.map.MapScene
import io.github.ahmetdurmus1218.jarvis.core.map.MapState
import io.github.ahmetdurmus1218.jarvis.core.map.MapStyle
import io.github.ahmetdurmus1218.jarvis.core.map.MapView
import io.github.ahmetdurmus1218.jarvis.core.map.Place
import io.github.ahmetdurmus1218.jarvis.core.map.PlaceKind
import io.github.ahmetdurmus1218.jarvis.core.map.RickMap
import io.github.ahmetdurmus1218.jarvis.core.map.RoadWords
import io.github.ahmetdurmus1218.jarvis.core.map.Route
import io.github.ahmetdurmus1218.jarvis.core.map.Saved
import io.github.ahmetdurmus1218.jarvis.core.map.Travel
import io.github.ahmetdurmus1218.jarvis.ui.MapHub
import io.github.ahmetdurmus1218.jarvis.ui.theme.JarvisColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.exp

private fun Modifier.named(label: String?): Modifier = if (label == null) this else semantics { contentDescription = label }

/** A sign from [MapIcons] as an icon of the screen. */
@Composable
fun MapIcon(name: String, color: Color, size: Dp = 22.dp, label: String? = null, modifier: Modifier = Modifier) {
    val rings = remember(name) { MapIcons.rings(name) }
    Canvas(modifier.size(size).named(label)) {
        val k = this.size.width / 24
        drawPath(Path().apply { fillType = PathFillType.EvenOdd; for (r in rings) { for (i in 0 until r.size / 2) if (i == 0) moveTo(r[0] * k, r[1] * k) else lineTo(r[i * 2] * k, r[i * 2 + 1] * k); close() } }, color)
    }
}

private val CARD = RoundedCornerShape(18.dp)
private val GO = Color(0xFF2E7DFF)
private val DRIVE = Color(0xFF14694A)

@Composable
private fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = Column(
    modifier.shadow(10.dp, CARD).background(JarvisColors.Surface, CARD).border(1.dp, JarvisColors.Glass, CARD).clickable(enabled = false) {}.padding(14.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp), content = content,
)

@Composable
private fun Round(icon: String, label: String, color: Color = JarvisColors.Text, turn: Float = 0f, onClick: () -> Unit) = Box(
    Modifier.size(46.dp).shadow(6.dp, CircleShape).background(JarvisColors.Surface, CircleShape).border(1.dp, JarvisColors.Glass, CircleShape).clip(CircleShape).clickable(onClickLabel = label, onClick = onClick).semantics { contentDescription = label },
    contentAlignment = Alignment.Center,
) { MapIcon(icon, color, 22.dp, modifier = Modifier.rotate(turn)) }

@Composable
private fun Pill(text: String, icon: String? = null, filled: Boolean = false, enabled: Boolean = true, label: String? = null, onClick: () -> Unit) = Row(
    Modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(20.dp)).background(if (filled) GO else JarvisColors.SurfaceHigh).clickable(enabled = enabled, onClick = onClick)
        .named(label).padding(horizontal = 14.dp, vertical = 9.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
) {
    val c = (if (filled) Color.White else JarvisColors.Text).copy(alpha = if (enabled) 1f else 0.4f)
    if (icon != null) MapIcon(icon, c, 18.dp)
    if (text.isNotEmpty()) Text(text, color = c, fontSize = 14.sp, fontWeight = if (filled) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
}

/** The kinds offered with one tap. */
private val QUICK = listOf(PlaceKind.PHARMACY, PlaceKind.HOSPITAL, PlaceKind.FUEL, PlaceKind.ATM, PlaceKind.SUPERMARKET, PlaceKind.RESTAURANT, PlaceKind.CAFE, PlaceKind.PARKING, PlaceKind.MOSQUE, PlaceKind.HOTEL, PlaceKind.CHARGING, PlaceKind.POLICE, PlaceKind.ASSEMBLY, PlaceKind.METRO, PlaceKind.BUS_STOP, PlaceKind.TOILETS)

/** What the search line is filling: a place to look at, or one end of the way. */
private sealed interface Seeking { data object Place : Seeking; data class End(val index: Int) : Seeking }

/**
 * The offline map (D146): search, places, ways by car, on foot and by bicycle, and guidance on the road.
 * Everything shown comes from the map file on the device.
 */
@Composable
fun MapScreen(
    hub: MapHub,
    phone: Boolean,
    /** The local date and time of a time in milliseconds; [clock] takes the "14:35" out of it. */
    formatTime: (Long) -> String,
    now: () -> Long,
    install: () -> Unit,
    installing: Float?,
    onCall: ((String) -> Unit)?,
    keepScreenOn: (Boolean) -> Unit,
    onClose: () -> Unit,
) {
    val desk = hub.desk
    val s by desk.state.collectAsState()
    val scope = rememberCoroutineScope()
    var locationProblem by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(installing == null) { hub.ready() }
    var watching by remember { mutableStateOf(false) }
    LaunchedEffect(s.ready) { if (s.ready && !watching) { locationProblem = hub.watch(); watching = locationProblem == null && hub.location != null } }
    DisposableEffect(Unit) { onDispose { if (watching) hub.unwatch() } }
    LaunchedEffect(s.driving) { keepScreenOn(s.driving) }
    DisposableEffect(Unit) { onDispose { keepScreenOn(false) } }

    val map = desk.map
    if (!s.ready || map == null) { Missing(s, hub, install, installing, onClose); return }
    val scene = remember(map) { MapScene(map) }
    val density = LocalDensity.current.density
    val viewState = remember(map) { mutableStateOf(startView(map, s)) }
    var view by viewState
    var night by remember { mutableStateOf(hub.night ?: !JarvisColors.palette.light) }
    var follow by remember { mutableStateOf(s.fix != null && s.picked == null && s.route == null) }
    var seeking by remember { mutableStateOf<Seeking?>(null) }
    var showSteps by remember { mutableStateOf(false) }
    var focusStep by remember { mutableStateOf<LatLon?>(null) }

    // What is looked at must not lie under the panels: beside them on a wide screen, between them on a phone.
    var topPanel by remember { mutableStateOf(0) }
    var bottomPanel by remember { mutableStateOf(0) }
    suspend fun showing(points: IntArray): MapView {
        repeat(2) { withFrameNanos { } } // the panels for it have their size by then
        return if (view.width > 720 * density) view.fitting(points, 430 * density, 40 * density, 80 * density, 40 * density)
        else view.fitting(points, 30 * density, topPanel + 34 * density, 62 * density, bottomPanel + 8 * density)
    }

    // The first position moves the map there once, unless something is being looked at.
    var placed by remember { mutableStateOf(s.fix != null) }
    LaunchedEffect(s.fix != null) { if (s.fix != null && !placed) { placed = true; if (s.picked == null && s.route == null && map.covers(s.fix!!.at)) { view = view.on(s.fix!!.at, 15.5, 0.0, 0f); follow = true } } }
    // A chosen place or way comes into view.
    LaunchedEffect(s.picked) { s.picked?.let { p -> follow = false; val (x, y) = view.screen(p.at); if (view.zoom < 9 || x < 40 * density || y < 170 * density || x > view.width - 40 * density || y > view.height * 0.62f) view = view.on(p.at, zoomFor(p, view.zoom), view.turn, 0f) } }
    LaunchedEffect(s.found) { if (s.found.isNotEmpty() && !s.driving) { follow = false; val pts = (s.found.take(8).map { it.at } + listOfNotNull(s.fix?.at?.takeIf { f -> s.found.any { Geo.meters(f, it.at) < 20_000 } })).flatMap { listOf(it.latE6, it.lonE6) }.toIntArray(); view = showing(pts).let { if (it.zoom > 16) it.copy(zoom = 16.0) else it } } }
    LaunchedEffect(s.routes, s.driving) { val r = s.route; if (r != null && !s.driving) { follow = false; view = showing(s.routes.flatMap { it.line.asList() }.toIntArray()) } }
    LaunchedEffect(focusStep) { focusStep?.let { view = view.on(it, 17.0, view.turn, 0f); focusStep = null } }
    LaunchedEffect(s.driving) { if (s.driving) { follow = true; showSteps = false; seeking = null } else if (view.low != 0f || view.turn != 0.0) view = view.copy(low = 0f, turn = 0.0) }

    // The dot glides between the positions the phone gives once a second.
    var puckAt by remember { mutableStateOf<LatLon?>(null) }
    var puckTurn by remember { mutableStateOf<Double?>(null) }
    val target = if (s.driving) s.guidance?.at ?: s.fix?.at else s.fix?.at
    val targetTurn = if (s.driving) s.guidance?.bearing ?: s.fix?.bearing else s.fix?.bearing?.takeIf { (s.fix?.speed ?: 0.0) > 1 }
    LaunchedEffect(target, targetTurn, follow, s.driving) {
        val t = target ?: return@LaunchedEffect
        var last = 0L
        val from = puckAt
        if (from == null || Geo.meters(from, t) > 400) puckAt = t
        while (true) {
            val at = puckAt ?: t
            val dt = withFrameNanos { n -> val d = if (last == 0L) 0f else (n - last) / 1e9f; last = n; d }
            val k = 1 - exp(-3.2 * dt)
            val next = LatLon(at.lat + (t.lat - at.lat) * k, at.lon + (t.lon - at.lon) * k)
            puckAt = next
            puckTurn = targetTurn?.let { b -> puckTurn?.let { o -> (o + Geo.turn(o, b) * k + 360) % 360 } ?: b }
            var settled = true
            if (follow) {
                if (s.driving) {
                    val speed = s.guidance?.kmh ?: 0
                    val near = s.guidance?.metersToNext ?: 1e9
                    val zoom = (if (near < 180) 17.6 else if (speed > 95) 15.3 else if (speed > 65) 16.0 else 16.8)
                    val turn = puckTurn ?: view.turn
                    settled = abs(zoom - view.zoom) < 0.02 && abs(Geo.turn(view.turn, turn)) < 0.8
                    view = view.on(next, view.zoom + (zoom - view.zoom) * (1 - exp(-1.2 * dt)), (view.turn + Geo.turn(view.turn, turn) * k + 360) % 360, 0.24f)
                } else view = view.on(next, low = 0f)
            }
            if (Geo.meters(next, t) < 0.4 && (puckTurn == null || targetTurn == null || abs(Geo.turn(puckTurn!!, targetTurn)) < 0.6) && settled) { puckAt = t; puckTurn = targetTurn; break }
        }
    }

    // A new way is drawn from its start to its end once (D162); until then the map is drawn without it.
    val animated = moving && s.routes.isNotEmpty() && !s.driving
    val growing = remember(s.routes, s.driving) { androidx.compose.animation.core.Animatable(if (animated) 0f else 1f) }
    var onScreen by remember { mutableStateOf<MapView?>(null) }
    LaunchedEffect(growing) { if (growing.value < 1f) { delay(260)
        // The light runs over streets, not over bare ground: a slow phone draws the map first.
        kotlinx.coroutines.withTimeoutOrNull(5_000) { androidx.compose.runtime.snapshotFlow { onScreen?.let { abs(it.zoom - view.zoom) < 0.4 } == true }.first { it } }
        growing.animateTo(1f, androidx.compose.animation.core.tween(1_900, easing = androidx.compose.animation.core.FastOutSlowInEasing)) } }
    val laid by remember(growing) { androidx.compose.runtime.derivedStateOf { growing.value > 0.9f } }
    var flight by hub.flight
    fun fly(r: Route) { scope.launch { val c = withContext(Dispatchers.Default) { runCatching { CityAhead.of(map, r) }.getOrNull() }; if (c == null) locationProblem = "Bu yol için üç boyutlu uçuş hazırlanamadı." else flight = MapFlight(c, s.ends.lastOrNull()?.name ?: "Varış", (if (c.whole) "Yolun tamamı" else "Yolun son bölümü: ${RoadWords.distance(c.meters)}") + " · toplam " + RoadWords.distance(r.meters) + ", " + RoadWords.time(r.seconds)) } }

    LaunchedEffect(hub.flyNow.value, s.route) { val r = s.route; if (hub.flyNow.value && r != null) { hub.flyNow.value = false; fly(r) } }

    val overlay = remember(laid, s.routes, s.chosen, s.picked, s.found, s.ends, s.saved, s.driving, s.guidance?.let { (it.done / 60).toInt() }) { overlayOf(s, laid) }

    fun choosePlace(p: Place) {
        when (val k = seeking) {
            is Seeking.End -> { val e = s.ends.toMutableList(); if (k.index in e.indices) { e[k.index] = MapEnd(p.title, p.at); desk.setEnds(e) } }
            else -> { desk.keep(Saved(Saved.Kind.RECENT, listOf(p.title, p.area).filter { it.isNotEmpty() }.joinToString(", "), p.at)); desk.clearFound(); desk.pick(p); view = view.on(p.at, zoomFor(p, view.zoom), 0.0, 0f) }
        }
        seeking = null
    }

    // Asked in words on the map itself: the way shows the answer; what went wrong is said in the notice.
    fun ask(a: MapAsk) {
        seeking = null
        scope.launch {
            val r = hub.answer(a)
            if (r == null) locationProblem = "Bunu haritada bulamadım. Yer adlarını biraz değiştirip deneyin."
            else if (desk.state.value.route == null && desk.state.value.picked == null) locationProblem = r.text
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(JarvisColors.Background)) {
        val wide = maxWidth > 720.dp
        val side = if (wide) Modifier.width(400.dp) else Modifier.fillMaxWidth()
        MapCanvas(
            scene, viewState, if (night) MapStyle.NIGHT else MapStyle.DAY, overlay,
            puckAt?.let { Puck(it, s.fix?.accuracy ?: 10.0, puckTurn, s.driving) }, calm = s.driving,
            onView = { view = it }, onHand = { follow = false; if (growing.value < 1f) scope.launch { growing.snapTo(1f) } },
            onTap = { spot, at ->
                if (s.driving) return@MapCanvas
                if (spot != null) scope.launch { desk.pickSign(spot.name, spot.kind, spot.at) }
                else {
                    // Another way on the map is chosen by touching it.
                    val other = s.routes.indices.filter { it != s.chosen }.firstOrNull { i -> near(s.routes[i], at, view.metersPerDp * 18) }
                    if (other != null) desk.choose(other) else desk.pick(null)
                }
            },
            onHold = { at -> if (!s.driving) scope.launch { val p = desk.spotAt(at); val k = seeking; if (k is Seeking.End) choosePlace(p) else desk.pick(p) } },
            onDrawn = { onScreen = it },
        )
        if (growing.value < 1f) s.route?.let { RouteGrows(it, view, growing.value) }
        Text(RickMap.CREDIT, color = (if (night) Color.White else Color.Black).copy(alpha = 0.5f), fontSize = 9.sp, modifier = Modifier.align(Alignment.BottomEnd).padding(end = 8.dp, bottom = 3.dp))

        // ---- buttons on the map ----
        // Always above the panel at the bottom, where the thumb is.
        val above = if (wide) 26.dp else if (s.driving) 176.dp else if (bottomPanel > 0) (bottomPanel / density).dp + 4.dp else 40.dp
        Column(Modifier.align(Alignment.BottomEnd).padding(end = 10.dp, bottom = above), verticalArrangement = Arrangement.spacedBy(9.dp), horizontalAlignment = Alignment.End) {
            if (abs(Geo.turn(0.0, view.turn)) > 1 && !s.driving) Round("navigation", "Kuzeyi yukarı al", JarvisColors.Red, -view.turn.toFloat()) { view = view.copy(turn = 0.0) }
            Round(if (night) "light_mode" else "dark_mode", if (night) "Gündüz görünümü" else "Gece görünümü") { night = !night; hub.night = night }
            if (!phone) { Round("add", "Yakınlaştır") { view = view.moved(view.width / 2, view.height / 2, 0f, 0f, 2.0) }; Round("remove", "Uzaklaştır") { view = view.moved(view.width / 2, view.height / 2, 0f, 0f, 0.5) } }
            if (hub.location != null && !(s.driving && follow)) Round("my_location", "Konumuma git", if (follow) GO else JarvisColors.Text) {
                val f = s.fix
                if (f != null) { follow = true; if (!s.driving) view = view.on(f.at, maxOf(view.zoom, 15.5), view.turn, 0f) }
                else scope.launch { if (!watching) { locationProblem = hub.watch(); watching = locationProblem == null } else locationProblem = "Konum bekleniyor. Açık havada ya da pencere kenarında daha çabuk bulunur." }
            }
        }

        // ---- top and bottom ----
        if (s.driving) Driving(s, desk, hub, side, formatTime, now, follow) { follow = true }
        else {
            Column(side.align(Alignment.TopStart).onSizeChanged { topPanel = it.height }.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (s.ends.isEmpty() || seeking != null) SearchLine(desk, s, view, seeking, onSeek = { seeking = it }, onPick = ::choosePlace, onHere = { (seeking as? Seeking.End)?.let { k -> desk.setEnds(s.ends.toMutableList().also { it[k.index] = MapEnd.HERE }) }; seeking = null }, hasLocation = hub.location != null, onAsk = ::ask, onClose = { if (seeking != null) seeking = null else onClose() })
                else WayEnds(desk, s) { seeking = Seeking.End(it) }
                if (seeking == null) locationProblem?.let { why ->
                    Panel(Modifier.fillMaxWidth()) {
                        Text(why, color = JarvisColors.Text, fontSize = 13.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { if (hub.location != null) Pill("Konum ayarı") { hub.location?.openSettings() }; Pill("Tamam") { locationProblem = null } }
                    }
                }
            }
            val panel = seeking == null && (s.ends.isNotEmpty() || s.picked != null || s.found.isNotEmpty())
            if (!panel) LaunchedEffect(Unit) { bottomPanel = 0 }
            if (panel) Box(side.align(Alignment.BottomStart).onSizeChanged { bottomPanel = it.height }.padding(10.dp).padding(bottom = 12.dp)) {
                when {
                    s.ends.isNotEmpty() -> Ways(s, desk, hub, formatTime, now, showSteps, { showSteps = it }, { focusStep = it }, { growing.value }, ::fly) { ask(MapAsk.Begin) }
                    s.picked != null -> PlaceCard(s.picked!!, s, desk, onCall)
                    s.found.isNotEmpty() -> FoundList(s, desk)
                    else -> {}
                }
            }
        }
        flight?.let { f -> io.github.ahmetdurmus1218.jarvis.ui.fx.CityFlight(f.city, f.title, f.said) { flight = null } }
    }
    DisposableEffect(Unit) { onDispose { hub.flight.value = null; hub.flyNow.value = false } }
}

/** The chosen way growing over the map as light, with the traveller at its head. */
@Composable
private fun RouteGrows(r: Route, view: MapView, k: Float) = Canvas(Modifier.fillMaxSize()) {
    val goal = r.meters * k
    val p = Path(); var o = Offset.Zero
    val step = (r.points / 1_200).coerceAtLeast(1)
    for (i in 0 until r.points step step) {
        if (r.along[i] > goal) break
        val (x, y) = view.screen(r.point(i)); o = Offset(x, y)
        if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
    }
    val (hx, hy) = view.screen(r.at(goal)); val head = Offset(hx, hy); p.lineTo(hx, hy)
    val d = density
    fun line(c: Color, w: Float) = drawPath(p, c, style = androidx.compose.ui.graphics.drawscope.Stroke(w * d, cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
    line(GO.copy(alpha = 0.22f), 17f); line(Color(0xFF1550C0), 8.5f); line(GO, 6.5f); line(Color.White.copy(alpha = 0.75f), 1.8f)
    if (k < 0.995f) {
        drawCircle(GO.copy(alpha = 0.25f), 20 * d, head); drawCircle(Color.White, 9 * d, head); drawCircle(GO, 6.5f * d, head)
    }
}

/** A flight that is open over the map: the city, and its two lines. */
class MapFlight(val city: CityAhead, val title: String, val said: String)

private fun startView(map: RickMap, s: MapState): MapView {
    val at = s.picked?.at ?: s.fix?.at?.takeIf(map::covers)
    val (w, so, e, n) = map.box
    val middle = LatLon((so + n) / 2, (w + e) / 2)
    val small = e - w < 3 // a test area
    return MapView(Geo.x((at ?: middle).lon), Geo.y((at ?: middle).lat), if (at != null) 15.0 else if (small) 11.0 else 6.0, 0.0, 0f, 0f, 1f)
}

private fun zoomFor(p: Place, now: Double): Double = when (p.kind) {
    PlaceKind.PROVINCE, PlaceKind.CITY -> 11.0; PlaceKind.DISTRICT, PlaceKind.TOWN -> 12.5; PlaceKind.SUBURB, PlaceKind.VILLAGE, PlaceKind.ISLAND -> 14.0; PlaceKind.PEAK, PlaceKind.WATER -> 12.5
    PlaceKind.AIRPORT -> 13.5; else -> maxOf(now, 16.0).coerceAtMost(18.0)
}

private fun near(r: Route, p: LatLon, meters: Double): Boolean = (0 until r.points - 1).any { i -> io.github.ahmetdurmus1218.jarvis.core.map.SegmentHit.of(p, r.line[i * 2], r.line[i * 2 + 1], r.line[i * 2 + 2], r.line[i * 2 + 3]).meters < meters }

private fun overlayOf(s: MapState, ways: Boolean = true): MapOverlay {
    val pins = ArrayList<MapOverlay.Pin>()
    if (!s.driving && s.routes.isEmpty()) for (o in s.saved) when (o.kind) {
        Saved.Kind.HOME -> pins += MapOverlay.Pin(o.at, MapOverlay.PinLook.HOME); Saved.Kind.WORK -> pins += MapOverlay.Pin(o.at, MapOverlay.PinLook.WORK)
        Saved.Kind.CAR -> pins += MapOverlay.Pin(o.at, MapOverlay.PinLook.CAR); Saved.Kind.MARK, Saved.Kind.STAR -> pins += MapOverlay.Pin(o.at, MapOverlay.PinLook.MARK); else -> {}
    }
    s.found.forEachIndexed { i, p -> if (i < 20) pins += MapOverlay.Pin(p.at, MapOverlay.PinLook.FOUND, "${i + 1}") }
    s.ends.forEachIndexed { i, e -> e.at?.let { pins += MapOverlay.Pin(it, if (i == 0) MapOverlay.PinLook.START else if (i == s.ends.size - 1) MapOverlay.PinLook.END else MapOverlay.PinLook.STOP, if (i in 1 until s.ends.size - 1) "$i" else "") } }
    s.picked?.let { pins += MapOverlay.Pin(it.at, MapOverlay.PinLook.FOUND) }
    val routes = if (!ways) emptyList() else s.routes.mapIndexed { i, r ->
        val done = if (s.driving && i == s.chosen) s.guidance?.done ?: 0.0 else 0.0
        MapOverlay.RouteLine(r.line, i == s.chosen, if (done > 0) (r.along.asList().binarySearch(done).let { if (it < 0) -it - 2 else it }).coerceAtLeast(0) else 0, r.by == Travel.FOOT)
    }
    return MapOverlay(routes, pins)
}

// ---- searching ----

@Composable
private fun SearchLine(desk: MapDesk, s: MapState, view: MapView, seeking: Seeking?, onSeek: (Seeking?) -> Unit, onPick: (Place) -> Unit, onHere: () -> Unit, hasLocation: Boolean, onAsk: (MapAsk) -> Unit, onClose: () -> Unit) {
    var text by remember(seeking is Seeking.End) { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Place>?>(null) }
    // A whole sentence in the search line ("Kadıköy'den Taksim'e gitmek istiyorum") is a wish, not a name.
    val wish = remember(text, seeking) { if (seeking is Seeking.End) null else MapAsk.parse(text)?.takeIf { it is MapAsk.Go || it is MapAsk.Nearest } }
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    LaunchedEffect(text) {
        if (text.isBlank()) { results = null; return@LaunchedEffect }
        delay(90) // the next letter is often already on its way
        desk.search(text, s.fix?.at ?: view.center)?.let { results = it }
    }
    LaunchedEffect(seeking) { if (seeking != null) runCatching { focus.requestFocus() } else { focusManager.clearFocus(); text = "" } }
    Row(
        Modifier.fillMaxWidth().shadow(8.dp, RoundedCornerShape(26.dp)).background(JarvisColors.Surface, RoundedCornerShape(26.dp)).border(1.dp, JarvisColors.Glass, RoundedCornerShape(26.dp)).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onClose).semantics { contentDescription = if (seeking != null) "Aramayı kapat" else "Haritayı kapat" }, contentAlignment = Alignment.Center) { MapIcon("arrow_back", JarvisColors.TextDim) }
        Box(Modifier.weight(1f).padding(vertical = 13.dp)) {
            if (text.isEmpty()) Text(if (seeking is Seeking.End) (if (seeking.index == 0) "Nereden?" else "Nereye?") else "Yer, adres ya da kategori ara", color = JarvisColors.TextDim, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            BasicTextField(
                text, { text = it; if (seeking == null && it.isNotEmpty()) onSeek(Seeking.Place) }, singleLine = true, cursorBrush = SolidColor(GO),
                textStyle = TextStyle(color = JarvisColors.Text, fontSize = 16.sp), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { if (wish != null && (results.isNullOrEmpty() || (wish as? MapAsk.Go)?.sure != false)) onAsk(wish) else results?.firstOrNull()?.let(onPick) }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = "Haritada ara" },
            )
        }
        if (text.isNotEmpty()) Box(Modifier.size(44.dp).clip(CircleShape).clickable { text = "" }.semantics { contentDescription = "Yazıyı sil" }, contentAlignment = Alignment.Center) { MapIcon("close", JarvisColors.TextDim, 20.dp) }
        else if (seeking == null) Box(Modifier.size(44.dp).clip(CircleShape).clickable { onSeek(Seeking.Place) }.semantics { contentDescription = "Ara" }, contentAlignment = Alignment.Center) { MapIcon("search", JarvisColors.TextDim) }
    }
    if (seeking == null && s.picked == null) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        val scope = rememberCoroutineScope()
        if (s.found.isNotEmpty()) Pill("Temizle", "close") { desk.clearFound() }
        for (o in s.saved.filter { it.kind == Saved.Kind.HOME || it.kind == Saved.Kind.WORK || it.kind == Saved.Kind.CAR }) Pill(o.kind.label, when (o.kind) { Saved.Kind.HOME -> "home"; Saved.Kind.WORK -> "work"; else -> "local_parking" }) { desk.pick(desk.placeOf(o)) }
        for (k in QUICK) Pill(k.label, MapIcons.of(k)) { scope.launch { desk.nearest(k, if (view.zoom > 12) view.center else s.fix?.at ?: view.center, 15) } }
    }
    if (seeking != null) Panel(Modifier.fillMaxWidth()) {
        val list = results
        LazyColumn(Modifier.heightIn(max = 460.dp)) {
            if (wish != null) item {
                Line("route", if (wish is MapAsk.Go) (wish.from?.let { "${it.said} → " } ?: "Bulunduğunuz yer → ") + (wish.via.map { it.forms.first() } + (wish.to.forms.first())).joinToString(" → ") else text.trim(), "Yol tarifi al") { onAsk(wish) }
            }
            if (list == null) {
                if (seeking is Seeking.End) {
                    if (hasLocation) item { Line("my_location", "Konumunuz", "Bulunduğunuz yerden") { onHere() } }
                    item { Text("Haritada bir noktaya basılı tutarak da seçebilirsiniz.", color = JarvisColors.TextDim, fontSize = 12.sp, modifier = Modifier.padding(vertical = 6.dp)) }
                }
                val own = s.saved.sortedBy { it.kind.ordinal }
                if (own.isEmpty() && seeking is Seeking.Place) item { Text("Bir şehir, sokak, hastane, durak… yazın. Yazım yanlışı ve kısaltma (cad., sk., mah.) sorun olmaz.", color = JarvisColors.TextDim, fontSize = 13.sp) }
                itemsIndexed(own) { _, o ->
                    val p = desk.placeOf(o)
                    Line(when (o.kind) { Saved.Kind.HOME -> "home"; Saved.Kind.WORK -> "work"; Saved.Kind.CAR -> "local_parking"; Saved.Kind.MARK, Saved.Kind.STAR -> "star"; Saved.Kind.RECENT -> "history" }, p.title, p.area, onDrop = { desk.drop(o) }) { onPick(p) }
                }
                if (own.any { it.kind == Saved.Kind.RECENT }) item { Pill("Son aramaları sil", "delete") { desk.forgetRecent() } }
            } else if (list.isEmpty()) { if (wish == null) item { Text("Bulunamadı. Başka bir yazılışını ya da ilçesiyle birlikte deneyin.", color = JarvisColors.TextDim, fontSize = 13.sp) } }
            else itemsIndexed(list) { _, p ->
                Line(MapIcons.of(p.kind) ?: if (p.kind == PlaceKind.STREET) "route" else "place", p.title, listOfNotNull(p.line.ifEmpty { null }, s.fix?.at?.let { RoadWords.distance(Geo.meters(it, p.at)) }).joinToString(" · ")) { onPick(p) }
            }
        }
    }
}

@Composable
private fun Line(icon: String, title: String, sub: String, onDrop: (() -> Unit)? = null, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(vertical = 9.dp, horizontal = 4.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    Box(Modifier.size(34.dp).background(JarvisColors.SurfaceHigh, CircleShape), contentAlignment = Alignment.Center) { MapIcon(icon, JarvisColors.TextDim, 18.dp) }
    Column(Modifier.weight(1f)) {
        Text(title, color = JarvisColors.Text, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (sub.isNotEmpty()) Text(sub, color = JarvisColors.TextDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    if (onDrop != null) Box(Modifier.size(36.dp).clip(CircleShape).clickable(onClick = onDrop).semantics { contentDescription = "$title: listeden sil" }, contentAlignment = Alignment.Center) { MapIcon("close", JarvisColors.TextDim, 16.dp) }
}

// ---- a place ----

@Composable
private fun PlaceCard(p: Place, s: MapState, desk: MapDesk, onCall: ((String) -> Unit)?) {
    var saving by remember(p) { mutableStateOf(false) }
    Panel(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(p.title, color = JarvisColors.Text, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val sub = listOfNotNull(p.line.ifEmpty { null }, s.fix?.at?.let { RoadWords.distance(Geo.meters(it, p.at)) + " uzakta" }).joinToString(" · ")
                if (sub.isNotEmpty()) Text(sub, color = JarvisColors.TextDim, fontSize = 13.sp)
                if (p.hours.isNotEmpty()) Text("Saatler: ${hours(p.hours)}", color = JarvisColors.TextDim, fontSize = 13.sp)
                if (p.phone.isNotEmpty()) Text(p.phone, color = JarvisColors.TextDim, fontSize = 13.sp)
                Text(MapDesk.coordinatesText(p.at), color = JarvisColors.TextDim.copy(alpha = 0.7f), fontSize = 11.sp)
            }
            Box(Modifier.size(36.dp).clip(CircleShape).clickable { desk.pick(null) }.semantics { contentDescription = "Kartı kapat" }, contentAlignment = Alignment.Center) { MapIcon("close", JarvisColors.TextDim, 20.dp) }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("Yol tarifi", "directions", filled = true) { desk.wayTo(MapEnd(p.title, p.at)) }
            Pill("Buradan başla", "place") { desk.setEnds(listOf(MapEnd(p.title, p.at), MapEnd("Nereye?", null))); desk.pick(null) }
            Pill(if (saving) "Vazgeç" else "Kaydet", "star") { saving = !saving }
            if (p.phone.isNotEmpty() && onCall != null) Pill("Ara", "phone") { onCall(p.phone) }
        }
        if (saving) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val name = listOf(p.title, p.area).filter { it.isNotEmpty() }.joinToString(", ")
            for ((k, i) in listOf(Saved.Kind.HOME to "home", Saved.Kind.WORK to "work", Saved.Kind.CAR to "local_parking", Saved.Kind.STAR to "star")) Pill(k.label, i) { desk.keep(Saved(k, name, p.at)); saving = false }
        }
    }
}

/** OpenStreetMap's opening hours in Turkish days ("Mo-Sa 08:30-19:00" → "Pzt-Cmt 08:30-19:00"). */
internal fun hours(s: String): String {
    var t = s
    for ((a, b) in listOf("24/7" to "7 gün 24 saat", "Mo" to "Pzt", "Tu" to "Sal", "We" to "Çar", "Th" to "Per", "Fr" to "Cum", "Sa" to "Cmt", "Su" to "Paz", "PH" to "resmî tatil", "off" to "kapalı")) t = t.replace(Regex("\\b${Regex.escape(a)}\\b"), b)
    return t
}

@Composable
private fun FoundList(s: MapState, desk: MapDesk) = Panel(Modifier.fillMaxWidth()) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("${s.foundTitle} · en yakınlar", color = JarvisColors.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        Box(Modifier.size(36.dp).clip(CircleShape).clickable { desk.clearFound() }.semantics { contentDescription = "Listeyi kapat" }, contentAlignment = Alignment.Center) { MapIcon("close", JarvisColors.TextDim, 20.dp) }
    }
    LazyColumn(Modifier.heightIn(max = 230.dp)) {
        itemsIndexed(s.found) { i, p -> Line(MapIcons.of(p.kind) ?: "place", "${i + 1}. ${p.title}", listOfNotNull(s.fix?.at?.let { RoadWords.distance(Geo.meters(it, p.at)) }, p.line.ifEmpty { null }).joinToString(" · ")) { desk.pick(p) } }
    }
    if (s.foundTitle == PlaceKind.PHARMACY.label) Text("Nöbetçi eczane bilgisi her gün değişir; internetsiz bilinemez.", color = JarvisColors.TextDim, fontSize = 11.sp)
}

// ---- the way ----

@Composable
private fun WayEnds(desk: MapDesk, s: MapState, onEdit: (Int) -> Unit) = Panel(Modifier.fillMaxWidth()) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            s.ends.forEachIndexed { i, e ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(JarvisColors.SurfaceHigh).clickable { onEdit(i) }.padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    Box(Modifier.size(9.dp).background(if (i == 0) Color(0xFF2EA36A) else if (i == s.ends.size - 1) JarvisColors.Red else Color(0xFFE8833A), CircleShape))
                    Text(e.name, color = if (e.at == null && !e.here) JarvisColors.TextDim else JarvisColors.Text, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    if (s.ends.size > 2) Box(Modifier.size(24.dp).clip(CircleShape).clickable { desk.setEnds(s.ends.filterIndexed { j, _ -> j != i }) }.semantics { contentDescription = "${e.name}: çıkar" }, contentAlignment = Alignment.Center) { MapIcon("close", JarvisColors.TextDim, 15.dp) }
                }
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(40.dp).clip(CircleShape).clickable { desk.closeWay() }.semantics { contentDescription = "Rotayı kapat" }, contentAlignment = Alignment.Center) { MapIcon("close", JarvisColors.TextDim) }
            Box(Modifier.size(40.dp).clip(CircleShape).clickable { desk.setEnds(s.ends.reversed()) }.semantics { contentDescription = "Başlangıç ve varışı değiştir" }, contentAlignment = Alignment.Center) { MapIcon("swap_vert", JarvisColors.TextDim) }
        }
    }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        for ((t, i, l) in listOf(Triple(Travel.CAR, "directions_car", "Araç"), Triple(Travel.FOOT, "directions_walk", "Yaya"), Triple(Travel.BIKE, "directions_bike", "Bisiklet"))) Pill(l, i, filled = s.wish.by == t) { desk.setWish(s.wish.copy(by = t)) }
        if (s.wish.by == Travel.CAR) Pill(if (s.wish.avoidTolls) "✓ Paralı yolsuz" else "Paralı yolsuz") { desk.setWish(s.wish.copy(avoidTolls = !s.wish.avoidTolls)) }
        if (s.ends.size < 7 && s.ends.all { it.at != null || it.here }) Pill("Durak ekle", "add") { desk.setEnds(s.ends.dropLast(1) + MapEnd("Durak seçin", null) + s.ends.last()); onEdit(s.ends.size - 1) }
    }
}

@Composable
private fun Ways(s: MapState, desk: MapDesk, hub: MapHub, formatTime: (Long) -> String, now: () -> Long, steps: Boolean, onSteps: (Boolean) -> Unit, onStep: (LatLon) -> Unit, grown: () -> Float, onFly: (Route) -> Unit, onBegin: () -> Unit) = Panel(Modifier.fillMaxWidth()) {
    val r = s.route
    if (s.busy) { Text("Yol hesaplanıyor…", color = JarvisColors.TextDim, fontSize = 14.sp); LinearProgressIndicator(Modifier.fillMaxWidth(), color = GO) }
    s.notice?.let { Text(it, color = JarvisColors.Amber, fontSize = 14.sp) }
    if (r == null) { if (!s.busy && s.notice == null) Text("Başlangıç ve varış yerini seçin.", color = JarvisColors.TextDim, fontSize = 14.sp); return@Panel }
    if (steps) {
        LazyColumn(Modifier.heightIn(max = 330.dp)) {
            itemsIndexed(r.steps) { i, st ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { onStep(st.at) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    MapIcon(MapIcons.of(st.turn), JarvisColors.Text, 24.dp)
                    Text(st.text, color = JarvisColors.Text, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    r.steps.getOrNull(i + 1)?.let { n -> Text(RoadWords.distance(n.atMeters - st.atMeters), color = JarvisColors.TextDim, fontSize = 12.sp) }
                }
            }
        }
    } else Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        s.routes.forEachIndexed { i, x ->
            val on = i == s.chosen
            Column(
                Modifier.widthIn(min = 118.dp, max = if (s.routes.size == 1) 340.dp else 190.dp).clip(RoundedCornerShape(12.dp)).background(if (on) JarvisColors.SurfaceHigh else Color.Transparent)
                    .border(1.dp, if (on) GO else JarvisColors.Glass, RoundedCornerShape(12.dp)).clickable { desk.choose(i) }.padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Text(if (on && grown() == 0f) "… dk" else RoadWords.time(if (on && grown() < 1f) (x.seconds * grown()).coerceAtLeast(60.0).coerceAtMost(x.seconds) else x.seconds), color = if (on) Color(0xFF4CC38A) else JarvisColors.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text(RoadWords.distance(x.meters) + (if (on) " · varış " + clock(formatTime(now() + (x.seconds * 1000).toLong())) else ""), color = JarvisColors.TextDim, fontSize = 13.sp, maxLines = 1)
                val note = listOfNotNull("paralı yol".takeIf { x.toll }, "feribot".takeIf { x.ferry }, x.via.ifEmpty { null }).joinToString(" · ")
                if (note.isNotEmpty()) Text(note, color = JarvisColors.TextDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (hub.location != null && s.ends.first().here) Pill("Başlat", "navigation", filled = true, label = "Yol tarifini başlat") { hub.beginDrive() }
        // A way between two other places: it can be driven from where the user is.
        else if (hub.location != null) Pill("Konumumdan başlat", "navigation", filled = true, enabled = !s.busy, label = "Bulunduğum yerden başlat") { onBegin() }
        Pill(if (steps) "Yolları göster" else "Adımlar", "route") { onSteps(!steps) }
        Pill("3B uçuş", "explore", label = "Yolu üç boyutlu göster") { onFly(r) }
    }
    if (r.by == Travel.CAR) Text("Süre, yolun hız sınırına göre; canlı trafik internetsiz bilinemez.", color = JarvisColors.TextDim, fontSize = 11.sp)
}

// ---- on the road ----

@Composable
private fun androidx.compose.foundation.layout.BoxScope.Driving(s: MapState, desk: MapDesk, hub: MapHub, side: Modifier, formatTime: (Long) -> String, now: () -> Long, follow: Boolean, onFollow: () -> Unit) {
    val g = s.guidance
    Column(side.align(Alignment.TopStart).padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Column(Modifier.fillMaxWidth().shadow(10.dp, CARD).background(DRIVE, CARD).padding(16.dp)) {
            if (g == null) Text("Konum bekleniyor…", color = Color.White, fontSize = 18.sp)
            else if (g.arrived) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) { MapIcon("sports_score", Color.White, 40.dp); Text("Hedefinize vardınız", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold) }
            else if (g.offRoute) Text("Yeni rota hesaplanıyor…", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            else g.next?.let { n ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    MapIcon(MapIcons.of(n.turn), Color.White, 46.dp)
                    Column(Modifier.weight(1f)) {
                        Text(RoadWords.distance(g.metersToNext), color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.Bold)
                        Text(n.text, color = Color.White, fontSize = 17.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        g?.after?.takeIf { a -> !g.arrived && !g.offRoute && g.next != null && a.atMeters - g.next!!.atMeters < 400 }?.let { a ->
            Row(Modifier.background(DRIVE.copy(alpha = 0.92f), RoundedCornerShape(14.dp)).padding(horizontal = 14.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("ardından", color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp); MapIcon(MapIcons.of(a.turn), Color.White, 20.dp)
            }
        }
    }
    Column(side.align(Alignment.BottomStart).padding(10.dp).padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (g != null && !g.arrived) {
                val fast = g.limit > 0 && g.kmh > g.limit + 5
                Column(Modifier.size(62.dp).shadow(6.dp, CircleShape).background(JarvisColors.Surface, CircleShape).border(2.dp, if (fast) JarvisColors.Red else JarvisColors.Glass, CircleShape), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Text("${g.kmh}", color = if (fast) JarvisColors.Red else JarvisColors.Text, fontSize = 21.sp, fontWeight = FontWeight.Bold); Text("km/sa", color = JarvisColors.TextDim, fontSize = 9.sp)
                }
                if (g.limit > 0) Box(Modifier.size(48.dp).background(Color.White, CircleShape).border(5.dp, Color(0xFFD62839), CircleShape).semantics { contentDescription = "Hız sınırı ${g.limit}" }, contentAlignment = Alignment.Center) { Text("${g.limit}", color = Color.Black, fontSize = 16.sp, fontWeight = FontWeight.Bold) }
            }
            Spacer(Modifier.weight(1f))
            if (!follow) Pill("Ortala", "navigation", filled = true, onClick = onFollow)
        }
        Panel(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    if (g != null && !g.arrived) {
                        Text(RoadWords.time(g.secondsLeft), color = Color(0xFF4CC38A), fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        Text("${RoadWords.distance(g.metersLeft)} · varış ${clock(formatTime(now() + (g.secondsLeft * 1000).toLong()))}", color = JarvisColors.TextDim, fontSize = 14.sp)
                    } else Text(s.ends.lastOrNull()?.name.orEmpty(), color = JarvisColors.Text, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Box(Modifier.size(46.dp).clip(CircleShape).background(JarvisColors.SurfaceHigh).clickable { desk.mute(!s.muted) }.semantics { contentDescription = if (s.muted) "Sesi aç" else "Sesi kapat" }, contentAlignment = Alignment.Center) { MapIcon(if (s.muted) "volume_off" else "volume_up", JarvisColors.Text) }
                Spacer(Modifier.width(8.dp))
                Box(Modifier.height(46.dp).clip(RoundedCornerShape(23.dp)).background(JarvisColors.Red).clickable { hub.endDrive(); desk.closeWay() }.padding(horizontal = 20.dp).semantics { contentDescription = "Yol tarifini bitir" }, contentAlignment = Alignment.Center) { Text("Bitir", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
            }
        }
    }
}

// ---- without the file ----

@Composable
private fun Missing(s: MapState, hub: MapHub, install: () -> Unit, installing: Float?, onClose: () -> Unit) = Box(Modifier.fillMaxSize().background(JarvisColors.Background).padding(18.dp), contentAlignment = Alignment.Center) {
    Panel(Modifier.widthIn(max = 460.dp).fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) { MapIcon("explore", GO, 30.dp); Text("Çevrimdışı harita", color = JarvisColors.Text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f)); Pill("Kapat", onClick = onClose) }
        s.problem?.let { Text(it, color = JarvisColors.Red, fontSize = 14.sp) }
        Text("Bütün Türkiye: yollar, sokaklar, eczane, hastane, akaryakıt, durak ve daha fazlası; araç, yaya ve bisiklet için sesli yol tarifi. Bir kez indirilir, sonra internet hiç gerekmez. Konumunuz cihazdan çıkmaz.", color = JarvisColors.TextDim, fontSize = 14.sp)
        val item = hub.items.firstOrNull()
        if (item == null) Text("Bu sürümde harita dosyası henüz yok.", color = JarvisColors.TextDim, fontSize = 14.sp)
        else if (installing != null) { Text("Harita indiriliyor… %${(installing * 100).toInt()}", color = JarvisColors.Text, fontSize = 14.sp); io.github.ahmetdurmus1218.jarvis.ui.fx.DownloadSphere(installing, false, modifier = Modifier.align(Alignment.CenterHorizontally)); LinearProgressIndicator({ installing }, Modifier.fillMaxWidth(), color = GO) }
        else Pill("Haritayı indir · ${size(item.size)}", "layers", filled = true, onClick = install)
        Text(RickMap.CREDIT, color = JarvisColors.TextDim, fontSize = 11.sp)
    }
}

private fun size(bytes: Long): String = (bytes / 100_000_000).let { "${it / 10},${it % 10} GB" }

/** "22 Ara 2026 14:35:07" → "14:35". */
internal fun clock(time: String): String = Regex("""\d{1,2}:\d{2}""").find(time)?.value ?: time
