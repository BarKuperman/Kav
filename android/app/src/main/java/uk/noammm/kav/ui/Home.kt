package uk.noammm.kav.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.json.JSONObject
import uk.noammm.kav.ext.Slots
import uk.noammm.kav.ActiveJourney
import uk.noammm.kav.KavModel
import uk.noammm.kav.RecentTrip
import uk.noammm.kav.TicketStore
import uk.noammm.kav.data.Transit
import uk.noammm.kav.data.SavedTrips
import java.text.SimpleDateFormat
import java.util.Date
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.animateFloat

@Composable
internal fun HomeScreen(
    model: KavModel,
    recentTrips: List<RecentTrip>,
    onSearch: () -> Unit,
    onFavourite: (Transit.Place) -> Unit,
    onSetFavourite: (Favourite) -> Unit,
    onTrip: (RecentTrip) -> Unit,
    onSavedTrip: (SavedTrips.Entry) -> Unit,
    onResume: () -> Unit,
    onLatest: (ActiveJourney) -> Unit,
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val favourites = model.favourites
    var editing by remember { mutableStateOf<Favourite?>(null) }
    var creating by remember { mutableStateOf(false) }
    var allTrips by remember { mutableStateOf(false) }
    var allSaved by remember { mutableStateOf(false) }
    val savedTrips = model.savedTrips
    var reminderFor by remember { mutableStateOf<SavedTrips.Entry?>(null) }
    androidx.activity.compose.BackHandler(allTrips || allSaved) { allTrips = false; allSaved = false }
    androidx.compose.animation.AnimatedContent(
        targetState = allTrips to allSaved, modifier = Modifier.fillMaxSize(),
        transitionSpec = { if (targetState.first || targetState.second) forward() else backward() }, label = "recentTrips",
    ) { (history, savedPage) ->
    if (savedPage) {
        // In the rider's own order, each row with its bell. A row opens its trip; Edit gives each row its X and, as the
        // saved stops have, a handle to move it by, so a trip is never removed by a tap that missed its row. Back ends
        // editing first.
        var arranging by remember { mutableStateOf(false) }
        androidx.activity.compose.BackHandler(arranging) { arranging = false }
        val arrange = rememberArranging(savedTrips.map { it.id }) { model.orderSavedTrips(ctx, it) }
        val rows = arrange.order.mapNotNull { id -> savedTrips.firstOrNull { it.id == id } }
        // The last one removed leaves nothing to list.
        LaunchedEffect(savedTrips.isEmpty()) { if (savedTrips.isEmpty()) allSaved = false }
        Column(Modifier.fillMaxSize().background(K.bg)) {
            ScreenHeader(T("Saved trips", "נסיעות שמורות"), back = { allSaved = false }) {
                ChangingText(if (arranging) T("Done", "סיום") else T("Edit", "עריכה")) {
                    Text(it, style = K.type.caption, color = K.accentInk,
                        modifier = Modifier.clip(K.capsule).clickable(role = Role.Button) { arranging = !arranging }
                            .heightIn(min = 48.dp).wrapContentHeight().padding(horizontal = K.gap2))
                }
            }
            LazyColumn(Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = K.gap4, end = K.gap4, top = K.gap2, bottom = K.gap6 + LocalBottomBarInset.current)) {
                items(rows.size, key = { rows[it].id }) { index ->
                    val entry = rows[index]
                    val lift = arrange.lift(entry.id)
                    Box(listMotion(quick = true, glide = arrange.held != entry.id).arranged(arrange, entry.id, lift)) {
                        SavedTripRow(
                            entry, Modifier.groupItem(first = index == 0, last = index == rows.lastIndex, inset = RECENT_INSET)
                                .background(K.surfaceRaised.copy(alpha = lift)),
                            onClick = if (arranging) null else ({ allSaved = false; onSavedTrip(entry) }),
                        ) {
                            if (arranging) {
                                Icon(Icons.Rounded.Close, contentDescription = T("Remove ${entry.journey.toLabel}", "הסרת ${entry.journey.toLabel}"), tint = K.textTertiary,
                                    modifier = Modifier.size(48.dp).clip(CircleShape)
                                        .clickable(role = Role.Button) { model.removeSavedTrip(ctx, entry.id) }.padding(12.dp))
                                if (rows.size > 1) ArrangeHandle(arrange, entry.id, entry.journey.toLabel)
                            } else SavedTripBell(entry) { reminderFor = entry }
                        }
                    }
                }
            }
        }
        return@AnimatedContent
    }
    if (history) {
        Column(Modifier.fillMaxSize().background(K.bg)) {
            ScreenHeader(T("Recent trips", "נסיעות אחרונות"), back = { allTrips = false })
            LazyColumn(Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = K.gap4, end = K.gap4, top = K.gap2, bottom = K.gap6 + LocalBottomBarInset.current)) {
                items(recentTrips.size) { index ->
                    Box(Modifier.groupItem(first = index == 0, last = index == recentTrips.lastIndex, inset = RECENT_INSET)) {
                        RecentTripRow(recentTrips[index]) { allTrips = false; onTrip(recentTrips[index]) }
                    }
                }
            }
        }
        return@AnimatedContent
    }
    fun save(list: List<Favourite>) = model.saveFavourites(ctx, list)
    // The rider's chosen extension Home body (ExtPages.kt), null when none is chosen.
    val ext = rememberExtHome(model)
    val recentNames = remember(recentTrips) {
        recentTrips.map { it.to.name.substringBefore("/").trim() }.filter { it.isNotBlank() }.distinct().take(2)
    }
    // The map at the top (MapPicture.kt), the glass of the places' tiles over it, and paying under Settings, which goes
    // with the map as the list scrolls.
    // The old Home (before 5.2's map), switched in Settings > Look (OldHome).
    remember { OldHome.load(ctx); HomeOrder.load(ctx) }
    val mapShown = ext == null && !OldHome.on && HomeMap.shown(ctx, model.here)
    val mapLiquid = rememberLiquidBackdrop()
    val payButton = !OldHome.on && (Shown.payments || PayMode.lost.isNotEmpty() || PayMode.offer)
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val payFade = with(LocalDensity.current) { 56.dp.toPx() }
    val payGone by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset >= payFade } }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            // No title: where to is what this screen is for, so it leads, with Settings beside it.
            FloatingTop(top = {
                // On a skin's topBar, with room under the field.
                Row(
                    Modifier.fillMaxWidth().topBar()
                        .padding(start = K.gap4, end = K.gap4, top = K.gap3, bottom = if (K.skin?.get("topBar") != null) K.gap3 else 0.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(K.gap3),
                ) {
                    Row(
                        Modifier.weight(1f).heightIn(min = 52.dp)
                            .then(K.skin?.get("field")?.let { Modifier.clip(RoundedCornerShape(K.rCard)).skin(it) } ?: Modifier.glassSurface(K.rCard))
                            .clickable(role = Role.Button, onClickLabel = T("Search destination", "חיפוש יעד"), onClick = onSearch)
                            .padding(horizontal = K.gap4),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(K.gap3),
                    ) {
                        Icon(Icons.Rounded.Search, contentDescription = null, tint = K.textTertiary, modifier = Modifier.size(20.dp))
                        WhereTo(recentNames, Modifier.weight(1f))
                    }
                    SettingsButton(model.update != null && Shown.updatePrompts) {
                        if (!uk.noammm.kav.ext.Actions.take(null, "settings.open") { org.json.JSONObject() }) model.settingsOpen = true
                    }
                }
                // Under Settings, taking no room from the list under the top.
                if (payButton && !payGone) Box(
                    Modifier.fillMaxWidth().padding(end = K.gap4)
                        .layout { m, c ->
                            val p = m.measure(c.copy(minHeight = 0))
                            layout(p.width, 0) { p.place(0, K.gap3.roundToPx()) }
                        }
                        .graphicsLayer {
                            val by = if (listState.firstVisibleItemIndex > 0) payFade else listState.firstVisibleItemScrollOffset.toFloat().coerceAtMost(payFade)
                            alpha = 1f - by / payFade
                        },
                    contentAlignment = Alignment.TopEnd,
                ) { PayButton() }
            }, estimate = K.gap3 + 52.dp, fade = 28.dp) { topSpace, backdrop ->
            LazyColumn(
                Modifier.fillMaxSize().then(backdrop).watchTouch(ext),
                state = listState,
                contentPadding = PaddingValues(start = K.gap4, end = K.gap4, top = topSpace + K.gap4,
                    bottom = K.gap6 + LocalBottomBarInset.current),
            ) {
                // An extension's Home body, under Kav's search, with the trip under way and the way back above it.
                val journey = model.activeJourney
                // From under the top to the places' tiles, which sit over its foot. A tap where it shows, above them, only
                // moves to the Live tab (Noam, 27 Nov 2026).
                if (mapShown) item(key = "map") {
                    HomeLiveMap(model, PaddingValues(top = topSpace, bottom = MAP_HEIGHT - MAP_WINDOW), Modifier
                        .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null,
                            role = Role.Button, onClickLabel = T("Open Live", "מעבר ללשונית בזמן אמת")) {
                            model.tab = uk.noammm.kav.Tab.Live
                        }
                        .layout { m, c ->
                            val side = K.gap4.roundToPx()
                            val above = (topSpace + K.gap4).roundToPx()
                            val p = m.measure(androidx.compose.ui.unit.Constraints.fixed(c.maxWidth + 2 * side, MAP_HEIGHT.roundToPx()))
                            layout(c.maxWidth, (MAP_WINDOW.roundToPx() - above).coerceAtLeast(0)) { p.place(-side, -above) }
                        }
                        .glassBackdrop(mapLiquid))
                } else if (payButton) item(key = "pay-room") { Spacer(Modifier.height(48.dp)) }
                if (ext != null && ext.covers(journey != null)) {
                    extHomeItems(model, ext, journey?.let { j -> { JourneyCard(model, j, onResume) } })
                    return@LazyColumn
                }
                ext?.let { extHomeStrip(it) }
                // Home's cards in the rider's order (HomeOrder.kt), each extension's card a card of its own. The map
                // and the places stay on top; the old look keeps the default order.
                val homeExt = homeSlotIds()
                // Extension tickets and their ride history stay on Home after the payment extension is switched off.
                // The card only with something in it: tickets or rides.
                val showPay = Shown.payments || PayMode.lost.isNotEmpty() || PayMode.offer
                // The places stay under the map, over its foot, whatever the order of the cards.
                item(key = "favourites") { KavPart("home.places", favourites, { JSONObject() }) {
                  CompositionLocalProvider(LocalLiquidBackdrop provides if (mapShown) mapLiquid else null) {
                    FavouriteStrip(
                        favourites,
                        // A trip to a saved place goes by the name it was saved under, with where it is under that.
                        onPick = { f -> f.place?.let { onFavourite(f.named(it)) } ?: onSetFavourite(f) },
                        onAdd = { creating = true },
                        onEdit = { editing = it },
                        horizontalPadding = 0.dp,
                        onReorder = { save(it) },
                        onRemove = { f -> save(favourites.filter { it.id != f.id }) },
                        glass = mapShown,
                    )
                  }
                } }
                fun section(id: String) {
                    when (id) {
                        // Each card comes, goes and moves with a fade and a glide: a trip starting or ending, the first recent trip.
                        HomeOrder.TRIP -> {
                            model.activeJourney?.let { journey -> item(key = "journey") {
                                KavPart("home.journey", journey, { JSONObject().put("trip", Slots.trip(journey.cutTrip(), journey.resolved)) }, ownGap = true) {
                                    Box(listMotion().padding(top = K.gap4)) { JourneyCard(model, journey, onResume) }
                                }
                            } }
                            if (model.activeJourney == null) item(key = "suggestions") {
                                KavPart("home.suggestions", Unit, { JSONObject() }, ownGap = true) { HomeSuggestions(model, onLatest, listMotion().padding(top = K.gap4)) }
                            }
                        }
                        // The bus the phone travels with, to follow (OnBus.kt).
                        HomeOrder.ON_BUS -> item(key = "on-bus") { OnBusCard(model, listMotion()) }
                        HomeOrder.PAYMENTS -> {
                            if ((showPay || TicketStore.kept.any { it.key.startsWith("ext:") } || TicketStore.history.any { it.key.startsWith("ext:") }) &&
                                (OldHome.on || TicketStore.kept.isNotEmpty() || TicketStore.history.isNotEmpty())) item(key = "payments") {
                                KavPart("home.pay", Unit, { JSONObject() }, ownGap = true) { PayCard(listMotion().padding(top = K.gap4), showPay) }
                            }
                        }
                        // Its caption and See all inside the card, as the suggestions card has its pages' captions.
                        HomeOrder.RECENT -> if (recentTrips.isNotEmpty()) item(key = "recent") { KavPart("home.recent", recentTrips, { JSONObject() }, ownGap = true) {
                            Column(listMotion().padding(top = K.gap4).fillMaxWidth().panel(K.rCard)
                                .animateContentSize(androidx.compose.animation.core.spring(dampingRatio = 1f, stiffness = 500f))) {
                                Row(Modifier.fillMaxWidth()) {
                                    Text(T("Recent trips", "נסיעות אחרונות"), style = K.type.caption, color = K.textSecondary,
                                        modifier = Modifier.weight(1f).padding(start = K.gap4, end = K.gap2, top = K.gap4, bottom = K.gap1))
                                    // As tall as the caption's row, so the trips sit where the suggestions card's rows do.
                                    if (recentTrips.size > 3) Text(
                                        T("See all", "הכול"), style = K.type.caption, color = K.accentInk,
                                        modifier = Modifier.clip(RoundedCornerShape(K.rTile)).clickable(role = Role.Button) { allTrips = true }
                                            .padding(start = K.gap2, end = K.gap4, top = K.gap4, bottom = K.gap1),
                                    )
                                }
                                recentTrips.take(if (model.activeJourney != null) 2 else 3).forEachIndexed { i, trip ->
                                    if (i > 0) Separator(RECENT_INSET)
                                    RecentTripRow(trip) { onTrip(trip) }
                                }
                            }
                        } }
                        // The trips the rider kept, the first few: the page with all of them is where one is removed
                        // and they are put in order, so the card always leads to it.
                        HomeOrder.SAVED -> if (savedTrips.isNotEmpty()) item(key = "saved") {
                            val shown = if (model.activeJourney != null) 2 else 3
                            Column(listMotion().padding(top = K.gap4).fillMaxWidth().panel(K.rCard)
                                .animateContentSize(androidx.compose.animation.core.spring(dampingRatio = 1f, stiffness = 500f))) {
                                Row(Modifier.fillMaxWidth()) {
                                    Text(T("Saved trips", "נסיעות שמורות"), style = K.type.caption, color = K.textSecondary,
                                        modifier = Modifier.weight(1f).padding(start = K.gap4, end = K.gap2, top = K.gap4, bottom = K.gap1))
                                    Text(
                                        T("See all", "הכול"), style = K.type.caption, color = K.accentInk,
                                        modifier = Modifier.clip(RoundedCornerShape(K.rTile)).clickable(role = Role.Button) { allSaved = true }
                                            .padding(start = K.gap2, end = K.gap4, top = K.gap4, bottom = K.gap1),
                                    )
                                }
                                savedTrips.take(shown).forEachIndexed { i, entry ->
                                    if (i > 0) Separator(RECENT_INSET)
                                    SavedTripRow(entry, onClick = { onSavedTrip(entry) }) { SavedTripBell(entry) { reminderFor = entry } }
                                }
                            }
                        }
                        else -> if (id.startsWith("ext:")) item(key = id) {
                            HomeSlot(model, id.removePrefix("ext:"), listMotion())
                        }
                    }
                }
                for (id in if (OldHome.on) HomeOrder.defaults(homeExt) else HomeOrder.order(HomeOrder.saved, homeExt)) section(id)
            }
            }
        }
    }

    // Follow's sheet, from the on-bus card in the list above (OnBus.kt).
    OnBusSheet(model)
    if (creating) FavouriteEditor(
        existing = null,
        onSave = { name, icon ->
            val fresh = Favourite("f${System.currentTimeMillis()}", name, icon, null)
            save(favourites + fresh)
            creating = false
            onSetFavourite(fresh)
        },
        onRemove = null,
        onDismiss = { creating = false },
    )
    editing?.let { f ->
        FavouriteEditor(
            existing = f,
            onSave = { name, icon ->
                save(favourites.map { if (it.id == f.id) it.copy(name = name, icon = icon) else it })
                editing = null
            },
            onRemove = if (f.id == Favourite.HOME) null else { { save(favourites.filter { it.id != f.id }); editing = null } },
            onDismiss = { editing = null },
            onChangePlace = { editing = null; onSetFavourite(f) },
        )
    }
    }
    // A saved trip's reminder, from its bell on Home's card or on the page of all saved trips.
    reminderFor?.let { SavedTripReminderSheet(it) { reminderFor = null } }
}

