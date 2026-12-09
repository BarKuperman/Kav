package uk.noammm.kav.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ConfirmationNumber
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import uk.noammm.kav.Prefs
import uk.noammm.kav.R
import uk.noammm.kav.ui.PayMode.Need

// The one popup that sets up "Pay with Rav-Pass" (PayMode), opened by everything that does: the switch in Settings and
// setup, Home's offer, Home's Pay row while it says Action required, and a Pay from outside Kav then. One step at a time,
// each with what to do in a line or two and the one button that does it: while Rav-Pass isn't on the phone, where to get
// it; then step 1, Kav installs Kav payments (KavPay), its progress in the button's place; then step 2, the rider turns
// its reader on in Android's accessibility settings. Back from there with it still off, Kav can't tell why, so it asks,
// and if Android blocked it walks through allowing restricted settings, a page per thing to do. Back from Android's
// screens it reads the phone again and moves on by itself: once nothing is missing, paying is on, it says so and closes.
// Closed before that, paying stays as it was. If Play Protect's scanning was paused or turned off for the install
// (Prefs.payScanOff), no way out skips the reminder to turn it back on: closed any way, it comes back on that page, and
// after Android ended Kav meanwhile, setup comes back where it was (remindIfDue).
internal object PaySetup {
    var open by mutableStateOf(false)
        private set
    // Each opening, so one that follows a closing in the same moment (the reminder) is a new popup, not the closed one.
    var openings by mutableIntStateOf(0)
        private set
    // Opened once for a rider whose paying was on before it moved into Kav payments (PayMode.refresh): it says so.
    var moved = false
        private set
    // Opened on the reminder to turn Play Protect's scanning back on.
    var reminding = false
        private set
    // Closed in this run of Kav with the reminder still due: it opens again on it, never on the step left.
    private var leftDue = false

    fun show(movedHere: Boolean = false) { moved = movedHere; reminding = false; open = true; openings++ }
    fun hide() { open = false; moved = false; reminding = false }

    // Setup closed, or Kav back: while the reminder is due, the popup again, on it if setup was left in this run, else
    // (Kav ended by Android meanwhile) where setup stands. Left just now, at once, in the Welcome's payment step too; on a
    // start of Kav, only once the Welcome is done, never over its earlier steps.
    fun remindIfDue(ctx: Context, left: Boolean = false) {
        if (left) leftDue = true
        if (open || !Prefs.payScanOff(ctx) || !left && !Prefs.onboarded(ctx)) return
        moved = false; reminding = leftDue; open = true; openings++
    }
}

// The popup's pages. part: the page as extensions are told it (step 2's own pages are all its reader page).
private enum class Page(val part: String) {
    GET("get"), INSTALL("install"),
    // Kav payments signed by another key is on the phone: it has to go first.
    FOREIGN("install"),
    // Android refused the install with Play Protect's answer, which is the same whether Play Protect blocked it or the
    // rider tapped Don't install: which was it?
    BLOCKED_ASK("install"),
    // Play Protect blocked it: its scanning off for the install (PlayProtect), then back on.
    SCAN_OFF("install"), SCAN_ON("install"),
    READER("reader"),
    // What the reader reads, all of it, in the sheet.
    DETAILS("reader"),
    // Back with the reader still off: did Android block it?
    ASK("reader"),
    // Android blocked it: allow restricted settings in Kav payments' App info.
    UNLOCK("reader"),
    // Back from App info, allowed or not (Kav can't tell): on to the accessibility settings, or back to the steps.
    AGAIN("reader"),
    DONE("done"),
}

// Android's accessibility settings, scrolled to Kav payments' row and lighting it up (Settings' own way to point at a row).
private fun openAccessibility(ctx: Context) = runCatching {
    val row = android.content.ComponentName(uk.noammm.kav.BuildConfig.PAY_PACKAGE, "uk.noammm.kav.pay.TicketReader").flattenToString()
    ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).putExtra(":settings:fragment_args_key", row)
        .putExtra(":settings:show_fragment_args", android.os.Bundle().apply { putString(":settings:fragment_args_key", row) }))
}.isSuccess
private fun openKavPayInfo(ctx: Context) = runCatching {
    ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + uk.noammm.kav.BuildConfig.PAY_PACKAGE)))
}.isSuccess
// App info to allow restricted settings, with its two taps in sight over it for a few seconds; gone the moment the rider
// is back (PaySetupSheet), where it would cover the sheet's button.
private var hint: android.widget.Toast? = null
private fun openUnlock(ctx: Context) = openKavPayInfo(ctx).also {
    if (it) hint = android.widget.Toast.makeText(ctx.applicationContext, T("Tap the three\u00A0dots\u00A0⋮, then ${said("Allow restricted settings", "הרשאה להגדרות מוגבלות")}",
        "הקישו על שלוש\u00A0הנקודות\u00A0⋮ ואז על ${said("Allow restricted settings", "הרשאה להגדרות מוגבלות")}"), android.widget.Toast.LENGTH_LONG).apply { show() }
}

@Composable
internal fun PaySetupHost() {
    if (PaySetup.open) key(PaySetup.openings) { PaySetupSheet() }
}

