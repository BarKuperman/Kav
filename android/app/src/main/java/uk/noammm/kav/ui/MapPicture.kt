package uk.noammm.kav.ui

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.Style
import org.maplibre.android.snapshotter.MapSnapshotter
import uk.noammm.kav.ActiveJourney
import uk.noammm.kav.KavModel
import uk.noammm.kav.data.KavLive
import uk.noammm.kav.data.MapFile
import uk.noammm.kav.data.MapPack
import uk.noammm.kav.data.MapPacks
import uk.noammm.kav.data.nearestStops
import uk.noammm.kav.loadNet
import java.io.File
import kotlin.coroutines.resume
import kotlin.math.roundToInt

// Home's map, live, from under the search to under the places' tiles: the step of the trip on now as the trip's own map
// shows it (NavigateMap), or with no trip the vehicles around the rider as the Live tab draws them, from the same asking
// of Kav's server (KavLive.area). North up and leaning, centered on the rider, with only their arrow turning with the
// way the phone faces: a picture of where they are, never following as navigation does. Drawn from Kav's own map, read
// online until it's on the phone when BEFORE_PACK allows it.
internal object HomeMap {
    // Home's map, and the map drawn out of sight for the next screen (MapWarmUp), show Kav's own map before its file is
    // on the phone, read from where the file is kept as any online map is: its host sees which pieces are asked for,
    // roughly where the rider is. false: both wait for the file, and nothing is asked of a map server for them.
    const val BEFORE_PACK = true

    // Whether Home's map and the warm-up map are drawn with this map type: one from the phone, or Kav's own read online
    // as BEFORE_PACK allows; never one that would ask another server for where the rider is, unasked.
    fun draws(p: uk.noammm.kav.data.MapTileProvider) = !p.online() || (BEFORE_PACK && p === uk.noammm.kav.data.MapTileProvider.Standard)

    // The launch screen stays over Home until its map has a frame to show.
    var pending = false
    // Where the rider was last, kept in the cache folder: the map shows there from the first frame, before the phone
    // says where they are now. There is none until the rider's place has been known once.
    private var last: Pair<Double, Double>? = null
    private var read = false

    private fun file(ctx: Context) = File(ctx.cacheDir, "home-map.txt")

    fun place(ctx: Context): Pair<Double, Double>? {
        if (!read) {
            read = true
            last = runCatching { file(ctx).readText().trim().split(',').let { it[0].toDouble() to it[1].toDouble() } }.getOrNull()
        }
        return last
    }

    suspend fun keep(ctx: Context, here: Pair<Double, Double>) {
        last = here
        withContext(Dispatchers.IO) { runCatching { file(ctx).writeText("${here.first},${here.second}") } }
    }

    // Whether Home leaves the map its room: decided from the first frame, so the list never moves when it comes.
    fun shown(ctx: Context, here: Pair<Double, Double>?) = (MapPacks.STANDARD.state is MapPack.State.Ready || BEFORE_PACK) &&
        uk.noammm.kav.hasLocationPermission(ctx) && (here != null || place(ctx) != null)
}

// Kav's zoom of Home's map with no trip, as it was before 516dbd4 (MapLibre 15.5 at 420 dpi: Kav's zoom less 1 and the density steps).
internal const val HOME_Z = 17.9f

// The arrow on Home's trip map turns by this many degrees at a time with the compass: each turn sends the trip's marks
// to the map again.
private const val HOME_TURN = 15f

