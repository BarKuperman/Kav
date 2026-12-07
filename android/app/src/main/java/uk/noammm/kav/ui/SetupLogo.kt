package uk.noammm.kav.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import uk.noammm.kav.LaunchLook
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

// Setup's logo, as in the trailer. On Welcome, the launch screen's own arrow flies on: it sets off from where the launch
// screen left it, draws a line in the rider's accent behind it on a lap around the screen, and lands in the icon's place,
// which shows as an outline before it gets there; the icon's square then opens out from under it. The same logo goes
// with the rider: going on or back a step, the arrow lifts out of its square, flies an arc to the next step's place with
// its line behind it and the square opens there around it. It's drawn in a layer over the pages only while it moves, and
// in its page's place at rest, so it scrolls with the page and stays under the page's sheets. Nothing waits for any of
// it, and with animations off it rests in its place.

// Where a page wants the logo: its center and size, px, in the root's coordinates.
internal data class LogoSpot(val x: Float, val y: Float, val size: Float)

// Where the launch screen left its arrow: the point that is the middle (54, 54) of the arrow's 108 units, and px per
// unit, in the root's coordinates.
internal data class LaunchSpot(val x: Float, val y: Float, val unit: Float)

// A way of cubic curves, the end of each the start of the next (8 numbers for the first, 6 for each after it), walked
// by distance so the speed along it doesn't change from one curve to the next.
internal class Route(private val c: FloatArray) {
    private val curves = (c.size - 2) / 6
    private val lengths = FloatArray(curves * STEPS + 1)
    val length: Float

    init {
        val p = FloatArray(2); var x = c[0]; var y = c[1]; var total = 0f
        for (i in 1..curves * STEPS) {
            on(i.toFloat() / STEPS, p)
            total += hypot(p[0] - x, p[1] - y)
            lengths[i] = total; x = p[0]; y = p[1]
        }
        length = total
    }

    // The point at s (0 to curves) of the curves' own parameter.
    private fun on(s: Float, out: FloatArray) {
        val k = min(s.toInt(), curves - 1); val u = s - k; val o = 6 * k; val v = 1 - u
        val a = v * v * v; val b = 3 * v * v * u; val e = 3 * v * u * u; val f = u * u * u
        out[0] = a * c[o] + b * c[o + 2] + e * c[o + 4] + f * c[o + 6]
        out[1] = a * c[o + 1] + b * c[o + 3] + e * c[o + 5] + f * c[o + 7]
    }

    private fun param(f: Float): Float {
        val want = f.coerceIn(0f, 1f) * length
        var lo = 0; var hi = lengths.size - 1
        while (hi - lo > 1) { val m = (lo + hi) / 2; if (lengths[m] < want) lo = m else hi = m }
        val span = lengths[hi] - lengths[lo]
        return (lo + if (span > 0f) (want - lengths[lo]) / span else 0f) / STEPS
    }

    // The point f of the way along it (0 to 1).
    fun at(f: Float, out: FloatArray) = on(param(f), out)

    // Which way it goes there, in degrees clockwise from straight up.
    fun heading(f: Float): Float {
        val s = param(f)
        val k = min(s.toInt(), curves - 1); val u = s - k; val o = 6 * k; val v = 1 - u
        var dx = 3 * v * v * (c[o + 2] - c[o]) + 6 * v * u * (c[o + 4] - c[o + 2]) + 3 * u * u * (c[o + 6] - c[o + 4])
        var dy = 3 * v * v * (c[o + 3] - c[o + 1]) + 6 * v * u * (c[o + 5] - c[o + 3]) + 3 * u * u * (c[o + 7] - c[o + 5])
        if (dx == 0f && dy == 0f) { dx = c[o + 6] - c[o]; dy = c[o + 7] - c[o + 1] }
        return Math.toDegrees(atan2(dx, -dy).toDouble()).toFloat()
    }

    private companion object { const val STEPS = 32 }
}

// One moment of the logo. The arrow: the middle of its 108 units at (x, y), unit px each, turned rz on the screen
// (clockwise from upright) and rx in depth. Squares: the icon's square at a step's place, open from 0 (none) to 1
// (whole), filling from the side the arrow comes in by and emptying toward the side it leaves by: from the bottom, or
// from the top when `down` (a step back); the arrow is white over it. The line: drawn along route
// from tail to head (fractions of the way). The arrival's launch screen: its color still there (backdrop) and its speed
// lines (lines), 1 to 0; in a flight, `lines` are the speed lines in the square it takes off from, as the trailer's
// arrow lifts. mark: the outline of the place the arrow is flying to.
internal data class LogoFrame(
    val x: Float, val y: Float, val unit: Float, val rz: Float = 0f, val rx: Float = 0f,
    val from: LogoSpot? = null, val fromOpen: Float = 0f,
    val to: LogoSpot? = null, val toOpen: Float = 0f, val mark: Float = 0f, val down: Boolean = false,
    val route: Route? = null, val tail: Float = 0f, val head: Float = 0f,
    val backdrop: Float = 0f, val lines: Float = 0f,
)