// Which look Home has, kept on the phone: the old one (before 5.2's map, the pay button under Settings and the pay card
// shown with nothing in it), or the new one. The default is the new.
internal object OldHome {
    var on by mutableStateOf(false)
    private var read = false
    private fun store(ctx: android.content.Context) = ctx.applicationContext.getSharedPreferences("home-look", android.content.Context.MODE_PRIVATE)
    fun load(ctx: android.content.Context) {
        if (read) return
        read = true
        on = store(ctx).getBoolean("old", false)
    }
    fun set(ctx: android.content.Context, value: Boolean) {
        on = value
        store(ctx).edit().putBoolean("old", value).apply()
    }
}

// Home's map, tall from under the top, and where the places' tiles start over it.
private val MAP_HEIGHT = 300.dp
private val MAP_WINDOW = 196.dp

// The name a trip planned from the rider's own position is saved with (DirectionsOnline), in either language.
internal val SAVED_STARTS = setOf("Saved start", "נקודת ההתחלה השמורה")

// Where a recent trip is planned from again: its start, or where the rider is now for one planned from where they were,
// as its row says.
internal fun recentStart(trip: RecentTrip): Transit.Place? = trip.from?.takeUnless { it.name in SAVED_STARTS }

// A recent trip's row: its separator starts under the text, past the clock.
private val RECENT_INSET = K.gap4 + 24.dp + K.gap3

