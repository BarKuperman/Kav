package uk.noammm.kav.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.collect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.layout
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uk.noammm.kav.KavModel
import uk.noammm.kav.data.KavLive
import uk.noammm.kav.data.OnBoard
import uk.noammm.kav.data.Transit
import uk.noammm.kav.data.Net
import uk.noammm.kav.data.Schedules
import uk.noammm.kav.data.Source
import uk.noammm.kav.data.timetable
import uk.noammm.kav.data.shownName
import uk.noammm.kav.data.StopNames
import uk.noammm.kav.data.representativeTrip
import uk.noammm.kav.data.DAY_STARTS
import uk.noammm.kav.data.lineTimesAt
import uk.noammm.kav.data.nearestStops
import uk.noammm.kav.data.searchRoutes
import uk.noammm.kav.data.trainLine
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.OutlinedFlag
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.semantics.Role
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.tween
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.togetherWith
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.animateColorAsState

private val FILTERS = listOf(
    "All" to intArrayOf(),
    "Bus" to intArrayOf(3, 11, 715, 8),
    "Light rail" to intArrayOf(0, 1, 12),
    "Israel Railways" to intArrayOf(2),
    "Carmelit / Rakavlit" to intArrayOf(7, 5, 6),
    "Shuttle" to intArrayOf(711),
)

private fun filterLabel(label: String): String = when (label) {
    "Bus" -> T("Bus", "אוטובוס")
    "Light rail" -> T("Light rail", "רכבת קלה")
    "Israel Railways" -> T("Israel Railways", "רכבת ישראל")
    "Carmelit / Rakavlit" -> T("Carmelit / Rakavlit", "כרמלית / רכבלית")
    "Shuttle" -> T("Shuttle", "שאטל")
    else -> T("All", "הכול")
}

@Composable
fun LinesScreen(model: KavModel) {
    WithTimetable(model, { LinesHeader() }) { net -> LinesBody(model, net) }
}

@Composable
private fun LinesHeader() = KavPart("lines.header", Unit, { org.json.JSONObject() }) { ScreenHeader(T("Lines", "קווים")) }

@Composable
private fun LinesBody(model: KavModel, net: Net) {
    // A provider's line stays open only while it's still the timetable picked.
    val line = model.scheduleLine?.takeIf { model.scheduleSource == Schedules.source }
    androidx.activity.compose.BackHandler(model.lineRoute >= 0 || line != null || model.returnsTo(uk.noammm.kav.Tab.Lines)) { model.backFromLine() }
    val list = remember(net) { lineListFor(net) }
    androidx.compose.animation.AnimatedContent(
        targetState = Triple(model.lineRoute, line, Schedules.source),
        modifier = Modifier.fillMaxSize(),
        transitionSpec = { if (targetState.first >= 0 || targetState.second != null) forward() else backward() },
        label = "line",
    ) { (route, open, source) ->
        VeilMaps()
        when {
            open != null -> ScheduleLineDetail(model, net, open) { model.backFromLine() }
            route >= 0 -> TimetableLineDetail(model, net, route) { model.backFromLine() }
            source.timetable != null -> ScheduleLineList(model, net, list)
            else -> LineList(model, net, list)
        }
    }
}

// Kept across tab switches, and filled as soon as the timetable loads, so Recent is there the moment Lines opens.
private var kept: Pair<Net, LineListState>? = null

private fun lineListFor(net: Net): LineListState =
    kept?.takeIf { it.first === net }?.second ?: LineListState().also { kept = net to it }

suspend fun warmLines(ctx: android.content.Context, net: Net, here: Pair<Double, Double>?) {
    // First the list Lines opens on, the provider's when it's the timetable picked.
    warmSchedule(ctx, net, here)
    val list = lineListFor(net)
    if (list.leadReady) return
    withContext(Dispatchers.Default) {
        val ends = lineEndpoints(net)
        val sections = foldLines(net, "", FILTERS[0].second, ends)
        twinsFor(net, ends)
        val lead = leadSections(ctx, net, here, ends)
        withContext(Dispatchers.Main) {
            list.endpoints = ends; list.sections = sections; list.lead = lead; list.leadReady = true
        }
    }
}

// The provider's list as well, from its copy on the phone, so Lines opens with it whole. Opening the tab still asks the
// provider when the copy is due.
private suspend fun warmSchedule(ctx: android.content.Context, net: Net, here: Pair<Double, Double>?) {
    val source = Schedules.source
    if (source.timetable == null) return
    val state = scheduleListFor(source)
    if (state.lines != null) return
    val lines = withContext(Dispatchers.IO) { runCatching { Schedules.keptLines(ctx, source) }.getOrNull() } ?: return
    val types = FILTERS[0].second
    val saved = uk.noammm.kav.Prefs.savedLines(ctx)
    val sections = withContext(Dispatchers.Default) { foldSchedule(lines, "", types) }
    val lead = withContext(Dispatchers.Default) { scheduleLead(ctx, net, here, lines) }
    if (state.lines != null || Schedules.source != source) return
    state.lines = lines
    state.sections = sections; state.sectionsFor = state.sectionsKey(lines, "", types)
    state.lead = lead; state.leadFor = state.leadKey(lines, here, "", types, saved); state.leadReady = true
}

// Kept while a line is open, so coming back lands where the list was.
private class LineListState {
    var types by mutableStateOf(FILTERS[0].second)
    val scroll = LazyListState()
    var scrolled by mutableStateOf(false)
    var sections by mutableStateOf(emptyList<Pair<String, List<LineRow>>>())
    var endpoints by mutableStateOf(emptyMap<Int, Pair<Int, Int>>())
    var lead by mutableStateOf(emptyList<Pair<String, List<LineRow>>>())
    var leadReady by mutableStateOf(false)
}

// note: why these are the week's lines, when the timetable's provider couldn't be asked.
@Composable
private fun LineList(model: KavModel, net: Net, list: LineListState, note: String? = null) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var q by model::lineQuery
    var types by list::types
    val listState = list.scroll
    var sections by list::sections
    var endpoints by list::endpoints
    LaunchedEffect(net) {
        if (endpoints.isEmpty()) endpoints = withContext(Dispatchers.Default) { lineEndpoints(net).also { twinsFor(net, it) } }
    }
    LaunchedEffect(net, q, types, endpoints) {
        sections = withContext(Dispatchers.Default) { foldLines(net, q, types, endpoints) }
    }
    val twins = remember(net, endpoints) { twinsFor(net, endpoints) }
    var lead by list::lead
    LaunchedEffect(Unit) {
        if (model.here == null && uk.noammm.kav.hasLocationPermission(ctx)) {
            uk.noammm.kav.requestLocationOnce(ctx) { model.locate(it.first, it.second) }
        }
    }
    // T.lang: the sections' names (Saved, Recent, Nearest to you) are words, so they're made again in a new language.
    LaunchedEffect(net, endpoints, model.here, q, types, model.savedLines, T.lang) {
        val here = model.here
        lead = if (q.isNotBlank()) {
            if (here == null) emptyList()
            else withContext(Dispatchers.Default) {
                val rows = foldRoutes(net, nearestMatches(net, q, types, here), endpoints, namesakeEnds(net, endpoints)).take(NEAREST_SHOWN)
                if (rows.isEmpty()) emptyList() else listOf(T("Nearest to you", "הקרובים אליכם") to rows)
            }
        } else if (types.isNotEmpty()) emptyList()
        else withContext(Dispatchers.Default) { leadSections(ctx, net, here, endpoints) }
        list.leadReady = true
    }
    // The full list waits for Recent and Nearby, so it doesn't flash up first and then get pushed down.
    val listReady = list.leadReady || q.isNotBlank() || types.isNotEmpty()

    Column(Modifier.fillMaxSize()) {
        LinesHeader()
        var scrolled by list::scrolled
        LaunchedEffect(listState) {
            snapshotFlow { listState.isScrollInProgress }.collect { if (it) scrolled = true }
        }
        LaunchedEffect(lead) { if (lead.isNotEmpty() && !scrolled) listState.scrollToItem(0) }
        Box(Modifier.fillMaxSize()) {
        val riding = rememberRideNow(model, net)
        LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(
            start = K.gap4, end = K.gap4, bottom = LocalBottomBarInset.current + K.gap4,
        )) {
            if (note != null) item(key = "note") { NoteCard(note, Modifier.animateItem().padding(bottom = K.gap3)) }
            item(key = "search") { LineSearch(q, { q = it }, types) { types = it } }
            // Under the search, where the list's sections start: above it, a row that comes once the list is up would be
            // over the top of the screen, the list keeping the search where it was.
            if (riding != null) item(key = "riding") {
                Box(Modifier.animateItem()) {
                    RideNowSection {
                        val row = remember(riding, endpoints) { rideRow(net, riding.route, endpoints) }
                        KavPart("lines.row", row.route, { lineRowArgs(net, row) }) {
                            LineRowCard(model, net, row, true, true, twins) { openRideNow(model, net, riding) }
                        }
                    }
                }
            }
            lead.forEach { (label, rows) ->
                item(key = "lead-$label") { Box(Modifier.animateItem()) { SectionLabel(label) } }
                itemsIndexed(rows, key = { _, it -> "lead-$label-${it.route}" }) { i, row -> Box(Modifier.animateItem()) { KavPart("lines.row", row.route, { lineRowArgs(net, row) }) { LineRowCard(model, net, row, i == 0, i == rows.lastIndex, twins) } } }
            }
            if (listReady) sections.forEach { (operator, rows) ->
                if (operator.isNotBlank()) item(key = "op-$operator") {
                    Box(Modifier.animateItem()) { SectionLabel(operatorLabel(operator)) }
                }
                itemsIndexed(rows, key = { _, it -> it.route }) { i, row -> Box(Modifier.animateItem()) { KavPart("lines.row", row.route, { lineRowArgs(net, row) }) { LineRowCard(model, net, row, i == 0, i == rows.lastIndex, twins) } } }
            }
        }
        ScrollEdge(listState.canScrollBackward)
        }
    }
}

// The search card and the mode chips over a list of lines.
@Composable
private fun LineSearch(q: String, onQ: (String) -> Unit, types: IntArray, onTypes: (IntArray) -> Unit) {
    Column {
        // The same field as the Stops tab's search.
        KavPart("lines.search", q, { org.json.JSONObject().put("query", q) }) {
            KavField(q, onQ, T("Line number or name", "מספר או שם קו"), Modifier.fillMaxWidth(), search = true, floating = true)
        }
        Spacer(Modifier.height(K.gap2))
        KavPart("lines.filters", types, { org.json.JSONObject().put("modes", org.json.JSONArray(types.toList())) }) {
            Row(
                Modifier
                    .bleed(K.gap4)
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = K.gap4),
                horizontalArrangement = Arrangement.spacedBy(K.gap2),
            ) {
                FILTERS.forEach { (label, t) -> Chip(filterLabel(label), types === t) { onTypes(t) } }
            }
        }
        Spacer(Modifier.height(K.gap3))
    }
}

private fun Modifier.bleed(by: androidx.compose.ui.unit.Dp): Modifier = layout { measurable, constraints ->
    val side = by.roundToPx()
    val placeable = measurable.measure(
        constraints.copy(minWidth = constraints.minWidth + 2 * side, maxWidth = constraints.maxWidth + 2 * side),
    )
    layout(constraints.maxWidth, placeable.height) { placeable.place(-side, 0) }
}

@Composable
private fun SectionLabel(label: String) = SectionHeader(label)

@Composable
private fun LineRowCard(
    model: KavModel, net: Net, row: LineRow, first: Boolean, last: Boolean, twins: Map<String, Boolean>,
    // In place of opening the line at its start: the ride pinned on top opens it where the rider is.
    onClick: (() -> Unit)? = null,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .groupItem(first, last)
            .clickable(role = Role.Button) {
                if (onClick != null) onClick()
                else if (!lineTaken(model, model.net?.rShort?.getOrNull(row.route), -1)) model.lineRoute = row.route
            }
            .padding(horizontal = K.gap4, vertical = K.gap3),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(K.gap3),
    ) {
        LineIdentity(net.rType[row.route], net.rShort[row.route], busOperator(net.rType[row.route], -1) { Operators.of(net, row.route) })
        LineSpan(net, row, twins, Modifier.weight(1f))
        RowChevron()
    }
}

// The line the rider is on now, in a trip Kav follows (Start on a trip's page): pinned at the top of Lines while on
// board, so all its stops are a tap away, to see (or tell someone) whether it goes to a certain place. Shown from the
// Ride step until the rider gets off; not while walking to it or waiting for it.
private class RideNow(val route: Int, val ride: Transit.Leg, val res: Transit.Resolved, val boardStop: Int)

@Composable
private fun rememberRideNow(model: KavModel, net: Net): RideNow? {
    val journey = model.activeJourney
    val step = model.journeyStep
    return produceState<RideNow?>(null, net, journey, step) {
        // Set only once worked out, so the row doesn't blink out each time Kav refreshes the trip's live times.
        val j = journey ?: run { value = null; return@produceState }
        value = withContext(Dispatchers.Default) {
            val s = j.steps().getOrNull(step) as? Step.Ride ?: return@withContext null
            // The line the rider chose at the stop, when another than the planned one came first.
            val ride = boardingChoice(s.ride, s.wait, j.chosen[s.legIndex] ?: 0).first
            rideRoute(net, j.resolved, ride)
        }
    }.value
}

// The timetable route with the ride's number that leaves its boarding stop, matched by the stop's public code, as a
// trip's page opens a ride's line (TripDetail's openLine). null for a ride the timetable doesn't have.
private fun rideRoute(net: Net, res: Transit.Resolved, ride: Transit.Leg): RideNow? {
    val code = res.stop(ride.fromStop)?.ministryCode() ?: return null
    val number = ride.shortName.ifBlank { res.line(ride.lineId)?.number.orEmpty() }
    val stop = net.code.indexOfFirst { it == code }.takeIf { it >= 0 } ?: return null
    val route = (net.dStart[stop] until net.dStart[stop + 1]).asSequence()
        .map { net.tripRoute[net.tripOf(net.dConn[it])] }
        .firstOrNull { net.rShort[it] == number } ?: return null
    return RideNow(route, ride, res, stop)
}

// The stop of the ride the rider is at or nearest now, by the phone's location, so the line opens there; the stop
// where they got on when there's no location yet.
private fun rideStopNow(net: Net, now: RideNow, fix: Fix?): Int {
    if (fix == null) return now.boardStop
    val along = (listOf(now.ride.fromStop) + now.ride.stops + listOf(now.ride.toStop)).distinct()
    val nearest = along.mapNotNull { id ->
        val s = now.res.stop(id) ?: return@mapNotNull null
        val p = s.point ?: return@mapNotNull null
        s to metres(fix.lat, fix.lon, p.first, p.second)
    }.minByOrNull { it.second }?.first ?: return now.boardStop
    val code = nearest.ministryCode() ?: return now.boardStop
    return net.code.indexOfFirst { it == code }.takeIf { it >= 0 } ?: now.boardStop
}

// The line ridden, as the list's own rows show it: its ends, folded with its other way as the list folds it.
private fun rideRow(net: Net, route: Int, ends: Map<Int, Pair<Int, Int>>): LineRow =
    foldRoutes(net, listOf(route), ends, namesakeEnds(net, ends)).firstOrNull() ?: LineRow(route, -1, -1, false)

private fun openRideNow(model: KavModel, net: Net, now: RideNow) =
    openTimetableLine(model, now.route, rideStopNow(net, now, model.fix))

// "Your ride", over the line's row.
@Composable
private fun RideNowSection(row: @Composable () -> Unit) {
    Column {
        SectionLabel(T("Your ride", "הנסיעה שלכם"))
        row()
    }
}

// The chevron at the end of a row that opens something.
@Composable
private fun RowChevron() = Icon(
    Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = K.textTertiary, modifier = Modifier.size(20.dp),
)

internal fun lineEndpoints(net: Net): Map<Int, Pair<Int, Int>> {
    val longest = IntArray(net.nRoutes) { -1 }
    for (t in net.tripRoute.indices) {
        val route = net.tripRoute[t]
        val previous = longest[route]
        if (previous < 0 || net.tripStart[t + 1] - net.tripStart[t] >
            net.tripStart[previous + 1] - net.tripStart[previous]) longest[route] = t
    }
    return buildMap {
        longest.forEachIndexed { route, t ->
            if (t >= 0 && net.tripStart[t + 1] > net.tripStart[t])
                put(route, net.stStop[net.tripStart[t]] to net.stStop[net.tripStart[t + 1] - 1])
        }
    }
}

private data class LineRow(val route: Int, val a: Int, val b: Int, val both: Boolean, val routes: List<Int> = listOf(route))

// What a line's row in the Lines tab is told (lines.row): its number, operator, mode and ends, as its row names them.
private fun lineRowArgs(net: Net, row: LineRow): org.json.JSONObject = org.json.JSONObject().put("number", net.rShort[row.route])
    .put("operator", net.agencyOf(row.route)).put("mode", net.rType[row.route]).put("from", shownEnd(net, row.a)).put("to", shownEnd(net, row.b))

private fun scheduleLineArgs(l: Schedules.Line): org.json.JSONObject = org.json.JSONObject().put("number", l.number)
    .put("operator", l.operator).put("mode", l.type).put("from", l.from).put("to", l.to)

