package uk.noammm.kav.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.spring
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uk.noammm.kav.ext.Extensions
import uk.noammm.kav.ext.Outcome
import uk.noammm.kav.ext.RefTable
import uk.noammm.kav.data.KavLive
import uk.noammm.kav.data.Transit
import uk.noammm.kav.KavModel
import uk.noammm.kav.data.Net
import uk.noammm.kav.data.Schedules
import uk.noammm.kav.data.TrainName
import uk.noammm.kav.data.TrainsToday
import uk.noammm.kav.data.departuresAt
import uk.noammm.kav.data.nearestStops
import uk.noammm.kav.data.searchStops
import uk.noammm.kav.data.LineAlert
import uk.noammm.kav.data.SavedStopNames
import uk.noammm.kav.data.stopKey
import uk.noammm.kav.data.stopOfKey
import uk.noammm.kav.hasLocationPermission
import uk.noammm.kav.requestLocationOnce

@Composable
fun StationsScreen(model: KavModel) {
    WithTimetable(model, { StopsHeader() }) { net -> StationsBody(model, net) }
}

@Composable
private fun StopsHeader() = KavPart("stops.header", Unit, { org.json.JSONObject() }) { ScreenHeader(T("Stops", "תחנות")) }

@Composable
private fun StationsBody(model: KavModel, net: Net) {
    androidx.activity.compose.BackHandler(model.stationStop >= 0) { model.backFromStation() }
    val list = remember(net) { stationListFor(net) }
    androidx.compose.animation.AnimatedContent(
        targetState = model.stationStop,
        modifier = Modifier.fillMaxSize(),
        transitionSpec = { if (targetState >= 0) forward() else backward() },
        label = "station",
    ) { stop ->
        // An extension's stop is a handle (RefTable): its own provider's board, never the timetable's.
        if (stop >= 0 && RefTable.isHandle(stop)) ExtStopBoard(model, net, stop) { model.backFromStation() }
        else if (stop >= 0) DepartureBoard(model, net, stop) { model.backFromStation() }
        else StationList(model, net, list)
    }
}

// Kept while a stop's board is open, so coming back lands where the list was.
internal class StationListState {
    val scroll = LazyListState()
    var hits by mutableStateOf(emptyList<Int>())
    // The words the hits were found for.
    var hitsFor by mutableStateOf("")
    var near by mutableStateOf(emptyList<Pair<Int, Double>>())
    // Where near was found for.
    var nearFor by mutableStateOf<Pair<Double, Double>?>(null)
    // Where the stop-board providers' stops were added to near for: warmStops finds Kav's own early, without them.
    var nearExtFor: Pair<Double, Double>? = null
}

// Kept with its timetable, and Nearby found as soon as the timetable loads, so the list is there the moment Stops opens.
private var keptStations: Pair<Net, StationListState>? = null

private fun stationListFor(net: Net): StationListState =
    keptStations?.takeIf { it.first === net }?.second ?: StationListState().also { keptStations = net to it }

// Nearby on the Stops tab: as for a search, Kav's own first, the providers' added when they're known.
internal suspend fun nearby(
    list: StationListState, here: Pair<Double, Double>?,
    own: suspend (Pair<Double, Double>) -> List<Pair<Int, Double>>, providers: suspend (Pair<Double, Double>) -> List<Pair<Int, Double>>,
) {
    if (here == null) { list.near = emptyList(); list.nearFor = null; list.nearExtFor = null; return }
    // Kav's own may already be there for this place (warmStops, as the timetable loaded); the providers' are added once.
    if (list.nearFor != here) { list.near = own(here); list.nearFor = here }
    if (list.nearExtFor == here) return
    val mine = list.near
    val more = providers(here)
    if (list.nearFor != here) return
    if (more.isNotEmpty()) list.near = mine + more
    list.nearExtFor = here
}

suspend fun warmStops(net: Net, here: Pair<Double, Double>?) {
    if (here == null) return
    val list = stationListFor(net)
    if (list.nearFor == here) return
    val near = withContext(Dispatchers.Default) { net.nearestStops(here.first, here.second) }
    list.near = near; list.nearFor = here
}

