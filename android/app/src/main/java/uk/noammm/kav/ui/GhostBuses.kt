package uk.noammm.kav.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import org.maplibre.android.maps.MapView
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point
import uk.noammm.kav.data.KavLive
import uk.noammm.kav.data.Net
import uk.noammm.kav.data.Transit

// Kept with the real mark even when estimates are off, so a stale bus never glides across the map.
data class MapBus(val arrival: Transit.Arrival, val routeName: String)

internal const val GHOSTS = "kav-ghost-buses"
// A faint bus goes out slowly, so one whose estimate has run out doesn't blink away.
private const val GHOST_OUT_MS = 1000L
// How long after its report a bus is estimated. Reports reach Kav about 45 s after they were made and come every 30 s or
// so, often more, so the estimate outlives KavLive.FRESH_S to last until the next one comes. Measured on live buses, it
// is about 100 m off at the median at 120 s against 80 m at 90 s, and further on intercity roads past that.
internal const val GHOST_S = 120
// A report the ministry stamps a little in the future (a bus's clock ahead) still counts, as made when it came.
internal const val GHOST_AHEAD_S = 60

// Whether a report made at `at` (seconds) can still be estimated from at `now` (milliseconds).
internal fun ghostReportUsable(at: Long, now: Long) = now / 1000 - at in -GHOST_AHEAD_S.toLong() until GHOST_S.toLong()

// The report as the estimate takes it: one stamped ahead of the clock as made when it first came (kept while it repeats).
internal fun reportNow(reported: BusFix, last: BusFix?, now: Long): BusFix =
    if (reported.at <= now / 1000) reported
    else last?.takeIf { it.point == reported.point && it.speed == reported.speed && it.bearing == reported.bearing && it.at <= now / 1000 }
        ?: reported.copy(at = now / 1000)

internal fun MapBus.fix(): BusFix? = with(arrival) {
    if (!hasLocation || vehicleStatus == 2 || vehicleStatus == 3 || estimatedFrom != 0L) null
    else BusFix(sampleUtc, lat to lon, speed, bearing)
}

// Match the timetable's trip by the ministry's full route name, departure and service day. No network requests.
private fun Net.road(name: String, first: Long, path: List<Pair<Double, Double>>, profile: BusProfile?): BusRoad? {
    val route = rLong.indices.singleOrNull { rLong[it] == name } ?: return null
    val trip = tripRoute.indices.firstOrNull { t ->
        if (tripRoute[t] != route) false else {
            val start = stDep[tripStart[t]]
            KavLive.startsAt(start, first) && runsOn(t, KavLive.dayOf(first - start + 43_200))
        }
    } ?: return null
    return BusRoad(path, (tripStart[trip] until tripStart[trip + 1]).map { k ->
        val s = stStop[k]
        BusCall(lat[s] to lon[s], stDep[k])
    }, profile)
}

// still: when this bus began standing at one spot (standingSince), null while it isn't.
internal class GhostTrack(
    val fix: BusFix, val previous: BusFix?, val road: BusRoad?, val estimate: BusGuess?,
    val since: Long, val correction: Double?, val still: Long? = null,
) {
    fun progress(now: Long) = ((now - since) / 800f).coerceIn(0f, 1f)

    fun position(now: Long): Double? {
        val m = estimate?.distance(now) ?: return null
        val from = correction ?: return m
        return from + (m - from) * FastOutSlowInEasing.transform(progress(now))
    }
}

private fun MapBus.track(last: GhostTrack?, net: Net, shown: List<Pair<Double, Double>>?, now: Long): GhostTrack? {
    val reported = fix() ?: return null
    if (!ghostReportUsable(reported.at, now)) return null
    val fix = reportNow(reported, last?.fix, now)
    if (last != null && fix.at < last.fix.at) return null
    // The road Kav's server learned the route's pace on, where it has been fetched: the profile only fits its own road.
    val route = KavLive.routeOf(arrival.vehicleId)
    val path = route?.let(KavLive::shapeNow)?.takeIf { shown != null && it.size >= 2 } ?: shown
    if (last != null && last.fix == fix && last.road?.path === path) return last
    val previous = if (last?.fix?.at == fix.at) last.previous else last?.fix
    val first = arrival.firstUtc.takeIf { it > 0 } ?: KavLive.firstOf(arrival.vehicleId) ?: return null
    val road = if (path == null || routeName.isBlank()) null
        else last?.road?.takeIf { it.path === path } ?: net.road(routeName, first, path,
            route?.let(KavLive::profileNow)?.let { (cell, steps, share) -> BusProfile(cell, steps, share) })
    val still = if (road == null || previous == null) null else standingSince(last, previous, fix, road)
    val from = last?.takeIf { it.road === road }?.position(now)
    // A new report whose estimate is a little behind where the bus is drawn: it waits there rather than going back.
    val estimate = waitingFor(road?.estimate(previous, fix, first, GHOST_S, still?.let { fix.at - it } ?: 0L), from, now)
    return GhostTrack(fix, previous, road, estimate, now, from, still)
}

