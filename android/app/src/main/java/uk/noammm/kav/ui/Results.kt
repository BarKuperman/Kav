@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package uk.noammm.kav.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.ElectricScooter
import androidx.compose.material.icons.rounded.Moped
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import uk.noammm.kav.data.LeftToday
import uk.noammm.kav.data.RideAlerts
import uk.noammm.kav.data.Timetable
import uk.noammm.kav.data.Transit
import java.util.Date
import java.util.Locale
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.foundation.shape.CircleShape

private val hm get() = clockFormat()

@Composable
internal fun Chevron(tint: Color = Ink.surface4, size: androidx.compose.ui.unit.Dp = 12.dp) {
    Canvas(Modifier.size(size)) {
        val w = this.size.width; val h = this.size.height
        // Turned with the layout it's in: the app's language's, or a shared trip's card's, in its link's.
        fun x(f: Float) = if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl) 1f - f else f
        drawLine(tint, Offset(w * x(.36f), h * .22f), Offset(w * x(.66f), h * .5f), w * .12f, StrokeCap.Round)
        drawLine(tint, Offset(w * x(.66f), h * .5f), Offset(w * x(.36f), h * .78f), w * .12f, StrokeCap.Round)
    }
}

@Composable
internal fun ClockGlyph(tint: Color = K.muted, size: androidx.compose.ui.unit.Dp = 11.dp) {
    Canvas(Modifier.size(size)) {
        val w = this.size.width
        drawCircle(tint, w * .44f, Offset(w * .5f, w * .5f), style = Stroke(w * .10f))
        drawLine(tint, Offset(w * .5f, w * .5f), Offset(w * .5f, w * .24f), w * .10f, StrokeCap.Round)
        drawLine(tint, Offset(w * .5f, w * .5f), Offset(w * .70f, w * .58f), w * .10f, StrokeCap.Round)
    }
}

@Composable
fun LiveGlyph(tint: Color = K.realtime, size: androidx.compose.ui.unit.Dp = 11.dp) {
    // Its waves go out to the end side, toward the time it marks.
    Canvas(Modifier.size(size)) { mirrorInRtl {
        val w = this.size.width; val h = this.size.height; val sw = w * .11f
        drawCircle(tint, w * .13f, Offset(w * .24f, h * .80f))
        for (r in listOf(.42f, .70f)) {
            drawArc(
                tint, startAngle = -90f, sweepAngle = 60f, useCenter = false,
                topLeft = Offset(w * .24f - w * r, h * .80f - w * r),
                size = androidx.compose.ui.geometry.Size(w * r * 2, w * r * 2),
                style = Stroke(sw, cap = StrokeCap.Round),
            )
        }
    } }
}

@Composable
fun LiveOffGlyph(tint: Color = K.dim, size: androidx.compose.ui.unit.Dp = 11.dp) {
    Box(contentAlignment = Alignment.Center) {
        LiveGlyph(tint, size)
        // Across the waves, which way they face.
        Canvas(Modifier.size(size)) { mirrorInRtl {
            val w = this.size.width; val h = this.size.height
            drawLine(tint, Offset(w * .14f, h * .86f), Offset(w * .86f, h * .14f), w * .11f, StrokeCap.Round)
        } }
    }
}

@Composable
fun WarnGlyph(tint: Color = K.critical, size: androidx.compose.ui.unit.Dp = 11.dp) {
    Canvas(Modifier.size(size)) {
        val w = this.size.width; val h = this.size.height; val sw = w * .11f
        val p = Path().apply {
            moveTo(w * .5f, h * .10f); lineTo(w * .94f, h * .86f)
            lineTo(w * .06f, h * .86f); close()
        }
        drawPath(p, tint, style = Stroke(sw, join = StrokeJoin.Round))
        drawLine(tint, Offset(w * .5f, h * .38f), Offset(w * .5f, h * .61f), sw, StrokeCap.Round)
        drawCircle(tint, sw * .60f, Offset(w * .5f, h * .74f))
    }
}

@Composable
fun DepMarkGlyph(d: Transit.Departure, size: androidx.compose.ui.unit.Dp = 11.dp) {
    // A live time that turns more or less sure eases to its new colour, and a new kind of mark fades in over the old.
    val tint by androidx.compose.animation.animateColorAsState(depColour(d), tween(220), label = "markTint")
    androidx.compose.animation.Crossfade(depMark(d), animationSpec = tween(220), label = "mark") { mark ->
        when (mark) {
            DepMark.LIVE, DepMark.LIVE_STILL -> LiveGlyph(tint, size)
            DepMark.LIVE_OFF -> LiveOffGlyph(tint, size)
            DepMark.WARNING -> WarnGlyph(tint, size)
            DepMark.DELAY -> ClockGlyph(tint, size)
            DepMark.CLOCK -> ClockGlyph(K.muted, size)
            DepMark.NONE -> Unit
        }
    }
}

@Composable
internal fun AccessibleGlyph(tint: Color = K.muted, size: androidx.compose.ui.unit.Dp = 12.dp) {
    Canvas(Modifier.size(size)) {
        val w = this.size.width; val h = this.size.height; val sw = w * .10f
        drawCircle(tint, w * .11f, Offset(w * .46f, h * .13f))
        drawLine(tint, Offset(w * .46f, h * .26f), Offset(w * .46f, h * .52f), sw, StrokeCap.Round)
        drawLine(tint, Offset(w * .46f, h * .34f), Offset(w * .74f, h * .34f), sw, StrokeCap.Round)
        drawCircle(tint, w * .28f, Offset(w * .46f, h * .66f), style = Stroke(sw))
        drawLine(tint, Offset(w * .62f, h * .56f), Offset(w * .80f, h * .88f), sw, StrokeCap.Round)
    }
}

