package uk.noammm.kav.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.spring
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uk.noammm.kav.data.IsraelRail
import uk.noammm.kav.data.KavLive
import uk.noammm.kav.data.Transit
import uk.noammm.kav.data.Net
import uk.noammm.kav.data.PlanSettings
import uk.noammm.kav.data.RailTrip
import java.util.Date

// The stations a route's trains take, as the railway numbers them: from the first train's to the last one's. And the
// search they're for: way and asked, its Transit.TIME_* and time (0 for now); before, how long the route takes from
// setting out to the first train's station; after, from the last train to the end; board, the time at the stop the
// rider leaves before a train; rideIn, when the route gets to the station where it rides there (a bus doesn't leave
// whenever the rider sets out), 0 where it only walks.
internal class RailPair(
    val from: Int, val to: Int, val fromName: String, val toName: String, val at: Long,
    val way: Int = Transit.TIME_DEPARTURE, val asked: Long = 0, val before: Long = 0, val after: Long = 0, val board: Long = 0,
    val rideIn: Long = 0,
)

// For the first route of the list itself that takes the train, the stations Israel Railways can be asked about. A train
// in the other sections, such as the bike taken along that most plans add, isn't a route the list suggests.
internal fun railPair(
    trips: List<Transit.Itinerary>, r: Transit.Resolved, way: Int = Transit.TIME_DEPARTURE, asked: Long = 0,
    spare: PlanSettings.Spare = PlanSettings.Spare.USUAL,
): RailPair? {
    for (t in trips) {
        if (t.sectionId >= 0 && t.sectionId != Transit.SECTION_MAIN) continue
        val trains = t.rides.filter(r::isTrain)
        if (trains.isEmpty()) continue
        val first = trains.first(); val last = trains.last()
        val from = r.stop(first.fromStop)?.ministryCode()?.let(IsraelRail::stationOf) ?: continue
        val to = r.stop(last.toStop)?.ministryCode()?.let(IsraelRail::stationOf) ?: continue
        if (from == to) continue
        // At the station once the way to it is done, not counting the wait on the platform: from the start, with no way.
        val toStation = t.legs.subList(0, t.legs.indexOf(first))
        val there = toStation.lastOrNull { it.kind != Transit.LegKind.WAIT }?.arr ?: t.dep
        return RailPair(
            from, to, r.stopName(first.fromStop).orEmpty(), r.stopName(last.toStop).orEmpty(), first.dep,
            way, asked, (there - t.dep).coerceAtLeast(0), (t.arr - last.arr).coerceAtLeast(0), RAIL_BOARD.getValue(spare),
            if (toStation.any { it.kind != Transit.LegKind.WALK && it.kind != Transit.LegKind.WAIT }) there else 0,
        )
    }
    return null
}

// The time at the stop before a train, as Kav's server plans with it (server/live.py SPARE, the board slack), and the
// least time it leaves to change trains (TRAIN_CHANGE), whatever the setting, but where the railway boards the next train
// across the same platform island, its own change of two minutes (Tel Aviv HaHagana, Bat Yam to Lod).
private val RAIL_BOARD = mapOf(PlanSettings.Spare.TIGHT to 0L, PlanSettings.Spare.USUAL to 30L, PlanSettings.Spare.RELAXED to 90L)
private const val RAIL_CHANGE = 180L

// A journey whose every change Kav's planner would make too, or is across the platform.
internal fun changesMade(j: IsraelRail.Journey): Boolean =
    j.trains.zipWithNext().all { (a, b) -> b.samePlatform || b.dep - a.arr >= RAIL_CHANGE }

// Three in the morning after a train leaves: where the night of the last way there ends.
private fun nightEnd(at: Long): Long {
    val c = java.util.Calendar.getInstance(ISRAEL).apply { timeInMillis = at * 1000 }
    if (c.get(java.util.Calendar.HOUR_OF_DAY) >= 3) c.add(java.util.Calendar.DAY_OF_MONTH, 1)
    c.set(java.util.Calendar.HOUR_OF_DAY, 3); c.set(java.util.Calendar.MINUTE, 0)
    c.set(java.util.Calendar.SECOND, 0); c.set(java.util.Calendar.MILLISECOND, 0)
    return c.timeInMillis / 1000
}

