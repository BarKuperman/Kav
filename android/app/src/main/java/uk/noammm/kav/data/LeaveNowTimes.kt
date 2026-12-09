package uk.noammm.kav.data

// The leave-now alert's time logic on plain values, with nothing Android in it, so the same code the app runs is
// the code plain JVM tests run. LeaveNow reads departures and preferences into these types, asks, and only posts
// notifications and sets alarms from what comes back. All times are epoch seconds.
object LeaveNowTimes {

    // One departure of a chosen trip at the alert's stop: its line's number, where the trip ends (how trains are
    // told apart), the timetable's time, and the server's live expected time (0 when the server has none).
    class Dep(val line: String, val endName: String, val aimed: Long, val expected: Long)

    // The time to count from: the live expected time when the server knows it, the timetable's otherwise. A
    // delayed bus moves the leave moment with it; an early one brings it forward.
    fun depAt(dep: Dep): Long = if (dep.expected > 0) dep.expected else dep.aimed

    // When to leave for a departure: its time minus the walk to the stop.
    fun leaveAt(dep: Dep, walkMin: Int): Long = depAt(dep) - walkMin * 60L

    // How far gone a leave moment may be and still alert, in seconds: the phone's alarm came a little late, or the
    // bus's time just moved a little earlier. A third of the walk, two minutes at most; later than that the walk no
    // longer makes the bus, and the alert goes to the one after it.
    fun late(walkMin: Int): Long = minOf(120L, walkMin * 20L)

    // The departure to aim at: the earliest chosen one that has not left yet, that was not alerted for already
    // (quietUntil reaches its timetable time, as in plan) and that the walk can still make. With no walk and no quiet
    // given, the earliest chosen one that has not left.
    fun target(deps: List<Dep>, lines: Set<String>, towardNames: Set<String>, now: Long, walkMin: Int = 0, quietUntil: Long = 0): Dep? {
        var best: Dep? = null
        for (d in deps) {
            val wanted = if (towardNames.isNotEmpty()) d.endName in towardNames else d.line in lines
            if (!wanted) continue
            if (depAt(d) <= now) continue
            if (quietUntil >= (if (d.aimed > 0) d.aimed else leaveAt(d, walkMin))) continue
            if (walkMin > 0 && now >= leaveAt(d, walkMin) + late(walkMin)) continue
            if (best == null || depAt(d) < depAt(best)) best = d
        }
        return best
    }

    // One alert's run. alert: the departure to alert for now, when its leave moment has come. quietUntil: what its
    // quiet becomes, which covers every departure whose leave moment has come: two due in the same minute are one
    // alert, the earlier one's. wakeAt: the next leave moment to wake for.
    class Turn(val alert: Dep?, val quietUntil: Long, val wakeAt: Long?)

    // until: when the alert's hours end. A departure to leave for after them is not this alert's to tell of.
    fun turn(deps: List<Dep>, lines: Set<String>, towardNames: Set<String>, walkMin: Int, quietUntil: Long, until: Long, now: Long): Turn {
        var quiet = quietUntil
        var alert: Dep? = null
        for (round in 0..deps.size) {
            val dep = target(deps, lines, towardNames, now, walkMin, quiet) ?: break
            val leave = leaveAt(dep, walkMin)
            if (leave > until) break
            val plan = plan(listOf(State(0, leave, depAt(dep), dep.aimed, quiet)), now)
            if (plan.fire.isEmpty()) return Turn(alert, quiet, plan.wakeAt)
            // Quiet against this bus's timetable time, so a rerun, a boot or an update does not alert for it twice,
            // and neither does a delay that pushes its live time past the moment the quiet was kept to.
            quiet = maxOf(depAt(dep), dep.aimed)
            if (alert == null) alert = dep
        }
        return Turn(alert, quiet, null)
    }

    // One alert as the planner sees it: the leave moment, departure and the departure's timetable time of its
    // current target, and until when it asked to stay quiet. Quiet is kept against the timetable time, which a
    // delay does not move, so a bus delayed after its alert does not alert a second time; the live time moves.
    class State(val id: Long, val leaveAt: Long, val depAt: Long, val aimed: Long, val quietUntil: Long)

    // What to do this run: which alerts fire now, and when to wake next.
    class Plan(val fire: List<Long>, val wakeAt: Long?)

    // An inexact alarm may be held back by up to three quarters of the time until it, so a wake far off is aimed
    // at in steps (the same rule as nextWake for line alerts): each step comes in time however late it runs.
    fun approach(at: Long, now: Long): Long = if (at - now <= 120) at else now + (at - now) * 4 / 7

    // Fires an alert whose leave moment has come and whose bus has not left, unless it already fired for this
    // departure (quietUntil reaches its timetable time). Alerts still ahead wake the alarm at their leave moment.
    fun plan(states: List<State>, now: Long): Plan {
        val fire = mutableListOf<Long>()
        var wakeAt = Long.MAX_VALUE
        for (s in states) {
            // A live departure with no timetable time of its own has nothing stable to keep quiet against, so it
            // quiets until its live time passes, as before.
            val quieted = s.quietUntil >= (if (s.aimed > 0) s.aimed else s.leaveAt)
            when {
                s.leaveAt <= now && now < s.depAt -> if (!quieted) fire.add(s.id)
                s.leaveAt > now -> if (!quieted && s.leaveAt < wakeAt) wakeAt = s.leaveAt
            }
            // Already alerted (or swiped) for this departure: wake when it leaves, so the next departure in the
            // same window gets its own alert rather than waiting for tomorrow's window.
            if (quieted && s.depAt > now && s.depAt < wakeAt) wakeAt = s.depAt
        }
        return Plan(fire, if (wakeAt == Long.MAX_VALUE) null else wakeAt)
    }
}