@Composable
fun PlanHeader(
    from: String,
    to: String?,
    fromIsHere: Boolean,
    toIsHere: Boolean,
    onFrom: () -> Unit,
    onTo: () -> Unit,
    onSwap: () -> Unit,
    onBack: (() -> Unit)? = null,
    stops: List<String> = emptyList(),
    // The minutes the rider stays at each stop on the way, 0 where they only pass by, and one changed.
    stays: List<Int> = emptyList(),
    onStay: (stop: Int, minutes: Int) -> Unit = { _, _ -> },
    onAddStop: (() -> Unit)? = null,
    // A stop on the way tapped, to be changed as the start and destination are.
    onStop: (Int) -> Unit = {},
    onRemoveStop: (Int) -> Unit = {},
    // A place of the way moved, held or by its handle: the start, the stops and the destination, counted from the start, 0.
    onMove: (from: Int, to: Int) -> Unit = { _, _ -> },
) {
    Column(Modifier.fillMaxWidth().animateContentSize(tween(260)).padding(horizontal = K.gap4, vertical = K.gap3)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(K.gap3)) {
            if (onBack != null) BackButton(onBack)
            // The way from start to destination on one card, a hairline between its places. Each place, the start too,
            // is held and dragged into another order; the one held grows a little above the rest, which glide out of
            // its way, as the two ends do when swapped.
            Column(Modifier.weight(1f).glassSurface(K.rCard)) {
                val way = listOf(from) + stops + listOf(to.orEmpty())
                val keys = remember(way) {
                    val seen = HashMap<String, Int>()
                    way.map { label -> "$label#${seen.merge(label, 1, Int::plus)}" }
                }
                val last = way.lastIndex
                var dragging by remember { mutableStateOf(-1) }
                // A handle held until its place lifts starts both drags; the handle's goes on when the held one gives way.
                var byHandle by remember { mutableStateOf(false) }
                var dy by remember { mutableFloatStateOf(0f) }
                var rowPx by remember { mutableFloatStateOf(1f) }
                val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
                fun drag(amount: Float) {
                    dy += amount
                    val at = dragging
                    if (at < 0) return
                    if (dy > rowPx / 2 && at < last) { onMove(at, at + 1); dragging = at + 1; dy -= rowPx }
                    else if (dy < -rowPx / 2 && at > 0) { onMove(at, at - 1); dragging = at - 1; dy += rowPx }
                }
                way.forEachIndexed { i, label -> androidx.compose.runtime.key(keys[i]) {
                    val slot by androidx.compose.runtime.rememberUpdatedState(i)
                    val lifted = dragging == i
                    val lift by androidx.compose.animation.core.animateFloatAsState(
                        if (lifted) 1f else 0f, spring(dampingRatio = 1f, stiffness = 600f), label = "lift",
                    )
                    // Only once there's a destination is there a way to reorder.
                    val movable = to != null
                    Column(
                        Modifier.zIndex(if (lifted) 1f else lift)
                            .glide(enabled = !lifted)
                            .graphicsLayer {
                                translationY = if (lifted) dy else 0f
                                scaleX = 1f + .04f * lift; scaleY = 1f + .04f * lift
                                shadowElevation = 8f * lift
                            }
                            .then(if (lift > 0f) Modifier.background(K.surfaceRaised.copy(alpha = lift)) else Modifier)
                            .onSizeChanged { rowPx = it.height.toFloat().coerceAtLeast(1f) }
                            .then(if (!movable) Modifier else Modifier.pointerInput(way.size) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = {
                                        dragging = slot; dy = 0f
                                        haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                                    },
                                    onDragEnd = { if (!byHandle) { dragging = -1; dy = 0f } },
                                    onDragCancel = { if (!byHandle) { dragging = -1; dy = 0f } },
                                ) { change, amount -> change.consume(); drag(amount.y) }
                            }),
                    ) {
                        if (i > 0) Separator(ENDPOINT_INSET)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) {
                                when (i) {
                                    0 -> Endpoint(from, here = fromIsHere, dot = false, onClick = onFrom)
                                    last -> Endpoint(to ?: T("Where to?", "לאן?"), here = toIsHere, dot = true, onClick = onTo, placeholder = to == null)
                                    else -> StopoverRow(label, stays.getOrElse(i - 1) { 0 }, { onStay(i - 1, it) }) { onStop(i - 1) }
                                }
                            }
                            if (stops.isNotEmpty()) {
                                if (i in 1 until last) Box(
                                    Modifier.size(40.dp).clip(CircleShape).clickable(role = Role.Button, onClickLabel = T("Remove stop", "הסרת עצירה")) { onRemoveStop(i - 1) },
                                    contentAlignment = Alignment.Center,
                                ) { Icon(Icons.Rounded.Close, contentDescription = T("Remove stop", "הסרת עצירה"), tint = K.textTertiary, modifier = Modifier.size(18.dp)) }
                                Box(
                                    Modifier.padding(end = K.gap1).size(40.dp).pointerInput(way.size) {
                                        detectVerticalDragGestures(
                                            onDragStart = { byHandle = true; dragging = slot; dy = 0f },
                                            onDragEnd = { byHandle = false; dragging = -1; dy = 0f },
                                            onDragCancel = { byHandle = false; dragging = -1; dy = 0f },
                                        ) { change, amount -> change.consume(); drag(amount) }
                                    }.semantics { contentDescription = T("Drag to reorder", "גררו לשינוי הסדר") },
                                    contentAlignment = Alignment.Center,
                                ) { Icon(Icons.Rounded.DragHandle, contentDescription = null, tint = K.textTertiary, modifier = Modifier.size(20.dp)) }
                            }
                        }
                    }
                } }
                // Up to three stops on the way: a row of the way still to fill in.
                if (onAddStop != null && stops.size < MAX_STOPOVERS) {
                    Separator(ENDPOINT_INSET)
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .clickable(role = Role.Button, onClick = onAddStop).padding(horizontal = K.gap4, vertical = K.gap2),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(K.gap3),
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, tint = K.textTertiary, modifier = Modifier.size(10.dp + 4.dp))
                        Text(T("Add a stop", "הוספת עצירה"), style = K.type.subhead, color = K.textTertiary)
                    }
                }
            }
            if (stops.isEmpty()) {
                // The button turns as the two ends trade places.
                var turned by remember { mutableFloatStateOf(0f) }
                val spin by androidx.compose.animation.core.animateFloatAsState(
                    turned, spring(dampingRatio = .8f, stiffness = 400f), label = "swap",
                )
                Box(Modifier.graphicsLayer { rotationZ = spin }) {
                    KavIconButton(
                        Icons.Rounded.SwapVert, T("Swap start and destination", "החלפת התחלה ויעד"),
                        { turned += 180f; onSwap() }, floating = true, tint = K.text,
                    )
                }
            }
        }
    }
}

