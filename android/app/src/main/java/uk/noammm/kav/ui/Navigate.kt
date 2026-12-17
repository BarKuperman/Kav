@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package uk.noammm.kav.ui

import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import androidx.compose.ui.Alignment
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.ConfirmationNumber
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import uk.noammm.kav.KavModel
import uk.noammm.kav.Prefs
import uk.noammm.kav.data.KavLive
import uk.noammm.kav.data.Transit
import uk.noammm.kav.data.shownName
import java.util.Date
import kotlin.math.roundToInt
import androidx.compose.material.icons.rounded.OutlinedFlag
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.unit.Constraints
import uk.noammm.kav.ActiveJourney
import uk.noammm.kav.TripAlert

private val hm get() = clockFormat()

internal sealed class Step {
    abstract val focus: List<Pair<Double, Double>>

    class Start(
        val label: String, val time: Long, override val focus: List<Pair<Double, Double>>,
        // The first ride, when the trip starts at its stop with no walk to it, with its wait and leg: the card then names
        // that stop, its number and platform, as a walk's card does.
        val board: Transit.Leg? = null, val boardWait: Transit.Leg? = null, val boardLeg: Int = -1,
        // The walk to the first ride, when the route begins with one, for the time to leave.
        val leave: LeavePlan? = null,
    ) : Step()
    class Walk(
        val leg: Transit.Leg, val toStop: Int, val toRide: Transit.Leg?,
        override val focus: List<Pair<Double, Double>>,
        // The wait before that ride and the ride's leg, for the option the rider chose there.
        val toWait: Transit.Leg? = null, val toLeg: Int = -1,
        // The place the trip ends at, for the walk that ends it.
        val toName: String? = null,
        // The trip's legs it is made of.
        val legs: IntRange = IntRange.EMPTY,
    ) : Step()
    class Wait(
        val ride: Transit.Leg, val wait: Transit.Leg?, val legIndex: Int,
        override val focus: List<Pair<Double, Double>>,
        // The ride before it, when the rider changes to this one straight off it.
        val after: Transit.Leg? = null,
    ) : Step()
    class Ride(
        val ride: Transit.Leg, val wait: Transit.Leg?, val legIndex: Int,
        override val focus: List<Pair<Double, Double>>,
        // The ride the rider changes to after this one, waiting for it as its own step would.
        val change: Wait? = null,
    ) : Step()
    class Taxi(val leg: Transit.Leg, override val focus: List<Pair<Double, Double>>) : Step()
    class Cycle(val leg: Transit.Leg, override val focus: List<Pair<Double, Double>>) : Step()
    class Arrive(
        val label: String, val time: Long, override val focus: List<Pair<Double, Double>>,
        // The walk the trip ends with, when it does: the way the place is seen in Street View.
        val walk: List<Pair<Double, Double>> = emptyList(),
    ) : Step()
}

internal fun buildSteps(trip: Transit.Itinerary, fromLabel: String, toLabel: String): List<Step> {
    val all = trip.legs
    val whole = all.flatMap { it.shape }
    val out = ArrayList<Step>()
    out.add(Step.Start(fromLabel, trip.dep, all.firstOrNull { it.shape.isNotEmpty() }?.shape ?: whole, leave = leavePlan(trip)))

    all.forEachIndexed { i, l ->
        when (l.kind) {
            Transit.LegKind.WALK -> {
                val prev = all.getOrNull(i - 1)
                // Walks one after another are one walk, but for the one on from a stop on the way.
                if (prev?.kind == Transit.LegKind.WALK && l.visit == null) return@forEachIndexed
                var mins = 0; var metres = 0; var j = i
                while (j < all.size && all[j].kind == Transit.LegKind.WALK && (j == i || all[j].visit == null)) {
                    mins += all[j].minutes; metres += all[j].meters; j++
                }
                if (mins < 1 && metres <= 30) return@forEachIndexed
                val merged = Transit.Leg(
                    Transit.LegKind.WALK, dep = l.dep, arr = all[j - 1].arr,
                    fromStop = l.fromStop, toStop = all[j - 1].toStop,
                    meters = metres, shape = all.subList(i, j).flatMap { it.shape },
                    turns = all.subList(i, j).flatMap { it.turns },
                )
                val k = (j until all.size).firstOrNull { all[it].kind != Transit.LegKind.WAIT }
                    ?.takeIf { all[it].kind == Transit.LegKind.RIDE }
                // Kav's planner gives a walk no stops of its own: it ends where the next ride boards.
                val to = merged.toStop.takeIf { it >= 0 } ?: k?.let { all[it].fromStop } ?: -1
                out.add(Step.Walk(merged, to, k?.let { all[it] }, merged.shape.ifEmpty { whole },
                    k?.let { all.getOrNull(it - 1)?.takeIf { w -> w.kind == Transit.LegKind.WAIT } }, k ?: -1,
                    toLabel.takeIf { j == all.size }, i until j))
            }
            Transit.LegKind.RIDE -> {
                val wait = all.getOrNull(i - 1)?.takeIf { it.kind == Transit.LegKind.WAIT }
                val j = (i + 1 until all.size).firstOrNull { all[it].kind != Transit.LegKind.WAIT && all[it].kind != Transit.LegKind.WALK }
                val change = j?.takeIf { all[it].kind == Transit.LegKind.RIDE }?.let {
                    Step.Wait(all[it], all.getOrNull(it - 1)?.takeIf { w -> w.kind == Transit.LegKind.WAIT }, it, all[it].shape.take(1))
                }
                // Straight off another ride: only waiting, or a step or two inside the station, between them.
                val before = (i - 1 downTo 0).firstOrNull { k ->
                    val b = all[k]
                    b.kind != Transit.LegKind.WAIT && !(b.kind == Transit.LegKind.WALK && (b.pathway || (b.minutes < 1 && b.meters <= 30)))
                }?.let(all::get)?.takeIf { it.kind == Transit.LegKind.RIDE }
                out.add(Step.Wait(l, wait, i, l.shape.take(1).ifEmpty { whole }, before))
                out.add(Step.Ride(l, wait, i, l.shape.ifEmpty { whole }, change))
            }
            Transit.LegKind.TAXI -> out.add(Step.Taxi(l, l.shape.ifEmpty {
                listOfNotNull(l.taxiPickup, l.taxiDropoff)
            }))
            Transit.LegKind.BIKE -> out.add(Step.Cycle(l, l.shape.ifEmpty { whole }))
            else -> {}
        }
    }
    out.add(Step.Arrive(toLabel, trip.arr, all.lastOrNull { it.shape.isNotEmpty() }?.shape ?: whole,
        all.takeLastWhile { it.kind == Transit.LegKind.WALK }.flatMap { it.shape }))
    (out.getOrNull(1) as? Step.Wait)?.let { first ->
        out[0] = Step.Start(fromLabel, trip.dep, out[0].focus, first.ride, first.wait, first.legIndex)
    }
    return out
}

// A destination changed on the way (the ride card's stop list, "Change destination to here"): the legs up to that
// ride, the ride itself ending at the stop picked. Its arrival there is the plan's, at the plan's pace (the ride card's
// times with nothing live), so the live times and delays that move a ride's plan move this one as they move any other;
// its route line ends at the stop, so what follows it, the camera's focus and where "arrived" is measured from
// (stepTarget) all mean the new end. A stop a line of the ride doesn't stop at leaves that line as it was.
internal fun Transit.Leg.cutAt(stop: Int, r: Transit.Resolved): Transit.Leg {
    val plan = Transit.Resolved(stops = r.stops)
    fun shorter(l: Transit.Leg): Transit.Leg {
        val i = l.stops.indexOf(stop)
        if (i < 1 || i == l.stops.lastIndex) return l
        val at = rideTimes(l, plan, null, r.stops, null, 0).getOrNull(i)?.utc ?: l.arr
        val point = r.stops[stop]?.point
        // The road up to the stop as the ride goes: a road that passes near it twice, round a loop, ends at its own pass.
        val along = if (point != null && l.shape.size >= 2) stopAlongs(l) { r.stops[it]?.point }.getOrNull(i) else null
        val line = if (point != null && along != null) roadTo(l.shape, along) + point else l.shape
        return l.copy(toStop = stop, stops = l.stops.subList(0, i + 1), arr = at, shape = line, alternatives = emptyList())
    }
    val own = shorter(this)
    return if (alternatives.isEmpty()) own else own.copy(alternatives = alternatives.map(::shorter))
}

// A road from its start to metres along it.
private fun roadTo(path: List<Pair<Double, Double>>, metresAlong: Double): List<Pair<Double, Double>> {
    val out = arrayListOf(path.first())
    var walked = 0.0
    for (i in 0 until path.lastIndex) {
        walked += metres(path[i].first, path[i].second, path[i + 1].first, path[i + 1].second)
        if (walked >= metresAlong) break
        out += path[i + 1]
    }
    pointAlong(path, metresAlong)?.let { out += it }
    return out
}

// The shortened trip and its steps, made once for a trip, its change and the line the rider is on: the trip's service,
// notice and alerts each ask for them on every location fix. Nothing in the trip is live, so a journey refreshed with new
// live times keeps it, the same trip object, as an unchanged trip keeps its own. The end's name is read each time (the
// stop's name in Kav's language can come only once the timetable is loaded, after a restart): the steps are made again
// when it changes.
private class CutCache(
    val trip: Transit.Itinerary, val cut: uk.noammm.kav.DestCut, val pick: Int,
    val out: Transit.Itinerary, val label: String, val steps: List<Step>,
)
@Volatile private var cutCache: CutCache? = null

private fun ActiveJourney.cacheCut(c: uk.noammm.kav.DestCut): CutCache {
    val pick = chosen[c.leg] ?: 0
    val kept = cutCache?.takeIf { it.trip === trip && it.cut == c && it.pick == pick }
    val out = kept?.out ?: run {
        val leg = trip.legs.getOrNull(c.leg)?.takeIf { it.kind == Transit.LegKind.RIDE } ?: return@run trip
        val ride = leg.cutAt(c.stop, resolved)
        // The line the rider is on, the one whose stops the stop was picked from, ends there; another line of the ride
        // may not stop there at all.
        val on = boardingChoice(ride, null, pick).first
        if (on.toStop != c.stop) return@run trip
        // When only that line stops there, it stands for the ride, its other lines kept in their places: where the trip
        // ends (Step.Arrive) is its road's end.
        val leg2 = if (ride.toStop == c.stop) ride else on.copy(alternatives = ride.alternatives)
        Transit.Itinerary(
            trip.guid, trip.group, trip.legs.subList(0, c.leg) + leg2, trip.dep, on.arr,
            trip.fare, trip.currency, trip.co2g, trip.accessible, trip.tags, trip.section, trip.sectionId,
            trip.singleFares, trip.provider, trip.policy,
        )
    }
    val label = if (out === trip) toLabel else resolved.stop(c.stop)?.shown() ?: toLabel
    if (kept != null && kept.label == label) return kept
    return CutCache(trip, c, pick, out, label, buildSteps(out, fromLabel, label)).also { cutCache = it }
}

// The trip as it is with its destination changed on the way, or as it was when there's no change (or the stop isn't
// on the ride any more, after the plan was refreshed: the change is left behind rather than cutting another leg).
internal fun ActiveJourney.cutTrip(): Transit.Itinerary = cut?.let { cacheCut(it).out } ?: trip

// Where the trip ends as the rider changed it: that stop's name, else the place it was planned to.
internal fun ActiveJourney.endLabel(): String = cut?.let { cacheCut(it).label } ?: toLabel

// The trip's steps with a destination change on the way applied. Everywhere the trip is followed (the navigation
// screen, its service and notification, alerts, paying, what extensions are told) sees the same shortened route.
internal fun ActiveJourney.steps(): List<Step> = cut?.let { cacheCut(it).steps } ?: buildSteps(trip, fromLabel, toLabel)

// The destination the rider changed to is gone from the plan as it was refreshed (the stop isn't on the ride any
// more), so the trip goes on to where it was planned: said once, rather than the change quietly doing nothing.
internal fun cutLostAlert(journey: ActiveJourney): TripAlert? {
    val c = journey.cut ?: return null
    if (journey.cutTrip() !== journey.trip) return null
    val stop = journey.resolved.stop(c.stop)?.shown()
    return TripAlert("cut-lost",
        T("Back to the planned destination", "חזרה ליעד המתוכנן"),
        if (stop != null) T("The updated route doesn't stop at $stop.", "המסלול המעודכן לא עוצר ב$stop.")
        else T("The updated route doesn't stop there.", "המסלול המעודכן לא עוצר שם."))
}

// Waiting for a train: paid at the station's gates, unless the rider is already inside, off another train.
// What the top bar offers of the trip's paying: the ride's ticket whenever Kav has read it, and Pay only where the card in
// sight has no pay control of its own. A train is paid at the gates by the start, walk and wait cards' own row, in sight,
// and a change between trains is already inside them: the bar never offers paying for one. A bus or a light rail ride has
// no such row before it's boarded, and aboard, the ride card's scrolls away with its stops.
internal fun barPay(pay: uk.noammm.kav.TripPay?): uk.noammm.kav.TripPay? =
    pay?.takeIf { it.ticket != null || it.section != RavPass.Section.TRAIN }

internal fun paysAtGates(step: Step.Wait, ride: Transit.Leg, r: Transit.Resolved): Boolean =
    RavPass.section(ride, r) == RavPass.Section.TRAIN && step.after?.let { RavPass.section(it, r) } != RavPass.Section.TRAIN

// Where a walk step goes: its stop, or the place the trip ends at.
internal fun walkTo(step: Step.Walk, r: Transit.Resolved): String =
    r.stop(step.toStop)?.shown() ?: step.toName ?: T("your stop", "התחנה שלכם")

// A boarding option's outline: the chosen line stands out (white on the dark looks, the strong grey on the light one)
// and the rest stay muted. K.border is white on the dark looks, so it can't be the muted one there.
internal fun choiceOutline(picked: Boolean): Color =
    if (picked) K.accentInk else K.borderStrong

// The option a stored choice means: that one while the leg still offers it, else the first (a refreshed plan can offer
// fewer lines). The card's outline and the planned ride both go by it, so they never disagree.
internal fun boardingIndex(pick: Int, count: Int): Int = if (pick in 0 until count) pick else 0

internal fun boardingChoice(
    ride: Transit.Leg,
    wait: Transit.Leg?,
    pick: Int,
): Pair<Transit.Leg, Transit.Leg?> {
    val options = Transit.boardingOptions(ride, wait)
    return options[boardingIndex(pick, options.size)]
}

internal fun chosenLegs(trip: Transit.Itinerary, chosen: Map<Int, Int>): List<Transit.Leg> =
    trip.legs.mapIndexed { i, l ->
        if (l.kind != Transit.LegKind.RIDE) l else boardingChoice(
            l, trip.legs.getOrNull(i - 1)?.takeIf { it.kind == Transit.LegKind.WAIT }, chosen[i] ?: 0,
        ).first
    }

