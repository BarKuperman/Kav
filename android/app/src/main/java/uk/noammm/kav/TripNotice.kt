package uk.noammm.kav

import android.graphics.Bitmap
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.graphics.ColorUtils
import uk.noammm.kav.data.Transit
import uk.noammm.kav.ui.Fix
import uk.noammm.kav.ui.K
import uk.noammm.kav.ui.Mode
import uk.noammm.kav.ui.placeLabel
import uk.noammm.kav.ui.Step
import uk.noammm.kav.ui.T
import uk.noammm.kav.ui.aboard
import uk.noammm.kav.ui.RideAlong
import uk.noammm.kav.ui.WalkAlong
import uk.noammm.kav.ui.boardingChoice
import uk.noammm.kav.ui.buildSteps
import uk.noammm.kav.ui.chosenLegs
import uk.noammm.kav.ui.clockFormat
import uk.noammm.kav.ui.distanceLabel
import uk.noammm.kav.ui.distanceTo
import uk.noammm.kav.ui.distanceToPath
import uk.noammm.kav.ui.drawModeMark
import uk.noammm.kav.ui.drawWalker
import uk.noammm.kav.ui.isFresh
import uk.noammm.kav.ui.legMode
import uk.noammm.kav.ui.earlyLabel
import uk.noammm.kav.ui.lateLabel
import uk.noammm.kav.ui.nextTurn
import uk.noammm.kav.ui.turnText
import uk.noammm.kav.ui.walkTo
import uk.noammm.kav.ui.busOn
import uk.noammm.kav.ui.minsLeft
import uk.noammm.kav.ui.minutesToAlight
import uk.noammm.kav.ui.leaveTime
import uk.noammm.kav.ui.leavesNow
import uk.noammm.kav.ui.platformChange
import uk.noammm.kav.ui.rideTimes
import uk.noammm.kav.ui.riderTrip
import uk.noammm.kav.ui.modeName
import uk.noammm.kav.ui.pathLength
import uk.noammm.kav.ui.routeTints
import uk.noammm.kav.ui.stopAlongs
import uk.noammm.kav.ui.stopsProgress
import uk.noammm.kav.ui.tripArrival
import uk.noammm.kav.ui.whenLabel
import java.util.Date
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import uk.noammm.kav.ui.cutTrip
import uk.noammm.kav.ui.endLabel
import uk.noammm.kav.ui.steps

internal data class Glyph(val mode: Mode?, val here: Boolean = false)

internal data class TripNotice(
    val title: String,
    val text: String,
    val arrive: String,
    val chip: String,
    val parts: List<Pair<Int, Int>>,
    val progress: Int,
    val glyph: Glyph,
    val tint: Int,
    // The time the title and chip give (when the bus leaves your stop, or gets you to the one you get off at) as the
    // title writes it, and how live it is, for the picture-in-picture to colour it as the search results do.
    val dueText: String = "",
    val due: Transit.Departure? = null,
    // The rides' stops on the picture-in-picture's bar, where each is and its colour: grey once passed, like the road behind.
    val stops: List<Pair<Int, Int>> = emptyList(),
    // Shorter ways to write arrive, for when its words don't fit where Android puts them (arrivalLine): on a 12-hour
    // clock the words without AM or PM, then an arrow before the time (arriveTime). Never the time alone: after the
    // title's dot a bare time reads as when the notification came.
    val arriveShort: List<String> = emptyList(),
    val arriveTime: String = "",
    // text for the small picture-in-picture window, which has little room and a chip whose color already says how live
    // the time is: waiting, the stop and its platform; riding, only the stops left.
    val brief: String = text,
) {
    val max get() = parts.sumOf { it.first }
}

private val TRAVELLED get() = K.routeIdle.toArgb()
private val WALK get() = K.muted.toArgb()

private class Run(
    val step: Int,
    val shape: List<Pair<Double, Double>>,
    val metres: Double,
    val dep: Long,
    val arr: Long,
    val colour: Int,
    val walk: Boolean,
    val ride: Transit.Leg? = null,
)

private class Say(
    val title: String, val text: String, val chip: String, val glyph: Glyph, val tint: Int,
    val dueText: String = "", val due: Transit.Departure? = null, val brief: String = text,
)