const val MAX_STOPOVERS = 3

// Where a place's text starts in the way card, past its dot: the hairlines between places start there too.
private val ENDPOINT_INSET = K.gap4 + 10.dp + K.gap3

@Composable
private fun StopoverRow(label: String, stayMin: Int, onStay: (Int) -> Unit, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(role = Role.Button, onClick = onClick)
            .padding(start = K.gap4, end = K.gap2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(K.gap3),
    ) {
        Canvas(Modifier.size(10.dp)) { drawCircle(K.textSecondary, size.width * .30f) }
        Text(label, style = K.type.body, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(vertical = K.gap3))
        StayPicker(stayMin, onStay)
    }
}

// The minutes a rider can stay at a stop on the way; 0 only passes by it.
private val STAYS = listOf(0, 15, 30, 60)

// How long the rider stays at a stop on the way: a clock while they only pass by, the time once they choose one. The
// routes on from the stop leave it that much after getting there, at the soonest.
@Composable
private fun StayPicker(stayMin: Int, onStay: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    fun named(m: Int) = if (m > 0) T("Stay ${durMinutes(m)}", "שהייה של ${durMinutes(m)}") else T("Pass by", "מעבר בלבד")
    val said = T("Time at this stop", "זמן שהייה בעצירה") + ": " + named(stayMin)
    Box {
        Box(
            Modifier.heightIn(min = 40.dp).widthIn(min = 40.dp).clip(K.capsule)
                .clickable(role = Role.Button, onClickLabel = T("Change", "שינוי")) { open = true }
                .clearAndSetSemantics { contentDescription = said }.padding(horizontal = K.gap2),
            contentAlignment = Alignment.Center,
        ) {
            if (stayMin > 0) Text(durMinutes(stayMin), style = K.type.subhead, color = K.accentInk, maxLines = 1)
            else Icon(Icons.Rounded.Schedule, contentDescription = null, tint = K.textTertiary, modifier = Modifier.size(18.dp))
        }
        DropdownMenu(
            open, onDismissRequest = { open = false }, modifier = Modifier.background(K.bg),
            containerColor = K.bg, tonalElevation = 0.dp, shadowElevation = 8.dp,
            shape = RoundedCornerShape(K.rTile), border = androidx.compose.foundation.BorderStroke(0.5.dp, K.separator),
        ) {
            STAYS.forEach { m ->
                DropdownMenuItem(
                    text = { Text(named(m), style = K.type.body, color = if (m == stayMin) K.accentInk else K.text) },
                    onClick = { open = false; onStay(m) },
                )
            }
        }
    }
}

// One place of the way. here: the rider's own position, its ring in the accent like a location dot.
@Composable
private fun Endpoint(label: String, here: Boolean, dot: Boolean, onClick: () -> Unit, placeholder: Boolean = false) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = K.gap4, vertical = K.gap3),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(K.gap3),
    ) {
        Canvas(Modifier.size(10.dp)) {
            val w = size.width
            if (dot) drawCircle(K.text, w * .40f, Offset(w * .5f, w * .5f))
            else drawCircle(if (here) K.accent else K.textTertiary, w * .34f, Offset(w * .5f, w * .5f), style = Stroke(w * .16f))
        }
        Text(
            label, style = K.type.body, color = if (placeholder || label.endsWith("…")) K.textTertiary else K.text,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
        )
    }
}

@Composable
fun DepartRow(label: String, onWhen: () -> Unit, order: String, onOrder: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = K.gap4, end = K.gap4, bottom = K.gap2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(K.gap2),
    ) {
        KavChip(label, selected = false, onClick = onWhen, trailing = Icons.Rounded.ExpandMore)
        KavChip(order, selected = false, onClick = onOrder, trailing = Icons.Rounded.ExpandMore)
    }
}

internal class DepLabel(
    val text: String, val dep: Transit.Departure, val isNow: Boolean = false, val isClock: Boolean = false,
    val own: Boolean = false, val minutes: Int = -1,
)

// Minutes for the next hour, a clock time after that, with the day when it isn't today
// (on Shabbat the first bus can be the next evening). own: the trip the route is built on (a route card's first ride's),
// always among those listed, in the third place when it comes later; marked when one listed leaves before it (issue 74:
// "Leaves in 5, 11, 22" on a card built on another bus).
internal fun departLabels(deps: List<Transit.Departure>, now: Long, own: Long = 0L): Pair<List<DepLabel>, Boolean> {
    val coming = deps.sortedBy { it.timeUtc }.filter { it.timeUtc >= now - 60 }
    val mine = if (own == 0L) null else coming.firstOrNull { it.tripId == own }
    val next = coming.take(3).let { first -> if (mine == null || mine in first) first else first.take(2) + mine }
    val mins = next.map { d -> ((d.timeUtc - now) / 60).toInt().takeIf { it in 0..60 && !d.rtDropped } }
    val allMinutes = mins.all { it != null } && mins.any { it != null && it > 0 }
    var dayShown = 0L
    val out = next.mapIndexed { i, d ->
        val m = mins[i]
        when {
            m == null -> {
                val days = daysAhead(d.timeUtc, now).coerceAtLeast(0)
                DepLabel(clockLabel(d.timeUtc, if (days == dayShown) 0L else days), d, isClock = true).also { dayShown = days }
            }
            m <= 0 -> DepLabel(T("now", "עכשיו"), d, isNow = true)
            allMinutes -> DepLabel("$m", d, minutes = m)
            else -> DepLabel(T("$m min", "$m דק׳"), d, minutes = m)
        }.let { l -> if (i > 0 && d == mine) DepLabel(l.text, d, l.isNow, l.isClock, own = true, minutes = l.minutes) else l }
    }
    return out to allMinutes
}

// The route's own departure, said where it's marked (underlined) among a card's. Spoken, so the minutes in full.
internal fun ownSaid(l: DepLabel): String = when {
    l.isNow -> T("This route takes the one leaving now.", "המסלול הזה בנוי על היציאה של עכשיו.")
    l.isClock -> T("This route takes the one at ${l.text}.", "המסלול הזה בנוי על היציאה של ${l.text}.")
    else -> T(
        "This route takes the one in ${l.minutes} min.",
        if (l.minutes == 1) "המסלול הזה בנוי על היציאה שבעוד דקה." else "המסלול הזה בנוי על היציאה שבעוד ${l.minutes} דקות.",
    )
}