// A flight between two steps: from where the arrow was when it started, to the step `page`, going on (+1) or back (-1),
// or staying where it is (0).
internal data class LogoFlight(
    val x: Float, val y: Float, val unit: Float, val rz: Float, val rx: Float,
    val fromPage: Int, val fromOpen: Float, val page: Int, val toOpen: Float, val facing: Int,
)

internal object SetupMotion {
    // The arrival, ms from the launch screen's arrow first moving: it travels for TRAVEL, its line's end follows LAG
    // behind and has drained into the icon by ARRIVAL. The square opens from OPEN for OPEN_FOR.
    const val TRAVEL = 820f
    const val LAG = 300f
    const val ARRIVAL = TRAVEL + LAG
    const val OPEN = 740f
    const val OPEN_FOR = 340f

    // A flight between two steps, ms: the arrow travels for FLIGHT_TRAVEL and its line drains FLIGHT_LAG after it.
    const val FLIGHT_TRAVEL = 420f
    const val FLIGHT_LAG = 110f
    const val FLIGHT = FLIGHT_TRAVEL + FLIGHT_LAG
    // Between two steps with the logo in the same place it stays put as long as the pages slide (Motion.kt's MED).
    const val STAY = 380f

    // Android's animator duration scale at 0 is animations off: the logo rests in its place.
    fun still(animatorScale: Float) = animatorScale == 0f

    // The trailer's easing for its flights: sine in and out.
    fun ease(u: Float) = (-(cos(PI * u.coerceIn(0f, 1f)) - 1) / 2).toFloat()

    fun fastOutSlowIn(u: Float): Float {
        // Material's standard curve (0.4, 0, 0.2, 1), solved for x by bisection.
        val x = u.coerceIn(0f, 1f)
        var lo = 0f; var hi = 1f
        repeat(18) {
            val m = (lo + hi) / 2
            val bx = 3 * (1 - m) * (1 - m) * m * 0.4f + 3 * (1 - m) * m * m * 0.2f + m * m * m
            if (bx < x) lo = m else hi = m
        }
        val m = (lo + hi) / 2
        return 3 * (1 - m) * m * m + m * m * m
    }

    private fun smooth(u: Float): Float { val x = u.coerceIn(0f, 1f); return x * x * (3 - 2 * x) }

    // The arrival's way from the launch screen's arrow a to the icon's place b, on a layer w wide. The launch arrow is
    // just under the icon's place, so the way is a lap: straight up as the arrow points, over toward the end of the line
    // (right, or left in Hebrew), down that side, under the icon and up into it. It keeps above the title, and inside
    // the screen on a narrow one.
    fun arrivalRoute(a: LaunchSpot, b: LogoSpot, w: Float, rtl: Boolean): Route {
        val s = b.size
        val d = (if (rtl) -1f else 1f) * min(1f, ((w / 2 - 0.5f * s) / (1.44f * s)).coerceAtLeast(0.3f))
        return Route(floatArrayOf(
            a.x, a.y,
            a.x, b.y - 0.45f * s, b.x, b.y - 1.4f * s, b.x + d * 0.72f * s, b.y - 1.4f * s,
            b.x + d * 1.14f * s, b.y - 1.4f * s, b.x + d * 1.44f * s, b.y - 0.98f * s, b.x + d * 1.44f * s, b.y - 0.45f * s,
            b.x + d * 1.44f * s, b.y + 0.08f * s, b.x + d * 1.1f * s, b.y + 0.5f * s, b.x + d * 0.7f * s, b.y + 0.5f * s,
            b.x + d * 0.35f * s, b.y + 0.5f * s, b.x + d * 0.05f * s, b.y + 0.3f * s, b.x, b.y,
        ))
    }

