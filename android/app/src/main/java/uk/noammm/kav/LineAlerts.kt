package uk.noammm.kav

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.runBlocking
import uk.noammm.kav.data.Coming
import uk.noammm.kav.data.KavLive
import uk.noammm.kav.data.LineAlert
import uk.noammm.kav.data.Net
import uk.noammm.kav.data.comingText
import uk.noammm.kav.data.shownName
import uk.noammm.kav.data.nextWake
import uk.noammm.kav.data.stopOfKey
import uk.noammm.kav.ui.Shown
import uk.noammm.kav.ui.T
import uk.noammm.kav.ui.clockFormat
import java.util.Date

// The phone's alarm, a restart, a new clock or an alert swiped away: the alerts' notifications brought up to date and the
// next wake set, off the main thread.
class LineAlertReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val done = goAsync()
        Thread {
            try {
                if (intent.action == LineAlerts.ACT_QUIET) {
                    LineAlerts.quiet(ctx, intent.getLongExtra(LineAlerts.EXTRA_ID, 0), intent.getLongExtra(LineAlerts.EXTRA_UNTIL, 0))
                }
                LineAlerts.run(ctx.applicationContext)
            } finally {
                done.finish()
            }
        }.start()
    }
}

// Line alerts: between the times and on the days a rider chose, the next buses of their lines at a stop in
// the notification shade, refreshed about every minute from Kav's server. The wake is an inexact alarm, which a sleeping
// phone may hold back a few minutes.
object LineAlerts {
    const val ACT_WAKE = "uk.noammm.kav.LINE_ALERTS"
    const val ACT_QUIET = "uk.noammm.kav.LINE_ALERT_QUIET"
    const val EXTRA_ID = "alert"
    const val EXTRA_UNTIL = "until"
    // The stop a tapped alert opens on the Stations tab.
    const val EXTRA_STOP = "uk.noammm.kav.STOP"
    private const val CHANNEL = "line-alerts"
    private const val TAG = "line-alert"

    // After the alerts change, and when Kav opens (a force stop drops its alarms).
    fun reschedule(ctx: Context) {
        val app = ctx.applicationContext
        Thread { run(app) }.start()
    }