// When the trip gets there as things stand. On board, the time left on the ride and the plan after it, by the same
// times the ride's card counts down; otherwise the plan, moved by how far its last ride runs from it.
internal fun tripArrival(
    trip: Transit.Itinerary, r: Transit.Resolved, chosen: Map<Int, Int>,
    riding: Transit.Leg? = null, fix: Fix? = null, now: Long = 0, boarding: Pair<Transit.Leg, Transit.Leg?>? = null,
    // Every line the wait for that bus offers, as its card lists them: boarding's alone when not given.
    lines: List<Pair<Transit.Leg, Transit.Leg?>> = listOfNotNull(boarding),
): Long {
    if (riding != null) return now + secondsToAlight(riding, r, fix, now) + (trip.arr - riding.arr)
    val last = chosenLegs(trip, chosen).lastOrNull { it.kind == Transit.LegKind.RIDE }
    val planned = if (last == null) trip.arr else trip.arr + (r.alightAt(last) - last.arr)
    return maxOf(planned, trip.arr + (boarding?.let { (ride, wait) -> waitedOn(ride, wait, lines, r, now) } ?: 0L))
}

// When the trip gets there now, as the top bar shows it: from the bus ridden, else from the bus waited for next.
internal fun liveArrival(
    trip: Transit.Itinerary, steps: List<Step>, current: Int, r: Transit.Resolved, chosen: Map<Int, Int>,
    fix: Fix?, now: Long,
): Long {
    val riding = (steps.getOrNull(current) as? Step.Ride)
        ?.let { boardingChoice(it.ride, it.wait, chosen[it.legIndex] ?: 0).first }
    // The ride walked to or waited for next, before any ride: its wait card's bus is the one taken.
    val waiting = if (riding != null) null else steps.drop(current.coerceAtLeast(0))
        .takeWhile { it !is Step.Ride }.firstOrNull { it is Step.Wait } as? Step.Wait
    val boarding = waiting?.let { boardingChoice(it.ride, it.wait, chosen[it.legIndex] ?: 0) }
    return tripArrival(trip, r, chosen, riding, fix, now, boarding,
        waiting?.let { Transit.boardingOptions(it.ride, it.wait) }.orEmpty())
}

// Waiting for a bus over a minute past its time with nothing saying it's still coming (its own live time at the stop,
// as busGone() reads it), the wait card has left it for the next one it shows, of any line it offers, as the missed
// ride's card counts its next one: how much later that one gets off than the plan's bus (leaving now when none is
// known), else 0.
private fun waitedOn(
    ride: Transit.Leg, wait: Transit.Leg?, lines: List<Pair<Transit.Leg, Transit.Leg?>>, r: Transit.Resolved, now: Long,
): Long {
    val own = r.live[Transit.ArrivalKey(ride.fromStop, ride.tripId)]?.departure()
        ?: r.departures(ride, wait, now).firstOrNull { it.tripId == ride.tripId } ?: Transit.Departure(ride.tripId, ride.dep)
    if (own.timeUtc >= now - 60) return 0L
    val (line, next) = lines.flatMap { (o, w) -> r.departures(o, w, now).map { o to it } }
        .filter { (_, d) -> d.timeUtc >= now - 60 && d.state != Transit.TimeState.CANCELED }
        .minByOrNull { it.second.timeUtc } ?: return now - ride.dep
    return next.timeUtc + (line.arr - line.dep) - ride.arr
}