    // The arrival t ms in. The arrow takes off from the launch screen's pose as the launch screen's color goes, getting
    // smaller toward the icon's arrow as it goes, rising toward the rider halfway (bigger, tilted back) and turned along its
    // way; for its last stretch it straightens up to land upright.
    fun arrival(t: Float, route: Route, a: LaunchSpot, b: LogoSpot): LogoFrame {
        val e = ease(t / TRAVEL)
        val p = FloatArray(2).also { route.at(e, it) }
        val lift = sin(PI * e).toFloat()
        val open = fastOutSlowIn((t - OPEN) / OPEN_FOR)
        return LogoFrame(
            p[0], p[1], (a.unit + (b.size / 72 - a.unit) * e) * (1 + 0.22f * lift),
            rz = route.heading(e) * (1 - smooth((e - 0.8f) / 0.2f)), rx = 20f * lift,
            to = b, toOpen = open, mark = min(smooth((t - 220f) / 200f), 1 - open),
            route = route, tail = ease((t - LAG) / TRAVEL), head = e,
            backdrop = 1 - fastOutSlowIn((t - 60f) / 240f), lines = 1 - (t / 90f).coerceIn(0f, 1f),
        )
    }

    // A flight's way: it leaves the way the arrow faces (going on) or backs away from it (going back), and comes into
    // the step's place from below going on, from above going back. So a step back flies the way it came, reversed.
    fun flightRoute(f: LogoFlight, to: LogoSpot): Route {
        val k = max(0.4f * abs(to.y - f.y), 0.5f * to.size)
        val r = Math.toRadians(f.rz.toDouble())
        val dx = sin(r).toFloat(); val dy = -cos(r).toFloat()
        return Route(floatArrayOf(f.x, f.y, f.x + f.facing * k * dx, f.y + f.facing * k * dy, to.x, to.y + f.facing * k, to.x, to.y))
    }

    // The flight t ms in, to the step's place `to` (where it is now: the pages slide). The arrow lifts out of its square,
    // which closes behind it, flies the arc turned along it (still facing up going back, as the same flight reversed)
    // with its line behind, rises toward the rider halfway, and lands as the square opens around it.
    fun flight(f: LogoFlight, t: Float, from: LogoSpot?, to: LogoSpot): LogoFrame {
        val route = flightRoute(f, to)
        val e = ease(t / FLIGHT_TRAVEL)
        val p = FloatArray(2).also { route.at(e, it) }
        val hop = (hypot(to.x - f.x, to.y - f.y) / (2 * max(f.unit * 72, to.size))).coerceIn(0f, 1f) * sin(PI * e).toFloat()
        val heading = route.heading(e) + if (f.facing < 0) 180f else 0f
        val opening = fastOutSlowIn((t - 0.72f * FLIGHT_TRAVEL) / (FLIGHT - 0.72f * FLIGHT_TRAVEL))
        val toOpen = max(f.toOpen * (1 - fastOutSlowIn(t / 150f)), opening)
        return LogoFrame(
            p[0], p[1], (f.unit + (to.size / 72 - f.unit) * e) * (1 + 0.25f * hop),
            rz = ((heading + 540f) % 360f) - 180f, rx = f.rx * (1 - e) + 20f * hop,
            from = from, fromOpen = f.fromOpen * (1 - fastOutSlowIn(t / (0.35f * FLIGHT_TRAVEL))),
            to = to, toOpen = toOpen, mark = min(smooth((t - 60f) / 120f), 1 - toOpen), down = f.facing < 0,
            route = route, tail = ease((t - FLIGHT_LAG) / FLIGHT_TRAVEL), head = e, lines = smooth(t / 70f),
        )
    }

    // The logo at rest in a place.
    fun rest(at: LogoSpot) = LogoFrame(at.x, at.y, at.size / 72, to = at, toOpen = 1f)

    // Setup handing over to Home, ms from Done: the arrow turns toward the middle over LEAVE_TILT, sets off at LEAVE_GO
    // and flies for LEAVE_TRAVEL, speeding up, as the launch screen's arrow does on every later start (SplashFlight);
    // its line drains LEAVE_TAIL after it.
    const val LEAVE_TILT = 260f
    const val LEAVE_GO = 40f
    const val LEAVE_TRAVEL = 560f
    const val LEAVE_TAIL = 100f
    const val LEAVE = LEAVE_GO + LEAVE_TRAVEL + LEAVE_TAIL

    // From the logo's place at the top on the reading side, toward the middle and down over Home's top, then up off the
    // top of a layer w by h on the far side. Straight up, it was gone through the status bar in two frames.
    fun leavingRoute(at: LogoSpot, w: Float, h: Float, rtl: Boolean): Route {
        val d = min(w, h)
        val dir = if (rtl) -1f else 1f
        return Route(floatArrayOf(at.x, at.y, at.x + dir * 0.3f * d, at.y + 0.15f * d, at.x + dir * 0.65f * d, at.y + 0.45f * d, at.x + dir * 0.75f * d, at.y - 0.55f * d))
    }