// The map, fading into the page at its foot. padding: what of it the search and the tiles cover, so what it shows is in
// the part between them. Its room is there from the first frame, but nothing of the map is drawn or read out until its
// streets have (no ground, arrow or vehicles on their own): Home's own ground shows there, with Kav's pulse if the map
// takes a while, or once a try has failed, that it didn't load and comes by itself. The map then comes in from that
// ground in place of the pulse (MapReveal), at once if the launch screen is still up.
@Composable
internal fun HomeLiveMap(model: KavModel, padding: PaddingValues, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    // The compass is on while it shows (MainActivity's heading).
    DisposableEffect(Unit) {
        model.homeMapShown = true
        // The launch screen waits for a map drawn from the phone, which takes a moment; one read online could keep it
        // up to its limit.
        HomeMap.pending = MapPacks.STANDARD.state is MapPack.State.Ready
        onDispose { model.homeMapShown = false; HomeMap.pending = false }
    }
    LaunchedEffect(model.here) { model.here?.let { HomeMap.keep(ctx, it) } }
    var drawn by remember { mutableStateOf(false) }
    var slow by remember { mutableStateOf(false) }
    var failing by remember { mutableStateOf(false) }
    // Coming back to Home, its map stands on its last still until it has drawn (MapStills.homeAt): no pulse over it.
    val pictured = remember { model.activeJourney == null && (model.here ?: HomeMap.place(ctx))?.let(MapStills::homeAt) != null }
    val seen = drawn || pictured
    // How much of the drawn map shows through Home's ground.
    val reveal = remember { mutableFloatStateOf(if (pictured) 1f else 0f) }
    // Whether it's coming in place of the pulse, set with drawn so the pulse stays from the same frame, and how far it
    // has got (MapReveal).
    var inPlace by remember { mutableStateOf(false) }
    val going = remember { mutableFloatStateOf(0f) }
    val ground = K.bg
    LaunchedEffect(Unit) { delay(600); slow = true }
    Box(modifier) {
        Box(Modifier.fillMaxSize()
            .drawWithContent { if (seen) { drawContent(); if (reveal.floatValue < 1f) drawRect(ground, alpha = 1f - reveal.floatValue) } }
            .then(if (seen) Modifier else Modifier.clearAndSetSemantics {})) {
            AnimatedContent(model.activeJourney, contentKey = { it != null }, transitionSpec = {
                fadeIn(tween(220)) togetherWith fadeOut(tween(180))
            }, label = "homeTripMap") { journey ->
                VeilMaps()
                val ready = {
                    // At once only under the launch screen: Home opened from setup has none over it.
                    val launching = HomeMap.pending && !Openings.launched
                    val pulsed = slow && !seen && !launching
                    inPlace = pulsed; going.floatValue = 0f
                    drawn = true; HomeMap.pending = false
                    scope.launch {
                        when {
                            launching -> reveal.floatValue = 1f
                            pulsed -> try {
                                MapReveal.reveal { going.floatValue = it; reveal.floatValue = MapReveal.map(it) }
                            } finally { inPlace = false }
                            else -> animate(reveal.floatValue, 1f, animationSpec = tween(250)) { v, _ -> reveal.floatValue = v }
                        }
                    }
                    Unit
                }
                val stuck = { f: Boolean -> failing = f }
                if (journey != null) HomeTripMap(model, journey, model.heading?.let { ((it / HOME_TURN).roundToInt() * HOME_TURN) % 360f }, padding, ready, stuck)
                else (model.here ?: HomeMap.place(ctx))?.let { HomeBusesMap(model, it, model.heading, padding, !pictured, ready, stuck) }
            }
        }
        Box(Modifier.fillMaxSize().backdrop { drawRect(Brush.verticalGradient(0.55f to K.bg.copy(alpha = 0f), 1f to K.bg)) })
        MapLoading(slow && !seen || inPlace, failing, Modifier.fillMaxSize().padding(padding), T("Loading the map", "טוענים את המפה")) {
            going.floatValue
        }
    }
}

// The trip's step on now, as the trip's map shows it, north up and centered on the rider throughout the trip.
@Composable
private fun HomeTripMap(model: KavModel, journey: ActiveJourney, heading: Float?, padding: PaddingValues, onDrawn: () -> Unit,
    onFailing: (Boolean) -> Unit) {
    val steps = remember(journey.trip, journey.fromLabel, journey.toLabel, journey.cut) { journey.steps() }
    val current = model.journeyStep.coerceIn(0, steps.lastIndex)
    val step = steps.getOrNull(current)
    var now by remember { mutableLongStateOf(System.currentTimeMillis() / 1000) }
    LaunchedEffect(Unit) { while (true) { delay(15_000); now = System.currentTimeMillis() / 1000 } }
    // As the trip's screen has them (NavigateScreen): the bus waited for, and the fix the map follows.
    val waitingFor = steps.drop(current).takeWhile { it !is Step.Ride }.firstOrNull { it is Step.Wait }
        ?.let { it as Step.Wait }?.let { boardingChoice(it.ride, it.wait, journey.chosen[it.legIndex] ?: 0) }
    val fix = model.fix
    val seen = model.roughFix?.takeIf { rough -> fix == null || rough.at > fix.at + 10 } ?: fix
    NavigateMap(journey.cutTrip(), journey.resolved, step, journey.chosen, waitingFor, model.here ?: HomeMap.place(LocalContext.current), seen, heading, now,
        riding = step is Step.Ride, modifier = Modifier.fillMaxSize(), contentPadding = padding, attribution = false,
        still = true, onDrawn = onDrawn, onFailing = onFailing, firstFrame = true)
}

