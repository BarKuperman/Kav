package uk.noammm.kav.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.ceil
import uk.noammm.kav.data.KavLive
import uk.noammm.kav.data.Transit

private const val ROUTE_HUE_NUDGE = 34f
private const val ROUTE_HUE_RUNGS = 3

private fun routeBase(ride: Transit.Leg, r: Transit.Resolved, light: Boolean, fallback: Color): Color {
    val info = r.line(ride.lineId) ?: return fallback
    val type = r.routeType(info.agencyId)
    return plateFor(type, info.agencyId)?.fill
        ?: busOperator(type, info.agencyId) { Operators.of(r, info.agencyId) }?.takeIf(::hued)?.let { onScreen(it, light) }
        ?: fallback
}

private fun turned(base: Color, rung: Int): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(base.toArgb(), hsv)
    hsv[0] = (hsv[0] + ROUTE_HUE_NUDGE * rung).mod(360f)
    hsv[1] = hsv[1].coerceAtLeast(0.55f)
    hsv[2] = hsv[2].coerceAtLeast(0.82f)
    return Color(android.graphics.Color.HSVToColor(hsv))
}

// light: whether what they're drawn on is light, the app's pages by default (a map's is MapInk.light); fallback: a ride
// whose line has no colour of its own.
internal fun routeTints(
    rides: List<Transit.Leg>, r: Transit.Resolved, light: Boolean = K.light, fallback: Color = K.route,
): List<Color> {
    var run = 0
    var last: Color? = null
    return rides.map { ride ->
        val base = routeBase(ride, r, light, fallback)
        run = if (base == last) (run + 1).mod(ROUTE_HUE_RUNGS) else 0
        last = base
        if (run == 0) base else turned(base, run)
    }
}

internal fun boardingDots(at: Pair<Double, Double>, tint: Color, core: Color = tint): List<MapDot> = listOf(
    MapDot(at.first, at.second, MapInk.bg, 9f),
    MapDot(at.first, at.second, Color.Transparent, 7f, tint, 2.5f),
    MapDot(at.first, at.second, core, 3.5f),
)

internal fun boardingMarkers(
    rides: List<Transit.Leg>,
    tints: List<Color>,
    r: Transit.Resolved,
    stops: Map<Int, Transit.StopInfo> = r.stops,
): List<MapDot> = boardingStops(rides, tints, stops).flatMap { it.second }

private fun boardingStops(
    rides: List<Transit.Leg>, tints: List<Color>, stops: Map<Int, Transit.StopInfo>,
    current: Int = 0,
): List<Pair<Int, List<MapDot>>> = buildList {
    val board = rides.map { l ->
        (stops[l.fromStop]?.point ?: l.stops.firstOrNull()?.let { stops[it] }?.point ?: l.shape.firstOrNull())
            ?.let { onRoute(it, l.shape) }
    }
    val alight = rides.map { l ->
        (stops[l.toStop]?.point ?: l.stops.lastOrNull()?.let { stops[it] }?.point ?: l.shape.lastOrNull())
            ?.let { onRoute(it, l.shape) }
    }
    val changes = rides.indices.map { i ->
        i < rides.lastIndex && rides[i].toStop > 0 && rides[i].toStop == rides[i + 1].fromStop
    }
    for (i in rides.indices) {
        val tint = tints[i]
        if (i == 0 || !changes[i - 1]) board[i]?.let { add(i to boardingDots(it, tint)) }
        alight[i]?.let {
            if (!changes[i]) add(i to boardingDots(it, tint))
            else {
                val owner = if (current > i) i + 1 else i
                add(owner to boardingDots(between(it, board[i + 1] ?: it), tint, tints[i + 1]))
            }
        }
    }
}

// Front to back. Keep the order of the coming rides, then the ones already taken.
internal fun rideOrder(count: Int, current: Int): List<Int> {
    val first = current.coerceIn(0, count)
    return (first until count) + (first - 1 downTo 0)
}