@Composable
fun StartButton(onClick: () -> Unit) {
    // On a skin, its main button, with that button's ink.
    val piece = K.skin?.let { it["buttonPrimary"] ?: it["button"] }
    val ink = if (piece != null) piece.ink ?: K.text else K.onAccent
    Row(
        Modifier.heightIn(min = 48.dp).clip(K.capsule)
            .then(if (piece != null) Modifier.skin(piece) else Modifier.background(K.live))
            .clickable(onClick = onClick).padding(horizontal = K.gap5),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Canvas(Modifier.size(13.dp)) {
            val w = size.width; val h = size.height
            drawPath(
                Path().apply {
                    moveTo(w * .18f, h * .12f); lineTo(w * .90f, h * .50f)
                    lineTo(w * .18f, h * .88f); close()
                },
                ink,
            )
        }
        Spacer(Modifier.width(9.dp))
        Text(T("Start", "התחלה"), fontSize = 14.sp, color = ink, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun NavigateScreen(
    model: KavModel,
    trip: Transit.Itinerary,
    r: Transit.Resolved,
    fromLabel: String,
    toLabel: String,
    onStop: () -> Unit,
    onExit: () -> Unit = onStop,
    onPlan: () -> Unit = onExit,
) {
    val now by produceState(System.currentTimeMillis() / 1000) {
        while (true) { kotlinx.coroutines.delay(1000); value = System.currentTimeMillis() / 1000 }
    }
    val journey = model.activeJourney?.takeIf { it.trip === trip }
    val steps = remember(trip, fromLabel, toLabel, journey?.cut) { journey?.steps() ?: buildSteps(trip, fromLabel, toLabel) }
    // The route with a destination changed on the way: what the map draws, the arrival counted down and the bus
    // followed all mean the shortened trip.
    val shown = remember(trip, journey?.cut) { journey?.cutTrip() ?: trip }
    // Ended elsewhere (arrived, or the notification's End trip), the screen leaves as its own End trip does.
    val wasActive = remember(trip) { booleanArrayOf(false) }
    if (journey != null) wasActive[0] = true
    LaunchedEffect(journey == null) { if (journey == null && wasActive[0]) onStop() }
    val chosen: Map<Int, Int> = journey?.chosen ?: emptyMap()
    fun choose(leg: Int, option: Int) {
        model.activeJourney?.takeIf { it.trip === trip }?.let { model.activeJourney = it.copy(chosen = it.chosen + (leg to option)) }
    }
    val here = model.here
    val fix = model.fix
    // Where the map shows and follows you: the last sharp fix, or a rough one that came well after it.
    val seen = model.roughFix?.takeIf { rough -> fix == null || rough.at > fix.at + 10 } ?: fix
    val currentStep = model.journeyStep.coerceIn(0, steps.lastIndex)
    // The top bar's pay button, for the ride the trip notification pays for (tripPay): its ticket once Kav has read one for
    // it, else the pay app where the card has no pay control of its own (barPay).
    val liveNow = liveTickets()
    val payNow = remember(journey, currentStep, liveNow, Shown.payments, fix) {
        if (journey == null || !Shown.payments) null else barPay(uk.noammm.kav.tripPay(journey, currentStep, liveNow, System.currentTimeMillis(), fix))
    }
    // The current step's ride card has its own pay or ticket button in sight (StepCard onPayInSight).
    var cardPay by remember(currentStep) { mutableStateOf(false) }
    // The ride waited for now, or next before any ride (walking to the stop counts), whichever page is looked at: on the
    // map its bus is the soonest of its line to come.
    val waitingFor = steps.drop(currentStep).takeWhile { it !is Step.Ride }.firstOrNull { it is Step.Wait }
        ?.let { it as Step.Wait }?.let { boardingChoice(it.ride, it.wait, chosen[it.legIndex] ?: 0) }
    // The vehicle tapped on the map: its card takes the step cards' place until closed.
    var tappedBus by remember(trip) { mutableStateOf<Long?>(null) }
    val bus = chosenLegs(shown, chosen).firstOrNull { it.kind == Transit.LegKind.RIDE && shownArrival(it, waitingFor, r, now)?.tripId == tappedBus }
        ?.let { leg -> shownArrival(leg, waitingFor, r, now)?.takeIf { it.hasLocation }?.let { leg to it } }
    val pager = rememberPagerState(initialPage = currentStep) { steps.size }
    LaunchedEffect(currentStep) { pager.animateScrollToPage(currentStep) }
    // The card on screen, for extensions following the trip: the page the cards settled on, -1 once navigation leaves.
    LaunchedEffect(pager, journey != null) {
        if (journey == null) { model.journeyShown = -1; return@LaunchedEffect }
        snapshotFlow { pager.settledPage }.collect { model.journeyShown = it }
    }
    DisposableEffect(pager) { onDispose { model.journeyShown = -1 } }
    // Derived, so the screen and its map are composed again only when following changes, not at each page the pager
    // passes.
    val following by remember(currentStep, steps) {
        derivedStateOf {
            pager.settledPage == currentStep || pager.targetPage == currentStep ||
                (steps.getOrNull(currentStep) is Step.Start && pager.settledPage == currentStep + 1)
        }
    }
    val scope = rememberCoroutineScope()
    // Keep timetable failures for this step. An off-route warning clears when the rider returns.
    // The ride waited for once seen gone stays so while the trip waits for it (rideGone).
    var goneBefore by remember(trip) { mutableLongStateOf(0L) }
    val gone = remember(trip, r, chosen, currentStep, fix, now / 5, goneBefore) {
        if (journey == null) 0L else rideGone(goneBefore, steps, currentStep, r, chosen, fix, now)
    }
    SideEffect { goneBefore = gone }
    val failing = remember(trip, r, chosen, currentStep, fix, now / 5, gone) {
        if (journey == null) null else planFailure(steps, currentStep, trip, r, chosen, fix, now, gone)
    }
    var held by remember(trip) { mutableStateOf<Pair<Int, Failure>?>(null) }
    SideEffect { held = retainedFailure(held, currentStep, failing) }
    var kept by remember(trip) { mutableStateOf(emptySet<String>()) }
    // A walk whose ride can't be made from where the rider went (detour()): asked about as being off the route is.
    var asked by remember(trip, currentStep) { mutableStateOf<Failure?>(null) }
    val failure = (failing ?: held?.takeIf { it.first == currentStep }?.second ?: asked)?.takeIf { it.key !in kept }
    // A missed ride the plan goes on without: a line on its wait card, not the problem card. Not while a problem shows.
    val missed = remember(trip, r, currentStep, fix, now / 5, gone) {
        if (journey == null) null else missedKept(steps, currentStep, trip, r, fix, now, gone)
    }
    var replanning by remember(trip) { mutableStateOf(false) }
    var replanFailed by remember(trip) { mutableStateOf(false) }
    // On a walk, the sharp fixes in a row off the route (offWalk), and off the walk's own path (aside). Far off the
    // route, the card asks; keeping the route there, or where the walk's ride can't be made, keeps it until the rider is
    // back on the route and off it again.
    val walking = steps.getOrNull(currentStep) is Step.Walk
    var offWalk by remember(trip, currentStep) { mutableStateOf(OffWalk()) }
    var aside by remember(trip, currentStep) { mutableStateOf(OffWalk()) }
    if (walking) SideEffect {
        val w = offWalk(offWalk, fix, failing?.kind == Broken.OFF_ROUTE, now)
        if (w != offWalk && w.fixes == 0 && "off-$currentStep" in kept) kept = kept - "off-$currentStep"
        offWalk = w
        val a = offWalk(aside, fix, fix != null && offWalkPath(steps[currentStep], fix), now)
        if (a != aside && a.fixes == 0) { kept = kept - "aside-$currentStep"; asked = null }
        aside = a
    }
    // A small detour on the walk (offWalkPath): the walk follows the rider by itself, with nothing to tap, its ride and
    // the rest of the trip as they were (detour()). Not while a card is up, nor while a vehicle's card is open, whose
    // trip would close it; one new walk at most every DETOUR_EVERY_S, a failed one included.
    var lastDetour by remember { mutableLongStateOf(0L) }
    var detouring by remember { mutableStateOf(false) }
    val detourDue = walking && journey != null && aside.sure && failing == null && failure == null && "aside-$currentStep" !in kept &&
        !replanning && !detouring && tappedBus == null && now - lastDetour >= DETOUR_EVERY_S
    LaunchedEffect(detourDue) {
        if (!detourDue) return@LaunchedEffect
        val current = journey ?: return@LaunchedEffect
        val at = fix ?: return@LaunchedEffect
        val step = currentStep
        val to = (steps[step] as? Step.Walk)?.let { detourTarget(it, trip) } ?: return@LaunchedEffect
        detouring = true; lastDetour = now
        scope.launch {
            val here = at.lat to at.lon
            val walk = withContext(Dispatchers.IO) { runCatching { walkFromHere(trip, here, to, routeTypesFor(model.filters)) }.getOrNull() }
            detouring = false
            // The trip moved on, or was planned again or ended, while it asked: the walk was for a step no longer there.
            if (model.activeJourney !== current || model.journeyStep != step || walk == null) return@launch
            when (val d = detour(trip, steps, step, walk, here, r, chosen, System.currentTimeMillis() / 1000)) {
                is Detour.Follow -> model.activeJourney = current.copy(trip = d.trip, before = current.before + trip, cut = null)
                is Detour.Ask -> asked = d.failure
                null -> {}
            }
        }
    }
    // One tap: the planner's first route from where the failure says, and the trip goes on with it.
    fun replan(f: Failure) {
        val current = model.activeJourney?.takeIf { it.trip === trip } ?: return
        val step = currentStep
        replanning = true; replanFailed = false
        scope.launch {
            val next = withContext(Dispatchers.IO) { runCatching { replanned(current, f.from, routeTypesFor(model.filters), step) }.getOrNull() }
            replanning = false
            // The trip moved on, or was ended, while it planned: the new route was planned for a trip no longer there.
            if (model.activeJourney?.trip !== trip) return@launch
            // Kept while it planned: the rider stays on this route.
            if (f.key in kept) return@launch
            if (next == null) { replanFailed = true; return@launch }
            model.journeyStep = next.second
            model.activeJourney = next.first
        }
    }
    // The rider's taps here by name (ext/Actions.kt), and Kav's own of each for Kav.kavAction, set again as the screen
    // changes so they act on the step and the problem shown now.
    val ctx = androidx.compose.ui.platform.LocalContext.current
    fun tripArgs() = org.json.JSONObject().put("trip", uk.noammm.kav.ext.Slots.trip(shown, r))
    // A problem's times as Kav's warning says them (null when not known): when the rider gets to the change, when the
    // bus they can't take leaves and the next one they can; and that bus, the one the rider chose there.
    fun failureArgs(f: Failure) = tripArgs().put("reason", f.kind.name.lowercase()).put("key", f.key)
        .put("arrive", f.arrive.takeIf { it > 0 } ?: org.json.JSONObject.NULL)
        .put("leaves", f.leaves.takeIf { it > 0 } ?: org.json.JSONObject.NULL)
        .put("next", f.next.takeIf { it > 0 } ?: org.json.JSONObject.NULL)
        .put("missed", f.missed?.let { uk.noammm.kav.ext.Pipeline.legJson(it, r) } ?: org.json.JSONObject.NULL)
    // Under the step dots (nav.banner): the step the rider is on, its kind, and its leg with the leg's index when it has
    // one; and the step card the rider swiped to (shown).
    fun bannerArgs(): org.json.JSONObject {
        val s = steps.getOrNull(currentStep)
        val leg = uk.noammm.kav.ext.TripEvents.legOf(s, chosen)
        return tripArgs().put("step", currentStep).put("kind", uk.noammm.kav.ext.TripEvents.kind(s))
            .put("leg", leg?.let { uk.noammm.kav.ext.Pipeline.legJson(it, r) } ?: org.json.JSONObject.NULL)
            .put("index", uk.noammm.kav.ext.TripEvents.legIndex(s, trip)).put("shown", pager.settledPage)
    }
    fun showStep(step: Int) { scope.launch { pager.animateScrollToPage(step) } }
    fun keep(f: Failure) { kept = kept + f.key; replanFailed = false }
    fun stepTapped(step: Int) {
        if (step !in steps.indices) return
        if (!uk.noammm.kav.ext.Actions.take(ctx, "nav.step") { tripArgs().put("step", step).put("current", currentStep).put("steps", steps.size) }) showStep(step)
    }
    fun busTapped(leg: Int, option: Int) {
        if (!uk.noammm.kav.ext.Actions.take(ctx, "nav.board.select") { tripArgs().put("leg", leg).put("option", option) }) choose(leg, option)
    }
    SideEffect {
        uk.noammm.kav.ext.Actions.own("nav.step") { _, a -> a.optInt("step", -1).takeIf { it in steps.indices }?.let(::showStep) }
        uk.noammm.kav.ext.Actions.own("nav.board.select") { _, a -> a.optInt("leg", -1).takeIf { it >= 0 }?.let { choose(it, a.optInt("option", 0)) } }
        uk.noammm.kav.ext.Actions.own("nav.replan") { _, _ -> failure?.let(::replan) }
        uk.noammm.kav.ext.Actions.own("nav.replan.keep") { _, _ -> failure?.let(::keep) }
    }
    fun replanTapped(f: Failure) { if (!uk.noammm.kav.ext.Actions.take(ctx, "nav.replan") { failureArgs(f) }) replan(f) }
    fun keepTapped(f: Failure) { if (!uk.noammm.kav.ext.Actions.take(ctx, "nav.replan.keep") { failureArgs(f) }) keep(f) }

    // The trip's voice (OnTheWayChoices), in a sheet from the header.
    var tripSettings by remember { mutableStateOf(false) }
    var confirmEnd by remember { mutableStateOf(false) }
    // A stop tapped on the ride being ridden, to change the destination to (StepCard's pickStop), awaiting its confirm.
    var cutAsk by remember(trip) { mutableStateOf<uk.noammm.kav.DestCut?>(null) }
    val stopNow = onStop
    val onStop: () -> Unit = { if (Prefs.confirmEndTrip(ctx)) confirmEnd = true else stopNow() }
    var voiceChanged by remember { mutableIntStateOf(0) }
    val speaks = remember(voiceChanged) { Prefs.spokenAlerts(ctx) || Prefs.spokenTurns(ctx) }
    val liquid = rememberLiquidBackdrop()
    val bottomInset = LocalBottomBarInset.current
    CompositionLocalProvider(LocalLiquidBackdrop provides liquid) {
        BoxWithConstraints(Modifier.fillMaxSize().background(K.bg)) {
            val contentHeight = (maxHeight - bottomInset).coerceAtLeast(0.dp)
            val compact = contentHeight < 480.dp
            val panelWidth = (maxWidth * .46f).coerceIn(240.dp, 340.dp).coerceAtMost(maxWidth * .60f)
            val cardHeight = (contentHeight * .30f).coerceIn(160.dp, 240.dp)
            var headerHeight by remember { mutableIntStateOf(0) }
            val mapTop = with(LocalDensity.current) { headerHeight.toDp() }.coerceAtLeast(if (compact) 96.dp else 138.dp)
            NavigateMap(shown, r, steps.getOrNull(pager.settledPage), chosen, waitingFor, here, seen, model.heading, now,
                following = following, tapped = tappedBus, onTap = { tappedBus = it },
                riding = steps.getOrNull(currentStep) is Step.Ride,
                modifier = Modifier.fillMaxSize().glassBackdrop(liquid),
                contentPadding = if (compact) PaddingValues(top = mapTop, end = panelWidth, bottom = bottomInset + 12.dp)
                    else PaddingValues(top = mapTop, bottom = cardHeight + 88.dp + bottomInset),
                attribution = compact)

            Column(Modifier.align(Alignment.TopStart).onSizeChanged { headerHeight = it.height }
                .then(if (compact) Modifier.width(maxWidth - panelWidth) else Modifier.fillMaxWidth())) {
                KavPart("nav.header", trip, ::tripArgs) { Row(
                    Modifier.fillMaxWidth().padding(horizontal = K.gap4, vertical = K.gap3).glassSurface()
                        .padding(K.gap2),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    KavIconButton(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, T("Back to home", "חזרה לבית"), onExit,
                        tint = K.text)
                    Spacer(Modifier.width(K.gap3))
                    Column(Modifier.weight(1f)) {
                        val arrive = liveArrival(shown, steps, currentStep, r, chosen, fix, now)
                        Text(T("Trip", "נסיעה"), style = K.type.headline)
                        LiveText("${durMinutes(minsLeft(arrive - now).toInt())} · ${hm.format(Date(arrive * 1000))}",
                            style = K.type.subhead.tabular, maxLines = 1)
                    }
                    // Paid: the ticket and its code in one tap, for an inspector, by the ticket mark Kav's live tickets have. Not yet: the
                    // pay app, as Home's pay button. Never beside the current ride card's own button in sight: one at a
                    // time (Noam, 15 Dec 2026).
                    val barPayNow = payNow?.takeUnless { cardPay && pager.settledPage == currentStep }
                    val lastBarPay = remember { arrayOfNulls<uk.noammm.kav.TripPay>(1) }
                    if (barPayNow != null) lastBarPay[0] = barPayNow
                    androidx.compose.animation.AnimatedVisibility(barPayNow != null,
                        enter = androidx.compose.animation.fadeIn(tween(150)) + androidx.compose.animation.expandHorizontally(spring(dampingRatio = 1f, stiffness = 500f)),
                        exit = androidx.compose.animation.fadeOut(tween(120)) + androidx.compose.animation.shrinkHorizontally(spring(dampingRatio = 1f, stiffness = 500f)),
                    ) { lastBarPay[0]?.let { pay -> Row {
                        val ctx = androidx.compose.ui.platform.LocalContext.current
                        val ticket = pay.ticket
                        if (ticket != null) KavIconButton(Icons.Rounded.ConfirmationNumber, T("Show ticket", "הצגת הכרטיס"), { openTicket(null, ticket) }, tint = K.text)
                        else KavIconButton(Icons.Rounded.QrCodeScanner, when (pay.section) {
                            RavPass.Section.TRAIN -> T("Pay at the train station", "תשלום בתחנת הרכבת")
                            RavPass.Section.LIGHT_RAIL -> T("Pay at the light rail station", "תשלום בתחנת הרכבת הקלה")
                            else -> T("Pay for this ride", "תשלום על הנסיעה")
                        }, { RavPass.open(ctx, pay.section, pay.ride) }, tint = K.text)
                        Spacer(Modifier.width(K.gap3))
                    } } }
                    // Whether Kav speaks on this trip, at a glance; it opens the trip's voice. The speaker faces the
                    // same way in Hebrew as the one in that sheet.
                    CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
                        KavIconButton(if (speaks) Icons.AutoMirrored.Rounded.VolumeUp else Icons.AutoMirrored.Rounded.VolumeOff,
                            T("Voice", "הקראה"), { tripSettings = true }, tint = K.text)
                    }
                    Spacer(Modifier.width(K.gap3))
                    KavIconButton(Icons.AutoMirrored.Rounded.FormatListBulleted, T("Show trip plan", "הצגת המסלול"), onPlan,
                        tint = K.text)
                } }
                if (!compact) {
                    StepStrip(pager, steps.size, currentStep, ::stepTapped)
                    KavPart("nav.banner", listOf(trip, currentStep, chosen, pager.settledPage), ::bannerArgs, inset = K.gap3,
                        surface = Modifier.padding(top = K.gap2).glassSurface(K.rCard)) {}
                }
                // At the top: the step cards' pager reaches up over what's just above it, and would take its taps.
                // The card unfolds under the dots and folds away when the route is kept or a new one is taken, saying
                // what it said to the end; a problem in another's place changes its words, not the card.
                val problem = failure?.let { ShownProblem(it, replanning, replanFailed) }
                val lastProblem = remember { arrayOfNulls<ShownProblem>(1) }
                if (problem != null) lastProblem[0] = problem
                androidx.compose.animation.AnimatedVisibility(problem != null, enter = problemIn, exit = problemOut) {
                    val shown = problem ?: lastProblem[0] ?: return@AnimatedVisibility
                    KavPart("nav.problem", shown.failure.key, { failureArgs(shown.failure) }) {
                        ReplanCard(shown.failure, r, now, shown.planning, shown.failed,
                            onReplan = { if (problem != null) replanTapped(shown.failure) },
                            onKeep = { if (problem != null) keepTapped(shown.failure) })
                    }
                }
            }

            Column(
                if (compact) Modifier.align(Alignment.CenterEnd).width(panelWidth).fillMaxHeight()
                    .padding(top = K.gap3, bottom = bottomInset)
                else Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = bottomInset),
            ) {
                if (compact) {
                    StepStrip(pager, steps.size, currentStep, ::stepTapped)
                    KavPart("nav.banner", listOf(trip, currentStep, chosen, pager.settledPage), ::bannerArgs, inset = K.gap3,
                        surface = Modifier.padding(top = K.gap2).glassSurface(K.rCard)) {}
                    Spacer(Modifier.height(K.gap2))
                } else {
                    // The map's credit sits in the right corner just above the card, whatever the card's height or the
                    // language's direction.
                    MapAttribution(Modifier.align(AbsoluteAlignment.Right).absolutePadding(right = K.gap3 + 6.dp, bottom = 3.dp))
                }
                androidx.compose.animation.AnimatedContent(
                    targetState = bus,
                    contentKey = { it != null },
                    transitionSpec = {
                        (androidx.compose.animation.slideInVertically(tween(260)) { it } + androidx.compose.animation.fadeIn(tween(200))) togetherWith
                            (androidx.compose.animation.slideOutVertically(tween(220)) { it } + androidx.compose.animation.fadeOut(tween(160)))
                    },
                    modifier = if (compact) Modifier.weight(1f) else Modifier,
                    contentAlignment = Alignment.BottomCenter,
                    label = "busCard",
                ) { showing ->
                if (showing != null) {
                    VehicleCard(showing.second, showing.first, r, now, Modifier.padding(horizontal = K.gap4).padding(bottom = K.gap3),
                        onReport = { model.openReport(it) }) { tappedBus = null }
                } else Column(if (compact) Modifier.fillMaxHeight() else Modifier) {
                val ceiling = with(LocalDensity.current) { cardHeight.roundToPx() }
                val pageHeights = remember(steps) { mutableStateMapOf<Int, Int>() }
                val cards = remember { TouchedCards() }
                cards.Settle(pager)
                HorizontalPager(
                    state = pager,
                    modifier = (if (compact) Modifier.weight(1f)
                        else Modifier.pageSized(pager, pageHeights, ceiling, bottom = true)).then(cards.only),
                    contentPadding = PaddingValues(horizontal = K.gap4),
                    pageSpacing = K.gap2,
                    verticalAlignment = Alignment.Bottom,
                    beyondViewportPageCount = 1,
                ) { page ->
                    Column(Modifier.fillMaxWidth().onSizeChanged { pageHeights[page] = it.height }.animateContentSize()) {
                        CurrentStepButton(page, currentStep, shown = page == pager.targetPage, modifier = Modifier.touched(cards, page to 0)) { stepTapped(currentStep) }
                        Box(Modifier.touched(cards, page to 1)) {
                            KavPart("nav.card", page to (page == currentStep), { tripArgs().put("step", page).put("current", currentStep) }) {
                                StepCard(
                                    steps[page], r, active = page == currentStep, now = now,
                                    chosen = chosen, fix = fix,
                                    walkFix = seen.takeIf { journey != null },
                                    onChoose = ::busTapped,
                                    pickStop = { leg, stop -> cutAsk = uk.noammm.kav.DestCut(leg, stop) },
                                    pay = Shown.payments,
                                    report = { model.openReport(it) },
                                    tripArgs = ::tripArgs,
                                    waitNote = if (failure != null) null else missed?.takeIf { it.step == page }?.line,
                                    arrive = liveArrival(shown, steps, currentStep, r, chosen, fix, now),
                                    onPayInSight = if (page == currentStep) ({ cardPay = it }) else null,
                                )
                            }
                        }
                    }
                }
                Row(
                    Modifier.padding(horizontal = K.gap4, vertical = K.gap3).fillMaxWidth().heightIn(min = 52.dp).glassSurface(K.pill(26.dp))
                        .clickable(role = Role.Button, onClick = onStop),
                    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = null, tint = K.critical, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(K.gap2))
                    Text(T("End trip", "סיום נסיעה"), style = K.type.bodyStrong, color = K.critical)
                }
                }
                }
            }
            if (confirmEnd) StartDialog(onDismissRequest = { confirmEnd = false }) { Column(Modifier.fillMaxWidth().panel(K.rCard, solid = true).padding(K.gap5), verticalArrangement = Arrangement.spacedBy(K.gap4)) { Text(T("End the trip?", "לסיים את הנסיעה?"), style = K.type.title); Text(T("The route won't be kept.", "המסלול לא יישמר."), style = K.type.subhead); Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(K.gap2)) { KavButton(T("Keep going", "להמשיך"), { confirmEnd = false }, Modifier.weight(1f).heightIn(min = 52.dp), style = ButtonStyle.Secondary); KavButton(T("End trip", "סיום נסיעה"), { confirmEnd = false; stopNow() }, Modifier.weight(1f).heightIn(min = 52.dp)) } } }
            // "Change destination to here" (the ride's stop list): confirming ends the trip at the stop picked; keeping
            // the route (dismiss, Cancel) leaves the trip exactly as it was.
            cutAsk?.let { asked -> StartDialog(onDismissRequest = { cutAsk = null }) { Column(Modifier.fillMaxWidth().panel(K.rCard, solid = true).padding(K.gap5), verticalArrangement = Arrangement.spacedBy(K.gap4)) { val stop = r.stop(asked.stop)?.shown().orEmpty(); Text(T("End the trip at $stop?", "לסיים את הנסיעה ב$stop?"), style = K.type.title); Text(T("The rest of the route won't be kept.", "שאר המסלול לא יישמר."), style = K.type.subhead); Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(K.gap2)) { KavButton(T("Cancel", "ביטול"), { cutAsk = null }, Modifier.weight(1f).heightIn(min = 52.dp), style = ButtonStyle.Secondary); KavButton(T("End there", "לסיים שם"), { cutAsk = null; model.activeJourney?.takeIf { it.trip === trip }?.let { model.activeJourney = it.copy(cut = asked) } }, Modifier.weight(1f).heightIn(min = 52.dp)) } } } }
            if (tripSettings) BottomSheet({ tripSettings = false }, scrolls = true) { close ->
                SheetHeader(T("Voice", "הקראה"), { close { tripSettings = false } })
                OnTheWayChoices { voiceChanged++ }
            }
        }
    }
}

// The problem the card shows, as it was when last shown: a card that leaves still says it.
private class ShownProblem(val failure: Failure, val planning: Boolean, val failed: Boolean)

// The card and its lines come and go as anything does in place (docs/DESIGN.md, 4.1), unfolding from their top edge.
private val problemIn = androidx.compose.animation.expandVertically(spring(dampingRatio = 1f, stiffness = 500f), expandFrom = Alignment.Top) +
    androidx.compose.animation.fadeIn(tween(200, delayMillis = 60))
