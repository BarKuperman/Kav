@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package uk.noammm.kav.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import uk.noammm.kav.KavModel
import uk.noammm.kav.data.KavPlan
import uk.noammm.kav.data.LastRide
import uk.noammm.kav.data.LineAlert
import uk.noammm.kav.data.Net
import uk.noammm.kav.data.PlanRequest
import uk.noammm.kav.data.Source
import uk.noammm.kav.data.Transit
import uk.noammm.kav.data.plannerFor
import uk.noammm.kav.data.stopKey
import uk.noammm.kav.data.shownName
import uk.noammm.kav.requestLocationOnce
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.abs

// Line alerts at a stop: the ones set there, and a new one's lines, days and hours. Every choice is a tap: lines and
// days are toggles that fill when on, and the hours turn on wheels under the time being set, no keyboard.
@Composable
internal fun AlertSheet(model: KavModel, net: Net, stop: Int, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val key = net.stopKey(stop)
    val numbers = remember(stop) { net.linesAt(stop) }
    // A train station numbers no line: its trains are chosen by where they end.
    // Not only where they end: any station they call at after this one, since a rider may want the trains to a station in between.
    val ends = remember(stop) { if (numbers.isEmpty()) net.stationsAfter(stop) else emptyList() }
    var lines by remember(stop) { mutableStateOf(emptySet<String>()) }
    var toward by remember(stop) { mutableStateOf(emptySet<Int>()) }
    var days by remember { mutableIntStateOf(LineAlert.WEEKDAYS) }
    var from by remember { mutableIntStateOf(8 * 60) }
    var to by remember { mutableIntStateOf(9 * 60) }
    // What the alert does: the next rides' times through the hours, when to leave for each, or a warning before the last.
    var kind by remember { mutableStateOf(LineAlert.Kind.TIMES) }
    // How far before the last ride its warning goes up; the rider's choice.
    var warnMin by remember { mutableIntStateOf(20) }
    // Whether an alert before the last ride says when to leave for it too.
    var leaveNow by remember { mutableStateOf(false) }
    // The walk to the stop in minutes, for an alert of when to leave; 0 until it's measured or chosen.
    var walk by remember(stop) { mutableIntStateOf(0) }
    // Whether those minutes are the walk from where the rider is, as just measured.
    var walkFromHere by remember(stop) { mutableStateOf(false) }
    // Whether they are the ones the alert being changed was kept with, so nothing is measured for it.
    var walkKept by remember { mutableStateOf(false) }
    var walkInfo by remember { mutableStateOf(false) }
    // What is on the wheels: 0 from, 1 until, 2 the walk, null none. last keeps the hour's while its wheels fold away.
    var editing by remember { mutableStateOf<Int?>(null) }
    // The alert being changed, by its id, null while a new one is made.
    var changing by remember { mutableStateOf<Long?>(null) }
    var last by remember { mutableIntStateOf(0) }
    fun clear() {
        changing = null
        walkKept = false
        lines = emptySet()
        toward = emptySet()
        editing = null
    }
    fun change(a: LineAlert) {
        changing = a.id
        lines = a.lines.toSet()
        // The stations the rider picked; an alert made before that was kept has only where its trains end.
        val chosen = a.picked.ifEmpty { a.toward }
        toward = ends.filter { e -> chosen.any { it.name == net.name[e] } }.toSet()
        days = a.days
        from = a.from
        to = a.to
        kind = a.kind
        warnMin = a.warnMin
        leaveNow = a.leaveNow
        // Its own minutes, not measured again from wherever it's being changed.
        walkKept = a.kind == LineAlert.Kind.LEAVE || a.leaveNow
        if (walkKept) { walk = a.walkMin; walkFromHere = false }
        editing = null
    }
    fun edit(which: Int) {
        if (editing == which) editing = null else { editing = which; if (which < 2) last = which }
    }
    // Whether the alert says when to leave: for each ride in its hours, or for the last ride.
    val leaves = kind == LineAlert.Kind.LEAVE || kind == LineAlert.Kind.LAST && leaveNow
    // Choosing when to leave measures the walk from where the rider is, once. With no location or no answer the minutes
    // are theirs to choose, and the wheel opens for them.
    LaunchedEffect(leaves && walk == 0) {
        if (!leaves || walk != 0) return@LaunchedEffect
        val measured = measuredWalk(ctx, net.lat[stop] to net.lon[stop])
        if (measured != null) { walk = measured; walkFromHere = true } else { walk = 10; editing = 2 }
    }
    // Android 12 and up let an app set an alarm to the minute only when asked; without it the alert is refreshed late.
    // Asked once, after notifications are allowed, so the two never open at once. Kav says why first; going on opens
    // Android's page, and Not now leaves the alert refreshed a little late.
    val askExact = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        uk.noammm.kav.LineAlerts.reschedule(ctx)
        uk.noammm.kav.LeaveNow.reschedule(ctx)
    }
    var explainExact by remember { mutableStateOf(false) }
    fun allowExact() {
        if (Build.VERSION.SDK_INT >= 31 && !uk.noammm.kav.LineAlerts.exactAllowed(ctx) && !uk.noammm.kav.Prefs.exactAsked(ctx)) {
            uk.noammm.kav.Prefs.setExactAsked(ctx)
            explainExact = true
        }
    }
    fun openExact() {
        runCatching {
            askExact.launch(
                android.content.Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, android.net.Uri.parse("package:" + ctx.packageName)),
            )
        }
    }
    // A sheet in a window of its own, so it sits over the alert sheet rather than inside it.
    if (explainExact) Sheet({ explainExact = false }, scrolls = false) { close ->
        Text(T("Let Kav set alarms?", "לאפשר לKav להגדיר שעונים מעוררים?"), style = K.type.title, color = K.text)
        Spacer(Modifier.height(K.gap2))
        Text(T("Alerts then refresh on the minute.", "כך ההתראות מתעדכנות בדיוק בזמן."), style = K.type.body, color = K.textSecondary)
        Spacer(Modifier.height(K.gap4))
        KavButton(T("Continue", "להמשיך"), onClick = { close { explainExact = false; openExact() } }, wide = true)
        Spacer(Modifier.height(K.gap2))
        KavButton(T("Not now", "לא עכשיו"), onClick = { close { explainExact = false } }, style = ButtonStyle.Secondary, wide = true)
    }
    // Let post notifications, the alarm that was left off for them is set.
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            uk.noammm.kav.LineAlerts.reschedule(ctx); uk.noammm.kav.LastBus.reschedule(ctx); uk.noammm.kav.LeaveNow.reschedule(ctx)
            allowExact()
        }
    }
    BottomSheet(onDismiss, scrolls = true) { close ->
        SheetHeader(T("Line alerts", "התראות קווים"), { close(onDismiss) }, subtitle = net.stopName(stop))
        // Everything under the heading is a part (stop.alerts), told which stop.
        KavPart("stop.alerts", stop, { stopArgs(net, stop) }) {
        val set = model.lineAlerts.filter { it.stop == key }
        if (set.isNotEmpty()) {
            Spacer(Modifier.height(K.gap3))
            ListGroup {
                set.forEach { a ->
                    row {
                        ListRow(
                            alertWhat(a), subtitle = alertWhen(a), chevron = false,
                            value = if (changing == a.id) T("Editing", "בעריכה") else null,
                            // A station's name wraps rather than being cut by "Editing".
                            titleMaxLines = 2,
                            onClick = { if (changing == a.id) clear() else change(a) },
                            trailing = {
                                KavIconButton(
                                    Icons.Rounded.DeleteOutline, T("Delete this alert", "מחיקת ההתראה"),
                                    { if (changing == a.id) clear(); model.saveAlerts(ctx, model.lineAlerts.filter { it.id != a.id }) }, size = 40.dp,
                                )
                            },
                        )
                    }
                }
            }
        }
        if (numbers.isEmpty() && ends.isEmpty()) {
            Spacer(Modifier.height(K.gap3))
            NoteCard(T("Nothing leaves from here to be alerted of.", "מכאן לא יוצא דבר שאפשר לקבל עליו התראה."))
        } else {
            Spacer(Modifier.height(K.gap5))
            KavSegmented(
                listOf(T("Next rides", "נסיעות קרובות"), T("When to leave", "מתי לצאת"), T("Last ride", "נסיעה אחרונה")),
                kind.ordinal, { kind = LineAlert.Kind.entries[it]; editing = null },
            )
            // The walk, right under the choice that asks for it: it shows what the choice did, with what it sent.
            val walkRow = @Composable {
                Column {
                    Row(Modifier.fillMaxWidth().padding(top = K.gap2), verticalAlignment = Alignment.CenterVertically) {
                        WalkButton(
                            if (walkFromHere) T("Walk from here", "הליכה מכאן") else T("Walk to the stop", "הליכה לתחנה"),
                            walk, editing == 2, Modifier.weight(1f),
                        ) {
                            // Tapped while it's still being measured: the rider's own choice instead.
                            if (walk == 0) walk = 10
                            edit(2)
                        }
                        // An alert changed with the walk it has measures nothing, so there is nothing to say of it.
                        if (!walkKept) InfoButton(walkInfo, T("the walk", "ההליכה")) { walkInfo = !walkInfo }
                    }
                    InfoNote(
                        walkInfo && !walkKept,
                        if (KavPlan.source == Source.OWN) T(
                            "Choosing this sends your location once to your own server's trip planner, to measure the walk to the stop.",
                            "הבחירה הזו שולחת את המיקום שלכם פעם אחת למתכנן המסלולים של השרת שלכם, כדי למדוד את ההליכה לתחנה.",
                        ) else T(
                            "Choosing this sends your location once to Kav's trip planner, to measure the walk to the stop.",
                            "הבחירה הזו שולחת את המיקום שלכם פעם אחת למתכנן המסלולים של Kav, כדי למדוד את ההליכה לתחנה.",
                        ),
                        Modifier.padding(top = K.gap2),
                    )
                    Unfolding(editing == 2) {
                        WalkWheel(walk.coerceAtLeast(1)) { if (it != walk) { walk = it; walkFromHere = false } }
                    }
                }
            }
            Unfolding(kind == LineAlert.Kind.LEAVE) { walkRow() }
            if (numbers.isEmpty()) {
                Heading(T("Trains to", "רכבות אל"))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(K.gap2), verticalArrangement = Arrangement.spacedBy(K.gap2)) {
                    ends.forEach { e ->
                        KavChip(net.stopName(e), e in toward, { toward = if (e in toward) toward - e else toward + e }, check = true)
                    }
                }
            } else Heading(T("Lines", "קווים"))
            if (numbers.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(K.gap2), verticalArrangement = Arrangement.spacedBy(K.gap2)) {
                numbers.forEach { n ->
                    KavChip(n, n in lines, { lines = if (n in lines) lines - n else lines + n }, Modifier.semantics { contentDescription = T("Line $n", "קו $n") }, check = true)
                }
            }
            Heading(T("Days", "ימים"))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (d in 0..6) DayToggle(dayName(d), days and (1 shl d) != 0, Modifier.weight(1f)) { days = days xor (1 shl d) }
            }
            // What the kind asks for comes and goes as the kind is chosen.
            Unfolding(kind == LineAlert.Kind.LAST) {
                Column {
                    Heading(T("Minutes before", "כמה דקות לפני"))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (m in listOf(10, 15, 20, 30, 45)) DayToggle("$m", warnMin == m, Modifier.weight(1f)) { warnMin = m }
                    }
                    SwitchField(T("Also when to leave", "גם מתי לצאת"), leaveNow, Modifier.padding(top = K.gap3)) {
                        leaveNow = it
                        if (editing == 2) editing = null
                    }
                    Unfolding(leaveNow) { walkRow() }
                }
            }
            Unfolding(kind != LineAlert.Kind.LAST) {
                Column {
                    Heading(T("Hours", "שעות"))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(K.gap2)) {
                        TimeButton(T("From", "משעה"), from, editing == 0, Modifier.weight(1f)) { edit(0) }
                        TimeButton(T("Until", "עד שעה"), to, editing == 1, Modifier.weight(1f)) { edit(1) }
                    }
                    Unfolding(editing == 0 || editing == 1) {
                        key(last) {
                            // Moving the start carries the end along, so the window keeps its length, as a calendar does.
                            TimeWheels(if (last == 0) from else to) { m ->
                                if (last == 0) { to = Math.floorMod(to + m - from, 1440); from = m } else to = m
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(K.gap5))
            // The walk still being measured: the button waits for it.
            val measuring = leaves && walk == 0
            val ready = (lines.isNotEmpty() || toward.isNotEmpty()) && days != 0 && !measuring
            // Until it can be added, it says what's missing.
            KavButton(
                when {
                    lines.isEmpty() && toward.isEmpty() -> if (numbers.isEmpty()) T("Choose where to", "בחרו יעד") else T("Choose a line", "בחרו קו")
                    days == 0 -> T("Choose a day", "בחרו יום")
                    changing != null -> T("Save changes", "שמירת השינויים")
                    else -> T("Add alert", "הוספת התראה")
                },
                wide = true, enabled = ready, busy = measuring && (lines.isNotEmpty() || toward.isNotEmpty()) && days != 0,
                onClick = {
                        val chosen = ends.filter { it in toward }
                        // A station between here and the end is asked for by where its trains end.
                        val ending = chosen.flatMap { net.endsVia(stop, it) }.distinctBy { net.name[it] }
                        fun end(i: Int) = LineAlert.End(net.name[i], net.code[i], net.lat[i], net.lon[i])
                        val alert = LineAlert(
                            changing ?: System.currentTimeMillis(), key, net.stopName(stop), numbers.filter { it in lines }, days, from, to,
                            toward = ending.map(::end), picked = chosen.map(::end),
                            kind = kind, warnMin = warnMin, walkMin = walk.coerceAtLeast(1),
                            leaveNow = kind == LineAlert.Kind.LAST && leaveNow,
                        )
                        // Changing one keeps its place in the list.
                        model.saveAlerts(ctx, if (changing != null) model.lineAlerts.map { if (it.id == alert.id) alert else it } else model.lineAlerts + alert)
                        clear()
                        if (Build.VERSION.SDK_INT >= 33 &&
                            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                        ) ask.launch(Manifest.permission.POST_NOTIFICATIONS) else allowExact()
                },
            )
            ChangingText(
                when (kind) {
                    LineAlert.Kind.LAST -> when {
                        // The walk as long as the warning's lead: the time to leave is the one alert.
                        leaveNow && !LastRide.warnsFirst(true, walk, warnMin) -> if (numbers.isEmpty()) T(
                            "On those days, an alert comes when it's time to leave for the last train to these places.",
                            "בימים האלה תגיע התראה כשהגיע הזמן לצאת לרכבת האחרונה ליעדים האלה.",
                        ) else T(
                            "On those days, an alert comes when it's time to leave for the last bus of these lines.",
                            "בימים האלה תגיע התראה כשהגיע הזמן לצאת לאוטובוס האחרון של הקווים האלה.",
                        )
                        leaveNow -> if (numbers.isEmpty()) T(
                            "On those days, an alert comes $warnMin minutes before the last train to these places leaves, and another when it's time to leave.",
                            "בימים האלה תגיע התראה $warnMin דקות לפני שהרכבת האחרונה ליעדים האלה יוצאת, ועוד אחת כשהגיע הזמן לצאת.",
                        ) else T(
                            "On those days, an alert comes $warnMin minutes before the last bus of these lines leaves this stop, and another when it's time to leave.",
                            "בימים האלה תגיע התראה $warnMin דקות לפני שהאוטובוס האחרון של הקווים האלה יוצא מהתחנה, ועוד אחת כשהגיע הזמן לצאת.",
                        )
                        numbers.isEmpty() -> T(
                            "On those days, an alert comes $warnMin minutes before the last train to these places leaves.",
                            "בימים האלה תגיע התראה $warnMin דקות לפני שהרכבת האחרונה ליעדים האלה יוצאת.",
                        )
                        else -> T(
                            "On those days, an alert comes $warnMin minutes before the last bus of these lines leaves this stop.",
                            "בימים האלה תגיע התראה $warnMin דקות לפני שהאוטובוס האחרון של הקווים האלה יוצא מהתחנה.",
                        )
                    }
                    LineAlert.Kind.LEAVE -> if (numbers.isEmpty()) T(
                        "On those days and hours, an alert comes when it's time to leave for each train to these places.",
                        "בימים ובשעות האלה, תגיע התראה כשהגיע הזמן לצאת לכל רכבת ליעדים האלה.",
                    ) else T(
                        "On those days and hours, an alert comes when it's time to leave for each bus of these lines.",
                        "בימים ובשעות האלה, תגיע התראה כשהגיע הזמן לצאת לכל אוטובוס של הקווים האלה.",
                    )
                    LineAlert.Kind.TIMES -> if (numbers.isEmpty()) T(
                        "On those days and hours, the next trains to these places stay in your notifications.",
                        "בימים ובשעות האלה, הרכבות הבאות ליעדים האלה יופיעו בהתראות.",
                    ) else T(
                        "On those days and hours, the next buses of these lines stay in your notifications.",
                        "בימים ובשעות האלה, האוטובוסים הבאים של הקווים האלה יופיעו בהתראות.",
                    )
                },
                Modifier.padding(top = K.gap3),
            ) { NoteCard(it) }
        }
        }
    }
}