private fun terminusName(net: Net, stop: Int): String = net.name[stop].substringBefore('/').trim()

// An end's name as lines group and pair by it (issue #138): the dashes and spaces the ministry writes one way here
// and another there ("ת. רכבת תל אביב - סבידור" beside "ת. רכבת תל אביב- סבידור") set straight, so one line's two
// directions don't split into two one-way rows over a space.
private val END_DASHES = Regex("[\u2010-\u2015\u05BE]")
private val END_SPACED_DASH = Regex("\\s*-\\s*")
private val END_SPACES = Regex("\\s+")
private fun terminusKey(net: Net, stop: Int): String = net.name[stop].substringBefore('/')
    .replace(END_DASHES, "-").replace(END_SPACED_DASH, "-").replace(END_SPACES, " ").trim()

// A directed way of a line: its two ends, first then last, as grouping names.
private fun wayKey(net: Net, e: Pair<Int, Int>): Pair<String, String> = terminusKey(net, e.first) to terminusKey(net, e.second)

// Each route's stops this week, worked out once (stopSetsKept), for pairing a line's rows by the ground they cover:
// two rows of one line whose stops mostly overlap are its two directions, however differently their ends are named.
@Volatile private var stopSetsKept: Pair<Net, Array<HashSet<Int>?>>? = null
private fun stopSetsFor(net: Net): Array<HashSet<Int>?> {
    stopSetsKept?.takeIf { it.first === net }?.let { return it.second }
    val sets = arrayOfNulls<HashSet<Int>>(net.nRoutes)
    for (t in net.tripRoute.indices) {
        val r = net.tripRoute[t]
        val s = sets[r] ?: HashSet<Int>().also { sets[r] = it }
        for (i in net.tripStart[t] until net.tripStart[t + 1]) s.add(net.stStop[i])
    }
    stopSetsKept = net to sets
    return sets
}

// Two bus rows of a line share this much of their stops when they're its two directions (against the ministry's own
// line ids and directions on the week's timetable: no two lines it keeps apart come this close).
private const val WAY_OVERLAP = 0.3

// Whether two routes are the same line: their operator, kind and number.
private fun sameLine(net: Net, a: Int, b: Int) = net.rShort[a] == net.rShort[b] && net.rType[a] == net.rType[b] &&
    net.rAgency.getOrElse(a) { -1 } == net.rAgency.getOrElse(b) { -1 }

// A line's end as its row shows it, up to any "/": in English by the whole stop's translation first, as the part before
// "/" seldom has one of its own.
internal fun shownEnd(net: Net, stop: Int): String =
    net.nameEn.getOrNull(stop)?.takeIf { StopNames.english && it.isNotEmpty() }?.substringBefore('/')?.trim()
        ?: net.shown(terminusName(net, stop))

// The same for a provider's line, whose ends are the ministry's names. A mark after one (a ✈ on trains to the
// airport) stays after the name as shown.
internal fun providerEnd(name: String): String {
    val core = name.trim().trimEnd { it.isWhitespace() || it.category == CharCategory.OTHER_SYMBOL || it == '\uFE0E' || it == '\uFE0F' }
    val mark = name.trim().substring(core.length).trim()
    val shown = shownName(core).takeIf { it != core }?.substringBefore('/')?.trim() ?: shownName(core.substringBefore('/').trim())
    return if (mark.isEmpty()) shown else "$shown $mark"
}

internal fun lineKey(net: Net, r: Int) =
    "${net.rAgency.getOrElse(r) { -1 }}|${net.rType[r]}|${net.rShort[r]}|${net.rLong[r]}"

private fun namesakeEnds(net: Net, ends: Map<Int, Pair<Int, Int>>): Map<String, Pair<Int, Int>> {
    val byName = HashMap<String, Pair<Int, Int>>(ends.size * 2)
    for ((r, e) in ends) byName.putIfAbsent(lineKey(net, r), e)
    return byName
}

// The row of the list a route goes in: its operator, kind and number, and its two ends either way round.
private fun foldKey(net: Net, r: Int, e: Pair<Int, Int>?): String = if (e == null) "lone-$r" else {
    val a = terminusKey(net, e.first); val b = terminusKey(net, e.second)
    val (lo, hi) = if (a <= b) a to b else b to a
    "${net.rAgency.getOrElse(r) { -1 }}|${net.rType[r]}|${net.rShort[r]}|$lo $hi"
}

// Whether a way has the same two ends as one of the line's ways, either way round.
internal fun sameEnds(ways: Collection<Pair<String, String>>, way: Pair<String, String>): Boolean =
    ways.any { (a, b) -> (a == way.first && b == way.second) || (a == way.second && b == way.first) }

// The ways of the line a route is, as its row in the list stands for them (an A ↔ B row is both): one route a way, the
// route itself for its own, each with its button's words. Fewer than two: nothing to switch between.
internal fun weekWays(net: Net, route: Int, ends: Map<Int, Pair<Int, Int>>): List<Pair<Int, String>> {
    val byName = namesakeEnds(net, ends)
    fun endsOf(r: Int) = ends[r] ?: byName[lineKey(net, r)]
    val row = foldRoutes(net, (0 until net.nRoutes).filter { sameLine(net, it, route) }, ends, byName)
        .firstOrNull { route in it.routes } ?: return emptyList()
    // The ministry sometimes codes one line's two directions under numbers that differ by a letter ("30" one way, "30א"
    // the other): same operator and mode, same number bar the letter, and the very same two ends (a shared end alone is not
    // enough: lines of different cities can start at one station).
    val base = net.rShort[route].trimEnd { it in '\u05d0'..'\u05ea' }
    val myWays = row.routes.mapNotNull { r -> endsOf(r)?.let { wayKey(net, it) } }
    // Sababus uses the whole color as its number. Its return bus can start at a different stop.
    val kin = if (net.agencyOf(route) == "סבבוס") (0 until net.nRoutes).filter { sameLine(net, it, route) }
    else if (base.isEmpty() || net.rType[route] != 3) emptyList() else (0 until net.nRoutes).filter { r ->
        net.rShort[r] != net.rShort[route] && net.rType[r] == net.rType[route] && net.rShort[r].trimEnd { it in '\u05d0'..'\u05ea' } == base &&
            net.rAgency.getOrElse(r) { -1 } == net.rAgency.getOrElse(route) { -1 } &&
            endsOf(r)?.let { sameEnds(myWays, wayKey(net, it)) } == true
    }
    val byWay = LinkedHashMap<Pair<String, String>, Pair<Int, Pair<Int, Int>>>()
    for (r in listOf(route) + row.routes + kin) {
        val e = endsOf(r) ?: continue
        byWay.putIfAbsent(wayKey(net, e), r to e)
    }
    if (byWay.size < 2) return emptyList()
    val chips = byWay.values.map { (r, e) -> Triple(r, e, T("To ⁨${shownEnd(net, e.second)}⁩", "אל ⁨${shownEnd(net, e.second)}⁩")) }
    val repeated = chips.groupingBy { it.third }.eachCount().filter { it.value > 1 }.keys
    // Two ways ending at the same place (a variant setting out mid-line) say where they're from, so their buttons differ.
    return chips.map { (r, e, label) ->
        r to if (label in repeated) T(
            "From ⁨${shownEnd(net, e.first)}⁩ to ⁨${shownEnd(net, e.second)}⁩",
            "מ⁨${shownEnd(net, e.first)}⁩ אל ⁨${shownEnd(net, e.second)}⁩",
        ) else label
    }
}

// The routes a line's page shows its way through: its own and its variants', the other routes the timetable keeps for
// the same way of the same line, so a line whose evening or Saturday buses run on another route of the timetable still
// shows them (issue #138). The other direction's routes stay out: the page's buttons switch to them.
private fun wayRoutes(
    net: Net, route: Int, ends: Map<Int, Pair<Int, Int>>, byName: Map<String, Pair<Int, Int>>,
): Set<Int> {
    fun endsOf(r: Int) = ends[r] ?: byName[lineKey(net, r)]
    val way = endsOf(route)?.let { wayKey(net, it) } ?: return setOf(route)
    val row = foldRoutes(net, (0 until net.nRoutes).filter { sameLine(net, it, route) }, ends, byName)
        .firstOrNull { route in it.routes } ?: return setOf(route)
    return row.routes.filterTo(HashSet()) { r -> endsOf(r)?.let { wayKey(net, it) == way } == true }
        .ifEmpty { setOf(route) }
}

private fun foldRoutes(
    net: Net, routes: Iterable<Int>, ends: Map<Int, Pair<Int, Int>>,
    byName: Map<String, Pair<Int, Int>>,
): Collection<LineRow> {
    // The routes by their line, then by their way's unordered ends, in the order they come.
    val lines = LinkedHashMap<String, MutableList<Pair<Int, Pair<Int, Int>?>>>()
    for (r in routes) {
        val e = ends[r] ?: byName[lineKey(net, r)]
        if (e == null && ends.isNotEmpty()) continue
        lines.getOrPut("${net.rAgency.getOrElse(r) { -1 }}|${net.rType[r]}|${net.rShort[r]}") { mutableListOf() }.add(r to e)
    }
    val sets by lazy { stopSetsFor(net) }
    val out = ArrayList<LineRow>()
    for ((_, rs) in lines) {
        val ways = LinkedHashMap<String, MutableList<Pair<Int, Pair<Int, Int>?>>>()
        for ((r, e) in rs) ways.getOrPut(foldKey(net, r, e)) { mutableListOf() }.add(r to e)
        // Join the ways whose stops mostly overlap: a bus line's two directions, whatever its ends are named, and a
        // variant reaching a little past another. Trains share their stops across the network, so only buses join.
        val keys = ways.keys.toList()
        val parent = IntArray(keys.size) { it }
        fun find(i: Int): Int { var x = i; while (parent[x] != x) { parent[x] = parent[parent[x]]; x = parent[x] }; return x }
        val wayStops = HashMap<Int, HashSet<Int>>()
        fun stopsOf(i: Int): HashSet<Int> = wayStops.getOrPut(i) {
            val s = HashSet<Int>()
            for ((r, _) in ways.getValue(keys[i])) sets[r]?.let { s.addAll(it) }
            s
        }
        if (rs.any { net.rType[it.first] == 3 }) for (i in keys.indices) for (j in i + 1 until keys.size) {
            if (find(i) == find(j)) continue
            val a = stopsOf(i); val b = stopsOf(j)
            if (a.isEmpty() || b.isEmpty()) continue
            val shared = a.count { it in b }
            if (shared.toDouble() / (a.size + b.size - shared) >= WAY_OVERLAP) parent[find(j)] = find(i)
        }
        val merged = LinkedHashMap<Int, MutableList<Pair<Int, Pair<Int, Int>?>>>()
        for (i in keys.indices) merged.getOrPut(find(i)) { mutableListOf() }.addAll(ways.getValue(keys[i]))
        for ((_, members) in merged) {
            val (r0, e0) = members[0]
            val directed = members.mapNotNullTo(HashSet()) { (_, e) -> e?.let { wayKey(net, it) } }
            val both = directed.any { (a, b) -> directed.contains(b to a) }
            out.add(LineRow(r0, e0?.first ?: -1, e0?.second ?: -1, both, members.map { it.first }))
        }
    }
    return out
}

// Rows of one line (its operator, kind and number) that would show the same start or the same end though the stops
// differ, and the ends that tell them apart, by line, end name and town: true for an end of that name in another town
// too, shown with its town; false for another stop of that name in the same town, shown with its whole name. Rows out
// of, or into, the very same stop already differ at their other end and stay as they are, as do loops.
internal fun twinEnds(net: Net, ends: Map<Int, Pair<Int, Int>>): Map<String, Boolean> {
    if (ends.isEmpty()) return emptyMap()
    val out = HashMap<String, Boolean>()
    val rows = foldRoutes(net, 0 until net.nRoutes, ends, namesakeEnds(net, ends))
        .filter { it.a >= 0 && terminusName(net, it.a) != terminusName(net, it.b) }
    for ((line, rs) in rows.groupBy { twinLine(net, it.route) }) {
        if (rs.size < 2) continue
        fun mark(s: Int, town: Boolean) { val k = twinKey(net, line, s); out[k] = town || out[k] == true }
        for (i in rs.indices) for (j in i + 1 until rs.size) for (start in listOf(true, false)) {
            val (r1, r2) = rs[i] to rs[j]
            val s1 = if (start) r1.a else r1.b; val s2 = if (start) r2.a else r2.b
            if (terminusName(net, s1) != terminusName(net, s2)) continue
            if (net.name[s1] == net.name[s2] && net.cityOf[s1] == net.cityOf[s2]) continue
            val town = net.cityOf[s1] != net.cityOf[s2]
            mark(s1, town); mark(s2, town)
        }
    }
    return out
}

internal fun twinLine(net: Net, r: Int) = "${net.rAgency.getOrElse(r) { -1 }}|${net.rType[r]}|${net.rShort[r]}"
internal fun twinKey(net: Net, line: String, s: Int) = "$line|${terminusName(net, s)}|${net.cityOf[s]}"

// Kept with the ends they're from, worked out off the main thread before the list shows them.
@Volatile private var twinsKept: Pair<Map<Int, Pair<Int, Int>>, Map<String, Boolean>>? = null

private fun twinsFor(net: Net, ends: Map<Int, Pair<Int, Int>>): Map<String, Boolean> =
    twinsKept?.takeIf { it.first === ends }?.second ?: twinEnds(net, ends).also { twinsKept = ends to it }

private fun foldLines(
    net: Net, q: String, types: IntArray, ends: Map<Int, Pair<Int, Int>>,
): List<Pair<String, List<LineRow>>> {
    val rows = foldRoutes(net, net.searchRoutes(q, types).asIterable(), ends, namesakeEnds(net, ends))
    return rows.groupBy { net.agencyOf(it.route) }.mapValues { (_, rs) ->
        rs.sortedWith(compareBy(
            { net.rShort[it.route].toIntOrNull() ?: Int.MAX_VALUE },
            { net.rShort[it.route] },
            { if (it.a >= 0) terminusName(net, it.a) else "" },
        ))
    }.toList()
}

// A search's lines nearest the rider, by their nearest stop: the ones numbered exactly as searched when there are any
// (27, not 270), so the 27 that stops near you is first, not wherever its operator's list puts it.
private fun nearestMatches(net: Net, q: String, types: IntArray, here: Pair<Double, Double>): List<Int> {
    val found = net.searchRoutes(q, types)
    val number = q.trim().lowercase().split(Regex("\\s+")).firstOrNull { t -> t.any(Char::isDigit) }
    val exact = found.filter { net.rShort[it].lowercase() == number }
    val wanted = (exact.ifEmpty { found.toList() }).toHashSet()
    if (wanted.isEmpty()) return emptyList()
    val near = HashMap<Int, Double>()
    // One trip a route is enough to place it: its ways and variants share their stops near the rider.
    for (t in net.tripRoute.indices) {
        val r = net.tripRoute[t]
        if (r !in wanted || r in near) continue
        var best = Double.MAX_VALUE
        for (i in net.tripStart[t] until net.tripStart[t + 1]) {
            val st = net.stStop[i]
            best = minOf(best, metres(here.first, here.second, net.lat[st], net.lon[st]))
        }
        near[r] = best
    }
    return near.entries.sortedBy { it.value }.map { it.key }
}

private const val NEAREST_SHOWN = 3

// The routes calling at the stops near a rider (near, nearest first), each by the nearest of them one of its trips calls
// at, nearest first. Not by a stop where the trip only lets riders off: the line isn't near for a rider there.
internal fun nearRoutes(net: Net, near: List<Int>): List<Int> {
    if (near.isEmpty()) return emptyList()
    val rank = HashMap<Int, Int>(near.size * 2)
    near.forEachIndexed { i, s -> rank[s] = i }
    val best = HashMap<Int, Int>()
    for (t in net.tripRoute.indices) {
        val route = net.tripRoute[t]
        for (i in net.tripStart[t] until net.tripStart[t + 1]) {
            val o = rank[net.stStop[i]] ?: continue
            if (!net.takesOn(i)) continue
            val held = best[route]
            if (held == null || o < held) best[route] = o
        }
    }
    return best.entries.sortedBy { it.value }.map { it.key }
}

private fun leadSections(
    ctx: android.content.Context, net: Net, here: Pair<Double, Double>?,
    ends: Map<Int, Pair<Int, Int>>,
): List<Pair<String, List<LineRow>>> {
    if (ends.isEmpty()) return emptyList()
    val byName = namesakeEnds(net, ends)
    val out = ArrayList<Pair<String, List<LineRow>>>()

    // Lines by their keys, in the keys' order.
    fun keyed(keys: List<String>): List<LineRow> {
        val slot = HashMap<String, Int>()
        keys.forEachIndexed { i, k -> slot.putIfAbsent(k, i) }
        val routes = arrayOfNulls<Int>(keys.size)
        for (r in 0 until net.nRoutes) {
            val i = slot[lineKey(net, r)] ?: continue
            if (routes[i] == null) routes[i] = r
        }
        return foldRoutes(net, routes.filterNotNull(), ends, byName).toList()
    }
    // Saved from a line's page.
    val saved = keyed(uk.noammm.kav.Prefs.savedLines(ctx))
    if (saved.isNotEmpty()) out.add(T("Saved", "שמורים") to saved)
    val recent = keyed(uk.noammm.kav.Prefs.recentLines(ctx))
    if (recent.isNotEmpty()) out.add(T("Recent", "אחרונים") to recent)

    if (here != null) {
        val near = net.nearestStops(here.first, here.second, k = 20, radius = 900.0)
        if (near.isNotEmpty()) {
            val rows = foldRoutes(net, nearRoutes(net, near.map { it.first }), ends, byName).take(10)
            if (rows.isNotEmpty()) out.add(T("Nearby", "בקרבת מקום") to rows)
        }
    }
    return out
}