private val problemOut = androidx.compose.animation.shrinkVertically(spring(dampingRatio = 1f, stiffness = 500f), shrinkTowards = Alignment.Top) +
    androidx.compose.animation.fadeOut(tween(120))

// The plan stopped working: why, and a new route from here in one tap; the close button keeps the route.
@Composable
private fun ReplanCard(
    failure: Failure, r: Transit.Resolved, now: Long, planning: Boolean, failed: Boolean,
    onReplan: () -> Unit, onKeep: () -> Unit,
) {
    Column(Modifier.padding(horizontal = K.gap4).padding(top = K.gap2).fillMaxWidth().glassSurface(K.rCard).padding(K.gap3)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = K.critical, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(K.gap2))
            ChangingText(failureTitle(failure, r), Modifier.weight(1f)) { Text(it, style = K.type.bodyStrong, color = K.text) }
            KavIconButton(Icons.Rounded.Close, T("Keep this route", "להישאר במסלול הזה"), onKeep, size = 36.dp)
        }
        // A problem in another's place may have this line where the other had none, or none where it had one.
        val text = failureText(failure, r, now)
        val lastText = remember { arrayOfNulls<String>(1) }
        if (text != null) lastText[0] = text
        androidx.compose.animation.AnimatedVisibility(text != null, enter = problemIn, exit = problemOut) {
            LiveText(text ?: lastText[0].orEmpty(), style = K.type.subhead, color = K.textSecondary)
        }
        Spacer(Modifier.height(K.gap2))
        val words = replanWords(failure)
        Row(horizontalArrangement = Arrangement.spacedBy(K.gap2)) {
            Row(
                Modifier.weight(1f).heightIn(min = 48.dp).clip(K.capsule).background(K.live)
                    .clickable(enabled = !planning, role = Role.Button, onClick = onReplan).padding(horizontal = K.gap3),
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
            ) {
                // While the planner is asked, the words stay and a spinner opens beside them, as on Kav's own buttons.
                androidx.compose.animation.AnimatedVisibility(
                    planning,
                    enter = androidx.compose.animation.fadeIn(tween(150)) + androidx.compose.animation.expandHorizontally(spring(dampingRatio = 1f, stiffness = 500f)),
                    exit = androidx.compose.animation.fadeOut(tween(120)) + androidx.compose.animation.shrinkHorizontally(spring(dampingRatio = 1f, stiffness = 500f)),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Spinner(16.dp, track = K.onAccent.copy(alpha = .25f), arc = K.onAccent)
                        Spacer(Modifier.width(K.gap2))
                    }
                }
                ChangingText(words.button) { Text(it, style = K.type.bodyStrong.tabular, color = K.onAccent, maxLines = 1) }
            }
        }
        androidx.compose.animation.AnimatedVisibility(failed, enter = problemIn, exit = problemOut) {
            Text(words.failed, style = K.type.subhead, color = K.critical, modifier = Modifier.padding(top = K.gap1))
        }
    }
}

// shown: the page is the one the pager is going to. As the trip reaches its next step the pager is carried there, and
// the page it leaves showed the button for a moment as it slid away. The button keeps its room while it fades: the
// page is anchored to the bottom, so a height that came and went with the swipe made the card jump up and down.
@Composable
internal fun CurrentStepButton(page: Int, current: Int, shown: Boolean = true, modifier: Modifier = Modifier, onClick: () -> Unit) {
    var back by remember { mutableStateOf(page > current) }
    if (page != current) back = page > current
    if (page == current) return
    val alpha by animateFloatAsState(if (shown) 1f else 0f, tween(if (shown) 200 else 150), label = "currentStepButton")
    Row(Modifier.fillMaxWidth().padding(bottom = K.gap2).graphicsLayer { this.alpha = alpha }
        .then(if (shown) Modifier else Modifier.clearAndSetSemantics { }),
        horizontalArrangement = if (back) Arrangement.Start else Arrangement.End) {
        Row(
            modifier.heightIn(min = 48.dp).glassSurface(K.pill(24.dp))
                .clickable(enabled = shown, role = Role.Button, onClick = onClick)
                .padding(horizontal = K.gap3, vertical = K.gap2),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(K.gap2),
        ) {
            if (back) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, contentDescription = null, tint = K.text, modifier = Modifier.size(20.dp))
            Text(T("Current step", "השלב הנוכחי"), style = K.type.subhead, color = K.text, fontWeight = FontWeight.Medium)
            if (!back) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = K.text, modifier = Modifier.size(20.dp))
        }
    }
}

// The step cards' pager takes touches on its cards and its Current step button only: the room around them (above a card
// shorter than the one beside it, beside the button) is the map's, for a drag to move the map. A layer clipped to
// where the cards are is what a touch misses the pager by, made again in the same layout pass whenever a card moves or
// changes size, so it's right the moment a card is switched to. While the cards slide it's off, and the pager takes its
// whole box as before. (Once it waited for the cards to rest a moment, and a drag right after switching cards still
// moved them.)
private class TouchedCards {
    val placed = HashMap<Any, LayoutCoordinates>()
    val rects = HashMap<Any, Rect>()
    var host: LayoutCoordinates? = null
    var sliding = true
    var region by mutableStateOf<Shape?>(null)

    val only = Modifier.onGloballyPositioned { val first = host == null; host = it; if (first) rebuild() }
        .graphicsLayer { region.let { s -> clip = s != null; shape = s ?: RectangleShape } }

    fun rebuild() {
        val h = host?.takeIf { it.isAttached }
        if (sliding || h == null) { region = null; return }
        val path = Path()
        for (at in placed.values) if (at.isAttached) path.addRect(h.localBoundingBoxOf(at, clipBounds = false).inflate(1f))
        region = GenericShape { _, _ -> addPath(path) }
    }

    // One laid out again in the same place (its text changing as the rider moves, every second) changes nothing.
    fun put(key: Any, at: LayoutCoordinates) {
        placed[key] = at
        val r = host?.takeIf { it.isAttached && at.isAttached }?.localBoundingBoxOf(at, clipBounds = false)
        if (r != null && rects[key] == r) return
        if (r != null) rects[key] = r
        rebuild()
    }

    fun drop(key: Any) { rects.remove(key); if (placed.remove(key) != null) rebuild() }

    @Composable
    fun Settle(pager: PagerState) {
        LaunchedEffect(pager) {
            snapshotFlow { pager.isScrollInProgress || kotlin.math.abs(pager.currentPageOffsetFraction) > 0.001f }.collect {
                sliding = it
                rebuild()
            }
        }
    }
}

private fun Modifier.touched(cards: TouchedCards, key: Any): Modifier = composed {
    DisposableEffect(cards, key) { onDispose { cards.drop(key) } }
    onGloballyPositioned { cards.put(key, it) }
}

@Composable
// The pager's page is read here, so only the strip is composed again as a slide passes from one page to the next.
private fun StepStrip(pager: PagerState, count: Int, live: Int, goTo: (Int) -> Unit) {
    val current = pager.currentPage
    Row(
        Modifier.fillMaxWidth().padding(horizontal = K.gap4).height(48.dp).glassSurface(K.pill(24.dp))
            .padding(horizontal = K.gap1),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Arrow(back = true, enabled = current > 0) { goTo(current - 1) }
        Row(
            Modifier.weight(1f),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (i in 0 until count) {
                val on = i == current
                Box(
                    Modifier.weight(1f).height(44.dp)
                        .semantics { contentDescription = T("Step ${i + 1} of $count", "שלב ${i + 1} מתוך $count"); selected = on }
                        .clickable(role = Role.Button) { goTo(i) },
                    contentAlignment = Alignment.Center,
                ) {
                    StepDot(looked = on, now = i == live)
                }
            }
        }
        Arrow(back = false, enabled = current < count - 1) { goTo(current + 1) }
    }
}

// A step's dot: wider for the step looked at, the accent for the step the rider is on.
@Composable
internal fun StepDot(looked: Boolean, now: Boolean) {
    val width by animateDpAsState(if (looked) 16.dp else 6.dp, spring(dampingRatio = 1f, stiffness = 500f), label = "dot")
    val tint by androidx.compose.animation.animateColorAsState(if (now) K.accent else if (looked) K.text else K.fillStrong, tween(200), label = "dotTint")
    Box(Modifier.padding(horizontal = 3.dp).size(width, 6.dp).clip(K.capsule).background(tint))
}

@Composable
private fun Arrow(back: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(CircleShape)
            .semantics { contentDescription = if (back) T("Previous step", "שלב קודם") else T("Next step", "שלב הבא") }
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (back) Icons.AutoMirrored.Rounded.KeyboardArrowLeft else Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null, tint = if (enabled) K.text else K.textTertiary, modifier = Modifier.size(24.dp),
        )
    }
}