@Composable
private fun Heading(text: String) {
    Text(text, style = K.type.caption, modifier = Modifier.padding(top = K.gap5, bottom = K.gap2))
}

// A part of the sheet that is there for some choices only: it opens and closes in place with the sheet's own motion.
@Composable
private fun Unfolding(shown: Boolean, content: @Composable () -> Unit) {
    AnimatedVisibility(
        shown,
        enter = expandVertically(spring(dampingRatio = 1f, stiffness = 500f)) + fadeIn(tween(200, delayMillis = 60)),
        exit = shrinkVertically(spring(dampingRatio = 1f, stiffness = 500f)) + fadeOut(tween(120)),
    ) { content() }
}

// The walk from where the rider is to a place, in whole minutes rounded up, an hour at most: by Kav's own planner or
// the rider's own server, never an extension's. Null without a location or an answer.
private suspend fun measuredWalk(ctx: android.content.Context, to: Pair<Double, Double>): Int? {
    val planner = KavPlan.plannerOf(KavPlan.source) ?: return null
    val here = suspendCancellableCoroutine<Pair<Double, Double>?> { c ->
        // The first fix it gives is enough for a walk's minutes.
        val stop = requestLocationOnce(ctx, onFail = { if (c.isActive) c.resume(null) }) { if (c.isActive) c.resume(it) }
        c.invokeOnCancellation { stop() }
    } ?: return null
    val seconds = withContext(Dispatchers.IO) {
        runCatching {
            plannerFor(planner).plan(PlanRequest(here, to, 0L, Transit.TIME_DEPARTURE, emptyList(), false, settings = KavPlan.settings))
                // An itinerary that rides anything is not the walk to the stop.
                .plan.itineraries.firstOrNull { it.legs.isNotEmpty() && it.legs.all { l -> l.kind == Transit.LegKind.WALK } }
                ?.legs?.sumOf { (it.arr - it.dep).coerceAtLeast(0) }
        }.getOrNull()
    } ?: return null
    return ((seconds + 59) / 60).toInt().coerceIn(1, 60)
}