// A ring and its center always come and go together. The nearest point on a higher ride is
// measured once here. How much room that leaves on screen changes as the map zooms and tilts.
class TripStop internal constructor(val dots: List<MapDot>, val road: Pair<Double, Double>?) {
    val radius = dots.maxOf { it.radius + it.strokeWidth }
}

internal fun tripStops(
    rides: List<Transit.Leg>, order: List<Int>, tints: List<Color>, stops: Map<Int, Transit.StopInfo>,
    gray: List<Pair<Double, Double>>, starts: List<Pair<Double, Double>>,
    intermediate: List<Pair<Int, Pair<Double, Double>>> = emptyList(),
    passed: Set<Pair<Double, Double>> = emptySet(),
): List<TripStop> = buildList {
    val ends = boardingStops(rides, tints, stops, order.firstOrNull() ?: 0)
    val above = mutableListOf<List<Pair<Double, Double>>>()
    fun ring(dots: List<MapDot>) {
        val d = dots.first()
        val nearest = above.minByOrNull { distanceToPath(d.lat, d.lon, it) }
        add(TripStop(dots, nearest?.let { onRoute(d.lat to d.lon, it) }))
    }
    for (i in order) {
        for ((ride, end) in ends) if (ride == i) ring(end)
        for ((ride, at) in intermediate) if (ride == i) {
            val tint = if (i == order.first() && at in passed) MapInk.routeIdle else tints[i]
            ring(listOf(MapDot(at.first, at.second, MapInk.bg, 6f),
                MapDot(at.first, at.second, Color.Transparent, 3.5f, tint, 2f)))
        }
        above.add(rides[i].shape)
    }
    for ((lat, lon) in starts) add(TripStop(listOf(MapDot(lat, lon, MapInk.bg, 7f),
        MapDot(lat, lon, Color.Transparent, 5f, MapInk.text, 2f)), null))
    for (at in gray.distinct()) ring(greyStopDots(listOf(at)))
}.distinctBy { it.dots.first().let { d -> d.lat to d.lon } }

// Work in screen dp so two stops separate again when zoomed in. Leave room for the
// rider, station icons and the body of the destination pin above its tip.
internal fun visibleTripDots(
    stops: List<TripStop>, marks: List<MapMarker>, rider: MapMarker?,
    project: (Double, Double) -> Offset,
): List<MapDot> = buildList {
    val occupied = ArrayList<Pair<Offset, Float>>()
    rider?.let { occupied.add(project(it.lat, it.lon) to if (it.turns) 18f else 10f) }
    for (m in marks) {
        val at = project(m.lat, m.lon)
        occupied.add(when {
            m.bottom -> (at - Offset(0f, 14f)) to 16f
            m.id != null -> at to 20f // Include the pointer beyond the vehicle's ring.
            else -> at to 13f
        })
    }
    for (stop in stops) {
        val d = stop.dots.first()
        val at = project(d.lat, d.lon)
        val r = stop.radius
        if (occupied.any { (p, size) -> (at - p).getDistance() < r + size + 3f }) continue
        val road = stop.road
        if (road != null && (at - project(road.first, road.second)).getDistance() < r + 5f) continue
        occupied.add(at to r)
        addAll(stop.dots)
    }
}

// The walk inside a station has no path, so each end gets a mark instead of a line.
internal enum class StationPoint { ENTRANCE, EXIT, PLATFORM }

internal class StationMark(
    val lat: Double,
    val lon: Double,
    val point: StationPoint,
    val mode: Mode = Mode.TRAIN,
    val tint: Color = MapInk.route,
)

internal fun stationMarks(
    legs: List<Transit.Leg>,
    rides: List<Transit.Leg>,
    tints: List<Color>,
    r: Transit.Resolved,
): List<StationMark> {
    val out = ArrayList<StationMark>()
    for (i in legs.indices) {
        if (!legs[i].pathway) continue
        val before = legs.subList(0, i).lastOrNull { !it.pathway && it.kind != Transit.LegKind.WAIT }
        val after = legs.subList(i + 1, legs.size).firstOrNull { !it.pathway && it.kind != Transit.LegKind.WAIT }
        for ((leg, ending) in listOf(before to true, after to false)) {
            if (leg == null) continue
            val (lat, lon) = (if (ending) leg.shape.lastOrNull() else leg.shape.firstOrNull()) ?: continue
            out.add(
                if (leg.kind == Transit.LegKind.WALK) {
                    StationMark(lat, lon, if (ending) StationPoint.ENTRANCE else StationPoint.EXIT)
                } else StationMark(
                    lat, lon, StationPoint.PLATFORM, modeOf(r.routeType(r.line(leg.lineId)?.agencyId ?: -1)),
                    tints.getOrElse(rides.indexOfFirst { it === leg }) { MapInk.route },
                ),
            )
        }
    }
    return out.distinctBy { Triple(it.lat, it.lon, it.point) }
}

