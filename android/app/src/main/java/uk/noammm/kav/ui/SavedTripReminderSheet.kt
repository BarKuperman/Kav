@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package uk.noammm.kav.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uk.noammm.kav.LineAlerts
import uk.noammm.kav.SavedTripReminders
import uk.noammm.kav.data.SavedTripDeparture
import uk.noammm.kav.data.SavedTripReminderTimes as Times
import uk.noammm.kav.data.SavedTrips
import java.text.SimpleDateFormat
import java.util.Date
import java.util.TimeZone

private val minuteOptions = listOf(5, 10, 15, 30)

@Composable
internal fun SavedTripReminderSheet(entry: SavedTrips.Entry, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val saved = remember(entry.id) { SavedTripReminders.rule(ctx, entry.id) }
    var seconds by remember { mutableLongStateOf(System.currentTimeMillis() / 1000) }
    LaunchedEffect(Unit) { while (true) { delay(1000); seconds = System.currentTimeMillis() / 1000 } }
    var departure by remember(entry.id) {
        mutableLongStateOf((saved?.next?.takeIf { it > 0 } ?: entry.journey.trip.dep).takeIf {
            entry.journey.trip.rides.isNotEmpty() && Times.canSet(it, saved?.minutes ?: 15, seconds)
        } ?: 0L)
    }
    var minuteText by remember(entry.id) { mutableStateOf((saved?.minutes ?: 15).toString()) }
    var custom by remember(entry.id) { mutableStateOf(saved?.minutes?.let { it !in minuteOptions } == true) }
    var repeat by remember(entry.id) { mutableStateOf(saved?.repeat == true) }
    var picking by remember(entry.id) { mutableStateOf(false) }
    var options by remember(entry.id) { mutableStateOf<SavedTripDeparture.Result?>(null) }
    var loading by remember(entry.id) { mutableStateOf(false) }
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
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = SavedTripReminders.allowed(ctx) }
    val minutes = minuteText.toIntOrNull() ?: 0
    val validTime = minutes in 1..1440 && Times.canSet(departure, minutes, seconds)
    val validDay = !repeat || departure == 0L || Times.repeatsOn(Times.date(departure))
    val server = saved?.server?.takeIf { it.isNotEmpty() } ?: SavedTripDeparture.plannerAddress(entry.journey)
    val showPending = departure == 0L && saved?.repeat == true
    val editPending = showPending && repeat && minutes in 1..1440
    fun load(whenSec: Long) {
        loading = true; options = null
        scope.launch {
            try {
                options = withContext(Dispatchers.IO) { SavedTripDeparture.search(entry.journey, whenSec, server) }
            } finally { loading = false }
        }
    }
    fun choice() {
        picking = true
        if (!loading && options == null) load(seconds + 60)
    }
    Sheet(onDismiss) { close ->
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(K.gap3)) {
        SheetHeader(T("Trip reminder", "תזכורת לנסיעה"), { close(onDismiss) }, entry.journey.toLabel)
        ListRow(T("Planned departure", "יציאה מתוכננת"), value = if (departure > 0) reminderTime(departure) else T("Choose", "בחירה"),
            // Beside a date and time the title takes a second line rather than being cut.
            onClick = { choice() }, titleMaxLines = 2)
        if (picking) {
            val original = entry.journey.trip.dep.takeIf { entry.journey.trip.rides.isNotEmpty() && it > seconds }
            val found = (options as? SavedTripDeparture.Result.Found)?.routes.orEmpty().map { it.trip.dep }
            val choices = (listOfNotNull(original) + found).distinctBy { it / 60 }.filter { it > seconds && (!repeat || Times.repeatsOn(Times.date(it))) }.sorted()
            // One matching departure a reminder can still be set for needs no tap: it becomes the chosen one.
            // Zero or several settable ones are the rider's to pick (never while a departure is already chosen,
            // so reopening the row still shows the list).
            LaunchedEffect(choices, loading, minutes) {
                val only = if (!loading) Times.autoPick(choices, minutes, seconds) else null
                if (picking && departure == 0L && only != null) { departure = only; picking = false; savingError = false }
            }
            if (departure == 0L && choices.size > 1) NoteCard(T("Several departures match. Choose one.", "נמצאו כמה יציאות מתאימות. בחרו אחת."))
            choices.forEach { candidate ->
                ListRow(reminderTime(candidate), onClick = { departure = candidate; picking = false; savingError = false }, chevron = false)
            }
            if (loading) LoadingPulse(T("Finding matching departures", "מחפשים יציאות מתאימות"), Modifier.fillMaxWidth().padding(top = K.gap2, bottom = K.gap2))
            else if (options == SavedTripDeparture.Result.Unavailable) NoteCard(T("Couldn't check the timetable. Try again.", "לא הצלחנו לבדוק את לוח הזמנים. נסו שוב."))
            else if (choices.isEmpty()) NoteCard(T("No matching departure found for this search.", "לא נמצאה יציאה מתאימה בחיפוש הזה."))
            if (!loading) {
                if (options == SavedTripDeparture.Result.Unavailable) KavButton(T("Try again", "נסו שוב"), { load(seconds + 60) }, style = ButtonStyle.Secondary)
                if (SavedTripDeparture.canSearch(entry.journey)) KavButton(T("Search another date", "חיפוש בתאריך אחר"), {
                    val today = Times.date(seconds)
                    val calendar = java.util.Calendar.getInstance(TimeZone.getTimeZone(Times.zone)).apply { timeInMillis = seconds * 1000 }
                    android.app.DatePickerDialog(ctx, { _, y, m, d ->
                        val date = java.time.LocalDate.of(y, m + 1, d)
                        val start = Times.on(date, java.time.LocalTime.MIDNIGHT)
                        load(maxOf(start, seconds + 60))
                    }, today.year, today.monthValue - 1, today.dayOfMonth).apply { datePicker.minDate = calendar.timeInMillis }.show()
                }, style = ButtonStyle.Plain)
            }
        }
        Text(T("How many minutes before departure?", "כמה דקות לפני היציאה?"), style = K.type.bodyStrong)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            minuteOptions.forEach { m -> KavChip(m.toString(), selected = !custom && minutes == m, onClick = { custom = false; minuteText = m.toString(); savingError = false }) }
            KavChip(T("Other", "אחר"), custom, { custom = true })
        }
        if (custom) OutlinedTextField(minuteText, { minuteText = it.filter(Char::isDigit).take(4); savingError = false },
            label = { Text(T("Minutes (1 to 1440)", "דקות (1 עד 1440)")) }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), isError = minutes !in 1..1440)
        SwitchRow(T("Repeat Sunday to Thursday", "חזרה בימים א׳ עד ה׳"), repeat) { repeat = it; savingError = false }
        if (repeat) NoteCard(T("On days without a matching departure, Kav skips the reminder.", "אם אין יציאה מתאימה באותו יום, לא תישלח תזכורת."))
        if (departure > 0L && !validTime && minutes in 1..1440) NoteCard(T("That reminder time has passed. Pick a later departure or fewer minutes.", "מועד התזכורת כבר עבר. בחרו יציאה מאוחרת יותר או פחות דקות."))
        if (!validDay) NoteCard(T("Choose a departure from Sunday to Thursday for a repeating reminder.", "לתזכורת שחוזרת בכל שבוע, בחרו יציאה בימים א׳ עד ה׳."))
        if (repeat && !SavedTripDeparture.canSearch(entry.journey)) NoteCard(T("Kav can't check this route for future days.", "לKav אין אפשרות לבדוק את המסלול הזה לימים הבאים."))
        if (validTime && validDay) Text(T("Next reminder: ", "התזכורת הבאה: ") + reminderTime(Times.at(departure, minutes)), style = K.type.body)
        if (showPending) NoteCard(if (saved?.unverified == true) T("The next departure couldn't be verified yet.", "לא ניתן עדיין לאמת את היציאה הבאה.")
            else T("Waiting for the next matching departure.", "ממתינים ליציאה המתאימה הבאה."))
        if (!allowed) {
            NoteCard(T("Android notifications are blocked. Turn them on to schedule a reminder.", "ההתראות חסומות בAndroid. הפעילו אותן כדי לקבוע תזכורת."))
            KavButton(T("Allow notifications", "לאפשר התראות"), {
                if (Build.VERSION.SDK_INT >= 33 && ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                    ask.launch(Manifest.permission.POST_NOTIFICATIONS)
                else openNotificationSettings(ctx)
            }, style = ButtonStyle.Secondary, wide = true)
            KavButton(T("Open notification settings", "פתיחת הגדרות ההתראות"), { openNotificationSettings(ctx) }, style = ButtonStyle.Plain, wide = true)
        } else if (!exact) {
            NoteCard(T("Android may delay the reminder without exact alarm access.", "בלי הרשאה לשעונים מעוררים, Android עלולה לעכב את התזכורת."))
            KavButton(T("Allow exact alarms", "לאפשר שעונים מעוררים"), {
                runCatching { ctx.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + ctx.packageName))) }
            }, style = ButtonStyle.Plain, wide = true)
        }
        if (savingError) NoteCard(T("Couldn't save the reminder. Check the time and notification permission.", "לא הצלחנו לשמור את התזכורת. בדקו את השעה ואת הרשאת ההתראות."))
        KavButton(T("Save reminder", "שמירת התזכורת"), {
            val ok = if (editPending) SavedTripReminders.updatePending(ctx, entry.id, minutes)
                else SavedTripReminders.save(ctx, entry.id, SavedTripReminders.Rule(departure, minutes, repeat, server = server))
            if (ok) close(onDismiss) else savingError = true
        }, enabled = allowed && (editPending || (validTime && validDay && (!repeat || (SavedTripDeparture.canSearch(entry.journey) && server.isNotEmpty())))), wide = true)
        if (saved != null) KavButton(T("Remove reminder", "הסרת התזכורת"), {
            SavedTripReminders.remove(ctx, entry.id); close(onDismiss)
        }, style = ButtonStyle.Destructive, wide = true)
        }
    }
}

internal fun reminderTime(epoch: Long): String {
    val date = SimpleDateFormat("EEE, d MMM", T.locale).apply { timeZone = TimeZone.getTimeZone(Times.zone) }
    val at = Date(epoch * 1000)
    return date.format(at) + " · " + clockFormat().format(at)
}

private fun openNotificationSettings(ctx: android.content.Context) {
    runCatching { ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)) }
}
