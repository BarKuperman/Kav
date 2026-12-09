package uk.noammm.kav.data

// The last-bus warning's time logic on plain values, with nothing Android in it, so the same code the app runs is
// the code plain JVM tests run. LastBus reads the timetable and preferences into these types, asks, and only
// posts notifications and sets alarms from what comes back. All times are epoch seconds.
object LastRide {

    // One scheduled departure of one trip at the alert's stop: its line's number, the name of where the trip ends
    // (how trains are told apart), the days it runs as a bitmask of Sunday=0..Saturday=6, and its departure in
    // seconds since the service day's base. Trips after midnight keep their starting day's bit and count past
    // 24*3600, so a 1:20am bus still belongs to the day it started on.
    class Row(val line: String, val endName: String, val daysMask: Int, val depSecs: Long)

    // The day's last departure of the chosen lines at the stop, which leaves depSecs after the day's base, or null when
    // none runs that day.
    // Trains have no line numbers, so for them the choice is which ends the trip reaches.
    fun lastRow(rows: List<Row>, lines: Set<String>, towardNames: Set<String>, day: Int): Row? {
        val bit = 1 shl day
        var last: Row? = null
        for (r in rows) {
            val wanted = if (towardNames.isNotEmpty()) r.endName in towardNames else r.line in lines
            if (!wanted || r.daysMask and bit == 0) continue
            if (last == null || r.depSecs > last.depSecs) last = r
        }
        return last
    }

    // One alert as the planner sees it: when its next last bus leaves, how far before it to warn, and until when it
    // asked to stay quiet (a swipe-away, or the stretch after it already fired).
    class State(val id: Long, val lastAt: Long, val warnMin: Int, val quietUntil: Long)

    // What to do this run: which alerts fire now, and when to wake next.
    class Plan(val fire: List<Long>, val wakeAt: Long?)

    // Fires an alert whose warning time has come within the grace window (a late phone still gets its warning), but
    // never one already quieted for this bus: quietUntil covers its warning time, so a rerun, a boot or an app
    // update on the same day does not warn twice for the same last bus, while next day's warning time is past
    // quietUntil and fires again. Alerts still ahead wake the alarm at their warning time; a quieted one does not.
    fun plan(states: List<State>, now: Long, graceSecs: Long): Plan {
        val fire = mutableListOf<Long>()
        var wakeAt = Long.MAX_VALUE
        for (s in states) {
            val at = s.lastAt - s.warnMin * 60L
            val quieted = s.quietUntil >= at
            when {
                at <= now && now <= s.lastAt + graceSecs -> if (!quieted) fire.add(s.id)
                at > now -> if (!quieted && at < wakeAt) wakeAt = at
            }
        }
        return Plan(fire, if (wakeAt == Long.MAX_VALUE) null else wakeAt)
    }

    // An inexact alarm may be held back by up to three quarters of the time until it, so a wake far off is aimed at
    // in steps (the same rule as nextWake for line alerts): each step comes in time however late it runs.
    fun approach(at: Long, now: Long): Long = if (at - now <= 120) at else now + (at - now) * 4 / 7

    // An alert that also says when to leave for the last ride warns first only when the warning comes well before that:
    // with a walk nearly as long as the warning's lead, the minute to get going counted (LeaveNowTimes.READY), the two
    // would come one on top of the other, so only the time to leave is said.
    const val WARN_APART_MIN = 5
    fun warnsFirst(leaveNow: Boolean, walkMin: Int, warnMin: Int): Boolean = !leaveNow || walkMin + 1 + WARN_APART_MIN <= warnMin

    // Saying when to leave for a last ride, it is watched from this long before the walk's length before it, the
    // server asked for its live time, to this long after its timetable time, for one that runs late.
    const val WATCH_AHEAD = 30 * 60L
    const val WATCH_LATE = 30 * 60L

    // The last ride being watched now, of an alert's candidate last departures in order, or null between them.
    fun watched(lastAts: List<Long>, walkMin: Int, now: Long): Long? =
        lastAts.firstOrNull { now >= it - walkMin * 60L - WATCH_AHEAD && now <= it + WATCH_LATE }

    // When the next one starts being watched, after now.
    fun nextWatch(lastAts: List<Long>, walkMin: Int, now: Long): Long? =
        lastAts.map { it - walkMin * 60L - WATCH_AHEAD }.filter { it > now }.minOrNull()

    // Which of an alert's candidate last departures (yesterday's first, then today's and the days after, in order)
    // the planner should look at: the first whose grace has not run out and that is not already quieted. After
    // midnight yesterday's last bus can still be ahead, and one already warned for gives way to the next day's.
    fun pick(lastAts: List<Long>, warnMin: Int, quietUntil: Long, now: Long, graceSecs: Long): Long? =
        lastAts.firstOrNull { now <= it + graceSecs && quietUntil < it - warnMin * 60L }

    // One live arrival the server expects: its line's number, where the trip ends (how trains are told apart),
    // and when.
    class Live(val line: String, val endName: String, val expected: Long)

    // The live arrival that is the last scheduled bus: a chosen line (or, for trains, a chosen end), and close
    // enough to the timetable's time that it is that bus and not an earlier one running late or an extra the
    // timetable never had. Null means the server has no live time for the last bus and the warning says the
    // timetable's time, marked as such.
    fun liveLast(live: List<Live>, lines: Set<String>, towardNames: Set<String>, lastAt: Long, toleranceSecs: Long): Long? {
        var best: Long? = null
        for (l in live) {
            val wanted = if (towardNames.isNotEmpty()) l.endName in towardNames else l.line in lines
            if (!wanted) continue
            val gap = kotlin.math.abs(l.expected - lastAt)
            if (gap > toleranceSecs) continue
            if (best == null || gap < kotlin.math.abs(best - lastAt)) best = l.expected
        }
        return best
    }

    // Whether a warning still has a ride to warn of: its timetable time is ahead, or the live time the server has for
    // it is. Past both, as for an alert made just after the day's last ride or a phone that held the wake back until
    // then, nothing is said.
    fun ahead(lastAt: Long, live: Long?, now: Long): Boolean = now <= lastAt || live != null && now <= live
}