// A day of the week, as a chip is: filled with the accent while chosen. Seven share a row, so no chip's padding.
@Composable
private fun DayToggle(label: String, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val fill by animateColorAsState(if (on) K.accent else K.fill, tween(150), label = "dayFill")
    val ink by animateColorAsState(if (on) K.onAccent else K.textSecondary, tween(150), label = "dayInk")
    Box(
        modifier.height(40.dp).clip(K.capsule)
            .background(fill)
            .semantics { selected = on }
            .clickable(role = Role.Checkbox, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = K.type.subhead, color = ink, maxLines = 1)
    }
}

// One end of the hours, as a field is: what it's set to, outlined in the accent while its wheels are open.
@Composable
private fun TimeButton(label: String, minutes: Int, open: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.heightIn(min = 52.dp).clip(K.capsule).background(K.fill)
            .border(1.5.dp, if (open) K.accent else Color.Transparent, K.capsule)
            .semantics(mergeDescendants = true) { selected = open }
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = K.gap4),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = K.type.subhead, modifier = Modifier.weight(1f))
        Text(hhmm(minutes * 60), style = K.type.bodyStrong.tabular, color = if (open) K.accentInk else K.text)
    }
}

// A choice that is on or off, as a field of the sheet is: its name, and the switch the whole field flips.
@Composable
private fun SwitchField(label: String, on: Boolean, modifier: Modifier, onChange: (Boolean) -> Unit) {
    Row(
        modifier.heightIn(min = 52.dp).clip(K.capsule).background(K.fill)
            .semantics(mergeDescendants = true) {
                toggleableState = if (on) androidx.compose.ui.state.ToggleableState.On else androidx.compose.ui.state.ToggleableState.Off
            }
            .clickable(role = Role.Switch) { onChange(!on) }
            .padding(horizontal = K.gap4),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = K.type.subhead, modifier = Modifier.weight(1f))
        KavSwitch(on)
    }
}

