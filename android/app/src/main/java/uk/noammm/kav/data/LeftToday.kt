package uk.noammm.kav.data

import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap

// "How many are left today": the timetable's count of a ride's line leaving its boarding stop from the ride's own
// departure to the end of its service day, shown as a small circle on the line's number in a plan's results. A
// plan's answer lists only the next few departures, so the count comes from the timetable on the phone, the same
// data the last-bus warnings read (LastBus, LastRide).
object LeftToday {
    private val zone = ZoneId.of("Asia/Jerusalem")
    // A trip after midnight keeps its starting day's bit (LastRide), so the service day turns at 1am, as the
    // departures row's day does (Results' NIGHT_BREAK_HOUR).
    private const val NIGHT_BREAK_HOUR = 1L

    private data class Key(val code: Int, val toward: Int, val type: Int, val number: String, val dep: Long)
    // ConcurrentHashMap takes no nulls: a stop the timetable can't count is cached as -1.
    private val cache = ConcurrentHashMap<Key, Int>()

    // The count, the ride itself included; null when the timetable on the phone can't give it (no timetable
    // downloaded, a stop or a line it doesn't know, or no row for the ride itself, as with a live-only extra) so
    // nothing shows rather than a wrong number.
    fun count(net: Net?, ride: Transit.Leg, r: Transit.Resolved): Int? {
        if (net == null || ride.kind != Transit.LegKind.RIDE || ride.dep <= 0) return null
        val from = r.stop(ride.fromStop)?.ministryCode()?.takeIf { it > 0 } ?: return null
        val toward = r.stop(ride.toStop)?.ministryCode() ?: -1
        val line = r.line(ride.lineId) ?: return null
        val number = line.number.trim()
        if (number.isEmpty()) return null
        val type = r.routeType(line.agencyId)
        val key = Key(from, toward, type, number, ride.dep)
        cache[key]?.let { return if (it >= 0) it else null }
        val n = read(net, from, toward, type, number, ride.dep)
        if (cache.size > 512) cache.clear()
        cache[key] = n ?: -1
        return n
    }

    // Called off the main thread: a busy stop can have thousands of timetable rows.
    private fun read(net: Net, from: Int, toward: Int, type: Int, number: String, dep: Long): Int? {
        val day = Instant.ofEpochSecond(dep).atZone(zone).minusHours(NIGHT_BREAK_HOUR).toLocalDate()
        val dow = day.dayOfWeek.value % 7
        val base = Schedules.base(day)
        var rows = 0
        var left = 0
        for (s in net.code.indices) {
            if (net.code[s] != from) continue
            for (i in net.dStart[s] until net.dStart[s + 1]) {
                val st = net.dConn[i]
                val trip = net.tripOf(st)
                val route = net.tripRoute[trip]
                if (net.rType[route] != type || net.rShort[route] != number) continue
                // Only trips going the ride's way: those that reach its alighting stop after boarding. Without a
                // known alighting stop (an extension's), any of the line's trips at the stop count.
                if (toward > 0 && (st + 1 until net.tripStart[trip + 1]).none { net.code[net.stStop[it]] == toward }) continue
                if (!net.runsOn(trip, dow)) continue
                rows++
                if (base + net.stDep[st] >= dep) left++
            }
        }
        // The ride's own row missing: a service the timetable doesn't have, so a count would read wrong.
        return if (rows == 0 || left == 0) null else left
    }
}