internal class MapMarks(val markers: List<MapMarker>, val images: Map<String, ImageBitmap>)

// Station doors, platforms and the pin where the trip ends, drawn by the map itself.
internal fun tripMarks(
    marks: List<StationMark>,
    end: Pair<Double, Double>?,
    entrance: Painter,
    exit: Painter,
    density: Density,
    dir: LayoutDirection,
): MapMarks {
    val markers = ArrayList<MapMarker>()
    // Doors come after the platforms, so a door sharing a station with the next ride's platform stays in front of it.
    val doors = ArrayList<MapMarker>()
    val images = HashMap<String, ImageBitmap>()
    for (m in marks) {
        if (m.point == StationPoint.PLATFORM) {
            val (name, image) = ringedMark(m.mode, m.tint, 11f, 9f, density)
            images[name] = image
            markers += MapMarker(m.lat, m.lon, name)
            continue
        }
        val out = m.point == StationPoint.EXIT
        val (name, image) = doorIcon(if (out) exit else entrance, out, density, dir)
        images[name] = image
        doors += MapMarker(m.lat, m.lon, name)
    }
    markers += doors
    end?.let { (lat, lon) ->
        val (name, image) = pinIcon(density, dir)
        images[name] = image
        markers += MapMarker(lat, lon, name, bottom = true)
    }
    return MapMarks(markers, images)
}

private val iconCache = HashMap<String, ImageBitmap>()

private fun icon(
    name: String, w: Float, h: Float, density: Density, dir: LayoutDirection, draw: DrawScope.() -> Unit,
): Pair<String, ImageBitmap> = name to iconCache.getOrPut(name) {
    val image = ImageBitmap(ceil(w).toInt(), ceil(h).toInt())
    CanvasDrawScope().draw(density, dir, androidx.compose.ui.graphics.Canvas(image), Size(w, h), draw)
    image
}

private fun doorIcon(glyph: Painter, out: Boolean, density: Density, dir: LayoutDirection) = with(density) {
    val outer = 23.dp.toPx(); val inner = 19.dp.toPx(); val g = 14.dp.toPx()
    val ink = MapInk.icons
    val name = "kav-door-${if (out) "out" else "in"}-${ink.bg.toArgb()}-${ink.text.toArgb()}-$dir"
    icon(name, outer, outer, density, dir) {
        drawRoundRect(ink.bg, Offset.Zero, Size(outer, outer), CornerRadius(7.dp.toPx()))
        drawRoundRect(ink.text, Offset((outer - inner) / 2, (outer - inner) / 2), Size(inner, inner), CornerRadius(5.dp.toPx()))
        translate((outer - g) / 2, (outer - g) / 2) { with(glyph) { draw(Size(g, g), colorFilter = ColorFilter.tint(ink.bg)) } }
    }
}

// The end of trip pin, in 0.8dp units. The image ends at the tip so it stands on the spot.
// The end of a trip's way: a pin 28 wide and 35 tall, its point at (14, 35). A shared trip's card draws it too.
internal fun pinPath() = Path().apply {
    moveTo(0f, 14f)
    cubicTo(0f, 24.5f, 14f, 35f, 14f, 35f)
    cubicTo(14f, 35f, 28f, 24.5f, 28f, 14f)
    cubicTo(28f, 6.268f, 21.732f, 0f, 14f, 0f)
    cubicTo(6.268f, 0f, 0f, 6.268f, 0f, 14f)
    close()
}