    // The hand-over t ms in. The speed lines show in the square and the arrow lifts out of it as it empties behind it,
    // turns along its way and swoops off, rising toward the rider (bigger, tilted back) with its line behind it, as
    // setup's color goes and Home shows.
    fun leaving(t: Float, route: Route, at: LogoSpot): LogoFrame {
        val s = ((t - LEAVE_GO) / LEAVE_TRAVEL).coerceIn(0f, 1f)
        val u = s.pow(1.3f)
        val p = FloatArray(2).also { route.at(u, it) }
        val tail = ((t - LEAVE_GO - LEAVE_TAIL) / LEAVE_TRAVEL).coerceIn(0f, 1f).pow(1.3f)
        return LogoFrame(
            p[0], p[1], at.size / 72 * (1 + 0.8f * s), rz = route.heading(u) * smooth(t / LEAVE_TILT), rx = 20f * sin(PI * s).toFloat(),
            from = at, fromOpen = 1 - fastOutSlowIn(t / 150f),
            route = route, tail = tail, head = u,
            backdrop = 1 - fastOutSlowIn(t / 280f), lines = smooth(t / 70f),
        )
    }
}

// Where Android's launch screen icon was, in the window: its middle and width, px. Set as the launch screen hands over
// to setup; until then the launch screen's icon is taken to be 192 dp in the middle of the window, as Android draws it.
internal var launchIcon by mutableStateOf<FloatArray?>(null)

// The logo's state for one setup.
internal class SetupLogo(page: Int, arrived: Boolean, val still: Boolean) {
    val spots = mutableStateMapOf<Int, LogoSpot>()
    // Where the layer that draws the moving logo is, in the root's coordinates, and how wide.
    var layer by mutableStateOf(Offset.Zero)
    var width by mutableFloatStateOf(0f)
    var rtl = false
    var launch by mutableStateOf<LaunchSpot?>(null)
    // The step it rests on, or is flying to.
    var page by mutableIntStateOf(page)
        private set
    var arrival by mutableFloatStateOf(if (arrived || still) SetupMotion.ARRIVAL else 0f)
        private set
    private var flying by mutableStateOf<LogoFlight?>(null)
    private var flightT by mutableFloatStateOf(0f)
    // Once it has flown, an arrival still under way only lets its launch screen go and its line drain, up to where the
    // arrow had got.
    var flownAt by mutableStateOf<Float?>(null)
        private set
    private var route: Route? = null
    private var routeFor: List<Any>? = null

    val arriving get() = arrival < SetupMotion.ARRIVAL
    val flies get() = flying != null
    // The logo itself is in the layer, not in a page.
    val moving get() = flying != null || (arriving && flownAt == null)

    fun arrivalRoute(b: LogoSpot): Route? {
        val a = launch ?: return null
        val key = listOf(a, b, width, rtl)
        if (key != routeFor) { route = SetupMotion.arrivalRoute(a, b, width, rtl); routeFor = key }
        return route
    }

    fun arrivalFrame(): LogoFrame? {
        if (!arriving) return null
        val b = spots[0] ?: return null
        return SetupMotion.arrival(arrival, arrivalRoute(b) ?: return null, launch ?: return null, b)
    }

    // The logo now: flying, arriving, or at rest; null until its place is laid out.
    fun frame(): LogoFrame? {
        flying?.let { f ->
            if (f.facing == 0) return SetupMotion.rest(LogoSpot(f.x, f.y, f.unit * 72))
            return SetupMotion.flight(f, flightT, spots[f.fromPage], spots[f.page] ?: return null)
        }
        if (arriving && flownAt == null) return arrivalFrame()
        return spots[page]?.let { SetupMotion.rest(it) }
    }

    fun restsOn(p: Int) = !moving && page == p

    // Goes on or back to step p, from wherever the arrow is now, even mid-flight or mid-arrival. It starts with the tap:
    // its clock moves at most two frames' time a frame, so a slow first frame of the next step slows it for a moment
    // instead of making it jump.
    suspend fun goTo(p: Int) {
        if (p == page) return
        val now = frame()
        val old = page
        page = p
        if (still || now == null) { flying = null; return }
        val wasArriving = arriving && flownAt == null
        if (wasArriving) flownAt = now.head
        val fromOpen = if (now.to != null && now.to == spots[old]) now.toOpen else if (now.from != null && now.from == spots[old]) now.fromOpen else 0f
        val toOpen = if (now.from != null && now.from == spots[p]) now.fromOpen else 0f
        // Until the next step's place is laid out (a frame after the step shows) the logo stays where it is.
        flying = LogoFlight(now.x, now.y, now.unit, now.rz, now.rx, old, fromOpen, p, toOpen, 0)
        flightT = 0f
        var there = spots[p]
        while (there == null) { withFrameNanos { }; there = spots[p] }
        // Two steps with their logo in the same place (Look and More settings; the pages slide only sideways): it stays put
        // while they slide.
        if (!wasArriving && now.rx == 0f && abs(there.y - now.y) < 1f && abs(there.size - now.unit * 72) < 1f) {
            run(SetupMotion.STAY) { flightT = it }
        } else {
            flying = LogoFlight(now.x, now.y, now.unit, now.rz, now.rx, old, fromOpen, p, toOpen, if (p > old) 1 else -1)
            run(SetupMotion.FLIGHT) { flightT = it }
        }
        flying = null
    }