// When this bus began standing at one spot: speed 0 and within 10 m of the report before, report after report (as
// server/pace.py's shares() counts it).
internal fun standingSince(last: GhostTrack?, previous: BusFix, fix: BusFix, road: BusRoad): Long? {
    if (fix.speed != 0) return null
    if (last?.fix?.at == fix.at) return last.still
    val here = road.locate(fix.point) ?: return null
    val before = road.locate(previous.point) ?: return null
    if (kotlin.math.abs(here - before) >= 10) return null
    return last?.takeIf { it.fix == previous }?.still ?: previous.at
}

// One small source under the real marks. Only ungrouped buses in view go to the renderer. A slow map takes
// the latest position when it's ready, without queuing frames or resending the rest of the live layer.
internal suspend fun drawGhosts(
    view: MapView, source: GeoJsonSource, net: Net, live: () -> MapGeometry?,
    visible: (Double, Double) -> Boolean, alpha: (Int) -> Float,
) {
    var history = emptyMap<String, GhostTrack>()
    var pending = false
    var sent = 0L
    var shown = false
    // A ghost no longer estimated fades out where it was last drawn instead of vanishing in one frame.
    var last = emptyMap<String, Feature>()
    val leaving = HashMap<String, Pair<Feature, Long>>()
    val taken = MapView.OnSourceChangedListener { if (it == GHOSTS) pending = false }
    view.addOnSourceChangedListener(taken)
    try {
        snapshotFlow { live()?.let { Triple(it.buses, it.tracks, it.markers) } }.collectLatest { update ->
            val now = System.currentTimeMillis()
            val buses = update?.first.orEmpty()
            val paths = update?.second.orEmpty()
            history = withContext(Dispatchers.Default) {
                buildMap {
                    for ((id, bus) in buses) {
                        if (bus.routeName.isBlank()) continue
                        bus.track(history[id], net, paths[id], now)?.let { put(id, it) }
                    }
                }
            }
            val active = update?.third.orEmpty().mapNotNull { mark ->
                if (mark.alpha <= 0f || mark.turns) return@mapNotNull null
                val track = history[mark.id] ?: return@mapNotNull null
                if (track.estimate == null) return@mapNotNull null
                val feature = Feature.fromGeometry(Point.fromLngLat(mark.lon, mark.lat)).apply {
                    addStringProperty("icon", mark.icon)
                    addNumberProperty("alpha", .52f)
                }
                Triple(mark, track, feature)
            }
            val debug = android.util.Log.isLoggable("KavMap", android.util.Log.DEBUG)
            if (debug) android.util.Log.d("KavMap", "Ghosts: ${active.size} moving, ${history.size} tracked, ${paths.size} roads")
            var frames = 0
            var began = now
            while (active.isNotEmpty() || shown || leaving.isNotEmpty()) {
                val frame = withFrameMillis { it }
                if (pending && frame - sent < 100) continue
                val time = System.currentTimeMillis()
                var fresh = false
                val features = ArrayList<Feature>()
                val drawn = HashMap<String, Feature>()
                for ((mark, track, feature) in active) {
                    val m = track.position(time) ?: continue
                    fresh = true
                    val opacity = alpha(mark.fade) * mark.alpha * if (track.correction == null) track.progress(time) else 1f
                    if (opacity <= .01f || !visible(mark.lat, mark.lon)) continue
                    val (lat, lon) = track.road!!.point(m)
                    val props = if (opacity == 1f) feature.properties() else feature.properties()?.deepCopy()?.apply {
                        addProperty("alpha", opacity * .52f)
                    }
                    val ghost = Feature.fromGeometry(Point.fromLngLat(lon, lat), props)
                    features += ghost
                    mark.id?.let { drawn[it] = ghost }
                }
                for ((id, was) in last) if (id !in drawn) leaving.putIfAbsent(id, was to time)
                leaving.keys.removeAll(drawn.keys)
                leaving.values.removeAll { time - it.second >= GHOST_OUT_MS }
                for ((was, since) in leaving.values) {
                    val k = 1f - (time - since).toFloat() / GHOST_OUT_MS
                    features += Feature.fromGeometry(was.geometry(), was.properties()?.deepCopy()?.apply {
                        addProperty("alpha", (was.getNumberProperty("alpha")?.toFloat() ?: .52f) * k)
                    })
                }
                last = drawn
                if (shown || features.isNotEmpty()) {
                    shown = features.isNotEmpty()
                    sent = frame
                    pending = true
                    source.setGeoJson(FeatureCollection.fromFeatures(features))
                    frames++
                    if (debug && time - began >= 1000) {
                        android.util.Log.d("KavMap", "Ghosts: $frames frames in ${time - began} ms, ${features.size} visible")
                        frames = 0
                        began = time
                    }
                }
                if (!fresh && leaving.isEmpty()) break
            }
        }
    } finally {
        view.removeOnSourceChangedListener(taken)
    }
}