private fun pinIcon(density: Density, dir: LayoutDirection) = with(density) {
    val u = .8f.dp.toPx()
    val bg = MapInk.icons.bg
    val accent = MapInk.iconAccent
    icon("kav-pin-${accent.toArgb()}-${bg.toArgb()}", 31.5f * u, 36.75f * u, density, dir) {
        val pin = pinPath()
        withTransform({
            scale(u, u, pivot = Offset.Zero)
            translate(1.75f, 1.75f)
        }) {
            drawPath(pin, bg, style = Stroke(3.5f))
            drawPath(pin, accent)
            drawCircle(Color.White, 5f, Offset(14f, 14f))
        }
    }
}

// A mode on its ring as one image, so marks that overlap stack whole instead of one's ring cutting through another's
// icon. The radii are in dp.
// A vehicle's glow on the Live and line maps, the rider's there too (LiveScreen).
internal const val VEHICLE_HALO_R = 18f

internal fun ringedMark(mode: Mode, fill: Color, outer: Float, inner: Float, density: Density): Pair<String, ImageBitmap> =
    with(density) {
        val o = outer.dp.toPx()
        val bg = MapInk.icons.bg
        val name = "kav-ringed-${mode.name}-${fill.toArgb()}-${bg.toArgb()}-$outer-$inner"
        icon(name, 2 * o, 2 * o, density, LayoutDirection.Ltr) {
            drawCircle(bg, o, Offset(o, o))
            drawCircle(fill, inner.dp.toPx(), Offset(o, o))
            drawModeMark(mode, Offset(o, o), 12.dp.toPx())
        }
    }

// A vehicle's mark id on the map, the same as it moves, so the map glides it (TileMap).
internal fun vehicleMarkId(a: Transit.Arrival) = "v" + a.vehicleId.ifEmpty { a.tripId.toString() }.replace(':', '.')

// Vehicles merged where they'd lie on one another (LiveGroups): a vehicle's ring a size up, how many in its middle, in
// the freshest one's colour. Big enough to cover theirs and their arrows while they glide in under it.
internal fun groupMark(count: Int, fill: Color, density: Density): Pair<String, ImageBitmap> =
    with(density) {
        val o = GROUP_MARK_R.dp.toPx()
        val bg = MapInk.icons.bg
        val label = if (count > 99) "99+" else count.toString()
        val name = "kav-group-$label-${fill.toArgb()}-${bg.toArgb()}"
        icon(name, 2 * o, 2 * o, density, LayoutDirection.Ltr) {
            drawCircle(bg, o, Offset(o, o))
            drawCircle(fill, o - 2.dp.toPx(), Offset(o, o))
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = bg.toArgb()
                textAlign = android.graphics.Paint.Align.CENTER
                typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
                textSize = (if (label.length > 2) 11f else 14f).dp.toPx()
            }
            val baseline = o - (paint.descent() + paint.ascent()) / 2
            drawContext.canvas.nativeCanvas.drawText(label, o, baseline, paint)
        }
    }

internal const val GROUP_MARK_R = 17f

// Which way a bus is heading: an arrowhead just outside its ring, drawn pointing north for the map to turn.
internal fun headingMark(fill: Color, outer: Float, density: Density): Pair<String, ImageBitmap> =
    with(density) {
        val o = outer.dp.toPx(); val reach = (outer + 6f).dp.toPx(); val half = 4.dp.toPx()
        val c = reach + 2.dp.toPx()
        val bg = MapInk.icons.bg
        val name = "kav-heading-${fill.toArgb()}-${bg.toArgb()}-$outer"
        icon(name, 2 * c, 2 * c, density, LayoutDirection.Ltr) {
            val tip = Path().apply {
                moveTo(c, c - reach)
                lineTo(c + half, c - o + 1.dp.toPx())
                lineTo(c - half, c - o + 1.dp.toPx())
                close()
            }
            drawPath(tip, bg, style = Stroke(2.dp.toPx()))
            drawPath(tip, fill)
        }
    }