@Composable
private fun PaySetupSheet() {
    val ctx = LocalContext.current
    val installed = rememberRavPass()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var looks by remember { mutableIntStateOf(0) }
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            looks++; KavPay.resumed(ctx); hint?.cancel(); hint = null
            try { kotlinx.coroutines.awaitCancellation() } finally { KavPay.away() }
        }
    }
    val missing = remember(installed, looks, KavPay.changes) { PayMode.missing(ctx) }
    val needsApp = Need.KAVPAY in missing
    // Step 2's page past its first, and the page the rider left for Android's screens from: back from there, the next.
    var later by remember { mutableStateOf<Page?>(null) }
    var went by remember { mutableStateOf<Page?>(null) }
    var wentAt by remember { mutableLongStateOf(0L) }
    // The page that led to Unlock, where its Back returns: the question, or Again's way back to the steps.
    var unlockFrom by remember { mutableStateOf(Page.ASK) }
    LaunchedEffect(looks) {
        val from = went?.takeIf { it == Page.READER || it == Page.UNLOCK || it == Page.AGAIN } ?: return@LaunchedEffect
        went = null
        if (Need.READER in missing) later = when (from) {
            Page.READER -> Page.ASK
            // Back from App info within a moment: too soon to have done anything there, so its steps stay first. Time
            // never says it was allowed.
            Page.UNLOCK -> if (android.os.SystemClock.elapsedRealtime() - wentAt < 2_500) Page.UNLOCK else Page.AGAIN
            else -> Page.AGAIN
        }
    }
    val unlock = { if (openUnlock(ctx)) { went = Page.UNLOCK; wentAt = android.os.SystemClock.elapsedRealtime() } }
    // Play Protect's own way past a block: the rider was sent to pause or turn off its scanning (offOnce, kept in
    // Prefs.payScanOff from the tap that opens Play Protect), and is asked to turn it back on where stopping is natural:
    // with Done, or when they leave setup before that (remind). finish: back from that with scanning on (or a pause,
    // which Kav can't see), the popup closes.
    val protects = PlayProtect.offered(ctx)
    var blockedSure by remember { mutableStateOf(false) }
    var offOnce by remember { mutableStateOf(Prefs.payScanOff(ctx)) }
    var skipFirst by remember { mutableStateOf(offOnce) }
    var remind by remember { mutableStateOf(PaySetup.reminding) }
    val sentToPause = { if (PlayProtect.open(ctx)) { went = Page.SCAN_OFF; offOnce = true; Prefs.setPayScanOff(ctx, true) } }
    var finish by remember { mutableStateOf(false) }
    LaunchedEffect(KavPay.step) { if (KavPay.step != KavPay.Step.Blocked) blockedSure = false }
    LaunchedEffect(looks) {
        when (went) {
            // Back from pausing or turning off scanning (a pause can't be seen): install again.
            Page.SCAN_OFF -> { went = null; skipFirst = true; KavPay.reset() }
            // Back from turning it on: done, unless Kav can see it's still off.
            Page.SCAN_ON -> { went = null; if (PlayProtect.scanning(ctx) != false) finish = true }
            else -> {}
        }
    }
    // Kav payments just installed: step 1 says so in its button's place for a moment before step 2 comes.
    var installedNow by remember { mutableStateOf(false) }
    var wasNeeded by remember { mutableStateOf(false) }
    LaunchedEffect(needsApp) {
        if (needsApp) { wasNeeded = true; later = null; return@LaunchedEffect }
        if (!wasNeeded) return@LaunchedEffect
        installedNow = true
        kotlinx.coroutines.delay(1_000)
        installedNow = false
    }
    var done by remember { mutableStateOf(false) }
    val foreign = remember(looks, KavPay.changes, needsApp) { needsApp && KavPay.foreign(ctx) }
    val page = when {
        done -> Page.DONE
        remind -> Page.SCAN_ON
        Need.APP in missing -> Page.GET
        installedNow -> Page.INSTALL
        foreign -> Page.FOREIGN
        needsApp && protects && PlayProtect.FIRST && !skipFirst && KavPay.step == KavPay.Step.Idle && PlayProtect.scanning(ctx) != false -> Page.SCAN_OFF
        needsApp && protects && KavPay.step == KavPay.Step.Blocked -> if (blockedSure) Page.SCAN_OFF else Page.BLOCKED_ASK
        needsApp -> Page.INSTALL
        else -> later ?: Page.READER
    }
    // Every way out (Close, Back, a tap outside, pulling it down). The reminder or Done seen: no longer due. Left before
    // that with it due: it opens again on the reminder.
    val leave = {
        if (page == Page.SCAN_ON || page == Page.DONE) Prefs.setPayScanOff(ctx, false)
        PaySetup.hide(); KavPay.leave()
        PaySetup.remindIfDue(ctx, left = true)
        PayMode.refresh(ctx)
    }
    BottomSheet(onDismiss = leave, scrolls = true) { close ->
        LaunchedEffect(missing.isEmpty()) {
            if (missing.isNotEmpty()) return@LaunchedEffect
            PayMode.done(ctx)
            done = true
            // With scanning paused or off for the install, Done stays with the way to turn it back on.
            if (offOnce) return@LaunchedEffect
            kotlinx.coroutines.delay(1_400)
            close { PaySetup.hide() }
        }
        LaunchedEffect(finish) { if (finish) close(leave) }
        // Closed with scanning paused or off for Kav payments and setup not done: first the way to turn it back on, in
        // place (a tap outside or a pull-down closes, and leave opens it again on the reminder).
        val onClose = { if (offOnce && !remind && !done) remind = true else close(leave) }
        androidx.activity.compose.BackHandler(enabled = offOnce && !remind && !done) { remind = true }
        AnimatedContent(
            page,
            transitionSpec = {
                (fadeIn(tween(220, delayMillis = 60)) + scaleIn(spring(dampingRatio = 1f, stiffness = 500f), initialScale = .96f))
                    .togetherWith(fadeOut(tween(150)))
                    .using(SizeTransform(clip = false) { _, _ -> spring(dampingRatio = 1f, stiffness = 500f) })
            },
            label = "paySetup",
        ) { p ->
            KavPart("pay.setup", p, { org.json.JSONObject().put("page", p.part) }) {
                Column(Modifier.fillMaxWidth()) {
                    when (p) {
                        Page.GET -> GetRavPass(installed, onClose)
                        Page.INSTALL -> Install(installedNow && !needsApp, offOnce, onClose)
                        Page.BLOCKED_ASK -> BlockedAsk(onClose, onBlocked = { blockedSure = true }, onChose = { KavPay.chose() })
                        Page.SCAN_OFF -> if (KavPay.step == KavPay.Step.Blocked) ScanOff(onClose, onBack = { blockedSure = false }, onOpen = sentToPause)
                            else ScanFirst(onClose, onPause = sentToPause, onSkip = { skipFirst = true; KavPay.install(ctx) })
                        Page.FOREIGN -> Foreign(onClose, onOpen = { openKavPayInfo(ctx) })
                        Page.SCAN_ON -> ScanOn(onClose = { close(leave) }, onOpen = { if (PlayProtect.open(ctx)) went = Page.SCAN_ON })
                        Page.READER, Page.DETAILS -> {
                            val agree = { Prefs.setTickets(ctx, true); if (openAccessibility(ctx)) went = Page.READER }
                            if (p == Page.READER) TurnOn(onClose, onDetails = { later = Page.DETAILS }, onAgree = agree)
                            else Details(onClose, onBack = { later = null }, onAgree = agree)
                        }
                        Page.ASK -> Ask(onClose, onBack = { later = null }, onBlocked = { unlockFrom = Page.ASK; later = Page.UNLOCK },
                            onNot = { if (openAccessibility(ctx)) went = Page.READER })
                        Page.UNLOCK -> Unlock(onClose, onBack = { later = unlockFrom }, onOpen = unlock)
                        Page.AGAIN -> Again(onClose, onBack = { unlockFrom = Page.ASK; later = Page.UNLOCK },
                            onOpen = { if (openAccessibility(ctx)) went = Page.AGAIN },
                            onSteps = { unlockFrom = Page.AGAIN; later = Page.UNLOCK })
                        Page.DONE -> Done(offOnce, onClose = { close(leave) }, onOpen = { if (PlayProtect.open(ctx)) went = Page.SCAN_ON })
                    }
                }
            }
        }
    }
}