// How many days on a time is, for saying "tomorrow": by the day that runs to the night's break at 01:00, so a train at
// 00:12 an hour from now is tonight's, and from 01:00 the morning's first bus is today's.
internal fun daysAhead(t: Long, now: Long): Long {
    val zone = ISRAEL.toZoneId()
    fun day(s: Long) = java.time.Instant.ofEpochSecond(s).atZone(zone).minusHours(NIGHT_BREAK_HOUR).toLocalDate()
    return java.time.temporal.ChronoUnit.DAYS.between(day(now), day(t))
}

private const val NIGHT_BREAK_HOUR = 1L

private fun clockLabel(t: Long, days: Long): String {
    val time = hm.format(Date(t * 1000))
    return when (days) {
        0L -> time
        1L -> T("tomorrow $time", "מחר $time")
        else -> java.time.format.DateTimeFormatter.ofPattern("EEEE", T.locale)
            .format(java.time.Instant.ofEpochSecond(t).atZone(ISRAEL.toZoneId())) + " " + time
    }
}

// Each departure's words in the row and what follows them: a comma after all but the last, and the minutes' unit after
// the last when all are in minutes. The unit is part of that label's own text, so it comes and goes in the same roll as
// the numbers change (to "N min" or a clock time) instead of at once while they still show the old ones.
internal fun departRowTexts(labels: List<DepLabel>, allMinutes: Boolean): List<Pair<String, String>> =
    labels.mapIndexed { i, l ->
        if (i < labels.lastIndex) (l.text + ",") to "" else l.text to (if (allMinutes) " " + T("min", "דק׳") else "")
    }

