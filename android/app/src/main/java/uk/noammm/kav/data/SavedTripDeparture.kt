package uk.noammm.kav.data

import uk.noammm.kav.ActiveJourney
import uk.noammm.kav.ext.Extensions

// Use the kept geometry and stopovers: selecting or repeating a reminder never looks up the rider's current location.
internal object SavedTripDeparture {
    sealed interface Result {
        data class Found(val routes: List<ActiveJourney>) : Result
        data object None : Result
        data object Unavailable : Result
    }

    fun canSearch(journey: ActiveJourney): Boolean = endpoints(journey) != null

    fun plannerAddress(journey: ActiveJourney): String = journey.trip.provider.takeIf { it.isNotEmpty() }
        ?.let(Extensions::address) ?: KavPlan.replanAt(journey.trip).orEmpty()

    private fun endpoints(journey: ActiveJourney): Pair<Pair<Double, Double>, Pair<Double, Double>>? {
        val start = journey.trip.legs.firstNotNullOfOrNull { it.shape.firstOrNull() ?: journey.resolved.stop(it.fromStop)?.point }
        val end = journey.trip.legs.asReversed().firstNotNullOfOrNull { it.shape.lastOrNull() ?: journey.resolved.stop(it.toStop)?.point }
        return if (start != null && end != null && start != end) start to end else null
    }

    // Same rider's route, not a different direction or an earlier alternative hidden in a grouped result. A ride several
    // lines take matches by any line both name: the planner makes whichever leaves first the ride's own line, so the
    // kept one is often another of them.
    internal fun sameRoute(kept: Transit.Itinerary, candidate: Transit.Itinerary): Boolean {
        val a = kept.rides
        val b = candidate.rides
        return kept.provider == candidate.provider && a.isNotEmpty() && a.size == b.size && a.indices.all { i ->
            a[i].lineId != -1 && a[i].fromStop != -1 && a[i].toStop != -1 &&
                a[i].fromStop == b[i].fromStop && a[i].toStop == b[i].toStop &&
                a[i].options.any { o -> o.lineId != -1 && b[i].options.any { it.lineId == o.lineId } }
        }
    }

    fun search(journey: ActiveJourney, from: Long, server: String = ""): Result {
        val (start, end) = endpoints(journey) ?: return Result.Unavailable
        val provider = journey.trip.provider
        val planner = if (provider.isEmpty()) KavPlan.replanAt(journey.trip)?.takeIf { server.isEmpty() || it == server }?.let(::ServerPlanner)
            else Extensions.plannerAt(Extensions.address(provider))
        if (planner == null) return Result.Unavailable
        val planned = try {
            // Do not call KavPlan.plan: that would also fetch live times, which do not drive these reminders.
            planner.plan(PlanRequest(start, end, from * 1000, Transit.TIME_DEPARTURE, emptyList(), false,
                journey.stopovers, KavPlan.settings))
        } catch (e: Transit.PlannerRefusal) {
            return if (e.code == Transit.PLAN_NO_ROUTES) Result.None else Result.Unavailable
        } catch (e: Exception) {
            return Result.Unavailable
        }
        if (planned.errors.isNotEmpty()) return if (planned.errors.all { it == "NO_TRANSIT_CONNECTION" }) Result.None else Result.Unavailable
        val schedule = planned.plan.schedule()
        val options = planned.plan.itineraries.filter {
            it !== schedule && it.dep >= from && sameRoute(journey.trip, it)
        }.sortedBy { it.dep }.distinctBy { it.dep / 60 }
        return if (options.isEmpty()) Result.None else Result.Found(options.map {
            journey.copy(trip = it, resolved = planned.resolved, chosen = emptyMap(), cut = null, before = emptyList())
        })
    }
}