private fun lengthOf(leg: Transit.Leg): Double =
    pathLength(leg.shape).takeIf { it >= 1.0 }
        ?: leg.meters.toDouble().takeIf { it >= 1.0 }
        ?: max(1.0, (leg.arr - leg.dep) / 60.0 * 250.0)

private fun along(run: Run, live: Fix?, now: Long): Double {
    if (live != null && run.shape.size >= 2 && distanceToPath(live.lat, live.lon, run.shape) < 150) {
        return (if (run.ride != null) RideAlong.of(run.ride, live.lat to live.lon)
            else WalkAlong.of(run.shape, run.dep, live)).coerceIn(0.0, run.metres)
    }
    if (run.walk) return 0.0
    val span = run.arr - run.dep
    return if (span > 0) ((now - run.dep).toDouble() / span).coerceIn(0.0, 1.0) * run.metres else 0.0
}

// When the trip gets there as Kav estimates it now, the notification's "Arrive": on a ride by where it is, otherwise by
// the plan and the live times it has. Extensions are told it too (TripEvents).
internal fun journeyArrival(journey: ActiveJourney, steps: List<Step>, step: Int, fix: Fix?, now: Long): Long {
    val riding = (steps.getOrNull(step) as? Step.Ride)?.let { boardingChoice(it.ride, it.wait, journey.chosen[it.legIndex] ?: 0).first }
    return tripArrival(journey.cutTrip(), journey.resolved, journey.chosen, riding, fix?.takeIf { it.isFresh(now) }, now)
}