@Composable
internal fun RecentTripRow(trip: RecentTrip, onClick: () -> Unit) {
    ListRow(
        trip.to.name,
        subtitle = trip.from?.name?.takeUnless { it in SAVED_STARTS }?.let { T("from $it", fromPlaceHe(it)) }
            ?: T("from Current location", "מהמיקום הנוכחי"),
        value = tripWhen(trip.at),
        leading = { Icon(Icons.Rounded.Schedule, contentDescription = null, tint = K.textTertiary, modifier = Modifier.size(24.dp)) },
        onClick = onClick,
        chevron = false,
    )
}

// A kept trip's row, a sibling of a recent trip's: where to, and under it in words the lines it takes, its start where
// that is not where the rider is (every such row would say it), and its reminder while one is on. No time: the trip is
// planned again for now when opened, and a bare time here would read as when it was kept. The place's name wraps in
// full, since two kept trips can differ only in how their names end. Each part keeps its words on one line, so a
// wrapped line breaks between parts.
@Composable
internal fun SavedTripRow(entry: SavedTrips.Entry, modifier: Modifier = Modifier, onClick: (() -> Unit)?, trailing: (@Composable () -> Unit)? = null) {
    val journey = entry.journey
    val (rule, active) = savedReminder(entry)
    ListRow(
        journey.toLabel, modifier,
        subtitle = savedTripLine(journey, rule?.takeIf { active }?.minutes),
        leading = { Icon(Icons.Rounded.Star, contentDescription = null, tint = K.textTertiary, modifier = Modifier.size(24.dp)) },
        trailing = trailing, onClick = onClick, chevron = false,
        subtitleMaxLines = Int.MAX_VALUE, titleMaxLines = Int.MAX_VALUE,
    )
}