    suspend fun arrive() {
        if (!arriving) return
        run(SetupMotion.ARRIVAL, arrival) { arrival = it }
    }

    fun settle() { arrival = SetupMotion.ARRIVAL }

    // Done: the logo goes on over Home's first frames (SetupLeavingLayer) from where it is, and Home's popups wait for it.
    // The page as it is on screen goes with it, fading into Home, so no frame shows neither: `page` is the layer setup's
    // pages are drawn through, at `pageAt` in the root, made a picture of on the GPU (no read back from the screen, which
    // held Done up for a fifth of a second). Home comes (`then`) once the picture is there.
    private var leaving = false
    var pageAt = Offset.Zero
    fun handOver(scope: kotlinx.coroutines.CoroutineScope, page: androidx.compose.ui.graphics.layer.GraphicsLayer, then: () -> Unit) {
        if (leaving) return
        val f = frame()
        if (still || f == null) { then(); return }
        leaving = true
        val at = LogoSpot(f.x, f.y, f.unit * 72)
        scope.launch {
            SetupLeaving.page = try { page.toImageBitmap() } catch (e: Exception) { null }
            SetupLeaving.pageAt = pageAt
            SetupLeaving.rtl = rtl
            SetupLeaving.from = at
            Openings.launched = false
            then()
        }
    }
}

// The motion's clock, ms from `from` to `end`: at most two frames' time a frame, so a slow frame slows the motion for a
// moment instead of making it jump. On a phone that can't keep up at all it ends once twice its length has gone by.
private suspend fun run(end: Float, from: Float = 0f, set: (Float) -> Unit) {
    var t = from
    var first = -1L
    var last = -1L
    while (t < end) {
        val now = withFrameNanos { it }
        if (first < 0) first = now
        if (last >= 0) {
            t = if ((now - first) / 1_000_000f > 2 * (end - from)) end else min(end, t + min((now - last) / 1_000_000f, 33f))
            set(t)
        }
        last = now
    }
}

// Kav's arrow (ic_launcher_foreground.xml) and the launch screen's speed lines (splash_icon.xml), in their 108 units.
private val arrowPath: Path by lazy { pathOf("M52.47,33.55 A1.73,1.73 0 0,1 55.53,33.55 L76.76,74.34 A0.95,0.95 0 0,1 75.59,75.67 L54,67.68 L32.41,75.67 A0.95,0.95 0 0,1 31.24,74.34 Z") }
private val speedLines: List<Path> by lazy {
    listOf(
        "M44,67 C45.8,69.17 45.8,71.33 44,73.5 C42.2,75.67 42.2,77.83 44,80",
        "M54,64 C52.2,66.83 52.2,69.67 54,72.5 C55.8,75.33 55.8,78.17 54,81",
        "M64,67 C65.8,69.17 65.8,71.33 64,73.5 C62.2,75.67 62.2,77.83 64,80",
    ).map { pathOf(it) }
}

private fun pathOf(data: String) = androidx.core.graphics.PathParser.createPathFromPathData(data).asComposePath()

// ic_launcher_background.xml's gradient, top to bottom of its 108 units.
private val squareStops = arrayOf(0f to Color(0xFF444444), 0.244f to Color(0xFF282828), 0.427f to Color(0xFF131313), 0.557f to Color(0xFF070707), 0.6875f to Color.Black, 1f to Color.Black)

// The icon's square at a place, as AppIcon draws it (the middle 72 of its 108 units, rounded a quarter).
private fun squarePath(at: LogoSpot, ox: Float, oy: Float): Path {
    val s = at.size; val left = at.x - ox - s / 2; val top = at.y - oy - s / 2
    return Path().apply { addRoundRect(RoundRect(left, top, left + s, top + s, CornerRadius(s / 4))) }
}