// The chosen payment app's mark as a launcher shows it: Rav-Pass's own launcher icon (its foreground on its white
// background, cropped to the middle 72 of its 108 dp; scaled at any other size), and egg's icon from the phone, filling
// the square the same way (squareIcon()). A QR mark in Kav's accent stands in for egg while it isn't installed.
@Composable
internal fun RavPassLogo(installed: Boolean, size: androidx.compose.ui.unit.Dp = 72.dp) {
    val ctx = LocalContext.current
    val app = PayApp.current
    val icon = remember(app, installed) {
        if (app == PayApp.EGG && installed) runCatching { squareIcon(ctx.packageManager.getApplicationIcon(app.pkg), 192) }.getOrNull()
        else null
    }
    val shape = RoundedCornerShape(size / 4)
    Box(Modifier.size(size).clip(shape).background(Color.White).border(0.5.dp, K.separator, shape), contentAlignment = Alignment.Center) {
        when {
            app == PayApp.RAV_PASS -> Image(painterResource(R.drawable.ravpass_logo), contentDescription = app.label(), modifier = Modifier.requiredSize(size * 1.5f))
            icon != null -> Image(icon, contentDescription = app.label(), modifier = Modifier.fillMaxSize())
            else -> Icon(Icons.Rounded.QrCodeScanner, contentDescription = app.label(), tint = K.accentInk, modifier = Modifier.size(size * 0.6f))
        }
    }
}

// An app's icon filling a square of px: an adaptive icon's own layers, the middle 72 of their 108 dp, without the phone's
// icon shape (a circle on some phones, which would leave the square's corners bare); any other icon as it is.
private fun squareIcon(icon: android.graphics.drawable.Drawable, px: Int): androidx.compose.ui.graphics.ImageBitmap {
    if (icon !is android.graphics.drawable.AdaptiveIconDrawable) return icon.toBitmap(px, px).asImageBitmap()
    val bitmap = android.graphics.Bitmap.createBitmap(px, px, android.graphics.Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bitmap)
    val edge = px / 4
    for (layer in listOfNotNull(icon.background, icon.foreground)) {
        layer.setBounds(-edge, -edge, px + edge, px + edge)
        layer.draw(canvas)
    }
    return bitmap.asImageBitmap()
}

// A page's top, as Kav's other sheets have it: its title with the step under it, and Close at the end, which leaves
// paying as it was. A page past the first of its step starts with Back to the one before.
@Composable
private fun Header(title: String, step: Int?, onClose: () -> Unit, onBack: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(K.gap3)) {
        if (onBack != null) KavIconButton(Icons.AutoMirrored.Rounded.ArrowBack, T("Back", "חזרה"), onBack, size = 36.dp)
        Column(Modifier.weight(1f)) {
            Text(title, style = K.type.title.copy(lineBreak = LineBreak.Heading))
            if (step != null) Text(T("Step $step of 2", "שלב $step מתוך 2"), style = K.type.subhead)
        }
        KavIconButton(Icons.Rounded.Close, T("Close", "סגירה"), onClose, size = 36.dp)
    }
}