// A kept trip's line under its name: its start where that is not where the rider is, its rides, and its reminder's minutes
// while one is on (reminder). Never empty: a trip with no ride is a walk, said with its minutes.
internal fun savedTripLine(journey: ActiveJourney, reminder: Int?): String {
    val start = journey.fromLabel.takeUnless { it in HERE || it in SAVED_STARTS }
    return listOfNotNull(
        start?.let { T("from $it", fromPlaceHe(it)) },
        ridesSaid(journey).ifBlank { null }
            ?: durMinutes(journey.trip.durationMin.coerceAtLeast(1)).let { T("Walk $it", "הליכה $it") }.replace(' ', '\u00A0'),
        reminder?.let { T("Reminder $it min before", "תזכורת $it דק׳ לפני").replace(' ', '\u00A0') },
    ).joinToString(" · ")
}

// A kept trip's rides in words, each as Kav names it, short enough for one line: a trip of one ride says every line that
// can take it ("Lines 62, 18 or 25", past three "Lines 74, 289 or 5 more"), a trip of several each ride's own line
// ("Line 55 · Line 186"). A train is "Train": its numbers are its trips', not a line riders know it by.
private fun ridesSaid(journey: ActiveJourney): String {
    val r = journey.resolved
    val rides = journey.trip.legs.filter { !it.pathway && it.kind in RIDDEN }
    return rides.joinToString(" · ") { ride ->
        if (ride.kind == Transit.LegKind.TAXI) return@joinToString T("Taxi", "מונית")
        if (ride.kind == Transit.LegKind.BIKE) return@joinToString T("Cycle", "רכיבה")
        val type = rideType(ride, r)
        val all = rideNumbers(ride, r).map { T.iso(it) }
        val numbers = when {
            modeOf(type) == Mode.TRAIN -> emptyList()
            rides.size > 1 -> all.take(1)
            all.size > 3 -> all.take(2) + T("${all.size - 2} more", "עוד ${all.size - 2}")
            else -> all
        }
        when {
            numbers.isEmpty() -> typeName(type)
            modeOf(type) != Mode.BUS || type == 711 -> lineDescription(type, orList(numbers))
            numbers.size == 1 -> T("Line ${numbers[0]}", "קו ${numbers[0]}")
            else -> T("Lines ${orList(numbers)}", "קווים ${orList(numbers)}")
        }.replace(' ', '\u00A0')
    }
}

