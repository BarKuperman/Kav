package uk.noammm.kav.ui

import uk.noammm.kav.data.Transit

// A margin before the bus: the walk is meant to reach the stop this long before the bus leaves it.
internal const val LEAVE_MARGIN_S = 60

// When to leave: a route that begins with a walk to its first ride. The walk and the ride it goes to.
internal class LeavePlan(val ride: Transit.Leg, val wait: Transit.Leg?, val legIndex: Int, val walkS: Int)

// Null when the route doesn't begin with a walk of a minute or more to a ride. The walk is its legs' seconds, those
// inside a station (pathway) too.
internal fun leavePlan(trip: Transit.Itinerary): LeavePlan? {
    val i = trip.legs.indexOfFirst { it.kind == Transit.LegKind.RIDE }
    if (i <= 0) return null
    val before = trip.legs.subList(0, i)
    if (before.any { it.kind != Transit.LegKind.WALK && it.kind != Transit.LegKind.WAIT }) return null
    val walkS = before.filter { it.kind == Transit.LegKind.WALK }.sumOf { (it.arr - it.dep).toInt() }
    if (walkS < 60) return null
    return LeavePlan(trip.legs[i], before.last().takeIf { it.kind == Transit.LegKind.WAIT }, i, walkS)
}

// When the bus leaves the first stop: its live time where the planner has one, else the plan's.
internal fun boardsAt(p: LeavePlan, r: Transit.Resolved, chosen: Map<Int, Int>): Long {
    val (ride, wait) = boardingChoice(p.ride, p.wait, chosen[p.legIndex] ?: 0)
    return r.departures(ride, wait).firstOrNull { it.tripId == ride.tripId }?.timeUtc ?: ride.dep
}

// The bus to set off for and when it leaves the stop: of the lines the route's card names, the soonest one the walk still
// makes, live where known, as a 12 coming before the plan's own line was left out (Noam, 14 Dec 2026); of the line the
// rider picked, once they have. A route leaving over an hour from now, whose card lists the buses around its own, goes by
// its own, as does one with none left to make. asked: the time a search leaving at a time was for, no bus before it
// (cardDepartures).
internal fun boarding(p: LeavePlan, r: Transit.Resolved, chosen: Map<Int, Int>, now: Long, asked: Long = 0): Pair<Transit.Leg, Long> {
    val pick = chosen[p.legIndex]
    val own = boardingChoice(p.ride, p.wait, pick ?: 0).first
    val ownAt = boardsAt(p, r, chosen)
    if (own.dep - now > 3600) return own to ownAt
    val options = if (pick != null) listOf(boardingChoice(p.ride, p.wait, pick)) else Transit.boardingOptions(p.ride, p.wait)
    val times = options.map { (ride, wait) ->
        r.departures(ride, wait, now)
            .filter { it.state != Transit.TimeState.CANCELED && (it.tripId == ride.tripId || it.timeUtc >= asked - 60) }
            .map { it.timeUtc }
    }
    val (i, at) = soonestMade(times, p.walkS, now) ?: return own to ownAt
    return options[i].first to at
}

// Of each line's times, the soonest one the walk still makes and its line's index, the first line's on a tie; null
// when none is.
internal fun soonestMade(times: List<List<Long>>, walkS: Int, now: Long): Pair<Int, Long>? =
    times.withIndex().mapNotNull { (i, list) -> list.filter { now < lastLeaveFor(it, walkS) }.minOrNull()?.let { i to it } }
        .minByOrNull { it.second }

// The moment to set off: the walk gets to the stop a margin before the bus leaves.
internal fun leaveAtFor(boards: Long, walkS: Int): Long = boards - walkS - LEAVE_MARGIN_S

// The last moment to set off and still make the bus. After it the bus can't be made.
internal fun lastLeaveFor(boards: Long, walkS: Int): Long = boards - walkS

// "Leave now" from half a minute before the time to leave, until the walk can't make the bus any more.
internal fun leaveNowFor(boards: Long, walkS: Int, now: Long): Boolean =
    leaveAtFor(boards, walkS) - now <= 30 && now < lastLeaveFor(boards, walkS)

internal fun leaveAt(p: LeavePlan, r: Transit.Resolved, chosen: Map<Int, Int>, now: Long): Long =
    leaveAtFor(boarding(p, r, chosen, now).second, p.walkS)

internal fun lastLeave(p: LeavePlan, r: Transit.Resolved, chosen: Map<Int, Int>): Long = lastLeaveFor(boardsAt(p, r, chosen), p.walkS)

internal fun leaveNowDue(p: LeavePlan, r: Transit.Resolved, chosen: Map<Int, Int>, now: Long): Boolean =
    leaveNowFor(boarding(p, r, chosen, now).second, p.walkS, now)

// A trip's leave time, as every place says it: when to set off, and whether that has come. Null for a route that
// doesn't begin with a walk, which goes by its own time.
internal class LeaveTime(val at: Long, val now: Boolean)

internal fun leaveTime(trip: Transit.Itinerary, r: Transit.Resolved, chosen: Map<Int, Int>, now: Long, asked: Long = 0): LeaveTime? {
    val p = leavePlan(trip) ?: return null
    val at = boarding(p, r, chosen, now, asked).second
    return LeaveTime(leaveAtFor(at, p.walkS), leaveNowFor(at, p.walkS, now))
}