// The rider as navigation draws them: the arrow the way the phone faces, else their dot without a compass. Its id makes it
// glide from fix to fix as a vehicle does (TileMap), not jump.
internal fun riderGeometry(at: Pair<Double, Double>?, heading: Float?, alpha: Float = 1f): MapGeometry {
    val (lat, lon) = at ?: return MapGeometry()
    val halo = MapDot(lat, lon, MapInk.text.copy(alpha = 0.16f * alpha), 15f, id = "me:halo")
    val marker = if (heading != null) MapMarker(lat, lon, mapArrowIcon(), heading, alpha, turns = true, id = "me")
        else MapMarker(lat, lon, "kav-me-dot-${MapInk.icons.text.toArgb()}-${MapInk.icons.bg.toArgb()}", 0f, alpha, id = "me")
    return MapGeometry(halos = listOf(halo), markers = listOf(marker))
}

internal fun riderArrowGeometry(at: Pair<Double, Double>?, heading: Float?, density: Density, alpha: Float = 1f): MapGeometry {
    val geometry = riderGeometry(at, heading, alpha)
    val dot = geometry.markers.singleOrNull()?.takeIf { heading == null } ?: return geometry
    return geometry.copy(images = mapOf(riderDot(dot.icon, density)))
}

private fun riderDot(name: String, density: Density): Pair<String, ImageBitmap> = with(density) {
    val ink = MapInk.icons
    val reach = 9.dp.toPx()
    icon(name, 2 * reach, 2 * reach, density, LayoutDirection.Ltr) {
        val at = Offset(reach, reach)
        drawCircle(ink.bg, 8.dp.toPx(), at)
        drawCircle(ink.text, 5.dp.toPx(), at)
    }
}

// Vehicles as the Live tab draws them. alpha fades one out; track is the road it glides along (TileMap), by default its
// route's where Kav's server has given it.
internal fun vehicleGeometry(
    vehicles: List<Pair<Transit.Arrival, Mode>>,
    density: Density,
    track: (Transit.Arrival) -> List<Pair<Double, Double>>? = { a -> KavLive.routeOf(a.vehicleId)?.let(KavLive::shapeNow) },
    alpha: (Transit.Arrival) -> Float = { 1f },
    // Whether it comes or goes with what the map looks at (MapDot.fade).
    fade: (Transit.Arrival) -> Int = { 0 },
    routeName: (Transit.Arrival) -> String = { "" },
): MapGeometry {
    val halos = ArrayList<MapDot>()
    val markers = ArrayList<MapMarker>()
    val images = HashMap<String, ImageBitmap>()
    val tracks = HashMap<String, List<Pair<Double, Double>>>()
    val buses = HashMap<String, MapBus>()
    val now = System.currentTimeMillis() / 1000
    for ((a, mode) in vehicles) {
        val k = alpha(a)
        if (k <= .01f) continue
        val f = fade(a)
        val tint = if (a.vehicleStatus == 2) MapInk.icons.problem else mapFreshColour(freshnessOf(a.sampleUtc, now))
        // The vehicle, the same as it moves, so the map glides it (TileMap).
        val id = vehicleMarkId(a)
        if (mode == Mode.BUS) buses[id] = MapBus(a, routeName(a))
        track(a)?.takeIf { it.size >= 2 }?.let { tracks[id] = it }
        halos += MapDot(a.lat, a.lon, tint.copy(alpha = .2f * k), VEHICLE_HALO_R, id = "$id:halo", fade = f)
        val (name, image) = ringedMark(mode, tint, 11f, 9f, density)
        images[name] = image
        markers += MapMarker(a.lat, a.lon, name, alpha = k, id = id, fade = f)
        if (a.bearing >= 0) {
            val (heading, arrow) = headingMark(tint, 11f, density)
            images[heading] = arrow
            markers += MapMarker(a.lat, a.lon, heading, rotation = a.bearing.toFloat(), alpha = k, turns = true, id = "$id:turn", fade = f)
        }
    }
    return MapGeometry(markers = markers, halos = halos, images = images, tracks = tracks, buses = buses)
}

private fun between(a: Pair<Double, Double>, b: Pair<Double, Double>) =
    ((a.first + b.first) / 2) to ((a.second + b.second) / 2)