@Composable
private fun StationList(model: KavModel, net: Net, list: StationListState) {
    val listState = list.scroll
    val ctx = LocalContext.current
    var q by model::stopQuery
    var locating by remember { mutableStateOf(false) }
    val ask = rememberLocationTap({ locating = true; requestLocationOnce(ctx, onFail = { locating = false }) { model.locate(it.first, it.second); locating = false } })
    var onMap by remember { mutableStateOf(false) }
    val under by underSearch(onMap)

    // The stops saved, and those with line alerts, each with its next departures, live where they can be.
    val yours = remember(net, model.savedStops, model.lineAlerts) {
        (model.savedStops + model.lineAlerts.map { it.stop }).distinct().map { net.stopOfKey(it) }.filter { it >= 0 }
    }
    // The saved stops in the rider's own order, which they can change by dragging a row's handle (or by TalkBack's Move
    // up and Move down) in Edit, where a tap on a row names it. Only Kav's saved stops move and take a name; a stop with
    // only a line alert stays after them, and an extension's stop keeps its place in the saved list.
    var arranging by remember { mutableStateOf(false) }
    // The saved stop being named, by its key.
    var naming by remember { mutableStateOf<String?>(null) }
    BackHandler(arranging) { arranging = false }
    val ownSaved = remember(net, model.savedStops) { model.savedStops.filter { net.stopOfKey(it) >= 0 } }
    fun saveOrder(order: List<String>) {
        val next = order.iterator()
        model.saveStops(ctx, model.savedStops.map { if (net.stopOfKey(it) >= 0 && next.hasNext()) next.next() else it })
    }
    val arrange = rememberArranging(ownSaved, ::saveOrder)
    val sorted = arrange.order
    val arranged = remember(sorted, yours) {
        val own = sorted.map { it to net.stopOfKey(it) }
        own + yours.filter { s -> own.none { it.second == s } }.map { null to it }
    }
    // Extensions' saved stops, after Kav's, their providers' stop lists asked off the main thread (known then counts up).
    val yoursExt = remember(model.savedStops) { model.savedStops.mapNotNull { Extensions.savedHandle(it) } }
    var known by remember { mutableIntStateOf(0) }
    LaunchedEffect(yoursExt) {
        if (yoursExt.isEmpty()) return@LaunchedEffect
        withContext(Dispatchers.IO) { yoursExt.forEach { runCatching { Extensions.stopOf(it) } } }
        known++
    }
    var t0 by remember { mutableIntStateOf(nowSec()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                t0 = nowSec()
                delay(30_000)
            }
        }
    }
    val yoursLive = remember(net, KavLive.origin) { mutableStateMapOf<Int, List<LiveAt>>() }
    // A provider's day at each, asked once a day while it's the timetable picked.
    val today = Schedules.today()
    val yoursDays = remember(net, Schedules.source, today) { mutableStateMapOf<Int, ScheduleDay>() }
    // As on a stop's board, the rows' clock moves on with the live times asked for it.
    var shownAt by remember { mutableIntStateOf(t0) }
    // Shown only while nothing is searched for.
    val listing = q.isBlank()
    LaunchedEffect(yours, t0, listing, KavLive.origin) {
        if (!listing) return@LaunchedEffect
        // From Kav's server, one question for them all.
        val board = runCatching {
            withContext(Dispatchers.IO) {
                KavLive.stops(yours.map { net.code.getOrElse(it) { 0 } }.filter { it > 0 }.distinct().take(KavLive.STOPS_MAX))
            }
        }.getOrNull()
        if (board != null) for (s in yours) {
            stopLive(net, s, board)?.let { yoursLive[s] = it.first }
        }
        shownAt = t0
    }
    LaunchedEffect(yours, listing, Schedules.source, today) {
        if (!listing || !Schedules.boards) return@LaunchedEffect
        for (s in yours) {
            val code = net.code.getOrElse(s) { 0 }
            if (code > 0 && s !in yoursDays) yoursDays[s] = scheduleDay(ctx, code)
        }
    }

    var hits by list::hits
    var hitsFor by list::hitsFor
    LaunchedEffect(net, q) {
        // Kav's own stops first, shown at once; then the stops of the timetable providers the rider has on, added when
        // they're known, so a provider starting never holds up Kav's own list.
        val own = withContext(Dispatchers.Default) {
            // A saved stop the rider named is found by that name too, first.
            val named = SavedStopNames.matching(model.stopNames, model.savedStops, q).map { net.stopOfKey(it) }.filter { it >= 0 }
            named + net.searchStops(q).filter { it !in named }
        }
        if (own.isNotEmpty() || !uk.noammm.kav.ext.Hooks.armed) { hits = own; hitsFor = q }
        val more = withContext(Dispatchers.IO) { runCatching { Extensions.searchStops(q) }.getOrDefault(emptyList()) }
        hits = own + more
        hitsFor = q
    }
    val here = model.here
    var near by list::near
    LaunchedEffect(net, here) {
        nearby(list, here,
            own = { withContext(Dispatchers.Default) { net.nearestStops(it.first, it.second) } },
            providers = { withContext(Dispatchers.IO) { runCatching { Extensions.nearStops(it.first, it.second) }.getOrDefault(emptyList()) } })
    }
    // The two nearest stops' days are asked ahead too, one after the other once the list has settled, so the one opened
    // next has its provider's times already. Each is asked once a day, answered or not, to spare the provider.
    val ahead = remember(near, yours) { near.asSequence().map { it.first }.filter { it !in yours && !RefTable.isHandle(it) }.take(2).toList() }
    LaunchedEffect(ahead, listing, Schedules.source, today) {
        if (!listing || !Schedules.boards || ahead.isEmpty()) return@LaunchedEffect
        delay(2_000)
        BoardsAhead.stops(ctx, ahead.map { net.code.getOrElse(it) { 0 } }, 2)
    }

    // Nearby, a stop's town is named only where it isn't the nearest town's.
    val homeTown = near.firstNotNullOfOrNull { if (RefTable.isHandle(it.first)) null else net.cityName(it.first).ifBlank { null } }
    Column(Modifier.fillMaxSize().graphicsLayer { alpha = under }) {
        StopsHeader()
        Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(
            start = K.gap4, end = K.gap4, bottom = LocalBottomBarInset.current + K.gap4,
        )) {
            item(key = "search") {
                // The search as Home's, then the map on its own card under it.
                KavPart("stops.search", q, { org.json.JSONObject().put("query", q) }) {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(K.gap3)) {
                        KavField(q, { q = it }, T("Search stops", "חיפוש תחנות"), Modifier.fillMaxWidth(), search = true, floating = true)
                        Box(Modifier.fillMaxWidth().panel(K.rCard)) { SelectOnMapRow(0.dp, framed = false) { onMap = true } }
                    }
                }
            }
            // Every row comes, goes and moves with a fade and a glide: hits as the name is typed, stops as you move.
            if (q.isNotBlank()) {
                // Nothing found is said once the search for these words is done, not for a moment while it runs.
                if (hits.isEmpty() && hitsFor == q) item(key = "no-hits") {
                    NoteCard(T("No stop by that name or code.", "אין תחנה בשם או במספר הזה."), listMotion(quick = true).padding(vertical = K.gap4))
                } else if (hits.isNotEmpty()) item(key = "hits-gap") { Spacer(listMotion(quick = true).height(K.gap2)) }
                itemsIndexed(hits, key = { _, s -> s }) { i, s ->
                    Box(listMotion(quick = true)) { KavPart("stops.row", s, { stopArgs(net, s).put("list", "search") }) {
                        if (RefTable.isHandle(s)) ExtStopListRow(s, null, first = i == 0, last = i == hits.lastIndex) { if (!stopTaken(model, s)) model.stationStop = s }
                        else StopListRow(net, s, null, town = true, first = i == 0, last = i == hits.lastIndex, given = model.stopNames[net.stopKey(s)]) { if (!stopTaken(model, s)) model.stationStop = s }
                    } }
                }
            } else {
                if (yours.isNotEmpty() || yoursExt.isNotEmpty()) {
                    item(key = "saved") {
                        SectionHeader(T("Saved", "שמורות"), listMotion(quick = true),
                            action = if (ownSaved.isNotEmpty()) (if (arranging) T("Done", "סיום") else T("Edit", "עריכה")) else null,
                            onAction = { arranging = !arranging })
                    }
                    if (arranging) itemsIndexed(arranged, key = { _, (_, s) -> "arrange-$s" }) { i, (k, s) ->
                        val lift = arrange.lift(k)
                        val given = k?.let { model.stopNames[it] }
                        val name = given ?: net.stopName(s)
                        Box(listMotion(quick = true, glide = k == null || arrange.held != k).arranged(arrange, k, lift)) {
                            ListRow(
                                name, Modifier.groupItem(i == 0, i == arranged.lastIndex, inset = RowInset)
                                    .background(K.surfaceRaised.copy(alpha = lift))
                                    .then(if (k == null) Modifier else Modifier.semantics { onClick(T("Name", "מתן שם"), null) }),
                                subtitle = ownDetail(net, s, given).ifBlank { null },
                                leading = { StationThumb(net, s) },
                                trailing = if (k == null) null else ({
                                    Icon(Icons.Rounded.Edit, contentDescription = null, tint = K.textTertiary, modifier = Modifier.size(20.dp))
                                    // A tap on the handle, short of a drag, doesn't name the row, and TalkBack keeps the handle
                                    // apart from the row, with its own Move up and Move down.
                                    if (ownSaved.size > 1) Box(Modifier.semantics(mergeDescendants = true) {}.pointerInput(Unit) { detectTapGestures { } }) {
                                        ArrangeHandle(arrange, k, name)
                                    }
                                }),
                                onClick = k?.let { { naming = it } },
                                chevron = false,
                                // Beside the handle a stop's long name takes a second line rather than being cut, as does
                                // its own name under the one the rider gave it.
                                titleMaxLines = 2,
                                subtitleMaxLines = if (given != null) 2 else 1,
                            )
                        }
                    }
                    else itemsIndexed(yours, key = { _, s -> "saved-$s" }) { i, s ->
                        Box(listMotion(quick = true)) { KavPart("stops.row", s, { stopArgs(net, s).put("list", "saved") }) {
                            SavedStopRow(
                                net, s, model.stopNames[net.stopKey(s)], yoursLive[s].orEmpty(), shownAt, model.lineAlerts.filter { it.stop == net.stopKey(s) },
                                first = i == 0, last = i == yours.lastIndex, day = yoursDays[s],
                                asking = Schedules.boards && net.code.getOrElse(s) { 0 } > 0,
                            ) { if (!stopTaken(model, s)) model.stationStop = s }
                        } }
                    }
                    itemsIndexed(yoursExt, key = { _, s -> "saved-x-$s" }) { i, s ->
                        Box(listMotion(quick = true)) {
                            key(known) { ExtStopListRow(s, null, first = yours.isEmpty() && i == 0, last = i == yoursExt.lastIndex) { if (!stopTaken(model, s)) model.stationStop = s } }
                        }
                    }
                }
                item(key = "nearby") { SectionHeader(T("Nearby", "בסביבה"), listMotion(quick = true)) }
                when {
                    here == null -> item(key = "where") {
                        Column(listMotion(quick = true)) {
                            NoteCard(if (locating) T("Waiting for a fix…", "ממתינים למיקום…") else T("Kav doesn't know where you are yet.", "Kav עדיין לא יודע איפה אתם."))
                            Spacer(Modifier.height(K.gap3))
                            KavButton(
                                T("Use my location", "השתמשו במיקום שלי"), style = ButtonStyle.Secondary, busy = locating,
                                onClick = {
                                    if (hasLocationPermission(ctx)) {
                                        locating = true
                                        requestLocationOnce(ctx, onFail = { locating = false }) { model.locate(it.first, it.second); locating = false }
                                    } else {
                                        ask()
                                    }
                                },
                            )
                            Spacer(Modifier.height(K.gap3))
                            NoteCard(
                                T("Used once, only to sort this list. It never leaves the phone.",
                                    "משמש פעם אחת, רק למיון הרשימה. הוא לא יוצא מהטלפון."),
                            )
                        }
                    }
                    // Said once Nearby is found for here, not for a moment before.
                    near.isEmpty() -> if (list.nearFor == here) item(key = "none-near") {
                        NoteCard(
                            T("No stops within 2.5 km of you.", "אין תחנות במרחק של 2.5 ק״מ מכם."),
                            listMotion(quick = true).padding(vertical = K.gap2),
                        )
                    }
                    else -> itemsIndexed(near, key = { _, it -> it.first }) { i, (s, d) ->
                        Box(listMotion(quick = true)) { KavPart("stops.row", s, { stopArgs(net, s).put("list", "nearby").put("metres", Math.round(d)) }) {
                            if (RefTable.isHandle(s)) ExtStopListRow(s, distanceLabel(d), first = i == 0, last = i == near.lastIndex) { if (!stopTaken(model, s)) model.stationStop = s }
                            else StopListRow(net, s, distanceLabel(d), town = net.cityName(s) != homeTown, first = i == 0, last = i == near.lastIndex) {
                                if (!stopTaken(model, s)) model.stationStop = s
                            }
                        } }
                    }
                }
            }
        }
        ScrollEdge(listState.canScrollBackward)
        }
    }
    StopMapPicker(
        onMap, net, model.here,
        onPick = {}, onDismiss = { onMap = false },
        onLocate = { model.locate(it.first, it.second) },
        onStop = { s -> onMap = false; if (!stopTaken(model, s)) model.stationStop = s },
    )
    naming?.let { k ->
        StopNameEditor(net.stopName(net.stopOfKey(k)), model.stopNames[k], onSave = { model.nameStop(ctx, k, it); naming = null }) { naming = null }
    }
}

