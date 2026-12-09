package uk.noammm.kav.data

// The leave-now alert's time logic on plain values, with nothing Android in it, so the same code the app runs is
// the code plain JVM tests run. LeaveNow reads departures and preferences into these types, asks, and only posts
// notifications and sets alarms from what comes back. All times are epoch seconds.
object LeaveNowTimes {

    // One departure of a chosen trip at the alert's stop: its line's number, where the trip ends (how trains are
    // told apart), the timetable's time, and the server's live expected time (0 when the server has none). id: the
    // server's own name for a live bus, which is all a bus the timetable has no time for is known by.
    class Dep(val line: String, val endName: String, val aimed: Long, val expected: Long, val id: String = "")

    // What a departure is known by from one run to the next: its timetable time, which a delay does not move, or for a
    // live bus without one the server's name for it.
    fun key(dep: Dep): String = "${dep.line}|${dep.endName}|" + if (dep.aimed > 0) dep.aimed else dep.id

    // The time to count from: the live expected time when the server knows it, the timetable's otherwise. A
    // delayed bus moves the leave moment with it; an early one brings it forward.
    fun depAt(dep: Dep): Long = if (dep.expected > 0) dep.expected else dep.aimed

    // The minute it takes to get going, which the alert comes ahead of the walk by.
    const val READY = 60L

    // When to leave for a departure: its time minus the walk to the stop and the minute to get going.
    fun leaveAt(dep: Dep, walkMin: Int): Long = depAt(dep) - walkMin * 60L - READY

    // How far gone a leave moment may be and still alert, in seconds: the phone's alarm came a little late, or the
    // bus's time just moved a little earlier. A third of the walk, two minutes at most; later than that the walk no
    // longer makes the bus, and the alert goes to the one after it.
    fun late(walkMin: Int): Long = minOf(120L, walkMin * 20L)

    // The departure to aim at: the earliest chosen one that has not left yet, that was not alerted for already (told
    // holds it), that the alert is not kept quiet for (quietUntil reaches its timetable time, as in plan) and that the
    // walk can still make. With none of those given, the earliest chosen one that has not left.
    fun target(
        deps: List<Dep>, lines: Set<String>, towardNames: Set<String>, now: Long, walkMin: Int = 0, quietUntil: Long = 0,
        told: Collection<String> = emptySet(),
    ): Dep? {
        var best: Dep? = null
        for (d in deps) {
            val wanted = if (towardNames.isNotEmpty()) d.endName in towardNames else d.line in lines
            if (!wanted) continue
            if (depAt(d) <= now) continue
            if (key(d) in told) continue
            if (quietUntil >= (if (d.aimed > 0) d.aimed else leaveAt(d, walkMin))) continue
            if (walkMin > 0 && now >= leaveAt(d, walkMin) + late(walkMin)) continue
            if (best == null || depAt(d) < depAt(best)) best = d
        }
        return best
    }

    // One alert's run. alert: the departure to alert for now, when its leave moment has come. told: the departures
    // alerted for so far, newest last, with every one whose leave moment has come now: two due in the same minute are one
    // alert, the earlier one's. wakeAt: the next leave moment to wake for.
    class Turn(val alert: Dep?, val told: List<String>, val wakeAt: Long?)

    // How many departures an alert remembers having told of: more than its hours can hold of buses not yet gone.
    private const val REMEMBERED = 64

    // quietUntil: swiped away, the alert is quiet until then. told: the departures it already alerted for. Each is
    // remembered by itself, so a bus running late is still told of after one that was due later has been, and a bus
    // delayed after its alert is not told of a second time. until: when the alert's hours end; a departure to leave for
    // after them is not this alert's to tell of.
    fun turn(
        deps: List<Dep>, lines: Set<String>, towardNames: Set<String>, walkMin: Int, quietUntil: Long, told: List<String>,
        until: Long, now: Long,
    ): Turn {
        val all = ArrayList(told)
        var alert: Dep? = null
        for (round in 0..deps.size) {
            val dep = target(deps, lines, towardNames, now, walkMin, quietUntil, all) ?: break
            val leave = leaveAt(dep, walkMin)
            if (leave > until) break
            val plan = plan(listOf(State(0, leave, depAt(dep), dep.aimed, 0)), now)
            if (plan.fire.isEmpty()) return Turn(alert, all, plan.wakeAt)
            all.add(key(dep))
            if (alert == null) alert = dep
        }
        return Turn(alert, all.takeLast(REMEMBERED), null)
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
