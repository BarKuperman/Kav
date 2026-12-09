package uk.noammm.kav.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// How full a train is expected to be, as Israel Railways predicts it: a share of its seats in percent, over 100 when more
// ride than sit, as it leaves each station of its run ("predictedPctLoad" in the railway's timetable). Every answer the
// railway gives Kav brings it for each train in it (IsraelRail.search): the Israel Railways card, a train's platforms,
// and the questions asked here, which are asked only for the "How busy" meter of trains, when the rider picked the
// railway for it (Prefs.trainCrowd). The railway learns the two stations and the day, as when its card is opened. Kept
// while Kav runs.
object RailCrowd {
    var enabled by mutableStateOf(false)

    // A train as one answer had it: its number, the station it was asked from and the one it was asked to, when it leaves
    // the first, and how full it's expected leaving each station of its run.
    internal class Run(val number: Int, val from: Int, val to: Int, val dep: Long, val loads: List<Pair<Int, Int>>)

    private var runs by mutableStateOf<List<Run>>(emptyList())

    // Each question (two stations and a day) when it was last asked.
    private val asked = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private const val FRESH_MS = 10 * 60_000L // the railway's predictions change through the day
    private const val KEEP_S = 6 * 3600L // trains that left longer ago go
    private const val MOST = 4000 // trains kept at most
    private const val SAME_TRAIN_S = 12 * 3600L // a number names one train a day: the run nearest in time is it
    private const val SAME_DEP_S = 120L // a train with no number known is the one leaving within two minutes

    private val ISRAEL = java.util.TimeZone.getTimeZone("Asia/Jerusalem")

    // The trains of the railway's answer about two stations on a day, each kept with how full it's expected; that question
    // isn't asked again here for a while.
    fun keep(journeys: List<IsraelRail.Journey>, from: Int, to: Int, at: Long) {
        asked["$from-$to-${day(at)}"] = System.currentTimeMillis()
        val got = journeys.flatMap { it.trains }.filter { it.number > 0 && it.loads.isNotEmpty() }
            .map { Run(it.number, it.from, it.to, it.dep, it.loads) }.distinctBy(::key)
        if (got.isEmpty()) return
        val now = System.currentTimeMillis() / 1000
        synchronized(this) {
            val fresh = got.map(::key).toHashSet()
            runs = (runs.filter { key(it) !in fresh && it.dep > now - KEEP_S } + got).takeLast(MOST)
        }
    }

    private fun key(r: Run) = "${r.number}-${r.from}-${r.to}-${r.dep}"

    // Asks the railway about the trains between two stations on the day of `at` (seconds), unless asked lately. Blocks,
    // so off the main thread; only while the railway is the rider's choice for trains.
    suspend fun ask(from: Int, to: Int, at: Long) = withContext(Dispatchers.IO) {
        if (!enabled || from == to || at <= 0) return@withContext
        val k = "$from-$to-${day(at)}"
        val now = System.currentTimeMillis()
        val last = asked.put(k, now)
        if (last != null && now - last < FRESH_MS) { asked[k] = last; return@withContext }
        // Not reached: asked again the next time a screen asks.
        runCatching { IsraelRail.search(from, to, at * 1000) }.onFailure { asked.remove(k) }
    }