// Naming a saved stop, as a favorite place is named: the stop's own name over the field. An empty name takes the name
// away.
@Composable
private fun StopNameEditor(stopName: String, given: String?, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(given.orEmpty()) }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().panel(K.rCard, solid = true).padding(K.gap4),
            verticalArrangement = Arrangement.spacedBy(K.gap3),
        ) {
            Text(stopName, style = K.type.title)
            KavField(name, { name = SavedStopNames.limit(it) }, T("Name", "שם"), autoFocus = true, ime = ImeAction.Done, onIme = { onSave(name) })
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(K.gap2)) {
                Spacer(Modifier.weight(1f))
                KavButton(T("Cancel", "ביטול"), onDismiss, Modifier.heightIn(min = 52.dp), style = ButtonStyle.Secondary)
                KavButton(T("Save", "שמירה"), { onSave(name) })
            }
        }
    }
}

// The line under a stop's name, with the stop's own name first where the rider gave it one of theirs.
private fun ownDetail(net: Net, stop: Int, given: String?, town: Boolean = true): String =
    stopDetail(net, stop, town).let { d -> if (given == null) d else listOf(net.stopName(stop), d).filter { it.isNotBlank() }.joinToString(" · ") }

@Composable
private fun DepartureBoard(model: KavModel, net: Net, stop: Int, onBack: () -> Unit) {
    var t0 by remember(stop) { mutableIntStateOf(nowSec()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(stop, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                t0 = nowSec()
                delay(30_000)
            }
        }
    }
    var live by remember(stop, KavLive.origin) { mutableStateOf<List<LiveAt>>(emptyList()) }
    // At a train station, what the live source says of the timetable's trains today: where some end early. The
    // ministry's answers can leave out a train that runs, so Kav's own server never says one doesn't.
    var trains by remember(stop, KavLive.origin) { mutableStateOf(TrainsToday()) }
    // The clock the rows are drawn at moves on with the live times asked for it, so each refresh lands at once: ahead of
    // them, a bus due now would leave the board and come back with them.
    var shownAt by remember(stop) { mutableIntStateOf(t0) }
    LaunchedEffect(stop, t0, KavLive.origin) {
        stopLive(net, stop)?.let { (l, t) -> live = l; trains = t }
        shownAt = t0
    }
    // A provider's timetable: its day at this stop, today's and tomorrow's, in place of the week's; the week's rows,
    // and why, when it can't be asked.
    val ctx = LocalContext.current
    val code = net.code.getOrElse(stop) { 0 }
    val asking = Schedules.boards && code > 0
    val today = Schedules.today()
    var day by remember(stop, Schedules.source, today) { mutableStateOf<ScheduleDay?>(null) }
    LaunchedEffect(stop, Schedules.source, today) { if (asking) day = scheduleDay(ctx, code) }
    // Until the provider's day comes, the week on the phone stands in, so the board opens with its rows; the provider's
    // then take their places, the same departures keeping theirs.
    val standIn = asking && day == null
    val rows = remember(stop, shownAt, live, day, asking) {
        val provided = day?.departures
        if (provided != null) scheduleRows(provided, day!!.midnight, shownAt, live, 60)
        else boardRows(net, stop, shownAt, live, 60)
    }

    var alerting by remember(stop) { mutableStateOf(false) }
    val alertable = remember(stop) { alertable(net, stop) }
    // What the stop's parts are told (ExtParts.kt): which stop this is.
    val about = { stopArgs(net, stop) }
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().background(K.bg)) {
        ScreenHeader(T("Departures", "יציאות"), back = onBack)
        KavPart("stop.header", stop, about, inset = K.gap4) {
        Column(Modifier.padding(horizontal = K.gap4)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StopGlyphOrPhoto(net, stop, null, thumb = 56.dp, kind = stopMode(net, stop), opened = true)
                Spacer(Modifier.width(K.gap3))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(net.stopName(stop), style = K.type.headline)
                    Text(stopDetail(net, stop), style = K.type.subhead)
                }
            }
            Spacer(Modifier.height(K.gap3))
            ActionStrip {
                ActionTile(T("From here", "מכאן"), T("Plan a trip from this stop", "תכנון נסיעה מהתחנה הזו"), onClick = {
                    planFromStop(model, stop, placeOf(net, stop), "from")
                }) { ink, _ -> fromHereGlyph(ink) }
                ActionDivider()
                ActionTile(T("To here", "לכאן"), T("Plan a trip to this stop", "תכנון נסיעה לתחנה הזו"), onClick = {
                    planFromStop(model, stop, placeOf(net, stop), "to")
                }) { ink, _ -> toHereGlyph(ink) }
                ActionDivider()
                val ctx = LocalContext.current
                // Kept on the Stations tab with its next departures.
                val key = net.stopKey(stop)
                val saved = key in model.savedStops
                ActionTile(
                    if (saved) T("Saved", "שמורה") else T("Save", "שמירה"),
                    if (saved) T("Saved. Tap to remove it from your stops", "שמורה. הקישו כדי להסיר אותה מהתחנות שלכם")
                    else T("Save this stop", "שמירת התחנה"),
                    lit = saved,
                    onClick = { model.saveStops(ctx, if (saved) model.savedStops - key else model.savedStops + key) },
                ) { ink, fill -> starGlyph(ink, fill) }
                val alerts = model.lineAlerts.count { it.stop == key }
                // Alerts go by line number, or at a train station by where the trains end; a stop nothing leaves has none.
                if (alerts > 0 || alertable) {
                    ActionDivider()
                    ActionTile(
                        if (alerts > 0) T("Alerts", "התראות") else T("Alert", "התראה"),
                        if (alerts > 0) T.count(
                            alerts, "1 line alert at this stop", "התראת קו אחת בתחנה הזו",
                            "line alerts at this stop", "התראות קווים בתחנה הזו",
                        ) else T("Get line alerts at this stop", "התראות על קווים בתחנה הזו"),
                        lit = alerts > 0, badge = alerts,
                        onClick = { if (!uk.noammm.kav.ext.Actions.take(ctx, "stop.alerts.open") { about() }) alerting = true },
                    ) { ink, fill -> bellGlyph(ink, fill) }
                }
            }
        }
        }
        Spacer(Modifier.height(K.gap3))
        val provider = sourceName(Schedules.source)
        // The board's notes fade from one to the next, and open and close in their place.
        val note = when {
            standIn -> null
            asking && day?.departures == null -> T(
                "$provider isn't answering. These times are from the timetable on your phone.",
                "$provider לא עונה. הזמנים האלה מלוח הזמנים שבטלפון.",
            )
            rows.isEmpty() -> T("Nothing more today or tomorrow.", "אין עוד יציאות היום או מחר.")
            else -> null
        }
        androidx.compose.animation.AnimatedContent(
            note,
            transitionSpec = {
                (androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(220, delayMillis = 60)) togetherWith
                    androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(150)))
                    .using(androidx.compose.animation.SizeTransform(clip = false) { _, _ -> androidx.compose.animation.core.spring(dampingRatio = 1f, stiffness = 500f) })
            },
            label = "boardNote",
        ) { said ->
            if (said != null) NoteCard(said, Modifier.padding(horizontal = K.gap4, vertical = K.gap2))
        }
        val clock = rememberClockSec()
        val lines = remember(rows, trains, T.lang, clock) { rows.map { boardLine(net, stop, it, live, trains, shownAt, clock, shared = asking) } }
        // The midnight the rows' times count from, for what their parts are told.
        val shownDay = day
        val base = if (shownDay?.departures != null) shownDay.midnight else System.currentTimeMillis() / 1000 - secOfDay(System.currentTimeMillis())
        // The lines of its next departures asked ahead, so the line page a row opens has its provider's ways already.
        val aheadLines = remember(lines) { lines.mapNotNull { it.line }.distinctBy { it.id }.take(6) }
        LaunchedEffect(aheadLines) { if (aheadLines.isNotEmpty()) { delay(1_500); BoardsAhead.lines(aheadLines, 6) } }
        val columns = boardColumns(net, lines)
        // Each departure keeps its row as the live times come: one that moves glides to its new place, one that's gone
        // fades out as the rest move up, and one that's new fades in.
        val keys = uniqueKeys(lines.map { it.key })
        // At the top, the board stays there as departures come in above its first row, so the soonest are always in
        // view; a list keyed by departure would otherwise keep that row first and push the new ones off the top. "At the
        // top" can't be read off the list's first index alone: the item before the rows (the extensions' slot) is empty
        // for most riders, the list then counts the first row as its first visible item, and the board followed that
        // row down when its live time came in half an hour later. So also: the first item in view is the one the rows
        // began with (shownLead), with nothing of it scrolled off.
        val boardState = androidx.compose.foundation.lazy.rememberLazyListState()
        val board = rememberPart("stop.board", stop, about)
        val shownKeys = remember { arrayOfNulls<List<String>>(1) }
        val shownLead = remember { arrayOfNulls<String>(1) }
        SideEffect {
            val atTop = boardState.firstVisibleItemScrollOffset == 0 && (boardState.firstVisibleItemIndex == 0 ||
                boardState.layoutInfo.visibleItemsInfo.firstOrNull()?.key.let { it != null && it == shownLead[0] })
            if (shownKeys[0] != keys && atTop) boardState.requestScrollToItem(0)
            shownKeys[0] = keys
            shownLead[0] = when {
                lines.isEmpty() -> if (standIn) "skeleton-0" else null
                lines[0].tomorrow -> "tomorrow"
                else -> keys[0]
            }
        }
        LazyColumn(Modifier.fillMaxSize(), state = boardState, contentPadding = PaddingValues(
            start = K.gap1, end = K.gap1, bottom = LocalBottomBarInset.current + K.gap4,
        )) {
            // Keep extension controls above a departure list that can run into tomorrow.
            if (code > 0) item(key = "ext-slots") { StopSlots(model, "il.mot/gtfs/stop/$code", net.stopName(stop)) }
            // Extensions' views on the board (stop.board), after API 3's cards; Kav's rows unless one replaces them.
            partRows(board, "before")
            partRows(board, "replace")
            if (board?.replaced == null) {
            // A stop the week on the phone has nothing for, the first time its provider is asked: the board's rows as
            // shapes, until its times fill them in.
            if (standIn && lines.isEmpty()) items(5, key = { "skeleton-$it" }) { i ->
                BoardSkeletonRow(
                    Modifier.animateItem(boardFadeIn, boardGlide, boardFadeOut).then(
                        if (i == 0) Modifier.semantics { contentDescription = T("Loading the times from $provider", "טוענים את הזמנים מ$provider") }
                        else Modifier.clearAndSetSemantics {},
                    ),
                )
            }
            lines.forEachIndexed { i, l ->
                if (l.tomorrow && (i == 0 || !lines[i - 1].tomorrow)) item(key = "tomorrow") {
                    Text(
                        T("Tomorrow", "מחר"), style = K.type.caption,
                        modifier = Modifier.animateItem(boardFadeIn, boardGlide, boardFadeOut)
                            .padding(start = K.gap3, end = K.gap3, top = K.gap4, bottom = K.gap1),
                    )
                }
                item(key = keys[i]) {
                    // Each departure is a part of its own (stop.departure), told the stop and the departure.
                    KavPartRow("stop.departure", l.key to l.live, { departureArgs(net, stop, l, rows.getOrNull(i), base) },
                        Modifier.animateItem(boardFadeIn, boardGlide, boardFadeOut)) { m ->
                    BoardLineRow(net, l, columns, m) {
                        // The line itself, open at this stop, as the Lines tab shows it: the provider's own when it's
                        // the timetable picked.
                        val line = l.line
                        if (line != null) model.openSchedule(line, code)
                        else openTimetableLine(model, l.route, stop)
                    }
                    }
                }
            }
            }
            partRows(board, "after")
        }
    }
    // Kav's own opening of the stop's line alerts, for an extension's Kav.kavAction while this board is open.
    SideEffect { uk.noammm.kav.ext.Actions.own("stop.alerts.open") { _, _ -> alerting = true } }
    if (alerting) AlertSheet(model, net, stop) { alerting = false }
    }
}