// What to do now, in a line or two; what went wrong first where something did; more behind an (i) where there is more.
// A new text fades in over the old in the same place.
@Composable
private fun Says(text: String, lead: String? = null, more: String? = null, about: String = T("this step", "השלב הזה")) {
    var open by remember(more) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(top = K.gap4)) {
        AnimatedContent(
            Triple(lead, text, more),
            transitionSpec = {
                (fadeIn(tween(220, delayMillis = 60)) togetherWith fadeOut(tween(150)))
                    .using(SizeTransform(clip = false) { _, _ -> spring(dampingRatio = 1f, stiffness = 500f) })
            },
            label = "paySays",
        ) { (l, t, m) ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(K.gap2)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(K.gap1)) {
                    l?.let { Text(it, style = K.type.bodyStrong.copy(lineBreak = LineBreak.Heading), color = K.critical) }
                    // Balanced, so no line ends with one word alone.
                    Text(t, style = K.type.body.copy(lineBreak = LineBreak.Heading), color = K.textSecondary)
                }
                if (m != null) InfoButton(open, about, Modifier.padding(top = 11.dp).overlapsHeight()) { open = !open }
            }
        }
        if (more != null) InfoNote(open, more, Modifier.padding(top = K.gap3))
    }
}

// What the step's one action has become since it was tapped, in its own place and size, so nothing around it moves.
private enum class Slot { BUTTON, INSTALLING, INSTALLED }

@Composable
private fun Action(slot: Slot, label: String, onClick: () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(top = K.gap5).height(52.dp), contentAlignment = Alignment.Center) {
        AnimatedContent(
            slot, Modifier.fillMaxWidth(),
            transitionSpec = { fadeIn(tween(220, delayMillis = 60)) togetherWith fadeOut(tween(150)) },
            contentAlignment = Alignment.Center,
            label = "payAction",
        ) { s ->
            when (s) {
                Slot.BUTTON -> KavButton(label, onClick, wide = true)
                // Laid out as Kav's downloads show theirs (DownloadBar), with a stretch moving along the bar: Android's
                // installer gives no figure to show.
                Slot.INSTALLING -> Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(K.gap2)) {
                    Text(T("Installing…", "מתקינים…"), style = K.type.subhead, color = K.textSecondary)
                    SweepTrack()
                }
                Slot.INSTALLED -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(K.gap2)) {
                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = K.accentInk, modifier = Modifier.size(22.dp))
                    Text(T("Installed", "הותקנה"), style = K.type.bodyStrong, color = K.accentInk)
                }
            }
        }
    }
}

// Kav's download bar with no figure: a stretch of the accent moving along it from the leading side.
@Composable
private fun SweepTrack() {
    val at by rememberInfiniteTransition(label = "sweep").animateFloat(0f, 1f, infiniteRepeatable(tween(1_200, easing = LinearEasing)), label = "sweep")
    BoxWithConstraints(Modifier.fillMaxWidth().height(4.dp).clip(K.capsule).background(K.surface4)) {
        val w = maxWidth * .3f
        Box(Modifier.offset(x = (maxWidth + w) * at - w).width(w).fillMaxHeight().clip(K.capsule).background(K.accent))
    }
}

// An app under Kav payments' name signed by another key: Kav can't use it and Android won't install Kav's own over it,
// so the rider removes it in its App info and comes back (setup reads the phone again and goes on).
@Composable
private fun Foreign(onClose: () -> Unit, onOpen: () -> Unit) {
    Header(T("Another Kav payments is installed", "יש בטלפון תשלומי Kav אחרת"), 1, onClose)
    Says(T("It isn't signed like this Kav, so Kav can't use it, and Android won't install Kav's own over it. Remove it in its App info, then come back.",
            "היא לא חתומה כמו Kav הזו, אז Kav לא יכולה להשתמש בה, וAndroid לא תתקין עליה את של Kav. הסירו אותה בפרטי האפליקציה וחזרו לכאן."),
        more = T("This happens when it came from another build of Kav (F-Droid's or GitHub's) or from someone else.",
            "זה קורה כשהיא הגיעה מגרסה אחרת של Kav (של F-Droid או של GitHub) או ממישהו אחר."))
    Action(Slot.BUTTON, T("Open App info", "פתיחת פרטי האפליקציה"), onOpen)
}

// Rav-Pass isn't on the phone: one button to get it, from the store the phone has. Which app paying goes through can
// be changed here too, before getting one.
@Composable
private fun GetRavPass(installed: Boolean, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val store = remember(PayApp.current) { RavPass.store(ctx) }
    // That store's own icon, as it is on the phone.
    val icon = remember(store) {
        store.pkg?.let { runCatching { ctx.packageManager.getApplicationIcon(it).toBitmap(96, 96).asImageBitmap() }.getOrNull() }
    }
    Header(T("${PayApp.current.label()} is required", "נדרשת ${PayApp.current.he}"), null, onClose)
    Row(Modifier.fillMaxWidth().padding(top = K.gap4), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(K.gap4)) {
        RavPassLogo(installed, 56.dp)
        Text(T("Install it, sign in and add a way to pay, then come back to Kav.",
            "התקינו אותה, התחברו והוסיפו אמצעי תשלום, ואז חזרו לKav."),
            style = K.type.body, color = K.textSecondary, modifier = Modifier.weight(1f))
    }
    Spacer(Modifier.height(K.gap4))
    PayAppChoice()
    Box(Modifier.padding(top = K.gap5)) {
        KavButton(when (store) {
            RavPass.Store.PLAY -> T("Open in Play Store", "פתיחה בPlay Store")
            RavPass.Store.AURORA -> T("Open in Aurora Store", "פתיחה בAurora Store")
            RavPass.Store.APKMIRROR -> if (PayApp.current == PayApp.RAV_PASS) T("Download from APKMirror", "הורדה מAPKMirror")
                else T("Open the Play Store page", "פתיחת הדף בPlay Store")
        }, onClick = { RavPass.get(ctx, store) }, wide = true, image = icon)
    }
}