internal fun tripNotice(journey: ActiveJourney, current: Int, fix: Fix?, now: Long, accent: Int): TripNotice? {
    val steps = journey.steps()
    if (steps.isEmpty()) return null
    val index = current.coerceIn(0, steps.lastIndex)
    val r = journey.resolved
    val live = fix?.takeIf { it.isFresh(now) }
    fun pick(ride: Transit.Leg, wait: Transit.Leg?, legIndex: Int) =
        boardingChoice(ride, wait, journey.chosen[legIndex] ?: 0)
    val coloured = chosenLegs(journey.cutTrip(), journey.chosen)
        .filter { it.shape.size >= 2 && it.kind != Transit.LegKind.WALK }
    val tints = routeTints(coloured, r)
    fun colourOf(leg: Transit.Leg) = coloured.indexOfFirst { it === leg }.let { if (it < 0) accent else tints[it].toArgb() }

    val runs = steps.mapIndexedNotNull { i, s ->
        val (leg, colour) = when (s) {
            is Step.Walk -> s.leg to WALK
            is Step.Ride -> pick(s.ride, s.wait, s.legIndex).first.let { it to colourOf(it) }
            is Step.Taxi -> s.leg to colourOf(s.leg)
            is Step.Cycle -> s.leg to colourOf(s.leg)
            else -> return@mapIndexedNotNull null
        }
        Run(i, leg.shape, lengthOf(leg), leg.dep, leg.arr, colour, s is Step.Walk, ride = leg.takeIf { s is Step.Ride })
    }
    // Each part of the trip its length on the bar, a walk too: one plain grey stretch.
    val lens = runs.map { max(1, it.metres.roundToInt()) }
    val total = lens.sum().coerceAtLeast(1)
    val runAt = runs.indexOfFirst { it.step == index }
    // On foot, where you were last seen; on board, the timetable keeps the vehicle moving.
    val into = runs.getOrNull(runAt)?.let { along(it, if (it.walk) fix else live, now) } ?: 0.0
    val done = runs.indices.filter { runs[it].step < index }.sumOf { lens[it] }
    val progress = when {
        steps[index] is Step.Arrive -> total
        runAt >= 0 -> (done + into / runs[runAt].metres * lens[runAt]).roundToInt()
        else -> done
    }.coerceIn(0, total)
    val left = runs.getOrNull(runAt)?.let { (it.metres - into).coerceAtLeast(0.0) } ?: 0.0

    val parts = ArrayList<Pair<Int, Int>>()
    fun add(length: Int, colour: Int) {
        if (length > 0) parts.add(length to colour)
    }
    var start = 0
    runs.forEachIndexed { i, run ->
        val end = start + lens[i]
        when {
            end <= progress -> add(lens[i], TRAVELLED)
            start >= progress -> add(lens[i], run.colour)
            else -> { add(progress - start, TRAVELLED); add(end - progress, run.colour) }
        }
        start = end
    }
    if (parts.isEmpty()) add(1, accent)
    val stops = ArrayList<Pair<Int, Int>>()
    var runStart = 0
    runs.forEachIndexed { i, run ->
        val ride = run.ride
        if (ride != null && ride.shape.size >= 2) for (a in stopAlongs(ride) { r.stop(it)?.point }.drop(1)) {
            if (a == null) continue
            val at = runStart + (a / run.metres * lens[i]).roundToInt().coerceIn(0, lens[i])
            stops += at to if (at <= progress) TRAVELLED else run.colour
        }
        runStart += lens[i]
    }

    val hm = clockFormat()
    fun time(utc: Long) = hm.format(Date(utc * 1000))
    fun lineName(ride: Transit.Leg): String {
        val number = ride.shortName.ifBlank { r.line(ride.lineId)?.number.orEmpty() }
        val mode = modeName(legMode(ride, r))
        return if (number.isBlank()) mode else "$mode $number"
    }
    val lastRide = steps.indexOfLast { it is Step.Ride }
    fun place(stop: Int) = r.stopName(stop)?.takeIf { it.isNotBlank() }
        ?: if (index > lastRide) journey.endLabel() else T("your stop", "התחנה שלכם")
    val togo = distanceLabel(left)

    val say = when (val step = steps[index]) {
        // "Now" while leaving now still makes the first ride, as the card says it (leavesNow()), not a time just gone.
        is Step.Start -> {
            val leave = leaveTime(journey.trip, journey.resolved, journey.chosen, now)
            val at = leave?.at ?: step.time
            if (leave?.now ?: leavesNow(journey.trip, now)) Say(
                T("Leave now", "יציאה עכשיו"),
                T("Start from ${placeLabel(step.label)}", "התחלה מ${placeLabel(step.label)}"),
                T("now", "עכשיו"), Glyph(null), accent,
            ) else Say(
                T("Leave at ${time(at)}", "יציאה ב-${time(at)}"),
                T("Start from ${placeLabel(step.label)}", "התחלה מ${placeLabel(step.label)}"),
                time(at), Glyph(null), accent,
            )
        }
        is Step.Walk -> {
            val next = (steps.drop(index + 1).firstOrNull { it is Step.Wait } as? Step.Wait)
                ?.takeIf { step.toRide != null }?.let { pick(it.ride, it.wait, it.legIndex).first }
            Say(
                "$togo · ${place(step.toStop)}",
                next?.let { T("Walk, then ${lineName(it)}", "הליכה, ואז ${lineName(it)}") }
                    ?: T("Walk to your destination", "הליכה אל היעד"),
                togo, Glyph(null), accent,
            )
        }
        is Step.Wait -> {
            val (ride, wait) = pick(step.ride, step.wait, step.legIndex)
            val dep = waitedDeparture(ride, wait, r, now)
            val glyph = Glyph(legMode(ride, r))
            if (dep.status == 3) Say(
                T("${lineName(ride)} is canceled", "${lineName(ride)} מבוטל"),
                // As the app's card says it: with a later bus there known, the route is updated.
                (uk.noammm.kav.ui.replanAlert(journey, index, fix, now)?.text ?: T("Tap for a new route from here", "הקישו למסלול חדש מכאן")) + ".",
                T("Canceled", "בוטל"), glyph, colourOf(ride),
            ) else {
                val mins = minsLeft(dep.timeUtc - now)
                val leaves = whenLabel(dep.timeUtc, now)
                // Another train of the line than the plan's can leave from another platform: its own, when known.
                val platform = if (dep.tripId == ride.tripId || !r.isTrain(ride)) r.platform(ride, wait)
                    else r.live[Transit.ArrivalKey(ride.fromStop, dep.tripId)]?.platform?.ifBlank { null } ?: dep.platform
                val where = listOfNotNull(
                    r.stopName(ride.fromStop)?.takeIf { it.isNotBlank() },
                    platform.takeIf { it.isNotBlank() }?.let { T("Platform $it", "רציף $it") },
                )
                val timed = if (dep.live && r.live[Transit.ArrivalKey(ride.fromStop, dep.tripId)] != null) T("Live", "בזמן אמת") else T("Scheduled", "מתוזמן")
                Say(
                    "${lineName(ride)} · $leaves",
                    (where + timed).joinToString(" · "),
                    if (mins == 0L) T("now", "עכשיו") else T("$mins min", "$mins דק׳"),
                    glyph, colourOf(ride), leaves, dep, brief = where.joinToString(" · "),
                )
            }
        }
        is Step.Ride -> {
            val ride = pick(step.ride, step.wait, step.legIndex).first
            // How long until getting off leads, as on the trip screen: a locked phone shows only this text.
            val mins = minutesToAlight(ride, r, live, now)
            val soon = if (mins <= 0L) T("now", "עכשיו") else T("$mins min", "$mins דק׳")
            // As live as the bus's own time at your stop, else at the ride's stop timed nearest it; with none, the
            // timetable's.
            val bus = riderTrip(ride, r, live, now)?.let { trip ->
                ride.stops.asReversed().firstNotNullOfOrNull { stop -> r.live[Transit.ArrivalKey(stop, trip)]?.takeIf { it.rtUtc > 0 } }
            }
            // Whether the time left goes by the bus's live times (or the rider aboard it) or by the timetable alone, as the
            // trip screen says it: the same stop times the minutes come from.
            val times = rideTimes(ride, r, riderTrip(ride, r, live, now), emptyMap(), live, now)
            val isLive = times.lastOrNull()?.live == true
            // Stops left up to and with the one you get off at, counted as the ride's card counts them down ("Get off in 3
            // stops"): by where the bus is, not by the clock, which a late bus with no live times would run ahead of. Not
            // yet known (before the first stop is passed), the distance.
            val passed = stopsProgress(ride, r.stops, busOn(ride, r, riderTrip(ride, r, live, now)), live, now)
            val stopsLeft = ride.stops.size - passed.toInt()
            val stopsText = when {
                passed < 1f -> togo
                stopsLeft <= 1 -> T("1 stop left", "עוד תחנה אחת")
                else -> T("$stopsLeft stops left", "עוד $stopsLeft תחנות")
            }
            // How late or early the bus the rider is on runs against its own timetable, by its live time at the stop
            // nearest theirs that has one (bus). Not against the plan's time: the rider may be on another bus of the line
            // than the plan's, an earlier one running late. A delay already says the time is live, so it takes the live
            // word's place.
            val offMin = bus?.takeIf { it.staticUtc > 0 }?.let { ((it.rtUtc - it.staticUtc) / 60).toInt() } ?: 0
            val timed = when {
                !isLive -> T("Scheduled", "מתוזמן")
                offMin >= 1 -> lateLabel(offMin)
                offMin <= -1 -> earlyLabel(-offMin)
                else -> T("Live", "בזמן אמת")
            }
            Say(
                "$soon · ${place(ride.toStop)}",
                T("On ${lineName(ride)} · $stopsText · $timed", "ב${lineName(ride)} · $stopsText · $timed"),
                soon, Glyph(legMode(ride, r)), colourOf(ride), soon, bus?.departure() ?: Transit.Departure(ride.tripId, ride.arr),
                brief = stopsText,
            )
        }
        is Step.Taxi -> Say(
            "$togo · ${place(step.leg.toStop)}", T("Take a taxi", "קחו מונית"),
            togo, Glyph(Mode.TAXI), colourOf(step.leg),
        )
        is Step.Cycle -> Say(
            "$togo · ${place(step.leg.toStop)}", T("Cycle", "רכיבה"),
            togo, Glyph(Mode.OTHER), colourOf(step.leg),
        )
        is Step.Arrive -> {
            val away = step.focus.lastOrNull()?.let { end -> live?.distanceTo(end) }
            val here = away == null || away < 40
            Say(
                if (here) T("Arrived · ${step.label}", "הגעתם · ${step.label}") else "${distanceLabel(away!!)} · ${step.label}",
                T("Planned arrival ${time(step.time)}", "הגעה מתוכננת בשעה ${time(step.time)}"),
                if (here) T("Here", "כאן") else distanceLabel(away!!),
                Glyph(null, here = true), accent,
            )
        }
    }
    val arrive = journeyArrival(journey, steps, index, live, now)
    val twelve = uk.noammm.kav.ui.Shown.twelveHour
    val bare = if (!twelve) time(arrive)
        else java.text.SimpleDateFormat("h:mm", java.util.Locale.US).apply { timeZone = hm.timeZone }.format(Date(arrive * 1000))
    return TripNotice(
        say.title, say.text, T("Arrive ${time(arrive)}", "הגעה ב-${time(arrive)}"),
        say.chip, parts, progress, say.glyph, say.tint, dueText = say.dueText, due = say.due, stops = stops,
        arriveShort = if (twelve) listOf(T("Arrive $bare", "הגעה ב-$bare")) else emptyList(), arriveTime = bare,
        brief = say.brief,
    )
}