// A road's stretches in metres and its length up to each point, for the road last asked about: a line's stops are put on
// its road one after another, and measuring the whole road again for each of them takes most of a line page's first frame.
private class Measured(val path: List<Pair<Double, Double>>, val seg: DoubleArray, val walked: DoubleArray)
@Volatile private var measured: Measured? = null

private fun measuredOf(path: List<Pair<Double, Double>>): Measured {
    measured?.let { if (it.path === path) return it }
    val seg = DoubleArray(path.size); val walked = DoubleArray(path.size)
    for (i in 0 until path.lastIndex) {
        seg[i] = metres(path[i].first, path[i].second, path[i + 1].first, path[i + 1].second)
        walked[i + 1] = walked[i] + seg[i]
    }
    return Measured(path, seg, walked).also { measured = it }
}

// alongPath and then pointAlong (Progress.kt), the same sums in the same order, with the road measured once.
internal fun onRoute(at: Pair<Double, Double>, path: List<Pair<Double, Double>>): Pair<Double, Double> =
    if (path.size < 2) at else pointOnRoute(path, alongRoute(at, path))

// alongPath (Progress.kt), the same sums in the same order, with the road measured once for all the places put on it.
internal fun alongRoute(at: Pair<Double, Double>, path: List<Pair<Double, Double>>): Double {
    if (path.size < 2) return 0.0
    val m = measuredOf(path)
    val kx = kotlin.math.cos(Math.toRadians(at.first)) * 111_320.0
    val ky = 110_574.0
    var best = Double.MAX_VALUE; var along = 0.0
    for (i in 0 until path.lastIndex) {
        val ax = (path[i].second - at.second) * kx; val ay = (path[i].first - at.first) * ky
        val bx = (path[i + 1].second - at.second) * kx; val by = (path[i + 1].first - at.first) * ky
        val dx = bx - ax; val dy = by - ay
        val len = kotlin.math.sqrt(dx * dx + dy * dy)
        val t = if (len == 0.0) 0.0 else (((-ax) * dx + (-ay) * dy) / (len * len)).coerceIn(0.0, 1.0)
        val px = ax + dx * t; val py = ay + dy * t
        val d = kotlin.math.sqrt(px * px + py * py)
        if (d < best) { best = d; along = m.walked[i] + m.seg[i] * t }
    }
    return along
}

// splitPath (Progress.kt) on a road measured once, at a place already measured along it (alongRoute): the road driven
// and the road ahead.
internal fun splitRoute(path: List<Pair<Double, Double>>, along: Double): Pair<List<Pair<Double, Double>>, List<Pair<Double, Double>>> {
    if (path.size < 2) return path to emptyList()
    val cut = pointOnRoute(path, along)
    val m = measuredOf(path)
    for (i in 0 until path.lastIndex) {
        if (m.walked[i] + m.seg[i] >= along) return (path.subList(0, i + 1) + cut) to (listOf(cut) + path.subList(i + 1, path.size))
    }
    return path to emptyList()
}

// pointAlong (Progress.kt) on a road measured once.
internal fun pointOnRoute(path: List<Pair<Double, Double>>, along: Double): Pair<Double, Double> {
    if (path.size < 2 || along <= 0.0) return path.first()
    val m = measuredOf(path)
    for (i in 0 until path.lastIndex) {
        if (m.walked[i] + m.seg[i] >= along) {
            val t = if (m.seg[i] == 0.0) 0.0 else (along - m.walked[i]) / m.seg[i]
            return (path[i].first + (path[i + 1].first - path[i].first) * t) to
                (path[i].second + (path[i + 1].second - path[i].second) * t)
        }
    }
    return path.last()
}