// An extension's stop (PLAN.md section 5, "a timetable or board for a service Kav lacks"): its own provider's times, and
// only its provider's, in Kav's own board rows, every 30 seconds while it's open, with whose they are said at the top.
// Its provider is the only one asked; nothing about it goes to Kav's server, Google or anyone else.
@Composable
private fun ExtStopBoard(model: KavModel, net: Net, stop: Int, onBack: () -> Unit) {
    var t0 by remember(stop) { mutableIntStateOf(nowSec()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(stop, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) { t0 = nowSec(); delay(30_000) }
        }
    }
    val ns = remember(stop) { RefTable.ref(stop)?.namespace }
    var entry by remember(stop) { mutableStateOf(Extensions.knownStop(stop)?.second) }
    var lines by remember(stop) { mutableStateOf<Map<String, uk.noammm.kav.ext.LineEntry>>(emptyMap()) }
    var answer by remember(stop) { mutableStateOf<Outcome<List<uk.noammm.kav.ext.BoardDeparture>>?>(null) }
    var shownAt by remember(stop) { mutableIntStateOf(t0) }
    var midnight by remember(stop) { mutableStateOf(0L) }
    LaunchedEffect(stop, t0) {
        val nowMs = System.currentTimeMillis()
        val got = withContext(Dispatchers.IO) {
            val e = Extensions.stopOf(stop)?.second
            val cat = ns?.let { Extensions.catalogue(it) }
            Triple(e, cat?.lines.orEmpty(), Extensions.departures(stop, nowMs / 1000 - 60, 60)?.outcome ?: Outcome.Unavailable())
        }
        got.first?.let { entry = it }
        lines = got.second; answer = got.third
        midnight = nowMs / 1000 - secOfDay(nowMs); shownAt = t0
    }
    val name = ns?.let { Extensions.nameOf(it) }.orEmpty()
    val e = entry
    Column(Modifier.fillMaxSize().background(K.bg)) {
        ScreenHeader(T("Departures", "יציאות"), back = onBack)
        Column(Modifier.padding(horizontal = K.gap4)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StopGlyphOrPhoto(-1, null, thumb = 56.dp, kind = modeOf(e?.mode ?: 3), opened = true, photo = null)
                Spacer(Modifier.width(K.gap3))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(e?.name ?: T("Stop", "תחנה"), style = K.type.headline)
                    e?.code?.takeIf { it.isNotEmpty() }?.let { Text(T.ltr(it), style = K.type.subhead) }
                }
            }
            Spacer(Modifier.height(K.gap3))
            val ctx = LocalContext.current
            ActionStrip {
                val place = e?.let { uk.noammm.kav.data.Transit.Place(name = it.name, detail = "", lat = it.lat, lon = it.lon) }
                ActionTile(T("From here", "מכאן"), T("Plan a trip from this stop", "תכנון נסיעה מהתחנה הזו"), onClick = {
                    if (place != null) planFromStop(model, stop, place, "from")
                }) { ink, _ -> fromHereGlyph(ink) }
                ActionDivider()
                ActionTile(T("To here", "לכאן"), T("Plan a trip to this stop", "תכנון נסיעה לתחנה הזו"), onClick = {
                    if (place != null) planFromStop(model, stop, place, "to")
                }) { ink, _ -> toHereGlyph(ink) }
                ActionDivider()
                // Saved with Kav's other stops by its reference, so it stays its publisher's (Extensions.savedKey).
                val key = Extensions.savedKey(stop)
                val saved = key != null && key in model.savedStops
                ActionTile(
                    if (saved) T("Saved", "שמורה") else T("Save", "שמירה"),
                    if (saved) T("Saved. Tap to remove it from your stops", "שמורה. הקישו כדי להסיר אותה מהתחנות שלכם") else T("Save this stop", "שמירת התחנה"),
                    lit = saved,
                    onClick = { key?.let { model.saveStops(ctx, if (saved) model.savedStops - it else model.savedStops + it) } },
                ) { ink, fill -> starGlyph(ink, fill) }
            }
        }
        Spacer(Modifier.height(K.gap3))
        val a = answer
        val clock = rememberClockSec()
        val rows = remember(a, lines, shownAt, clock, T.lang) {
            ((a as? Outcome.Ok)?.value.orEmpty()).mapNotNull { d ->
                val at = if (d.estimatedS > 0) d.estimatedS else d.scheduledS
                val shown = (at - midnight).toInt()
                if (shown < shownAt - 60) return@mapNotNull null
                val soon = countdown(shown, shownAt, clock)
                val line = lines[d.route]
                BoardLine(
                    -1, line?.number?.ifEmpty { null } ?: d.route.take(6), line?.mode ?: e?.mode ?: 3, -1,
                    d.headsign.ifEmpty { line?.name.orEmpty() }, d.platform, soon ?: hhmm(shown),
                    if (d.estimatedS > 0) uk.noammm.kav.data.Transit.Departure(-1, d.scheduledS, rtUtc = d.estimatedS, givenUtc = System.currentTimeMillis() / 1000) else null,
                    null, false, tomorrow = soon == null && shown >= 86_400, opens = false, key = "x:${d.route}:${d.trip}:${d.scheduledS}",
                )
            }
        }
        val note = when (a) {
            null -> null
            is Outcome.Ok -> if (rows.isEmpty()) T("Nothing more today or tomorrow.", "אין עוד יציאות היום או מחר.") else null
            Outcome.Empty -> T("Nothing more today or tomorrow.", "אין עוד יציאות היום או מחר.")
            is Outcome.Unavailable -> if (ns != null && !Extensions.registered(ns, uk.noammm.kav.ext.Capabilities.BOARD))
                T("The extension that gives this stop's times is off or not installed.", "התוסף שנותן את הזמנים של התחנה הזו כבוי או לא מותקן.")
                else T("\u2068$name\u2069 isn't answering right now.", "\u2068$name\u2069 לא עונה כרגע.")
            is Outcome.Malformed -> T("\u2068$name\u2069 gave times Kav couldn't read.", "\u2068$name\u2069 נתן זמנים שKav לא הצליחה לקרוא.")
            else -> T("\u2068$name\u2069 couldn't give its times right now.", "\u2068$name\u2069 לא הצליח לתת את הזמנים שלו כרגע.")
        }
        if (note != null) NoteCard(note, Modifier.padding(horizontal = K.gap4, vertical = K.gap2))
        val columns = boardColumns(net, rows)
        val keys = uniqueKeys(rows.map { it.key })
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = K.gap1, end = K.gap1, bottom = LocalBottomBarInset.current + K.gap4)) {
            if (a == null) items(5, key = { "skeleton-$it" }) { i ->
                BoardSkeletonRow(if (i == 0) Modifier.semantics { contentDescription = T("Loading the times", "טוענים את הזמנים") } else Modifier.clearAndSetSemantics {})
            }
            rows.forEachIndexed { i, l ->
                if (l.tomorrow && (i == 0 || !rows[i - 1].tomorrow)) item(key = "tomorrow") {
                    Text(T("Tomorrow", "מחר"), style = K.type.caption, modifier = Modifier.padding(start = K.gap3, end = K.gap3, top = K.gap4, bottom = K.gap1))
                }
                item(key = keys[i]) { BoardLineRow(net, l, columns, Modifier.animateItem(boardFadeIn, boardGlide, boardFadeOut)) {} }
            }
        }
    }
}