    private fun day(at: Long) = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = ISRAEL }.format(Date(at * 1000))

    // The train: by its number when it's known, the run nearest in time; else, or when no run has that number, the train
    // asked from that station leaving it within two minutes of `dep`. Only runs that `fits`.
    private fun find(number: Int?, from: Int, dep: Long, fits: (Run) -> Boolean): Run? {
        val all = runs.filter(fits)
        val byNumber = number?.takeIf { it > 0 }?.let { n ->
            all.filter { it.number == n && kotlin.math.abs(it.dep - dep) <= SAME_TRAIN_S }.minByOrNull { kotlin.math.abs(it.dep - dep) }
        }
        return byNumber ?: all.filter { it.from == from && kotlin.math.abs(it.dep - dep) <= SAME_DEP_S }
            .minByOrNull { kotlin.math.abs(it.dep - dep) }
    }

    // The fullest it's expected between the station it's boarded at and the one it's left at: as it leaves each station
    // from the first to the one before the last. Null when its run doesn't call at both, in that order.
    internal fun fullest(loads: List<Pair<Int, Int>>, from: Int, to: Int): Int? {
        val i = loads.indexOfFirst { it.first == from }.takeIf { it >= 0 } ?: return null
        val j = (i + 1 until loads.size).firstOrNull { loads[it].first == to } ?: return null
        return loads.subList(i, j).maxOf { it.second }
    }

    // A ride's train from one station to another, leaving the first at `dep` (seconds): the fullest it's expected on the
    // way, in percent. Null when the railway hasn't said, or isn't the rider's choice for trains.
    fun ride(number: Int?, from: Int, to: Int, dep: Long): Int? {
        if (!enabled) return null
        val run = find(number, from, dep) { fullest(it.loads, from, to) != null } ?: return null
        return fullest(run.loads, from, to)
    }

    // A train as it leaves a station (a vehicle on the Live tab): how full it's expected then, in percent.
    fun leaving(number: Int?, station: Int, dep: Long): Int? {
        if (!enabled) return null
        val run = find(number, station, dep) { r -> r.loads.dropLast(1).any { it.first == station } } ?: return null
        return run.loads.firstOrNull { it.first == station }?.second
    }

    // The next train from a station straight to another, from `now` (a line's page in Lines): how full it's expected
    // leaving the first, and when it leaves.
    fun next(from: Int, to: Int, now: Long): Pair<Int, Long>? {
        if (!enabled) return null
        val run = runs.filter { it.from == from && it.to == to && it.dep >= now - 60 }.minByOrNull { it.dep } ?: return null
        val load = run.loads.firstOrNull { it.first == from }?.second ?: return null
        return load to run.dep
    }

    // A ride's train number: the railway's own for a train of its card (RailTrip), else the plan's when it gives one.
    fun numberOf(ride: Transit.Leg, r: Transit.Resolved): Int? =
        if (RailTrip.owns(ride.lineId)) ride.tripId.toInt().takeIf { it > 0 }
        else ride.shortName.trim().takeIf { it.isNotEmpty() && it.all(Char::isDigit) }?.toIntOrNull()

    // A stop's station, as the railway numbers it, when it's one of its stations.
    fun stationOf(stopId: Int, r: Transit.Resolved): Int? = r.stop(stopId)?.ministryCode()?.let(IsraelRail::stationOf)

    // How full a ride's train is expected, for its meter (GoogleCrowd.Crowd.Expected): leaving `dep` (seconds), its own
    // train's number when the departure shown is that train.
    fun of(ride: Transit.Leg, r: Transit.Resolved, dep: Transit.Departure?): GoogleCrowd.Crowd? {
        if (!enabled || !r.isTrain(ride)) return null
        val from = stationOf(ride.fromStop, r) ?: return null
        val to = stationOf(ride.toStop, r) ?: return null
        val own = dep == null || dep.tripId == ride.tripId
        val at = dep?.staticUtc?.takeIf { it > 0 } ?: dep?.timeUtc?.takeIf { it > 0 } ?: ride.dep
        return ride(if (own) numberOf(ride, r) else null, from, to, at)?.let { GoogleCrowd.Crowd.Expected(it, upTo = true) }
    }

    // Asks about each train ride of a trip shown (FreshCrowd).
    suspend fun refresh(rides: List<Pair<Transit.Leg, Transit.Resolved>>) {
        if (!enabled) return
        for ((ride, r) in rides) {
            if (!r.isTrain(ride)) continue
            val from = stationOf(ride.fromStop, r) ?: continue
            val to = stationOf(ride.toStop, r) ?: continue
            ask(from, to, ride.dep)
        }
    }
}