// Only the part of the square that is filled: `open` of its height, from the bottom, or from the top when `down`.
private fun DrawScope.filled(at: LogoSpot, open: Float, down: Boolean, ox: Float, oy: Float, draw: DrawScope.() -> Unit) {
    val s = at.size; val top = at.y - oy - s / 2; val h = s * open.coerceIn(0f, 1f)
    clipRect(at.x - ox - s, if (down) top else top + s - h, at.x - ox + s, if (down) top + h else top + s) { draw() }
}

private fun DrawScope.drawSquare(at: LogoSpot, open: Float, down: Boolean, ox: Float, oy: Float) {
    if (open <= 0f) return
    val s = at.size; val top = at.y - oy - s / 2
    filled(at, open, down, ox, oy) { drawPath(squarePath(at, ox, oy), Brush.verticalGradient(*squareStops, startY = top - s / 4, endY = top + 1.25f * s)) }
}

// The arrow, ink (none at rest, where it is all over its square), and white over the squares.
private fun DrawScope.drawArrow(f: LogoFrame, ink: Color?, ox: Float, oy: Float) {
    fun DrawScope.arrow(color: Color) = withTransform({
        translate(f.x - ox, f.y - oy)
        rotate(f.rz, Offset.Zero)
        scale(f.unit, f.unit, Offset.Zero)
        translate(-54f, -54f)
    }) { drawPath(arrowPath, color) }
    if (ink != null) arrow(ink)
    for ((at, open) in listOf(f.from to f.fromOpen, f.to to f.toOpen)) {
        if (at == null || open <= 0f) continue
        filled(at, open, f.down, ox, oy) { clipPath(squarePath(at, ox, oy)) { arrow(Color.White) } }
    }
}

// The line along the way the arrow flew, from tail to head, as wide as `width` and tapering over its last stretch.
private fun DrawScope.drawLine(route: Route, tail: Float, head: Float, width: Float, color: Color, ox: Float, oy: Float) {
    if (head - tail <= 0.002f) return
    val steps = max(8, ((head - tail) * route.length / (4f * width / 7)).toInt().coerceAtMost(120))
    val pts = FloatArray(2 * (steps + 1))
    val p = FloatArray(2)
    for (i in 0..steps) { route.at(tail + (head - tail) * i / steps, p); pts[2 * i] = p[0] - ox; pts[2 * i + 1] = p[1] - oy }
    val taper = max(1f, 0.35f * steps)
    val strip = Path()
    val back = FloatArray(2 * (steps + 1))
    for (i in 0..steps) {
        val a = max(0, i - 1); val c = min(steps, i + 1)
        var dx = pts[2 * c] - pts[2 * a]; var dy = pts[2 * c + 1] - pts[2 * a + 1]
        val len = hypot(dx, dy).takeIf { it > 0f } ?: 1f
        dx /= len; dy /= len
        val w = width / 2 * min(1f, i / taper)
        if (i == 0) strip.moveTo(pts[0] - dy * w, pts[1] + dx * w) else strip.lineTo(pts[2 * i] - dy * w, pts[2 * i + 1] + dx * w)
        back[2 * i] = pts[2 * i] + dy * w; back[2 * i + 1] = pts[2 * i + 1] - dx * w
    }
    for (i in steps downTo 0) strip.lineTo(back[2 * i], back[2 * i + 1])
    strip.close()
    // A soft glow around it, as the trailer's ribbon has, then the line itself.
    drawPath(strip, color.copy(alpha = 0.22f), style = Stroke(width * 1.2f, join = androidx.compose.ui.graphics.StrokeJoin.Round))
    drawPath(strip, color)
    drawCircle(color, width / 2, Offset(pts[2 * steps], pts[2 * steps + 1]))
}

// A step's place for the logo. The logo is drawn here while it rests on this step.
@Composable
internal fun SetupLogoSpot(logo: SetupLogo, page: Int, size: Dp) {
    Box(
        Modifier.size(size)
            .onGloballyPositioned { c: LayoutCoordinates ->
                val at = c.positionInRoot()
                logo.spots[page] = LogoSpot(at.x + c.size.width / 2f, at.y + c.size.height / 2f, c.size.width.toFloat())
            }
            // Welcome's icon is Kav's; next to a step's title it only decorates, so TalkBack reads the title alone.
            .then(if (page == 0) Modifier.semantics { contentDescription = "Kav" } else Modifier)
            .drawBehind {
                if (!logo.restsOn(page)) return@drawBehind
                val f = SetupMotion.rest(LogoSpot(center.x, center.y, this.size.width))
                drawSquare(f.to!!, 1f, false, 0f, 0f)
                drawArrow(f, null, 0f, 0f)
            },
    )
}