// The arrival line the notification shows (its sub text). Collapsed to one row, beside the title, Android gives that text
// 72 dp at most and cuts what doesn't fit, before it shortens the title: so the longest of the notice's ways to write it
// that fits there whole, measured by width, and the arrow form if none does (Android may cut it; expanded it is whole).
// The arrow is the one Kav's route cards put between leaving and arriving, pointing the way the row reads: rtlRow when
// Android lays the row out right to left (the phone's own language, not Kav's). An arrow isn't mirrored by the bidi rules,
// so "→" in a right-to-left row would point back at the title.
internal fun arrivalLine(n: TripNotice, width: (String) -> Float, room: Float, rtlRow: Boolean = false): String {
    val arrow = (if (rtlRow) "← " else "→ ") + n.arriveTime
    return (listOf(n.arrive) + n.arriveShort).firstOrNull { width(it) <= room } ?: arrow
}

private val icons = HashMap<List<Any>, Bitmap>()

internal fun trackerIcon(glyph: Glyph, tint: Int): Bitmap = icon(glyph, tint, 96, round = true)

internal fun plateIcon(glyph: Glyph, tint: Int): Bitmap = icon(glyph, tint, 144, round = false)

// In Kav's language's direction, so the walker faces the way the trip's bar fills.
private fun icon(glyph: Glyph, tint: Int, px: Int, round: Boolean): Bitmap = icons.getOrPut(listOf(glyph, tint, px, T.rtl)) {
    val image = ImageBitmap(px, px)
    val ink = if (ColorUtils.calculateLuminance(tint) > 0.55) Color(0xFF141414) else Color.White
    CanvasDrawScope().draw(
        Density(1f), if (T.rtl) LayoutDirection.Rtl else LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(image), Size(px.toFloat(), px.toFloat()),
    ) {
        val centre = Offset(size.width / 2, size.height / 2)
        if (round) {
            drawCircle(Color.White, size.minDimension / 2)
            drawCircle(Color(tint), size.minDimension / 2 * 0.84f)
        } else {
            drawRoundRect(Color(tint), cornerRadius = CornerRadius(size.width * 0.26f))
        }
        val span = size.width * if (round) 0.5f else 0.56f
        val mode = glyph.mode
        when {
            glyph.here -> {
                drawCircle(ink, span * 0.42f, centre, style = Stroke(span * 0.13f))
                drawCircle(ink, span * 0.17f, centre)
            }
            mode == null -> inset((size.width - span) / 2) { drawWalker(ink) }
            else -> drawModeMark(mode, centre, span, ink)
        }
    }
    image.asAndroidBitmap()
}