@Composable
internal fun DepartureTimes(deps: List<Transit.Departure>, now: Long) {
    val (labels, allMinutes) = departLabels(deps, now)
    val texts = departRowTexts(labels, allMinutes)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(K.gap1), verticalArrangement = Arrangement.spacedBy(K.gap1)) {
        labels.forEachIndexed { index, label ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (index == 0 && depMark(label.dep) != DepMark.NONE) {
                    DepMarkGlyph(label.dep, 12.dp); Spacer(Modifier.width(4.dp))
                }
                val (words, unit) = texts[index]
                val dim = K.dim
                LiveText(
                    buildAnnotatedString {
                        withStyle(SpanStyle(color = depColour(label.dep), fontWeight = FontWeight.Medium)) { append(words) }
                        if (unit.isNotEmpty()) withStyle(SpanStyle(color = dim)) { append(unit) }
                    },
                    style = androidx.compose.material3.LocalTextStyle.current.copy(fontSize = 14.sp),
                )
            }
        }
    }
    // The words for a vehicle held up in traffic, so the ride can take longer than planned too. They open and
    // close under the times instead of pushing what's below in one jump.
    val delayed = labels.firstOrNull()?.dep?.takeIf { it.delayed }
    var heavy by remember { mutableStateOf(false) }
    if (delayed != null) heavy = delayed.traffic == HEAVY_TRAFFIC
    androidx.compose.animation.AnimatedVisibility(
        delayed != null,
        enter = androidx.compose.animation.expandVertically(androidx.compose.animation.core.spring(dampingRatio = 1f, stiffness = 500f)) +
            androidx.compose.animation.fadeIn(tween(200, delayMillis = 60)),
        exit = androidx.compose.animation.shrinkVertically(androidx.compose.animation.core.spring(dampingRatio = 1f, stiffness = 500f)) +
            androidx.compose.animation.fadeOut(tween(120)),
    ) {
        Text(
            T("Delay due to traffic", "עיכוב בגלל עומסי תנועה"),
            fontSize = 12.sp, color = if (heavy) K.critical else K.problem,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

// Traffic status: 1 none, 2 medium, 3 heavy.
internal const val HEAVY_TRAFFIC = 3

@Composable
internal fun PlatformTag(platform: String) {
    if (platform.isBlank()) return
    Row(
        Modifier.panel(K.rBadge)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            T("Platform $platform", "רציף $platform"),
            fontSize = 12.sp, color = K.text, fontWeight = FontWeight.Medium,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

// A late train beside its platform: its timetable time struck and the time it leaves now ("7:50 7:54 PM"), the day's
// half said once. Nothing to add up: "4 min late" under a "10 min" was read as 4 more. Laid out left to right in Hebrew
// too: two times alone (a 24-hour clock) would otherwise swap places with the language.
@Composable
internal fun LateTag(late: Int, rtUtc: Long, staticUtc: Long) {
    val clock = clockFormat()
    val at = clock.format(Date(rtUtc * 1000))
    val was = clock.format(Date(staticUtc * 1000))
    val half = at.substringAfterLast(' ', "").takeIf { it.isNotEmpty() && was.endsWith(" $it") }
    Row(
        Modifier.panel(K.rBadge)
            .padding(horizontal = 6.dp, vertical = 2.dp)
            .clearAndSetSemantics { contentDescription = lateLabel(late) + ", " + at },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(color = K.muted, textDecoration = androidx.compose.ui.text.style.TextDecoration.LineThrough)) {
                    append(if (half != null) was.removeSuffix(" $half") else was)
                }
                append(" ")
                withStyle(SpanStyle(color = K.critical)) { append(at) }
            },
            fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1,
            style = androidx.compose.material3.LocalTextStyle.current.copy(textDirection = androidx.compose.ui.text.style.TextDirection.Ltr),
        )
    }
}

// One badge per ride: every line that can take it, "90 / 29 / 27".
@Composable
private fun RouteChoices(ride: Transit.Leg, r: Transit.Resolved) {
    val labels = ride.lineChoices.mapNotNull { id ->
        ride.options.firstOrNull { it.lineId == id }?.shortName?.ifBlank { null } ?: r.line(id)?.number?.ifBlank { null }
    }.distinct()
    // Each number is isolated in the reading direction, or a Hebrew letter in one ("33א / 29 / 501") pulls the
    // numbers after it to its side ("33501 / 29 / א"). A long list wraps after a slash, never between a number and
    // its slash.
    val isolate = if (T.rtl) '\u2067' else '\u2066'
    LineBadgeOnline(ride.lineId, labels.joinToString("\u00A0/ ") { "$isolate${it.replace(' ', '\u00A0')}\u2069" }, r)
}

fun depColour(d: Transit.Departure): Color = when (d.state) {
    Transit.TimeState.REAL_TIME, Transit.TimeState.REAL_TIME_HIGH -> K.realtime
    Transit.TimeState.REAL_TIME_MEDIUM -> K.problem
    Transit.TimeState.REAL_TIME_LOW, Transit.TimeState.OUT_OF_SHAPE -> K.critical
    Transit.TimeState.REAL_TIME_DROPPED, Transit.TimeState.CANCELED -> K.dim
    Transit.TimeState.STATIC, Transit.TimeState.STATISTICAL, Transit.TimeState.FREQUENCY -> K.scheduled
}

enum class DepMark { LIVE, LIVE_STILL, LIVE_OFF, WARNING, CLOCK, DELAY, NONE }

fun depMark(d: Transit.Departure): DepMark = when {
    d.state == Transit.TimeState.CANCELED || d.state == Transit.TimeState.FREQUENCY -> DepMark.NONE
    d.delayed -> DepMark.DELAY
    else -> when (d.state) {
        Transit.TimeState.REAL_TIME, Transit.TimeState.REAL_TIME_HIGH,
        Transit.TimeState.REAL_TIME_MEDIUM -> DepMark.LIVE
        Transit.TimeState.REAL_TIME_LOW -> DepMark.LIVE_STILL
        Transit.TimeState.REAL_TIME_DROPPED -> DepMark.LIVE_OFF
        Transit.TimeState.OUT_OF_SHAPE -> DepMark.WARNING
        else -> DepMark.CLOCK
    }
}

// footer: something of the card's own under it, as the taxi card's Gett button. asked: the time a search leaving at a time
// was for, which its departures start from (cardDepartures()).
@Composable
fun ItineraryCard(it: Transit.Itinerary, r: Transit.Resolved, asked: Long = 0, footer: (@Composable () -> Unit)? = null, onClick: (() -> Unit)? = null) {
    val now = System.currentTimeMillis() / 1000
    // What comes in after the card (live departures, alerts, tags) grows it in place instead of in one jump.
    Column(
        Modifier.fillMaxWidth()
            .panel(K.rCard)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .animateContentSize(androidx.compose.animation.core.spring(dampingRatio = 1f, stiffness = 500f))
            .padding(K.gap4),
        verticalArrangement = Arrangement.spacedBy(K.gap3),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // Numbers large and units small, the same for minutes and hours.
            Row(Modifier.weight(1f)) {
                durParts(it.durationMin).forEachIndexed { i, (n, unit) ->
                    Text(if (i > 0) " $n" else "$n", style = K.type.title.tabular, maxLines = 1, modifier = Modifier.alignByBaseline())
                    Text(" $unit", style = K.type.subhead, maxLines = 1, modifier = Modifier.alignByBaseline())
                }
            }
            // Said in words, as the arrow between the times isn't. A route whose time to leave has come leaves now: its own
            // time, often the very time asked (the margin at the stop goes back to it), would read as gone.
            val leave = leaveTime(it, r, emptyMap(), now, asked)
            val leaving = leave?.now ?: leavesNow(it, now)
            val dep = if (leaving) T("Now", "עכשיו") else hm.format(Date((leave?.at ?: it.dep) * 1000))
            val arr = hm.format(Date(it.arr * 1000))
            Row(
                Modifier.clearAndSetSemantics {
                    contentDescription = if (leaving) T("Leaves now, arrives $arr", "יציאה עכשיו, הגעה ב-$arr")
                    else T("Leaves $dep, arrives $arr", "יציאה ב-$dep, הגעה ב-$arr")
                },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // A route's times as live ones move them: they roll.
                LiveText(dep, style = K.type.subhead.tabular, color = K.textTertiary)
                Icon(
                    Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null, tint = K.textTertiary,
                    modifier = Modifier.padding(horizontal = K.gap1).size(14.dp),
                )
                LiveText(arr, style = K.type.subhead.tabular, color = K.text)
            }
        }
        RouteStrip(it, r)
        DepartureLine(it, r, now, asked)
        val notes = cardNotes(it, r)
        var noted by remember { mutableStateOf(notes) }
        if (notes.isNotEmpty()) noted = notes
        androidx.compose.animation.AnimatedVisibility(
            notes.isNotEmpty(),
            enter = androidx.compose.animation.expandVertically(androidx.compose.animation.core.spring(dampingRatio = 1f, stiffness = 500f), expandFrom = androidx.compose.ui.Alignment.Top) +
            androidx.compose.animation.fadeIn(tween(200, delayMillis = 60)),
        exit = androidx.compose.animation.shrinkVertically(androidx.compose.animation.core.spring(dampingRatio = 1f, stiffness = 500f), shrinkTowards = androidx.compose.ui.Alignment.Top) +
            androidx.compose.animation.fadeOut(tween(120)),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(K.gap3)) {
                noted.forEachIndexed { i, (_, label) ->
                    // The fare's dot parts them, as on the line above.
                    if (i > 0) Text("•", style = K.type.subhead, color = K.dim)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(K.gap1)) {
                        GlobeGlyph()
                        Text(label, style = K.type.subhead)
                    }
                }
            }
        }
        // Every ride on a vehicle marked wheelchair accessible (the timetable says nothing of stops and walks): a tag after the planner's.
        RouteTags(it, last = if (Shown.accessibility && it.accessible) T("Wheelchair accessible", "נגיש לכיסא גלגלים") else null, few = fewLeftTags(it, r))
        footer?.invoke()
    }
}

// A route whose time to leave has come, while leaving now still gets to its first ride by the plan's time: the minutes
// gone come off its time at the stop. Past that, and for a route with no ride, its own time stands.
internal fun leavesNow(it: Transit.Itinerary, now: Long): Boolean {
    val i = it.legs.indexOfFirst { l -> l.kind == Transit.LegKind.RIDE }
    if (i < 0 || it.dep > now) return false
    val atStop = it.legs.getOrNull(i - 1)?.takeIf { l -> l.kind == Transit.LegKind.WAIT }?.dep ?: it.legs[i].dep
    return now - it.dep <= it.legs[i].dep - atStop
}

