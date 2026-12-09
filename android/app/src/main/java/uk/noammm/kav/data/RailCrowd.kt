package uk.noammm.kav.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

// How full a train is expected to be, as Israel Railways predicts it: a share of its seats in percent, over 100 when more
// ride than sit, as it leaves each station of its run ("predictedPctLoad" in the railway's timetable). Every answer the
// railway gives Kav brings it for each train in it (IsraelRail.search): the Israel Railways card, and a train's platforms
// when a trip with it is opened. Nothing is asked for it here, so the railway learns nothing it didn't already. Shown
// unless the rider has "How busy" off (Prefs.applyCrowd). Kept while Kav runs.
object RailCrowd {
    var enabled by mutableStateOf(false)

    // A train as one answer had it: its number, the station it was asked from and the one it was asked to, when it leaves
    // the first, and how full it's expected leaving each station of its run.
    internal class Run(val number: Int, val from: Int, val to: Int, val dep: Long, val loads: List<Pair<Int, Int>>)

    private var runs by mutableStateOf<List<Run>>(emptyList())

    private const val KEEP_S = 6 * 3600L // trains that left longer ago go
    private const val MOST = 4000 // trains kept at most
    private const val SAME_TRAIN_S = 12 * 3600L // a number names one train a day: the run nearest in time is it
    private const val SAME_DEP_S = 120L // a train with no number known is the one leaving within two minutes

    // The trains of an answer of the railway's, each kept with how full it's expected.
    fun keep(journeys: List<IsraelRail.Journey>) {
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
    // way, in percent. Null when the railway hasn't said, or how busy is off.
    fun ride(number: Int?, from: Int, to: Int, dep: Long): Int? {
        if (!enabled) return null
        val run = find(number, from, dep) { fullest(it.loads, from, to) != null } ?: return null
        return fullest(run.loads, from, to)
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
        return ride(if (own) numberOf(ride, r) else null, from, to, at)?.let { GoogleCrowd.Crowd.Expected(it) }
    }
}