@Composable
internal fun StepCard(
    step: Step,
    r: Transit.Resolved,
    active: Boolean,
    now: Long,
    chosen: Map<Int, Int> = emptyMap(),
    fix: Fix? = null,
    walkFix: Fix? = fix,
    onChoose: (leg: Int, option: Int) -> Unit = { _, _ -> },
    // The ride's paying in Rav-Pass, or its ticket once Kav has one, on its riding card; a train's on the way to its
    // station too.
    pay: Boolean = false,
    // Reporting the bus ridden to the ministry.
    report: ((ReportFor) -> Unit)? = null,
    // The trip under way as its parts are told it (tripArgs): with it, the pay row is the ride.pay part and, on the
    // navigation screen (navParts), extensions' views go in the wait and ride cards (nav.wait.details, nav.ride.details).
    tripArgs: (() -> org.json.JSONObject)? = null,
    navParts: Boolean = true,
    // A missed ride the plan goes on without: the wait card's line about it (missedKept).
    waitNote: String? = null,
    // When the trip gets there now (liveArrival), for the Arrive card; 0 for the plan's time.
    arrive: Long = 0,
    // "Change destination to here": a stop on the ride being ridden tapped, to confirm ending the trip at (StopRail).
    pickStop: ((leg: Int, stop: Int) -> Unit)? = null,
    // Whether the ride card's own pay or ticket button is in sight, as the card scrolls down its stops: the top bar
    // shows its own only while it isn't.
    onPayInSight: ((Boolean) -> Unit)? = null,
) {
    when (step) {
        // The place is the card's first line: a Hebrew header can't end in "from" with its place on the line under it.
        is Step.Start -> Card(T("Start from", "התחלה"), active) {
            val board = step.board
            val stop = board?.let { r.stop(it.fromStop) }
            if (board != null && stop != null) {
                StopLine(
                    stop.shown(), stop.code, legMode(board, r),
                    platform = boardingChoice(board, step.boardWait, chosen[step.boardLeg] ?: 0).let { (ride, wait) -> r.platform(ride, wait) },
                    stopId = board.fromStop,
                    streetView = stop.point?.let { lookAt(it, board, r, stop) },
                )
                Spacer(Modifier.height(K.gap2))
            } else Text(placeLabel(step.label), style = K.type.body, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val leave = step.leave
            // When the time comes, the same line says so, in the card's own ink and heavier, at the same size.
            val leaveNow = T("Leave now", "יציאה עכשיו")
            val leaveLine = if (leave != null && leaveNowDue(leave, r, chosen, now)) leaveNow else {
                val at = if (leave != null) leaveAt(leave, r, chosen, now) else step.time
                T("Leave at ${hm.format(Date(at * 1000))}", "יציאה בשעה ${hm.format(Date(at * 1000))}")
            }
            // As wide as the card, so the line stays where it starts as its words change length.
            ChangingText(leaveLine, Modifier.fillMaxWidth()) {
                val due = it == leaveNow
                Text(it, fontSize = 12.sp, color = if (due) K.text else K.dim, fontWeight = if (due) FontWeight.SemiBold else null)
            }
            // A trip starting at its station: the train is paid at the gates, before its waiting card.
            if (pay && board != null && step.boardLeg >= 0 && RavPass.section(board, r) == RavPass.Section.TRAIN) {
                val ride = boardingChoice(board, step.boardWait, chosen[step.boardLeg] ?: 0).first
                RidePay(ride, r, tripArgs?.let { args -> { args().put("leg", uk.noammm.kav.ext.Pipeline.legJson(ride, r)).put("index", step.boardLeg) } })
            }
        }

        is Step.Arrive -> Card(T("Arrive", "הגעה"), active) {
            // The place itself, as a stop's photo shows the stop: a favourite's icon, a place's photo from Google Maps.
            TripEndRow(rememberTripEnd(step.label, step.focus.lastOrNull())) {
                Text(step.label, style = K.type.body, maxLines = 2, overflow = TextOverflow.Ellipsis)
                LiveText(hm.format(Date((arrive.takeIf { it > 0 } ?: step.time) * 1000)), style = K.type.subhead.tabular)
            }
        }

        is Step.Walk -> {
            val stop = r.stop(step.toStop)
            val distance = remember(step) { WalkDistance(step.leg.shape) }
            val liveWalkFix = walkFix?.takeIf { active && it.isFresh(now) }
            // Keep the plan's time and distance on preview cards. On the current walk, show
            // what is left instead, so the planned time isn't mistaken for a live estimate.
            var remaining by remember(distance) { mutableStateOf<Double?>(null) }
            LaunchedEffect(distance, liveWalkFix) { remaining = liveWalkFix?.let(distance::remaining) }
            val left = remaining.takeIf { liveWalkFix != null }?.let {
                val label = distanceLabel(it)
                T("$label left", "נותרו $label")
            }
            Card(
                T("Walk", "הליכה"),
                active,
                trailing = left ?: listOfNotNull(
                    durMinutes(step.leg.minutes).takeIf { step.leg.minutes >= 1 },
                    distanceLabel(step.leg.meters.toDouble()).takeIf { step.leg.meters > 0 },
                ).joinToString(" · ").ifEmpty { null },
            ) {
                // The walk that ends the trip shows the place it ends at, as the Arrive card does.
                val end = step.toName?.takeIf { step.toStop <= 0 && step.toRide == null }
                if (end != null) TripEndRow(rememberTripEnd(end, step.focus.lastOrNull())) {
                    Text(end, style = K.type.body, maxLines = 2, overflow = TextOverflow.Ellipsis)
                } else StopLine(
                    walkTo(step, r), stop?.code,
                    step.toRide?.let { legMode(it, r) },
                    // The chosen line's platform, from the plan's departures too, as the wait and trip details show it.
                    platform = step.toRide?.let { boardingChoice(it, step.toWait, chosen[step.toLeg] ?: 0) }
                        ?.let { (ride, wait) -> r.platform(ride, wait) }.orEmpty(),
                    stopId = step.toStop,
                    streetView = step.toRide?.let { ride -> stop?.point?.let { lookAt(it, ride, r, stop) } },
                )
                // The walk's next turn, from where the rider is on it, rolling on as they pass each one; only where the
                // rider asked for it (Settings › Trips).
                val ctx = androidx.compose.ui.platform.LocalContext.current
                val turns = remember { Prefs.walkTurnsOnCards(ctx) }
                if (turns) nextTurn(step.leg, fix?.takeIf { active })?.let { (turn, metres) ->
                    Spacer(Modifier.height(K.gap2))
                    LiveText(
                        turnText(turn, step.leg) + if (metres >= 10) " · " + distanceLabel(metres) else "",
                        style = K.type.subhead, color = K.textSecondary,
                    )
                }
                // A train is paid at the station's gates, reached on the way to it: its paying is on this card too.
                val ride = step.toRide
                if (pay && ride != null && step.toLeg >= 0 && RavPass.section(ride, r) == RavPass.Section.TRAIN) {
                    val chosenRide = boardingChoice(ride, step.toWait, chosen[step.toLeg] ?: 0).first
                    RidePay(chosenRide, r, tripArgs?.let { args -> { args().put("leg", uk.noammm.kav.ext.Pipeline.legJson(chosenRide, r)).put("index", step.toLeg) } })
                }
            }
        }

        is Step.Taxi -> Card(T("Take a taxi", "נסיעה במונית"), active, trailing = durMinutes(step.leg.minutes)) {
            Text(T("Continue with Gett", "המשיכו עם Gett"), style = K.type.body)
            Spacer(Modifier.height(K.gap2))
            GettButton(step.leg)
        }

        is Step.Cycle -> Card(cycleLabel(step.leg), active) {
            Text(T("Follow the route to your next stop", "המשיכו במסלול אל התחנה הבאה"), style = K.type.body)
        }

        is Step.Wait -> {
            val options = Transit.boardingOptions(step.ride, step.wait)
            // Each line's next departures, in boardingOrder: the soonest first, again as live times come. The line taken
            // stays the plan's, or the rider's pick.
            val depsOf = options.map { (o, b) ->
                androidx.compose.runtime.key(o.lineId) { rememberLineDepartures(o, b, r, now).filter { it.timeUtc >= now - 60 } }
            }
            val pick = boardingIndex(chosen[step.legIndex] ?: 0, options.size)
            val order = boardingOrder(depsOf)
            val choice = order.size > 1
            Card(if (choice) T("Select a line", "בחרו קו") else T("Wait for", "המתנה ל-"), active) {
                // A missed ride the plan goes on without, said first: under the lines it sat below the card's edge when
                // there were two lines to choose from, or one with a notice. It opens and closes in its place, saying
                // what it said to the end.
                var note by remember { mutableStateOf(waitNote) }
                if (waitNote != null) note = waitNote
                androidx.compose.animation.AnimatedVisibility(waitNote != null, enter = problemIn, exit = problemOut) {
                    Text(note.orEmpty(), style = K.type.subhead, color = K.textSecondary, modifier = Modifier.padding(bottom = K.gap2))
                }
                // The rider can reach the station's gates once this card is up, and the train is paid there before it is
                // picked: its paying first, in sight above the trains.
                val payFor = options[pick].first
                if (pay && paysAtGates(step, payFor, r)) {
                    RidePay(payFor, r, tripArgs?.let { args -> { args().put("leg", uk.noammm.kav.ext.Pipeline.legJson(payFor, r)).put("index", step.legIndex) } }, first = true)
                }
                // Changing trains here: where the next one leaves from, on the card for waiting for it.
                step.after?.let { trainChange(it, options[pick].first, options[pick].second, r) }?.let {
                    ChangeBlock(it)
                    Spacer(Modifier.height(K.gap3))
                }
                order.forEachIndexed { place, index ->
                    val (ride, wait) = options[index]
                    if (place > 0) Spacer(Modifier.height(K.gap2))
                    val picked = index == pick
                    // The pick moves from one line to the other as the map's roads fade. Its colours are read only where
                    // they're drawn, and the card's content is a layer of its own: read here, each frame of the fade
                    // composed both cards again and drew all their text anew.
                    val fill = androidx.compose.animation.animateColorAsState(
                        if (picked) K.plate else K.plate.copy(alpha = 0f), androidx.compose.animation.core.tween(240), label = "pickFill",
                    )
                    val outline = androidx.compose.animation.animateColorAsState(
                        choiceOutline(picked), androidx.compose.animation.core.tween(240), label = "pickOutline",
                    )
                    Column(
                        Modifier.fillMaxWidth()
                            .then(
                                if (choice) Modifier
                                    .clip(RoundedCornerShape(K.rTile))
                                    .drawBehind {
                                        val corner = androidx.compose.ui.geometry.CornerRadius(K.rTile.toPx())
                                        val line = 1.dp.toPx()
                                        drawRoundRect(fill.value, cornerRadius = corner)
                                        drawRoundRect(
                                            outline.value, topLeft = Offset(line / 2, line / 2),
                                            size = androidx.compose.ui.geometry.Size(size.width - line, size.height - line),
                                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(K.rTile.toPx() - line / 2),
                                            style = androidx.compose.ui.graphics.drawscope.Stroke(line),
                                        )
                                    }
                                    .semantics { selected = picked }
                                    .clickable(role = Role.RadioButton) {
                                        onChoose(step.legIndex, index)
                                    }
                                    .graphicsLayer()
                                    .padding(K.gap2)
                                else Modifier,
                            ),
                    ) {
                        // The ride's stops and minutes right after the line's number, and where it goes under them.
                        RideDetails(ride, r, opens = picked || !choice) { LineBadge(ride, r) }
                        Headsign(ride, r, Modifier.padding(top = K.gap1))
                        Spacer(Modifier.height(K.gap2))
                        val platform = r.platform(ride, wait)
                        // A train late by the railway's forecast shows the time it leaves beside its platform (LateTag).
                        val late = if (!r.isTrain(ride)) null
                            else r.departures(ride, wait).firstOrNull { it.tripId == ride.tripId }?.let { d -> lateBy(d)?.let { d to it } }
                        if (platform.isNotBlank() || late != null) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                PlatformTag(platform)
                                late?.let { (d, m) -> LateTag(m, d.rtUtc, d.staticUtc) }
                            }
                            Spacer(Modifier.height(K.gap2))
                        }
                        val lineDeps = depsOf[index]
                        DepartureTimes(lineDeps, now)
                        CrowdMeter(ride, r, lineDeps.firstOrNull())
                        if (tripArgs != null && navParts) KavPart("nav.wait.details", Triple(step.legIndex, index, ride.tripId), {
                            tripArgs().put("leg", uk.noammm.kav.ext.Pipeline.legJson(ride, r)).put("index", step.legIndex).put("option", index)
                        }, ownGap = true) {}
                        AlertRow(lineAlert(r, ride, wait))
                    }
                }
            }
        }

        is Step.Ride -> {
            val (ride, _) = boardingChoice(step.ride, step.wait, chosen[step.legIndex] ?: 0)
            val stops = ride.stops
            val names = r.stops
            val alight = r.stop(ride.toStop) ?: names[ride.toStop]
            // The bus the rider is on, where it is along the ride and when it reaches each stop.
            val trip = riderTrip(ride, r, fix, now)
            val progress = stopsProgress(ride, names, busOn(ride, r, trip), fix, now)
            val times = rideTimes(ride, r, trip, names, fix, now)
            // On board, the time left until the rider's stop; before, how long the ride takes.
            val mins = if (active) minsLeft((times.lastOrNull()?.utc ?: r.alightAt(ride)) - now)
                else ride.minutes.toLong()
            // On board, the stops left to the rider's own, counted down as the bus passes them.
            val left = stops.size - progress.toInt()
            val header = when {
                active && progress >= 1f && left <= 1 -> T("Get off at the next stop", "רדו בתחנה הבאה")
                active && progress >= 1f -> T("Get off in $left stops", "ירידה בעוד $left תחנות")
                stops.size > 1 -> T("Ride ", "נסיעה ") + T.count(stops.size - 1, "1 stop", "תחנה אחת", "stops", "תחנות") + T(" to", "")
                else -> T("Ride to", "נסיעה")
            }
            val scroll = rememberScrollState()
            var railTop by remember { mutableIntStateOf(0) }
            // Room after the last stop, made only when the stop just passed has to reach the card's top on a ride whose
            // stops end too soon for it: the scroll then stops at a whole row, not short of it with a row cut at the top.
            var tail by remember { mutableIntStateOf(0) }
            val pad = with(LocalDensity.current) { K.gap3.roundToPx() }
            val gap = with(LocalDensity.current) { K.gap2.roundToPx() }
            var lineTop by remember { mutableIntStateOf(0) }
            // On board, beside the time left, whether it goes by the bus's live times (or the rider aboard it) or by the
            // timetable alone, as the stops' times below are colored: in the header, which stays as the card follows the bus
            // down its stops.
            val timed = if (times.any { it.live }) T("Live", "בזמן אמת") else T("Scheduled", "מתוזמן")
            Card(header, active, trailing = durMinutes(mins.toInt()) + if (active) " · $timed" else "", scroll = scroll) {
                StopLine(alight?.shown() ?: T("your stop", "התחנה שלכם"), alight?.code, legMode(ride, r), stopId = ride.toStop,
                    streetView = alight?.point?.let { lookAt(it, ride, r, alight) })
                Spacer(Modifier.height(K.gap2))
                // A bus is paid by a button beside its line; what else its paying has (a ticket, a station's words,
                // extensions' views of ride.pay) stays under the line.
                val payAbout = tripArgs?.let { args -> { args().put("leg", uk.noammm.kav.ext.Pipeline.legJson(ride, r)).put("index", step.legIndex) } }
                val payPart = if (pay && payAbout != null) rememberPart("ride.pay", ride, payAbout) else null
                // Its ticket goes by the bus the rider is on, which can be another of the line than the planned one.
                val plate = ridePlate(ride, r, trip)
                val payButton = pay && ridePayButton(ride, r, payPart, plate)
                // A bus paid for: its ticket beside its line where its pay button was, not a card of its own repeating the
                // line under it (Noam, 15 Dec 2026: the ride's card stacked too much).
                val section = RavPass.section(ride, r)
                val ticket = if (pay && Shown.payments && paidOnBoard(section))
                    rideTicket(section, r.line(ride.lineId)?.number, ride.dep * 1000, plate, rideStop(ride, r)) else null
                // In sight while at least half the line's row is above the card's scrolled top.
                var payRowMid by remember { mutableIntStateOf(Int.MAX_VALUE) }
                val rowInSight by remember { derivedStateOf { scroll.value < payRowMid } }
                val payInSight = (payButton || ticket != null) && rowInSight
                if (onPayInSight != null) DisposableEffect(payInSight) { onPayInSight(payInSight); onDispose { onPayInSight(false) } }
                Row(Modifier.onGloballyPositioned { payRowMid = it.positionInParent().y.toInt() + it.size.height / 2; lineTop = it.positionInParent().y.toInt() },
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(K.gap2)) {
                    Box(Modifier.weight(1f)) { LineRow(ride, r) }
                    if (payButton) RidePayButton(ride, r)
                    if (ticket != null) KavIconButton(Icons.Rounded.ConfirmationNumber, T("Show ticket", "הצגת הכרטיס"),
                        { openTicket(null, ticket.key) }, size = 36.dp)
                    if (report != null) rideReport(ride, r, busOn(ride, r, trip), now)?.let { ReportButton { report(it) } }
                }
                if (tripArgs != null && navParts) KavPart("nav.ride.details", step.legIndex to ride.tripId, {
                    tripArgs().put("leg", uk.noammm.kav.ext.Pipeline.legJson(ride, r)).put("index", step.legIndex)
                }, ownGap = true) {}
                // On board, with a change after the ride: how much later the next bus there leaves, if this one is missed.
                if (active) missedChangeNext(step, r, now, times.lastOrNull()?.utc ?: r.alightAt(ride))?.let {
                    LiveText(T("If you miss your change, the next one is $it min later", "אם תפספסו את ההחלפה, היציאה הבאה $it דק׳ אחריה"),
                        style = K.type.subhead, color = K.textSecondary, modifier = Modifier.padding(top = K.gap2))
                }
                // Above the stops, so a long ride's paying is in sight without scrolling.
                if (pay && ticket == null) RidePay(ride, r, payAbout, part = payPart, button = payButton, exit = true, plate = plate)
                if (stops.size > 1) {
                    // The rail draws its first stop 5 dp into its row, hence the 5 dp less above it.
                    if (pay && ticket == null && !(payButton && payPart == null)) {
                        // The pay card already parts the line from the stops: the same gap below it as above.
                        Spacer(Modifier.height(K.gap3 - 5.dp))
                    } else {
                        Spacer(Modifier.height(K.gap2))
                        Box(Modifier.height(1.dp).fillMaxWidth().background(K.border))
                        Spacer(Modifier.height(K.gap2 - 5.dp))
                    }
                    StopRail(
                        stops, names, progress, ride.arr, times,
                        Modifier.onGloballyPositioned { railTop = it.positionInParent().y.toInt() },
                        // Rows in the scrolled body's own pixels, its top padding included; the line's row with the gap above it.
                        follow = if (active) { top, bottom, tops ->
                            val rows = listOf(0, pad + lineTop - gap) + tops.filter { it >= 0 }.map { pad + railTop + it }
                            rideScrollTo(scroll.value, scroll.viewportSize, scroll.maxValue - tail, rows,
                                pad + railTop + top, pad + railTop + bottom)?.let { to ->
                                tail = maxOf(0, to - (scroll.maxValue - tail))
                                // The room is there from the next layout on.
                                kotlinx.coroutines.withTimeoutOrNull(1000) {
                                    snapshotFlow { scroll.maxValue }.first { it >= to }
                                }
                                scroll.animateScrollTo(to)
                            }
                        } else null,
                        pickStop = if (active && pickStop != null) ({ stop -> pickStop(step.legIndex, stop) }) else null,
                    )
                }
                if (tail > 0) Spacer(Modifier.height(with(LocalDensity.current) { tail.toDp() }))
            }
        }
    }
}

// Where the trip ends beside its lines: a favourite's icon, a place's photo from Google Maps.
@Composable
private fun TripEndRow(end: TripEnd?, lines: @Composable ColumnScope.() -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(K.gap2)) {
        // The row's gap and this make the 12 dp a stop's photo keeps from its name.
        if (end != null) { TripEndTile(end); Spacer(Modifier.width(K.gap1)) }
        Column(Modifier.weight(1f), content = lines)
    }
}

@Composable
private fun StopLine(
    name: String, code: String?, mode: Mode?, platform: String = "", stopId: Int = -1,
    streetView: StreetLook? = null,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        val lines: @Composable () -> Unit = {
            Column {
                Text(name, style = K.type.body, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (!code.isNullOrBlank()) Text(T("Stop ", "תחנה ") + code, fontSize = 12.sp, color = K.dim)
            }
        }
        if (mode != null || stopId > 0) MarkedLines(
            stopId, mode, lines, Modifier.weight(1f), photo = streetView?.let { StopLook(it, name) },
        ) {
            if (platform.isNotBlank()) PlatformTag(platform)
        } else Column(Modifier.weight(1f)) {
            lines()
            if (platform.isNotBlank()) {
                Spacer(Modifier.height(K.gap1))
                PlatformTag(platform)
            }
        }
    }
}