private val RIDDEN = setOf(Transit.LegKind.RIDE, Transit.LegKind.TAXI, Transit.LegKind.BIKE)

// A kept trip's reminder, and whether it is on: set, allowed and still to ring.
@Composable
private fun savedReminder(entry: SavedTrips.Entry): Pair<uk.noammm.kav.SavedTripReminders.Rule?, Boolean> {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val revision = uk.noammm.kav.SavedTripReminders.revision.intValue
    val rule = remember(entry.id, revision) { uk.noammm.kav.SavedTripReminders.rule(ctx, entry.id) }
    return rule to (rule != null && uk.noammm.kav.SavedTripReminders.allowed(ctx) &&
        uk.noammm.kav.data.SavedTripReminderTimes.on(rule.next, rule.repeat))
}

// A kept trip's bell: the bell alone, no circle around it, as the current trip's play mark, filled in the accent while
// its reminder is on. Still a full 48 to the touch, over the row's padding, so the row is as tall as a recent trip's and
// the bell ends where their times do.
@Composable
private fun SavedTripBell(entry: SavedTrips.Entry, onClick: () -> Unit) {
    val (rule, active) = savedReminder(entry)
    val label = if (rule == null) T("Set reminder for ${entry.journey.toLabel}", "הגדרת תזכורת ל${entry.journey.toLabel}")
        else T("Edit reminder for ${entry.journey.toLabel}", "עריכת תזכורת ל${entry.journey.toLabel}")
    // The minutes are the row's to say (savedTripLine), so TalkBack hears them once.
    Box(
        Modifier.overlapsToMark(24.dp).size(48.dp).clip(CircleShape).semantics { contentDescription = label }
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(if (active) Icons.Rounded.Notifications else Icons.Rounded.NotificationsNone, contentDescription = null,
            tint = if (active) K.accentInk else K.textTertiary, modifier = Modifier.size(24.dp))
    }
}

