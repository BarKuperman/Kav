package uk.noammm.kav

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.runBlocking
import uk.noammm.kav.data.KavLive
import uk.noammm.kav.data.LastRide
import uk.noammm.kav.data.LeaveNowTimes
import uk.noammm.kav.data.LineAlert
import uk.noammm.kav.data.Net
import uk.noammm.kav.data.Schedules
import uk.noammm.kav.data.shownName
import uk.noammm.kav.data.stopOfKey
import uk.noammm.kav.ui.Shown
import uk.noammm.kav.ui.T
import uk.noammm.kav.ui.clockFormat
import java.time.Instant
import java.time.ZoneId
import java.util.Date
import kotlin.math.abs

// The phone's alarm, a restart, an update or a new clock: the leave-now alerts brought up to date and the next wake
// set, off the main thread.
class LeaveNowReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val done = goAsync()
        Thread {
            try {
                if (intent.action == LeaveNow.ACT_QUIET) LeaveNow.quiet(
                    ctx, intent.getLongExtra(LeaveNow.EXTRA_ID, 0), intent.getLongExtra(LeaveNow.EXTRA_UNTIL, 0),
                    intent.getLongExtra(LeaveNow.EXTRA_SHOWN, 0),
                )
                LeaveNow.run(ctx.applicationContext)
            } finally {
                done.finish()
            }
        }.start()
    }
}

// Leave-now alerts: between the times and on the days a rider chose, one alert the walk's length and a minute before
// each chosen bus or train leaves their stop: leave now and you catch it. A delayed bus moves the moment with it, from
// the server's live times; with no live time the timetable's, marked as such. Each departure alerts once, and one the
// walk can no longer make is passed over for the next. The wake is set to the minute when the rider lets Kav set such
// alarms, as the line alerts' is; otherwise a sleeping phone may hold it back a few minutes. The time logic itself,
// which departure to aim at, when to fire and when to stay quiet, lives in data/LeaveNowTimes on plain values, tested
// without a phone. An alert before the day's last ride that asks for it gets the same for that one ride.
object LeaveNow {
    const val ACT_WAKE = "uk.noammm.kav.LEAVE_NOW"
    const val ACT_QUIET = "uk.noammm.kav.LEAVE_NOW_QUIET"
    const val EXTRA_ID = "alert"
    const val EXTRA_UNTIL = "until"
    const val EXTRA_SHOWN = "shown"
    // The stop a tapped alert opens on the Stations tab.
    const val EXTRA_STOP = "uk.noammm.kav.STOP"
    private const val CHANNEL = "leave-now"
    private const val TAG = "leave-now"

    // After the alerts change, and when Kav opens (a force stop drops its alarms).
    fun reschedule(ctx: Context) {
        val app = ctx.applicationContext
        Thread { run(app) }.start()
    }

    // Swiped away while it shows: quiet for the rest of its hours, as a line alert is. Android sends the same when the
    // notification times out as its bus leaves (shown), which must not quiet the buses after it.
    fun quiet(ctx: Context, id: Long, until: Long, shown: Long) {
        if (System.currentTimeMillis() / 1000 < shown) Prefs.quietAlert(ctx, id, until)
    }

    // The departures an alert is for that its stop still has ahead, as the stop's own board has them: the timetable's
    // of yesterday's, today's and tomorrow's service, each at its live time once the server has it under way, and
    // what the server has due that the timetable can't place. For trains to stations the rider picked on the way, only
    // those that stop at one. board: null when the server couldn't be asked, and then the timetable alone.
    internal fun departures(net: Net?, a: LineAlert, board: KavLive.Board?, now: Long): List<LeaveNowTimes.Dep> {
        val out = ArrayList<LeaveNowTimes.Dep>()
        val stop = net?.stopOfKey(a.stop) ?: -1
        val live = if (net != null && stop >= 0 && board != null) KavLive.boardTimes(net, stop, board, now) else emptyList()
        val midnight = now - KavLive.secondOfDay(now)
        val placed = HashSet<KavLive.BoardTime>()
        if (net != null && stop >= 0) {
            val picked = a.picked.mapTo(HashSet()) { it.name }
            val today = Instant.ofEpochSecond(now).atZone(ZoneId.of("Asia/Jerusalem")).toLocalDate()
            // Yesterday's service too: after midnight its last trips can still be ahead.
            for (offset in -1L..1L) {
                val day = today.plusDays(offset)
                val base = Schedules.base(day)
                val dow = day.dayOfWeek.value % 7
                for (i in net.dStart[stop] until net.dStart[stop + 1]) {
                    val st = net.dConn[i]
                    val trip = net.tripOf(st)
                    if (!net.runsOn(trip, dow)) continue
                    val at = base + net.stDep[st]
                    if (at <= now - 3600) continue
                    if (picked.isNotEmpty() && !KavLive.reaches(net, st, "", picked)) continue
                    val route = net.tripRoute[trip]
                    // The live time of this very trip: the board's row for it, or for its twin that runs on other days.
                    val rt = live.firstOrNull { it.trip >= 0 && net.tripRoute[it.trip] == route && abs(midnight + it.static - at) <= 60 }
                    if (rt != null) placed.add(rt)
                    out.add(LeaveNowTimes.Dep(net.rShort[route], net.name[net.tripLast(trip)], at, rt?.due?.expected ?: 0L))
                }
            }
        }
        for (t in live) {
            if (t in placed) continue
            val line = board?.lines?.get(t.due.route)
            val wanted = if (a.toward.isNotEmpty()) LineAlerts.forTrain(net, a, t.due, line, now) else t.due.number in a.lines
            if (wanted) out.add(LeaveNowTimes.Dep(t.due.number, line?.to.orEmpty(), if (t.trip >= 0) midnight + t.static else 0L, t.due.expected, t.due.key))
        }
        return out
    }