// The walk to the stop, as an end of the hours is: its minutes, a turning arc while they are measured, outlined in the
// accent while its wheel is open. The label says when they are the walk from where the rider is.
@Composable
private fun WalkButton(label: String, minutes: Int, open: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.heightIn(min = 52.dp).clip(K.capsule).background(K.fill)
            .border(1.5.dp, if (open) K.accent else Color.Transparent, K.capsule)
            .semantics(mergeDescendants = true) { selected = open }
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = K.gap4),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ChangingText(label, Modifier.weight(1f)) { Text(it, style = K.type.subhead) }
        AnimatedContent(
            minutes == 0,
            transitionSpec = { fadeIn(tween(220, delayMillis = 60)) togetherWith fadeOut(tween(150)) }, label = "walk",
        ) { waiting ->
            if (waiting) Spinner(18.dp)
            else Text(T("$minutes min", "$minutes דק׳"), style = K.type.bodyStrong.tabular, color = if (open) K.accentInk else K.text)
        }
    }
}

private val WheelRow = 36.dp

// The walk's minutes, one to sixty, on a wheel as the hours are set.
@Composable
private fun WalkWheel(minutes: Int, onChange: (Int) -> Unit) {
    Box(Modifier.fillMaxWidth().padding(top = K.gap2), contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxWidth().height(WheelRow).clip(RoundedCornerShape(K.rTile)).background(K.fill))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(K.gap1)) {
            Wheel(60, minutes - 1, { "${it + 1}" }, T("Minutes of walking", "דקות הליכה"), loop = false) { onChange(it + 1) }
            Text(T("min", "דק׳"), style = K.type.body)
        }
    }
}

