// Deterministic checks for the last-bus warning's time logic (app/src/main/java/uk/noammm/kav/data/LastRide.kt).
// Plain JVM, no Android, no test framework. To run, from the repository root, with a Kotlin/JVM compiler
// (kotlinc, or kotlin-compiler-embeddable.jar from Maven Central):
//
//   kotlinc -d /tmp/last-ride-check \
//     android/app/src/main/java/uk/noammm/kav/data/LastRide.kt android/checks/LastRideCheck.kt
//   java -cp /tmp/last-ride-check LastRideCheckKt
//
// Prints "PASS: N checks" or throws at the first failure.
import uk.noammm.kav.data.LastRide
import uk.noammm.kav.data.LastRide.Live
import uk.noammm.kav.data.LastRide.Row
import uk.noammm.kav.data.LastRide.State

// Plain JVM tests for the last-bus warning's time logic. Run: compile with LastRide.kt, run main.
var checks = 0
fun check(name: String, cond: Boolean) {
    checks++
    if (!cond) throw AssertionError("FAILED: $name")
}

fun main() {
    val base = 1_700_000_000L // any service-day base, epoch seconds
    val mon = 1
    val tue = 2

    // lastRow: picks the latest of the chosen lines, that day only.
    val rows = listOf(
        Row("10", "צפון", mask(mon, tue), 22 * 3600L),
        Row("20", "דרום", mask(mon, tue), 23 * 3600L + 1800),
        Row("30", "מזרח", mask(tue), 21 * 3600L),
    )
    check("latest of chosen lines", LastRide.lastRow(rows, setOf("10", "20"), emptySet(), mon)?.depSecs == 23 * 3600L + 1800)
    check("single line", LastRide.lastRow(rows, setOf("10"), emptySet(), mon)?.depSecs == 22 * 3600L)
    check("line not running that day", LastRide.lastRow(rows, setOf("30"), emptySet(), mon) == null)
    check("line running that day", LastRide.lastRow(rows, setOf("30"), emptySet(), tue)?.depSecs == 21 * 3600L)
    check("no chosen lines", LastRide.lastRow(rows, setOf("99"), emptySet(), mon) == null)

    // Trains: the choice is where the trip ends, and line numbers are ignored.
    val trains = listOf(
        Row("", "נהריה", mask(mon), 22 * 3600L),
        Row("", "באר שבע", mask(mon), 23 * 3600L),
    )
    check("toward picks by end", LastRide.lastRow(trains, setOf("10"), setOf("באר שבע"), mon)?.depSecs == 23 * 3600L)
    check("toward empty end", LastRide.lastRow(trains, emptySet(), setOf("חיפה"), mon) == null)

    // After midnight: a 1:20am trip belongs to the day it started on, never to the next calendar day.
    val late = listOf(Row("10", "צפון", mask(mon), 25 * 3600L + 1200))
    check("after midnight on its service day", LastRide.lastRow(late, setOf("10"), emptySet(), mon)?.depSecs == 25 * 3600L + 1200)
    check("after midnight not on the next day", LastRide.lastRow(late, setOf("10"), emptySet(), tue) == null)

    // plan: fires at the warning time, through the grace window, not before and not after.
    val lastAt = base + 23 * 3600L + 1800
    val warnAt = lastAt - 20 * 60
    val grace = 600L
    fun st(quiet: Long = 0, warnMin: Int = 20, at: Long = lastAt) = State(7, at, warnMin, quiet)
    check("fires at warning time", LastRide.plan(listOf(st()), warnAt, grace).fire == listOf(7L))
    check("fires within grace for a late phone", LastRide.plan(listOf(st()), warnAt + 300, grace).fire == listOf(7L))
    check("fires until grace after departure", LastRide.plan(listOf(st()), lastAt + grace, grace).fire == listOf(7L))
    check("not after grace", LastRide.plan(listOf(st()), lastAt + grace + 1, grace).fire.isEmpty())
    check("wake before warning time", LastRide.plan(listOf(st()), warnAt - 60, grace).wakeAt == warnAt)
    check("no fire before warning time", LastRide.plan(listOf(st()), warnAt - 60, grace).fire.isEmpty())

    // A swipe-away (or having already fired) quiets the same bus: no second warning, no further wake for it.
    check("quieted bus does not refire", LastRide.plan(listOf(st(quiet = warnAt)), warnAt + 120, grace).fire.isEmpty())
    check("quieted at departure does not refire in grace", LastRide.plan(listOf(st(quiet = lastAt)), lastAt + grace, grace).fire.isEmpty())
    check("quieted pending alert sets no wake", LastRide.plan(listOf(st(quiet = warnAt)), warnAt - 60, grace).wakeAt == null)

    // Next day's bus: its warning time is past yesterday's quiet, so it fires again.
    val nextAt = lastAt + 24 * 3600
    check("fires again next day", LastRide.plan(listOf(st(quiet = lastAt + grace, at = nextAt)), nextAt - 20 * 60, grace).fire == listOf(7L))

    // The warning lead is the alert's own choice.
    check("chosen lead 45m", LastRide.plan(listOf(st(warnMin = 45)), lastAt - 45 * 60, grace).fire == listOf(7L))
    check("late phone still fires with chosen lead", LastRide.plan(listOf(st(warnMin = 45)), lastAt - 20 * 60, grace).fire == listOf(7L))
    check("before a 45m lead only a wake", LastRide.plan(listOf(st(warnMin = 45)), lastAt - 46 * 60, grace).let { it.fire.isEmpty() && it.wakeAt == lastAt - 45 * 60 })

    // Several alerts: the wake is the nearest warning time.
    val early = State(1, lastAt - 3600, 20, 0)
    check("wake is nearest of many", LastRide.plan(listOf(st(), early), lastAt - 6000, grace).wakeAt == lastAt - 3600 - 20 * 60)

    // liveLast: the live arrival that is the last bus, and only that one.
    val live = listOf(
        Live("10", "צפון", lastAt - 40 * 60),   // an earlier bus, too far off to be the last one
        Live("20", "דרום", lastAt + 5 * 60),    // the last bus, 5 minutes late
        Live("30", "מזרח", lastAt),             // a line the rider did not choose
    )
    check("live match is the last bus", LastRide.liveLast(live, setOf("20"), emptySet(), lastAt, 30 * 60) == lastAt + 5 * 60)
    check("stale live ignored, timetable kept", LastRide.liveLast(live, setOf("10"), emptySet(), lastAt, 30 * 60) == null)
    check("other lines ignored", LastRide.liveLast(live, setOf("99"), emptySet(), lastAt, 30 * 60) == null)
    check("trains match their end", LastRide.liveLast(live, emptySet(), setOf("דרום"), lastAt, 30 * 60) == lastAt + 5 * 60)
    check("trains ignore other ends", LastRide.liveLast(live, emptySet(), setOf("נהריה"), lastAt, 30 * 60) == null)
    val two = listOf(Live("20", "דרום", lastAt + 25 * 60), Live("20", "דרום", lastAt + 2 * 60))
    check("closest live time wins", LastRide.liveLast(two, setOf("20"), emptySet(), lastAt, 30 * 60) == lastAt + 2 * 60)

    // ahead: after the ride's timetable time a warning is said only while its live time is still to come.
    check("before its time, with no live time", LastRide.ahead(lastAt, null, lastAt - 60))
    check("at its time", LastRide.ahead(lastAt, null, lastAt))
    check("an alert made nine minutes after it: nothing to say", !LastRide.ahead(lastAt, null, lastAt + 9 * 60))
    check("running late and still to come", LastRide.ahead(lastAt, lastAt + 12 * 60, lastAt + 9 * 60))
    check("its live time gone by too", !LastRide.ahead(lastAt, lastAt + 5 * 60, lastAt + 9 * 60))
    check("before its time it is said as before, whatever the live time", LastRide.ahead(lastAt, lastAt - 4 * 60, lastAt - 2 * 60))

    // approach: a wake far off is aimed at in steps (4/7 of the way), a near one exactly.
    check("near wake is exact", LastRide.approach(base + 100, base) == base + 100)
    check("far wake is a step", LastRide.approach(base + 7000, base) == base + 4000)

    // pick: yesterday's last bus counts after midnight while its grace runs, then today's.
    val yest = base - 3600L // 1h ago (a 00:xx departure seen at 01:xx)
    val tod = base + 23 * 3600L
    check("yesterday's still ahead is picked", LastRide.pick(listOf(yest + 7200, tod), 20, 0, base, grace) == yest + 7200)
    check("yesterday's past grace gives way to today's", LastRide.pick(listOf(yest, tod), 20, 0, base, grace) == tod)
    check("yesterday's quieted gives way to today's", LastRide.pick(listOf(yest + 600, tod), 20, yest + 600, base, grace) == tod)
    check("nothing left", LastRide.pick(listOf(yest), 20, 0, base, grace) == null)

    // warnsFirst: an alert that also says when to leave warns first only when the warning comes well before that.
    check("no time to leave asked: it warns", LastRide.warnsFirst(false, 45, 10))
    check("the warning five minutes before the time to leave, or more: both", LastRide.warnsFirst(true, 7, 20) && LastRide.warnsFirst(true, 14, 20))
    check("the warning under five minutes before the time to leave: the time to leave alone", !LastRide.warnsFirst(true, 15, 20) && !LastRide.warnsFirst(true, 8, 10))
    check("a walk as long as the lead: the time to leave alone", !LastRide.warnsFirst(true, 20, 20))
    check("a walk longer than the lead: the time to leave alone", !LastRide.warnsFirst(true, 30, 20))

    // Once the time to leave for a last ride has come, its warning is quieted as after it fired: the next day's is
    // picked and waked for, and this one is not said late.
    val gone = base + 600L
    val next = gone + 86400L
    check("the ride whose time to leave came is passed over", LastRide.pick(listOf(gone, next), 20, gone + grace, base, grace) == next)
    check("and the wake is the next day's warning", LastRide.plan(listOf(LastRide.State(1, next, 20, gone + grace)), base, grace).let { it.fire.isEmpty() && it.wakeAt == next - 1200 })

    // watched, nextWatch: a last ride is watched from half an hour before the walk's length before it to half an hour
    // after its timetable time, and between two the next watch is waited for.
    val rides = listOf(base + 10 * 3600L, base + 34 * 3600L)
    val walk = 10
    val from = rides[0] - walk * 60L - LastRide.WATCH_AHEAD
    check("not watched before its time", LastRide.watched(rides, walk, from - 1) == null)
    check("watched from half an hour before the leave moment", LastRide.watched(rides, walk, from) == rides[0])
    check("watched while it runs late", LastRide.watched(rides, walk, rides[0] + LastRide.WATCH_LATE) == rides[0])
    check("not watched once it is long gone", LastRide.watched(rides, walk, rides[0] + LastRide.WATCH_LATE + 1) == null)
    check("the next day's is watched in its turn", LastRide.watched(rides, walk, rides[1] - 60) == rides[1])
    check("the next watch is the first still ahead", LastRide.nextWatch(rides, walk, base) == from)
    check("during one, the next is the next day's", LastRide.nextWatch(rides, walk, rides[0]) == rides[1] - walk * 60L - LastRide.WATCH_AHEAD)
    check("none left to watch", LastRide.nextWatch(rides, walk, rides[1]) == null)
    check("no rides, nothing to watch", LastRide.watched(emptyList(), walk, base) == null && LastRide.nextWatch(emptyList(), walk, base) == null)
    // A last ride after midnight (00:40, kept on the day it started) is watched on from before midnight.
    val late0040 = listOf(base + 24 * 3600L + 40 * 60L)
    check("a ride after midnight is watched before it", LastRide.watched(late0040, 15, base + 24 * 3600L + 5 * 60L) == late0040[0])

    println("PASS: $checks checks")
}

fun mask(vararg days: Int): Int = days.fold(0) { m, d -> m or (1 shl d) }
