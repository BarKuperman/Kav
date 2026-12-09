package uk.noammm.kav.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import uk.noammm.kav.KavModel
import uk.noammm.kav.TripNotice
import uk.noammm.kav.plateIcon
import uk.noammm.kav.trackerIcon
import uk.noammm.kav.tripNotice
import kotlin.math.roundToInt

// The same card the trip notification shows: what to do now, and the trip as one bar.
@Composable
fun PipOverlay(model: KavModel) {
    val journey = model.activeJourney
    var now by remember { mutableLongStateOf(System.currentTimeMillis() / 1000) }
    LaunchedEffect(Unit) {
        while (true) { now = System.currentTimeMillis() / 1000; kotlinx.coroutines.delay(15_000) }
    }
    Box(Modifier.fillMaxSize().background(K.bg), contentAlignment = Alignment.CenterStart) {
        val accent = K.accent.toArgb()
        val n = journey?.let { remember(it, model.journeyStep, model.fix, now, accent) {
            tripNotice(it, model.journeyStep, model.fix, now, accent)
        } }
        if (n == null) {
            Text(T("Trip ended", "הנסיעה הסתיימה"), style = K.type.body, color = K.dim, modifier = Modifier.padding(K.gap4))
            return@Box
        }
        Column(
            Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.SpaceEvenly,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val plate = remember(n.glyph, n.tint) { plateIcon(n.glyph, n.tint).asImageBitmap() }
                Image(plate, contentDescription = null, modifier = Modifier.size(30.dp))
                // When the bus leaves your stop, or gets you to yours, in the search results' colours for that time.
                val due = n.due?.let { depColour(it) }
                Column(Modifier.weight(1f)) {
                    // What the chip beside it already says (the minutes, or how far) is left off the title, which is then
                    // the line waited for or the place gone to, and gets the room.
                    FitText(pipTitle(n), K.type.subhead.copy(color = K.text, fontWeight = FontWeight.SemiBold))
                    FitText(listOf(n.brief, n.arrive).filter { it.isNotBlank() }.joinToString(" · "), K.type.subhead)
                }
                if (n.chip.isNotBlank()) LiveText(
                    n.chip, style = K.type.caption, color = due ?: K.text, maxLines = 1,
                    modifier = Modifier.clip(K.capsule).background(K.plate).padding(horizontal = 7.dp, vertical = 2.dp),
                )
            }
            TripBar(n)
        }
    }
}

@Composable
private fun TripBar(n: TripNotice) {
    val tracker = remember(n.glyph, n.tint) { trackerIcon(n.glyph, n.tint).asImageBitmap() }
    val bg = K.bg
    Canvas(Modifier.fillMaxWidth().height(20.dp)) {
        val rtl = layoutDirection == LayoutDirection.Rtl
        fun at(x: Float) = if (rtl) size.width - x else x
        val bar = 6.dp.toPx()
        val gap = 2.dp.toPx()
        val total = n.max.coerceAtLeast(1).toFloat()
        val y = size.height / 2
        var x = 0f
        for ((length, colour) in n.parts) {
            val w = length / total * size.width
            val a = at(x + gap / 2); val b = at(x + w - gap / 2)
            drawRoundRect(
                Color(colour), topLeft = Offset(minOf(a, b), y - bar / 2),
                size = Size(kotlin.math.abs(b - a).coerceAtLeast(bar), bar), cornerRadius = CornerRadius(bar / 2),
            )
            x += w
        }
        // The rides' stops, as the map draws them: a ring in the line's colour, grey once passed. One too close to the
        // last ring drawn is left out, so stops close together (a loop's) don't run into a smudge; the last always shows.
        var lastRing = Float.NEGATIVE_INFINITY
        n.stops.forEachIndexed { i, (place, colour) ->
            val x = place / total * size.width
            val last = i == n.stops.lastIndex
            if (x - lastRing < bar * 2.4f && !last) return@forEachIndexed
            lastRing = x
            val c = Offset(at(x), y)
            drawCircle(bg, bar * 0.95f, c)
            drawCircle(Color(colour), bar * 0.6f, c, style = Stroke(1.5.dp.toPx()))
        }
        val t = size.height
        val cx = at((n.progress / total * size.width).coerceAtMost(size.width - t / 2).coerceAtLeast(t / 2))
        drawImage(
            tracker, dstOffset = IntOffset((cx - t / 2).roundToInt(), 0),
            dstSize = IntSize(t.roundToInt(), t.roundToInt()),
        )
    }
}

// The notice's title without what its chip says: the time a ride leaves or arrives at ("Bus 7 · 3 min", "3 min · Savidor"),
// or how far a walk still is ("350 m · Savidor").
internal fun pipTitle(n: TripNotice): String = when {
    n.dueText.isNotEmpty() && n.title.endsWith(" · ${n.dueText}") -> n.title.removeSuffix(" · ${n.dueText}")
    n.chip.isNotEmpty() && n.title.startsWith("${n.chip} · ") -> n.title.removePrefix("${n.chip} · ")
    else -> n.title
}

// The smallest a line of the small window gets, as a segment's label elsewhere.
private const val FIT_MIN_SP = 10f

// One line at the largest size, from the style's own down to FIT_MIN_SP, at which all of it fits: measured before it
// is drawn, so it never shows cut and then shrinks. Too long even then, it ends in "…".
@Composable
private fun FitText(text: String, style: androidx.compose.ui.text.TextStyle) {
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val room = constraints.maxWidth
        val size = remember(text, style, room) {
            var s = style.fontSize.value
            while (s > FIT_MIN_SP && measurer.measure(text = text, style = style.copy(fontSize = s.sp), softWrap = false, maxLines = 1).size.width > room) {
                s = (s - 1f).coerceAtLeast(FIT_MIN_SP)
            }
            s.sp
        }
        Text(text, style = style.copy(fontSize = size), maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
    }
}