// The layer over setup's pages that draws the logo while it moves, its line, and the launch screen as it goes.
@Composable
internal fun SetupLogoLayer(logo: SetupLogo) {
    val ink = K.text
    val line = K.accentInk
    val view = LocalView.current
    val ctx = view.context
    val look = remember(ctx) { LaunchLook.of(ctx) }
    val launchBg = Color(LaunchLook.bg(look))
    val launchInk = Color(LaunchLook.ink(look))
    val dp = with(androidx.compose.ui.platform.LocalDensity.current) { 1.dp.toPx() }
    logo.rtl = T.rtl
    Box(
        Modifier.fillMaxSize()
            .onGloballyPositioned {
                logo.layer = it.positionInRoot(); logo.width = it.size.width.toFloat()
                // The launch screen's arrow in the root's coordinates: the window's, less where Kav's view is in it.
                val inWindow = IntArray(2).also { at -> view.getLocationInWindow(at) }
                val root = view.rootView
                val icon = launchIcon ?: floatArrayOf(root.width / 2f, root.height / 2f, 192 * dp)
                val unit = icon[2] / 72
                // The launch screen leaves its arrow lifted 7 units (splash_icon.xml).
                logo.launch = LaunchSpot(icon[0] - inWindow[0], icon[1] - inWindow[1] - 7 * unit, unit)
            }
            .drawBehind {
                val o = logo.layer
                logo.arrivalFrame()?.let { a ->
                    if (a.backdrop > 0f) {
                        val inWindow = IntArray(2).also { at -> view.getLocationInWindow(at) }
                        val root = view.rootView
                        drawRect(launchBg, Offset(-o.x - inWindow[0], -o.y - inWindow[1]), Size(root.width.toFloat(), root.height.toFloat()), alpha = a.backdrop)
                    }
                    val launch = logo.launch
                    if (a.lines > 0f && launch != null) {
                        withTransform({
                            translate(launch.x - o.x, launch.y + 7 * launch.unit - o.y)
                            scale(launch.unit, launch.unit, Offset.Zero)
                            translate(-54f, -54f)
                        }) { speedLines.forEach { drawPath(it, launchInk.copy(alpha = 0.85f * a.lines), style = Stroke(2.2f, cap = StrokeCap.Round)) } }
                    }
                    val flown = logo.flownAt
                    a.route?.let { drawLine(it, a.tail, if (flown == null) a.head else min(a.head, flown), 8 * dp, line, o.x, o.y) }
                }
                if (!logo.moving) return@drawBehind
                val f = logo.frame() ?: return@drawBehind
                f.from?.let { from ->
                    drawSquare(from, f.fromOpen, f.down, o.x, o.y)
                    if (logo.flies && f.lines > 0f) filled(from, f.fromOpen, f.down, o.x, o.y) {
                        val u = from.size / 72
                        withTransform({
                            translate(from.x - o.x, from.y - o.y)
                            scale(u, u, Offset.Zero)
                            translate(-54f, -54f)
                        }) { speedLines.forEach { drawPath(it, Color.White.copy(alpha = 0.85f * f.lines), style = Stroke(2.2f, cap = StrokeCap.Round)) } }
                    }
                }
                f.to?.let {
                    if (f.mark > 0f) {
                        val s = it.size
                        drawRoundRect(line, Offset(it.x - o.x - s / 2, it.y - o.y - s / 2), Size(s, s), CornerRadius(s / 4), alpha = 0.7f * f.mark, style = Stroke(2 * dp))
                    }
                    drawSquare(it, f.toOpen, f.down, o.x, o.y)
                }
                if (logo.flies) f.route?.let { drawLine(it, f.tail, f.head, 6 * dp, line, o.x, o.y) }
            },
    )
    // The arrow in its own layer, so it can tilt in depth about its middle.
    Box(
        Modifier.fillMaxSize()
            .graphicsLayer {
                val f = if (logo.moving) logo.frame() else null
                if (f == null || size.width <= 0f) { alpha = 0f; return@graphicsLayer }
                alpha = 1f
                transformOrigin = TransformOrigin((f.x - logo.layer.x) / size.width, (f.y - logo.layer.y) / size.height)
                rotationX = f.rx
            }
            .drawBehind {
                if (!logo.moving) return@drawBehind
                val f = logo.frame() ?: return@drawBehind
                drawArrow(f, if (logo.arriving && logo.flownAt == null) launchInk else ink, logo.layer.x, logo.layer.y)
            },
    )
}