private fun operatorLabel(name: String): String = when (name) {
    "סבבוס" -> T("Sababus", "סבבוס")
    "רכבת ישראל" -> T("Israel Railways", "רכבת ישראל")
    "כרמלית" -> T("Carmelit", "כרמלית")
    "כבל אקספרס" -> T("Rakavlit (Cable Express)", "רכבלית (כבל אקספרס)")
    "דן נתיבים בעמ" -> T("Dan Nativim", "דן נתיבים")
    else -> name
}

// A line row's ends as pieces that wrap only between them: the start, then the arrow with the end, so a name that doesn't
// fit beside the other moves to the next line whole instead of breaking in the middle. Each name is isolated, so its own
// language orders its words; the pieces follow the layout, start first, whatever language the names are in.
internal fun lineSpanPieces(a: String, b: String, both: Boolean): List<String> =
    if (a == b) listOf("\u2068$a\u2069")
    else listOf("\u2068$a\u2069", (if (both) "↔" else T("→", "←")) + "\u00A0\u2068$b\u2069")

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LineSpan(net: Net, row: LineRow, twins: Map<String, Boolean>, modifier: Modifier = Modifier) {
    if (row.a < 0) {
        Text(T("Route stops", "תחנות המסלול"), style = K.type.body, color = K.muted, modifier = modifier)
        return
    }
    val line = twinLine(net, row.route)
    // An end that would read the same as another row's of the line: with its town, or as its whole name (twinEnds).
    fun end(s: Int): String = when (twins[twinKey(net, line, s)]) {
        true -> net.cityName(s).takeIf { it.isNotBlank() }?.let { "${shownEnd(net, s)} · $it" } ?: net.stopName(s)
        false -> net.stopName(s)
        null -> shownEnd(net, s)
    }
    val (a, b) = if (shownEnd(net, row.a) == shownEnd(net, row.b)) shownEnd(net, row.a).let { it to it } else end(row.a) to end(row.b)
    // A row told apart by a longer end has a line more, so the longer end isn't cut off.
    val longer = a != shownEnd(net, row.a) || b != shownEnd(net, row.b)
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(K.gap1)) {
        for (piece in lineSpanPieces(a, b, row.both)) {
            Text(piece, style = K.type.bodyStrong, maxLines = if (longer) 3 else 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

// A line as the stop boards show it: its plate, with the mode's mark and the number, at least as wide as a three-digit
// line's so a list lines up, and a longer number as wide as it needs.
@Composable
private fun LineIdentity(rt: Int, number: String, operator: Color? = null) {
    val density = LocalDensity.current
    val fonts = androidx.compose.ui.platform.LocalFontFamilyResolver.current
    val direction = androidx.compose.ui.platform.LocalLayoutDirection.current
    val plateWidth = remember(density, fonts, direction) { threeDigitPlate(density, fonts, direction) }
    LinePlateBadge(number.ifBlank { null }, modeOf(rt), linePlate(rt, -1) { operator }, Modifier.widthIn(min = plateWidth))
}

// The same for every row, so it's measured once rather than for each row as it scrolls into view.
private var threeDigits: Pair<List<Any>, androidx.compose.ui.unit.Dp>? = null

private fun threeDigitPlate(
    density: androidx.compose.ui.unit.Density, fonts: androidx.compose.ui.text.font.FontFamily.Resolver,
    direction: androidx.compose.ui.unit.LayoutDirection,
): androidx.compose.ui.unit.Dp {
    val style = K.type.bodyStrong.tabular.copy(fontWeight = FontWeight.Medium)
    val key = listOf(density, fonts, direction, style)
    threeDigits?.takeIf { it.first == key }?.let { return it.second }
    val width = with(density) {
        linePlateWidth(androidx.compose.ui.text.TextMeasurer(fonts, density, direction, 1).measure("888", style).size.width.toDp())
    }
    threeDigits = key to width
    return width
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LineAtStop(
    net: Net, routes: Set<Int>, stop: Int, last: Boolean, only: Int = 0, getOff: (() -> Unit)? = null,
    late: Pair<KavLive.Lateness, Set<Int>>? = null, onBoard: () -> Unit,
) {
    // Counted by the clock now, every second, as the stop's board and the trip page are.
    val now = rememberClockSec()
    // The schedule is the day's the rider picks: today's, or any of the six days after it, which the timetable has.
    // Before 01:00 (DAY_STARTS) today's is still the night before's, its clock past 24:00.
    val night = now < DAY_STARTS
    val today = remember(night) { (java.util.Calendar.getInstance(ISRAEL).get(java.util.Calendar.DAY_OF_WEEK) - 1 + if (night) 6 else 0) % 7 }
    val shownNow = if (night) now + 86_400 else now
    var day by remember(routes, stop) { mutableIntStateOf(0) }
    val week = remember(routes, stop, today) {
        if (last) emptyList()
        else (0 until 7).map { d -> routes.flatMap { net.lineTimesAt(stop, it, (today + d) % 7) }.distinct().sorted() }
    }
    val train = routes.any { net.rType[it] == 2 }
    var all by remember(routes, stop) { mutableStateOf(false) }
    // The stop board's own rows of the line, live where they are, so both give a bus the same time. None where the line
    // takes no one on: the stop's row says so, and its card has no times to give.
    val noBoarding = only and Net.NO_BOARDING != 0
    val (live, shownAt) = rememberStopLive(net, if (last || noBoarding) -1 else stop)
    val next = remember(routes, stop, live, shownAt, last) {
        if (last) emptyList()
        else lineNext(net, stop, routes, shownAt, live, java.util.Calendar.getInstance(ISRAEL).get(java.util.Calendar.DAY_OF_WEEK) - 1)
    }
    Column(
        Modifier.fillMaxWidth().padding(start = K.gap3 + 18.dp + K.gap3, end = K.gap3, bottom = K.gap3),
        verticalArrangement = Arrangement.spacedBy(K.gap2),
    ) {
        when {
            last -> LiveText(T("This line ends here.", "הקו מסתיים כאן."), style = K.type.body.tabular)
            next.isEmpty() && noBoarding -> {}
            next.isEmpty() && train -> LiveText(T("No more trains on this line today.", "אין עוד רכבות בקו הזה היום."), style = K.type.body.tabular)
            next.isEmpty() -> LiveText(T("No more buses on this line today.", "אין עוד יציאות בקו הזה היום."), style = K.type.body.tabular)
            else -> NextTimes(next, shownAt, now, rememberUsual(late, now))
        }
        androidx.compose.animation.AnimatedVisibility(
            all,
            enter = androidx.compose.animation.expandVertically(spring(dampingRatio = 1f, stiffness = 500f), expandFrom = Alignment.Top) +
                androidx.compose.animation.fadeIn(tween(200, delayMillis = 60)),
            exit = androidx.compose.animation.shrinkVertically(spring(dampingRatio = 1f, stiffness = 500f), shrinkTowards = Alignment.Top) +
                androidx.compose.animation.fadeOut(tween(120)),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(K.gap2)) {
                // The days scroll from one edge of the stop's card to the other, past the panel's own indent.
                val before = K.gap3 + 18.dp + K.gap3
                val after = K.gap3
                Row(
                    Modifier.layout { measurable, constraints ->
                        val s = before.roundToPx(); val e = after.roundToPx()
                        val placed = measurable.measure(constraints.copy(maxWidth = constraints.maxWidth + s + e))
                        layout(placed.width - s - e, placed.height) { placed.placeRelative(-s, 0) }
                    }.horizontalScroll(rememberScrollState()).padding(start = before, end = after),
                    horizontalArrangement = Arrangement.spacedBy(K.gap2),
                ) {
                    for (d in 0 until 7) Chip(scheduleDay(d, night), d == day) { day = d }
                }
                // The picked day's times slide in from its chip's side, the height following.
                val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
                AnimatedContent(
                    day,
                    transitionSpec = {
                        val dir = (if (targetState > initialState) 1 else -1) * (if (rtl) -1 else 1)
                        (androidx.compose.animation.slideInHorizontally(spring(dampingRatio = 1f, stiffness = 500f)) { w -> dir * w / 5 } +
                            fadeIn(tween(200, delayMillis = 60))) togetherWith
                            (androidx.compose.animation.slideOutHorizontally(spring(dampingRatio = 1f, stiffness = 500f)) { w -> -dir * w / 5 } +
                                fadeOut(tween(120))) using
                            SizeTransform(clip = false) { _, _ -> spring(dampingRatio = 1f, stiffness = 500f) }
                    },
                    label = "scheduleDay",
                ) { d -> DayTimes(week.getOrElse(d) { emptyList() }, if (d == 0) shownNow else -1) }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(K.gap2), verticalArrangement = Arrangement.spacedBy(K.gap2)) {
            if (week.any { it.isNotEmpty() }) KavButton(
                if (all) T("Hide schedule", "הסתרת לוח הזמנים") else T("Schedule", "לוח הזמנים"),
                { all = !all }, style = ButtonStyle.Secondary,
            )
            KavButton(T("Stop board", "לוח התחנה"), onBoard, style = ButtonStyle.Secondary)
            getOff?.let { KavButton(T("Get off here", "ירידה כאן"), it, style = ButtonStyle.Secondary) }
        }
    }
}

// A day's times as chips with the whole time (08:17), four to a row (three with AM/PM), starting from the page's own
// side as the day buttons above them do (the right in Hebrew). now: today's clock, so the times gone are dimmed and the
// next one is in the accent; -1 on another day.
@Composable
private fun DayTimes(times: List<Int>, now: Int) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(K.rTile)).background(K.fill).padding(K.gap3),
        verticalArrangement = Arrangement.spacedBy(K.gap2),
    ) {
        if (times.isEmpty()) {
            Text(T("Nothing leaves here that day.", "אין יציאות מכאן ביום הזה."), style = K.type.subhead, color = K.textSecondary)
            return@Column
        }
        val next = if (now >= 0) times.firstOrNull { it >= now } else null
        val perRow = if (Shown.twelveHour) 3 else 4
        for (row in times.chunked(perRow)) Row(horizontalArrangement = Arrangement.spacedBy(K.gap2)) {
            for (t in row) Box(
                Modifier.weight(1f).clip(RoundedCornerShape(K.rTile)).background(if (t == next) K.accent else K.fillStrong)
                    .padding(vertical = K.gap2),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    hhmm(t), style = K.type.subhead.tabular.copy(fontWeight = if (t == next) FontWeight.SemiBold else FontWeight.Normal),
                    maxLines = 1,
                    color = when {
                        t == next -> K.onAccent
                        now >= 0 && t < now -> K.textTertiary
                        else -> K.text
                    },
                )
            }
            // A short last row keeps its chips the size of the rest.
            repeat(perRow - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

// A day of the schedule, counted from today: today, tomorrow, then the day of the week. night: before 01:00, when
// today is still the day before's.
private fun scheduleDay(d: Int, night: Boolean): String = when (d) {
    0 -> T("Today", "היום")
    1 -> T("Tomorrow", "מחר")
    else -> java.time.format.DateTimeFormatter.ofPattern("EEE", T.locale)
        .format(java.time.LocalDate.now(ISRAEL.toZoneId()).plusDays(d.toLong() - if (night) 1 else 0))
}

// A stop's live times (stopLive) and the clock they were asked at, every 30 s while shown, as its board asks for them.
// stop -1 asks nothing.
@Composable
private fun rememberStopLive(net: Net, stop: Int): Pair<List<LiveAt>, Int> {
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
    var shownAt by remember(stop) { mutableIntStateOf(t0) }
    LaunchedEffect(stop, t0, KavLive.origin) {
        if (stop >= 0) stopLive(net, stop)?.let { live = it.first }
        shownAt = t0
    }
    return live to shownAt
}

// Which of a stop card's next times the usual lateness goes after: once, after the last timetable time (none on the
// board, or one there not yet out, with no live time), -1 when all are live.
internal fun usualTagAt(next: List<LineNext>): Int =
    next.indexOfLast { it.live == null || it.live.state == Transit.TimeState.STATIC }

// "Next:" and a line's next times at a stop, each with its mark as the stop's board has it: the live mark coloured as
// sure as the time is, else the signal struck through, the time grey.
@Composable
private fun NextTimes(next: List<LineNext>, shownAt: Int, clock: Int, usual: Int? = null) {
    // In Hebrew in the header's words: a sign beside a number reads the wrong way round from right to left. Unbroken
    // spaces, so it wraps whole rather than inside its brackets.
    val usualTag = usual?.let { u ->
        if (u > 0) T(" (usually\u00A0+$u\u00A0min)", " (בדרך\u00A0כלל\u00A0מאחר\u00A0ב-\u2060$u\u00A0דק׳)")
        else T(" (usually\u00A0$u\u00A0min)", " (בדרך\u00A0כלל\u00A0מקדים\u00A0ב-\u2060${-u}\u00A0דק׳)")
    }
    val tagAt = if (usualTag == null) -1 else usualTagAt(next)
    LiveText(
        androidx.compose.ui.text.buildAnnotatedString {
            append(T("Next: ", "הבאים: "))
            next.forEachIndexed { i, n ->
                if (i > 0) append(" · ")
                appendInlineContent("mark$i", "·")
                withStyle(androidx.compose.ui.text.SpanStyle(color = n.live?.let(::depColour) ?: K.scheduled)) {
                    append(countdown(n.at, shownAt, clock) ?: hhmm(n.at))
                    if (i == tagAt && usualTag != null) append(usualTag)
                }
            }
        },
        inlineContent = next.indices.associate { i ->
            "mark$i" to androidx.compose.foundation.text.InlineTextContent(
                androidx.compose.ui.text.Placeholder(16.sp, 13.sp, androidx.compose.ui.text.PlaceholderVerticalAlign.TextCenter),
            ) {
                val size = with(LocalDensity.current) { 12.sp.toDp() }
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                    next[i].live?.let { DepMarkGlyph(it, size) } ?: LiveOffGlyph(K.scheduled, size)
                }
            }
        },
        style = K.type.body.tabular,
    )
}

// shape: the line's road from Kav's server; routes: the server's routes that are this line, when it was asked.
private class LineLive(
    val checked: Boolean,
    val failed: Boolean = false,
    val vehicles: List<Transit.Arrival> = emptyList(),
    val shape: List<Pair<Double, Double>> = emptyList(),
    val routes: Set<Int> = emptySet(),
)

// The line's buses, every 20 s while the page is on screen. route: the week's route, asked by its number and name, and
// stops its stops; else (-1) a provider's line the week hasn't, by its number and where its way ends. The same line keeps
// what it last found while its stops change (the provider's way taking the week's place) and starts over only for
// another line or another live source.
// A way of the line switched to shows its own live state at once, as last found for it (LinePage asks for the other ways
// too while it shows), never checking again from nothing.
@Composable
private fun rememberLive(net: Net, route: Int, stops: List<Int>, line: Schedules.Line?, way: Schedules.Way?): LineLive {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val about = liveKey(route, line, way)
    val live = remember { mutableStateOf(LineLives.get(about) ?: LineLive(checked = false)) }
    val shownFor = remember { arrayOfNulls<Any>(1) }
    LaunchedEffect(about, stops, lifecycle) {
        if (shownFor[0] != about) { live.value = LineLives.get(about) ?: LineLive(checked = false); shownFor[0] = about }
        if (if (route >= 0) stops.isEmpty() else line == null || way == null) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val tracks = HashMap<Int, List<Pair<Double, Double>>>()
            while (true) {
                live.value = try {
                    withContext(Dispatchers.IO) { lineLiveNow(net, route, stops, line, way, tracks) }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (live.value.checked && !live.value.failed) live.value else LineLive(checked = true, failed = true)
                }
                LineLives.put(about, live.value)
                delay(20_000)
            }
        }
    }
    return live.value
}

// What a line's live state is kept by: the week's route it's asked by, else the provider's line and way; and the source.
private fun liveKey(route: Int, line: Schedules.Line?, way: Schedules.Way?): List<Any?> =
    listOf(if (route >= 0) "route $route" else "line ${line?.id} ${way?.id}", KavLive.source, KavLive.server)

// Each way's live state as last found, for the session.
private object LineLives {
    private val kept = HashMap<List<Any?>, LineLive>()
    fun get(key: List<Any?>): LineLive? = synchronized(kept) { kept[key] }
    fun put(key: List<Any?>, live: LineLive) = synchronized(kept) { kept[key] = live }
}

// What a provider's way is asked for live by: the week's route of the same name, with its stops, where the week has
// them all; else (-1) the provider's line and way themselves.
private fun liveAsk(net: Net, line: Schedules.Line, way: Schedules.Way): Pair<Int, List<Int>> {
    val route = line.names.getOrNull(line.routes.indexOf(way.id))?.let { name ->
        (0 until net.nRoutes).firstOrNull { net.rLong[it] == name && (line.type == 2 || net.rShort[it] == line.number) }
    } ?: -1
    val stops = way.stops.map { KavLive.stopOfCode(net, it.code) }
    return if (route >= 0 && stops.isNotEmpty() && stops.all { it >= 0 }) route to stops else -1 to emptyList()
}

// The line's buses now, as rememberLive asks every 20 s. tracks: a train line's track by the route of a train of it
// under way, each asked once.
private fun lineLiveNow(
    net: Net, route: Int, stops: List<Int>, line: Schedules.Line?, way: Schedules.Way?,
    tracks: HashMap<Int, List<Pair<Double, Double>>>,
): LineLive {
    // The timetable gives a train no number to look its line up by, and each train a route of its own.
    val number = if (route >= 0) net.rShort[route].trim() else line!!.number.trim()
    val train = route >= 0 && net.rType[route] == 2 && number.isEmpty()
    return when {
        train -> {
            val on = KavLive.trainsOn(net, net.trainLine(route), stops)
            val track = on.map { -it.lineId }.distinct().firstNotNullOfOrNull { r ->
                tracks.getOrPut(r) { runCatching { KavLive.shape(r) }.getOrDefault(emptyList()) }.takeIf { it.size >= 2 }
            }
            LineLive(checked = true, vehicles = on, shape = track.orEmpty())
        }
        route >= 0 -> serverLineLive(number, net.rLong[route].trim(), stops.lastOrNull()?.let { net.name[it] }, stops.map { net.code[it] })
        line!!.type == 2 || number.isBlank() -> LineLive(checked = true)
        else -> {
            val w = way!!
            val name = line.names.getOrNull(line.routes.indexOf(w.id)).orEmpty()
            // Live providers use the ministry's Hebrew names even when the timetable's page is in English.
            val last = w.stops.lastOrNull()
            val end = last?.let { KavLive.stopOfCode(net, it.code) } ?: -1
            serverLineLive(number, name, if (end >= 0) net.name[end] else last?.name, w.stops.map { it.code })
        }
    }
}

// The line's buses from Kav's server: the routes with its number that are this one, by the ministry's name for it, or
// for a timetable a little older than the ministry's, by where they end. With the name, the road the route takes too,
// whether or not a bus is on it now: the line is drawn on its streets, not stop to stop.
private fun serverLineLive(number: String, name: String, last: String?, codes: List<Int>): LineLive {
    val area = KavLive.line(number, codes)
    val exact = area.lines.filterValues { name.isNotBlank() && it.name == name }.keys
    val routes = exact.ifEmpty { area.lines.filterValues { last != null && it.to == last }.keys }
    val shape = exact.minOrNull()?.let { runCatching { KavLive.shape(it) }.getOrNull() }.orEmpty()
    return LineLive(checked = true, vehicles = area.buses.filter { it.route in routes }.map { KavLive.busArrival(it) }, shape = shape, routes = routes)
}

// The share of their size a line's stops keep with the whole line in view (MapDot.far).
private const val STOP_FAR = 0.4f

@Composable
private fun LineRouteMap(
    calls: List<Pair<Double, Double>>, shape: List<Pair<Double, Double>>, rt: Int,
    vehicles: List<Transit.Arrival>, routeName: String, modifier: Modifier, selected: Int = -1, onSelect: ((Int) -> Unit)? = null,
    operator: Color? = null, trains: Boolean = rt == 2, frame: Any? = null,
    // Where the rider is and which way the phone faces, drawn as the trip map draws them; a bus tapped (null: none).
    me: Pair<Double, Double>? = null, heading: Float? = null, onBus: ((Transit.Arrival?) -> Unit)? = null,
) {
    val tint = plateFor(rt)?.fill ?: operator?.takeIf(::hued)?.let { onScreen(it, MapInk.light) } ?: MapInk.route
    val path = shape.ifEmpty { calls }
    // A new road for the line (the provider's in place of the week's, a road in place of stop to stop) glides over from
    // the one drawn, rather than taking its place at once.
    var drawn by remember { mutableStateOf(path) }
    LaunchedEffect(path) {
        if (drawn == path || drawn.size < 2 || path.size < 2) { drawn = path; return@LaunchedEffect }
        val from = resampled(drawn, 160)
        val to = resampled(path, 160)
        androidx.compose.animation.core.animate(0f, 1f, animationSpec = tween(400, easing = androidx.compose.animation.core.FastOutSlowInEasing)) { t, _ ->
            drawn = if (t >= 1f) path else from.indices.map { i ->
                (from[i].first + (to[i].first - from[i].first) * t) to (from[i].second + (to[i].second - from[i].second) * t)
            }
        }
        drawn = path
    }
    // A train line's trains are where their times put them (KavLive.withTrainsPlaced), which the ministry's positions
    // for them don't change: those can stay where a train stood, with fresh times, while it runs on.
    val spots = rememberKavSpots(remember(vehicles, trains) { if (trains) emptyList() else KavLive.routesOf(vehicles) })
    val shown = remember(vehicles, spots) { vehicles.map { KavLive.fresher(it, spots) } }
    val placed = remember(path, calls) { calls.map { onRoute(it, path) } }
    // Another way of the line (frame): its stops' circles go first, the road glides to the new one as the map reframes,
    // and only then do the new way's circles come (WAY_SWITCH_MS), so none stand on a road that's moving. Going and
    // coming, they fade as the map fades any stop leaving or joining its list (TileMap), drawn frame by frame.
    val circles = remember { WayCircles(frame, placed to selected) }
    if (circles.frame != frame) { circles.frame = frame; circles.fading = true; circles.switches++ }
    if (!circles.fading) circles.shown = placed to selected
    val switches = circles.switches
    var between by remember { mutableStateOf(false) }
    LaunchedEffect(switches) {
        if (switches == 0) return@LaunchedEffect
        between = true
        kotlinx.coroutines.delay(WAY_SWITCH_MS.toLong())
        circles.fading = false
        between = false
    }
    val (stops, chosen) = circles.shown
    val geometry = remember(drawn, stops, tint, MapInk.bg, MapInk.text, MapInk.accent, chosen, between) {
        val start = stops.first()
        val end = stops.last()
        MapGeometry(
            lines = listOf(MapLine(drawn, tint, 4f, casing = 8f)),
            dots = if (between) emptyList() else stops.drop(1).dropLast(1).flatMap { (lat, lon) ->
                // Small beads on the line seen whole, as the main map's stops are, growing to its stops' size close in.
                listOf(MapDot(lat, lon, MapInk.bg, 6f, far = STOP_FAR), MapDot(lat, lon, Color.Transparent, 3.5f, tint, 2f, far = STOP_FAR))
            } + listOf(
                MapDot(start.first, start.second, MapInk.bg, 7f),
                MapDot(start.first, start.second, Color.Transparent, 5f, MapInk.text, 2f),
                MapDot(end.first, end.second, MapInk.bg, 8f),
                MapDot(end.first, end.second, MapInk.text, 5f),
            ) + listOfNotNull(stops.getOrNull(chosen)).flatMap { (lat, lon) ->
                listOf(MapDot(lat, lon, MapInk.bg, 11f), MapDot(lat, lon, Color.Transparent, 7f, MapInk.accent, 3f), MapDot(lat, lon, MapInk.text, 2.5f))
            },
        )
    }
    val mode = modeOf(rt)
    val reach = with(LocalDensity.current) { 22.dp.toPx() }
    // The open stop with the stops either side of it, so it's seen where it is on the line.
    val framed = if (selected in placed.indices) placed.subList((selected - 1).coerceAtLeast(0), (selected + 2).coerceAtMost(placed.size)) else path
    val density = LocalDensity.current
    val moving = vehicleGeometry(shown.map { it to mode }, density, track = { path },
        routeName = { if (shape.size >= 2 && !between) routeName else "" })
    val rider = remember(me, heading != null, density, MapInk.text, MapInk.icons) { riderArrowGeometry(me, heading?.let { 0f }, density) }
    TileMap(
        // frame: a new one (another way of the line) frames the map again.
        framed, modifier, geometry = geometry, focusKey = selected to frame,
        live = if (me == null) moving else moving.copy(halos = moving.halos + rider.halos, images = moving.images + rider.images, together = true),
        rider = rider.markers.firstOrNull(), riderHeading = heading,
        onTap = if (onSelect == null && onBus == null) null else { at, proj ->
            // A bus before a stop, as on Live.
            val bus = shown.map { it to (proj.point(it.lat, it.lon) - at).getDistance() }
                .filter { it.second <= reach }.minByOrNull { it.second }?.first
            onBus?.invoke(bus)
            if (bus == null) placed.indices.map { it to (proj.point(placed[it].first, placed[it].second) - at).getDistance() }
                .filter { it.second <= reach }.minByOrNull { it.second }?.let { onSelect?.invoke(it.first) }
        },
    )
}

// A path as n points evenly spaced along it, for gliding one road into another.
private fun resampled(path: List<Pair<Double, Double>>, n: Int): List<Pair<Double, Double>> {
    val k = kotlin.math.cos(Math.toRadians(path.first().first))
    val at = DoubleArray(path.size)
    for (i in 1 until path.size) {
        val dy = path[i].first - path[i - 1].first; val dx = (path[i].second - path[i - 1].second) * k
        at[i] = at[i - 1] + kotlin.math.sqrt(dx * dx + dy * dy)
    }
    val total = at.last()
    if (total <= 0.0) return List(n) { path.first() }
    var j = 1
    return List(n) { i ->
        val goal = total * i / (n - 1)
        while (j < path.lastIndex && at[j] < goal) j++
        val seg = at[j] - at[j - 1]
        val f = if (seg <= 0.0) 1.0 else ((goal - at[j - 1]) / seg).coerceIn(0.0, 1.0)
        (path[j - 1].first + (path[j].first - path[j - 1].first) * f) to (path[j - 1].second + (path[j].second - path[j - 1].second) * f)
    }
}

@Composable
// status: the line's live location alone, under its map; else its next departures and how busy it is, above it.
private fun LineLiveNote(
    fresh: LineLive, next: NextStart?, busy: Pair<String, Pair<uk.noammm.kav.data.GoogleCrowd.Crowd, Long?>>? = null,
    status: Boolean = false, late: String? = null,
) {
    // Never a "Checking...": until the first answer the note keeps the last it had (the week's line handing over to the
    // provider's), else holds its place unseen.
    var kept by remember { mutableStateOf<LineLive?>(null) }
    if (fresh.checked) kept = fresh
    val live = if (fresh.checked) fresh else kept ?: fresh
    val count = live.vehicles.size
    val text = when {
        !live.checked -> ""
        live.failed -> T("Couldn't check for a live location", "לא ניתן היה לבדוק מיקום בזמן אמת")
        count == 0 -> T("No live location right now", "אין כרגע מיקום בזמן אמת")
        else -> T("Live location · $count on the road", "מיקום בזמן אמת · $count בדרך")
    }
    // What's found fades in, and the next departure slides open under it, instead of popping in.
    var shownNext by remember { mutableStateOf(next) }
    if (next != null) shownNext = next
    val tint by animateColorAsState(
        if (!live.checked) Color.Transparent else if (count > 0) K.realtime else K.textTertiary, tween(200), label = "lineLiveTint",
    )
    Column(Modifier.padding(horizontal = K.gap4).padding(top = K.gap3), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (status) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(K.gap2)) {
            LiveGlyph(tint, 14.dp)
            AnimatedContent(
                text to (count > 0),
                transitionSpec = {
                    (fadeIn(tween(200, delayMillis = 60)) togetherWith fadeOut(tween(120)))
                        .using(SizeTransform(clip = false) { _, _ -> spring(dampingRatio = 1f, stiffness = 500f) })
                },
                label = "lineLive",
            ) { (t, on) -> Text(t, style = K.type.subhead, color = if (on) K.realtime else K.textSecondary) }
        }
        // Above the map, one quiet panel: the next departures as a label, their times and the stop they leave from,
        // then how late the line usually runs and how busy it is. It opens once there's something to show in it.
        var shownLate by remember { mutableStateOf(late) }
        if (late != null) shownLate = late
        var shownBusy by remember { mutableStateOf(busy) }
        if (busy != null) shownBusy = busy
        val nextShows = live.checked && count == 0 && next != null
        if (!status) AnimatedVisibility(
            nextShows || late != null || busy != null,
            enter = expandVertically(spring(dampingRatio = 1f, stiffness = 500f)) + fadeIn(tween(200, delayMillis = 60)),
            exit = shrinkVertically(spring(dampingRatio = 1f, stiffness = 500f)) + fadeOut(tween(120)),
        ) {
            Column(Modifier.fillMaxWidth().panel(K.rCard).padding(K.gap4)) {
                // The next three as a route card shows them: minutes within the hour, else the time, its day only when
                // it isn't today.
                AnimatedVisibility(
                    nextShows,
                    enter = expandVertically(spring(dampingRatio = 1f, stiffness = 500f)) + fadeIn(tween(200, delayMillis = 60)),
                    exit = shrinkVertically(spring(dampingRatio = 1f, stiffness = 500f)) + fadeOut(tween(120)),
                ) {
                    shownNext?.let { n ->
                        val now = rememberNow() / 1000
                        Column(verticalArrangement = Arrangement.spacedBy(K.gap1)) {
                            Text(T("Next departures", "היציאות הבאות"), style = K.type.caption)
                            DepartureTimes(n.times.map { Transit.Departure(0, it) }, now)
                            Text(T("From \u2068${n.from}\u2069", "מ${heMark(n.from, "־")}\u2068${n.from}\u2069"), style = K.type.subhead,
                                color = K.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                // How late it usually runs at this time of the week (lateLine()), once the server has said.
                AnimatedVisibility(
                    late != null,
                    enter = expandVertically(spring(dampingRatio = 1f, stiffness = 500f)) + fadeIn(tween(200, delayMillis = 60)),
                    exit = shrinkVertically(spring(dampingRatio = 1f, stiffness = 500f)) + fadeOut(tween(120)),
                ) {
                    shownLate?.let {
                        Text(it, style = K.type.subhead, color = K.textSecondary,
                            modifier = Modifier.padding(top = if (nextShows) K.gap3 else 0.dp))
                    }
                }
                // At the rider's stop: when the line's next bus leaves it, and how busy it usually is then (Google's
                // level). Not "From", which the line's next departures already start with. Kav's own level is the line's
                // at this hour: no stop.
                AnimatedVisibility(
                    busy != null,
                    enter = expandVertically(spring(dampingRatio = 1f, stiffness = 500f)) + fadeIn(tween(200, delayMillis = 60)),
                    exit = shrinkVertically(spring(dampingRatio = 1f, stiffness = 500f)) + fadeOut(tween(120)),
                ) {
                    shownBusy?.let { (stop, crowd) ->
                        Column(Modifier.padding(top = if (nextShows || late != null) K.gap3 else 0.dp)) {
                            val at = crowd.second?.let { clockFormat().format(java.util.Date(it * 1000)) }
                            // Kav's own level says which hour it's for itself: no line above it.
                            if (stop.isNotEmpty()) Text(
                                if (at != null) T("How busy at $stop at $at", "עומס ${heJoin("ב", stop)} ב-$at") else T("How busy at $stop", "עומס ${heJoin("ב", stop)}"),
                                style = K.type.subhead,
                            )
                            CrowdLevel(crowd.first)
                        }
                    }
                }
            }
        }
    }
}

// The band of the week a line's lateness is told for now, as the server bands its trips by when they set out (live.py
// lateness_band()): Sunday to Thursday, morning 6 to 9, midday 9 to 14, evening 14 to 19, else night; Friday; Saturday.
// Before 4 in the morning, the day before's late trips.
internal fun lateBand(at: java.util.Calendar): String {
    val c = at.clone() as java.util.Calendar
    val hour = c.get(java.util.Calendar.HOUR_OF_DAY)
    if (hour < 4) c.add(java.util.Calendar.DAY_OF_MONTH, -1)
    return when (c.get(java.util.Calendar.DAY_OF_WEEK)) {
        java.util.Calendar.FRIDAY -> "friday"
        java.util.Calendar.SATURDAY -> "saturday"
        else -> when (hour) { in 6..8 -> "morning"; in 9..13 -> "midday"; in 14..18 -> "evening"; else -> "night" }
    }
}

// How late the line usually runs in the band, as one plain line: its median lateness at its stops and how many of ten
// passings were on time. Its route with the most runs in the band, else over the whole week;
// null when the server has no figures for it (too few runs), or they were made more than LATE_STALE_DAYS days
// before today (the server gives none older either: live.py LATENESS_STALE).
internal fun lateLine(late: KavLive.Lateness, routes: Set<Int>, band: String, today: java.time.LocalDate): String? {
    val made = runCatching { java.time.LocalDate.parse(late.made) }.getOrNull() ?: return null
    if (made.isBefore(today.minusDays(LATE_STALE_DAYS))) return null
    fun most(b: String) = routes.mapNotNull { late.routes[it]?.get(b) }.maxByOrNull { it.runs }
    val inBand = most(band)
    val f = inBand ?: most("all") ?: return null
    val phrase = if (inBand == null) "" else when (band) {
        "morning" -> T(" in the morning rush", " בשעת העומס בבוקר")
        "midday" -> T(" at midday", " בצהריים")
        "evening" -> T(" in the evening rush", " בשעת העומס אחר הצהריים")
        "night" -> T(" in the evening and at night", " בערב ובלילה")
        "friday" -> T(" on Fridays", " בימי שישי")
        "saturday" -> T(" on Saturdays", " בשבת")
        else -> ""
    }
    val m = Math.round(f.late / 60.0).toInt()
    val lead = when {
        m > 0 -> T("Usually $m min late", "בדרך כלל מאחר ב-$m דק׳")
        m < 0 -> T("Usually ${-m} min early", "בדרך כלל מקדים ב-${-m} דק׳")
        else -> T("Usually on time", "בדרך כלל בזמן")
    }
    val on = Math.round(f.onTime / 100.0).toInt()
    return lead + phrase + T(" · on time $on of 10", " · בזמן $on מתוך 10")
}

// How many minutes late the way usually runs in this band of the week (the server's figures, as lateLine says them), when
// it is 2 or more either way; null otherwise, or without figures for the band.
internal fun usualShiftMin(late: KavLive.Lateness, routes: Set<Int>, band: String, today: java.time.LocalDate): Int? {
    val made = runCatching { java.time.LocalDate.parse(late.made) }.getOrNull() ?: return null
    if (made.isBefore(today.minusDays(LATE_STALE_DAYS))) return null
    val f = routes.mapNotNull { late.routes[it]?.get(band) }.maxByOrNull { it.runs } ?: return null
    val m = Math.round(f.late / 60.0).toInt()
    return m.takeIf { it >= 2 || it <= -2 }
}

// How late a way usually runs in this band of the week, beside a stop card's timetable times (Shown.usualLate): from the
// figures the line page's header has, and the routes they're for (late), looked at again as the clock moves on.
@Composable
private fun rememberUsual(late: Pair<KavLive.Lateness, Set<Int>>?, now: Int): Int? {
    val band = remember(now / 60) { lateBand(java.util.Calendar.getInstance(ISRAEL)) }
    return if (!Shown.usualLate) null
        else late?.let { (l, routes) -> usualShiftMin(l, routes, band, java.time.LocalDate.now(ISRAEL.toZoneId())) }
}

// Figures made more than this many days before today aren't shown (live.py LATENESS_STALE).
private const val LATE_STALE_DAYS = 3L

// A line's next departures from its first stop: the stop, and up to three times, in epoch seconds.
internal class NextStart(val from: String, val times: List<Long>)

// The first of the next three trips, and their times in seconds from today's midnight.
private fun nextStart(net: Net, routes: Set<Int>): Pair<Int, List<Long>>? {
    val today = java.util.Calendar.getInstance(ISRAEL).get(java.util.Calendar.DAY_OF_WEEK) - 1
    val now = nowSec()
    val found = ArrayList<Pair<Long, Int>>()
    for (t in net.tripRoute.indices) {
        if (net.tripRoute[t] !in routes || net.tripStart[t + 1] <= net.tripStart[t]) continue
        val dep = net.stDep[net.tripStart[t]].toLong()
        for (k in -1..7) {
            if (!net.runsOn(t, ((today + k) % 7 + 7) % 7)) continue
            val at = k * 86_400L + dep
            if (at >= now) found += at to t
        }
    }
    val next = found.sortedBy { it.first }.distinctBy { it.first }.take(3)
    return if (next.isEmpty()) null else next.first().second to next.map { it.first }
}

// The Lines tab from the timetable's provider (Schedules): its lines, and a line's ways with their stops and times,
// asked as they open. Saved, recent and nearby lines are the week on the phone's, found among the provider's by the
// ministry's names. Without the provider, the week's lines and line pages show, and say why.

// The provider's list, kept while it's the one picked, so coming back from a line lands where the list was.
private class ScheduleListState(val source: Source) {
    var lines by mutableStateOf<List<Schedules.Line>?>(null)
    var failed by mutableStateOf(false)
    var types by mutableStateOf(FILTERS[0].second)
    val scroll = LazyListState()
    // Asked of the provider this run; until then lines can be the copy on the phone.
    var asked = false
    // What the list shows, and what it was worked out for, so it's whole the moment the tab opens.
    var sections by mutableStateOf(emptyList<Pair<String, List<Schedules.Line>>>())
    var sectionsFor: List<Any?>? = null
    var lead by mutableStateOf(emptyList<Pair<String, List<Schedules.Line>>>())
    var leadFor: List<Any?>? = null
    var leadReady by mutableStateOf(false)

    fun sectionsKey(lines: List<Schedules.Line>, q: String, types: IntArray) = listOf(lines, q, types, T.lang, StopNames.english)
    fun leadKey(lines: List<Schedules.Line>, here: Pair<Double, Double>?, q: String, types: IntArray, saved: List<String>) =
        listOf(lines, here, q, types, saved, T.lang, StopNames.english)
}

private var keptSchedule: ScheduleListState? = null

private fun scheduleListFor(source: Source): ScheduleListState =
    keptSchedule?.takeIf { it.source == source } ?: ScheduleListState(source).also { keptSchedule = it }

private fun unreachable(source: Source, what: String) = T(
    "Couldn't reach ${sourceName(source)}. $what",
    "${sourceName(source)} לא זמין. $what",
)

@Composable
private fun ScheduleLineList(model: KavModel, net: Net, week: LineListState) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val source = Schedules.source
    val state = remember(source) { scheduleListFor(source) }
    // Asked again each time the tab opens while it couldn't be. The copy on the phone shows meanwhile.
    LaunchedEffect(state) {
        if (state.asked) return@LaunchedEffect
        state.failed = false
        try {
            state.lines = withContext(Dispatchers.IO) { Schedules.lines(ctx) }
            state.asked = true
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            if (state.lines == null) state.failed = true
        }
    }
    val lines = state.lines
    when {
        lines != null -> ScheduleLines(model, net, state, lines)
        state.failed -> LineList(model, net, week, unreachable(source,
            T("These are the lines in the timetable on your phone.", "אלה הקווים שבלוח הזמנים בטלפון.")))
        else -> LineList(model, net, week)
    }
}

@Composable
private fun ScheduleLines(model: KavModel, net: Net, state: ScheduleListState, lines: List<Schedules.Line>) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var q by model::lineQuery
    var types by state::types
    var sections by state::sections
    var lead by state::lead
    var leadReady by state::leadReady
    LaunchedEffect(lines, q, types) {
        val key = state.sectionsKey(lines, q, types)
        if (state.sectionsFor == key) return@LaunchedEffect
        sections = withContext(Dispatchers.Default) { foldSchedule(lines, q, types) }
        state.sectionsFor = key
    }
    LaunchedEffect(Unit) {
        if (model.here == null && uk.noammm.kav.hasLocationPermission(ctx)) {
            uk.noammm.kav.requestLocationOnce(ctx) { model.locate(it.first, it.second) }
        }
    }
    // T.lang and the stop names' language are in the key (leadKey), so a change of either makes the sections again.
    LaunchedEffect(lines, model.here, q, types, model.savedLines, T.lang, StopNames.english) {
        val key = state.leadKey(lines, model.here, q, types, model.savedLines)
        if (state.leadFor == key) return@LaunchedEffect
        val here = model.here
        lead = if (q.isNotBlank()) {
            if (here == null) emptyList()
            else withContext(Dispatchers.Default) {
                val match = ScheduleMatch(net, lines)
                val wanted = foldSchedule(lines, q, types).flatMap { it.second }.mapTo(HashSet()) { it.id }
                val rows = nearestMatches(net, q, types, here).mapNotNull(match::of)
                    .filter { it.id in wanted }.distinctBy { it.id }.take(NEAREST_SHOWN)
                if (rows.isEmpty()) emptyList() else listOf(T("Nearest to you", "הקרובים אליכם") to rows)
            }
        } else if (types.isNotEmpty()) emptyList()
        else withContext(Dispatchers.Default) { scheduleLead(ctx, net, here, lines) }
        state.leadFor = key
        leadReady = true
    }
    // As the week's list: the full list waits for Recent and Nearby.
    val listReady = leadReady || q.isNotBlank() || types.isNotEmpty()
    Column(Modifier.fillMaxSize()) {
        LinesHeader()
        val riding = rememberRideNow(model, net)
        Box(Modifier.fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize(), state = state.scroll, contentPadding = PaddingValues(
                start = K.gap4, end = K.gap4, bottom = LocalBottomBarInset.current + K.gap4,
            )) {
                item(key = "search") { LineSearch(q, { q = it }, types) { types = it } }
                item(key = "count") {
                    LiveText(
                        T("From ${sourceName(Schedules.source)}", fromHe(sourceName(Schedules.source))),
                        style = K.type.caption.tabular, modifier = Modifier.padding(horizontal = K.gap4),
                    )
                }
                if (riding != null) item(key = "riding") {
                    Box(Modifier.animateItem()) {
                        RideNowSection {
                            val l = remember(riding, lines) { ScheduleMatch(net, lines).of(riding.route) }
                            if (l != null) KavPart("lines.row", l.id, { scheduleLineArgs(l) }) {
                                ScheduleLineRow(l, true, true) { openRideNow(model, net, riding) }
                            } else LineRowCard(model, net, LineRow(riding.route, -1, -1, false), true, true, emptyMap()) {
                                openRideNow(model, net, riding)
                            }
                        }
                    }
                }
                lead.forEach { (label, rows) ->
                    item(key = "lead-$label") { Box(Modifier.animateItem()) { SectionLabel(label) } }
                    itemsIndexed(rows, key = { _, it -> "lead-$label-${it.id}" }) { i, l ->
                        Box(Modifier.animateItem()) { KavPart("lines.row", l.id, { scheduleLineArgs(l) }) { ScheduleLineRow(l, i == 0, i == rows.lastIndex) { model.openSchedule(l, -1) } } }
                    }
                }
                if (listReady) sections.forEach { (operator, rows) ->
                    if (operator.isNotBlank()) item(key = "op-$operator") { Box(Modifier.animateItem()) { SectionLabel(operatorLabel(operator)) } }
                    itemsIndexed(rows, key = { _, it -> "line-${it.id}" }) { i, l ->
                        Box(Modifier.animateItem()) { KavPart("lines.row", l.id, { scheduleLineArgs(l) }) { ScheduleLineRow(l, i == 0, i == rows.lastIndex) { model.openSchedule(l, -1) } } }
                    }
                }
            }
            ScrollEdge(state.scroll.canScrollBackward)
        }
    }
}

// The provider's lines as the list shows them: of the modes picked and with every word searched for (a number starting
// the line's), in their operators' sections, the biggest first, and by number in each.
private fun foldSchedule(lines: List<Schedules.Line>, q: String, types: IntArray): List<Pair<String, List<Schedules.Line>>> {
    val need = q.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
    return lines.asSequence().distinctBy { it.id }
        .filter { l -> types.isEmpty() || l.type in types }
        .filter { l ->
            val h = (l.number + " " + l.names.joinToString(" ") + " " + l.from + " " + l.to + " " + l.operator + " " +
                shownName(l.from) + " " + shownName(l.to)).lowercase()
            need.all { if (it.all(Char::isDigit)) l.number.lowercase().startsWith(it) else h.contains(it) }
        }
        .groupBy { it.operator }.toList()
        .sortedByDescending { it.second.size }
        .map { (operator, ls) -> operator to ls.sortedWith(compareBy({ it.number.toIntOrNull() ?: Int.MAX_VALUE }, { it.number }, { it.from })) }
}

// The week's routes among a provider's lines: by the ministry's name with the number, else the one line of that
// operator with that number.
internal class ScheduleMatch(private val net: Net, lines: List<Schedules.Line>) {
    private val byName = HashMap<String, Schedules.Line>()
    private val byNumber = HashMap<String, MutableList<Schedules.Line>>()

    init {
        for (l in lines) {
            for (n in l.names) byName.putIfAbsent("${l.number}|$n", l)
            byNumber.getOrPut("${l.operator}|${l.type}|${l.number}") { ArrayList() }.add(l)
        }
    }

    fun of(route: Int): Schedules.Line? {
        val number = if (net.rType[route] == 2) "" else net.rShort[route]
        return byName["$number|${net.rLong[route]}"] ?: byNumber["${net.agencyOf(route)}|${net.rType[route]}|$number"]?.singleOrNull()
            ?: if (net.rType[route] == 2) TrainEnds.of(net).ends(route)?.let { byEnds[it] } else null
    }
    // A train line by its two stations: the provider names it so, not by the ministry's route names.
    private val byEnds = lines.filter { it.type == 2 }.associateBy { "${it.from}|${it.to}" }
}

// The week's train routes by their first and last stations' names ("from|to"), each route's ends the other way round
// too, found in one pass over the trips and kept for the timetable they're of.
internal class TrainEnds private constructor(net: Net) {
    private val routeOf = HashMap<String, Int>()
    private val endsOf = HashMap<Int, String>()

    init {
        for (t in net.tripRoute.indices) {
            val r = net.tripRoute[t]
            if (net.rType[r] != 2 || r in endsOf || net.tripStart[t + 1] - net.tripStart[t] < 2) continue
            val key = "${net.name[net.stStop[net.tripStart[t]]]}|${net.name[net.stStop[net.tripStart[t + 1] - 1]]}"
            endsOf[r] = key
            routeOf.putIfAbsent(key, r)
        }
    }

    fun ends(route: Int): String? = endsOf[route]
    fun route(from: String, to: String): Int = routeOf["$from|$to"] ?: -1

    companion object {
        private var kept: Pair<Net, TrainEnds>? = null
        @Synchronized fun of(net: Net): TrainEnds = kept?.takeIf { it.first === net }?.second ?: TrainEnds(net).also { kept = net to it }
    }
}

// A provider's line in the week, by the ministry's names of its routes: for its key (saved and recent lines), live
// locations as the week's line page has them, and its page when the provider can't be asked. -1 when the week hasn't it.
private fun weekRouteOf(net: Net, line: Schedules.Line): Int {
    val names = line.names.toHashSet()
    return (0 until net.nRoutes).firstOrNull { r -> net.rLong[r] in names && (line.type == 2 || net.rShort[r] == line.number) }
        ?: if (line.type == 2) TrainEnds.of(net).route(line.from, line.to) else -1
}

// Of the week's routes of a provider's line, the one riders get on at the stop with this code; null without one.
private fun weekRouteAt(net: Net, line: Schedules.Line, code: Int): Int? {
    if (code <= 0) return null
    val names = line.names.toHashSet()
    return (0 until net.nRoutes).firstOrNull { r ->
        net.rLong[r] in names && (line.type == 2 || net.rShort[r] == line.number) && net.representativeTrip(r).let { t ->
            t >= 0 && (net.tripStart[t] until net.tripStart[t + 1] - 1).any { net.code[net.stStop[it]] == code }
        }
    }
}

// Saved, recent and nearby lines, as the week's list has them, among the provider's.
private fun scheduleLead(
    ctx: android.content.Context, net: Net, here: Pair<Double, Double>?, lines: List<Schedules.Line>,
): List<Pair<String, List<Schedules.Line>>> {
    val match = ScheduleMatch(net, lines)
    val byKey = HashMap<String, Int>()
    for (r in 0 until net.nRoutes) byKey.putIfAbsent(lineKey(net, r), r)
    fun keyed(keys: List<String>) = keys.mapNotNull { k -> byKey[k]?.let(match::of) }.distinctBy { it.id }
    val out = ArrayList<Pair<String, List<Schedules.Line>>>()
    keyed(uk.noammm.kav.Prefs.savedLines(ctx)).takeIf { it.isNotEmpty() }?.let { out.add(T("Saved", "שמורים") to it) }
    keyed(uk.noammm.kav.Prefs.recentLines(ctx)).takeIf { it.isNotEmpty() }?.let { out.add(T("Recent", "אחרונים") to it) }
    if (here != null) {
        val near = net.nearestStops(here.first, here.second, k = 20, radius = 900.0)
        val rows = nearRoutes(net, near.map { it.first }).mapNotNull { match.of(it) }.distinctBy { it.id }.take(10)
        if (rows.isNotEmpty()) out.add(T("Nearby", "בקרבת מקום") to rows)
    }
    return out
}

@Composable
private fun ScheduleLineRow(line: Schedules.Line, first: Boolean, last: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .groupItem(first, last)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = K.gap4, vertical = K.gap3),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(K.gap3),
    ) {
        LineIdentity(line.type, line.number, busOperator(line.type, -1) { Operators.ofName(line.operator) })
        val a = providerEnd(line.from); val b = providerEnd(line.to)
        Text(
            when {
                b.isEmpty() || a == b -> "\u2068$a\u2069"
                line.both -> "\u2068$a\u2069 ↔ \u2068$b\u2069"
                else -> T("\u2068$a\u2069 → \u2068$b\u2069", "\u2068$a\u2069 ← \u2068$b\u2069")
            },
            style = K.type.bodyStrong, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
        )
        RowChevron()
    }
}