// The railway's trains for the search, five at most, in the order they leave. Leaving at a time, the first that can
// still be caught from then: the way to the station and the time at the stop after it, and no sooner than the route's
// own ride gets there. Arriving by a time, the last that get there by then with the way on from the station, the
// trains already missed left out; when none does, the next ones, and fits is false. The last way tonight, from a
// little before the route's own train to the night's end, never the next morning's. A change Kav's planner wouldn't
// make is no train, unless it's across the platform.
internal class RailTrains(val trains: List<IsraelRail.Journey>, val fits: Boolean)

internal fun railTrains(pair: RailPair, journeys: List<IsraelRail.Journey>, now: Long): RailTrains {
    val asked = if (pair.asked > 0) pair.asked else now
    val made = journeys.filter(::changesMade)
    return when (pair.way) {
        Transit.TIME_ARRIVAL -> {
            val left = made.filter { it.dep >= now + pair.before + pair.board }
            val inTime = left.filter { it.arr + pair.after <= asked }.takeLast(5)
            if (inTime.isNotEmpty()) RailTrains(inTime, true) else RailTrains(left.take(5), false)
        }
        Transit.TIME_LAST -> RailTrains(made.filter { it.dep >= pair.at - 600 && it.dep < nightEnd(pair.at) }.take(5), true)
        else -> RailTrains(made.filter { it.dep >= maxOf(asked + pair.before, pair.rideIn) + pair.board }.take(5), true)
    }
}

private sealed class RailAnswer {
    object Asking : RailAnswer()
    object Failed : RailAnswer()
    class Found(val journeys: List<IsraelRail.Journey>) : RailAnswer()
}