// me and heading: where the rider is and which way the phone faces. onShown says whether the map is on
// screen, scrolled into view, for as long as it's there.
@Composable
fun RouteMap(
    trip: Transit.Itinerary, r: Transit.Resolved = Transit.Resolved(), height: Dp = 190.dp, modifier: Modifier = Modifier,
    me: Pair<Double, Double>? = null, heading: Float? = null, onShown: ((Boolean) -> Unit)? = null,
) {
    val legs = trip.legs.filter { it.shape.size >= 2 }
    if (legs.isEmpty()) return
    var inView by remember { mutableStateOf(false) }
    if (onShown != null) DisposableEffect(inView) { onShown(inView); onDispose { onShown(false) } }
    val points = legs.flatMap { it.shape }
    val vehicles = trip.rides.flatMap { it.options }.mapNotNull { o ->
        r.arrival(o)?.takeIf { it.hasLocation }?.let { it to modeOf(r.routeType(r.line(o.lineId)?.agencyId ?: -1)) }
    }.distinctBy { it.first.tripId }

    val rides = legs.filter { it.kind != Transit.LegKind.WALK }
    // Each ride's line grey around it, with its stops before boarding, as navigation draws it (rememberGreyRoad).
    val greys = rides.mapIndexed { i, l ->
        androidx.compose.runtime.key(i) { if (l.kind == Transit.LegKind.RIDE) rememberGreyRoad(l, r.arrival(l), r) else null }
    }.filterNotNull()
    val greyRoads = greys.map { it.road }.filter { it.size >= 2 }
    val greyStops = greys.flatMap { it.stops }
    val tints = routeTints(rides, r, MapInk.light, MapInk.route)
    val marks = remember(trip, tints, r, MapInk.light) { stationMarks(trip.legs, rides, tints, r) }
    val entrance = rememberVectorPainter(Icons.AutoMirrored.Rounded.Login)
    val exit = rememberVectorPainter(Icons.AutoMirrored.Rounded.Logout)
    val density = LocalDensity.current
    val dir = LocalLayoutDirection.current
    val geometry = remember(legs, greyRoads, greyStops, r.stops, tints, marks, MapInk.bg, MapInk.text, MapInk.icons, K.accent, dir) {
        val station = tripMarks(marks, legs.last().shape.lastOrNull(), entrance, exit, density, dir)
        MapGeometry(
            lines = greyRoads.map { MapLine(it, MapInk.routeIdle, 3f, casing = 6f) } +
                legs.filter { it.kind == Transit.LegKind.WALK }.map { MapLine(it.shape, MapInk.muted, 2f, dashed = true) } +
                rides.mapIndexed { i, l -> MapLine(l.shape, tints[i], 4f, casing = 7f) }.asReversed(),
            tripStops = tripStops(rides, rides.indices.toList(), tints, r.stops, greyStops,
                listOf(legs.first().shape.first()) + legs.filter { it.visit != null }.map { it.shape.first() }),
            markers = station.markers,
            images = station.images,
        )
    }
    // Each bus's line by the ministry's name, and its road from Kav's server, which its estimated place goes along (GhostBuses).
    val names = trip.rides.flatMap { it.options }.mapNotNull { o -> r.arrival(o)?.let { it.tripId to r.line(o.lineId)?.routeName.orEmpty() } }.toMap()
    val roads = vehicles.map { (a, _) -> androidx.compose.runtime.key(a.tripId) { rememberKavShape(KavLive.routeOf(a.vehicleId) ?: -1) } }
    val moving = remember(vehicles, roads, density, MapInk.icons) {
        vehicleGeometry(vehicles, density, routeName = { names[it.tripId].orEmpty() })
    }
    val rider = remember(me, heading != null, density, MapInk.text, MapInk.icons) {
        riderArrowGeometry(me, heading?.let { 0f }, density)
    }
    TileMap(
        points,
        modifier.fillMaxWidth().height(height).panel(K.rTile)
            .then(if (onShown == null) Modifier else Modifier.onGloballyPositioned { inView = it.boundsInWindow().height > 0f }),
        geometry = geometry,
        live = moving.copy(
            halos = moving.halos + rider.halos,
            images = moving.images + rider.images,
            // All in one source as they glide, so a glow is never in two at once, drawn twice and brighter.
            together = true,
        ),
        rider = rider.markers.firstOrNull(),
        riderHeading = heading,
        showRouteControl = true,
        extOn = "trip", name = "trip page",
    )
}