// A line opened from a stop's board or a trip, by its route in the week on the phone. With a provider's timetable its
// line there is found meanwhile, and the provider's ways take the week's place on the same page (LinePage).
@Composable
private fun TimetableLineDetail(model: KavModel, net: Net, route: Int, onBack: () -> Unit) {
    val source = Schedules.source
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val code = remember(route, source) { model.lineFocusStop.takeIf { it >= 0 }?.let { net.code[it] } ?: -1 }
    var line by remember(route, source) { mutableStateOf<Schedules.Line?>(null) }
    var failed by remember(route, source) { mutableStateOf(false) }
    LaunchedEffect(route, source) {
        if (source.timetable != null) try {
            line = withContext(Dispatchers.IO) { ScheduleMatch(net, Schedules.lines(ctx, source)).of(route) }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) { failed = true }
    }
    // The line's other way, where its row in the list stands for both (A ↔ B), switched to on this page.
    val list = remember(net) { lineListFor(net) }
    var ways by remember(route) { mutableStateOf(emptyList<Pair<Int, String>>()) }
    // Its buttons' words, made again in a new language, the stop names' included.
    LaunchedEffect(route, T.lang, StopNames.english) {
        val ends = list.endpoints.ifEmpty { withContext(Dispatchers.Default) { lineEndpoints(net).also { twinsFor(net, it) } }.also { list.endpoints = it } }
        ways = withContext(Dispatchers.Default) { weekWays(net, route, ends) }
    }
    var shown by remember(route) { mutableIntStateOf(route) }
    LinePage(model, net, shown, line, code, failed, onBack, keyRoute = route, weekWays = ways, onWeekWay = { shown = it })
}