    // A last ride among its stop's departures: the stop's own row for it, which has its live time once the server does,
    // or the timetable's time where the stop's board has no such row.
    internal fun rideOf(all: List<LeaveNowTimes.Dep>, ride: LeaveNowTimes.Dep): List<LeaveNowTimes.Dep> =
        all.filter { it.aimed == ride.aimed && it.line == ride.line && it.endName == ride.endName }.ifEmpty { listOf(ride) }

    @Synchronized fun run(ctx: Context) {
        T.lang = Prefs.lang(ctx)
        Shown.twelveHour = Prefs.twelveHour(ctx)
        val now = System.currentTimeMillis() / 1000
        val nm = NotificationManagerCompat.from(ctx)
        // With notifications off, nothing to wake for: Kav sets the alarm again when it's let post them.
        if (!nm.areNotificationsEnabled() || nm.getNotificationChannel(CHANNEL)?.importance == NotificationManagerCompat.IMPORTANCE_NONE) {
            schedule(ctx, null)
            return
        }
        val alerts = Prefs.lineAlerts(ctx).filter { it.kind == LineAlert.Kind.LEAVE || it.kind == LineAlert.Kind.LAST && it.leaveNow }
        // A last ride's time is the timetable's to tell, so with an alert for one it is read whatever the hour.
        val lasts = alerts.filter { it.kind == LineAlert.Kind.LAST }
        var net = if (lasts.isEmpty()) null else Loaded.net ?: runBlocking { runCatching { loadNet(ctx) }.getOrNull() }
        val rides = lasts.associateWith { a -> net?.let { LastBus.lastRides(it, a, now) }.orEmpty() }
        // The last ride an alert watches now, to say when to leave for it.
        fun watched(a: LineAlert) = rides[a]?.let { r -> LastRide.watched(r.map { it.aimed }, a.walkMin, now)?.let { at -> r.first { it.aimed == at } } }
        // When the hours an alert is in now end: its own, or the watch of its last ride. Null outside them.
        fun until(a: LineAlert) = if (a.kind == LineAlert.Kind.LEAVE) a.window(now)?.last else watched(a)?.let { it.aimed + LastRide.WATCH_LATE }
        val active = alerts.filter { until(it) != null }
        // Deleted, or its hours over. One still showing stays until its bus leaves.
        runCatching { ctx.getSystemService(android.app.NotificationManager::class.java).activeNotifications }.getOrNull().orEmpty()
            .filter { it.tag == TAG && active.none { a -> notificationId(a) == it.id } }
            .forEach { nm.cancel(TAG, it.id) }
        var nextWindow = alerts.mapNotNull { a ->
            if (a.kind == LineAlert.Kind.LEAVE) a.nextStart(now) else LastRide.nextWatch(rides[a].orEmpty().map { it.aimed }, a.walkMin, now)
        }.minOrNull()
        // The timetable couldn't be read for the last rides: tried again in an hour rather than dropping them.
        if (lasts.isNotEmpty() && net == null) nextWindow = minOf(nextWindow ?: Long.MAX_VALUE, now + 3600)
        if (active.isEmpty()) {
            // Outside the alerts' hours the server isn't asked, nor the timetable read but for a last ride's time.
            schedule(ctx, nextWindow?.let { LeaveNowTimes.approach(it, now) })
            return
        }
        // A wake first: a run the system cuts short for taking too long must not end the alerts.
        schedule(ctx, now + 60)
        if (net == null) net = Loaded.net ?: runBlocking { runCatching { loadNet(ctx) }.getOrNull() }
        runCatching { Prefs.loadSources(ctx) }
        // The stops of all of them asked for at once.
        val board = runCatching { KavLive.stops(active.map { it.code }.distinct()) }.getOrNull()
        var wake = nextWindow
        // The timetable couldn't be read: tried again soon rather than left until the next hours.
        if (net == null) wake = minOf(wake ?: Long.MAX_VALUE, now + 600)
        for (a in active) {
            val until = until(a)!!
            val told = Prefs.leaveTold(ctx, a.id)
            val all = departures(net, a, board, now)
            // A last ride's alert is for that ride alone.
            val deps = watched(a)?.let { rideOf(all, it) } ?: all
            val turn = LeaveNowTimes.turn(
                deps, a.lines.toSet(), a.toward.map { it.name }.toSet(), a.walkMin,
                Prefs.alertQuietUntil(ctx, quietId(a)), told, until, now,
            )
            if (turn.told != told) Prefs.setLeaveTold(ctx, a.id, turn.told, alerts.mapTo(HashSet()) { it.id })
            turn.alert?.let {
                watched(a)?.let { ride -> LastBus.left(ctx, a, ride.aimed, net) }
                post(ctx, a, it, now, until)
            }
            turn.wakeAt?.let { wake = minOf(wake ?: it, it) }
        }
        schedule(ctx, wake?.let { LeaveNowTimes.approach(it, now) })
    }