// Step 1: Kav installs Kav payments. Before the tap, what it is and what Android will ask; after it, the download and
// the install in the button's place; when something stops it, what happened and why, and the one way on.
@Composable
private fun Install(installedNow: Boolean, scanOff: Boolean, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val step = KavPay.step
    // Read when Android's installer answers, not on every frame (it asks the package manager).
    val update = remember(KavPay.changes) { KavPay.outdated(ctx) }
    val app = PayApp.current
    Header(if (update) T("Update Kav payments", "עדכון תשלומי Kav") else T("Install Kav payments", "התקנת תשלומי Kav"), 1, onClose)
    // What Android and Play Protect will do, before the tap.
    val asks = T("Android will ask you to allow it, and Play\u00A0Protect may stop it: it comes from outside the Play Store and reads the screen.",
        "Android תבקש מכם לאשר אותה, וייתכן שPlay\u00A0Protect יעצור אותה: היא מגיעה מחוץ לחנות Play וקוראת את המסך.")
    val about = when {
        installedNow -> T("Kav payments is installed.", "אפליקציית תשלומי Kav הותקנה.")
        update -> T("A new version of Kav payments is ready.", "גרסה חדשה של תשלומי Kav מוכנה.")
        PaySetup.moved -> T("Paying now has its own small app, Kav payments. $asks", "התשלום עבר לתשלומי Kav, אפליקציה קטנה משלו. $asks")
        else -> T("A small second app that reads your ticket in ${app.en}. $asks", "אפליקציה קטנה נוספת שקוראת את הכרטיס ב${app.he}. $asks")
    }
    // Kav's way past Play Protect follows only an install Kav made itself, which F-Droid's build never makes.
    val past = if (KavPay.installs) T(" If Play\u00A0Protect stops it, Kav shows you the way past it.", " אם Play\u00A0Protect עוצר אותה, Kav מראה לכם איך לעבור אותו.") else ""
    val why = if (update || installedNow) null else T(
        "It reads only ${app.en}'s ticket screens and brings you back to Kav after you pay. It's separate so that Kav itself " +
            "never reads the screen, and only riders who pay add it.",
        "היא קוראת רק את מסכי הכרטיס ${app.heOf} ומחזירה אתכם לKav אחרי התשלום. היא נפרדת כדי שKav עצמה לא תקרא את המסך, " +
            "ורק מי שמשלמים מוסיפים אותה.") + past
    val source = said("Allow from this source", "לאפשר מהמקור הזה")
    val allow = T("Turn on $source for Kav. It installs only Kav payments and its own updates.",
        "הפעילו את $source עבור Kav. היא מתקינה רק את תשלומי Kav ואת העדכונים שלה.")
    val install = said("Install", "התקנה")
    when (step) {
        KavPay.Step.Refused -> Says(allow, T("Kav isn't allowed to install apps yet", "Kav עדיין לא מורשית להתקין אפליקציות"))
        KavPay.Step.Canceled -> Says(T("Paying needs it. Tap $install when Android asks.", "התשלום צריך אותה. הקישו על $install כשAndroid שואלת."),
            T("Kav payments wasn't installed", "אפליקציית תשלומי Kav לא הותקנה"), why)
        // A verifier's refusal without Play Protect's own way past it (PlayProtect), or a block of the phone's own (a
        // device policy): never the pause pages.
        KavPay.Step.Blocked, KavPay.Step.Policy -> Says(about, T("This phone blocked Kav payments", "הטלפון חסם את תשלומי Kav"))
        KavPay.Step.Damaged -> Says(T("Kav installs only the exact Kav payments it was made with.", "Kav מתקינה רק את הגרסה שאיתה היא נבנתה."),
            T("The Kav payments file didn't check out", "הקובץ של תשלומי Kav לא עבר בדיקה"))
        is KavPay.Step.Failed -> Says(about, T("Android couldn't install Kav payments", "Android לא הצליחה להתקין את תשלומי Kav"), why)
        else -> if (scanOff && !installedNow) Says(T("With scanning paused or off, install Kav payments again.", "כשהסריקה מושהית או כבויה, התקינו שוב את תשלומי Kav.")) else Says(about, more = why)
    }
    val again = T("Try again", "נסו שוב")
    val slot = when {
        installedNow -> Slot.INSTALLED
        step == KavPay.Step.Installing -> Slot.INSTALLING
        else -> Slot.BUTTON
    }
    val (label, act) = when {
        !KavPay.installs -> T("Get Kav payments", "הורדת תשלומי Kav") to { KavPay.openStore(ctx); Unit }
        step == KavPay.Step.Refused -> T("Open settings", "פתיחת ההגדרות") to { KavPay.openAllow(ctx); Unit }
        step == KavPay.Step.Idle || step == KavPay.Step.Canceled ->
            (if (update) T("Update", "עדכון") else T("Install", "התקנה")) to { KavPay.install(ctx) }
        else -> again to { KavPay.install(ctx) }
    }
    Action(slot, label, act)
}