// A board row's shapes, glowing softly, while its first times are on their way.
@Composable
private fun BoardSkeletonRow(modifier: Modifier) {
    val glow by androidx.compose.animation.core.rememberInfiniteTransition(label = "boardSkeleton").animateFloat(
        .5f, 1f,
        androidx.compose.animation.core.infiniteRepeatable(
            androidx.compose.animation.core.tween(900, easing = androidx.compose.animation.core.FastOutSlowInEasing),
            androidx.compose.animation.core.RepeatMode.Reverse,
        ),
        label = "boardSkeletonGlow",
    )
    Row(
        modifier.fillMaxWidth().graphicsLayer {
            alpha = glow; compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
        }.padding(horizontal = K.gap3, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(K.gap3),
    ) {
        Box(Modifier.size(44.dp, 26.dp).clip(RoundedCornerShape(K.rBadge)).background(K.fill))
        Box(Modifier.weight(1f).height(14.dp).clip(K.capsule).background(K.fill))
        Box(Modifier.size(52.dp, 14.dp).clip(K.capsule).background(K.fill))
    }
}

// A board row as it's shown, worked out before it's drawn so every row can share one width per column. opens: whether a
// tap opens its line, which one of a live bus or train the timetable has no trip for does only when the stop has a line
// of its number (ownRoute). note: why a train isn't coming. line: the provider's line a provider's departure opens.
private class BoardLine(
    val route: Int, val label: String?, val type: Int, val agency: Int, val to: String, val platform: String,
    val time: String, val live: Transit.Departure?, val note: String?, val cancelled: Boolean, val tomorrow: Boolean,
    val opens: Boolean, val key: String, val line: Schedules.Line? = null, val bus: LiveAt? = null,
)

// The time of day, every second: the clock a board's minutes count down by, as a trip's page does, so the same bus reads
// the same minutes on both. The rows themselves stay those of the last live refresh.
@Composable
internal fun rememberClockSec(): Int {
    val ms = rememberNow()
    return remember(ms / 1000) { secOfDay(ms) }
}

internal fun secOfDay(ms: Long): Int {
    val c = java.util.Calendar.getInstance(ISRAEL).apply { timeInMillis = ms }
    return c.get(java.util.Calendar.HOUR_OF_DAY) * 3600 + c.get(java.util.Calendar.MINUTE) * 60 + c.get(java.util.Calendar.SECOND)
}

// A row's minutes by the clock now. Rows come from the refresh at shownAt, so one whose time passed since says "now"
// until the next refresh takes it off. A clock that went past midnight since goes on counting on the rows' day (a day
// further when it is half a day behind them; the second the clock can trail the refresh by is not midnight).
internal fun countdown(shown: Int, shownAt: Int, clock: Int): String? {
    val now = if (shownAt - clock > 43_200) clock + 86_400 else clock
    return relative(shown, now.coerceIn(shownAt, maxOf(shownAt, shown)))
}

// shared: rows of the week standing in for a provider's are keyed as the provider's are, by line and time, so the same
// departure keeps its row when the provider's day comes.
private fun boardLine(net: Net, stop: Int, row: BoardRow, live: List<LiveAt>, trains: TrainsToday, t0: Int, clock: Int, shared: Boolean = false): BoardLine {
    val (c, dep, shown, own) = row
    val soon = countdown(shown, t0, clock)
    val time = soon ?: hhmm(shown)
    val tomorrow = soon == null && shown >= 86_400
    row.sched?.let { d ->
        val at = row.liveAt
        return BoardLine(
            -1, d.number, d.line.type, -1, net.shown(at?.to ?: d.to), at?.platform?.ifEmpty { null } ?: d.platform, time,
            at?.dep, null, false, tomorrow, opens = true, key = "dep:${d.number}:${row.dep}", line = d.line, bus = at,
        )
    }
    // Beside a provider's departures, also a live bus on the week's trip that none of them is. It opens its line, the
    // provider's of its number where there is one, else the week's.
    if (own != null) {
        val route = if (row.line == null) ownRoute(net, stop, own) else -1
        return BoardLine(
            route, own.number, own.type, own.agency, net.shown(own.to ?: own.trip.takeIf { it >= 0 }?.let { net.name[net.tripLast(it)] }.orEmpty()),
            own.platform, time, own.dep, null, false, tomorrow, opens = route >= 0 || row.line != null,
            key = "own:${own.number}:${own.dep.tripId}:${own.static}", line = row.line, bus = own,
        )
    }
    val t = net.tripOf(c)
    val route = net.tripRoute[t]
    val at = live.at(net, t, dep)
    val train = if (net.rType[route] == 2) at?.let { TrainName.of(it.number, it.platform) } ?: trains.named[t] else null
    // A train the live source would list but doesn't, or has cancelled: the week's timetable has it, today hasn't.
    val gone = at == null && trains.missing(net, t, dep)
    val cancelled = gone && t in trains.cancelled
    return BoardLine(
        route, train?.number, net.rType.getOrElse(route) { 3 }, -1,
        net.shown(at?.to ?: trains.ends[t] ?: net.name[net.tripLast(t)]), if (gone) "" else train?.platform.orEmpty(),
        time, at?.dep,
        if (!gone) null else if (cancelled) T("Canceled", "בוטלה") else T("Not running today", "לא פועלת היום"),
        cancelled, tomorrow, opens = true, key = if (shared) "dep:${net.rShort.getOrElse(route) { "" }}:$dep" else "$c:$dep", bus = at,
    )
}

// Whether the stop has lines or train stations to alert for: linesAt or stationsAfter not empty, told at the first
// departure that has one rather than by listing the week's.
private fun alertable(net: Net, stop: Int): Boolean {
    for (i in net.dStart[stop] until net.dStart[stop + 1]) {
        val t = net.tripOf(net.dConn[i])
        if (net.rShort[net.tripRoute[t]].isNotBlank() || net.name[net.tripLast(t)] != net.name[stop]) return true
    }
    return false
}

// The board's column widths, each its widest row's: the line plates, the platforms and the times.
private class BoardColumns(val plate: Dp, val platform: Dp, val time: Dp)

@Composable
private fun boardColumns(net: Net, lines: List<BoardLine>): BoardColumns {
    // Big enough for a whole board, so a plate or time is measured once, and a refresh measures only what's new.
    val measurer = rememberTextMeasurer(cacheSize = 256)
    val density = LocalDensity.current
    val widths = remember(lines, density) {
        fun width(text: String, style: TextStyle): Dp = with(density) { measurer.measure(text, style).size.width.toDp() }
        val plate = lines.mapTo(LinkedHashSet()) { l -> l.label?.ifBlank { null } ?: net.rShort.getOrElse(l.route) { "" } }
            .maxOfOrNull { n -> linePlateWidth(if (n.isBlank()) 0.dp else width(n, K.type.bodyStrong.tabular)) + 2.dp } ?: 0.dp
        val platform = lines.filter { it.platform.isNotEmpty() }.mapTo(LinkedHashSet()) { it.platform }.maxOfOrNull {
            width(platformLabel(it), K.type.caption) + 14.dp
        } ?: 0.dp
        val time = lines.mapTo(LinkedHashSet()) { it.time }.maxOfOrNull { t -> width(t, K.type.bodyStrong.tabular) + 2.dp + 16.dp } ?: 0.dp
        BoardColumns(plate, platform, time)
    }
    // A column that has to widen or narrow for a new time eases there, with everything in its rows.
    val plate by androidx.compose.animation.core.animateDpAsState(widths.plate, boardSize, label = "plateColumn")
    val platform by androidx.compose.animation.core.animateDpAsState(widths.platform, boardSize, label = "platformColumn")
    val time by androidx.compose.animation.core.animateDpAsState(widths.time, boardSize, label = "timeColumn")
    return BoardColumns(plate, platform, time)
}

private val boardSize = androidx.compose.animation.core.spring<Dp>(dampingRatio = 1f, stiffness = 500f)
private val boardGlide = androidx.compose.animation.core.spring(
    dampingRatio = 1f, stiffness = 500f, visibilityThreshold = androidx.compose.ui.unit.IntOffset.VisibilityThreshold,
)
private val boardFadeIn = androidx.compose.animation.core.tween<Float>(220, delayMillis = 60)
private val boardFadeOut = androidx.compose.animation.core.tween<Float>(150)

private fun platformLabel(platform: String) = T("Platform $platform", "רציף $platform")

@Composable
private fun BoardLineRow(net: Net, l: BoardLine, columns: BoardColumns, modifier: Modifier = Modifier, onOpen: () -> Unit) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            // Opaque, so a row gliding past another covers it instead of mixing their words.
            .background(K.bg)
            .then(if (l.opens) Modifier.clickable(onClickLabel = T("Show the line", "הצגת הקו"), onClick = onOpen) else Modifier)
            .padding(horizontal = K.gap3, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(K.gap3),
    ) {
        LineBadge(net, l.route, Modifier.widthIn(min = columns.plate), label = l.label, type = l.type, agency = l.agency, operator = l.line?.operator)
        Column(Modifier.weight(1f)) {
            Text(
                l.to, style = K.type.body, color = if (l.note != null) K.textTertiary else K.text,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            l.note?.let { Text(it, style = K.type.subhead, color = if (l.cancelled) K.critical else K.textSecondary) }
        }
        // Platforms share one width, so they line up; a row without one gives its destination the room.
        if (l.platform.isNotEmpty()) Text(
            platformLabel(l.platform), style = K.type.caption, color = K.text, maxLines = 1, textAlign = TextAlign.Center,
            modifier = Modifier.width(columns.platform).clip(RoundedCornerShape(K.rBadge)).background(K.fill)
                .padding(horizontal = 6.dp, vertical = 4.dp),
        )
        Row(Modifier.width(columns.time), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            // Every time has its mark before it, in the room the column keeps for it: the live mark when a live one comes,
            // else the signal struck through, grey, fading into each other as the time rolls.
            var marked by remember { mutableStateOf(l.live) }
            if (l.live != null) marked = l.live
            androidx.compose.animation.Crossfade(l.live != null, Modifier.size(12.dp), animationSpec = androidx.compose.animation.core.tween(220), label = "liveMark") { on ->
                if (on) marked?.let { DepMarkGlyph(it, 12.dp) } else LiveOffGlyph(K.scheduled, 12.dp)
            }
            Spacer(Modifier.width(4.dp))
            LiveText(
                l.time, style = K.type.bodyStrong.tabular, maxLines = 1,
                color = when { l.note != null -> K.textTertiary; l.live != null -> depColour(l.live); else -> K.scheduled },
                textDecoration = if (l.note != null) TextDecoration.LineThrough else null,
            )
        }
    }
}

// A live time at a stop: line number, scheduled and live seconds of the day, and the departure that colours and marks it
// like the search results; from Kav's server, also the timetable trip it is, for a train that ends somewhere else
// than the timetable says, where, and a train's platform. own: one the timetable has no trip for, on a row of its own
// with its line's mode (type), operator (agency, the ministry's id) and where it goes (to).
internal class LiveAt(
    val number: String, val static: Int, val rt: Int, val dep: Transit.Departure, val trip: Int = -1, val to: String? = null,
    val platform: String = "", val own: Boolean = false, val type: Int = 3, val agency: Int = -1,
    // The live source's key for the bus (as Kav.vehicles gives it), and where it last said it was, when it did.
    val key: String = "", val spot: KavLive.Spot? = null,
)

// What the live source says at a stop: its live times and, at a station, what it says of the timetable's trains today:
// from Kav's server, the ministry's buses due there that are under way, each on the timetable trip it is. Null when it
// can't be asked.
internal suspend fun stopLive(net: Net, stop: Int, asked: KavLive.Board? = null): Pair<List<LiveAt>, TrainsToday>? {
    val station = net.stopType[stop] == 2
    val code = net.code.getOrElse(stop) { 0 }
    if (code <= 0) return null
    return runCatching {
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis() / 1000
            val board = asked ?: KavLive.stops(listOf(code))
            liveAtStop(net, stop, board, now) to if (station) KavLive.trainsToday(net, stop, board, now) else TrainsToday()
        }
    }.getOrNull()
}