// The vehicles around the rider, merged where they'd lie on one another as on the Live tab, asked about while Home is
// in front as often as the Live tab asks. Kept for the Live tab too, which then opens with them (LiveMemory). instant:
// shown at once when drawn, under HomeLiveMap's own fade from Home's ground; else from the still it came with.
@Composable
private fun HomeBusesMap(model: KavModel, here: Pair<Double, Double>, heading: Float?, padding: PaddingValues, instant: Boolean,
    onDrawn: () -> Unit, onFailing: (Boolean) -> Unit) {
    val ctx = LocalContext.current
    val density = LocalDensity.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var area by remember { mutableStateOf(LiveMemory.recentArea(here)) }
    // Asked about again once the rider is 300 m from where they were, as the Live tab's stops are.
    var at by remember { mutableStateOf(here) }
    LaunchedEffect(here) { if (metres(here.first, here.second, at.first, at.second) > 300) at = here }
    var stops by remember { mutableStateOf(emptyList<Pair<Double, Double>>()) }
    LaunchedEffect(at, model.net) {
        val net = model.net ?: runCatching { loadNet(ctx) }.getOrNull() ?: return@LaunchedEffect
        stops = withContext(Dispatchers.Default) {
            net.nearestStops(at.first, at.second, k = 120, radius = 1500.0).map { (i, _) -> net.lat[i] to net.lon[i] }
        }
    }
    val geometry = remember(stops, MapInk.bg, MapInk.muted) {
        MapGeometry(dots = stops.flatMap { (lat, lon) -> listOf(
            MapDot(lat, lon, MapInk.bg, 6f),
            MapDot(lat, lon, Color.Transparent, 4.2f, MapInk.muted, 1.6f),
        ) })
    }
    LaunchedEffect(at, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val wait = try {
                    val answer = withContext(Dispatchers.IO) { KavLive.area(KavLive.box(at.first, at.second, 1.5)) }
                    area = answer
                    LiveMemory.area = answer; LiveMemory.areaCentre = at
                    LiveMemory.areaAt = System.currentTimeMillis() / 1000; LiveMemory.source = KavLive.origin
                    answer.next - System.currentTimeMillis() / 1000
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    15L
                }
                delay(wait.coerceIn(5, 30) * 1000L)
            }
        }
    }
    val mergeAt = with(density) { GROUP_MERGE_DP.dp.toPx().toDouble() }
    val splitAt = with(density) { GROUP_SPLIT_DP.dp.toPx().toDouble() }
    val coverAt = with(density) { (GROUP_MARK_R + VEHICLE_MARK_R).dp.toPx().toDouble() }
    val groupAt = with(density) { (2 * GROUP_MARK_R).dp.toPx().toDouble() }
    // No halos: their pulse would have the map drawn thirty times a second for as long as Home is open.
    val vehicles = remember(area, density, MapInk.icons) {
        val buses = area?.buses.orEmpty().sortedByDescending { metres(here.first, here.second, it.spot.lat, it.spot.lon) }
        val lines = area?.lines.orEmpty()
        val g = vehicleGeometry(buses.map { KavLive.busArrival(it) to modeOf(lines[it.route]?.type ?: 3) }, density)
        // The look in each image's name, as the Live tab names them: an image added again under one name kept its old look.
        val images = HashMap<String, ImageBitmap>()
        val markers = g.markers.map { m -> "kav-live-${m.id}~${m.icon}".let { images[it] = g.images.getValue(m.icon); m.copy(icon = it) } }
        val points = buses.map { KavLive.busArrival(it) }.map { GroupPoint(vehicleMarkId(it), it.lat, it.lon) }
        val groups = groupVehicles(points, HOME_Z.toDouble(), mergeAt, splitAt, coverPx = coverAt, groupPx = groupAt)
        val seen = buses.associate { vehicleMarkId(KavLive.busArrival(it)) to it.spot.at }
        val now = System.currentTimeMillis() / 1000
        g.copy(markers = markers, images = images).merged(groups) { group ->
            val tint = mapFreshColour(freshnessOf(group.ids.maxOf { seen[it] ?: 0L }, now))
            val (name, image) = groupMark(group.ids.size, tint, density)
            images[name] = image
            name to tint
        }.let { m ->
            // Group marks are made to go with a focus (FOCUS_OUT), which a map without one draws at no opacity.
            m.copy(markers = m.markers.map { it.copy(fade = 0) }, halos = emptyList(), images = images)
        }
    }
    // They fade in as they come, not at once.
    val come = animateFloatAsState(if (area != null) 1f else 0f, tween(350), label = "homeVehicles")
    val me = remember(here, heading != null, density, K.look, MapInk.icons) { riderArrowGeometry(here, heading?.let { 0f }, density) }
    val k = come.value
    val live = MapGeometry(
        markers = if (k < 1f) vehicles.markers.map { it.copy(alpha = it.alpha * k) } else vehicles.markers,
        images = vehicles.images + me.images, tracks = vehicles.tracks, together = true,
    )
    TileMap(listOf(here), Modifier.fillMaxSize(), follow = Follow(here.first, here.second, 0f, HOME_Z, centered = true),
        contentPadding = padding, geometry = geometry, live = live, rider = me.markers.firstOrNull(), riderHeading = heading,
        recenterControl = false, attribution = false, onDrawn = onDrawn, onFailing = onFailing, firstFrame = instant, touch = false, name = "home",
        carryStill = true, fixedMapFps60 = true)
}

