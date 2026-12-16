package uk.noammm.kav.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import uk.noammm.kav.KavModel
import uk.noammm.kav.Prefs

@Composable
fun OnboardingScreen(model: KavModel, onDone: () -> Unit) {
    val ctx = LocalContext.current
    // Only what Kav can't guess: a welcome that asks for the location (the language is a chip on it), the look, and more
    // settings: whether the map is kept on the phone, and paying, which asks for its own permissions and so comes last.
    // Everything else starts at Kav's own settings and is in Settings.
    val steps = listOf(SetupPart.WELCOME, SetupPart.LOOK, SetupPart.MORE)
    var page by rememberSaveable { mutableIntStateOf(0) }
    val shot = androidx.compose.ui.graphics.rememberGraphicsLayer()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    androidx.activity.compose.BackHandler(enabled = page > 0) { page -= 1 }
    // The logo arrives on Welcome once, the launch screen's arrow flying on into it, and then goes with the rider.
    var arrived by rememberSaveable { mutableStateOf(false) }
    val logo = remember {
        val scale = android.provider.Settings.Global.getFloat(ctx.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        SetupLogo(page, arrived || page > 0, SetupMotion.still(scale))
    }
    // Look's first build is slow the first time its code runs, which the logo's flight to it would show: it is built
    // once out of sight, under Welcome, two frames after the arrival.
    var warm by remember { mutableStateOf(false) }
    LaunchedEffect(Openings.launched) {
        if (!Openings.launched) return@LaunchedEffect
        arrived = true
        logo.arrive()
        kotlinx.coroutines.delay(250)
        if (page != 0) return@LaunchedEffect
        warm = true
        repeat(3) { withFrameNanos { } }
        warm = false
    }
    LaunchedEffect(page) { logo.goTo(page) }
    // Kept on the phone unless the rider says otherwise; nothing of it comes before the answer.
    var keepMap by rememberSaveable { mutableStateOf(uk.noammm.kav.data.MapFile.keep ?: true) }
    // Leaving the look's step keeps the look picked there, and leaving the last its map answer, which starts the map
    // coming or not.
    fun leave() {
        when (steps.getOrNull(page)) {
            SetupPart.LOOK -> Prefs.lookPicked(ctx)
            SetupPart.MORE -> keepMap(ctx, keepMap)
            else -> {}
        }
    }
    // Setup ends with the last choice.
    val done: @Composable () -> Unit = { OnboardingButton(T("Done", "סיום")) { leave(); logo.handOver(scope, shot) { onDone() } } }
    val next: @Composable () -> Unit = { OnboardingButton(T("Next", "הבא")) { leave(); page += 1 } }
    // Let's get started asks for the location, once, and goes on whatever the answer is.
    val askLocation = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions(),
    ) { granted ->
        if (granted.values.any { it }) uk.noammm.kav.requestLocationOnce(ctx) { model.locate(it.first, it.second) }
        page += 1
    }
    val welcomed: @Composable () -> Unit = {
        OnboardingButton(T("Let's get started", "בואו נתחיל")) {
            if (uk.noammm.kav.hasPreciseLocation(ctx) || uk.noammm.kav.locationAskedThisRun) page += 1
            else { uk.noammm.kav.locationAskedThisRun = true; askLocation.launch(uk.noammm.kav.LOCATION_PERMISSIONS) }
        }
    }
    val look: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth().padding(horizontal = K.gap3)) {
            AccentPreview()
            Spacer(Modifier.height(K.gap5))
            LookRow(0.dp)
            Spacer(Modifier.height(K.gap5))
            AccentPicker { Prefs.setAccent(ctx, it.toArgb()) }
        }
    }
    Box(Modifier.fillMaxSize()) {
        // Under the pages, which hide it, and takes no touch.
        if (warm) Box(
            Modifier.fillMaxSize().clearAndSetSemantics { }.pointerInput(Unit) {
                awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() } }
            },
        ) { look() }
        AnimatedContent(
            page, transitionSpec = { if (targetState > initialState) forward() else backward() }, label = "onboarding",
            // Drawn through `shot`, which setup's end makes a picture of to fade into Home.
            modifier = Modifier.fillMaxSize()
                .onGloballyPositioned { logo.pageAt = it.positionInRoot() }
                .drawWithContent { shot.record { this@drawWithContent.drawContent() }; drawLayer(shot) }
                .background(K.bg),
        ) { p ->
            VeilMaps()
            val button = if (p == steps.size - 1) done else next
            when (steps[p]) {
                SetupPart.WELCOME -> WelcomeStep(welcomed, logo)
                // The preview is the step: the look and the color under it show on it, so nothing needs saying. The glass is in
                // Settings' Look.
                SetupPart.LOOK -> SetupStep(T("Look", "מראה"), logo, p, button = button) { look() }
                // The map's one choice, as in Settings' Map, then paying with Rav-Pass and its permissions, through the
                // same popup as Settings (Root hosts it), each under its name. No picture of the map: on a new phone
                // nothing of the map is there yet, and the step would open on an empty box.
                SetupPart.MORE -> SetupStep(T("More settings", "הגדרות נוספות"), logo, p, button = button) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = K.gap3)) {
                        SectionHeader(T("Map", "מפה"), top = K.gap3)
                        ListGroup { row { KeepMapRow(keepMap) { keepMap = it } } }
                        SectionHeader(T("Paying", "תשלום"))
                        PayingSetup()
                    }
                }
            }
        }
        SetupLogoLayer(logo)
    }
}