internal fun liveAtStop(net: Net, stop: Int, board: KavLive.Board, now: Long): List<LiveAt> =
    KavLive.boardTimes(net, stop, board, now).map { b ->
        LiveAt(b.due.number, b.static, b.rt, Transit.Departure(
            KavLive.tripIdOf(b.due.key), b.due.expected - (b.rt - b.static), rtUtc = b.due.expected,
        ), b.trip, b.to, b.due.platform, own = b.trip < 0, type = board.lines[b.due.route]?.type ?: 3,
            agency = board.lines[b.due.route]?.agency ?: -1, key = b.due.key, spot = b.due.spot)
    }

// A line's next departure at a stop as its line page lists it: when (seconds of the day) and, for a live one, the live
// departure that marks it.
internal class LineNext(val at: Int, val live: Transit.Departure?)

// The line's rows of the stop's board (boardRows), so the two never give the same bus two times: today's trips from half
// an hour back, each at its live time where there is one, from t0 on, soonest first. routes: the week's routes that are
// the line; today: the day of the week, 0 Sunday.
internal fun lineNext(net: Net, stop: Int, routes: Set<Int>, t0: Int, live: List<LiveAt>, today: Int, limit: Int = 3): List<LineNext> {
    val yesterday = (today + 6) % 7
    val out = ArrayList<LineNext>()
    for (i in net.dStart[stop] until net.dStart[stop + 1]) {
        val st = net.dConn[i]
        val t = net.tripOf(st)
        if (net.tripRoute[t] !in routes) continue
        val dep = net.stDep[st]
        for (d in listOfNotNull(dep.takeIf { net.runsOn(t, today) }, (dep - 86_400).takeIf { dep >= 86_400 && net.runsOn(t, yesterday) })) {
            if (d < t0 - 1800) continue
            val at = live.at(net, t, d)
            if ((at?.rt ?: d) >= t0) out.add(LineNext(at?.rt ?: d, at?.dep))
        }
    }
    return out.sortedBy { it.at }.take(limit)
}

