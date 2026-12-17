package uk.noammm.kav.ui

import android.Manifest
import android.app.Activity
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import uk.noammm.kav.LineAlerts
import uk.noammm.kav.SavedTripReminders
import uk.noammm.kav.data.SavedTripDeparture
import uk.noammm.kav.data.SavedTripReminderTimes as Times
import uk.noammm.kav.data.SavedTrips
import java.time.temporal.ChronoUnit
import java.util.Calendar
import java.util.Date

private val minuteOptions = listOf(5, 10, 15, 30)

// What the picker shows for a day once its search is done: the departures a reminder can be set for, and whether the
// timetable couldn't be checked.
private data class Departures(val day: Int, val times: List<Long>, val failed: Boolean)

// A reminder before a saved trip's departure, built as Line alerts is: the departure and the next reminder in one group,
// tapping the departure unfolds a day and that day's matching departures under it, then the minutes as one row of
// toggles and the repeat as a switch, with Line alerts' day toggles under it while it is on.
@Composable
internal fun SavedTripReminderSheet(entry: SavedTrips.Entry, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val saved = remember(entry.id) { SavedTripReminders.rule(ctx, entry.id) }
    var seconds by remember { mutableLongStateOf(System.currentTimeMillis() / 1000) }
    LaunchedEffect(Unit) { while (true) { delay(1000); seconds = System.currentTimeMillis() / 1000 } }
    var departure by remember(entry.id) {
        mutableLongStateOf((saved?.takeIf { !it.noRoute }?.next?.takeIf { it > 0 } ?: entry.journey.trip.dep).takeIf {
            entry.journey.trip.rides.isNotEmpty() && Times.canSet(it, saved?.minutes ?: 15, seconds)
        } ?: 0L)
    }
    var minuteText by remember(entry.id) { mutableStateOf((saved?.minutes ?: 15).toString()) }
    var custom by remember(entry.id) { mutableStateOf(saved?.minutes?.let { it !in minuteOptions } == true) }
    // Other was tapped, so its field takes the keyboard; reopened with its own minutes, it waits for a tap.
    var typing by remember(entry.id) { mutableStateOf(false) }
    var repeat by remember(entry.id) { mutableStateOf(saved?.repeat == true) }
    // As in Line alerts, every day can be turned off; with none, Save says to choose one.
    var days by remember(entry.id) { mutableIntStateOf(saved?.days ?: Times.WEEKDAYS) }
    var picking by remember(entry.id) { mutableStateOf(false) }
    // The day the picker looks at, today being 0, and the search asked for it (the day and its attempt, so Try again
    // asks again); found holds the last answer with the search it answers.
    var day by remember(entry.id) { mutableIntStateOf(0) }
    var attempt by remember(entry.id) { mutableIntStateOf(0) }
    var found by remember(entry.id) { mutableStateOf<Pair<Pair<Int, Int>, SavedTripDeparture.Result>?>(null) }
    var savingError by remember(entry.id) { mutableStateOf(false) }
    var allowed by remember { mutableStateOf(SavedTripReminders.allowed(ctx)) }
    var exact by remember { mutableStateOf(LineAlerts.exactAllowed(ctx)) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                allowed = SavedTripReminders.allowed(ctx)
                exact = LineAlerts.exactAllowed(ctx)
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    // Android asks for the permission no more once it was refused twice: then neither before the tap nor after it does it
    // ask for an explanation, and Allow notifications opens the settings instead.
    var explainedBefore by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        allowed = SavedTripReminders.allowed(ctx)
        if (!granted && !explainedBefore && !explains(ctx)) openNotificationSettings(ctx)
    }
    val minutes = minuteText.toIntOrNull() ?: 0
    val validTime = minutes in 1..1440 && Times.canSet(departure, minutes, seconds)
    val validDay = !repeat || days == 0 || departure == 0L || Times.repeatsOn(Times.date(departure), days)
    val server = saved?.server?.takeIf { it.isNotEmpty() } ?: SavedTripDeparture.plannerAddress(entry.journey)
    val showPending = departure == 0L && saved?.repeat == true
    val editPending = showPending && repeat && minutes in 1..1440 && days != 0
    val asked = day to attempt
    val loading = picking && found?.first != asked
    // Today is searched from a minute from now; another day from the trip's own time of day on it.
    LaunchedEffect(picking, asked) {
        if (!picking || found?.first == asked) return@LaunchedEffect
        val from = if (day == 0) seconds + 60 else Times.searchFrom(Times.date(seconds).plusDays(day.toLong()), entry.journey.trip.dep, seconds)
        val result = withContext(Dispatchers.IO) { SavedTripDeparture.search(entry.journey, from, server) }
        found = asked to result
    }
    val date = Times.date(seconds).plusDays(day.toLong())
    val result = found?.takeIf { it.first == asked }?.second
    val original = entry.journey.trip.dep.takeIf { entry.journey.trip.rides.isNotEmpty() && it > seconds && Times.date(it) == date }
    val choices = (listOfNotNull(original) + (result as? SavedTripDeparture.Result.Found)?.routes.orEmpty().map { it.trip.dep })
        .distinctBy { it / 60 }.filter { it > seconds && (!repeat || days == 0 || Times.repeatsOn(Times.date(it), days)) }.sorted()
    // One matching departure a reminder can still be set for needs no tap: it becomes the chosen one, and the picker
    // stays open with it checked, since nothing folds away without the rider's own tap.
    // Zero or several settable ones are the rider's to pick (never while a departure is already chosen,
    // so reopening the row still shows the list).
    LaunchedEffect(choices, loading, minutes, picking) {
        val only = if (picking && !loading) Times.autoPick(choices, minutes, seconds) else null
        if (picking && departure == 0L && only != null) { departure = only; savingError = false }
    }
    BottomSheet(onDismiss, scrolls = true, animateSize = false) { close ->
        SheetHeader(T("Trip reminder", "תזכורת לנסיעה"), { close(onDismiss) }, entry.journey.toLabel)
        Spacer(Modifier.height(K.gap3))
        // The departure row's mark turns as its picker opens and closes, on the picker's own curve.
        val turn by animateFloatAsState(if (picking) 180f else 0f, spring(dampingRatio = 1f, stiffness = 500f), label = "departureMark")
        ListGroup {
            row {
                Column {
                    ListRow(T("Departure", "יציאה"), value = if (departure > 0) departureLabel(departure, seconds) else T("Choose", "בחירה"),
                        onClick = {
                            // Opened on the chosen departure's own day.
                            if (!picking && departure > 0) day = ChronoUnit.DAYS.between(Times.date(seconds), Times.date(departure)).toInt().coerceIn(0, 14)
                            picking = !picking
                        },
                        // It unfolds the picker in place rather than opening a page: Kav's mark for that, not a chevron.
                        chevron = false,
                        trailing = { Icon(Icons.Rounded.ExpandMore, null, tint = K.textTertiary, modifier = Modifier.size(20.dp).graphicsLayer { rotationZ = turn }) })
                    Unfolding(validTime && validDay) {
                        Column {
                            Separator()
                            ListRow(T("Next reminder", "התזכורת הבאה"), value = departureLabel(Times.at(departure, minutes), seconds))
                        }
                    }
                }
            }
        }
        Unfolding(picking) {
            Column {
                if (SavedTripDeparture.canSearch(entry.journey)) Row(
                    Modifier.fillMaxWidth().padding(top = K.gap3).clip(K.capsule).background(K.fill),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Step(true, day > 0, T("Previous day", "היום הקודם")) { day-- }
                    ChangingText(dayLabel(Calendar.getInstance(ISRAEL).apply { timeInMillis = seconds * 1000 }, day), Modifier.weight(1f)) {
                        Text(it, style = K.type.body, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
                    }
                    Step(false, day < 14, T("Next day", "היום הבא")) { day++ }
                }
                DayDepartures(
                    if (loading) null else Departures(day, choices, result == SavedTripDeparture.Result.Unavailable),
                    departure, seconds,
                    onPick = { departure = it; picking = false; savingError = false },
                    onRetry = { attempt++ },
                )
            }
        }
        ChoiceHeading(T("Minutes before", "כמה דקות לפני"))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            minuteOptions.forEach { m ->
                DayToggle("$m", !custom && minutes == m, Modifier.weight(1f)) { custom = false; minuteText = "$m"; savingError = false }
            }
            DayToggle(T("Other", "אחר"), custom, Modifier.weight(1f)) { custom = true; typing = true }
        }
        Unfolding(custom) {
            KavField(minuteText, { minuteText = it.filter(Char::isDigit).take(4); savingError = false },
                T("Minutes (1 to 1440)", "דקות (1 עד 1440)"), Modifier.padding(top = K.gap2), autoFocus = typing, keyboard = KeyboardType.Number)
        }
        Note(custom && minuteText.isNotEmpty() && minutes !in 1..1440, T("Choose from 1 to 1440 minutes.", "בחרו בין 1 ל-1440 דקות."))
        ListGroup(Modifier.padding(top = K.gap5)) {
            row {
                SwitchRow(T("Repeat", "חזרה"), repeat,
                    info = T("On a day without a matching departure, Kav tells you so instead.", "ביום בלי יציאה מתאימה, Kav תודיע על כך במקום התזכורת.")) {
                    repeat = it; savingError = false
                }
            }
        }
        Unfolding(repeat) {
            Row(Modifier.fillMaxWidth().padding(top = K.gap3), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (d in 0..6) DayToggle(dayName(d), days and (1 shl d) != 0, Modifier.weight(1f)) { days = days xor (1 shl d); savingError = false }
            }
        }
        Note(departure > 0L && !validTime && minutes in 1..1440, T("That reminder time has passed. Pick a later departure or fewer minutes.", "מועד התזכורת כבר עבר. בחרו יציאה מאוחרת יותר או פחות דקות."))
        Note(!validDay, T("For a repeating reminder, choose a departure on one of the chosen days.", "לתזכורת שחוזרת, בחרו יציאה באחד הימים שנבחרו."))
        Note(repeat && !SavedTripDeparture.canSearch(entry.journey), T("Kav can't check this route for future days.", "לKav אין אפשרות לבדוק את המסלול הזה לימים הבאים."))
        Note(showPending, if (saved?.unverified == true) T("The next departure couldn't be verified yet.", "לא ניתן עדיין לאמת את היציאה הבאה.")
            else T("Waiting for the next matching departure.", "ממתינים ליציאה המתאימה הבאה."))
        Unfolding(!allowed) {
            Column {
                NoteCard(T("Android notifications are blocked. Turn them on to schedule a reminder.", "ההתראות חסומות בAndroid. הפעילו אותן כדי לקבוע תזכורת."),
                    Modifier.padding(top = K.gap3))
                KavButton(T("Allow notifications", "לאפשר התראות"), {
                    if (Build.VERSION.SDK_INT >= 33 && ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                        explainedBefore = explains(ctx)
                        ask.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else openNotificationSettings(ctx)
                }, Modifier.padding(top = K.gap2), style = ButtonStyle.Secondary, wide = true)
            }
        }
        Unfolding(allowed && !exact) {
            Column {
                NoteCard(T("Android may delay the reminder without exact alarm access.", "בלי הרשאה לשעונים מעוררים, Android עלולה לעכב את התזכורת."),
                    Modifier.padding(top = K.gap3))
                KavButton(T("Allow exact alarms", "לאפשר שעונים מעוררים"), {
                    runCatching { ctx.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + ctx.packageName))) }
                }, style = ButtonStyle.Plain, wide = true)
            }
        }
        Note(savingError, T("Couldn't save the reminder. Check the time and notification permission.", "לא הצלחנו לשמור את התזכורת. בדקו את השעה ואת הרשאת ההתראות."))
        Spacer(Modifier.height(K.gap5))
        KavButton(if (repeat && days == 0) T("Choose a day", "בחרו יום") else T("Save reminder", "שמירת התזכורת"), {
            val ok = if (editPending) SavedTripReminders.updatePending(ctx, entry.id, minutes, days)
                else SavedTripReminders.save(ctx, entry.id, SavedTripReminders.Rule(departure, minutes, repeat, server = server, days = days))
            if (ok) close(onDismiss) else savingError = true
        }, enabled = allowed && (!repeat || days != 0) && (editPending || (validTime && validDay && (!repeat || (SavedTripDeparture.canSearch(entry.journey) && server.isNotEmpty())))), wide = true)
        if (saved != null) KavButton(T("Remove reminder", "הסרת התזכורת"), {
            SavedTripReminders.remove(ctx, entry.id); close(onDismiss)
        }, Modifier.padding(top = K.gap2), style = ButtonStyle.Destructive, wide = true)
    }
}