// A stop's mark beside its name and number: as tall as those two lines together and centred on them, but never more
// than a one-line name and its number make, so a long name doesn't blow it up. below: the platform, under the lines.
@Composable
private fun MarkedLines(
    stopId: Int, mode: Mode?, lines: @Composable () -> Unit, modifier: Modifier = Modifier,
    photo: StopLook? = null,
    below: @Composable () -> Unit,
) {
    SubcomposeLayout(modifier) { c ->
        val gap = K.gap3.roundToPx()
        val most = 40.dp.roundToPx()
        fun measureLines(mark: Int, key: String) = subcompose(key, lines).first()
            .measure(Constraints(maxWidth = (c.maxWidth - mark - gap).coerceAtLeast(0)))
        // Measured once with a guess at the mark, then again with room for the mark it really gets.
        val first = measureLines(most, "guess")
        val text = measureLines(minOf(first.height, most), "lines")
        val size = minOf(text.height, most)
        val mark = subcompose("mark") {
            StopGlyphOrPhoto(
                stopId, mode?.takeUnless { it == Mode.BUS }, thumb = size.toDp(), mark = size.toDp(),
                opened = !uk.noammm.kav.data.KavPlan.isKav(stopId), photo = photo,
            )
        }.map { it.measure(Constraints.fixed(size, size)) }
        val under = subcompose("below", below).map { it.measure(Constraints(maxWidth = (c.maxWidth - size - gap).coerceAtLeast(0))) }
        val underHeight = under.maxOfOrNull { it.height }?.takeIf { it > 0 }?.let { it + K.gap1.roundToPx() } ?: 0
        layout(c.maxWidth, text.height + underHeight) {
            mark.forEach { it.placeRelative(0, (text.height - size) / 2) }
            text.placeRelative(size + gap, 0)
            under.forEach { it.placeRelative(size + gap, text.height + K.gap1.roundToPx()) }
        }
    }
}

// Where the ride card's body scrolls as a stop is passed, or null to stay, always to a whole row's top (rows: their tops,
// in order): the stop just passed at the top, unless it and the stop the bus is at now are already fully in sight. Where
// the body ends too soon for that (end: its furthest scroll), the last row that still shows the bus's stop, or else the
// first one that does, with room made after the last stop. All in the body's scrolled pixels.
internal fun rideScrollTo(value: Int, viewport: Int, end: Int, rows: List<Int>, passedTop: Int, nowBottom: Int): Int? {
    if (viewport <= 0 || (passedTop >= value && nowBottom <= value + viewport)) return null
    if (passedTop <= end) return passedTop
    val last = rows.lastOrNull { it <= end }
    return if (last != null && nowBottom <= last + viewport) last else rows.firstOrNull { it >= nowBottom - viewport } ?: passedTop
}

// A rail's stops made in each frame while it's made a few at a time: more than its window in a Live card shows.
private const val RAIL_FEW = 8