// The same for a provider's line at a stop (its times there today, seconds of the day), as scheduleRows has them on the
// stop's board: each with the live time of the same number's bus about then.
internal fun providerNext(times: List<Int>, number: String, t0: Int, live: List<LiveAt>, limit: Int = 3): List<LineNext> {
    val used = HashSet<LiveAt>()
    return times.filter { it >= t0 - 1800 }.map { dep ->
        val at = live.firstOrNull { it !in used && it.number == number && kotlin.math.abs(it.static - dep) <= 120 }?.also { used.add(it) }
        LineNext(at?.rt ?: dep, at?.dep)
    }.filter { it.at >= t0 }.sortedBy { it.at }.take(limit)
}

// A row's live time: the trip itself where it's known, else the line's number, at about the same time (a train works
// have moved can be a few minutes off its row).
private fun List<LiveAt>.at(net: Net, trip: Int, dep: Int): LiveAt? = firstOrNull {
    if (it.own) false
    else if (it.trip >= 0) it.trip == trip && kotlin.math.abs(it.static - dep) <= 2 * uk.noammm.kav.data.MOVED_S
    else it.number == net.rShort[net.tripRoute[trip]] && kotlin.math.abs(it.static - dep) <= 120
}

// A row of a stop's board: the timetable's stop time c, its own time and the time shown, the live one where there is
// one; or (own) a live bus or train the timetable has no trip for, c -1, at its live time, and beside a provider's
// departures the provider's line of its number (line); or (sched) a departure from the timetable's provider, c -1, with
// the live time of the bus it is (liveAt).
private data class BoardRow(
    val c: Int, val dep: Int, val shown: Int, val own: LiveAt? = null, val sched: Schedules.Departure? = null, val liveAt: LiveAt? = null,
    val line: Schedules.Line? = null,
)

// The week's route a live bus on a row of its own is on, for the row to open: its trip's where it has one, else the
// stop's route of its number, the one ending where the bus goes first; -1 when the stop has no line of that number.
internal fun ownRoute(net: Net, stop: Int, at: LiveAt): Int {
    if (at.trip >= 0) return net.tripRoute[at.trip]
    var found = -1
    for (i in net.dStart[stop] until net.dStart[stop + 1]) {
        val t = net.tripOf(net.dConn[i])
        val route = net.tripRoute[t]
        if (at.number.isEmpty() || net.rShort[route] != at.number) continue
        if (net.name[net.tripLast(t)] == at.to) return route
        if (found < 0) found = route
    }
    return found
}

// A stop's next departures from t0 (seconds of the day), soonest first by the time shown. From half an hour back: a
// late bus or train is still to come after its timetabled time.
private fun boardRows(net: Net, stop: Int, t0: Int, live: List<LiveAt>, limit: Int): List<BoardRow> {
    val today = java.util.Calendar.getInstance(ISRAEL).get(java.util.Calendar.DAY_OF_WEEK) - 1
    return (net.departuresAt(stop, t0 - 1800, today, limit = 120)
        .map { (c, dep) -> BoardRow(c, dep, live.at(net, net.tripOf(c), dep)?.rt ?: dep) } +
        live.filter { it.own }.map { BoardRow(-1, it.rt, it.rt, it) })
        .filter { it.shown >= t0 }.sortedBy { it.shown }.take(limit)
}

// A stop's next departures as its board shows them now, for an extension (Kav.departures, ext/KavData.kt): the
// provider's day where Kav asks one, else the week's, each at its live time where there is one. Each {"line", "to",
// "mode", "platform", "at", "live", "cancelled"}: at the timetable's time and live the live one (null with none), in
// seconds since 1970. reached: told whether the live times' server answered. Off the main thread.
internal suspend fun boardJson(
    ctx: android.content.Context, net: Net, stop: Int, limit: Int, reached: (Boolean) -> Unit = {},
): org.json.JSONArray {
    val nowMs = System.currentTimeMillis()
    val t0 = secOfDay(nowMs)
    val midnight = nowMs / 1000 - t0
    val (live, trains) = stopLive(net, stop).also { reached(it != null) } ?: (emptyList<LiveAt>() to TrainsToday())
    val code = net.code.getOrElse(stop) { 0 }
    val day = if (Schedules.boards && code > 0) scheduleDay(ctx, code) else null
    val rows = day?.departures?.let { scheduleRows(it, day.midnight, t0, live, limit) } ?: boardRows(net, stop, t0, live, limit)
    val base = if (day?.departures != null) day.midnight else midnight
    return org.json.JSONArray(rows.map { row -> departureJson(net, boardLine(net, stop, row, live, trains, t0, t0, shared = day?.departures != null), row, base) })
}

// A departure as an extension is told it: its line, where it goes, its mode and platform, its timetable time and live
// time (null with none) in seconds since 1970, whether it's canceled, and the live bus it is (null with none): its key,
// as Kav.vehicles gives it, and where it last said it was (lat, lon, bearing, speed, at), when it did.
private fun departureJson(net: Net, l: BoardLine, row: BoardRow, base: Long): org.json.JSONObject = org.json.JSONObject()
    .put("line", l.label?.ifBlank { null } ?: net.rShort.getOrElse(l.route) { "" }).put("to", l.to)
    .put("mode", l.type).put("platform", l.platform).put("at", base + row.dep)
    .put("live", if (l.live != null) base + row.shown else org.json.JSONObject.NULL).put("cancelled", l.cancelled)
    .put("vehicle", l.bus?.takeIf { it.key.isNotEmpty() }?.let { b ->
        org.json.JSONObject().put("key", b.key).apply {
            b.spot?.let { put("lat", it.lat).put("lon", it.lon).put("bearing", it.bearing).put("speed", it.speed).put("at", it.at) }
        }
    } ?: org.json.JSONObject.NULL)

// And as a stop board's row part (stop.departure) is told it, with the stop.
private fun departureArgs(net: Net, stop: Int, l: BoardLine, row: BoardRow?, base: Long): org.json.JSONObject {
    val d = if (row != null) departureJson(net, l, row, base) else org.json.JSONObject()
    return stopArgs(net, stop).put("departure", d)
}

// Stops' provider days and lines' ways asked ahead of a likely tap (the nearest stops, a trip's stops, a line page's,
// the lines on a board), so what opens next has the provider's times already. Two at a time, in the order given, each
// once a day whether answered or not, so a provider isn't asked again and again; and only while the page that asked is
// open, as its effect's cancelling stops the rest.
internal object BoardsAhead {
    private val asked = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    private suspend fun <T> twoAtATime(items: List<T>, key: (T) -> String, ask: suspend (T) -> Unit) = kotlinx.coroutines.coroutineScope {
        val next = java.util.concurrent.atomic.AtomicInteger()
        repeat(2) {
            launch {
                while (true) {
                    val item = items.getOrNull(next.getAndIncrement()) ?: break
                    if (asked.add(key(item))) ask(item)
                }
            }
        }
    }

    private val ahead get() = Schedules.boards

    // By the stops' public codes, the likeliest first; at most `most` of them.
    suspend fun stops(ctx: android.content.Context, codes: List<Int>, most: Int) {
        if (!ahead) return
        val day = "${Schedules.source.key}/${Schedules.today()}"
        val todo = codes.filter { it > 0 }.distinct().filter { "$day/stop/$it" !in asked }.take(most)
        twoAtATime(todo, { "$day/stop/$it" }) { scheduleDay(ctx, it) }
    }