// until: the time a leave alert's bus leaves, as its text gives it; the alert is kept in the shade no longer (leaveStillDue).
internal class TripAlert(val key: String, val title: String, val text: String, val spoken: String = title, val until: Long = 0) {
    // A walk's turn, said out loud by its own setting (Prefs.spokenTurns).
    val turn get() = key.startsWith(TURN_KEY)
}

internal const val TURN_KEY = "turn-"

// How long after its time a bus that hasn't been boarded counts as gone, and its "is arriving" with it.
private const val LEFT_AFTER_S = 60L

// The bus a wait is for, as the wait card lists it first: the soonest of its line still to come, which can be an earlier
// trip running late rather than the one the plan names. Never a later one than the plan's, which could miss a change
// after it, and never one canceled for the stop; with none, the plan's own, as it was.
internal fun waitedDeparture(ride: Transit.Leg, wait: Transit.Leg?, r: Transit.Resolved, now: Long): Transit.Departure {
    val deps = r.departures(ride, wait, now)
    val planned = deps.firstOrNull { it.tripId == ride.tripId } ?: Transit.Departure(ride.tripId, ride.dep)
    return deps.filter { it.timeUtc >= now - LEFT_AFTER_S && it.timeUtc <= planned.timeUtc && it.status != 3 }
        .minByOrNull { it.timeUtc } ?: planned
}