// The chosen day's matching departures, a tap picking one; while a day is searched, Kav's pulse in the room the last
// answer took, so stepping between days doesn't move what is under it.
@Composable
private fun DayDepartures(shown: Departures?, chosen: Long, now: Long, onPick: (Long) -> Unit, onRetry: () -> Unit) {
    val density = LocalDensity.current
    var room by remember { mutableIntStateOf(0) }
    AnimatedContent(
        shown,
        Modifier.fillMaxWidth(),
        transitionSpec = {
            (fadeIn(tween(220, delayMillis = 60)) togetherWith fadeOut(tween(150)))
                .using(SizeTransform { _, _ -> spring(dampingRatio = 1f, stiffness = 500f) })
        },
        label = "departures",
    ) { day ->
        if (day == null) Box(
            Modifier.fillMaxWidth().heightIn(min = with(density) { room.toDp() }).padding(vertical = K.gap3),
            contentAlignment = Alignment.Center,
        ) { LoadingPulse(T("Finding matching departures", "מחפשים יציאות מתאימות")) }
        else Column(Modifier.fillMaxWidth().onSizeChanged { room = it.height }) {
            if (day.times.isNotEmpty()) ListGroup(Modifier.padding(top = K.gap3)) {
                day.times.forEach { t ->
                    row {
                        ListRow(
                            if (Times.date(t) == Times.date(now).plusDays(day.day.toLong())) clockFormat().format(Date(t * 1000)) else departureLabel(t, now),
                            onClick = { onPick(t) }, chevron = false,
                            trailing = { if (t == chosen) Icon(Icons.Rounded.Check, contentDescription = null, tint = K.accentInk, modifier = Modifier.size(20.dp)) },
                        )
                    }
                }
            }
            if (day.failed) {
                NoteCard(T("Couldn't check the timetable. Try again.", "לא הצלחנו לבדוק את לוח הזמנים. נסו שוב."), Modifier.padding(top = K.gap3))
                KavButton(T("Try again", "נסו שוב"), onRetry, Modifier.padding(top = K.gap2), style = ButtonStyle.Secondary)
            } else if (day.times.isEmpty()) NoteCard(T("No matching departure on this day.", "אין יציאה מתאימה ביום הזה."), Modifier.padding(top = K.gap3))
        }
    }
}

// A note the rider must read before saving, unfolding with the gap above it so it takes the gap away with it.
@Composable
private fun Note(shown: Boolean, text: String) {
    Unfolding(shown) { NoteCard(text, Modifier.padding(top = K.gap3)) }
}

// A departure or a reminder as the sheet writes it: the clock alone today, the day before it on any other.
private fun departureLabel(epoch: Long, now: Long): String {
    val clock = clockFormat().format(Date(epoch * 1000))
    val days = ChronoUnit.DAYS.between(Times.date(now), Times.date(epoch)).toInt()
    return if (days == 0) clock else dayLabel(Calendar.getInstance(ISRAEL).apply { timeInMillis = now * 1000 }, days) + " · " + clock
}

// Whether Android would explain the notification permission before asking for it again.
private fun explains(ctx: android.content.Context): Boolean {
    var c = ctx
    while (c !is Activity && c is ContextWrapper) c = c.baseContext
    return Build.VERSION.SDK_INT >= 33 && (c as? Activity)?.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS) == true
}

private fun openNotificationSettings(ctx: android.content.Context) {
    runCatching { ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)) }
}