    // A provider's lines, for their pages.
    suspend fun lines(lines: List<Schedules.Line>, most: Int) {
        if (!ahead) return
        val day = "${Schedules.source.key}/${Schedules.today()}"
        val todo = lines.distinctBy { it.id }.filter { "$day/line/${it.id}" !in asked }.take(most)
        twoAtATime(todo, { "$day/line/${it.id}" }) { l ->
            runCatching { withContext(Dispatchers.IO) { Schedules.ways(l) } }
        }
    }
}

// Today's and tomorrow's departures at a stop from the timetable's provider (Schedules), from midnight today;
// departures null when it couldn't be asked.
internal class ScheduleDay(val departures: List<Schedules.Departure>?, val midnight: Long)

internal suspend fun scheduleDay(ctx: android.content.Context, code: Int): ScheduleDay {
    val today = Schedules.today()
    val departures = try {
        withContext(Dispatchers.IO) { Schedules.departures(ctx, code, today) + Schedules.departures(ctx, code, today.plusDays(1)) }
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }
    return ScheduleDay(departures, Schedules.base(today))
}

// A stop's next departures from its provider's day, as boardRows has the week's: each with the live time of the same
// number's bus about then, and the live buses none of them is at their live times.
private fun scheduleRows(deps: List<Schedules.Departure>, midnight: Long, t0: Int, live: List<LiveAt>, limit: Int): List<BoardRow> {
    val used = HashSet<LiveAt>()
    val rows = deps.mapNotNull { d ->
        val dep = (d.at - midnight).toInt()
        if (dep < t0 - 1800) return@mapNotNull null
        val at = live.firstOrNull { it !in used && it.number == d.number && kotlin.math.abs(it.static - dep) <= 120 }?.also { used.add(it) }
        BoardRow(-1, dep, at?.rt ?: dep, sched = d, liveAt = at)
    }
    return (rows + live.filter { it !in used }.map { at -> BoardRow(-1, at.rt, at.rt, at, line = deps.firstOrNull { it.number == at.number }?.line) })
        .filter { it.shown >= t0 }.sortedBy { it.shown }.take(limit)
}

// A saved stop: its next three departures, live ones colored as on its board, and its line alerts. Titled by the name
// the rider gave it, where they gave one.
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SavedStopRow(
    net: Net, stop: Int, given: String?, live: List<LiveAt>, t0: Int, alerts: List<LineAlert>, first: Boolean, last: Boolean,
    day: ScheduleDay? = null, asking: Boolean = false, onClick: () -> Unit,
) {
    val rows = remember(stop, t0, live, day) {
        day?.departures?.let { scheduleRows(it, day.midnight, t0, live, 3) } ?: boardRows(net, stop, t0, live, 3)
    }
    val clock = rememberClockSec()
    Column(
        Modifier
            .fillMaxWidth()
            .groupItem(first, last, inset = RowInset)
            .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClick)
            .padding(horizontal = K.gap4, vertical = K.gap3),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StationThumb(net, stop)
            Spacer(Modifier.width(K.gap3))
            Column(Modifier.weight(1f)) {
                Text(given ?: net.stopName(stop), style = K.type.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(ownDetail(net, stop, given), style = K.type.subhead, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.height(K.gap2))
        // Until the provider's day comes the week's next departures stand in, the same ones keeping their place after.
        // Nothing known yet: a small ring turns in the line the times will take.
        if (asking && day == null && rows.isEmpty()) Box(Modifier.height(20.dp), contentAlignment = Alignment.CenterStart) { Spinner(14.dp) }
        else if (rows.isEmpty()) Text(T("Nothing more today or tomorrow", "אין עוד יציאות היום או מחר"), style = K.type.subhead)
        else FlowRow(horizontalArrangement = Arrangement.spacedBy(K.gap3), verticalArrangement = Arrangement.spacedBy(K.gap1)) {
            // Each departure keeps its place as the times change: its time rolls, and when one ahead of it goes, it
            // glides along.
            rows.forEach { row -> val (c, dep, shown, own) = row; val d = row.sched
                key(when {
                    d != null -> "dep:${d.number}:$dep"
                    own != null -> "own:${own.number}:${own.dep.tripId}"
                    asking -> "dep:${net.rShort.getOrElse(net.tripRoute[net.tripOf(c)]) { "" }}:$dep"
                    else -> "$c:$dep"
                }) {
                if (d != null) {
                    Row(Modifier.glide(), verticalAlignment = Alignment.CenterVertically) {
                        LineBadge(net, -1, label = d.number, type = d.line.type, operator = d.line.operator, dense = true)
                        Spacer(Modifier.width(6.dp))
                        LiveText(
                            countdown(shown, t0, clock) ?: hhmm(shown), style = K.type.subhead.tabular,
                            color = row.liveAt?.let { depColour(it.dep) } ?: K.scheduled, maxLines = 1,
                        )
                    }
                } else if (own != null) {
                    Row(Modifier.glide(), verticalAlignment = Alignment.CenterVertically) {
                        LineBadge(net, -1, label = own.number, type = own.type, agency = own.agency, dense = true)
                        Spacer(Modifier.width(6.dp))
                        LiveText(countdown(shown, t0, clock) ?: hhmm(shown), style = K.type.subhead.tabular, color = depColour(own.dep), maxLines = 1)
                    }
                } else {
                    val t = net.tripOf(c)
                    val at = live.at(net, t, dep)
                    Row(Modifier.glide(), verticalAlignment = Alignment.CenterVertically) {
                        val train = if (net.rType[net.tripRoute[t]] == 2) at?.let { TrainName.of(it.number, it.platform) } else null
                        LineBadge(net, net.tripRoute[t], label = train?.number, dense = true)
                        Spacer(Modifier.width(6.dp))
                        LiveText(
                            countdown(shown, t0, clock) ?: hhmm(shown), style = K.type.subhead.tabular,
                            color = if (at != null) depColour(at.dep) else K.scheduled, maxLines = 1,
                        )
                    }
                }
            } }
        }
        alerts.forEach { a ->
            Text(T("Alert: ", "התראה: ") + alertSummary(a), style = K.type.caption, color = K.textTertiary, modifier = Modifier.padding(top = K.gap1))
        }
    }
}

// A stop in a list: its photo, its name over its platform, code and town, and how far it is. The rows of a section
// share one card, the hairlines between them starting where the text does.
@Composable
private fun StopListRow(net: Net, stop: Int, distance: String?, town: Boolean, first: Boolean, last: Boolean, given: String? = null, onClick: () -> Unit) {
    ListRow(
        given ?: net.stopName(stop), Modifier.groupItem(first, last, inset = RowInset),
        subtitle = ownDetail(net, stop, given, town).ifBlank { null }, value = distance,
        leading = { StationThumb(net, stop) }, onClick = onClick,
    )
}

// An extension's stop in a list: its name as its provider gives it. No photo is
// asked for it: its place goes to nobody.
@Composable
private fun ExtStopListRow(stop: Int, distance: String?, first: Boolean, last: Boolean, onClick: () -> Unit) {
    val entry = Extensions.knownStop(stop)
    ListRow(
        entry?.second?.name ?: T("Stop", "תחנה"), Modifier.groupItem(first, last, inset = RowInset),
        subtitle = entry?.second?.code?.ifEmpty { null }?.let { T.ltr(it) },
        value = distance,
        leading = { StopGlyphOrPhoto(-1, null, kind = modeOf(entry?.second?.mode ?: 3), photo = null) }, onClick = onClick,
    )
}

// Where a row's text starts, past its 40 dp photo.
private val RowInset = 68.dp

@Composable
private fun StationThumb(net: Net, stop: Int) = StopGlyphOrPhoto(net, stop, null, kind = stopMode(net, stop))

// The mode a stop serves, for its glyph.
internal fun stopMode(net: Net, stop: Int): Mode = net.stopType.getOrElse(stop) { 3 }.let { if (it >= 0) modeOf(it) else Mode.BUS }



internal fun placeOf(net: Net, stop: Int) = uk.noammm.kav.data.Transit.Place(
    name = if (stop in net.name.indices) net.stopName(stop) else T("Stop", "תחנה"),
    detail = net.cityName(stop),
    lat = net.lat[stop].toDouble(),
    lon = net.lon[stop].toDouble(),
    type = 1,
    mode = net.stopType[stop],
)