    // Swiped away within its window. Android sends the same when the notification times out at the window's end, which
    // then quieted the next window, the next day's for an alert the whole day.
    fun quiet(ctx: Context, id: Long, until: Long) {
        if (System.currentTimeMillis() / 1000 < until) Prefs.quietAlert(ctx, id, until)
    }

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
        // The other kinds are LastBus's and LeaveNow's; here the rolling ones.
        val alerts = Prefs.lineAlerts(ctx).filter { it.kind == LineAlert.Kind.TIMES }
        val quietUntil = { a: LineAlert -> Prefs.alertQuietUntil(ctx, a.id) }
        val showing = alerts.filter { it.window(now) != null && quietUntil(it) <= now }
        // The next wake first: a run the system cuts short for taking too long must not end the alerts.
        schedule(ctx, nextWake(alerts, now, quietUntil))
        // Deleted, finished or swiped away.
        runCatching { ctx.getSystemService(android.app.NotificationManager::class.java).activeNotifications }.getOrNull().orEmpty()
            .filter { it.tag == TAG && showing.none { a -> notificationId(a) == it.id } }
            .forEach { nm.cancel(TAG, it.id) }
        if (showing.isEmpty()) return
        // Trains to a station on the way are told by their timetable trip.
        val net = if (showing.none { it.picked.isNotEmpty() }) null else Loaded.net ?: runBlocking { runCatching { loadNet(ctx) }.getOrNull() }
        // All at once and twenty seconds at most, well inside what the system allows a broadcast.
        val pool = java.util.concurrent.Executors.newFixedThreadPool(showing.size.coerceAtMost(4))
        try {
            val found = pool.invokeAll(showing.map { a -> java.util.concurrent.Callable { runCatching { coming(ctx, a, net, now) }.getOrNull() } },
                20, java.util.concurrent.TimeUnit.SECONDS)
            showing.zip(found).forEach { (a, f) ->
                post(ctx, a, runCatching { f.get() }.getOrNull(), now, a.window(now)!!.last + 1)
            }
        } finally {
            pool.shutdownNow()
        }
    }

    private fun notificationId(a: LineAlert) = a.id.hashCode()

    // The alert's lines due at its stop, from the server live locations come from. Null when it can't be asked.
    private fun coming(ctx: Context, a: LineAlert, net: Net?, now: Long): List<Coming>? {
        Prefs.loadSources(ctx)
        return runCatching { fromKav(a, net, now) }.getOrNull()
    }

    private fun fromKav(a: LineAlert, net: Net?, now: Long): List<Coming> {
        val board = KavLive.stops(listOf(a.code))
        return board.due.filter { it.stop == a.code && it.expected > 0 }.mapNotNull { d ->
            // A train goes by where it ends, as the timetable names it; a bus by its number.
            val label = if (a.toward.isNotEmpty()) board.lines[d.route]?.to?.takeIf { forTrain(net, a, d, board.lines[d.route], now) }?.let(::shownName)
                else d.number.takeIf { it in a.lines }
            label?.let { Coming(it, d.expected, d.underWay) }
        }
    }

    // Whether a train due at an alert's station is one it's for. For stations the rider picked on the way, the
    // timetable's trip it is must stop at one, since trains that end at the same place don't all stop at the same
    // stations; one the timetable can't place counts only when it ends at one. Otherwise by where it ends.
    internal fun forTrain(net: Net?, a: LineAlert, d: KavLive.Due, line: KavLive.Line?, now: Long): Boolean {
        val to = line?.to ?: return false
        if (a.picked.isEmpty()) return a.toward.any { it.name == to }
        val names = a.picked.mapTo(HashSet()) { it.name }
        val stop = net?.stopOfKey(a.stop) ?: -1
        val st = if (stop >= 0) KavLive.trainStopTime(net!!, stop, d, line, now) else null
        return if (st != null) KavLive.reaches(net!!, st, to, names) else to in names
    }

    private fun post(ctx: Context, a: LineAlert, coming: List<Coming>?, now: Long, until: Long) {
        val nm = NotificationManagerCompat.from(ctx)
        if (!nm.areNotificationsEnabled()) return
        nm.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                .setName(T("Line alerts", "התראות קווים"))
                .setDescription(T(
                    "Your next buses and trains at a stop, on the days and at the times you chose",
                    "האוטובוסים והרכבות הבאים שלכם בתחנה, בימים ובשעות שבחרתם",
                ))
                .build(),
        )
        val lines = if (a.toward.isNotEmpty()) T("Trains to ", "רכבות אל ") + a.stations.joinToString(", ") { shownName(it.name) }
            else a.lines.joinToString(", ")
        val text = coming?.let { comingText(it, now) { at -> clockFormat().format(Date(at * 1000)) } }
            ?: T("Couldn't get the times. Trying again in a minute.", "לא הצלחנו לקבל את הזמנים. ננסה שוב בעוד דקה.")
        val open = PendingIntent.getActivity(
            ctx, notificationId(a),
            Intent(ctx, MainActivity::class.java).putExtra(EXTRA_STOP, a.stop).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val swiped = PendingIntent.getBroadcast(
            ctx, notificationId(a),
            Intent(ctx, LineAlertReceiver::class.java).setAction(ACT_QUIET).putExtra(EXTRA_ID, a.id).putExtra(EXTRA_UNTIL, until),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_trip_notice)
            .setContentTitle(T("$lines at ${a.name}", "$lines ב${a.name}"))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setColor(Prefs.accent(ctx))
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            // Gone at the window's end even if the phone holds the next wake back.
            .setTimeoutAfter((until - now).coerceAtLeast(1) * 1000)
            .setContentIntent(open)
            .setDeleteIntent(swiped)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()
        try { nm.notify(TAG, notificationId(a), n) } catch (_: SecurityException) {}
    }

    private fun schedule(ctx: Context, at: Long?) = wake(
        ctx, at,
        PendingIntent.getBroadcast(
            ctx, 0, Intent(ctx, LineAlertReceiver::class.java).setAction(ACT_WAKE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        ),
    )

    // The phone's alarm for an alert's next wake, epoch seconds, or none: the line alerts' and the leave-now alerts'.
    internal fun wake(ctx: Context, at: Long?, pi: PendingIntent) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        if (at == null) { am.cancel(pi); return }
        // An inexact alarm is what let alerts go stale: the system holds it back minutes at a time. An exact one fires on
        // the minute, when the rider has let Kav set one (Android 12 and up ask); otherwise the inexact one, as before.
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
        try {
            if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at * 1000, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at * 1000, pi)
        } catch (_: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at * 1000, pi)
        }
    }

    // Whether the next refresh can be set to the minute. False on Android 12 and up until the rider allows it.
    fun exactAllowed(ctx: Context): Boolean {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return true
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
    }
}