// An hour and a minute, five minutes apart, on wheels as a clock app sets them; AM and PM for anyone who asked for them.
@Composable
private fun TimeWheels(minutes: Int, onChange: (Int) -> Unit) {
    val hour = minutes / 60
    val minute = minutes % 60
    Box(Modifier.fillMaxWidth().padding(top = K.gap2), contentAlignment = Alignment.Center) {
        // The band the chosen time sits in.
        Box(Modifier.fillMaxWidth().height(WheelRow).clip(RoundedCornerShape(K.rTile)).background(K.fill))
        // Hours, then minutes, in either language.
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(K.gap1)) {
                if (Shown.twelveHour) {
                    Wheel(12, (hour + 11) % 12, { "${it + 1}" }, T("Hour", "שעה")) { i ->
                        onChange((((i + 1) % 12) + if (hour >= 12) 12 else 0) * 60 + minute)
                    }
                } else {
                    Wheel(24, hour, { "%02d".format(Locale.US, it) }, T("Hour", "שעה")) { h -> onChange(h * 60 + minute) }
                }
                Text(":", fontSize = 22.sp, color = K.text)
                Wheel(12, minute / 5, { "%02d".format(Locale.US, it * 5) }, T("Minute", "דקה")) { m -> onChange(hour * 60 + m * 5) }
                if (Shown.twelveHour) {
                    Wheel(2, if (hour >= 12) 1 else 0, { if (it == 0) "AM" else "PM" }, "AM PM", loop = false) { p ->
                        onChange((hour % 12 + 12 * p) * 60 + minute)
                    }
                }
            }
        }
    }
}