// Setup handing over to Home: where the logo was when Done was tapped, in the root's coordinates, and which way the page
// read; null once the hand-over is done, and never with animations off.
internal object SetupLeaving {
    var from by mutableStateOf<LogoSpot?>(null)
    var rtl = false
    // The page as it was on screen and where it was in the root, or null when no picture could be made of it.
    var page: androidx.compose.ui.graphics.ImageBitmap? = null
    var pageAt = Offset.Zero
}

// Over Home's first frames: setup's color going and the logo's arrow taking off. It takes no touch: Home works under it
// from its first frame. Home's own popups wait for it (Openings.launched), as they wait for the launch screen's flight.
@Composable
internal fun SetupLeavingLayer() {
    val at = SetupLeaving.from ?: return
    val ink = K.text
    val bg = K.bg
    val line = K.accentInk
    val view = LocalView.current
    val dp = with(androidx.compose.ui.platform.LocalDensity.current) { 1.dp.toPx() }
    var t by remember { mutableFloatStateOf(0f) }
    var layer by remember { mutableStateOf<Pair<Offset, Size>?>(null) }
    LaunchedEffect(at) {
        try { run(SetupMotion.LEAVE) { t = it } } finally { SetupLeaving.from = null; SetupLeaving.page = null; Openings.launched = true }
    }
    fun frame(): LogoFrame? {
        val (_, size) = layer ?: return null
        return SetupMotion.leaving(t, SetupMotion.leavingRoute(at, size.width, size.height, SetupLeaving.rtl), at)
    }
    Box(
        Modifier.fillMaxSize()
            .onGloballyPositioned { layer = it.positionInRoot() to Size(it.size.width.toFloat(), it.size.height.toFloat()) }
            .drawBehind {
                val o = layer?.first ?: return@drawBehind
                val f = frame() ?: return@drawBehind
                if (f.backdrop > 0f) {
                    val inWindow = IntArray(2).also { view.getLocationInWindow(it) }
                    val root = view.rootView
                    val corner = Offset(-o.x - inWindow[0], -o.y - inWindow[1])
                    // The page goes back a little as it fades.
                    val back = 1 - 0.04f * (1 - f.backdrop)
                    withTransform({ scale(back, back, corner + Offset(root.width / 2f, root.height / 2f)) }) {
                        val page = SetupLeaving.page
                        if (page == null) drawRect(bg, corner, Size(root.width.toFloat(), root.height.toFloat()), alpha = f.backdrop)
                        // Without the logo's square, which is drawn here as it empties.
                        else clipRect(at.x - o.x - at.size / 2 - 3, at.y - o.y - at.size / 2 - 3, at.x - o.x + at.size / 2 + 3, at.y - o.y + at.size / 2 + 3, ClipOp.Difference) {
                            drawImage(page, SetupLeaving.pageAt - o, alpha = f.backdrop)
                        }
                    }
                }
                f.from?.let { from ->
                    drawSquare(from, f.fromOpen, false, o.x, o.y)
                    if (f.lines > 0f) filled(from, f.fromOpen, false, o.x, o.y) {
                        val u = from.size / 72
                        withTransform({
                            translate(from.x - o.x, from.y - o.y)
                            scale(u, u, Offset.Zero)
                            translate(-54f, -54f)
                        }) { speedLines.forEach { drawPath(it, Color.White.copy(alpha = 0.85f * f.lines), style = Stroke(2.2f, cap = StrokeCap.Round)) } }
                    }
                }
                f.route?.let { drawLine(it, f.tail, f.head, 6 * dp, line, o.x, o.y) }
            },
    )
    Box(
        Modifier.fillMaxSize()
            .graphicsLayer {
                val o = layer?.first
                val f = frame()
                if (o == null || f == null || size.width <= 0f) { alpha = 0f; return@graphicsLayer }
                alpha = 1f
                transformOrigin = TransformOrigin((f.x - o.x) / size.width, (f.y - o.y) / size.height)
                rotationX = f.rx
            }
            .drawBehind {
                val o = layer?.first ?: return@drawBehind
                val f = frame() ?: return@drawBehind
                // An edge in the page's color keeps it seen over Home's own colors once setup's has gone.
                withTransform({
                    translate(f.x - o.x, f.y - o.y)
                    rotate(f.rz, Offset.Zero)
                    scale(f.unit, f.unit, Offset.Zero)
                    translate(-54f, -54f)
                }) { drawPath(arrowPath, bg, alpha = 0.85f * (1 - f.backdrop), style = Stroke(1.6f, join = androidx.compose.ui.graphics.StrokeJoin.Round)) }
                drawArrow(f, ink, o.x, o.y)
            },
    )
}