// Android refused the install with Play Protect's answer. Kav can't tell its block from the rider's own Don't install,
// so it asks.
@Composable
private fun BlockedAsk(onClose: () -> Unit, onBlocked: () -> Unit, onChose: () -> Unit) {
    Header(T("Install Kav payments", "התקנת תשלומי Kav"), 1, onClose)
    Says(T("Did Play\u00A0Protect block it, or did you choose not to install it?", "Play\u00A0Protect חסם אותה, או שבחרתם לא להתקין?"),
        T("Kav payments wasn't installed", "אפליקציית תשלומי Kav לא הותקנה"))
    ListGroup(Modifier.padding(top = K.gap5)) {
        row { ListRow(T("Play\u00A0Protect blocked it", "Play\u00A0Protect חסם אותה"), onClick = onBlocked, titleMaxLines = 2) }
        row { ListRow(T("I chose not to install it", "בחרתי לא להתקין"), onClick = onChose, titleMaxLines = 2) }
    }
}

// Android's and Play Protect's own labels, quoted as the phone shows them: in the phone's language (Hebrew, else
// English, Google's words as Android 16 shows them), whatever Kav's own language is. Isolated so each sits whole in
// a sentence of either direction, and a short one kept on one line.
internal fun systemHebrew(language: String) = language == "iw" || language == "he"
internal fun unbroken(label: String) = if (label.length <= 25) label.replace(' ', '\u00A0') else label
private fun said(en: String, he: String) =
    "\"\u2068" + unbroken(if (systemHebrew(android.content.res.Resources.getSystem().configuration.locales[0].language)) he else en) + "\u2069\""
private val scanLabel get() = said("Scan apps with Play\u00A0Protect", "סריקת אפליקציות באמצעות Play\u00A0Protect")
private val pauseLabel get() = said("Pause", "השהיה")
private val payLabel get() = said("Kav payments", "תשלומי Kav")

// What to tap in Play Protect, whose page opens with the switch behind its ⚙.
private val pauseHow @Composable get() = T("In Play\u00A0Protect, tap ⚙, then $scanLabel, then $pauseLabel.",
        "בPlay\u00A0Protect, הקישו על ⚙, אחר כך על $scanLabel ואז על $pauseLabel.")

// While paused, honestly: what pausing does, that it ends by itself, and that it's the rider's call.
private val pauseMeans @Composable get() = T("While paused, Google doesn't check apps from outside the Play Store. It's your choice.",
    "בזמן ההשהיה Google לא בודקת אפליקציות מחוץ לחנות Play. ההחלטה שלכם.")

private val pauseMore @Composable get() = T("Scanning turns back on by itself the next day, and Kav reminds you to turn it back on when you're done. Kav only opens the page and never changes the setting.",
    "הסריקה חוזרת לפעול לבד למחרת, וKav מזכירה לכם להפעיל אותה שוב בסוף. Kav רק פותחת את הדף ואף פעם לא משנה את ההגדרה.")

// Play Protect blocked it: why, what to tap to pause its scanning for the install and what that means, all in sight;
// the one button opens Play Protect. Kav only opens it.
@Composable
private fun ScanOff(onClose: () -> Unit, onBack: () -> Unit, onOpen: () -> Unit) {
    Header(T("Play\u00A0Protect blocked it", "Play\u00A0Protect חסם אותה"), 1, onClose, onBack)
    Says(T("It blocks apps from outside the Play Store that read the screen. To install Kav payments, pause its scanning.",
            "הוא חוסם אפליקציות מחוץ לחנות Play שקוראות את המסך. כדי להתקין את תשלומי Kav, השהו את הסריקה שלו."),
        about = T("Play\u00A0Protect", "Play\u00A0Protect"), more = pauseMore)
    Says(pauseHow)
    Says(pauseMeans)
    Action(Slot.BUTTON, T("Open Play\u00A0Protect", "פתיחת Play\u00A0Protect"), onOpen)
}

// Before the first try (PlayProtect.FIRST): what Kav payments is, that Play Protect may stop it and why, and the
// rider's two ways on as rows: pause its scanning first, or install without.
@Composable
private fun ScanFirst(onClose: () -> Unit, onPause: () -> Unit, onSkip: () -> Unit) {
    val app = PayApp.current
    Header(T("Install Kav payments", "התקנת תשלומי Kav"), 1, onClose)
    Says(T("A small second app that reads your ticket in ${app.en}. Play\u00A0Protect may stop it: it comes from outside the Play Store and reads the screen.",
            "אפליקציה קטנה נוספת שקוראת את הכרטיס ב${app.he}. ייתכן שPlay\u00A0Protect יעצור אותה: היא מגיעה מחוץ לחנות Play וקוראת את המסך."),
        about = T("Play\u00A0Protect", "Play\u00A0Protect"), more = pauseMore)
    Says(pauseMeans)
    ListGroup(Modifier.padding(top = K.gap5)) {
        row { ListRow(T("Pause Play\u00A0Protect first", "קודם להשהות את Play\u00A0Protect"),
            // Rows don't balance their lines: no-break spaces keep "then Pause" and "Play Protect" together.
            subtitle = T("Tap ⚙, then $scanLabel, then\u00A0$pauseLabel.", "הקישו על ⚙, על $scanLabel ואז על\u00A0$pauseLabel."),
            subtitleMaxLines = Int.MAX_VALUE,
            onClick = onPause, titleMaxLines = 2) }
        row { ListRow(T("Install without pausing it", "להתקין בלי להשהות"), onClick = onSkip, titleMaxLines = 2) }
    }
}

// The rider closed setup with scanning paused or off for the install: the way to turn it back on, with the same button.
@Composable
private fun ScanOn(onClose: () -> Unit, onOpen: () -> Unit) {
    Header(T("Turn scanning back on", "הפעלה מחדש של הסריקה"), null, onClose)
    Says(T("Paying stays off. If you paused or turned off Play\u00A0Protect's scanning, turn it back on now: tap ⚙, then $scanLabel.",
        "התשלום נשאר כבוי. אם השהיתם או השבתתם את הסריקה של Play\u00A0Protect, הפעילו אותה שוב עכשיו: הקישו על ⚙ ואז על $scanLabel."))
    Action(Slot.BUTTON, T("Open Play\u00A0Protect", "פתיחת Play\u00A0Protect"), onOpen)
}

