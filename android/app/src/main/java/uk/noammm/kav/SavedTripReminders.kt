package uk.noammm.kav

import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.mutableIntStateOf
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import org.json.JSONObject
import uk.noammm.kav.data.SavedTripDeparture
import uk.noammm.kav.data.SavedTripReminderTimes as Times
import uk.noammm.kav.data.SavedTrips
import uk.noammm.kav.ui.Shown
import uk.noammm.kav.ui.T
import uk.noammm.kav.ui.clockFormat
import java.util.Date

class SavedTripReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val done = goAsync()
        Thread {
            try { SavedTripReminders.refresh(context.applicationContext) } finally { done.finish() }
        }.start()
    }
}

class SavedTripReminderCheck : JobService() {
    @Volatile private var worker: Thread? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val thread = Thread {
            try { SavedTripReminders.check(applicationContext) } finally {
                if (worker == Thread.currentThread()) {
                    worker = null
                    jobFinished(params, false)
                    SavedTripReminders.planNext(applicationContext)
                }
            }
        }
        worker = thread
        thread.start()
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        worker?.interrupt()
        worker = null
        return true
    }
}

internal object SavedTripReminders {
    const val ACTION_OPEN = "uk.noammm.kav.OPEN_SAVED_TRIP_REMINDER"
    const val EXTRA_SAVED_TRIP = "uk.noammm.kav.SAVED_TRIP_ID"
    private const val ACTION_WAKE = "uk.noammm.kav.SAVED_TRIP_REMINDER_WAKE"
    private const val CHANNEL = "saved-trip-reminders"
    private const val JOB = 625
    private const val LOOK_AHEAD = 3L * 3600
    private const val RETRY = 30L * 60
    val revision = mutableIntStateOf(0)

    data class Rule(val anchor: Long, val minutes: Int, val repeat: Boolean, val next: Long = anchor,
        val after: Long = 0, val retry: Long = 0, val unverified: Boolean = false, val server: String = "",
        val noRoute: Boolean = false, val days: Int = Times.WEEKDAYS)

    enum class Notice { DEPARTURE, NO_ROUTE }

    private fun store(ctx: Context) = ctx.getSharedPreferences("saved-trip-reminders", Context.MODE_PRIVATE)
    private fun now() = System.currentTimeMillis() / 1000
    private fun changed() { android.os.Handler(android.os.Looper.getMainLooper()).post { revision.intValue++ } }

    fun rule(ctx: Context, id: Long): Rule? = store(ctx).getString(id.toString(), null)?.let(::read)

    // A reminder kept before its days could be chosen has none stored and repeats Sunday to Thursday, as it did.
    internal fun read(text: String): Rule? = runCatching {
        val o = JSONObject(text)
        Rule(o.getLong("anchor"), o.getInt("minutes"), o.getBoolean("repeat"), o.getLong("next"),
            o.optLong("after"), o.optLong("retry"), o.optBoolean("unverified"), o.optString("server"), o.optBoolean("noRoute"),
            (o.optInt("days", Times.WEEKDAYS) and 0x7F).takeIf { it != 0 } ?: Times.WEEKDAYS)
    }.getOrNull()

    internal fun text(rule: Rule): String = JSONObject()
        .put("anchor", rule.anchor).put("minutes", rule.minutes).put("repeat", rule.repeat).put("next", rule.next)
        .put("after", rule.after).put("retry", rule.retry).put("unverified", rule.unverified).put("server", rule.server)
        .put("noRoute", rule.noRoute).put("days", rule.days).toString()

    private fun rules(ctx: Context): Map<Long, Rule> = store(ctx).all.keys.mapNotNull { key ->
        key.toLongOrNull()?.let { id -> rule(ctx, id)?.let { id to it } }
    }.toMap()

    private fun write(ctx: Context, id: Long, rule: Rule?) {
        val e = store(ctx).edit()
        if (rule == null) e.remove(id.toString()) else e.putString(id.toString(), text(rule))
        e.apply()
    }