private class StripItem(
    val kind: Transit.LegKind,
    val minutes: Int,
    val alert: Int = 0,
    val ride: Transit.Leg? = null,
    val meters: Int = 0,
)

private fun stripItems(it: Transit.Itinerary): List<StripItem> {
    val out = ArrayList<StripItem>()
    for (l in it.legs) {
        if (l.pathway) continue
        when (l.kind) {
            Transit.LegKind.WALK -> {
                val last = out.lastOrNull()
                if (last != null && last.kind == Transit.LegKind.WALK) {
                    out[out.size - 1] = StripItem(Transit.LegKind.WALK, last.minutes + l.minutes, meters = last.meters + l.meters)
                } else out.add(StripItem(Transit.LegKind.WALK, l.minutes, meters = l.meters))
            }
            Transit.LegKind.RIDE, Transit.LegKind.TAXI, Transit.LegKind.BIKE -> {
                val alert = it.legs.getOrNull(it.legs.indexOf(l) - 1)
                    ?.takeIf { w -> w.kind == Transit.LegKind.WAIT }?.alertCategory ?: 0
                out.add(StripItem(l.kind, l.minutes, alert, l, l.meters))
            }
            else -> {}
        }
    }
    return out.filter { s -> s.kind != Transit.LegKind.WALK || s.minutes >= 1 }
}

private fun showMinutes(leg: StripItem): Boolean = stripShowsMinutes(leg.minutes)

// A step's minutes show in a route's strip from five on; a shorter walk is its walker alone.
internal fun stripShowsMinutes(minutes: Int): Boolean = minutes >= 5

// A walk in a route's strip: the walker, with its minutes where they show, or its distance when the walk is the whole
// route, whose minutes the card's time already says. Home's latest route draws its walks with it too, so the two can't
// come to differ.
@Composable
internal fun StripWalk(minutes: Int, distance: String? = null) {
    Row(
        Modifier.height(28.dp).clearAndSetSemantics {
            contentDescription = when {
                distance != null -> T("Walk $distance", "הליכה $distance")
                stripShowsMinutes(minutes) -> T("Walk $minutes min", "הליכה $minutes דק׳")
                else -> T("Walk", "הליכה")
            }
        },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WalkGlyph(Ink.muted, 18.dp)
        val said = distance ?: "$minutes".takeIf { stripShowsMinutes(minutes) }
        if (said != null) {
            Spacer(Modifier.width(4.dp))
            Text(said, fontSize = 14.sp, color = Ink.text)
        }
    }
}

// A route that is one walk or one ride on a bike: the strip says how far, as the card's time says how long.
private fun aloneDistance(shown: List<StripItem>): String? =
    shown.singleOrNull()?.takeIf { it.kind != Transit.LegKind.RIDE && it.kind != Transit.LegKind.TAXI && it.meters > 0 }
        ?.let { distanceLabel(it.meters.toDouble()) }

private val PIP_OVERHANG = 5.dp

@Composable
internal fun RouteStrip(it: Transit.Itinerary, r: Transit.Resolved) {
    val shown = stripItems(it)
    val distance = aloneDistance(shown)
    FlowRow(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        shown.forEachIndexed { i, leg ->
            // Each arrow travels with the step after it, so a wrapped row never leaves one at a line's end.
            Row(
                Modifier.align(Alignment.CenterVertically),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
            if (i > 0) Chevron(size = 11.dp)
            when (leg.kind) {
                Transit.LegKind.RIDE -> Box(
                    Modifier.padding(vertical = PIP_OVERHANG, horizontal = PIP_OVERHANG),
                ) {
                    leg.ride?.let { RouteChoices(it, r) }
                    val alert = maxOf(leg.alert, leg.ride?.let { RideAlerts.of(r.line(it.lineId), it, r)?.category } ?: 0)
                    // An alert that comes in once the line's alerts are read grows out of the badge's corner.
                    var raised by remember { mutableStateOf(alert) }
                    if (alert >= 3) raised = alert
                    androidx.compose.animation.AnimatedVisibility(
                        alert >= 3,
                        Modifier.align(Alignment.TopEnd).offset(x = PIP_OVERHANG, y = -PIP_OVERHANG),
                        enter = androidx.compose.animation.scaleIn(androidx.compose.animation.core.spring(dampingRatio = .7f, stiffness = 500f)) +
                            androidx.compose.animation.fadeIn(tween(150)),
                        exit = androidx.compose.animation.scaleOut(tween(150)) + androidx.compose.animation.fadeOut(tween(150)),
                    ) {
                        AlertPip(raised)
                    }
                }
                Transit.LegKind.TAXI -> leg.ride?.let { GettPill(it) }
                Transit.LegKind.BIKE -> Row(
                    Modifier.height(28.dp).clearAndSetSemantics {
                        contentDescription = when {
                            distance != null -> T("Cycle $distance", "רכיבה $distance")
                            showMinutes(leg) -> T("Cycle ${leg.minutes} min", "רכיבה ${leg.minutes} דק׳")
                            else -> T("Cycle", "רכיבה")
                        }
                    },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CycleGlyph(leg.ride)
                    val said = distance ?: "${leg.minutes}".takeIf { showMinutes(leg) }
                    if (said != null) {
                        Spacer(Modifier.width(4.dp))
                        Text(said, fontSize = 14.sp, color = Ink.text)
                    }
                }
                else -> StripWalk(leg.minutes, distance)
            }
            }
        }
    }
}