// One still picture of a map, w x h dp at scale pixels to a dp, drawn off screen (MapSnapshotter), with where the points
// given fall on it in dp. With its places' names where it can be drawn with them, else without (ShareSheet's labelled).
internal suspend fun snapshot(ctx: Context, style: (named: Boolean) -> String, camera: CameraPosition, w: Int, h: Int,
    scale: Float, points: List<Pair<Double, Double>> = emptyList(), wait: Long = 10_000): Pair<ImageBitmap, List<Offset>>? {
    for (named in listOf(true, false)) {
        val options = MapSnapshotter.Options(w, h)
            .withPixelRatio(scale)
            .withStyleBuilder(Style.Builder().fromJson(style(named)))
            .withCameraPosition(camera)
            .withLogo(false)
            .withAttribution(false)
        return withTimeoutOrNull(wait) {
            suspendCancellableCoroutine<Pair<ImageBitmap, List<Offset>>?> { done ->
                val snapshotter = MapSnapshotter(ctx, options)
                // A timeout cancels from its own thread, and MapSnapshotter is only to be touched on the main thread.
                done.invokeOnCancellation { android.os.Handler(android.os.Looper.getMainLooper()).post { snapshotter.cancel() } }
                snapshotter.start({ s ->
                    val at = points.map { p -> s.pixelForLatLng(LatLng(p.first, p.second)).let { Offset(it.x / scale, it.y / scale) } }
                    done.resume(s.bitmap.asImageBitmap() to at)
                }, { done.resume(null) })
            }
        } ?: continue
    }
    return null
}

// Settings › Map's preview: the map picked, a still picture of the streets around Dizengoff Center, drawn once for each
// map, look and language and kept in the cache folder, so picking another shows it at once instead of loading a whole
// live map each time (Noam, 27 Nov 2026). Kav's own map is read from the phone, or before it's downloaded from where
// it's kept (MapPacks.tiles), as every map is then; the others from their providers, once.
internal object MapPreviews {
    private val shots = mutableStateMapOf<String, ImageBitmap>()