// A provider's line opened from its list. Where the week has it, the week's version shows while its ways load.
@Composable
private fun ScheduleLineDetail(model: KavModel, net: Net, line: Schedules.Line, code: Int = model.scheduleStop, onBack: () -> Unit) {
    val route = remember(line) { weekRouteOf(net, line) }
    // The week's way of it through the stop it was opened at stands in, the way the provider's will open on.
    val at = remember(line) { code }
    val shown = remember(line, route) { weekRouteAt(net, line, at) ?: route }
    LinePage(model, net, shown, line, at, false, onBack, keyRoute = route)
}

// A stop of the line as its page lists it: its code and names, the week's stop it is (-1 where the week hasn't it),
// where it is, and its mark where the line only takes riders on there or only lets them off (Net.onlyAt).
private class PageStop(val code: Int, val name: String, val city: String, val week: Int, val lat: Double, val lon: Double, val only: Int = 0)

// What a marked stop's row says under its name on a line's page.
internal fun onlyTag(only: Int): String? = when (only) {
    Net.NO_BOARDING -> T("Drop-off only", "הורדה בלבד")
    Net.NO_ALIGHTING -> T("Pickup only", "איסוף בלבד")
    Net.NO_BOARDING or Net.NO_ALIGHTING -> T("No pickup or drop-off", "ללא איסוף והורדה")
    else -> null
}