// When a trip was searched, in Israel's time as every other time Kav shows, wherever the phone's clock is set to.
private fun tripWhen(at: Long): String {
    val now = java.util.Calendar.getInstance(ISRAEL)
    val then = java.util.Calendar.getInstance(ISRAEL).apply { timeInMillis = at }
    fun sameDay() = now.get(java.util.Calendar.YEAR) == then.get(java.util.Calendar.YEAR) &&
        now.get(java.util.Calendar.DAY_OF_YEAR) == then.get(java.util.Calendar.DAY_OF_YEAR)
    if (sameDay()) return clockFormat().format(Date(at))
    now.add(java.util.Calendar.DAY_OF_YEAR, -1)
    if (sameDay()) return T("Yesterday", "אתמול")
    return SimpleDateFormat("d MMM", T.locale).apply { timeZone = ISRAEL }.format(Date(at))
}

@Composable
private fun JourneyCard(model: KavModel, journey: ActiveJourney, onResume: () -> Unit) {
    PlannedPlatforms(journey.trip, journey.resolved)
    var now by remember { mutableLongStateOf(System.currentTimeMillis() / 1000) }
    LaunchedEffect(journey.trip) {
        while (true) {
            now = System.currentTimeMillis() / 1000
            kotlinx.coroutines.delay(15_000)
        }
    }
    val steps = remember(journey.trip, journey.fromLabel, journey.toLabel, journey.cut) {
        journey.steps()
    }
    val current = model.journeyStep.coerceIn(0, steps.lastIndex)
    val pager = rememberPagerState(initialPage = current) { steps.size }
    val scope = rememberCoroutineScope()
    LaunchedEffect(current) { pager.animateScrollToPage(current) }
    Column(
        Modifier.fillMaxWidth().panel(K.rCard).padding(vertical = K.gap4),
        verticalArrangement = Arrangement.spacedBy(K.gap3),
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = K.gap4), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(T("Current trip", "הנסיעה הנוכחית"), style = K.type.caption)
                Text(T("To ${journey.endLabel()}", "אל ${journey.endLabel()}"), style = K.type.headline,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            // Just the play mark, no circle around it; still a full 48 to the touch.
            Box(
                Modifier.size(48.dp).clip(CircleShape).semantics { contentDescription = T("Resume trip", "המשך נסיעה") }
                    .clickable(role = Role.Button, onClick = onResume),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = K.accentInk, modifier = Modifier.size(32.dp)) }
        }
        val ceiling = with(LocalDensity.current) { 230.dp.roundToPx() }
        val pageHeights = remember(steps) { mutableStateMapOf<Int, Int>() }
        HorizontalPager(
            state = pager,
            modifier = Modifier.pageSized(pager, pageHeights, ceiling, bottom = false),
            pageSpacing = K.gap4,
            verticalAlignment = Alignment.Top,
            beyondViewportPageCount = 1,
        ) { page ->
            Column(Modifier.fillMaxWidth().padding(horizontal = K.gap4).onSizeChanged { pageHeights[page] = it.height }.animateContentSize(androidx.compose.animation.core.spring(dampingRatio = 1f, stiffness = 500f))) {
                StepCard(steps[page], journey.resolved, active = page == current, now = now, chosen = journey.chosen,
                    fix = model.fix,
                    onChoose = { leg, option ->
                        model.activeJourney?.takeIf { it.trip === journey.trip }
                            ?.let { model.activeJourney = it.copy(chosen = it.chosen + (leg to option)) }
                    },
                    report = { model.openReport(it) },
                    // Paying for the ride as the trip's own page has it, an extension's ride.pay part too.
                    pay = Shown.payments,
                    tripArgs = { JSONObject().put("trip", uk.noammm.kav.ext.Slots.trip(journey.cutTrip(), journey.resolved)) },
                    navParts = false,
                    arrive = liveArrival(journey.cutTrip(), steps, current, journey.resolved, journey.chosen, model.fix, now))
            }
        }
        // The dots in the middle; back to the step on now, from another, at the end of the same row.
        Box(Modifier.fillMaxWidth().heightIn(min = 36.dp).padding(horizontal = K.gap3), contentAlignment = Alignment.Center) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                for (i in steps.indices) StepDot(looked = i == pager.currentPage, now = i == current)
            }
            androidx.compose.animation.AnimatedVisibility(
                pager.currentPage != current, Modifier.align(Alignment.CenterEnd),
                enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(180)),
                exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(120)),
            ) {
                KavIconButton(
                    Icons.Rounded.MyLocation, T("Back to the current step", "חזרה לשלב הנוכחי"),
                    { scope.launch { pager.animateScrollToPage(current) } }, tint = K.accentInk, size = 36.dp,
                )
            }
        }
    }
}