// The parts of setup, in their order.
private enum class SetupPart { WELCOME, LOOK, MORE }

// Kav's icon, a welcome, and Let's get started in the same place as every step's button.
// A fresh install starts in Hebrew; the chip at the top shows the language and opens the choice in a sheet. The clock
// is the phone's own (Settings can change it).
@Composable
private fun WelcomeStep(button: @Composable () -> Unit, logo: SetupLogo) {
    val ctx = LocalContext.current
    var languages by rememberSaveable { mutableStateOf(false) }
    // The language sheet comes over the logo at rest: one still arriving lands at once.
    LaunchedEffect(languages) { if (languages) logo.settle() }
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)
                .then(if (languages) Modifier.semantics { hideFromAccessibility() } else Modifier),
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = K.gap4, vertical = K.gap3), horizontalArrangement = Arrangement.End) {
                KavChip(
                    (T.wanted ?: T.lang).label, selected = false, onClick = { languages = true },
                    icon = Icons.Rounded.Language,
                    trailing = Icons.Rounded.ExpandMore,
                )
            }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                Column(
                    Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight).padding(horizontal = K.gap5),
                    verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    SetupLogoSpot(logo, 0, 96.dp)
                    Spacer(Modifier.height(K.gap6))
                    Text(
                        T("Welcome to Kav", "ברוכים הבאים לKav"),
                        modifier = Modifier.semantics { heading() },
                        style = K.type.largeTitle, textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(K.gap3))
                    Text(
                        T("Public transit, no noise.", "תחבורה ציבורית, בלי רעש."),
                        style = K.type.subhead, color = K.textSecondary, textAlign = TextAlign.Center,
                    )
                }
            }
            Box(Modifier.fillMaxWidth().padding(K.gap4)) { button() }
        }
        if (languages) BottomSheet({ languages = false }) { close ->
            SheetHeader(T("Language", "שפה"), { close { languages = false } })
            Spacer(Modifier.height(K.gap3))
            LanguageAndTime(ctx, setup = true)
        }
    }
}

// One step of setup: its title and its choices scroll, and its button stays at the bottom, in the same place on every
// step. The choices sit as on Settings' pages.
@Composable
private fun SetupStep(title: String, logo: SetupLogo, page: Int, button: @Composable () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = K.gap1)) {
            Spacer(Modifier.height(K.gap6))
            // The logo that came from Welcome on the title's line, before it in the reading direction, as tall as the line.
            Row(Modifier.padding(horizontal = K.gap3).padding(bottom = K.gap2), verticalAlignment = Alignment.CenterVertically) {
                SetupLogoSpot(logo, page, 36.dp)
                Spacer(Modifier.width(K.gap3))
                Text(title, style = K.type.largeTitle)
            }
            Spacer(Modifier.height(K.gap3))
            content()
            Spacer(Modifier.height(K.gap6))
        }
        Box(Modifier.fillMaxWidth().padding(K.gap4)) { button() }
    }
}

@Composable
private fun OnboardingButton(label: String, onClick: () -> Unit) = KavButton(label, onClick, wide = true)

@Composable
internal fun DownloadBar(progress: Float, what: String = T("Downloading…", "מורידים…")) = Column(verticalArrangement = Arrangement.spacedBy(K.gap2)) {
    // What downloads at the start and how far at the end, apart, so the figure never runs into the words; it rolls in
    // figures of one width. The bar under them fills from the leading side, a capsule in a capsule, smoothly between ticks.
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(K.gap3)) {
        Text(what, style = K.type.subhead, color = K.textSecondary, maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        LiveText("${(progress * 100).toInt()}%", style = K.type.subhead.tabular, color = K.textSecondary)
    }
    DownloadTrack(progress)
}

// The bar alone, filling from the leading side as bytes come.
@Composable
internal fun DownloadTrack(progress: Float) {
    val fill = androidx.compose.animation.core.animateFloatAsState(progress.coerceIn(0.02f, 1f), androidx.compose.animation.core.tween(300), label = "download").value
    Box(Modifier.fillMaxWidth().height(4.dp).clip(K.capsule).background(K.surface4)) {
        Box(Modifier.fillMaxWidth(fill).fillMaxHeight().clip(K.capsule).background(K.accent))
    }
}