@Composable
internal fun StopRail(
    stops: List<Int>,
    names: Map<Int, Transit.StopInfo>,
    progress: Float,
    arriveUtc: Long,
    times: List<StopTime> = emptyList(),
    modifier: Modifier = Modifier,
    // Given the passed stop's row top, the foot of the name after it (the stop the bus is at now) and every row's top
    // (-1 for one not laid out yet), in rail pixels.
    follow: (suspend (Int, Int, List<Int>) -> Unit)? = null,
    // Its stops made a few a frame, for a rail in a card that's opening: all of them in its first frame take 36 to 50 ms.
    byFew: Boolean = false,
    // "Change destination to here" on the ride being ridden: the stops still ahead, but where it's boarded and its own
    // end, are tappable; one's tap asks to end the trip there (the active ride card's confirm).
    pickStop: ((Int) -> Unit)? = null,
) {
    var made by remember(stops) { mutableIntStateOf(if (byFew) minOf(stops.size, RAIL_FEW) else stops.size) }
    if (made < stops.size) LaunchedEffect(stops) {
        while (made < stops.size) { withFrameNanos { }; made = minOf(stops.size, made + RAIL_FEW) }
    }
    val centres = remember(stops) { mutableStateListOf<Float>().also { c -> repeat(stops.size) { c.add(Float.NaN) } } }
    val tops = remember(stops) { mutableStateListOf<Int>().also { c -> repeat(stops.size) { c.add(-1) } } }
    val heights = remember(stops) { mutableStateListOf<Int>().also { c -> repeat(stops.size) { c.add(-1) } } }
    val density = LocalDensity.current
    val cap = with(density) { 11.dp.toPx() }
    val passed = (progress.toInt() - 1).coerceIn(0, (stops.size - 1).coerceAtLeast(0))
    val passedTop = tops.getOrElse(passed) { -1 }
    if (follow != null) LaunchedEffect(passed, passedTop >= 0) {
        if (progress >= 1f && passedTop >= 0) {
            // The foot of the name of the stop the bus is at now: its row less the 3 dp under the name.
            val now = (passed + 1).coerceAtMost(stops.lastIndex)
            val foot = with(density) { 3.dp.roundToPx() }
            val bottom = (if (tops[now] >= 0 && heights[now] >= 0) tops[now] + heights[now] else passedTop + heights[passed]) - foot
            follow(passedTop, bottom, tops.toList())
        }
    }
    // The arrow where the ride has got to, pointing the way it goes: about the rail's 20 dp across on any screen, and
    // made again when the look changes, since its colours are drawn into it.
    val bg = K.bg
    val ink = K.text
    val stopArrowImageBitmap = remember(bg, ink, density.density) {
        val up = getArrowBitmap(density.density * .55f)
        Bitmap.createBitmap(up, 0, 0, up.width, up.height, Matrix().apply { postRotate(180f) }, true).asImageBitmap()
    }
    // The rail moves on to a stop it passes rather than jumping there; its names and times ease with it.
    val eased by androidx.compose.animation.core.animateFloatAsState(progress, tween(400), label = "railProgress")
    Box(modifier.fillMaxWidth()) {
        Canvas(Modifier.matchParentSize()) {
            val progress = eased
            val x = if (layoutDirection == LayoutDirection.Rtl) size.width - 10.dp.toPx() else 10.dp.toPx()
            val wide = 3.dp.toPx()
            var decidedSplit = Float.NaN
            for (i in 0 until stops.lastIndex) {
                val y0 = centres.getOrElse(i) { Float.NaN }
                val y1 = centres.getOrElse(i + 1) { Float.NaN }
                if (y0.isNaN() || y1.isNaN() || y1 <= y0) continue
                val f = (progress - (i + 1)).coerceIn(0f, 1f)
                val split = y0 + (y1 - y0) * f
                if (f > 0f) drawLine(K.routeIdle, Offset(x, y0), Offset(x, split), wide)
                if (f < 1f) drawLine(K.route, Offset(x, split), Offset(x, y1), wide)
                if (f > 0f && f < 1f) decidedSplit = split
            }
            stops.forEachIndexed { i, _ ->
                val cy = centres.getOrElse(i) { Float.NaN }
                if (cy.isNaN()) return@forEachIndexed
                val done = progress >= i + 1
                val rad = if (i == 0 || i == stops.lastIndex) 5.dp.toPx() else 3.5.dp.toPx()
                drawCircle(K.bg, rad + 2.dp.toPx(), Offset(x, cy))
                if (done) drawCircle(K.routeIdle, rad, Offset(x, cy))
                else drawCircle(K.route, rad, Offset(x, cy), style = Stroke(2.dp.toPx()))
            }
            if (!decidedSplit.isNaN()) {
                val r = stopArrowImageBitmap.width / 2f + .1f
                drawCircle(K.bg, radius = r, center = Offset(x, decidedSplit), alpha = .5f)
                drawCircle(K.text, radius = r, center = Offset(x, decidedSplit), style = Stroke(2.dp.toPx()))
                drawImage(stopArrowImageBitmap, topLeft = Offset(x - stopArrowImageBitmap.width / 2, decidedSplit - stopArrowImageBitmap.height / 2))
            }
        }
        Column(Modifier.fillMaxWidth()) {
            stops.forEachIndexed { i, id ->
                if (i >= made) return@forEachIndexed
                val last = i == stops.lastIndex
                val done = progress >= i + 1
                val pick = if (pickStop != null && !done && !last && i > 0) id else null
                Row(
                    Modifier.fillMaxWidth()
                        .then(if (pick != null) Modifier.clickable(onClickLabel = T("End the trip here", "לסיים כאן את הנסיעה")) { pickStop?.invoke(pick) } else Modifier)
                        .onGloballyPositioned {
                            centres[i] = it.positionInParent().y + cap.coerceAtMost(it.size.height * .5f)
                            tops[i] = it.positionInParent().y.toInt()
                            heights[i] = it.size.height
                        },
                ) {
                    Spacer(Modifier.width(20.dp + K.gap2))
                    val ink by androidx.compose.animation.animateColorAsState(if (done) K.dim else K.text, tween(240), label = "stopName")
                    Text(
                        names[id]?.shown() ?: "…",
                        style = K.type.subhead,
                        color = ink,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(vertical = 3.dp),
                    )
                    val time = times.getOrNull(i)
                    if (time != null) androidx.compose.animation.AnimatedVisibility(
                        !done, enter = androidx.compose.animation.fadeIn(tween(240)), exit = androidx.compose.animation.fadeOut(tween(240)),
                    ) {
                        LiveText(
                            hm.format(Date(time.utc * 1000)), style = androidx.compose.material3.LocalTextStyle.current.copy(fontSize = 12.sp),
                            color = if (time.live) K.realtime else K.dim, modifier = Modifier.padding(vertical = 3.dp),
                        )
                    }
                    else if (times.isEmpty() && last && arriveUtc > 0) Text(
                        hm.format(Date(arriveUtc * 1000)),
                        fontSize = 12.sp, color = K.dim, modifier = Modifier.padding(vertical = 3.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun LineRow(ride: Transit.Leg, r: Transit.Resolved) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        LineBadge(ride, r)
        Spacer(Modifier.width(K.gap3))
        Headsign(ride, r, Modifier.weight(1f))
    }
}

// Where the line goes, as its sign says: an arrow and the name alone, quieter than the line's number.
@Composable
private fun Headsign(ride: Transit.Leg, r: Transit.Resolved, modifier: Modifier = Modifier) {
    val to = r.line(ride.lineId)?.destination?.ifBlank { null }?.let(::shownName) ?: return
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.AutoMirrored.Rounded.ArrowForward, T("Towards", "לכיוון"), tint = K.textTertiary, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(K.gap1))
        Text("\u2068$to\u2069", style = K.type.subhead, color = K.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun LineBadge(ride: Transit.Leg, r: Transit.Resolved) {
    val info = r.line(ride.lineId)
    val agency = info?.agencyId ?: -1
    val rt = if (info != null) r.routeType(agency) else 3
    val plate = linePlate(rt, agency) { Operators.of(r, agency) }
    // The strip look for buses, when chosen in Settings.
    BadgeLookSwitch(K.lineBadgeAppearance == LineBadgeAppearance.STRIP && modeOf(rt) == Mode.BUS) { strip ->
        if (strip) {
            LinePlateBadge(ride.shortName.ifBlank { null } ?: info?.number?.ifBlank { null } ?: "…", Mode.BUS, plate,
                look = LineBadgeAppearance.STRIP)
        } else Column(
            Modifier.width(IntrinsicSize.Min).clip(RoundedCornerShape(K.rBadge)).background(plate?.fill ?: K.plate)
                .border(1.dp, plate?.edge ?: K.borderStrong, RoundedCornerShape(K.rBadge)),
        ) {
            Row(
                Modifier.padding(start = 6.dp, end = 8.dp, top = 3.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AgencyMark(rt, agency, plate?.ink ?: K.muted, 15.dp)
                Spacer(Modifier.width(5.dp))
                Text(
                    ride.shortName.ifBlank { null } ?: info?.number?.ifBlank { null } ?: "…",
                    fontSize = 16.sp, color = plate?.ink ?: K.text, fontWeight = FontWeight.Medium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 120.dp),
                )
            }
        }
    }
}

@Composable
private fun Card(
    header: String,
    active: Boolean,
    trailing: String? = null,
    scroll: ScrollState = rememberScrollState(),
    body: @Composable ColumnScope.() -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().glassSurface(K.rCard),
    ) {
        // The step coming up takes the accent as the trip reaches it, easing in rather than switching.
        val wash by androidx.compose.animation.animateColorAsState(if (active) K.live.copy(alpha = .18f) else K.live.copy(alpha = 0f), androidx.compose.animation.core.tween(300), label = "stepWash")
        // Its words in the accent, deepened in the light look until they read on that wash, not only on a plain card.
        val bandInk = if (K.light) readable(K.accent, K.live.copy(alpha = .18f).compositeOver(K.surface)) else K.accent
        val ink by androidx.compose.animation.animateColorAsState(if (active) bandInk else K.text, androidx.compose.animation.core.tween(300), label = "stepInk")
        val side by androidx.compose.animation.animateColorAsState(if (active) bandInk else K.muted, androidx.compose.animation.core.tween(300), label = "stepSide")
        // One item for TalkBack: the step and its time, distance or distance left.
        Row(
            Modifier.fillMaxWidth().background(wash).semantics(mergeDescendants = true) {}
                .padding(horizontal = K.gap3, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                header, style = K.type.subhead, fontWeight = FontWeight.Medium,
                color = ink, modifier = Modifier.weight(1f),
            )
            if (trailing != null) LiveText(
                trailing, style = K.type.subhead, fontWeight = FontWeight.Medium,
                color = side,
            )
        }
        // A long card stops scrolling at its ends instead of dragging the page.
        val atEnds = remember(scroll) {
            object : NestedScrollConnection {
                override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) =
                    if (scroll.maxValue > 0) available.copy(x = 0f) else Offset.Zero
                override suspend fun onPostFling(consumed: Velocity, available: Velocity) =
                    if (scroll.maxValue > 0) available.copy(x = 0f) else Velocity.Zero
            }
        }
        Column(
            Modifier.fillMaxWidth()
                .weight(1f, fill = false).nestedScroll(atEnds).verticalScroll(scroll)
                .padding(K.gap3),
            content = body,
        )
    }
}

private const val CAMERA_FIX_S = 15 * 60L

private fun followFor(
    step: Step?, chosenRide: Transit.Leg?, fix: Fix?, heading: Float?, now: Long,
    heldWalk: Boolean = false,
): Follow? {
    val recent = fix?.takeIf { now - it.at <= CAMERA_FIX_S }
    return when (step) {
        is Step.Walk -> {
            val at = recent ?: return null
            val path = step.leg.shape
            if (!onWalkNow(at.lat, at.lon, path, heldWalk)) return null
            Follow(at.lat, at.lon, heading ?: bearingAlong(at.lat, at.lon, path) ?: 0f, zoom = 19.1f)
        }
        // On board the map turns with the ride, not the phone: a seat facing backwards would point it the wrong way.
        is Step.Ride -> {
            val ride = chosenRide ?: return null
            val at = recent?.takeIf { it.isFresh(now) && it.aboard(ride.shape) } ?: return null
            Follow(at.lat, at.lon, bearingAt(ride.shape, RideAlong.of(ride, at.lat to at.lon)) ?: heading ?: 0f, zoom = 18.3f)
        }
        else -> null
    }
}

// The bus shown for a ride: while it's being waited for, the soonest of its line still to come at the stop that reports
// where it is, which can be an earlier trip running late rather than the one the plan names; else the ride's own.
internal fun shownArrival(ride: Transit.Leg, waitingFor: Pair<Transit.Leg, Transit.Leg?>?, r: Transit.Resolved, now: Long): Transit.Arrival? {
    if (waitingFor?.first != ride) return r.arrival(ride)
    val soonest = r.departures(ride, waitingFor.second, now)
        .filter { d ->
            val live = r.live[Transit.ArrivalKey(ride.fromStop, d.tripId)]
            // Not one canceled for this stop: it won't stop for the rider.
            d.timeUtc >= now - 60 && d.state != Transit.TimeState.CANCELED && live?.hasLocation == true && live.status != 3
        }
        .minByOrNull { it.timeUtc }
    // Not the ride's own bus once it has left the stop behind (Transit.passedStop): the rider isn't waiting for it.
    return soonest?.let { r.live[Transit.ArrivalKey(ride.fromStop, it.tripId)] } ?: r.arrival(ride)?.takeUnless { Transit.passedStop(it, ride, now) }
}

@Composable
internal fun NavigateMap(
    trip: Transit.Itinerary,
    r: Transit.Resolved,
    step: Step?,
    chosen: Map<Int, Int>,
    waitingFor: Pair<Transit.Leg, Transit.Leg?>?,
    here: Pair<Double, Double>?,
    fix: Fix?,
    heading: Float?,
    now: Long,
    following: Boolean = true,
    tapped: Long? = null,
    onTap: (Long?) -> Unit = {},
    // The trip is on a ride now (its current step), not just showing one's card.
    riding: Boolean = false,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
    attribution: Boolean = true,
    // Only shown, as Home shows the step on now (MapPicture.kt): no buttons, no taps, and no halos, whose pulse would
    // have the map drawn thirty times a second for as long as Home is open.
    still: Boolean = false,
    onDrawn: (() -> Unit)? = null,
    onFailing: ((Boolean) -> Unit)? = null,
    firstFrame: Boolean = false,
) {
    val picked = chosenLegs(trip, chosen)
    val legs = picked.filter { it.shape.size >= 2 }
    if (legs.isEmpty() && !still) return
    val rideLegs = picked.filter { it.kind == Transit.LegKind.RIDE }
    val rideLegsShapes = legs.filter { it.kind != Transit.LegKind.WALK }
    val tints = routeTints(rideLegsShapes, r, MapInk.light, MapInk.route)
    val arrivals = rideLegs.map { shownArrival(it, waitingFor, r, now) }
    // Each line's road and its stops before the rider boards, grey around the ride (rememberGreyRoad).
    val greys = rideLegs.indices.map { i -> androidx.compose.runtime.key(i) { rememberGreyRoad(rideLegs[i], arrivals[i], r) } }
    val lineRoutes = greys.map { it.road }.filter { it.size >= 2 }
    val lineStopPoints = greys.flatMap { it.stops }
    val vehicles = arrivals.mapNotNull { it?.takeIf { a -> a.hasLocation } }
    val vehicleModes = remember(rideLegs, r, vehicles.map { it.tripId }) {
        rideLegs.mapNotNull { leg ->
            shownArrival(leg, waitingFor, r, now)?.takeIf { it.hasLocation }
                ?.let { it.tripId to modeOf(r.routeType(r.line(leg.lineId)?.agencyId ?: -1)) }
        }.toMap()
    }
    val stopPoints = remember(rideLegsShapes, r.stops) { rideStopPoints(rideLegsShapes, r.stops) }

    val chosenRide = when (step) {
        is Step.Wait -> boardingChoice(step.ride, step.wait, chosen[step.legIndex] ?: 0).first
        is Step.Ride -> boardingChoice(step.ride, step.wait, chosen[step.legIndex] ?: 0).first
        else -> null
    }
    val focusedVehicle = chosenRide?.let { shownArrival(it, waitingFor, r, now) }?.takeIf { it.hasLocation }
    val chosenFocus = when (step) {
        is Step.Wait -> chosenRide?.shape?.take(1)
        is Step.Ride -> chosenRide?.shape
        is Step.Arrive -> step.focus.takeLast(1)
        else -> null
    }.orEmpty()
    val focus = chosenFocus.ifEmpty { step?.focus.orEmpty() }
        .ifEmpty { legs.flatMap { it.shape } }
    val framedPoints = remember(focus, focusedVehicle?.lat, focusedVehicle?.lon) { focus + listOfNotNull(focusedVehicle?.let { it.lat to it.lon }) }
    val mePulse = animateFloatAsState(if (here == null) 0f else 1f, tween(350), label = "meReveal")
    val vehicleAlpha = animateFloatAsState(if (vehicles.isEmpty()) 0f else 1f, tween(350), label = "vehicleReveal")
    val heldWalk = remember(step) { mutableStateOf(false) }
    // Riding, the rider and the camera keep to the ride's road (RideRoad).
    // Only while the trip is on that ride: a rider looking at a ride's card from home stays where they are.
    val onRoad = (step as? Step.Ride)?.takeIf { riding }?.let { chosenRide }?.let { ride -> fix?.takeIf { it.isFresh(now) }?.let { RideRoad.place(ride, it) } }
    val shownHere = onRoad?.let { it.lat to it.lon } ?: here
    // A ride's card follows the rider whenever they are on it, even before the trip has moved on to it.
    val followFix = onRoad ?: fix
    val walkHeading = step is Step.Walk && heading != null
    val baseFollow = remember(step, chosenRide, followFix, now, following, heldWalk.value, walkHeading, if (step is Step.Ride) heading else null) {
        if (following || step is Step.Ride) followFor(step, chosenRide, followFix, if (walkHeading) 0f else heading, now, heldWalk.value) else null
    }
    val followed = if (step is Step.Walk && heading != null) baseFollow?.copy(bearing = heading) else baseFollow
    // Only shown (Home), it stays north up with the rider in the middle: a picture of where they are, not navigation.
    val follow = if (still) shownHere?.let { Follow(it.first, it.second, 0f, HOME_Z, centered = true) } else followed
    SideEffect { heldWalk.value = follow != null && step is Step.Walk }
    val ridingLeg = (step as? Step.Ride)?.let { chosenRide }
    // A bus report can stand in when there is no rider on the map. With an arrow,
    // TileMap draws the driven part from the same glide as the arrow itself.
    val track = ridingLeg?.shape?.takeIf { onRoad != null }
    val behind = remember(ridingLeg, shownHere == null, focusedVehicle) {
        val ride = ridingLeg ?: return@remember emptyList<Pair<Double, Double>>()
        val bus = focusedVehicle ?: return@remember emptyList<Pair<Double, Double>>()
        if (shownHere != null || bus.nextStopIndex <= bus.stopIndex ||
            distanceToPath(bus.lat, bus.lon, ride.shape) >= 80) return@remember emptyList<Pair<Double, Double>>()
        splitRoute(ride.shape, RideAlong.of(ride, bus.lat to bus.lon)).first
    }
    // Lighten the gray road from the bus to the boarding stop, under every colored ride.
    // Only while waiting for a bus whose position is fresh and on its route.
    val waitIndex = (step as? Step.Wait)?.let { chosenRide }
        ?.let { ride -> rideLegs.indexOfFirst { it.lineId == ride.lineId && it.fromStop == ride.fromStop && it.toStop == ride.toStop } } ?: -1
    val approach = remember(step, chosenRide, arrivals, greys, now / 5) {
        val none = emptyList<Pair<Double, Double>>()
        if (step !is Step.Wait) return@remember none
        val ride = chosenRide ?: return@remember none
        // Out of its route (2) the line's road is not its way; not yet departed (3), it is not on it yet.
        val bus = arrivals.getOrNull(waitIndex)?.takeIf { it.hasLocation && it.vehicleStatus != 2 && it.vehicleStatus != 3 } ?: return@remember none
        if (freshnessOf(bus.sampleUtc, now) == Freshness.OFF) return@remember none
        val stop = r.stop(ride.fromStop)?.point ?: ride.shape.firstOrNull() ?: return@remember none
        approachWay(greys.getOrNull(waitIndex)?.road.orEmpty(), bus.lat to bus.lon, stop)
    }
    // The stops it passes before the rider's stay as the road's other stops are: a white ring on them read as the stops
    // changing. Words about it (stops, minutes) are the wait card's: the map has none of its own.
    val approachInk = androidx.compose.ui.graphics.lerp(MapInk.routeIdle, MapInk.text, 0.45f).copy(alpha = 0.85f)

    // The ride's stops already passed, grey as its card's stop list has them (StopRail).
    // Unknown progress is -1: none passed then.
    val passedCount = remember(ridingLeg, r, fix, now) {
        ridingLeg?.let { ride -> stopsProgress(ride, r.stops, busOn(ride, r, riderTrip(ride, r, fix, now)), fix, now).toInt().coerceAtLeast(0) } ?: 0
    }
    val passedPoints = remember(ridingLeg, passedCount, r.stops) {
        ridingLeg?.let { ride -> ride.stops.take(passedCount).mapNotNull { r.stops[it]?.point }.map { onRoute(it, ride.shape) }.toSet() }.orEmpty()
    }

    val current = when (step) {
        is Step.Walk -> picked.getOrNull(step.toLeg)
        is Step.Taxi -> step.leg
        is Step.Cycle -> step.leg
        is Step.Arrive -> rideLegsShapes.lastOrNull()
        else -> chosenRide
    }
    val order = rideOrder(rideLegsShapes.size, rideLegsShapes.indexOf(current))
    val walkLegs = legs.filter { it.kind == Transit.LegKind.WALK }
    val marks = remember(picked, tints, r, MapInk.light) { stationMarks(picked, rideLegsShapes, tints, r) }
    val entrance = rememberVectorPainter(Icons.AutoMirrored.Rounded.Login)
    val exit = rememberVectorPainter(Icons.AutoMirrored.Rounded.Logout)
    val density = LocalDensity.current
    val dir = LocalLayoutDirection.current
    val geometry = remember(lineRoutes, lineStopPoints, legs, order, behind, approach, approachInk, stopPoints, passedPoints, tints, marks, MapInk.bg, MapInk.text, MapInk.icons, K.accent, dir) {
        val station = tripMarks(marks, legs.lastOrNull()?.shape?.lastOrNull(), entrance, exit, density, dir)
        MapGeometry(
            // Another line picked on the card: its road and stops fade in as the last one's fade out.
            lines = lineRoutes.map { MapLine(it, MapInk.routeIdle, 3f, casing = 6f, fades = true, underRides = true) } +
                listOfNotNull(approachLine(approach, approachInk)) +
                walkLegs.map { MapLine(it.shape, MapInk.muted, 2f, dashed = true, fades = true) } +
                order.asReversed().map { i -> MapLine(rideLegsShapes[i].shape, tints[i], 4f, casing = 8f, fades = true) } +
                listOf(MapLine(behind, MapInk.routeIdle, 4f, casing = 8f)),
            tripStops = tripStops(rideLegsShapes, order, tints, r.stops, lineStopPoints,
                listOfNotNull(legs.firstOrNull()?.shape?.firstOrNull()), stopPoints, passedPoints),
            markers = station.markers,
            images = station.images,
        )
    }

    // Walking, the arrow is the way the phone faces; riding, the way the vehicle goes.
    val arrow = if (still && ridingLeg != null) {
        remember(ridingLeg, shownHere, focusedVehicle?.bearing) {
            shownHere?.let { bearingAlong(it.first, it.second, ridingLeg.shape) }
                ?: focusedVehicle?.bearing?.takeIf { it >= 0 }?.toFloat()
        }
    } else if (still) heading else when (step) {
        is Step.Walk -> heading
        is Step.Ride -> followed?.bearing
        else -> null
    }
    val nowSec = System.currentTimeMillis() / 1000
    fun tintOf(v: Transit.Arrival) = if (v.vehicleStatus == 2) MapInk.icons.problem else mapFreshColour(freshnessOf(v.sampleUtc, nowSec))
    val vehicleMarks = vehicles.map { v -> v to ringedMark(vehicleModes[v.tripId] ?: Mode.BUS, tintOf(v), 12f, 10f, density) }
    val headings = vehicles.filter { it.bearing >= 0 }.map { v -> v to headingMark(tintOf(v), 12f, density) }
    // The rider gliding from fix to fix, as the vehicles do (riderArrowGeometry).
    val me = riderArrowGeometry(shownHere, arrow?.let { 0f }, density, mePulse.value)
    // Each vehicle by its id, as RouteMap names them: the map sends this layer as one, and only what has an id.
    fun idOf(v: Transit.Arrival) = "v" + v.vehicleId.ifEmpty { v.tripId.toString() }.replace(':', '.')
    val live = MapGeometry(
        markers = vehicleMarks.map { (v, mark) -> MapMarker(v.lat, v.lon, mark.first, alpha = vehicleAlpha.value, id = idOf(v)) } +
            headings.map { (v, mark) ->
                MapMarker(v.lat, v.lon, mark.first, v.bearing.toFloat(), vehicleAlpha.value, turns = true, id = "${idOf(v)}:turn")
            },
        halos = me.halos + vehicles.map { v -> MapDot(v.lat, v.lon, tintOf(v).copy(alpha = 0.20f * vehicleAlpha.value), 20f, id = "${idOf(v)}:halo") },
        images = vehicleMarks.associate { it.second } + headings.associate { it.second } + me.images,
        buses = arrivals.mapIndexedNotNull { i, a ->
            if (still || a == null || !a.hasLocation || vehicleModes[a.tripId] != Mode.BUS) null
            else idOf(a) to MapBus(a, r.line(rideLegs[i].lineId)?.routeName.orEmpty())
        }.toMap(),
        tracks = vehicles.mapNotNull { a ->
            val path = lineRoute(a, r).ifEmpty { KavLive.routeOf(a.vehicleId)?.let(KavLive::shapeNow).orEmpty() }
            if (path.size >= 2 && vehicleModes[a.tripId] == Mode.BUS) idOf(a) to path else null
        }.toMap() + (if (track == null) emptyMap() else mapOf("me" to track)),
        // All in one source as they glide, so the rider's glow is never in two at once, drawn twice and brighter.
        together = true,
    )

    val reach = with(LocalDensity.current) { 36.dp.toPx() }
    Box(Modifier.fillMaxSize()) {
        TileMap(framedPoints, modifier, focusKey = step to chosenRide?.tripId, name = "trip view",
            // Extensions' "trip" shapes (KavMap) show here too, as on the trip page; not on Home's still picture of it.
            extOn = if (still) null else "trip",
            fitMaxZoom = if (step is Step.Walk || step is Step.Arrive) 18.4f else Geo.MAX_Z.toFloat(),
            recenterOn = if (step is Step.Ride) null else remember(shownHere, legs) { recentreOn(shownHere, legs.map { it.shape }) },
            showRouteControl = !still && step is Step.Ride && follow == null,
            recenterControl = !still, touch = !still,
            contentPadding = contentPadding, follow = follow,
            rider = me.markers.firstOrNull(), riderHeading = if (still) arrow else arrow ?: heading, headingUpOn = shownHere.takeIf { !still && following && !riding && step is Step.Walk },
            geometry = geometry, live = if (still) live.copy(halos = emptyList()) else live, attribution = attribution, onDrawn = onDrawn,
            onFailing = onFailing, firstFrame = firstFrame,
            onTap = { at, proj ->
                onTap(vehicles.map { it to (proj.point(it.lat, it.lon) - at).getDistance() }
                    .filter { it.second <= reach }.minByOrNull { it.second }?.first?.tripId
                    ?.takeIf { it != tapped })
            },
        )
    }
}

@Composable
private fun VehicleCard(
    a: Transit.Arrival, leg: Transit.Leg, r: Transit.Resolved, now: Long, modifier: Modifier,
    onReport: (ReportFor) -> Unit, onClose: () -> Unit,
) {
    Column(
        modifier.fillMaxWidth().glassSurface(K.rCard).padding(K.gap4),
        verticalArrangement = Arrangement.spacedBy(K.gap1),
    ) {
        val line = r.line(leg.lineId)
        val number = leg.shortName.ifBlank { line?.number.orEmpty() }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                listOfNotNull(number.ifBlank { null }, line?.destination?.ifBlank { null }?.let { T("to ${shownName(it)}", "אל ${shownName(it)}") })
                    .joinToString(" · "),
                fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = K.text, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            KavIconButton(Icons.Rounded.Close, T("Close", "סגירה"), onClose, size = 36.dp)
        }
        val (headline, tint) = when {
            a.vehicleStatus == 3 -> T("Not departed yet", "טרם יצא") to K.dim
            a.vehicleStatus == 2 -> T("Out of route", "מחוץ למסלול") to K.problem
            else -> locationHeadline(a.sampleUtc, now)
        }
        // How fresh its position is ticks each second: only the number rolls (LiveText), the words stay put, and a new
        // state eases to its colour (LiveText eases it). A crossfade faded the whole line out and in every second.
        LiveText(headline, style = K.type.subhead.copy(fontSize = 14.sp), color = tint)
        if (a.sampleUtc > 0) updatedLine(a, headline, now)?.let { line -> LiveText(
            line,
            style = K.type.subhead,
        ) }
        val eta = a.rtUtc.takeIf { it > 0 } ?: a.staticUtc
        r.stopName(a.stopId)?.takeIf { it.isNotBlank() && eta > 0 }?.let {
            // Marked and coloured like the search results' departures.
            val d = a.departure()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(T("At $it: ", "ב$it: "), style = K.type.subhead)
                DepMarkGlyph(d, 12.dp); Spacer(Modifier.width(4.dp))
                LiveText(whenLabel(eta, now), style = K.type.subhead, color = depColour(d), fontWeight = FontWeight.SemiBold)
            }
        }
        if (a.platform.isNotBlank()) Text(T("Platform ${a.platform}", "רציף ${a.platform}"), style = K.type.subhead)
        KavLive.plateOf(a.vehicleId)?.let { Text(T("Number plate $it", "מספר רישוי $it"), style = K.type.subhead) }
        rememberBusKind(a.vehicleId)?.let { Text(it, style = K.type.subhead) }
        rideReport(leg, r, a, now)?.let { report ->
            Text(if (report.lightRail) T("Report this light rail", "דיווח על הרכבת הקלה") else if (report.train) T("Report this train", "דיווח על הרכבת הזו")
                else T("Report this bus", "דיווח על האוטובוס הזה"),
                fontSize = 14.sp, color = K.accentInk,
                modifier = Modifier.clickable(role = Role.Button) { onReport(report) }.padding(vertical = K.gap1))
        }
    }
}

// Reporting a problem on a ride to the ministry: a flag at the end of the ride's line.
@Composable
internal fun ReportButton(onClick: () -> Unit) =
    KavIconButton(Icons.Rounded.OutlinedFlag, T("Report a problem on this ride", "דיווח על בעיה בנסיעה הזו"), onClick, size = 36.dp)

// Getting off a train: the platform it comes in at, whether or not the rider changes there, once it is known (the live
// times where the rider gets off have it, often not yet). Changing trains at that station: whether the next one leaves
// from the same platform, and which, as the trip's details show it. On to a light rail, which has no platform numbers,
// the way it goes; on to a bus, its platform where the station numbers them. Null when none of it is known, and for a
// ride that isn't a train.
internal fun platformChange(step: Step.Ride, ride: Transit.Leg, r: Transit.Resolved, chosen: Map<Int, Int>): String? {
    if (!r.isTrain(ride)) return null
    val inAt = r.alightPlatform(ride)
    val arrives = inAt.takeIf { it.isNotBlank() }?.let { T("You arrive on platform $it", "מגיעים לרציף $it") }
    val (next, nextWait) = step.change?.let { boardingChoice(it.ride, it.wait, chosen[it.legIndex] ?: 0) } ?: return arrives
    if (!r.isTrain(next)) return listOfNotNull(arrives, onwardFromTrain(next, nextWait, r)).joinToString(" · ").ifBlank { null }
    // The same station by the ministry's code; an extension's stops only by their own ids.
    val code = r.stop(next.fromStop)?.ministryCode()?.toString()
    val alight = r.stop(ride.toStop)?.ministryCode()?.toString()
    val there = next.fromStop == ride.toStop || !code.isNullOrBlank() && code == alight
    val out = if (there) r.platform(next, nextWait) else ""
    if (out.isBlank()) return arrives
    return when {
        inAt.isBlank() -> T("Your next train leaves from platform $out", "הרכבת הבאה יוצאת מרציף $out")
        inAt == out -> T("Your next train leaves from the same platform", "הרכבת הבאה יוצאת מאותו רציף")
        else -> T("You arrive on platform $inAt · your next train leaves from platform $out",
            "מגיעים לרציף $inAt · הרכבת הבאה יוצאת מרציף $out")
    }
}

// Where Street View stands and which way it looks, in degrees clockwise from north; without a heading Google picks one,
// which tends to be down the road. target: what it looks at, so a panorama Google took a few metres off still faces it.
// stop: the stop it shows, when Kav knows it, for extensions' stop photos (stop.photo).
internal class StreetLook(
    val at: Pair<Double, Double>, val heading: Int? = null, val target: Pair<Double, Double>? = at.takeIf { heading == null },
    val stop: Transit.StopInfo? = null,
)

// How far from the middle of the road a stop on it has its kerb, roughly.
private const val KERB_M = 6.0

// A stop as seen from the road its line takes: from the road's nearest point, facing the stop. One the road runs right
// over is on its right, where traffic drives here. Without the road, the stop itself, facing wherever Google likes.
internal fun lookAt(stop: Pair<Double, Double>, road: List<Pair<Double, Double>>): StreetLook {
    if (road.size < 2) return StreetLook(stop)
    val at = onRoute(stop, road)
    if (metres(at.first, at.second, stop.first, stop.second) >= 3) {
        return StreetLook(at, Math.floorMod(bearing(at.first, at.second, stop.first, stop.second).roundToInt(), 360), stop)
    }
    val heading = bearingAlong(at.first, at.second, road)?.plus(90f) ?: return StreetLook(stop)
    return StreetLook(at, Math.floorMod(heading.roundToInt(), 360), offsetBy(stop, heading, KERB_M))
}

// A stop of Kav's timetable, seen from the road its buses take there: all the timetable knows of that road is the stops
// before and after it on a trip that calls there. From the middle of the road, beside the stop, facing it on the right,
// where traffic drives here. A stop no trip leaves from, the stop itself.
internal fun lookAt(net: uk.noammm.kav.data.Net, stop: Int): StreetLook {
    val at = net.lat[stop].toDouble() to net.lon[stop].toDouble()
    for (i in net.dStart[stop] until net.dStart[stop + 1]) {
        val k = net.dConn[i]
        val t = net.tripOf(k)
        val before = (k - 1).takeIf { it >= net.tripStart[t] }?.let { net.stStop[it] } ?: stop
        val after = (k + 1).takeIf { it < net.tripStart[t + 1] }?.let { net.stStop[it] } ?: stop
        if (before == after) continue
        val way = bearing(net.lat[before].toDouble(), net.lon[before].toDouble(), net.lat[after].toDouble(), net.lon[after].toDouble())
        return StreetLook(offsetBy(at, way - 90f, KERB_M), Math.floorMod((way + 90f).roundToInt(), 360), at)
    }
    return StreetLook(at)
}

// A stop of a ride, seen from the road the ride takes. A train's line, or a cable car's, is no road to stand on: the
// station itself then.
internal fun lookAt(stop: Pair<Double, Double>, ride: Transit.Leg, r: Transit.Resolved, of: Transit.StopInfo? = null): StreetLook =
    lookAt(stop, if (legMode(ride, r) in OFF_ROAD) emptyList() else ride.shape).let { if (of == null) it else StreetLook(it.at, it.heading, it.target, of) }

private val OFF_ROAD = setOf(Mode.SUBWAY, Mode.TRAIN, Mode.FERRY, Mode.CABLE, Mode.GONDOLA, Mode.FUNICULAR)

internal fun rideStopPoints(legs: List<Transit.Leg>, stops: Map<Int, Transit.StopInfo>): List<Pair<Int, Pair<Double, Double>>> =
    legs.indices.flatMap { i ->
        val leg = legs[i]
        (leg.stops.mapNotNull { stops[it]?.point }.map { onRoute(it, leg.shape) } + listOfNotNull(
            leg.shape.firstOrNull().takeIf { stops[leg.fromStop]?.point == null && stops[leg.stops.firstOrNull()]?.point == null },
            leg.shape.lastOrNull().takeIf { stops[leg.toStop]?.point == null && stops[leg.stops.lastOrNull()]?.point == null },
        )).map { i to it }
    }.distinct()

// How far a timetable's stop can be from the grey road and still be drawn on it.
private const val APPROACH_STOP_M = 40.0

// A ride's line around it, grey: the road its bus takes up to where the rider gets off (the provider's shape for the
// bus; for a bus from Kav's server, which has none, the road of the route its id names), and the stops on that road
// before the rider boards (approachStops). Worked out again only when the bus's road changes, not at each tick: a road
// can be thousands of points.
internal class GreyRoad(val road: List<Pair<Double, Double>>, val stops: List<Pair<Double, Double>>)

@Composable
internal fun rememberGreyRoad(ride: Transit.Leg, arrival: Transit.Arrival?, r: Transit.Resolved): GreyRoad {
    val kav = rememberKavShape(arrival?.takeIf { it.tripShapeId <= 0 }?.let { KavLive.routeOf(it.vehicleId) } ?: -1)
    val road = remember(ride, arrival?.tripShapeId, r.shapes, kav) {
        val whole = lineRoute(arrival, r).ifEmpty { kav }
        val off = ride.shape.lastOrNull() ?: r.stop(ride.toStop)?.point
        if (whole.size < 2 || off == null) whole else splitPath(whole, off.first, off.second).first
    }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val net = uk.noammm.kav.Loaded.net
    val stops by produceState(emptyList<Pair<Double, Double>>(), ride, road, net, uk.noammm.kav.data.Schedules.source) {
        val number = ride.shortName.ifBlank { r.line(ride.lineId)?.number.orEmpty() }
        val from = r.stop(ride.fromStop)?.ministryCode()
        val to = r.stop(ride.toStop)?.ministryCode()
        value = if (road.size < 2 || number.isEmpty() || from == null || to == null) emptyList()
        else withContext(Dispatchers.IO) {
            approachStops(ctx, net, number, r.line(ride.lineId)?.routeName.orEmpty(), from, to)
                .filter { (lat, lon) -> distanceToPath(lat, lon, road) <= APPROACH_STOP_M }
        }
    }
    return GreyRoad(road, stops)
}

// A grey road's stops as the map draws them: rings in the road's grey.
internal fun greyStopDots(stops: List<Pair<Double, Double>>): List<MapDot> = stops.flatMap { (lat, lon) ->
    listOf(MapDot(lat, lon, MapInk.bg, 5f), MapDot(lat, lon, Color.Transparent, 3f, MapInk.routeIdle, 1.6f))
}

// The stops a ride's line calls at before the rider boards, from the timetable picked in Settings: that line's way that
// stops at the boarding stop and later where the rider gets off, its stops before the boarding one. The provider's own
// ways (Schedules, kept for the day), found by the line's ministry name where it lists it; the week on the phone for
// Kav's or the rider's own timetable.
internal fun approachStops(
    ctx: android.content.Context, net: uk.noammm.kav.data.Net?, number: String, routeName: String, from: Int, to: Int,
): List<Pair<Double, Double>> {
    if (uk.noammm.kav.data.Schedules.online) {
        val lines = runCatching { uk.noammm.kav.data.Schedules.keptLines(ctx) ?: uk.noammm.kav.data.Schedules.lines(ctx) }.getOrNull()
            ?: return emptyList()
        // Each line asked about is a request to the provider: its ministry name, else a few of that number.
        val asked = approachLines(lines, number, routeName)
        for (line in asked) {
            val ways = runCatching { uk.noammm.kav.data.Schedules.ways(line) }.getOrNull() ?: continue
            for (w in ways) {
                val at = w.stops.indexOfFirst { it.code == from }
                if (at > 0 && w.stops.drop(at + 1).any { it.code == to })
                    return w.stops.take(at).filter { it.lat.isFinite() && it.lon.isFinite() }.map { it.lat to it.lon }
            }
        }
        return emptyList()
    }
    val n = net ?: return emptyList()
    val routes = n.rShort.indices.filter { n.rShort[it] == number }.toHashSet()
    for (t in n.tripRoute.indices) {
        if (n.tripRoute[t] !in routes) continue
        val first = n.tripStart[t]
        val end = n.tripStart[t + 1]
        val board = (first until end).firstOrNull { n.code[n.stStop[it]] == from } ?: continue
        if (board > first && (board + 1 until end).any { n.code[n.stStop[it]] == to })
            return (first until board).map { k -> n.stStop[k].let { n.lat[it] to n.lon[it] } }
    }
    return emptyList()
}

private const val APPROACH_LINES_ASKED = 2

internal fun approachLines(
    lines: List<uk.noammm.kav.data.Schedules.Line>, number: String, routeName: String,
): List<uk.noammm.kav.data.Schedules.Line> {
    val same = lines.filter { it.number == number }
    return same.filter { routeName.isNotEmpty() && routeName in it.names }.ifEmpty { same.take(APPROACH_LINES_ASKED) }
}

// The stretch of a line's road from its bus to the rider's stop, lit while waiting. None when the
// bus is more than 80 m off that road or the stop more than 60 m, or the bus is already at or past the stop.
internal fun approachWay(road: List<Pair<Double, Double>>, bus: Pair<Double, Double>, stop: Pair<Double, Double>): List<Pair<Double, Double>> {
    if (road.size < 2) return emptyList()
    if (distanceToPath(bus.first, bus.second, road) > 80.0 || distanceToPath(stop.first, stop.second, road) > 60.0) return emptyList()
    val busAt = alongRoute(bus, road)
    val stopAt = alongRoute(stop, road)
    if (stopAt <= busAt + 15.0) return emptyList()
    return splitRoute(splitRoute(road, stopAt).first, busAt).second
}

internal fun approachLine(path: List<Pair<Double, Double>>, ink: Color): MapLine? =
    path.takeIf { it.size >= 2 }?.let { MapLine(it, ink, 3f, fades = true, underRides = true) }