// Israel Railways' own trains between those stations around the route's time. It opens on a tap, and only then asks the railway: it
// learns the two stations and the day. Once asked, closed, it names the next train, or the last that gets there by the
// time asked.
@Composable
// onJourney: a train route tapped, to open like any other route.
internal fun RailCard(net: Net?, pair: RailPair, modifier: Modifier = Modifier, onJourney: ((IsraelRail.Journey) -> Unit)? = null) {
    val scope = rememberCoroutineScope()
    var answer by remember(pair.from, pair.to, pair.at) { mutableStateOf<RailAnswer?>(null) }
    var open by remember(pair.from, pair.to, pair.at) { mutableStateOf(false) }
    fun ask() {
        answer = RailAnswer.Asking
        scope.launch {
            answer = runCatching { withContext(Dispatchers.IO) { IsraelRail.search(pair.from, pair.to, pair.at * 1000) } }
                .fold({ RailAnswer.Found(it) }, { RailAnswer.Failed })
        }
    }
    val trains = (answer as? RailAnswer.Found)?.journeys?.let { railTrains(pair, it, System.currentTimeMillis() / 1000) }
    val soon = trains?.trains
    val clock = clockFormat()
    Column(modifier.fillMaxWidth().panel(K.rCard).animateContentSize(spring(dampingRatio = 1f, stiffness = 500f))) {
        Row(
            Modifier.fillMaxWidth()
                .clickable(role = Role.Button) {
                    open = !open
                    if (open && (answer == null || answer == RailAnswer.Failed)) ask()
                }
                .padding(K.gap4),
            // The mark and the chevron stay at the top while the words under the title change and wrap.
            verticalAlignment = Alignment.Top,
        ) {
            RailMark(22.dp)
            Spacer(Modifier.width(K.gap3))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(T("Israel Railways", "רכבת ישראל"), fontSize = 15.sp, color = K.text, fontWeight = FontWeight.SemiBold)
                // Arriving by a time, the one to take is the last that gets there.
                val arriving = pair.way == Transit.TIME_ARRIVAL
                val next = if (arriving) soon?.lastOrNull()?.takeIf { trains?.fits == true } else soon?.firstOrNull()
                // Kav's own names for the two stations, as the stop names are set, whichever planner made the trip.
                val from = stationName(net, pair.from).ifBlank { pair.fromName }
                val to = stationName(net, pair.to).ifBlank { pair.toName }
                // Opened or closed, the line under the title fades from one wording to the other as the card's size eases.
                AnimatedContent(
                    if (!open && next != null && arriving) T("Last train in time ${clock.format(Date(next.dep * 1000))}",
                        "הרכבת האחרונה שמגיעה בזמן ב־${clock.format(Date(next.dep * 1000))}")
                    else if (!open && next != null) T("Next train ${clock.format(Date(next.dep * 1000))}",
                        "הרכבת הבאה ב־${clock.format(Date(next.dep * 1000))}")
                    else T("Trains from $from to $to", "רכבות ${heJoin("מ", from, "־")} אל $to"),
                    transitionSpec = {
                        (fadeIn(tween(220)) togetherWith fadeOut(tween(150)))
                            .using(SizeTransform(clip = false) { _, _ -> spring(dampingRatio = 1f, stiffness = 500f) })
                    },
                    label = "railLine",
                ) { line -> Text(line, fontSize = 14.sp, color = K.muted) }
            }
            Spacer(Modifier.width(K.gap2))
            Chevron(open)
        }
        AnimatedVisibility(
            open,
            enter = expandVertically(spring(dampingRatio = 1f, stiffness = 500f)) + fadeIn(tween(220, delayMillis = 60)),
            exit = shrinkVertically(spring(dampingRatio = 1f, stiffness = 500f)) + fadeOut(tween(160)),
        ) {
            Column(
                Modifier.fillMaxWidth().padding(start = K.gap4, end = K.gap4, bottom = K.gap4),
                verticalArrangement = Arrangement.spacedBy(K.gap3),
            ) {
                when (val a = answer) {
                    null, RailAnswer.Asking -> Asking()
                    RailAnswer.Failed -> Chip(T("Couldn't reach Israel Railways · Try again", "לא הצלחנו להגיע לרכבת ישראל · נסו שוב"), false) { ask() }
                    is RailAnswer.Found -> {
                        if (trains?.fits == false && !soon.isNullOrEmpty()) Note(T("No train gets there in time.", "אין רכבת שמגיעה בזמן."))
                        if (soon.isNullOrEmpty()) Note(T("No more trains that day.", "אין עוד רכבות באותו יום."))
                        // Each train set against the whole day's, not just the few shown.
                        val wait = remember(a) { betterToWait(a.journeys.filter(::changesMade)) }
                        // Arriving by a time, the train the closed card names.
                        val lastInTime = soon?.lastOrNull()?.takeIf { pair.way == Transit.TIME_ARRIVAL && trains?.fits == true }
                        soon.orEmpty().forEachIndexed { i, j ->
                            // The row's press shape has the tags' corner: a rounder one cut the first tag, which sits in
                            // the row's bottom corner.
                            Box(
                                Modifier.popIn(i, a).then(
                                    if (onJourney == null) Modifier
                                    else Modifier.clip(RoundedCornerShape(TAG_CORNER)).clickable(role = Role.Button) { onJourney(j) },
                                ),
                            ) { RailJourney(net, j, j in wait, j === lastInTime) }
                        }
                        Text(
                            T("From Israel Railways' own timetable", "מלוח הזמנים של רכבת ישראל"),
                            fontSize = 12.sp, color = K.dim,
                        )
                    }
                }
            }
        }
    }
}