// Step 2: before Android's accessibility settings, what the reader does, at a glance (Google Play's prominent
// disclosure), with all of it one tap away inside the sheet (Details); then the one button that agrees and goes there.
@Composable
private fun TurnOn(onClose: () -> Unit, onDetails: () -> Unit, onAgree: () -> Unit) {
    Header(T("Turn on Kav payments", "הפעלת תשלומי Kav"), 2, onClose)
    Says(T("In Android's accessibility settings, tap $payLabel and turn it on. If Android says no, come back here.",
        "בהגדרות הנגישות של Android, הקישו על $payLabel והפעילו אותה. אם Android מסרבת, חזרו לכאן."))
    Column(Modifier.fillMaxWidth().padding(top = K.gap4), verticalArrangement = Arrangement.spacedBy(K.gap3)) {
        for ((icon, line) in listOf(
            Icons.Rounded.ConfirmationNumber to T("Reads only ${PayApp.current.en}'s ticket screens", "קוראת רק את מסכי הכרטיס ${PayApp.current.heOf}"),
            Icons.Rounded.CloudOff to T("Fully offline, never sent to Kav's servers", "אופליין לגמרי, לא נשלח לשרתים של Kav"),
            Icons.Rounded.Replay to T("Brings you back to Kav after you pay", "מחזירה אתכם לKav אחרי התשלום"),
        )) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(K.gap3)) {
            Icon(icon, contentDescription = null, tint = K.accentInk, modifier = Modifier.size(22.dp))
            Text(line, style = K.type.body, color = K.text, modifier = Modifier.weight(1f))
        }
    }
    KavButton(T("Full details", "כל הפרטים"), onClick = onDetails, style = ButtonStyle.Plain,
        modifier = Modifier.padding(top = K.gap2).offset(x = -K.gap4))
    Action(Slot.BUTTON, T("Agree and turn on", "הסכמה והפעלה"), onAgree)
}

// The reader's full account in the sheet, so setup never leaves Kav for it: what Android's own page for the service
// says, in Kav's language, and the privacy policy at its end for whoever wants all of Kav's.
@Composable
private fun Details(onClose: () -> Unit, onBack: () -> Unit, onAgree: () -> Unit) {
    val ctx = LocalContext.current
    val app = PayApp.current
    Header(T("What Kav payments reads", "מה תשלומי Kav קוראת"), 2, onClose, onBack)
    Column(Modifier.fillMaxWidth().padding(top = K.gap4), verticalArrangement = Arrangement.spacedBy(K.gap3)) {
        for (line in listOf(
            T("Only ${app.en}'s ticket screens, while one is open: the line, the stations, the time, the ticket number, the passengers and the ticket's code.",
                "רק את מסכי הכרטיס ${app.heOf}, כשאחד מהם פתוח: הקו, התחנות, השעה, מספר הכרטיס, הנוסעים והקוד של הכרטיס."),
            T("To read the code it takes a picture of the screen while a ticket screen is open, and lets it go at once.",
                "כדי לקרוא את הקוד היא מצלמת את המסך כשמסך כרטיס פתוח, ומוחקת את התמונה מיד."),
            T("Right after you buy, it opens your ticket in ${app.en} to read its code, and touches nothing else.",
                "מיד אחרי קנייה היא פותחת את הכרטיס שלכם ב${app.he} כדי לקרוא את הקוד, ולא נוגעת בשום דבר אחר."),
            T("On ${app.en}'s other screens it reads only a few lines, and nothing in any other app.",
                "בשאר המסכים ${app.heOf} היא קוראת רק כמה שורות, ושום דבר באפליקציה אחרת."),
            T("It all stays on this phone, and is deleted when the ticket ends or when you turn off paying.",
                "הכול נשאר בטלפון הזה, ונמחק כשהכרטיס מסתיים או כשמכבים את התשלום."),
        )) Text(line, style = K.type.body.copy(lineBreak = LineBreak.Heading), color = K.textSecondary)
    }
    KavButton(T("Kav's privacy policy", "מדיניות הפרטיות של Kav"), onClick = {
        runCatching {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(T("https://kavapp.link/privacy-policy#tickets-from-rav-pass",
                "https://kavapp.link/he/privacy-policy#tickets-from-rav-pass"))).addCategory(Intent.CATEGORY_BROWSABLE))
        }
    }, style = ButtonStyle.Plain, modifier = Modifier.padding(top = K.gap2).offset(x = -K.gap4))
    Action(Slot.BUTTON, T("Agree and turn on", "הסכמה והפעלה"), onAgree)
}

// Back from Android's accessibility settings with the reader still off. Kav can't see whether Android blocked it (it
// keeps the switch gray, or says the app was denied, for an app it didn't install from a store), so it asks.
@Composable
private fun Ask(onClose: () -> Unit, onBack: () -> Unit, onBlocked: () -> Unit, onNot: () -> Unit) {
    Header(T("Kav payments is still off", "תשלומי Kav עדיין כבויה"), 2, onClose, onBack)
    Says(T("Did Android stop you, with a gray switch or a message that it was denied?",
        "Android עצרה אתכם, עם מתג אפור או הודעה שהגישה נדחתה?"))
    ListGroup(Modifier.padding(top = K.gap5)) {
        row { ListRow(T("Yes, Android stopped me", "כן, Android עצרה אותי"), onClick = onBlocked, titleMaxLines = 2) }
        row { ListRow(T("No, open the settings again", "לא, לפתוח שוב את ההגדרות"), onClick = onNot, titleMaxLines = 2) }
    }
}