// A provider's way's mark at one of its places, as the week's stops have theirs: none at its last stop for taking no
// one on, nor at its first for letting no one off.
internal fun wayOnly(way: Schedules.Way, at: Int): Int =
    (if (at in way.alight && at < way.stops.lastIndex) Net.NO_BOARDING else 0) or (if (at in way.board && at > 0) Net.NO_ALIGHTING else 0)

private fun pageStopRef(s: PageStop): String? = s.code.takeIf { it > 0 }?.let { "il.mot/gtfs/stop/$it" }

// The way's ends over the stops, and which way they are (order, for the slide when another is picked).
private data class PageEnds(val key: String, val order: Int, val to: String?, val from: String?)

// A line's page. The week on the phone shows it at once. With a provider's timetable the provider's ways take its place
// as they come, on this same page: the map keeps its camera and its line, the live note what it found, and the stops
// their rows, the same stops staying where they are and only what differs changing.
@Composable
private fun LinePage(
    model: KavModel, net: Net, route: Int, line: Schedules.Line?, code: Int, lineFailed: Boolean, onBack: () -> Unit,
    keyRoute: Int = route,
    weekWays: List<Pair<Int, String>> = emptyList(), onWeekWay: (Int) -> Unit = {},
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val source = Schedules.source
    LaunchedEffect(keyRoute) { if (keyRoute >= 0) uk.noammm.kav.Prefs.rememberLine(ctx, lineKey(net, keyRoute)) }
    // A train's line is every train between its two stations the same way, each of which the timetable keeps as a
    // route of its own; another line's way is its route and its variants' routes, found off the first frame.
    var wayVariants by remember(route) { mutableStateOf<Set<Int>?>(null) }
    LaunchedEffect(route) {
        if (route < 0 || (net.rType[route] == 2 && net.rShort[route].isBlank())) return@LaunchedEffect
        val v = withContext(Dispatchers.Default) {
            val list = lineListFor(net)
            val ends = list.endpoints.ifEmpty {
                lineEndpoints(net).also { twinsFor(net, it) }.also { list.endpoints = it }
            }
            wayRoutes(net, route, ends, namesakeEnds(net, ends))
        }
        if (v.size > 1) wayVariants = v
    }
    val routes = remember(route, wayVariants) {
        if (route < 0) emptySet() else if (net.rType[route] == 2 && net.rShort[route].isBlank()) net.trainLine(route)
        else wayVariants ?: setOf(route)
    }
    // Found on the page's first frame, one pass over the week's trips, so its stops are there as it opens.
    val weekStops = remember(route, wayVariants) {
        if (route < 0) null else {
            val t = if (routes.size == 1) net.representativeTrip(route) else {
                val ids = routes.toIntArray()
                var best = -1; var bestLen = -1
                for (i in net.tripRoute.indices) {
                    if (net.tripRoute[i] !in ids) continue
                    val len = net.tripStart[i + 1] - net.tripStart[i]
                    if (len > bestLen) { bestLen = len; best = i }
                }
                best
            }
            if (t < 0) emptyList() else (net.tripStart[t] until net.tripStart[t + 1]).map { net.stStop[it] }
        }
    }
    var ways by remember(line, source) { mutableStateOf<List<Schedules.Way>?>(null) }
    var waysFailed by remember(line, source) { mutableStateOf(false) }
    LaunchedEffect(line, source) {
        val l = line ?: return@LaunchedEffect
        ways = try {
            withContext(Dispatchers.IO) { Schedules.ways(l) }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            waysFailed = true; null
        }
    }
    // The stop it was opened at, by its code, and as the week's stop.
    val opensAt = remember(route) { code }
    val weekFocus = remember(route) {
        model.lineFocusStop.takeIf { it >= 0 } ?: opensAt.takeIf { it > 0 }?.let { KavLive.stopOfCode(net, it) } ?: -1
    }
    // The way with the stop it was opened at, one riders get on there before one they only get off; else the first.
    // Picked as the ways first show, so they don't open on the first and slide over to it.
    fun opening(list: List<Schedules.Way>?, at: Int): Int? = list?.takeIf { at > 0 }?.let {
        val boards = list.indexOfFirst { w -> w.stops.indices.any { w.stops[it].code == at && it !in w.alight && it < w.stops.lastIndex } }
        (boards.takeIf { it >= 0 } ?: list.indexOfFirst { w -> w.stops.any { it.code == at } }).takeIf { it >= 0 }
    }
    // Without a stop to open at, the way going where the week's version shown goes, so the page doesn't turn round.
    fun alongWeek(list: List<Schedules.Way>?): Int? {
        val w = weekStops?.takeIf { it.isNotEmpty() } ?: return null
        val last = net.code[w.last()]; val start = net.code[w.first()]
        return list?.indexOfFirst { it.stops.lastOrNull()?.code == last }?.takeIf { it >= 0 }
            ?: list?.indexOfFirst { it.stops.firstOrNull()?.code == start }?.takeIf { it >= 0 }
    }
    var picked by remember(line) { mutableIntStateOf(-1) }
    val pick = if (picked >= 0) picked else opening(ways, opensAt) ?: alongWeek(ways) ?: 0
    var focus by remember(line) { mutableIntStateOf(opensAt) }
    LaunchedEffect(ways) { model.scheduleStop = -1 }
    val all = ways.orEmpty()
    val way = if (line != null) all.getOrNull(pick) else null
    // The way that first takes the week's place is the week's list carried on: its scroll, its open stop, no slide.
    val first = remember(route) { arrayOfNulls<String>(1) }
    if (way != null && first[0] == null) first[0] = way.id
    val listKey = if (way != null && way.id != first[0]) way.id
        else if (way == null && route != keyRoute && weekWays.isNotEmpty()) "week-$route" else "week"
    val weekPick = weekWays.indexOfFirst { it.first == route }
    // The bus tapped on the map, by its vehicle, for this way of the line.
    var tappedBus by remember(listKey) { mutableStateOf<String?>(null) }
    // The rider's location and compass while a line's map is open, as for a trip's map.
    DisposableEffect(Unit) { model.lineMapShown = true; onDispose { model.lineMapShown = false } }
    // Stop names follow their own language setting, so they're made again when it changes, as the page's words are with
    // Kav's language.
    val weekOnly = remember(route, wayVariants) { weekStops?.let { net.onlyAt(routes, it) } }
    val rows: List<PageStop>? = remember(way, weekStops, StopNames.english) {
        way?.stops?.mapIndexed { i, s ->
            PageStop(s.code, providerStopName(net, s).ifBlank { s.code.toString() }, providerStopCity(net, s), KavLive.stopOfCode(net, s.code), s.lat, s.lon, wayOnly(way, i))
        } ?: weekStops?.mapIndexed { i, s -> PageStop(net.code[s], net.stopName(s), net.cityName(s), s, net.lat[s], net.lon[s], weekOnly?.getOrNull(i) ?: 0) }
    }
    val keys = remember(rows) { uniqueKeys(rows.orEmpty().map { "${it.code}" }) }
    // Its stops' boards asked ahead, nearest the one it was opened at first, for the Stop board a stop of it opens.
    LaunchedEffect(rows) {
        val r = rows ?: return@LaunchedEffect
        delay(1_500)
        val at = r.indexOfFirst { it.code == opensAt }.coerceAtLeast(0)
        BoardsAhead.stops(ctx, r.indices.sortedBy { kotlin.math.abs(it - at) }.map { r[it].code }, 12)
    }
    // Kept by the week's route, so the provider's line being found keeps the open stop and the scroll.
    val opened = remember(route) { mutableStateMapOf<String, String>() }
    val lists = remember(route) { HashMap<String, LazyListState>() }
    fun listFor(key: String) = lists.getOrPut(key) { LazyListState() }
    // The stop a list opens on: the one the page was opened at (where riders board before where they only get off), or
    // the week's stop it was opened for; -1 for none.
    fun openingAt(r: List<PageStop>): Int {
        val at = if (way != null) {
            way.stops.indices.firstOrNull { way.stops[it].code == focus && it !in way.alight } ?: way.stops.indexOfFirst { it.code == focus }
        } else r.indexOfFirst { weekFocus >= 0 && it.week == weekFocus }
        return if (at >= 0 && (way == null || focus > 0)) at else -1
    }
    // Open from the page's first frame, so its map is framed on the stop at once; once the effect below has had its say
    // for the list, what's open is only what's kept there (closing the stop leaves none open).
    val decided = remember(route) { mutableStateMapOf<String, Boolean>() }
    val firstOpen = remember(rows, listKey) { rows?.let { r -> openingAt(r).takeIf { it >= 0 }?.let { keys.getOrNull(it) } } }
    val open = if (decided[listKey] == true) opened[listKey] else opened[listKey] ?: firstOpen
    val scope = rememberCoroutineScope()
    LaunchedEffect(rows, listKey) {
        val r = rows ?: return@LaunchedEffect
        if (way == null && model.lineFocusStop >= 0) model.lineFocusStop = -1
        if (opened[listKey] != null) { decided[listKey] = true; return@LaunchedEffect }
        val at = openingAt(r)
        if (at >= 0) opened[listKey] = keys[at]
        decided[listKey] = true
        if (at >= 0) listFor(listKey).scrollToItem(at)
    }

    // Live locations by the week's route for what's shown, where the provider's way is one the week has; else by the line's
    // number and where the way ends.
    val liveRoute = remember(way, route) {
        if (way == null || line == null) route
        else line.names.getOrNull(line.routes.indexOf(way.id))?.let { name ->
            (0 until net.nRoutes).firstOrNull { net.rLong[it] == name && (line.type == 2 || net.rShort[it] == line.number) }
        } ?: -1
    }
    val liveStops = remember(rows) { rows.orEmpty().map { it.week } }
    val byRoute = liveRoute >= 0 && liveStops.isNotEmpty() && liveStops.all { it >= 0 }
    val live = rememberLive(net, if (byRoute) liveRoute else -1, if (byRoute) liveStops else emptyList(), line, way)
    // How late the way shown usually runs now, once Kav's server has named its routes; asked once a way, and its words made
    // from what it said, again in a new language.
    var lateness by remember(route, way) { mutableStateOf<KavLive.Lateness?>(null) }
    LaunchedEffect(way, live.routes) {
        if (live.routes.isEmpty()) return@LaunchedEffect
        lateness = withContext(Dispatchers.IO) { KavLive.lateness(live.routes) }
    }
    val late = remember(lateness, live.routes, T.lang) {
        lateness?.let { lateLine(it, live.routes, lateBand(java.util.Calendar.getInstance(ISRAEL)), java.time.LocalDate.now(ISRAEL.toZoneId())) }
    }
    // The line's other ways' live locations too, as often while the page shows, so a switch to one shows its own at once.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(all, way, lifecycle) {
        val l = line ?: return@LaunchedEffect
        val others = all.filter { it != way }
        if (others.isEmpty()) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val tracks = HashMap<Int, List<Pair<Double, Double>>>()
            while (true) {
                for (w in others) {
                    val (r, stops) = liveAsk(net, l, w)
                    try {
                        LineLives.put(liveKey(r, l, w), withContext(Dispatchers.IO) { lineLiveNow(net, r, stops, l, w, tracks) })
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                    }
                }
                delay(20_000)
            }
        }
    }
    val weekNext = remember(route, wayVariants, StopNames.english) {
        if (route < 0) null else nextStart(net, routes)?.let { (t, at) ->
            val from = net.stopName(net.stStop[net.tripStart[t]])
            val midnight = Schedules.base(Schedules.today())
            NextStart(from, at.map { midnight + it })
        }
    }
    var wayNext by remember(way) { mutableStateOf<NextStart?>(null) }
    var wayNextFound by remember(way) { mutableStateOf(false) }
    LaunchedEffect(way, StopNames.english) {
        val w = way ?: return@LaunchedEffect
        val l = line ?: return@LaunchedEffect
        wayNext = withContext(Dispatchers.IO) { runCatching { scheduleNextStart(net, l, w) }.getOrNull() }
        wayNextFound = true
    }
    // The provider's way that took the week's place keeps the week's next departure where its own day doesn't have one.
    val next = if (way == null) weekNext
        else if (wayNextFound) wayNext ?: weekNext.takeIf { listKey == "week" } else weekNext.takeIf { listKey == "week" }

    // How busy the line's next bus from the rider's stop usually is (GoogleCrowd): the stop it was opened at, else the
    // way's stop nearest the rider, with the end of the line for its Google id: adjacent stops can give only a walk.
    val number = if (route >= 0) net.rShort[route] else line?.number.orEmpty()
    val here = model.here
    val mine = remember(rows, opensAt, here) {
        val r = rows ?: return@remember -1
        r.indexOfFirst { it.code == opensAt }.takeIf { it >= 0 } ?: here?.let { (la, lo) ->
            r.indices.filter { r[it].lat.isFinite() && r[it].lon.isFinite() }
                .minByOrNull { (r[it].lat - la) * (r[it].lat - la) + (r[it].lon - lo) * (r[it].lon - lo) }
        } ?: -1
    }
    val myStop = rows?.getOrNull(mine)
    val toward = rows?.let { r -> r.lastOrNull()?.takeIf { it.code != myStop?.code } ?: r.getOrNull(mine - 1) }
    if (uk.noammm.kav.data.GoogleCrowd.enabled && myStop != null && toward != null && myStop.lat.isFinite() && toward.lat.isFinite()) {
        LaunchedEffect(myStop.code, number) {
            val stop = uk.noammm.kav.data.GoogleCrowd.Stop("${myStop.code}", myStop.lat to myStop.lon, toward.lat to toward.lon)
            while (true) {
                uk.noammm.kav.data.GoogleCrowd.refreshStops(listOf(stop))
                delay(60_000)
            }
        }
    }
    // Or, from Kav's server, how this hour compares with the way's own hours (KavCrowd), by the routes the server named.
    if (uk.noammm.kav.data.KavCrowd.enabled) LaunchedEffect(live.routes) { uk.noammm.kav.data.KavCrowd.refresh(live.routes) }
    val busy = live.routes.firstNotNullOfOrNull { uk.noammm.kav.data.KavCrowd.at(it, System.currentTimeMillis() / 1000) }?.let { "" to (it to null) }
        ?: myStop?.let { s -> uk.noammm.kav.data.GoogleCrowd.nextOf("${s.code}", number, System.currentTimeMillis() / 1000)
        ?.takeIf { uk.noammm.kav.data.GoogleCrowd.displayed(it.first, (if (route >= 0) net.rType[route] else line?.type) == 2) != null }
        ?.let { s.name to it } }

    val rt = if (route >= 0) net.rType[route] else line?.type ?: 3
    val operator = if (route >= 0) Operators.of(net, route) else line?.let { Operators.ofName(it.operator) }
    // A train line's track comes with a train of it under way, which the next look may not have.
    var road by remember(route, KavLive.source, KavLive.server) { mutableStateOf(emptyList<Pair<Double, Double>>()) }
    LaunchedEffect(live.shape) { if (live.shape.isNotEmpty()) road = live.shape }
    val placed = remember(rows) { rows.orEmpty().indices.filter { rows!![it].lat.isFinite() && rows[it].lon.isFinite() } }
    val calls = remember(rows, placed) { placed.map { rows!![it].lat to rows[it].lon } }
    val shape = way?.shape?.ifEmpty { null } ?: live.shape.ifEmpty { road }
    // Get off here (OnBoard): the timetable's routes of the line, both ways and any branch, the order of the way's stops
    // telling which; a train's, every train of it.
    val lineRoutes = remember(route, number, rt) {
        if (number.isBlank()) routes else (0 until net.nRoutes).filterTo(HashSet()) {
            net.rShort[it] == number && net.rType[it] == rt &&
                net.agencyOf(it) == (if (route >= 0) net.agencyOf(route) else line?.operator)
        }
    }
    // What the line page's parts are told (line.header, line.live, line.map, line.stop): its number and operator.
    val lineAbout = { org.json.JSONObject().put("number", if (route >= 0) net.rShort[route] else line?.number)
        .put("operator", if (route >= 0) net.agencyOf(route) else line?.operator) }
    fun getOffOwn(stops: List<PageStop>, i: Int) {
        val at = model.here?.takeIf { model.hereFresh }
        val road = shape
        val buses = live.vehicles.filter { it.hasLocation }.mapNotNull { v -> KavLive.firstOf(v.vehicleId)?.let { it to (v.lat to v.lon) } }
        scope.launch {
            val built = withContext(Dispatchers.Default) {
                // The live bus at or just behind the rider, when there is one, is the one they're on.
                val first = at?.let { OnBoard.liveBus(road, it, buses) }
                OnBoard.trip(net, lineRoutes, stops.map { it.week }, i, at, System.currentTimeMillis() / 1000, road, first = first)
            }
            if (built == null) {
                android.widget.Toast.makeText(ctx, T("No trip of this line gets there now.", "אין עכשיו נסיעה של הקו הזה שמגיעה לשם."),
                    android.widget.Toast.LENGTH_SHORT).show()
                return@launch
            }
            // On board from the start: the trip opens on its ride, under way.
            model.journeyStep = buildSteps(built.trip, built.from, built.to).indexOfFirst { it is Step.Ride }.coerceAtLeast(0)
            model.activeJourney = uk.noammm.kav.ActiveJourney(built.trip, built.resolved, built.from, built.to)
            model.openJourney = true
            model.tab = uk.noammm.kav.Tab.Directions
        }
    }

    // "Get off here": an extension holding line.getoff is told the line, the stop and its place on the way first.
    fun getOff(stops: List<PageStop>, i: Int) {
        if (!uk.noammm.kav.ext.Actions.take(ctx, "line.getoff") { lineAbout().put("stop", pageStopRef(stops[i]) ?: org.json.JSONObject.NULL)
                .put("name", stops[i].name).put("index", i) }) getOffOwn(stops, i)
    }
    // Kav's own "Get off here" at a stop of the way shown, for an extension's Kav.kavAction while this page is open.
    SideEffect {
        uk.noammm.kav.ext.Actions.own("line.getoff") { _, a ->
            val shown = rows.orEmpty()
            a.optInt("index", -1).takeIf { it in 1 until shown.size && shown[it].week >= 0 }?.let { getOffOwn(shown, it) }
        }
    }
    Column(Modifier.fillMaxSize().background(K.bg)) {
        // A train has no number: its two ends, as its row in the list names it.
        fun twoEnds(a: String, b: String) = T("\u2068$a\u2069 → \u2068$b\u2069", "\u2068$a\u2069 ← \u2068$b\u2069")
        val ends = when {
            number.isNotBlank() -> null
            route >= 0 -> weekStops?.takeIf { it.size >= 2 }?.let { twoEnds(shownEnd(net, it.first()), shownEnd(net, it.last())) }
            else -> line?.takeIf { it.from.isNotBlank() && it.to.isNotBlank() }?.let { twoEnds(providerEnd(it.from), providerEnd(it.to)) }
        }
        // A bus, train or light rail of the line reported, on the form's questions for its kind (ReportFor.train): its
        // stops in order, the rider picking where they got on, and a train's number on the form where the rider knows it.
        val mode = modeOf(rt)
        val rail = mode == Mode.TRAM || mode == Mode.SUBWAY
        val shown = rows.orEmpty()
        val report: (() -> Unit)? = if ((mode == Mode.TRAIN || rail || mode == Mode.BUS) && shown.isNotEmpty()) {
            {
                val first = shown.first(); val last = shown.last()
                model.openReport(ReportFor(
                    line = if (mode == Mode.TRAIN) "" else number,
                    agency = if (mode == Mode.BUS) (if (route >= 0) net.agencyOf(route) else line?.operator.orEmpty()) else "",
                    origin = first.name, destination = last.name,
                    stops = shown.map { ReportStop(it.week, it.name, it.code.takeIf { c -> c > 0 }?.toString()) },
                    at = System.currentTimeMillis() / 1000,
                    near = here,
                    towns = if (mode == Mode.BUS && first.city.isNotBlank() && last.city.isNotBlank()) first.city to last.city else null,
                    direction = if (mode == Mode.BUS && route >= 0) ministryDirection(net.rLong[route]) else null,
                    train = mode != Mode.BUS,
                    trainType = if (rail) lightRailType(first.lat.takeIf { it.isFinite() }?.let { it to first.lon }) else "1",
                ))
            }
        } else null
        ScreenHeader(ends ?: sababusLabel(number) ?: (T("Line ", "קו ") + number), back = onBack) {
            // Before the star, once the line's stops are in.
            AnimatedVisibility(report != null, enter = fadeIn(tween(200)), exit = fadeOut(tween(120))) {
                KavIconButton(
                    Icons.Rounded.OutlinedFlag,
                    when {
                        mode == Mode.TRAIN -> T("Report a train on this line", "דיווח על רכבת בקו הזה")
                        rail -> T("Report a light rail on this line", "דיווח על רכבת קלה בקו הזה")
                        else -> T("Report a bus on this line", "דיווח על אוטובוס בקו הזה")
                    },
                    { report?.invoke() }, floating = true, tint = K.text,
                )
            }
            // Kept at the top of the Lines tab, by the week's line it is.
            if (keyRoute >= 0) {
                val key = lineKey(net, keyRoute)
                val saved = key in model.savedLines
                KavIconButton(
                    if (saved) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                    if (saved) T("Saved, tap to remove", "שמור, הקישו להסרה") else T("Save this line", "שמירת הקו"),
                    { model.saveLines(ctx, if (saved) model.savedLines - key else listOf(key) + model.savedLines) },
                    floating = true, tint = if (saved) K.accentInk else K.text,
                )
            }
        }
        // Under its title the whole page scrolls: the line's header, its ways, the live card and the map scroll away first,
        // then the stops, which have the whole screen once they are all that's left.
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
        val pageHeight = maxHeight
        val page = rememberScrollState()
        val headerFirst = remember(page) {
            object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
                override fun onPreScroll(available: androidx.compose.ui.geometry.Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource) =
                    if (available.y < 0 && page.canScrollForward) androidx.compose.ui.geometry.Offset(0f, -page.dispatchRawDelta(-available.y))
                    else androidx.compose.ui.geometry.Offset.Zero
            }
        }
        Column(Modifier.fillMaxSize().nestedScroll(headerFirst).verticalScroll(page)) {
        // What the line's header part is told (ExtParts.kt): its number and operator.
        KavPart("line.header", route to line, lineAbout) {
        Row(
            Modifier.padding(horizontal = K.gap4).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(K.gap3),
        ) {
            if (route >= 0) LineIdentity(net.rType[route], net.rShort[route], busOperator(net.rType[route], -1) { Operators.of(net, route) })
            else if (line != null) LineIdentity(line.type, line.number, busOperator(line.type, -1) { Operators.ofName(line.operator) })
            fun weekName(stop: Int): String = net.stopName(stop) + net.cityName(stop).takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
            fun wayName(s: Schedules.Stop): String = providerStopName(net, s) +
                providerStopCity(net, s).takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
            val ends = when {
                way != null -> PageEnds(listKey, pick, wayName(way.stops.last()), wayName(way.stops.first()))
                weekStops?.isNotEmpty() == true -> PageEnds(listKey, if (weekPick >= 0) weekPick else pick, weekName(weekStops!!.last()), weekName(weekStops!!.first()))
                else -> PageEnds(listKey, pick, null, null)
            }
            // The way's ends move with its stops below when another way is picked, and ease to the provider's names.
            AnimatedContent(
                ends, Modifier.weight(1f),
                transitionSpec = {
                    if (initialState.key != targetState.key) sideways(targetState.order > initialState.order).using(SizeTransform(clip = false))
                    else (fadeIn(tween(220, delayMillis = 60)) togetherWith fadeOut(tween(150))).using(SizeTransform(clip = false))
                },
                label = "wayEnds",
            ) { e ->
                Column(verticalArrangement = Arrangement.spacedBy(K.gap1)) {
                    when {
                        e.to != null && e.from != null -> {
                            Text(T("To \u2068${e.to}\u2069", "אל \u2068${e.to}\u2069"),
                                style = K.type.bodyStrong, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(T("From \u2068${e.from}\u2069", "מ${heMark(e.from, "־")}\u2068${e.from}\u2069"),
                                fontSize = 12.sp, lineHeight = 17.sp, color = K.dim, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        route >= 0 -> Text(T("Route stops", "תחנות המסלול"), style = K.type.body, color = K.muted)
                        else -> Text(line?.operator.orEmpty(), style = K.type.body, color = K.muted)
                    }
                }
            }
        }
        }
        AnimatedVisibility(
            all.size > 1 || (line == null && weekWays.size > 1),
            enter = expandVertically(spring(dampingRatio = 1f, stiffness = 500f), expandFrom = Alignment.Top) + fadeIn(tween(200, delayMillis = 60)),
            exit = shrinkVertically(spring(dampingRatio = 1f, stiffness = 500f), shrinkTowards = Alignment.Top) + fadeOut(tween(120)),
        ) {
            Row(
                Modifier.padding(top = K.gap3).horizontalScroll(rememberScrollState()).padding(horizontal = K.gap4),
                horizontalArrangement = Arrangement.spacedBy(K.gap2),
            ) {
                if (all.size > 1) {
                    val labels = remember(all, T.lang, StopNames.english) { wayLabels(net, all) }
                    all.forEachIndexed { i, _ -> Chip(labels.getOrElse(i) { "" }, i == pick) { picked = i; focus = -1 } }
                } else weekWays.forEach { (r, label) -> Chip(label, r == route) { if (r != route) onWeekWay(r) } }
            }
        }
        // Why this is the week's line: its provider couldn't be asked.
        val unanswered = route >= 0 && (lineFailed || waysFailed)
        AnimatedVisibility(
            unanswered,
            enter = expandVertically(spring(dampingRatio = 1f, stiffness = 500f), expandFrom = Alignment.Top) + fadeIn(tween(200, delayMillis = 60)),
            exit = shrinkVertically(spring(dampingRatio = 1f, stiffness = 500f), shrinkTowards = Alignment.Top) + fadeOut(tween(120)),
        ) {
            NoteCard(
                unreachable(source, T("This is the line in the timetable on your phone.", "זה הקו שבלוח הזמנים בטלפון.")),
                Modifier.padding(horizontal = K.gap4).padding(top = K.gap3),
            )
        }
        val state = when {
            ways != null && way == null && line != null -> 1
            rows == null && route < 0 && waysFailed -> 2
            rows == null -> 3
            else -> 0
        }
        AnimatedContent(
            state, Modifier.fillMaxWidth(),
            transitionSpec = { fadeIn(tween(220, delayMillis = 60)) togetherWith fadeOut(tween(150)) },
            label = "linePage",
        ) { s ->
            when (s) {
                1 -> NoteCard(T("This line has no trips in the coming days.", "אין לקו הזה נסיעות בימים הקרובים."), Modifier.padding(K.gap4))
                2 -> NoteCard(unreachable(source, T("Try again in a moment.", "נסו שוב בעוד רגע.")), Modifier.padding(K.gap4))
                3 -> Box(Modifier.height(pageHeight)) {
                    LoadingBlock(
                        if (route >= 0) T("Loading stops", "טוענים תחנות")
                        else T("Loading the line from ${sourceName(source)}", "טוענים את הקו מ${sourceName(source)}"),
                    )
                }
                else -> Column(Modifier.fillMaxWidth()) {
                    if (shown.isNotEmpty()) {
                        // The line's next departures and how busy it is lead, under its name; whether it's live goes under
                        // the map that shows it.
                        KavPart("line.live", route to line, lineAbout, inset = K.gap4) { LineLiveNote(live, next, busy, late = late) }
                        val chosen = keys.indexOf(open)
                        if (calls.size >= 2) KavPart("line.map", route to line, lineAbout, inset = K.gap4) { LineRouteMap(
                            calls, shape, rt, live.vehicles, net.rLong.getOrNull(liveRoute).orEmpty(),
                            Modifier.padding(horizontal = K.gap4).padding(top = K.gap3).fillMaxWidth().height(210.dp).panel(K.rCard),
                            placed.indexOf(chosen),
                            { i -> opened[listKey] = keys[placed[i]]; scope.launch { listFor(listKey).glideTo(placed[i]) } },
                            operator, frame = listKey,
                            me = model.here?.takeIf { model.hereFresh }, heading = model.heading,
                            onBus = { tappedBus = if (it == null || it.vehicleId == tappedBus) null else it.vehicleId },
                        ) }
                        LineLiveNote(live, null, status = true)
                        // A bus tapped on the map: how long ago its location came and how fast it went, as Live's card says.
                        val bus = tappedBus?.let { id -> live.vehicles.firstOrNull { it.vehicleId == id } }
                        AnimatedVisibility(
                            bus != null,
                            enter = expandVertically(spring(dampingRatio = 1f, stiffness = 500f)) + fadeIn(tween(200, delayMillis = 60)),
                            exit = shrinkVertically(spring(dampingRatio = 1f, stiffness = 500f)) + fadeOut(tween(120)),
                        ) {
                            var kept by remember { mutableStateOf(bus) }
                            if (bus != null) kept = bus
                            kept?.let { a ->
                                val now = rememberNow() / 1000
                                val (headline, ink) = locationHeadline(a.sampleUtc, now)
                                Column(Modifier.padding(horizontal = K.gap4).padding(top = K.gap1)) {
                                    Text(listOfNotNull(KavLive.plateOf(a.vehicleId), headline).joinToString(" · "), style = K.type.subhead, color = ink)
                                    updatedLine(a, headline, now)?.let { Text(it, style = K.type.subhead, color = K.textSecondary) }
                                }
                            }
                        }
                    }
                    ChangingText(
                        when {
                            way != null -> T.count(shown.size, "1 stop", "תחנה אחת", "stops", "תחנות") +
                                T(" · from ${sourceName(source)}", " · " + fromHe(sourceName(source)))
                            shown.isEmpty() -> T("No trips on this line in the loaded timetable", "אין נסיעות בקו הזה בלוח הזמנים הטעון")
                            else -> T.count(shown.size, "1 stop", "תחנה אחת", "stops", "תחנות") + T(" · full route", " · המסלול המלא")
                        },
                    ) { SectionHeader(it, Modifier.padding(horizontal = K.gap4)) }
                    // Another way's stops go as its road starts to change, and its own come once the road and the map have
                    // moved (WAY_SWITCH_MS), with the map's circles; the provider's taking the week's place don't move.
                    AnimatedContent(
                        PageList(listKey, pick, way, shown, keys), Modifier.fillMaxWidth().height(pageHeight),
                        transitionSpec = { fadeIn(tween(220, delayMillis = WAY_SWITCH_MS)) togetherWith fadeOut(tween(120)) },
                        contentKey = { it.key }, label = "way",
                    ) { l ->
                        PageStops(
                            model, net, line, l.way, routes, l.rows, l.keys, listFor(l.key), opened[l.key], ::getOff,
                            late = lateness?.takeIf { l.way == way }?.let { it to live.routes },
                        ) { k ->
                            if (k == null) opened.remove(l.key) else opened[l.key] = k
                        }
                    }
                }
            }
        }
        }
        }
    }
}