// The rides few of whose departures are left today, each in a tag's words: the lines on its badge and how many more
// times they leave that stop, the ride's own counted (data/LeftToday). A route tagged the last trip doesn't say so
// again for a line. No "today" in the words: the ride's day may be tomorrow's, or run past midnight ("Leaves tomorrow
// 2:05 AM" beside "last today" read as a mistake).
@Composable
internal fun fewLeftTags(trip: Transit.Itinerary, r: Transit.Resolved): List<String> {
    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val rides = trip.legs.filter { it.kind == Transit.LegKind.RIDE }
    // Counts made before show with the card; the rest are read off the main thread. Each answer is kept with the
    // route it is of, so another route's never shows in its place.
    val read by androidx.compose.runtime.produceState(trip to rides.map { LeftToday.known(it, r) }, trip, r) {
        value = trip to kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val net = uk.noammm.kav.Loaded.net ?: runCatching { uk.noammm.kav.loadNet(app) }.getOrNull()
            rides.map { ride -> LeftToday.count(net, { day -> net != null && Timetable.covers(app, net, day) }, ride, r) }
        }
    }
    val counts = if (read.first === trip) read.second else rides.map { LeftToday.known(it, r) }
    val lastTrip = "last_departure" in trip.tags
    return rides.mapIndexedNotNull { i, ride ->
        val n = counts.getOrNull(i)?.takeIf { it <= LeftToday.FEW && !(it == 1 && lastTrip) } ?: return@mapIndexedNotNull null
        val numbers = ride.lineChoices.mapNotNull { id ->
            ride.options.firstOrNull { it.lineId == id }?.shortName?.ifBlank { null } ?: r.line(id)?.number?.ifBlank { null }
        }.distinct()
        val shown = numbers.joinToString(" / ") { T.iso(it) }
        val lines = if (numbers.size == 1) T("Line $shown", "קו $shown") else T("Lines $shown", "קווים $shown")
        if (n == 1) T("$lines: last ride", "$lines: נסיעה אחרונה") else T("$lines: $n rides left", "$lines: נשארו $n נסיעות")
    }
}