// count values on a wheel five rows high, the chosen one in the middle. A looping wheel starts halfway down a long run
// of repeats, so it turns either way as far as anyone will turn it.
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun Wheel(count: Int, index: Int, label: (Int) -> String, description: String, loop: Boolean = true, onIndex: (Int) -> Unit) {
    val picked by rememberUpdatedState(onIndex)
    val total = if (loop) count * 400 else count
    val state = rememberLazyListState(initialFirstVisibleItemIndex = if (loop) count * 200 + index else index)
    val centre by remember {
        derivedStateOf {
            val info = state.layoutInfo
            val mid = (info.viewportStartOffset + info.viewportEndOffset) / 2
            info.visibleItemsInfo.minByOrNull { abs(it.offset + it.size / 2 - mid) }?.index ?: state.firstVisibleItemIndex
        }
    }
    val haptic = LocalHapticFeedback.current
    LaunchedEffect(state) {
        snapshotFlow { centre }.drop(1).distinctUntilChanged().collect {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            picked(it % count)
        }
    }
    val scope = rememberCoroutineScope()
    LazyColumn(
        Modifier.width(64.dp).height(WheelRow * 5)
            .semantics { contentDescription = description; stateDescription = label(centre % count) },
        state = state,
        flingBehavior = rememberSnapFlingBehavior(state),
        contentPadding = PaddingValues(vertical = WheelRow * 2),
    ) {
        items(total) { i ->
            val away = abs(i - centre)
            Box(
                Modifier.fillMaxWidth().height(WheelRow)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                        scope.launch { state.animateScrollToItem(i) }
                    }
                    .graphicsLayer { alpha = when (away) { 0 -> 1f; 1 -> .55f; else -> .25f } },
                contentAlignment = Alignment.Center,
            ) {
                Text(label(i % count), fontSize = if (away == 0) 22.sp else 19.sp, color = K.text)
            }
        }
    }
}