    @Synchronized fun save(ctx: Context, id: Long, rule: Rule): Boolean {
        if (!Times.canSet(rule.anchor, rule.minutes, now()) || !allowed(ctx) ||
            (rule.repeat && (!Times.repeatsOn(Times.date(rule.anchor), rule.days) || rule.server.isEmpty()))) return false
        if (SavedTrips.read(SavedTrips.dir(ctx), id) == null) return false
        write(ctx, id, rule)
        NotificationManagerCompat.from(ctx).cancel(id.toString(), JOB)
        scheduleAlarm(ctx)
        planNext(ctx)
        changed()
        return true
    }

    @Synchronized fun updatePending(ctx: Context, id: Long, minutes: Int, days: Int): Boolean {
        val current = rule(ctx, id) ?: return false
        if (!current.repeat || !allowed(ctx) || minutes !in 1..1440 || days == 0) return false
        val oldNext = current.next
        // A departure already found stays only while it is still on one of the days.
        val next = if (Times.canSet(oldNext, minutes, now()) && Times.repeatsOn(Times.date(oldNext), days)) oldNext else 0L
        write(ctx, id, current.copy(minutes = minutes, days = days, next = next, retry = 0, unverified = false, noRoute = next > 0 && current.noRoute))
        scheduleAlarm(ctx)
        planNext(ctx)
        changed()
        return true
    }

    @Synchronized fun remove(ctx: Context, id: Long) {
        write(ctx, id, null)
        NotificationManagerCompat.from(ctx).cancel(id.toString(), JOB)
        scheduleAlarm(ctx)
        planNext(ctx)
        changed()
    }

    fun allowed(ctx: Context): Boolean = NotificationManagerCompat.from(ctx).let {
        it.areNotificationsEnabled() && it.getNotificationChannel(CHANNEL)?.importance != NotificationManagerCompat.IMPORTANCE_NONE
    }

    fun reschedule(ctx: Context) {
        val app = ctx.applicationContext
        Thread { refresh(app) }.start()
    }

    @Synchronized internal fun refresh(ctx: Context) {
        val t = now()
        val saved = SavedTrips.dir(ctx)
        for ((id, r) in rules(ctx)) {
            val entry = SavedTrips.read(saved, id)
            if (entry == null) {
                write(ctx, id, null)
                NotificationManagerCompat.from(ctx).cancel(id.toString(), JOB)
                continue
            }
            if (r.next > 0 && Times.at(r.next, r.minutes) <= t) {
                // Consume even if Android woke after departure or blocked posting. Do not catch up with stale reminders.
                notice(r, allowed(ctx), t)?.let { post(ctx, entry, r.next, t, it) }
                write(ctx, id, if (r.repeat) r.copy(next = 0, after = r.next, retry = 0, unverified = false, noRoute = false) else null)
            }
        }
        scheduleAlarm(ctx)
        planNext(ctx)
        changed()
    }