// The railway being asked: a dot breathing beside the words.
@Composable
private fun Asking() {
    val pulse by rememberLivePulse()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(16.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(8.dp).graphicsLayer { scaleX = pulse; scaleY = pulse; alpha = 1.6f - pulse }.clip(CircleShape).background(K.accent))
        }
        Spacer(Modifier.width(K.gap2))
        Text(T("Asking Israel Railways…", "שואלים את רכבת ישראל…"), fontSize = 14.sp, color = K.muted)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RailJourney(net: Net?, j: IsraelRail.Journey, wait: Boolean = false, lastInTime: Boolean = false) {
    val clock = clockFormat()
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                T("${clock.format(Date(j.dep * 1000))} → ${clock.format(Date(j.arr * 1000))}",
                    "${clock.format(Date(j.dep * 1000))} ← ${clock.format(Date(j.arr * 1000))}"),
                style = Mono, fontSize = 17.sp, color = K.text, fontWeight = FontWeight.Medium,
            )
            Spacer(Modifier.weight(1f))
            Text(dur((j.arr - j.dep).toInt()), fontSize = 14.sp, color = K.muted)
        }
        val first = j.trains.first()
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Tag(when (val changes = j.trains.size - 1) {
                0 -> T("Direct", "ישירה")
                1 -> T("1 change", "החלפה אחת")
                else -> T("$changes changes", "$changes החלפות")
            })
            // The train's number, as the railway gives it: there to check against the board, so quiet beside the platform.
            if (first.number > 0) Tag(T("Train ${first.number}", "רכבת ${first.number}"))
            PlatformTag(first.fromPlatform)
            for (t in j.trains.drop(1)) {
                val at = stationName(net, t.from)
                if (at.isNotBlank()) Tag(T("Change at $at", "החלפה ב$at"))
                if (t.samePlatform) Tag(T("Same platform", "באותו רציף")) else PlatformTag(t.fromPlatform)
            }
            if (lastInTime) Tag(T("Last in time", "האחרונה שמגיעה בזמן"), K.accentInk)
            if (wait) Tag(T("Better to wait", "עדיף לחכות"), K.problem)
            val late = j.trains.mapNotNull { it.late }.maxOrNull()
            if (late != null && late > 0) Tag(lateLabel(late), K.critical)
        }
    }
}

private val TAG_CORNER = 6.dp

@Composable
private fun Tag(text: String, color: Color = K.muted) {
    Box(Modifier.panel(TAG_CORNER).padding(horizontal = 6.dp, vertical = 2.dp)) {
        Text(text, fontSize = 12.sp, color = color, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable
private fun Chevron(open: Boolean) {
    val turn by animateFloatAsState(if (open) 180f else 0f, tween(260), label = "railChevron")
    Canvas(Modifier.size(14.dp).graphicsLayer { rotationZ = turn }) {
        val w = size.width
        drawLine(K.muted, Offset(w * .2f, w * .38f), Offset(w * .5f, w * .66f), w * .12f, StrokeCap.Round)
        drawLine(K.muted, Offset(w * .5f, w * .66f), Offset(w * .8f, w * .38f), w * .12f, StrokeCap.Round)
    }
}

// A station's name in Kav's timetable, by the railway's id for it.
private fun stationName(net: Net?, station: Int): String {
    val timetable = net ?: return ""
    val stop = IsraelRail.codeOf(station)?.let { KavLive.stopOfCode(timetable, it) }?.takeIf { it >= 0 } ?: return ""
    return timetable.stopName(stop)
}

// Changing from one train to another at a station, as Better Rail tells it: the platform the next one leaves from, set
// against the one the first comes in at, whether that's across the same platform (the railway says so of its own
// journeys), and the wait between them.
internal class TrainChange(
    val station: String, val inAt: String, val out: String, val across: Boolean, val waitMin: Int,
    // Changing to a light rail or a bus: its own line in words (a light rail has no platform numbers, so its direction).
    val onward: String? = null,
)

// The ride on from a train that isn't a train, in words. A light rail has no platform numbers, so the way it goes, by
// its line's end ("Light rail towards Bat Yam"); a bus by its platform, where the station numbers them. Null when the
// line doesn't say where it ends, or the bus's platform isn't known.
internal fun onwardFromTrain(next: Transit.Leg, nextWait: Transit.Leg?, r: Transit.Resolved): String? =
    if (legMode(next, r) == Mode.TRAM) r.line(next.lineId)?.destination?.takeIf { it.isNotBlank() }
        ?.let { T("Light rail towards $it", "הרכבת הקלה לכיוון $it") }
    else r.platform(next, nextWait).takeIf { it.isNotBlank() }?.let { T("Your bus leaves from platform $it", "האוטובוס יוצא מרציף $it") }

internal fun trainChange(arriving: Transit.Leg, next: Transit.Leg, nextWait: Transit.Leg?, r: Transit.Resolved): TrainChange? {
    if (!r.isTrain(arriving)) return null
    val toTrain = r.isTrain(next)
    // The same station by the ministry's code; an extension's stops only by their own ids.
    val code = r.stop(next.fromStop)?.ministryCode()?.toString()
    val alight = r.stop(arriving.toStop)?.ministryCode()?.toString()
    if (next.fromStop != arriving.toStop && (code.isNullOrBlank() || code != alight)) return null
    val inAt = r.alightPlatform(arriving)
    val out = r.platform(next, nextWait)
    // On to a light rail or a bus with nothing to tell of where it leaves from, the stop's own row says all there is.
    val onward = if (toTrain) null else onwardFromTrain(next, nextWait, r) ?: return null
    val leaves = r.departures(next, nextWait).firstOrNull { it.tripId == next.tripId }?.timeUtc ?: next.dep
    return TrainChange(
        r.stopName(arriving.toStop).orEmpty(), inAt, out,
        across = toTrain && inAt.isNotBlank() && out.isNotBlank() && inAt != out && RailTrip.across(next),
        waitMin = ((leaves - r.alightAt(arriving)) / 60).toInt().coerceAtLeast(1),
        onward = onward,
    )
}

// A change of trains: the station, then a line each for the platform, the way across and the wait.
@Composable
internal fun ChangeBlock(c: TrainChange, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(K.rTile)).background(K.fill).padding(K.gap3),
        verticalArrangement = Arrangement.spacedBy(K.gap1),
    ) {
        if (c.station.isNotBlank()) Text(T("Change at ${c.station}", "החלפה ב${c.station}"), style = K.type.bodyStrong)
        if (c.onward != null && c.inAt.isNotBlank()) ChangeLine(Icons.Rounded.SwapHoriz, T("You arrive on platform ${c.inAt}", "מגיעים לרציף ${c.inAt}"))
        when {
            c.onward != null -> c.onward
            c.out.isBlank() -> null
            c.inAt == c.out -> T("Stay at platform ${c.out}", "יש להישאר ברציף ${c.out}")
            c.inAt.isBlank() -> T("Your next train leaves from platform ${c.out}", "הרכבת הבאה יוצאת מרציף ${c.out}")
            else -> T("Switch to platform ${c.out}", "יש לעבור לרציף ${c.out}")
        }?.let { ChangeLine(Icons.Rounded.SwapHoriz, it) }
        if (c.across) ChangeLine(Icons.AutoMirrored.Rounded.DirectionsWalk, T("Across the platform", "בצד השני של הרציף"))
        ChangeLine(Icons.Rounded.Schedule, T("Wait about ${durMinutes(c.waitMin)}", "זמן המתנה כ-${durMinutes(c.waitMin)}"))
    }
}

@Composable
private fun ChangeLine(icon: ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(K.gap2)) {
        Icon(icon, contentDescription = null, tint = K.textSecondary, modifier = Modifier.size(18.dp))
        Text(text, style = K.type.subhead, color = K.text)
    }
}