@Composable
private fun LineBadgeOnline(lineId: Int, shortName: String, r: Transit.Resolved) {
    val info = r.line(lineId)
    val agency = info?.agencyId ?: -1
    val rt = if (info != null) r.routeType(agency) else 3
    val label = shortName.ifBlank { null } ?: info?.number?.ifBlank { null }
    val plate = linePlate(rt, agency) { Operators.of(r, agency) }
    val said = lineDescription(rt, label)
    // The strip look for buses, when chosen in Settings.
    BadgeLookSwitch(K.lineBadgeAppearance == LineBadgeAppearance.STRIP && modeOf(rt) == Mode.BUS) { strip ->
        if (strip) Box(Modifier.clearAndSetSemantics { contentDescription = said }) {
            LinePlateBadge(label, Mode.BUS, plate, look = LineBadgeAppearance.STRIP)
        } else Column(
            Modifier.clearAndSetSemantics { contentDescription = said }
                .clip(RoundedCornerShape(K.rBadge)).background(plate?.fill ?: Ink.badgePlate)
                .border(1.dp, plate?.edge ?: Ink.borderStrong, RoundedCornerShape(K.rBadge)),
        ) {
            Row(
                Modifier.padding(start = 5.dp, end = if (label == null) 5.dp else 6.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AgencyMark(rt, agency, plate?.ink ?: Ink.muted, 14.dp)
                if (label != null) {
                    Spacer(Modifier.width(4.dp))
                    Text(
                        label, style = K.type.bodyStrong, color = plate?.ink ?: Ink.text,
                        maxLines = 3, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

// A bike-kind leg: the rider's own bike, or a shared one picked up in the street, and what it is.
@Composable
internal fun CycleGlyph(leg: Transit.Leg?, tint: Color = Ink.muted, size: androidx.compose.ui.unit.Dp = 18.dp) {
    val icon = when (leg?.shared) {
        3, 4 -> Icons.Rounded.ElectricScooter
        5 -> Icons.Rounded.Moped
        -1 -> Icons.Rounded.DirectionsCar
        else -> null
    }
    // A scooter or moped faces the way the trip reads, as the bike does; the car is seen from the front.
    val turned = icon != Icons.Rounded.DirectionsCar && androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    if (icon == null) BikeGlyph(tint, size)
    else Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(size).graphicsLayer { if (turned) scaleX = -1f })
}

// The same leg in words, with who runs a shared vehicle and how long it takes, unless that is said beside it.
internal fun cycleLabel(leg: Transit.Leg, minutes: Boolean = true): String {
    val what = when (leg.shared) {
        0 -> T("Cycle", "אופניים")
        3, 4 -> T("Shared scooter", "קורקינט שיתופי")
        5 -> T("Shared moped", "קטנוע שיתופי")
        -1 -> T("Shared car", "רכב שיתופי")
        else -> T("Shared bike", "אופניים שיתופיים")
    }
    return listOf(what, leg.sharedBy, if (minutes) durMinutes(leg.minutes) else "").filter { it.isNotBlank() }.joinToString(" · ")
}

@Composable
internal fun BikeGlyph(tint: Color = K.muted, size: androidx.compose.ui.unit.Dp = 18.dp) {
    Canvas(Modifier.size(size)) { mirrorInRtl {
        val w = this.size.width; val h = this.size.height; val sw = w * .08f
        drawCircle(tint, w * .22f, Offset(w * .24f, h * .70f), style = Stroke(sw))
        drawCircle(tint, w * .22f, Offset(w * .76f, h * .70f), style = Stroke(sw))
        drawLine(tint, Offset(w * .24f, h * .70f), Offset(w * .46f, h * .38f), sw, StrokeCap.Round)
        drawLine(tint, Offset(w * .46f, h * .38f), Offset(w * .76f, h * .70f), sw, StrokeCap.Round)
        drawLine(tint, Offset(w * .46f, h * .38f), Offset(w * .66f, h * .38f), sw, StrokeCap.Round)
    } }
}

// The platform a card's train leaves from, for its line of departures. Only when the first time listed there is that
// train's: after an earlier train's time it would read as that one's platform.
internal fun cardPlatform(ride: Transit.Leg?, wait: Transit.Leg?, r: Transit.Resolved, labels: List<DepLabel>): String =
    if (ride != null && r.isTrain(ride) && labels.firstOrNull()?.let { it.dep.tripId == ride.tripId } != false) r.platform(ride, wait) else ""

@Composable
private fun DepartureLine(it: Transit.Itinerary, r: Transit.Resolved, now: Long, asked: Long) {
    val taxi = it.legs.take(2).firstOrNull { l -> l.kind == Transit.LegKind.TAXI }
    if (taxi != null) {
        val mins = minsLeft(taxi.dep - now)
        LiveText(
            T(
                "Pickup in $mins min",
                "איסוף בעוד $mins דק׳",
            ),
            style = K.type.subhead,
        )
        return
    }
    // A shared bike or scooter route has no departures: say what it rides and who runs it, and its
    // minutes unless they are the whole route's, which the card's time says.
    val shared = it.legs.firstOrNull { l -> l.shared != 0 }
    if (shared != null && it.legs.none { l -> l.kind == Transit.LegKind.RIDE }) {
        Text(cycleLabel(shared, minutes = shared.minutes != it.durationMin), style = K.type.subhead)
        return
    }
    val rideIndex = it.legs.indexOfFirst { leg -> leg.kind == Transit.LegKind.RIDE }
    val ride = it.legs.getOrNull(rideIndex)
    val wait = it.legs.getOrNull(rideIndex - 1)?.takeIf { leg -> leg.kind == Transit.LegKind.WAIT }
    val stop = (wait?.fromStop ?: ride?.fromStop)?.takeIf { id -> id > 0 }?.let { id -> r.stopName(id) }
    // When the rider gets to the stop: the end of the walk to it (the ride as the trip's first leg starts at the stop).
    val reach = it.legs.getOrNull(rideIndex - (if (wait != null) 2 else 1))?.takeIf { leg -> leg.kind == Transit.LegKind.WALK }?.arr ?: 0L
    val deps = ride?.let { leg -> r.cardDepartures(leg, wait, asked = asked, reach = reach) }.orEmpty()
    val (labels, allMinutes) = departLabels(deps, now, own = ride?.tripId ?: 0L)
    val amount = Shown.fareProfile.price(it)
    val fare = if (amount >= 0) "%s%.2f".format(Locale.US, it.currency.ifBlank { "" }, amount / 100.0) else null

    val platform = cardPlatform(ride, wait, r, labels)
    val lead = labels.firstOrNull()?.dep
    // The line opens once its departures or stop come in, and a new live time rolls in where the old one was, the rest
    // of the line staying put or sliding over to make room.
    androidx.compose.animation.AnimatedVisibility(
        labels.isNotEmpty() || stop != null || fare != null || platform.isNotBlank(),
        enter = androidx.compose.animation.expandVertically(androidx.compose.animation.core.spring(dampingRatio = 1f, stiffness = 500f), expandFrom = androidx.compose.ui.Alignment.Top) +
        androidx.compose.animation.fadeIn(tween(200, delayMillis = 60)),
        exit = androidx.compose.animation.shrinkVertically(androidx.compose.animation.core.spring(dampingRatio = 1f, stiffness = 500f), shrinkTowards = androidx.compose.ui.Alignment.Top) +
        androidx.compose.animation.fadeOut(tween(120)),
    ) {
    LiveText(
        buildAnnotatedString {
            if (labels.isNotEmpty()) {
                val first = labels.first()
                val prefix = if (first.isNow || first.isClock) T("Leaves ", "יציאה ") else T("Leaves in ", "יציאה בעוד ")
                withStyle(SpanStyle(color = K.dim)) { append(prefix) }
                if (lead != null && depMark(lead) != DepMark.NONE) appendInlineContent(MARK, "·")
            }
            labels.forEachIndexed { i, l ->
                if (i > 0) withStyle(SpanStyle(color = K.dim)) { append(", ") }
                // The route's own bus underlined, when another listed leaves before it.
                withStyle(SpanStyle(color = depColour(l.dep), fontWeight = FontWeight.Medium,
                    textDecoration = if (l.own) androidx.compose.ui.text.style.TextDecoration.Underline else null)) {
                    append(l.text)
                }
            }
            if (labels.isNotEmpty() && allMinutes) {
                withStyle(SpanStyle(color = K.dim)) { append(T(" min", " דק׳")) }
            }
            if (stop != null) {
                withStyle(SpanStyle(color = K.dim)) {
                    append(if (labels.isEmpty()) T("From ", "מ" + heMark(stop, "־")) else T(" from ", " מ" + heMark(stop, "־")))
                    // Isolated, so a Hebrew name in an English line doesn't pull the fare's bullet to its other side.
                    append("\u2068$stop\u2069")
                }
            }
            // The platform belongs to the stop, so it follows its name, and never parts from its number at a line's end.
            if (platform.isNotBlank()) withStyle(SpanStyle(color = K.dim)) {
                append(if (stop != null) T(", platform\u00A0$platform", ", רציף\u00A0$platform") else T(" • Platform\u00A0$platform", " • רציף\u00A0$platform"))
            }
            if (fare != null) withStyle(SpanStyle(color = K.dim)) { append(" • $fare") }
        },
        inlineContent = mapOf(
            // The mark keeps a little room of its own, so the first time never touches it.
            MARK to InlineTextContent(
                Placeholder(17.sp, 13.sp, PlaceholderVerticalAlign.TextCenter),
            ) {
                val size = with(androidx.compose.ui.platform.LocalDensity.current) { 13.sp.toDp() }
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                    lead?.let { DepMarkGlyph(it, size) }
                }
            },
        ),
        modifier = labels.firstOrNull { l -> l.own }?.let { o -> Modifier.semantics { stateDescription = ownSaid(o) } } ?: Modifier,
        style = K.type.subhead,
        // A third line only with a platform, so a long station's name never costs the line its fare.
        maxLines = if (platform.isNotBlank()) 3 else 2, overflow = TextOverflow.Ellipsis,
    )
    }
}

private const val MARK = "mark"

private fun cardNotes(it: Transit.Itinerary, r: Transit.Resolved): List<Pair<String, String>> {
    val out = ArrayList<Pair<String, String>>(1)
    val g = if (Shown.co2) uk.noammm.kav.data.Emissions.grams(it, r) else -1
    if (g >= 0) out.add("co2" to co2(g))
    return out
}


@Composable
internal fun GlobeGlyph(
    tint: Color = K.muted,
    cut: Color = K.co2Pill,
    size: androidx.compose.ui.unit.Dp = 13.dp,
) {
    Canvas(Modifier.size(size)) {
        val w = this.size.width; val r = w * .5f
        drawCircle(tint, r, Offset(r, r))
        val sw = w * .085f
        drawLine(cut, Offset(r, w * .06f), Offset(r, w * .94f), sw)
        drawLine(cut, Offset(w * .10f, w * .36f), Offset(w * .90f, w * .36f), sw)
        drawLine(cut, Offset(w * .10f, w * .64f), Offset(w * .90f, w * .64f), sw)
    }
}
