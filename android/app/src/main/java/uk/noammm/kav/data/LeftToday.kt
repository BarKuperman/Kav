package uk.noammm.kav.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap

// "How many are left today": how many more times the lines that can take a ride leave its boarding stop for its
// alighting stop, from the ride's own departure until their day ends. A route's card says so when few are left
// (ui/Results). A plan's answer lists only the next few departures, so the count comes from the timetable on the
// phone, the same data the last-bus warnings read (LastBus, LastRide).
object LeftToday {
    private val zone = ZoneId.of("Asia/Jerusalem")
    // Where a line's day ends: the hour the fewest trips set out in. The timetable writes a trip that sets out after
    // midnight under the new date, and one that set out before it past 24:00 under the old one, so a night's
    // departures come from both dates.
    private const val DAY_END_S = 4 * 3600L
    // A line that leaves again this soon after the day's end runs through the night: its day has no last departure.
    private const val THROUGH_S = 2 * 3600L
    // How far the timetable's row may be from the plan's time and still be the ride's own.
    private const val OWN_S = 60L
    // The count a card speaks of: this departure and at most two more, where missing one starts to matter.
    const val FEW = 3

    // One line that can take the ride: its kind and number, and the codes of the stops it is boarded and left at.
    data class Line(val type: Int, val number: String, val from: Int, val toward: Int)

    private data class Key(val lines: List<Line>, val dep: Long)
    // ConcurrentHashMap takes no nulls: a ride the timetable can't count is cached as -1.
    private val cache = ConcurrentHashMap<Key, Int>()
    @Volatile private var cachedFor: Net? = null

    // Every line that can take the ride, each from its own stops; null when one of them isn't the timetable's (an
    // extension's stop or line, a train, which has no number), since a count without it would read too low.
    fun lines(ride: Transit.Leg, r: Transit.Resolved): List<Line>? {
        fun line(lineId: Int, from: Int, toward: Int): Line? {
            val info = r.line(lineId) ?: return null
            val number = info.number.trim().ifEmpty { return null }
            val a = r.stop(from)?.ministryCode()?.takeIf { it > 0 } ?: return null
            val b = r.stop(toward)?.ministryCode()?.takeIf { it > 0 } ?: return null
            return Line(r.routeType(info.agencyId), number, a, b)
        }
        if (ride.kind != Transit.LegKind.RIDE) return null
        val out = ArrayList<Line>()
        for (o in ride.options) out.add(line(o.lineId, o.fromStop, o.toStop) ?: return null)
        for (id in ride.alternativeLineIds) out.add(line(id, ride.fromStop, ride.toStop) ?: return null)
        return out.distinct()
    }

    // The ride's departure as the timetable has it: a live time moves the ride's own, and the count starts from its row.
    fun timetabled(ride: Transit.Leg): Long =
        ride.nextDeps.firstOrNull { it.tripId == ride.tripId }?.staticUtc?.takeIf { it > 0 } ?: ride.dep

    // The count, the ride itself included; null when the timetable on the phone can't give it, so nothing shows rather
    // than a wrong number. covered: whether that timetable was made for a date (count below).
    fun count(net: Net?, covered: (LocalDate) -> Boolean, ride: Transit.Leg, r: Transit.Resolved): Int? {
        if (net == null) return null
        val key = Key(lines(ride, r) ?: return null, timetabled(ride).takeIf { it > 0 } ?: return null)
        if (cachedFor !== net) { cache.clear(); cachedFor = net }
        cache[key]?.let { return it.takeIf { n -> n >= 0 } }
        val n = count(net, covered, key.lines, key.dep)
        if (cache.size > 512) cache.clear()
        cache[key] = n ?: -1
        return n
    }

    // The count when it was made before, without reading the timetable: what a card shows at once.
    fun known(ride: Transit.Leg, r: Transit.Resolved): Int? =
        lines(ride, r)?.let { cache[Key(it, timetabled(ride))] }?.takeIf { it >= 0 }

    // Called off the main thread: a busy stop can have thousands of timetable rows. dep is the timetable's time.
    // The timetable's days are weekdays only, each standing for one date of the week it was made for, so a date
    // outside that week (an old copy, a plan for a later week) would be counted by another date's trips, a holiday's
    // as a plain day's: covered says which dates are the timetable's own.
    internal fun count(net: Net, covered: (LocalDate) -> Boolean, lines: List<Line>, dep: Long): Int? {
        val day = Instant.ofEpochSecond(dep).atZone(zone).minusHours(DAY_END_S / 3600).toLocalDate()
        val next = day.plusDays(1)
        if (lines.isEmpty() || !covered(day) || !covered(next)) return null
        val froms = lines.mapTo(HashSet()) { it.from }
        val days = listOf(day, next).map { Schedules.base(it) to it.dayOfWeek.value % 7 }
        val times = ArrayList<Long>()
        for (s in net.code.indices) {
            if (net.code[s] !in froms) continue
            for (i in net.dStart[s] until net.dStart[s + 1]) {
                val st = net.dConn[i]
                val trip = net.tripOf(st)
                val route = net.tripRoute[trip]
                // Only trips going the ride's way: those that reach the alighting stop after boarding, and let riders off there.
                val takes = lines.any { l ->
                    l.from == net.code[s] && l.type == net.rType[route] && l.number == net.rShort[route] &&
                        (st + 1 until net.tripStart[trip + 1]).any { net.code[net.stStop[it]] == l.toward && net.letsOff(it) }
                }
                if (!takes) continue
                for ((base, dow) in days) if (net.runsOn(trip, dow)) times.add(base + net.stDep[st])
            }
        }
        // The ride's own row missing: the plan was made from another timetable than the phone's, and a count from
        // this one would read wrong.
        val own = times.minByOrNull { kotlin.math.abs(it - dep) }?.takeIf { kotlin.math.abs(it - dep) <= OWN_S } ?: return null
        val end = Schedules.base(next) + DAY_END_S
        val last = times.filter { it < end }.maxOrNull() ?: return null
        val after = times.filter { it >= end }.minOrNull()
        if (after != null && after - last <= THROUGH_S) return null
        return times.count { it in own until end }
    }
}