// Whether the alert given under this key is still about where the trip is, or its step is over and it leaves the shade:
// "is arriving" and a wait's traffic while the rider waits for that ride and it hasn't left, "get off" and a ride's
// traffic while on that ride, a turn while walking, a missed bus until the trip sees the rider on that ride after all. A
// plan that stopped working otherwise and a transfer running out aren't about one step, and stay.
internal fun alertStillDue(key: String, journey: ActiveJourney, current: Int, now: Long, until: Long = 0): Boolean {
    val leg = key.substringAfter('-').toIntOrNull()
    val steps = journey.steps()
    val step = steps.getOrNull(current.coerceIn(0, maxOf(steps.lastIndex, 0)))
    fun waiting() = step is Step.Wait && step.legIndex == leg && run {
        val (ride, wait) = boardingChoice(step.ride, step.wait, journey.chosen[step.legIndex] ?: 0)
        val at = waitedDeparture(ride, wait, journey.resolved, now).timeUtc
        now - at <= LEFT_AFTER_S
    }
    fun riding() = step is Step.Ride && step.legIndex == leg
    return when {
        key.startsWith("wait-") -> waiting()
        key.startsWith("traffic-") -> waiting() || riding()
        key.startsWith("ride-") -> riding()
        key.startsWith(TURN_KEY) -> step is Step.Walk
        key.startsWith("leave-") -> leaveStillDue(journey, current, now, until)
        key.startsWith(GONE_KEY) -> key.removePrefix(GONE_KEY).substringBefore('-').toIntOrNull()?.let { gone ->
            val boarded = steps.indexOfFirst { it is Step.Ride && it.legIndex == gone }
            boarded < 0 || current < boarded
        } ?: true
        else -> true
    }
}

// The alert of a bus the rider missed (Replan's "gone" failure), followed by the ride's leg.
private const val GONE_KEY = "replan-gone-"

// How near a turn its alert comes: a few steps before it.
private const val TURN_AHEAD_M = 25.0
private const val LAST_STRETCH_M = 1_000.0
// A bus's or a tram's: a kilometre of a jammed street is five minutes, and its stops are a few hundred metres apart.
private const val LAST_STRETCH_BUS_M = 400.0
private const val LAST_STRETCH_S = 90.0
private const val TRAFFIC_AHEAD_S = 30 * 60L