    private fun file(ctx: Context, key: String) =
        File(File(ctx.cacheDir, "map-previews").apply { mkdirs() }, "${key.hashCode().toUInt()}.png")

    // Already drawn in this run: shown from the preview's first frame.
    fun ready(key: String): ImageBitmap? = shots[key]

    suspend fun get(ctx: Context, key: String, type: MapFile.Type, look: Look, rtl: Boolean, w: Int, h: Int, scale: Float): ImageBitmap? {
        shots[key]?.let { return it }
        val kept = withContext(Dispatchers.IO) { runCatching { BitmapFactory.decodeFile(file(ctx, key).path)?.asImageBitmap() }.getOrNull() }
        if (kept != null) return kept.also { shots[key] = it }
        uk.noammm.kav.data.GovMapTiles.mapLibre(ctx)
        val map = MapFile.styleJson(ctx, type, look, MapFile.labels)
        val camera = CameraPosition.Builder().target(LatLng(32.0756, 34.7752)).zoom(15.3).build()
        val image = snapshot(ctx, { named -> RouteShots.labelled(map, rtl, named) }, camera, w, h, scale, wait = 20_000)?.first ?: return null
        withContext(Dispatchers.IO) {
            runCatching { file(ctx, key).outputStream().use { image.asAndroidBitmap().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) } }
        }
        return image.also { shots[key] = it }
    }
}

// The preview, as wide as it's given and height tall, in a card's corners, with the map's credit at its foot. The last
// picture stays while the next is drawn, then fades into it; the first comes in place of the loading as a map does
// (MapReveal).
@Composable
internal fun MapPreview(height: Dp, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val density = LocalDensity.current.density
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val type = MapFile.type
    val look = K.look
    val labels = MapFile.labels
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.fillMaxWidth().height(height).panel(K.rCard)) {
        val w = maxWidth.value.roundToInt()
        val h = height.value.roundToInt()
        val key = "$type|$look|$labels|$rtl|${w}x$h|$density"
        var shown by remember { mutableStateOf(MapPreviews.ready(key)) }
        // A picture that couldn't be drawn (its map unreachable) is tried again by itself while the preview shows, and
        // says so in its place, as a live map does (MapNotLoading). Until the first picture, after a moment, Kav's
        // loading track, as on a live map.
        var failed by remember { mutableStateOf(false) }
        var slow by remember { mutableStateOf(false) }
        // Whether the picture is coming in place of the loading, and how far it has got (MapReveal).
        var inPlace by remember { mutableStateOf(false) }
        val going = remember { mutableFloatStateOf(0f) }
        LaunchedEffect(Unit) { delay(250); slow = true }
        LaunchedEffect(key) {
            failed = false
            var tries = 0
            while (true) {
                val image = MapPreviews.get(ctx, key, type, look, rtl, w, h, density)
                if (image != null) {
                    inPlace = (failed || shown == null) && (slow || failed); going.floatValue = 0f
                    shown = image; failed = false
                    if (inPlace) try { MapReveal.reveal { going.floatValue = it } } finally { inPlace = false }
                    return@LaunchedEffect
                }
                failed = true
                delay(MapArrival.pause(tries++))
            }
        }
        val picture = if (failed) null else shown
        if (inPlace && picture != null) Image(picture, contentDescription = null, contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().graphicsLayer { alpha = MapReveal.map(going.floatValue) })
        else Crossfade(picture, Modifier.fillMaxSize(), animationSpec = MapReveal.mapIn, label = "mapPreview") { image ->
            if (image != null) Image(image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        MapLoading(picture == null && (slow || failed) || inPlace, failed, Modifier.fillMaxSize()) { going.floatValue }
        val provider = MapFile.provider(type)
        Text(
            provider.credit, style = K.type.caption.copy(fontSize = 10.sp),
            color = (if (provider.lightGround) Color.Black else MapInk.text).copy(alpha = .7f), maxLines = 1,
            modifier = Modifier.align(androidx.compose.ui.AbsoluteAlignment.BottomLeft).padding(horizontal = K.gap3, vertical = K.gap2),
        )
    }
}