private fun dayName(d: Int): String =
    if (T.rtl) listOf("א׳", "ב׳", "ג׳", "ד׳", "ה׳", "ו׳", "ש׳")[d] else listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")[d]

// "Sun-Thu · 08:00-09:00": an alert's days and hours.
internal fun alertWhen(a: LineAlert): String {
    val on = (0..6).filter { a.days and (1 shl it) != 0 }
    val runs = on.size > 2 && on.last() - on.first() == on.size - 1
    val days = when {
        on.size == 7 -> T("Every day", "כל יום")
        runs -> "${dayName(on.first())}-${dayName(on.last())}"
        else -> on.joinToString(", ") { dayName(it) }
    }
    val walk = " · " + T("${a.walkMin} min walk", "${a.walkMin} דק׳ הליכה")
    if (a.kind == LineAlert.Kind.LAST) return days + " · " +
        T("${a.warnMin} min before the last ride", "${a.warnMin} דקות לפני הנסיעה האחרונה") + if (a.leaveNow) walk else ""
    // The hours as one left-to-right piece: with AM and PM, Hebrew put the later time first ("9:00 AM-8:00 AM").
    val hours = "$days · ${T.ltr("${hhmm(a.from * 60)}-${hhmm(a.to * 60)}")}"
    return if (a.kind == LineAlert.Kind.LEAVE) hours + walk else hours
}

// "12, 18", or "To Tel Aviv Center" at a station: what an alert is for.
internal fun alertWhat(a: LineAlert): String =
    if (a.toward.isNotEmpty()) T("To ", "אל ") + a.stations.joinToString(", ") { shownName(it.name) } else a.lines.joinToString(", ")

// "12, 18 · Sun-Thu · 08:00-09:00": its lines, days and hours.
internal fun alertSummary(a: LineAlert): String = "${alertWhat(a)} · ${alertWhen(a)}"

// The numbered lines leaving a stop, in number order.
internal fun Net.linesAt(stop: Int): List<String> {
    val out = HashSet<String>()
    for (i in dStart[stop] until dStart[stop + 1]) rShort[tripRoute[tripOf(dConn[i])]].takeIf { it.isNotBlank() }?.let(out::add)
    return out.sortedWith(compareBy({ it.takeWhile(Char::isDigit).toIntOrNull() ?: Int.MAX_VALUE }, { it }))
}

// Every station the trains leaving a stop call at after it, the most trains first: where a rider at a station may ask for
// trains to, whether it's where they end or a station on the way.
internal fun Net.stationsAfter(stop: Int): List<Int> {
    val trains = HashMap<String, Int>()
    val first = HashMap<String, Int>()
    for (i in dStart[stop] until dStart[stop + 1]) {
        val st = dConn[i]
        val trip = tripOf(st)
        val seen = HashSet<String>()
        for (k in st + 1 until tripStart[trip + 1]) {
            val s = stStop[k]
            if (name[s] == name[stop] || !seen.add(name[s])) continue
            trains[name[s]] = (trains[name[s]] ?: 0) + 1
            first.putIfAbsent(name[s], s)
        }
    }
    return trains.entries.sortedByDescending { it.value }.map { first.getValue(it.key) }
}

// Where the trains leaving a stop that call at a station after it end: what a live time is told by. The station itself
// when they end there.
internal fun Net.endsVia(stop: Int, via: Int): List<Int> {
    val out = LinkedHashMap<String, Int>()
    for (i in dStart[stop] until dStart[stop + 1]) {
        val st = dConn[i]
        val trip = tripOf(st)
        if ((st + 1 until tripStart[trip + 1]).none { name[stStop[it]] == name[via] }) continue
        val end = tripLast(trip)
        if (name[end] != name[stop]) out.putIfAbsent(name[end], end)
    }
    return out.values.toList()
}