// Android's way to allow restricted settings, as steps where the rider acts: ⋮, Android's item, its confirmation.
// The ⋮ is said in words and drawn as the menu's own icon: the character alone is so small it reads as a colon.
@Composable
private fun UnlockSteps() {
    val item = said("Allow restricted settings", "הרשאה להגדרות מוגבלות")
    val body = K.type.body.copy(lineBreak = LineBreak.Heading)
    val dots = with(LocalDensity.current) { (body.fontSize * 1.35f).toDp() }
    val inline = mapOf(DOTS to InlineTextContent(Placeholder(0.6.em, 1.em, PlaceholderVerticalAlign.TextCenter)) {
        Box(Modifier.fillMaxSize().wrapContentSize(unbounded = true), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.MoreVert, contentDescription = null, tint = K.text, modifier = Modifier.requiredSize(dots))
        }
    })
    Column(Modifier.fillMaxWidth().padding(top = K.gap3), verticalArrangement = Arrangement.spacedBy(K.gap2)) {
        listOf(
            T("Tap the three\u00A0dots\u00A0⋮ at the top", "הקישו על שלוש\u00A0הנקודות\u00A0⋮ למעלה"),
            T("Tap $item", "הקישו על $item"),
            T("If Android asks, confirm with your fingerprint or PIN, then come back here",
                "אם Android מבקשת, אשרו בטביעת אצבע או בקוד, וחזרו לכאן"),
        ).forEachIndexed { i, line ->
            Row(horizontalArrangement = Arrangement.spacedBy(K.gap2)) {
                Text("${i + 1}.", style = K.type.body.tabular, color = K.textSecondary)
                Text(buildAnnotatedString {
                    line.split('⋮').forEachIndexed { j, part -> if (j > 0) appendInlineContent(DOTS, "⋮"); append(part) }
                }, style = body, color = K.text, inlineContent = inline, modifier = Modifier.weight(1f))
            }
        }
    }
}
private const val DOTS = "dots"

// Android blocked it: in Kav payments' App info, Android's own way to allow it, the steps first and why behind the (i).
// Android offers it there only once the blocked switch has been tapped, which the rider has by now.
@Composable
private fun Unlock(onClose: () -> Unit, onBack: () -> Unit, onOpen: () -> Unit) {
    Header(T("Allow restricted settings", "הרשאה להגדרות מוגבלות"), 2, onClose, onBack)
    Says(T("In Kav payments' App info:", "בפרטי האפליקציה של תשלומי Kav:"),
        more = T("Android limits apps that weren't installed from a store, so it asks you to allow this once. Not under the three\u00A0dots\u00A0⋮? First tap $payLabel once in the accessibility settings, then come back.",
            "Android מגבילה אפליקציות שלא הותקנו מחנות, ולכן מבקשת לאשר את זה פעם אחת. לא מופיע תחת שלוש\u00A0הנקודות\u00A0⋮? קודם הקישו פעם אחת על $payLabel בהגדרות הנגישות, ואז חזרו."))
    UnlockSteps()
    Action(Slot.BUTTON, T("Open App info", "פתיחת פרטי האפליקציה"), onOpen)
}

// Back from App info, or from the accessibility settings after it, with the reader still off. Kav can't see whether the
// rider allowed it: the page goes on to the accessibility settings, with a quiet way back to the steps for whoever
// hasn't yet.
@Composable
private fun Again(onClose: () -> Unit, onBack: () -> Unit, onOpen: () -> Unit, onSteps: () -> Unit) {
    Header(T("Turn on Kav payments", "הפעלת תשלומי Kav"), 2, onClose, onBack)
    Says(T("Now turn on $payLabel in Android's accessibility settings.",
        "עכשיו הפעילו את $payLabel בהגדרות הנגישות של Android."))
    Action(Slot.BUTTON, T("Open settings", "פתיחת ההגדרות"), onOpen)
    Box(Modifier.fillMaxWidth().padding(top = K.gap2), contentAlignment = Alignment.Center) {
        KavButton(T("Android still blocks it?", "Android עדיין חוסמת?"), onClick = onSteps, style = ButtonStyle.Plain)
    }
}

// Paying is on. With scanning paused or off for the install, the way to turn it back on stays here, with Close; else
// it closes by itself.
@Composable
private fun Done(remind: Boolean, onClose: () -> Unit, onOpen: () -> Unit) {
    val on = T("Paying with ${PayApp.current.label()} is on", "התשלום עם ${PayApp.current.he} פועל")
    if (remind) {
        Header(on, null, onClose)
        Says(T("If you paused or turned off Play\u00A0Protect's scanning, turn it back on now: tap ⚙, then $scanLabel.",
            "אם השהיתם או השבתתם את הסריקה של Play\u00A0Protect, הפעילו אותה שוב עכשיו: הקישו על ⚙ ואז על $scanLabel."))
        Action(Slot.BUTTON, T("Open Play\u00A0Protect", "פתיחת Play\u00A0Protect"), onOpen)
        return
    }
    Row(Modifier.fillMaxWidth().padding(vertical = K.gap3), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(K.gap2, Alignment.CenterHorizontally)) {
        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = K.accentInk, modifier = Modifier.size(26.dp))
        Text(on, style = K.type.title, color = K.text, textAlign = TextAlign.Center)
    }
}