    private fun scheduleAlarm(ctx: Context) {
        val t = now()
        val at = if (allowed(ctx)) rules(ctx).values.filter { it.next > t }.minOfOrNull {
            Times.at(it.next, it.minutes).coerceAtLeast(t + 1)
        } else null
        LineAlerts.wake(ctx, at, PendingIntent.getBroadcast(ctx, 0,
            Intent(ctx, SavedTripReminderReceiver::class.java).setAction(ACTION_WAKE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
    }

    private fun target(r: Rule, t: Long) = Times.nextWeekday(r.anchor, r.after, r.minutes, t, r.days)

    @Synchronized internal fun planNext(ctx: Context) {
        val jobs = ctx.getSystemService(JobScheduler::class.java) ?: return
        val t = now()
        val at = if (allowed(ctx)) rules(ctx).values.filter { it.repeat && it.next == 0L }.minOfOrNull {
            val departure = target(it, t)
            maxOf(Times.at(departure, it.minutes) - LOOK_AHEAD, it.retry)
        } else null
        if (at == null) { jobs.cancel(JOB); return }
        val previous = jobs.getPendingJob(JOB)
        if (previous?.extras?.getLong("at") == at) return
        jobs.schedule(JobInfo.Builder(JOB, ComponentName(ctx, SavedTripReminderCheck::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setMinimumLatency((at - t).coerceAtLeast(0) * 1000)
            .setPersisted(true).setExtras(android.os.PersistableBundle().apply { putLong("at", at) }).build())
    }

    internal fun check(ctx: Context) {
        val t = now()
        if (!allowed(ctx)) return
        Prefs.loadSources(ctx)
        uk.noammm.kav.ext.Hooks.arm(ctx)
        for ((id, r) in rules(ctx)) {
            if (Thread.currentThread().isInterrupted) return
            if (!r.repeat || r.next != 0L || r.retry > t) continue
            val at = target(r, t)
            if (Times.at(at, r.minutes) - LOOK_AHEAD > t) continue
            val entry = SavedTrips.read(SavedTrips.dir(ctx), id) ?: continue
            val answer = SavedTripDeparture.search(entry.journey, at, r.server)
            if (Thread.currentThread().isInterrupted) return
            val d = (answer as? SavedTripDeparture.Result.Found)?.routes?.firstOrNull { Times.matches(it.trip.dep, at) }
            synchronized(this) {
                if (rule(ctx, id) != r) return@synchronized
                write(ctx, id, planned(r, d?.trip?.dep, answer == SavedTripDeparture.Result.Unavailable, at, now()))
                scheduleAlarm(ctx)
                changed()
            }
        }
    }

    // What the look ahead makes of a repeating reminder's day (at: the kept time on it): the departure found then; a try
    // again later while the planner can't be asked; the kept time with a notice that the trip has no route then; or,
    // once its reminder time has passed, nothing that day.
    internal fun planned(r: Rule, departure: Long?, unavailable: Boolean, at: Long, now: Long): Rule = when {
        departure != null && Times.canSet(departure, r.minutes, now) -> r.copy(next = departure, retry = 0, unverified = false, noRoute = false)
        unavailable && Times.canSet(at, r.minutes, now) ->
            r.copy(retry = minOf(now + RETRY, Times.at(at, r.minutes)), unverified = true, noRoute = false)
        departure == null && !unavailable && Times.canSet(at, r.minutes, now) -> r.copy(next = at, retry = 0, unverified = false, noRoute = true)
        else -> r.copy(after = at, retry = 0, unverified = false, noRoute = false)
    }

    // What a reminder posts now: nothing once it is removed, while notifications are blocked or outside its time.
    internal fun notice(r: Rule?, allowed: Boolean, now: Long): Notice? = when {
        r == null || !allowed || r.next <= 0 || !Times.due(r.next, r.minutes, now) -> null
        r.noRoute -> Notice.NO_ROUTE
        else -> Notice.DEPARTURE
    }

    private fun post(ctx: Context, entry: SavedTrips.Entry, departure: Long, now: Long, notice: Notice) {
        val nm = NotificationManagerCompat.from(ctx)
        T.lang = Prefs.lang(ctx)
        Shown.twelveHour = Prefs.twelveHour(ctx)
        nm.createNotificationChannel(NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_HIGH)
            .setName(T("Saved trip reminders", "תזכורות לנסיעות שמורות")).build())
        val time = clockFormat().format(Date(departure * 1000))
        val text = entry.journey.toLabel + " · " + if (notice == Notice.NO_ROUTE) T("No route at $time today", "היום אין מסלול בשעה $time")
            else T("Planned departure at $time", "יציאה מתוכננת בשעה $time")
        val tap = Intent(ctx, MainActivity::class.java).setAction(ACTION_OPEN)
            .setData(android.net.Uri.fromParts("kav-saved-trip", entry.id.toString(), null))
            .putExtra(EXTRA_SAVED_TRIP, entry.id).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val open = PendingIntent.getActivity(ctx, entry.id.hashCode(), tap, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(ctx, CHANNEL).setSmallIcon(R.drawable.ic_trip_notice)
            .setContentTitle(T("Trip reminder", "תזכורת לנסיעה")).setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text)).setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setAutoCancel(true).setContentIntent(open)
            .setTimeoutAfter((departure - now) * 1000).build()
        try { nm.notify(entry.id.toString(), JOB, n) } catch (_: SecurityException) {}
    }

}