// Equal while what it holds is, so the page recomposing (live times, the map) isn't another list for its transition.
private data class PageList(val key: String, val order: Int, val way: Schedules.Way?, val rows: List<PageStop>, val keys: List<String>)

// How long a switch to another way of the line takes to settle: TileMap's camera move (its moveMs), longer than the road's
// glide (400 ms). The new way's stops show after it.
private const val WAY_SWITCH_MS = 520

// The circles a line's map shows: frame, the way they're of; shown, its stops and the open one; fading, the last way's
// still going.
private class WayCircles(var frame: Any?, var shown: Pair<List<Pair<Double, Double>>, Int>) {
    var fading = false
    var switches = 0
}

// A stop picked, on the map or in the list, glides to the top of the list in one motion, whether it's on screen or not
// (the last few only as far as the list goes). Aimed each frame at where the row is, so it never runs past it and snaps
// back as the card opening and the one closing change the rows on the way. Kav's spring (critically damped, stiffness 500).
private suspend fun LazyListState.glideTo(index: Int) = scroll {
    val k = 500f
    var speed = 0f
    var then = withFrameNanos { it }
    while (true) {
        val now = withFrameNanos { it }
        val dt = ((now - then) / 1e9f).coerceIn(0f, 1 / 30f)
        then = now
        val left = towardTop(index)
        if (kotlin.math.abs(left) < 1f && kotlin.math.abs(speed) < 60f) break
        speed += (k * left - 2 * kotlin.math.sqrt(k) * speed) * dt
        val step = speed * dt
        // At the list's end the last stops can't come to the top.
        if (kotlin.math.abs(scrollBy(step) - step) > 0.5f) break
    }
}