// How many times Kav has come to the front: counted by MainActivity, so the hint below plays once per opening and not
// on every return to the Home tab.
internal object Openings {
    var count by mutableIntStateOf(0)
    // The openings Kav's own popups may come in (StartPopups): its screen started anew, or Kav back after AWAY_MS out of
    // sight. A short visit to another app and back (paying in Rav-Pass, say) is not one, and neither is Kav's screen
    // brought back by Android as it was left (a turned phone, or Kav closed in the background meanwhile).
    var popups by mutableIntStateOf(0)
    const val AWAY_MS = 60 * 60_000L
    // When Kav last went out of sight, by the clock that doesn't jump with the time of day.
    var leftAt = 0L
    // False while the launch screen's arrow flies off: a popup's window would cut it short.
    var launched by mutableStateOf(true)
}

private object WhereToHint {
    var playedFor = -1
}

// "Where to?" types itself once each time Kav opens: it writes the words, erases them letter by letter, writes the
// two latest destinations the same way, then writes "Where to?" again and stays. Never while animations are off.
@Composable
private fun WhereTo(recent: List<String>, modifier: Modifier = Modifier) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val whereTo = T("Where to?", "לאן?")
    val opening = Openings.count
    var shown by remember { mutableStateOf(if (WhereToHint.playedFor == opening) whereTo else "") }
    var typing by remember { mutableStateOf(false) }
    LaunchedEffect(opening) {
        if (WhereToHint.playedFor == opening) { shown = whereTo; return@LaunchedEffect }
        WhereToHint.playedFor = opening
        val still = android.provider.Settings.Global.getFloat(
            ctx.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f,
        ) == 0f
        if (still) { shown = whereTo; return@LaunchedEffect }
        suspend fun write(words: String) {
            for (n in 1..words.length) { shown = words.take(n); kotlinx.coroutines.delay(70) }
        }
        suspend fun erase() {
            while (shown.isNotEmpty()) { shown = shown.dropLast(1); kotlinx.coroutines.delay(35) }
        }
        typing = true
        try {
            shown = ""
            kotlinx.coroutines.delay(300)
            write(whereTo)
            kotlinx.coroutines.delay(900)
            for (name in recent) {
                erase(); kotlinx.coroutines.delay(250)
                write(name); kotlinx.coroutines.delay(1100)
            }
            if (recent.isNotEmpty()) { erase(); kotlinx.coroutines.delay(250); write(whereTo) }
        } finally {
            shown = whereTo
            typing = false
        }
    }
    Row(modifier.clearAndSetSemantics { contentDescription = whereTo }, verticalAlignment = Alignment.CenterVertically) {
        // At rest it's the words in Kav's language now, which can change while Home stays up.
        Text(
            if (typing || shown.isEmpty()) shown else whereTo,
            style = K.type.body, color = K.textTertiary, maxLines = 1, overflow = TextOverflow.Clip,
        )
        if (typing) TypingCaret()
    }
}

// A thin blinking caret after the words while they type.
@Composable
private fun TypingCaret() {
    val blink = androidx.compose.animation.core.rememberInfiniteTransition(label = "caret")
    val on by blink.animateFloat(
        1f, 0f,
        androidx.compose.animation.core.infiniteRepeatable(
            androidx.compose.animation.core.tween(500, easing = { if (it < .5f) 0f else 1f }),
            androidx.compose.animation.core.RepeatMode.Reverse,
        ),
        label = "caretBlink",
    )
    Box(Modifier.padding(start = 1.dp).size(1.5.dp, 20.dp).graphicsLayer { alpha = on }.background(K.accentInk))
}