// How late a departure runs against its timetable time, in whole minutes, when it does.
internal fun lateBy(d: Transit.Departure): Int? =
    d.takeIf { it.rtUtc > 0 && it.staticUtc > 0 }?.let { ((it.rtUtc - it.staticUtc) / 60).toInt() }?.takeIf { it > 0 }

internal fun lateLabel(minutes: Int): String = T("$minutes min late", "באיחור של $minutes דק׳")
internal fun earlyLabel(minutes: Int): String = T("$minutes min early", "בהקדמה של $minutes דק׳")

// The journeys not worth rushing for, as Better Rail marks them: a train that leaves later gets there no later. Only
// when that train is direct or has fewer changes, so the one thing a rider risks by waiting is the wait itself, never
// a change that is missed. By the times the trains are expected at now, so a later train that runs late enough to
// come in after this one doesn't count.
internal fun betterToWait(journeys: List<IsraelRail.Journey>): Set<IsraelRail.Journey> {
    fun leaves(j: IsraelRail.Journey) = j.dep + (j.trains.first().late ?: 0) * 60
    fun arrives(j: IsraelRail.Journey) = j.arr + (j.trains.last().lateAtEnd ?: 0) * 60
    return journeys.filterTo(HashSet()) { j ->
        journeys.any { o ->
            (o.trains.size == 1 || o.trains.size < j.trains.size) && leaves(o) > leaves(j) && arrives(o) <= arrives(j)
        }
    }
}