// How far the list has to move to bring a row to its top: exactly once the row is in view, else as far as rows the
// size of those in view would take.
private fun LazyListState.towardTop(index: Int): Float {
    val info = layoutInfo
    val seen = info.visibleItemsInfo
    seen.firstOrNull { it.index == index }?.let { return (it.offset - info.viewportStartOffset).toFloat() }
    val first = seen.firstOrNull() ?: return 0f
    val last = seen.last()
    val each = (last.offset + last.size - first.offset).toFloat() / seen.size
    return (index - first.index) * each + (first.offset - info.viewportStartOffset)
}

// A way's times at each of its stops today (before dawn with last night's still to leave too), from today's midnight,
// as its stops' cards show them: worked out ahead for the way shown (PageStops), so a card opens with its times.
private object StopTimes {
    private val kept = HashMap<String, List<Int>>()
    private fun key(way: Schedules.Way, at: Int) = "${way.id}|$at|${Schedules.today()}"
    fun get(way: Schedules.Way, at: Int): List<Int>? = synchronized(kept) { kept[key(way, at)] }

    // Off the main thread.
    fun of(line: Schedules.Line, way: Schedules.Way, at: Int): List<Int> {
        get(way, at)?.let { return it }
        val now = nowSec()
        val today = Schedules.today()
        val midnight = Schedules.base(today)
        val night = if (now < 4 * 3600) Schedules.times(line, way, at, today.minusDays(1)) else emptyList()
        val times = (night + Schedules.times(line, way, at, today)).map { (it - midnight).toInt() }.filter { it >= 0 }.distinct().sorted()
        synchronized(kept) { kept[key(way, at)] = times }
        return times
    }

    fun ahead(line: Schedules.Line, way: Schedules.Way) {
        for (at in way.stops.indices) if (at < way.stops.lastIndex && at !in way.alight) runCatching { of(line, way, at) }
    }
}

// The stops of what the page shows, each keyed by its stop: a stop in both the week's list and the provider's keeps its
// row, and the provider's extra or missing ones come and go.
@Composable
private fun PageStops(
    model: KavModel, net: Net, line: Schedules.Line?, way: Schedules.Way?, routes: Set<Int>, rows: List<PageStop>,
    keys: List<String>, state: LazyListState, open: String?, onGetOff: (List<PageStop>, Int) -> Unit,
    // The way's usual lateness as the page's header has it, and the routes it's for (ScheduleAtStop).
    late: Pair<KavLive.Lateness, Set<Int>>? = null, onOpen: (String?) -> Unit,
) {
    // What each stop's part (line.stop) is told of the line, as the page's other parts are.
    val first = routes.minOrNull()
    val pageAbout = { org.json.JSONObject().put("number", line?.number ?: first?.let { net.rShort[it] } ?: org.json.JSONObject.NULL)
        .put("operator", line?.operator ?: first?.let { net.agencyOf(it) } ?: org.json.JSONObject.NULL) }
    // Every stop's times there, worked out ahead, so its card opens with them.
    LaunchedEffect(line, way) { if (line != null && way != null) withContext(Dispatchers.IO) { StopTimes.ahead(line, way) } }
    // Rows glide to their places only as the stops themselves change (the provider's list taking the week's place, with
    // stops of its own): beside a card opening or closing they move with it, as one, never lagging over it.
    val glide = remember(keys) { mutableStateOf(true) }
    LaunchedEffect(keys) { delay(600); glide.value = false }
    val scope = rememberCoroutineScope()
    LazyColumn(Modifier.fillMaxSize(), state = state, contentPadding = PaddingValues(
        start = K.gap2, end = K.gap2, bottom = LocalBottomBarInset.current,
    )) {
        items(rows.size, key = { keys[it] }) { i ->
            val s = rows[i]
            val chosen = open == keys[i]
            val ends = i == 0 || i == rows.lastIndex
            val shade by androidx.compose.animation.animateColorAsState(
                if (chosen) K.plateStrong else K.plateStrong.copy(alpha = 0f), androidx.compose.animation.core.tween(220), label = "chosen",
            )
            val room by androidx.compose.animation.core.animateDpAsState(if (chosen) K.gap1 else 0.dp, androidx.compose.animation.core.spring(dampingRatio = 1f, stiffness = 500f), label = "chosenRoom")
            // Each stop is a part of its own (line.stop), told the line, the stop and its place on the way.
            KavPartRow("line.stop", keys[i], { pageAbout().put("stop", pageStopRef(s) ?: org.json.JSONObject.NULL).put("name", s.name)
                .put("index", i).put("count", rows.size) }, Modifier.animateItem(
                    fadeInSpec = tween(220, delayMillis = 60),
                    placementSpec = if (glide.value) spring(dampingRatio = 1f, stiffness = 500f, visibilityThreshold = androidx.compose.ui.unit.IntOffset.VisibilityThreshold) else null,
                    fadeOutSpec = tween(150),
                ),
            ) { m ->
            Column(m.padding(vertical = room).clip(RoundedCornerShape(K.rTile)).background(shade)) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(K.rTile))
                        .clickable {
                            onOpen(if (chosen) null else keys[i])
                            if (!chosen) scope.launch { state.glideTo(i) }
                        }
                        .padding(horizontal = K.gap3, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.width(18.dp), contentAlignment = Alignment.Center) {
                        if (chosen) Box(
                            Modifier.size(13.dp).clip(K.capsule).background(K.accent).padding(3.5.dp).clip(K.capsule).background(K.bg),
                        ) else Box(Modifier.size(7.dp).clip(K.capsule).background(if (ends) K.text else K.surface4))
                    }
                    Spacer(Modifier.width(K.gap3))
                    Column(Modifier.weight(1f)) {
                        ChangingText(s.name) {
                            Text(
                                it, fontSize = 16.sp, color = if (chosen || ends) K.text else K.muted,
                                fontWeight = if (chosen) FontWeight.Medium else null, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        // Its town and, where the line only takes riders on or only lets them off there, that: under the
                        // name, which keeps the row's whole width. The town apart, so a Hebrew one doesn't turn the line round.
                        // A second line where a long town leaves the mark no room: the mark goes there whole, never cut.
                        val mark = onlyTag(s.only)?.replace(' ', '\u00a0')
                        val under = listOfNotNull(s.city.takeIf { it.isNotBlank() }?.let { "\u2068$it\u2069" }, mark).joinToString(" · ")
                        if (under.isNotEmpty()) ChangingText(under) { Text(it, style = K.type.subhead, maxLines = if (mark == null) 1 else 2) }
                    }
                }
                // Opens downwards from under the stop, so what's in it stays where it lands.
                AnimatedVisibility(
                    chosen,
                    enter = expandVertically(spring(dampingRatio = 1f, stiffness = 500f), expandFrom = Alignment.Top) + fadeIn(tween(200, delayMillis = 60)),
                    exit = shrinkVertically(spring(dampingRatio = 1f, stiffness = 500f), shrinkTowards = Alignment.Top) + fadeOut(tween(120)),
                ) {
                    // The week's times there fade to the provider's.
                    AnimatedContent(
                        way != null && line != null,
                        transitionSpec = {
                            (fadeIn(tween(220, delayMillis = 60)) togetherWith fadeOut(tween(150)))
                                .using(SizeTransform(clip = false) { _, _ -> spring(dampingRatio = 1f, stiffness = 500f) })
                        },
                        label = "stopTimes",
                    ) { provided ->
                        // Not where the way starts: a rider on board gets off at any stop after it that lets riders off.
                        val getOff = if (i > 0 && s.week >= 0 && s.only and Net.NO_ALIGHTING == 0) { { onGetOff(rows, i) } } else null
                        if (provided && way != null && line != null) {
                            ScheduleAtStop(net, s.week, line, way, i, last = i == rows.lastIndex, alight = i in way.alight, board = s.week.takeIf { it >= 0 }?.let { at ->
                                { model.openStation(at) }
                            }, getOff = getOff, late = late)
                        } else if (s.week >= 0) {
                            LineAtStop(net, routes, s.week, last = i == rows.lastIndex, only = s.only, getOff = getOff, late = late) { model.openStation(s.week) }
                        }
                    }
                }
            }
            }
        }
    }
}

// Each way's button: where it ends, most often its last stop's name and then named as that stop is. The first way to a
// place (each end's main one, Schedules.arrange) is just that; a later one to the same place also says where it starts,
// or, starting at the same place too, how many stops it calls at.
internal fun wayLabels(net: Net, ways: List<Schedules.Way>): List<String> {
    val ends = ways.map { w ->
        val last = w.stops.last()
        if (last.name.trim() == w.to.trim()) providerStopName(net, last) else shownName(w.to)
    }
    val starts = ways.map { providerStopName(net, it.stops.first()).substringBefore('/').trim() }
    return ways.indices.map { i ->
        val to = T("To \u2068${ends[i]}\u2069", "אל \u2068${ends[i]}\u2069")
        val same = ways.indices.filter { ends[it] == ends[i] }
        when {
            same.first() == i -> to
            same.count { starts[it] == starts[i] } == 1 -> to + T(" · from \u2068${starts[i]}\u2069", " · מ${heMark(starts[i], "־")}\u2068${starts[i]}\u2069")
            else -> to + " · " + T.count(ways[i].stops.size, "1 stop", "תחנה אחת", "stops", "תחנות")
        }
    }
}

// A provider's stop and town as shown. In English, by the week's names for its code first: a provider can name a stop its
// own way, and the week's translations, found by name, then miss it. A stop the week has is in the week's town, as the
// week's line pages show it: none for a train station, which a provider can put in the town "תחנת רכבת".
internal fun providerStopName(net: Net, s: Schedules.Stop): String =
    weekStopOf(net, s)?.let { net.nameEn.getOrNull(it)?.ifEmpty { null } } ?: shownName(s.name)

internal fun providerStopCity(net: Net, s: Schedules.Stop): String =
    KavLive.stopOfCode(net, s.code).takeIf { it >= 0 }?.let { net.cityName(it) } ?: shownName(s.city)

private fun weekStopOf(net: Net, s: Schedules.Stop): Int? =
    if (StopNames.english) KavLive.stopOfCode(net, s.code).takeIf { it >= 0 } else null

// The way's next departure from its first stop riders get on at (a line can set out from a depot where none do), today
// or tomorrow, as the week's line page says it.
private fun scheduleNextStart(net: Net, line: Schedules.Line, way: Schedules.Way): NextStart? {
    val first = way.stops.indices.firstOrNull { it !in way.alight && it < way.stops.lastIndex } ?: return null
    val today = Schedules.today()
    val now = System.currentTimeMillis() / 1000
    val at = (0..1).flatMap { k -> Schedules.times(line, way, first, today.plusDays(k.toLong())).filter { it >= now } }
        .distinct().sorted().take(3).ifEmpty { return null }
    val from = providerStopName(net, way.stops[first])
    return NextStart(from, at)
}

// A provider's line at one of its way's stops: its next times there and today's all, as the week's line page has them.
// alight: riders only get off it there, so it has no times to give; the stop's row says so.
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScheduleAtStop(
    net: Net, stop: Int, line: Schedules.Line, way: Schedules.Way, at: Int, last: Boolean, alight: Boolean, board: (() -> Unit)?,
    getOff: (() -> Unit)? = null, late: Pair<KavLive.Lateness, Set<Int>>? = null,
) {
    val now = rememberClockSec()
    var times by remember(way.id, at) { mutableStateOf(if (last || alight) emptyList() else StopTimes.get(way, at)) }
    var failed by remember(way.id, at) { mutableStateOf(false) }
    LaunchedEffect(way.id, at) {
        if (last || alight || times != null) return@LaunchedEffect
        times = try {
            withContext(Dispatchers.IO) { StopTimes.of(line, way, at) }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            failed = true; emptyList()
        }
    }
    val train = line.type == 2
    var all by remember(way.id, at) { mutableStateOf(false) }
    val list = times.orEmpty()
    // As the stop's board has the provider's departures (scheduleRows): each with the live time of its bus.
    val (live, shownAt) = rememberStopLive(net, if (last || alight) -1 else stop)
    val next = remember(list, live, shownAt) { providerNext(list, line.number, shownAt, live) }
    val usual = rememberUsual(late, now)
    Column(
        Modifier.fillMaxWidth().padding(start = K.gap3 + 18.dp + K.gap3, end = K.gap3, bottom = K.gap3),
        verticalArrangement = Arrangement.spacedBy(K.gap2),
    ) {
        if (next.isNotEmpty()) NextTimes(next, shownAt, now, usual)
        else if (last || !alight) LiveText(
            when {
                last -> T("This line ends here.", "הקו מסתיים כאן.")
                // Held blank, never "Checking...": the times fade in as they come.
                times == null -> ""
                failed -> unreachable(Schedules.source, T("Its times here didn't load.", "הזמנים כאן לא נטענו."))
                train -> T("No more trains on this line today.", "אין עוד רכבות בקו הזה היום.")
                else -> T("No more buses on this line today.", "אין עוד יציאות בקו הזה היום.")
            },
            style = K.type.body.tabular,
        )
        androidx.compose.animation.AnimatedVisibility(
            all,
            enter = androidx.compose.animation.expandVertically(spring(dampingRatio = 1f, stiffness = 500f), expandFrom = Alignment.Top) +
                androidx.compose.animation.fadeIn(tween(200, delayMillis = 60)),
            exit = androidx.compose.animation.shrinkVertically(spring(dampingRatio = 1f, stiffness = 500f), shrinkTowards = Alignment.Top) +
                androidx.compose.animation.fadeOut(tween(120)),
        ) {
            DayTimes(list, now)
        }
        FlowRow(verticalArrangement = Arrangement.spacedBy(K.gap2)) {
            // Its times come after the card opens: the schedule's button slides in before Stop board, not pushing it.
            androidx.compose.animation.AnimatedVisibility(
                list.isNotEmpty(),
                enter = androidx.compose.animation.expandHorizontally(spring(dampingRatio = 1f, stiffness = 500f)) +
                    androidx.compose.animation.fadeIn(tween(200, delayMillis = 60)),
                exit = androidx.compose.animation.shrinkHorizontally(spring(dampingRatio = 1f, stiffness = 500f)) +
                    androidx.compose.animation.fadeOut(tween(120)),
            ) {
                KavButton(
                    if (all) T("Hide schedule", "הסתרת לוח הזמנים") else T("Today's schedule", "לוח הזמנים להיום"),
                    { all = !all }, style = ButtonStyle.Secondary, modifier = Modifier.padding(end = K.gap2),
                )
            }
            if (board != null) KavButton(T("Stop board", "לוח התחנה"), board, style = ButtonStyle.Secondary,
                modifier = Modifier.padding(end = K.gap2))
            getOff?.let { KavButton(T("Get off here", "ירידה כאן"), it, style = ButtonStyle.Secondary) }
        }
    }
}

// "From" and a source's name in Hebrew: joined straight onto a Latin name ("מKav"), with a maqaf before a Hebrew one.
internal fun fromHe(name: String): String = if (name.first() in 'A'..'Z' || name.first() in 'a'..'z') "מ$name" else "מ־$name"

// A Hebrew prefix and a name that may be in either language (a stop's, as the stop names are set): straight onto a
// Latin one ("בIbn Gabirol"), with the mark before a Hebrew one, as before.
internal fun heJoin(prefix: String, name: String, mark: String = "-"): String = prefix + heMark(name, mark) + name

// The mark between a Hebrew prefix and that name: none before a Latin one.
internal fun heMark(name: String, mark: String = "-"): String =
    if (name.firstOrNull()?.let { it in 'A'..'Z' || it in 'a'..'z' } == true) "" else mark

// A line opened from elsewhere (a stop's board or a trip): the provider's when the timetable is a
// provider's that lists it, else the week's. Opens the Lines tab.
// A line's page opened by a tap: an extension holding "line.open" goes first (ext/Actions.kt).
internal fun openTimetableLine(model: KavModel, route: Int, stop: Int) {
    if (!lineTaken(model, model.net?.rShort?.getOrNull(route), stop)) openTimetableLineOwn(model, route, stop)
}

internal fun openTimetableLineOwn(model: KavModel, route: Int, stop: Int) {
    model.rememberReturn(uk.noammm.kav.Tab.Lines)
    model.scheduleLine = null
    model.lineFocusStop = stop; model.lineRoute = route; model.tab = uk.noammm.kav.Tab.Lines
}

// The time, every second, while its screen shows: a tab behind another, or Kav away, doesn't tick.
@Composable
@android.annotation.SuppressLint("ProduceStateDoesNotAssignValue")
internal fun rememberNow(): Long {
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    return produceState(System.currentTimeMillis(), lifecycle) {
        lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            while (true) { value = System.currentTimeMillis(); delay(1000) }
        }
    }.value
}