internal fun tripAlert(journey: ActiveJourney, current: Int, fix: Fix?, now: Long): TripAlert? {
    val steps = journey.steps()
    if (steps.isEmpty()) return null
    val r = journey.resolved
    return when (val step = steps[current.coerceIn(0, steps.lastIndex)]) {
        // Walking: each turn as the rider reaches it, once. Not at a vehicle's speed: the ride's step ends as the bus comes
        // up to the stop, and a bus driving where the walk goes passed its turns with the rider still aboard.
        is Step.Walk -> {
            val at = fix?.takeIf { it.isFresh(now) && it.speed <= 5f } ?: return null
            val (turn, metres) = nextTurn(step.leg, at) ?: return null
            if (metres > TURN_AHEAD_M) null
            else TripAlert("$TURN_KEY${turn.lat},${turn.lon}", turnText(turn, step.leg), walkTo(step, r))
        }
        is Step.Wait -> {
            val (ride, wait) = boardingChoice(step.ride, step.wait, journey.chosen[step.legIndex] ?: 0)
            val dep = waitedDeparture(ride, wait, r, now)
            val at = dep.timeUtc
            val line = ride.shortName.ifBlank { r.line(ride.lineId)?.number.orEmpty() }
            val where = listOfNotNull(r.stopName(ride.fromStop), whenLabel(at, now)).joinToString(" · ")
            val late = dep.delayed
            when {
                line.isBlank() -> null
                at - now in 0..90 -> TripAlert(
                    "wait-${step.legIndex}", T("$line is arriving", "$line מגיע"), where,
                    T("Line $line is arriving", "קו $line מגיע"),
                )
                // Once per ride, while there is still time to change plans.
                late && at - now in 91..TRAFFIC_AHEAD_S -> TripAlert(
                    "traffic-${step.legIndex}", T("$line is delayed by traffic", "$line מתעכב בגלל עומסי תנועה"), where,
                    T("Line $line is delayed by traffic", "קו $line מתעכב בגלל עומסי תנועה"),
                )
                else -> null
            }
        }
        is Step.Ride -> {
            val ride = boardingChoice(step.ride, step.wait, journey.chosen[step.legIndex] ?: 0).first
            val total = ride.stops.size
            val progress = stopsProgress(ride, r.stops, busOn(ride, r, riderTrip(ride, r, fix, now)), fix, now)
            // A train's next stop can be half an hour away, so the alert also waits for the last stretch: about 90
            // seconds at the current speed, at least a kilometre; 400 m on a bus, where a kilometre crawled along is
            // five minutes. Without every stop's position (saved trips often lack them), the route left must also be
            // shorter than an average gap between stops.
            val located = ride.stops.all { r.stops[it]?.point != null }
            val aboard = fix?.takeIf { total >= 2 && it.isFresh(now) && it.aboard(ride.shape) }
            val left = aboard?.let { pathLength(ride.shape) - RideAlong.of(ride, it.lat to it.lon) }
            // A GPS speed spike must not stretch it: no train here goes faster than 180 km/h.
            val least = if (r.isTrain(ride)) LAST_STRETCH_M else LAST_STRETCH_BUS_M
            val stretch = max(least, (aboard?.speed ?: 0f).coerceAtMost(50f) * LAST_STRETCH_S)
            val nearEnd = when {
                // Going by the vehicle without the rider's own position, the stop before theirs can be half an hour off on a
                // train, so it also waits for the expected arrival there (live, or the plan with its delay) within two minutes.
                // With no vehicle either, by that same time: the plan's alone comes as early as the ride runs late.
                left == null -> if (progress >= 0) total >= 2 && progress >= total - 1f && minutesToAlight(ride, r, fix, now) <= 2
                    else r.alightAt(ride) - now in 0..120
                located -> left <= stretch && progress >= total - 1f
                else -> left <= min(stretch, pathLength(ride.shape) / (total - 1))
            }
            val stop = r.stopName(ride.toStop) ?: journey.endLabel()
            val jammed = (r.live[Transit.ArrivalKey(ride.toStop, ride.tripId)]?.traffic ?: 0) >= 2
            // "The next stop" only when Kav counted every stop to the rider's. Without their positions it goes by
            // distance or time, and a city's last kilometre can hold two or three stops.
            val counted = located && progress >= total - 1f
            val title = if (counted) T("Get off at the next stop", "רדו בתחנה הבאה") else T("Your stop is coming up", "התחנה שלכם מתקרבת")
            // Changing trains there: which platform the next one leaves from, as the ride's card says it.
            val change = platformChange(step, ride, r, journey.chosen)
            when {
                // An English voice can't read the Hebrew most stop names are in.
                nearEnd -> TripAlert(
                    "ride-${step.legIndex}", title, listOfNotNull(stop, change).joinToString(" · "),
                    (if (T.rtl || stop.none { it in '\u0590'..'\u05FF' }) "$title, $stop" else title) + (change?.let { ". $it" } ?: ""),
                )
                jammed -> {
                    val at = clockFormat().format(Date(r.alightAt(ride) * 1000))
                    TripAlert(
                        "traffic-${step.legIndex}", T("Traffic on your ride", "עומסי תנועה בדרך"),
                        T("Getting off around $at · $stop", "ירידה בסביבות $at · $stop"),
                        T("Traffic on your ride. You'll get off around $at", "עומסי תנועה בדרך. תרדו בסביבות $at"),
                    )
                }
                else -> null
            }
        }
        else -> null
    }
}