    private fun notificationId(a: LineAlert) = a.id.hashCode()

    // What a swipe keeps quiet. A last ride's warning is quieted by the alert's own id (LastBus), and stays quiet once it
    // has come, so its time to leave has another.
    private fun quietId(a: LineAlert) = if (a.kind == LineAlert.Kind.LAST) -a.id else a.id

    private fun post(ctx: Context, a: LineAlert, dep: LeaveNowTimes.Dep, now: Long, until: Long) {
        val nm = NotificationManagerCompat.from(ctx)
        if (!nm.areNotificationsEnabled()) return
        nm.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_HIGH)
                .setName(T("When to leave", "מתי לצאת"))
                .setDescription(T(
                    "The time to leave for each bus or train you chose, by the walk to the stop",
                    "הזמן לצאת לכל אוטובוס או רכבת שבחרתם, לפי ההליכה לתחנה",
                ))
                .build(),
        )
        val at = LeaveNowTimes.depAt(dep)
        // As the trip's own alert to set off says it, the time before the stop's name: a long name is what a closed
        // notification cuts off. The timetable's time is said to be one.
        val time = clockFormat().format(Date(at * 1000)) + if (dep.expected > 0) "" else T(" by the timetable", " לפי לוח הזמנים")
        val leaves = if (a.toward.isNotEmpty()) T(
            "The train to ${shownName(dep.endName)} leaves at $time from ${a.name}",
            "הרכבת אל ${shownName(dep.endName)} יוצאת ב-$time מ${a.name}",
        ) else T(
            "Line ${dep.line} leaves at $time from ${a.name}",
            "קו ${dep.line} יוצא ב-$time מ${a.name}",
        )
        val text = leaves + " · " + T("${a.walkMin} min walk", "${a.walkMin} דק׳ הליכה")
        val open = PendingIntent.getActivity(
            ctx, notificationId(a),
            Intent(ctx, MainActivity::class.java).putExtra(EXTRA_STOP, a.stop).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val swiped = PendingIntent.getBroadcast(
            ctx, notificationId(a),
            Intent(ctx, LeaveNowReceiver::class.java).setAction(ACT_QUIET).putExtra(EXTRA_ID, quietId(a))
                // Every departure the alert's hours could still tell of: the last leaves the walk's length and the
                // minute to get going after they end.
                .putExtra(EXTRA_UNTIL, until + 1 + a.walkMin * 60L + LeaveNowTimes.READY).putExtra(EXTRA_SHOWN, at),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_trip_notice)
            .setContentTitle(
                if (a.kind == LineAlert.Kind.LAST) T("Time to leave for the last ride", "הגיע הזמן לצאת לנסיעה האחרונה")
                else T("Time to leave", "הגיע הזמן לצאת"),
            )
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setColor(Prefs.accent(ctx))
            // Gone once the bus's time has passed even if the phone holds the next wake back.
            .setTimeoutAfter((at - now).coerceAtLeast(1) * 1000)
            .setContentIntent(open)
            .setDeleteIntent(swiped)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()
        try { nm.notify(TAG, notificationId(a), n) } catch (_: SecurityException) {}
    }

    private fun schedule(ctx: Context, at: Long?) = LineAlerts.wake(
        ctx, at,
        PendingIntent.getBroadcast(
            ctx, 0, Intent(ctx, LeaveNowReceiver::class.java).setAction(ACT_WAKE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        ),
    )
}
