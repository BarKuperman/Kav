package uk.noammm.kav

import androidx.compose.ui.draw.drawBehind
import androidx.core.view.doOnPreDraw
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.animation.animateColorAsState
import android.Manifest
import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Rational
import android.view.Surface
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import androidx.core.location.LocationListenerCompat
import androidx.core.location.LocationManagerCompat
import androidx.core.location.LocationRequestCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import uk.noammm.kav.data.Backup
import uk.noammm.kav.data.JourneyFile
import uk.noammm.kav.data.KavLive
import uk.noammm.kav.data.KavPlan
import uk.noammm.kav.data.LineAlert
import uk.noammm.kav.data.MapFile
import uk.noammm.kav.data.GoogleMaps
import uk.noammm.kav.data.Transit
import uk.noammm.kav.data.TripLink
import uk.noammm.kav.data.Net
import uk.noammm.kav.data.RecentRoutes
import uk.noammm.kav.data.Source
import uk.noammm.kav.data.Sources
import uk.noammm.kav.data.StopNames
import uk.noammm.kav.data.nearestStops
import uk.noammm.kav.data.stopOfKey
import uk.noammm.kav.data.Updates
import uk.noammm.kav.data.AutoUpdate
import uk.noammm.kav.ui.*
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import uk.noammm.kav.ui.cutTrip
import uk.noammm.kav.ui.steps

enum class Tab {
    // Ext: the one extension page the rider pinned as a tab (ExtShown.tab), in the bar only while there is one.
    Directions, Stations, Lines, Live, Ext;

    val label: String get() = when (this) {
        Directions -> T("Home", "בית")
        Stations -> T("Stops", "תחנות")
        Lines -> T("Lines", "קווים")
        Live -> T("Live", "בזמן אמת")
        Ext -> uk.noammm.kav.ui.ExtShown.tab?.label.orEmpty()
    }
}

object Loaded {
    // State, so what's drawn from the timetable (a bus station's platforms) comes in once it has loaded.
    private var net_ by mutableStateOf<Net?>(null)

    val net: Net? get() = net_

    fun store(net: Net) { net_ = net }

    fun clear() { net_ = null }
}

object Pip {
    var active by mutableStateOf(false)
    var wanted by mutableStateOf(false)
}

object PendingLink {
    var plan by mutableStateOf<TripLink.Plan?>(null)
}

// Text shared to Kav with no link Kav opens: offered to an extension holding link.shared (another app's links, say),
// once the extensions have started; with none, or none taking it, Kav says there's no trip link in it.
object PendingShared {
    var text by mutableStateOf<String?>(null)

    // The last text offered, for Kav's own (Kav.kavAction).
    @Volatile var offered: String? = null

    // What an extension is told: the text as shared (at most 8,000 characters) and each http(s) link in it, in order.
    fun args(text: String): org.json.JSONObject {
        val links = Regex("https?://[^\\s<>\"']+").findAll(text).map { it.value.trimEnd('.', ',', ')', '!', '?') }.distinct().take(20)
        return org.json.JSONObject().put("text", text.take(8_000)).put("links", org.json.JSONArray(links.toList()))
    }

    // How long a text shared as Kav starts waits for the extensions to start (Native starts each within 5 seconds).
    const val WAIT_MS = 6_000L
}

// The last link an extension holding link.open was told (for Kav's own, Kav.kavAction), and what it's told: the trip
// the link asks for, its places (null when the link leaves one to the rider) and when, in seconds (0 for now), and
// whether it's a whole trip someone shared.
object LinkAsked {
    @Volatile var plan: TripLink.Plan? = null

    fun args(p: TripLink.Plan): org.json.JSONObject {
        fun place(name: String?, lat: Double?, lon: Double?): Any =
            if (lat == null || lon == null) org.json.JSONObject.NULL else org.json.JSONObject().put("name", name ?: "").put("lat", lat).put("lon", lon)
        return org.json.JSONObject().put("from", place(p.fromName, p.fromLat, p.fromLon)).put("to", place(p.toName, p.toLat, p.toLon))
            .put("toName", p.toName ?: org.json.JSONObject.NULL).put("at", p.departMs / 1000).put("shared", p.shared != null)
    }
}

internal object PendingSavedTrip {
    var id by mutableStateOf<Long?>(null)
    fun offer(intent: Intent?): Boolean {
        if (intent?.action != SavedTripReminders.ACTION_OPEN) return false
        intent.getLongExtra(SavedTripReminders.EXTRA_SAVED_TRIP, 0L).takeIf { it > 0 }?.let { id = it }
        return true
    }
}

// A line alert's stop, opened on the Stations tab when the alert is tapped.
object PendingStop {
    var key by mutableStateOf<String?>(null)
}

// A stop (by its code) or a line number tapped in a service alert: opened on its tab, and back from there returns to
// where the alert was opened, with the alert open again.
object AlertLink {
    var stop by mutableStateOf<Int?>(null)
    var line by mutableStateOf<String?>(null)
    var alert: uk.noammm.kav.data.RideAlerts.Alert? = null
}

object PendingBackup {
    var uri by mutableStateOf<android.net.Uri?>(null)

    fun offer(ctx: android.content.Context, uri: android.net.Uri?): Boolean {
        if (uri == null || !Backup.looksLikeBackup(ctx, uri)) return false
        this.uri = uri
        return true
    }
}

class MainActivity : ComponentActivity() {
    private var splashStill: android.view.View? = null
    // What has to have been drawn on the launch screen before the still may go (the flight's arrow).
    private var splashReady: () -> Boolean = { true }

    private fun dropSplashStill() {
        splashStill?.let { (it.parent as? android.view.ViewGroup)?.removeView(it) }
        splashStill = null
    }

    // The still goes once the launch screen has drawn under it twice, with what the exit listener put on it drawn too.
    // Taken away at once, a frame could show the launch screen's color with no arrow: Android's icon not shown yet and
    // the flight's not drawn yet.
    private fun dropSplashStillUnder(splash: android.view.View) {
        val still = splashStill ?: return
        var frames = 0
        fun check() {
            if (splashStill !== still) return
            frames++
            if (frames >= 2 && (splashReady() || frames > 30)) dropSplashStill() else splash.postOnAnimation { check() }
        }
        splash.postOnAnimation { check() }
    }

    // Android takes its launch screen away when Kav reports its copy shown: on the frame after the one that hides the
    // launch screen, without waiting for that one to reach the screen. When it came late, the launch screen was taken
    // away first, its icon before its color: a frame with no arrow. Kav waits at the start of the next frame, just
    // before the report, until the hiding frame is in (at most 200 ms).
    @androidx.annotation.RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun holdSplashReportUntilShown() {
        val decor = window.decorView as android.view.ViewGroup
        decor.setOnHierarchyChangeListener(object : android.view.ViewGroup.OnHierarchyChangeListener {
            override fun onChildViewAdded(parent: android.view.View?, child: android.view.View?) {
                if (child !is android.window.SplashScreenView) return
                decor.setOnHierarchyChangeListener(null)
                val shown = java.util.concurrent.CountDownLatch(1)
                // Goes with Android's own transaction that hides the launch screen, on Kav's next drawn frame.
                val marker = android.view.SurfaceControl.Transaction().addTransactionCommittedListener({ it.run() }) { shown.countDown() }
                if (window.rootSurfaceControl?.applyTransactionOnDraw(marker) != true) return
                // Added before Android's own listener, which posts the report: this wait runs just before it.
                child.viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
                    override fun onPreDraw(): Boolean {
                        child.viewTreeObserver.removeOnPreDrawListener(this)
                        decor.postOnAnimation { shown.await(200, java.util.concurrent.TimeUnit.MILLISECONDS) }
                        return true
                    }
                })
            }
            override fun onChildViewRemoved(parent: android.view.View?, child: android.view.View?) {}
        })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null && uk.noammm.kav.ext.SafeStart.take(this, intent)) return
        // The settings files Home's first frame reads (HomeOrder, OldHome, StartNotice, OnBus), read from the disk now on
        // a thread of their own: the first frame, after the launch screen's animation, finds them read instead of waiting.
        Thread({
            for (name in listOf("home-order", "home-look", "notice", "kav_onbus")) runCatching { applicationContext.getSharedPreferences(name, MODE_PRIVATE).all }
        }, "kav-prefs-ahead").start()
        Openings.count++
        if (savedInstanceState == null) Openings.popups++
        // A new activity after one whose spare map was let go in the background (onTrimMemory) never gets onRestart.
        uk.noammm.kav.ui.SpareMap.back()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // The launch screen's colors, as Android drew it (LaunchLook).
            val launch = LaunchLook.of(this)
            val launchBg = LaunchLook.bg(launch)
            val launchInk = LaunchLook.ink(launch)
            // The launch screen's arrow swoops off with its trail as Home shows through (SplashFlight); Kav is already
            // drawn by now, and usable all along.
            if (savedInstanceState == null) {
                Openings.launched = false
                // In case the launch screen never hands over, 1.5 s from Kav's first frame, not from here: a slow
                // phone can take longer than that just to draw it.
                window.decorView.doOnPreDraw { it.postDelayed({ Openings.launched = true }, 1500) }
                // Kav's first frame waits until the launch screen's own arrow animation (600 ms, splash_icon) has
                // played: a quicker first frame hands over an arrow still animating, and Home showed for two frames
                // before the flight took over.
                // It started about when the process did, or, with Kav still in memory, about now.
                val now = android.os.SystemClock.uptimeMillis()
                val playedBy = android.os.Process.getStartUptimeMillis().takeIf { now - it < 2000 }.let { it ?: now } + 600
                if (now < playedBy && android.animation.ValueAnimator.areAnimatorsEnabled()) {
                    val content = findViewById<android.view.View>(android.R.id.content)
                    content.viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
                        // A held frame is tried again on the next one.
                        override fun onPreDraw(): Boolean {
                            if (android.os.SystemClock.uptimeMillis() < playedBy) return false
                            content.viewTreeObserver.removeOnPreDrawListener(this)
                            return true
                        }
                    })
                }
                // Android hands its launch screen over (the exit listener under this) only once Kav's first frame is
                // drawn, so that frame showed Home between the two. Over Kav until then: the launch screen as it ends,
                // its color with the arrow where Android draws its icon (192 dp, centered), in SplashFlight's first pose.
                if (android.animation.ValueAnimator.areAnimatorsEnabled()) {
                    val still = android.widget.FrameLayout(this).apply { setBackgroundColor(launchBg) }
                    val spot = android.view.View(this)
                    val side = kotlin.math.round(192 * resources.displayMetrics.density).toInt()
                    still.addView(spot, android.widget.FrameLayout.LayoutParams(side, side, android.view.Gravity.CENTER))
                    still.addView(SplashFlight(this, spot, Long.MAX_VALUE, Prefs.accent(this), launchInk),
                        android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
                    // Over the launch screen too, once Android puts it in Kav's window, until it has its arrow.
                    still.outlineProvider = null
                    still.translationZ = 1000f
                    (window.decorView as android.view.ViewGroup).addView(still,
                        android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
                    splashStill = still
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) holdSplashReportUntilShown()
                    // In case the hand-over never comes, 2.5 s from Kav's first frame: from here, a slow start lost the
                    // still before the hand-over.
                    window.decorView.doOnPreDraw { still.postDelayed({ if (splashStill === still) dropSplashStill() }, 2500) }
                }
            }
            splashScreen.setOnExitAnimationListener { splash ->
                dropSplashStillUnder(splash)
                val icon = splash.iconView
                // With animations off (or no icon on this launch screen) there is no flight: Kav at once.
                if (icon == null || !android.animation.ValueAnimator.areAnimatorsEnabled()) {
                    splash.remove()
                    Openings.launched = true
                    return@setOnExitAnimationListener
                }
                // In setup the arrow flies on into Welcome's icon instead (SetupLogo), drawn by setup itself: it is
                // already drawn under the launch screen, as the launch screen leaves it.
                if (!Prefs.onboarded(this)) {
                    val at = IntArray(2).also { icon.getLocationInWindow(it) }
                    uk.noammm.kav.ui.launchIcon = floatArrayOf(at[0] + icon.width / 2f, at[1] + icon.height / 2f, icon.width.toFloat())
                    // The launch screen draws the arrow itself as it was left, Android's icon goes the frame after, and
                    // the frame after that the launch screen clears to setup's arrow under it. It is taken away later,
                    // when nothing of it shows: taken away at once, it left a frame or two with no arrow.
                    val still = SplashFlight(this, icon, Long.MAX_VALUE, K.accent.toArgb(), launchInk)
                    splash.setBackgroundColor(launchBg)
                    splash.addView(still, android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
                    Openings.launched = true
                    splash.postOnAnimation {
                        icon.alpha = 0f
                        splash.postOnAnimation {
                            splash.removeView(still)
                            splash.setBackgroundColor(android.graphics.Color.TRANSPARENT)
                            splash.postDelayed({ splash.remove() }, 500)
                        }
                    }
                    return@setOnExitAnimationListener
                }
                // How far the launch screen's own animation got, so the arrow takes off from where it is.
                val played = splash.iconAnimationStart?.let { java.time.Duration.between(it, java.time.Instant.now()).toMillis() } ?: Long.MAX_VALUE
                val flight = SplashFlight(this, icon, played, K.accent.toArgb(), launchInk)
                // The launch screen's color from the first frame, before the animator's first tick sets it.
                splash.setBackgroundColor(launchBg)
                splash.addView(flight, android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
                splashReady = { flight.drawn }
                android.animation.TimeAnimator().apply {
                    setTimeListener { animator, elapsed, sinceLast ->
                        // Let Home's local map draw behind the launch screen before revealing it. A failed map
                        // must not keep the rest of Kav covered.
                        if (uk.noammm.kav.ui.HomeMap.pending && elapsed < 4000) return@setTimeListener
                        // At most two frames' time per frame: when Kav's first frames hold the main thread up, the
                        // flight waits for them instead of jumping to its end unseen.
                        flight.t = minOf(SplashFlight.TOTAL, flight.t + minOf(sinceLast, 33L))
                        // Android's icon (always over the views) goes once the flight's arrow has been drawn under it.
                        if (flight.t > 0f) icon.alpha = 0f
                        splash.setBackgroundColor(androidx.core.graphics.ColorUtils.setAlphaComponent(launchBg, (255 * flight.backdrop).toInt()))
                        flight.invalidate()
                        if (flight.t >= SplashFlight.TOTAL) {
                            animator.cancel()
                            splash.remove()
                            Openings.launched = true
                        }
                    }
                }.start()
            }
        }
        enableEdgeToEdge()
        Prefs.upgrade(this)
        K.accent = Color(Prefs.accent(this))
        K.applyTheme(Prefs.look(this))
        K.followsSystem = Prefs.followsSystem(this)
        K.liquid = Prefs.liquidGlass(this)
        K.lineBadgeAppearance = Prefs.lineBadges(this)
        Shown.co2 = Prefs.showCo2(this)
        Shown.accessibility = Prefs.showAccessibility(this)
        Shown.fareProfile = Prefs.fareProfile(this)
        uk.noammm.kav.ui.FareFromRavPass.load(this)
        uk.noammm.kav.data.RideAlerts.picked = Prefs.alertSources(this)
        uk.noammm.kav.data.RideAlerts.language = Prefs.alertLanguage(this)
        uk.noammm.kav.data.GoogleSession.init(this)
        uk.noammm.kav.data.GoogleCrowd.init(this)
        Prefs.applyCrowd(this)
        uk.noammm.kav.ui.StopPhotos.enabled = Prefs.stopPhotos(this)
        Shown.updatePrompts = Prefs.updatePrompts(this)
        Shown.usualLate = Prefs.usualLate(this)
        // An extension taking over paying, or letting it go: the pay buttons follow (PayMode).
        val app = applicationContext
        uk.noammm.kav.ext.Actions.changed = { android.os.Handler(android.os.Looper.getMainLooper()).post { uk.noammm.kav.ui.PayMode.refresh(app) } }
        uk.noammm.kav.ui.PayMode.refresh(this)
        Shown.twelveHour = Prefs.twelveHour(this)
        GoogleMaps.shareLocation = !Prefs.privateSearch(this)
        uk.noammm.kav.data.Search.provider = uk.noammm.kav.data.Search.of(Prefs.placeSearch(this))
        uk.noammm.kav.data.Addresses.checkHouse = Prefs.houseCheck(this)
        Prefs.loadSources(this)
        StopNames.english = Prefs.stopNamesEnglish(this)
        MapFile.type = Prefs.mapType(this)
        MapFile.labels = Prefs.mapLabels(this)
        MapFile.buildings3d = Prefs.buildings3d(this)
        MapFile.ghostBuses = Prefs.ghostBuses(this)
        MapFile.keep = Prefs.keepMap(this)
        MapFile.init(this)
        uk.noammm.kav.data.Timetable.init(this)
        uk.noammm.kav.data.Schedules.init(this)
        KavPlan.init(this)
        uk.noammm.kav.ui.StopPhotos.init(this)
        uk.noammm.kav.data.PlacePhotos.init(this)
        // Home's card opens with the latest route and its end's photo already read.
        Thread { uk.noammm.kav.ui.LatestRoute.preload(applicationContext) }.start()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            addOnPictureInPictureModeChangedListener { Pip.active = it.isInPictureInPictureMode }
        }
        T.lang = Prefs.lang(this)
        // Restored, or reopened from Recents: the link or backup was already handled.
        val fresh = savedInstanceState == null && (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) == 0
        if (fresh && !PendingSavedTrip.offer(intent) && !uk.noammm.kav.ui.PendingExtension.offer(intent) && !PendingBackup.offer(this, intent?.data)) linkOf(intent)?.let { PendingLink.plan = it }
        if (fresh) intent?.getStringExtra(LineAlerts.EXTRA_STOP)?.let { PendingStop.key = it }
        if (fresh) intent?.getStringExtra(uk.noammm.kav.data.PayCalls.EXTRA_TICKET)?.let { TicketStore.opened = it }
        if (fresh) PayEntry.take(this, intent)
        if (fresh) ExtWidgets.take(this, intent)
        // A force stop drops the alerts' alarms.
        LineAlerts.reschedule(this)
        LastBus.reschedule(this)
        LeaveNow.reschedule(this)
        // Updates in the background, which must know when Kav is in front so as not to run then.
        Checks.watch(this)
        setContent {
            val light = K.light
            val bg = K.bg
            // Over a skin's top and tab bars, the bars' icons as their ink reads.
            val lightTop = K.skin?.get("topBar")?.ink?.let { it.luminance() < .5f } ?: light
            val lightBottom = K.skin?.get("tabBar")?.ink?.let { it.luminance() < .5f } ?: light
            val view = androidx.compose.ui.platform.LocalView.current
            androidx.compose.runtime.SideEffect {
                val bars = androidx.core.view.WindowCompat.getInsetsController(window, view)
                bars.isAppearanceLightStatusBars = lightTop
                bars.isAppearanceLightNavigationBars = lightBottom
                // Before Android 10 the navigation bar keeps a light scrim behind dark-theme icons.
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) window.navigationBarColor = bg.toArgb()
            }
            KavTheme {
                CompositionLocalProvider(
                    LocalLayoutDirection provides if (T.rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
                ) { LanguageSwitch { ServiceAlerts { Root() } } }
            }
        }
    }

    fun updatePipParams() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val builder = PictureInPictureParams.Builder().setAspectRatio(Rational(2, 1))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) builder.setAutoEnterEnabled(Pip.wanted).setSeamlessResizeEnabled(false)
        runCatching { setPictureInPictureParams(builder.build()) }
    }

    // Kav's task in split screen or not, for the button over Rav-Pass in it (PayOverlay.split).
    override fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig)
        uk.noammm.kav.ui.PayOverlay.split = isInMultiWindowMode
    }

    // Kav's own screen in front again: the button over Rav-Pass goes at once.
    override fun onResume() {
        super.onResume()
        uk.noammm.kav.ext.Actions.resumed(this)
        uk.noammm.kav.ui.PayOverlay.resumed(this, isInMultiWindowMode)
        // A permission "Pay with Rav-Pass" needs may have been taken away, or given, while Kav was away.
        uk.noammm.kav.ui.PayMode.refresh(this)
        PayEntry.resumed(this)
        // Kav is in front again after every location prompt, so it sees each refusal here.
        uk.noammm.kav.ui.LocationTap.note(this)
        SavedTripReminders.reschedule(this)
    }

    override fun onPause() {
        super.onPause()
        uk.noammm.kav.ext.Actions.paused(this)
    }

    // Kav out of sight, with paying maybe switched in its settings: the shortcuts, tile and ticket notification follow.
    override fun onStop() {
        super.onStop()
        Openings.leftAt = android.os.SystemClock.elapsedRealtime()
        PayEntry.sync(this)
        // The next launch screen in the look the rider may have changed.
        LaunchLook.remember(this)
        // Extensions' home screen widgets drawn again, in the look the rider may have changed, and the next buses' too.
        ExtWidgets.left(this)
        DeparturesWidget.redraw(this)
    }

    // Kav opened: extensions' home screen widgets asked for their content again.
    override fun onStart() {
        super.onStart()
        ExtWidgets.opened(this)
    }

    // Back to the front from another app: an opening too (Home's "Where to?" types itself once per opening).
    override fun onRestart() {
        super.onRestart()
        Openings.count++
        if (android.os.SystemClock.elapsedRealtime() - Openings.leftAt >= Openings.AWAY_MS) Openings.popups++
        uk.noammm.kav.ui.SpareMap.back()
    }

    // The phone short of memory with Kav in the background: the map kept drawn for the next screen goes, until Kav is
    // back. A Kav that takes less room there is one Android is slower to close.
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) uk.noammm.kav.ui.SpareMap.drop()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Pip.wanted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            runCatching { enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(Rational(2, 1)).build()) }
        }
    }

    // Kav takes changes of the phone's dark theme itself (uiMode, in the manifest), so nothing starts again: the System look
    // goes with it here, as it changes.
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        val look = Prefs.look(this)
        if (K.followsSystem && look != K.look) K.restyle { K.applyTheme(look) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (uk.noammm.kav.ext.SafeStart.take(this, intent)) return
        if (PayEntry.take(this, intent)) return
        if (ExtWidgets.take(this, intent)) return
        if (PendingSavedTrip.offer(intent)) return
        intent.getStringExtra(uk.noammm.kav.data.PayCalls.EXTRA_TICKET)?.let { TicketStore.opened = it; return }
        intent.getStringExtra(LineAlerts.EXTRA_STOP)?.let { PendingStop.key = it; return }
        if (uk.noammm.kav.ui.PendingExtension.offer(intent)) return
        if (PendingBackup.offer(this, intent.data)) return
        linkOf(intent)?.let { PendingLink.plan = it }
    }

    // A link opened in Kav, or the first link that opens a trip in a message shared to Kav. A message without one says so,
    // as does a link Kav doesn't open (one naming a server that isn't Kav's or the rider's own): nothing is asked of it.
    private fun linkOf(intent: Intent?): TripLink.Plan? {
        if (intent?.action != Intent.ACTION_SEND) return TripLink.parse(intent?.dataString) ?: run {
            if (intent?.dataString?.let { Regex("^(kav|https?)://", RegexOption.IGNORE_CASE).containsMatchIn(it) } == true)
                android.widget.Toast.makeText(this, T("Couldn't open this shared trip.", "לא ניתן לפתוח את הנסיעה המשותפת."),
                    android.widget.Toast.LENGTH_LONG).show()
            null
        }
        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
        return TripLink.inText(text) ?: run {
            // An extension may open it (link.shared); Shell says there's no trip link when none does.
            if (!text.isNullOrBlank()) PendingShared.text = text
            else android.widget.Toast.makeText(this, noTripLink(), android.widget.Toast.LENGTH_LONG).show()
            null
        }
    }
}

fun noTripLink() = T("There's no trip link in what was shared.", "אין קישור לנסיעה במה ששותף.")

// A destination changed on the way ("Change destination to here" on the ride's stop list): the trip ends at this
// stop of this leg, the ride's stops after it and the legs after it dropped (ui/Navigate.kt's cutTrip).
data class DestCut(val leg: Int, val stop: Int)

data class ActiveJourney(
    val trip: Transit.Itinerary,
    val resolved: Transit.Resolved,
    val fromLabel: String,
    val toLabel: String,
    val chosen: Map<Int, Int> = emptyMap(),
    val cut: DestCut? = null,
    // The rider began the trip where it starts: leaving that spot early starts it. A trip from elsewhere waits for its time.
    val fromHere: Boolean = true,
    // The stops on the way it was planned through (a search with "Add a stop"), so it's planned through them again.
    val stopovers: List<Transit.Place> = emptyList(),
    // The trips this one replaced, planned again on the way (Replan): a screen showing one of them shows this one.
    val before: List<Transit.Itinerary> = emptyList(),
)

// A search that found routes: where from and to, planned afresh when opened again.
data class RecentTrip(
    val from: Transit.Place?,
    val to: Transit.Place,
    val at: Long,
    val stopovers: List<Transit.Place> = emptyList(),
    // The extension that planned it (its namespace), which alone plans it again; empty for Kav's planners.
    val planner: String = "",
    // How many times this trip was searched, which tells the places the rider often goes to.
    val times: Int = 1,
)

// What search is told about where the user is while private search is on.
enum class Seen { NONE, CITY, PLACE }

class KavModel(net: Net? = null, ctx: Context? = null) : ViewModel() {
    var net by mutableStateOf(net)
    var netLoading by mutableStateOf(false)
    var netError by mutableStateOf<String?>(null)
    var netLoadAttempt by mutableIntStateOf(0)

    var tab by mutableStateOf(Tab.Directions)
    var settingsOpen by mutableStateOf(false)
    // The bus being reported to the ministry, while its report is open.
    internal var report by mutableStateOf<uk.noammm.kav.ui.ReportFor?>(null)
    // A report opened by a tap: an extension holding "report" goes first, and Kav's own opens the last one asked.
    private var reportAsked: uk.noammm.kav.ui.ReportFor? = null
    internal fun openReport(r: uk.noammm.kav.ui.ReportFor) {
        reportAsked = r
        if (!uk.noammm.kav.ext.Actions.take(null, "report") { uk.noammm.kav.ui.reportArgs(r) }) report = r
    }
    internal fun reportOwn() { reportAsked?.let { report = it } }
    var activeJourney by mutableStateOf<ActiveJourney?>(null)
    // A trip started away from Directions (Get off here, on a line's page), for Directions to open under way.
    var openJourney by mutableStateOf(false)
    var returnHome by mutableStateOf(false)

    var navigating by mutableStateOf(false)
    var liveShow by mutableStateOf(LiveShow.ALL)

    var journeyStep by mutableIntStateOf(0)
    // The step card navigation shows, which the rider can swipe away from the trip's step to look at another; -1 while
    // navigation isn't open. Told to extensions following the trip (TripEvents).
    var journeyShown by mutableIntStateOf(-1)

    var pendingFrom by mutableStateOf<Transit.Place?>(null)
    var pendingTo by mutableStateOf<Transit.Place?>(null)
    // A recent trip tapped outside Home (an extension's trips block), planned again as Home's own are.
    var pendingRecent by mutableStateOf<RecentTrip?>(null)
    var pendingLink by mutableStateOf<TripLink.Plan?>(null)
    fun openLinkOwn(plan: TripLink.Plan) {
        pendingLink = plan
        settingsOpen = false
        tab = Tab.Directions
    }
    var settingFavourite by mutableStateOf<uk.noammm.kav.ui.Favourite?>(null)

    // The rider's saved places, stops and lines, each kept here: an extension holding "place.save", "stop.save" or
    // "line.save" goes first, told the whole list as it would be kept.
    var favourites by mutableStateOf(ctx?.let { Prefs.favourites(it) } ?: emptyList())
    fun saveFavourites(ctx: Context, list: List<uk.noammm.kav.ui.Favourite>) {
        if (uk.noammm.kav.ext.Actions.take(null, "place.save") { org.json.JSONObject().put("places", org.json.JSONArray(list.map { f ->
                org.json.JSONObject().put("id", f.id).put("name", f.name).put("lat", f.place?.lat).put("lon", f.place?.lon)
            })) }) { placesAsked = list; return }
        saveFavouritesOwn(ctx, list)
    }
    // The list an extension was last asked to keep, for Kav's own (Kav.kavAction "place.save").
    var placesAsked: List<uk.noammm.kav.ui.Favourite>? = null
    fun saveFavouritesOwn(ctx: Context, list: List<uk.noammm.kav.ui.Favourite>) {
        favourites = list
        Prefs.saveFavourites(ctx, list)
    }

    var savedStops by mutableStateOf(ctx?.let { Prefs.savedStops(it) } ?: emptyList())
    fun saveStops(ctx: Context, keys: List<String>) {
        if (uk.noammm.kav.ext.Actions.take(null, "stop.save") { org.json.JSONObject().put("stops", org.json.JSONArray(keys)) }) return
        saveStopsOwn(ctx, keys)
    }
    fun saveStopsOwn(ctx: Context, keys: List<String>) {
        savedStops = keys; Prefs.setSavedStops(ctx, keys)
        // A stop no longer saved loses its name, so saved again it has none.
        uk.noammm.kav.data.SavedStopNames.kept(stopNames, keys).takeIf { it != stopNames }?.let { stopNames = it; Prefs.setSavedStopNames(ctx, it) }
        DeparturesWidget.refresh(ctx)
    }
    // The names the rider gave their saved stops, by stop key.
    var stopNames by mutableStateOf(ctx?.let { Prefs.savedStopNames(it) } ?: emptyMap())
    fun nameStop(ctx: Context, key: String, name: String) {
        stopNames = uk.noammm.kav.data.SavedStopNames.named(stopNames, key, name)
        Prefs.setSavedStopNames(ctx, stopNames)
        DeparturesWidget.redraw(ctx)
    }
    var savedLines by mutableStateOf(ctx?.let { Prefs.savedLines(it) } ?: emptyList())
    fun saveLines(ctx: Context, keys: List<String>) {
        if (uk.noammm.kav.ext.Actions.take(null, "line.save") { org.json.JSONObject().put("lines", org.json.JSONArray(keys)) }) return
        saveLinesOwn(ctx, keys)
    }
    fun saveLinesOwn(ctx: Context, keys: List<String>) { savedLines = keys; Prefs.setSavedLines(ctx, keys) }

    // The trips the rider kept from a trip's page (SavedTrips), in their order. Read off the phone as Kav starts and
    // after a backup is imported, and written there behind each change, one at a time in the order they were made, so
    // the files end as the list did.
    var savedTrips by mutableStateOf<List<uk.noammm.kav.data.SavedTrips.Entry>>(emptyList())
        private set
    private val savedTripsFiles = Mutex()
    private suspend fun <T> savedTripsFile(work: () -> T): T = savedTripsFiles.withLock { withContext(Dispatchers.IO) { work() } }
    fun loadSavedTrips(ctx: Context) {
        val dir = uk.noammm.kav.data.SavedTrips.dir(ctx)
        val asked = System.currentTimeMillis()
        viewModelScope.launch {
            val onPhone = savedTripsFile { uk.noammm.kav.data.SavedTrips.list(dir) }
            // One kept while the files were being read is not among them yet.
            savedTrips = savedTrips.filter { it.id > asked } + onPhone
        }
    }
    fun savedTrip(trip: Transit.Itinerary, fromLabel: String, toLabel: String): uk.noammm.kav.data.SavedTrips.Entry? =
        savedTrips.firstOrNull { uk.noammm.kav.data.SavedTrips.same(it.journey, trip, fromLabel, toLabel) }
    fun saveTrip(ctx: Context, journey: ActiveJourney) {
        if (savedTrip(journey.trip, journey.fromLabel, journey.toLabel) != null) return
        val dir = uk.noammm.kav.data.SavedTrips.dir(ctx)
        val entry = uk.noammm.kav.data.SavedTrips.Entry(System.currentTimeMillis(), journey)
        savedTrips = listOf(entry) + savedTrips
        viewModelScope.launch {
            // Not kept after all when the phone couldn't write it.
            if (!savedTripsFile { uk.noammm.kav.data.SavedTrips.save(dir, entry) }) savedTrips = savedTrips.filter { it.id != entry.id }
        }
    }
    fun removeSavedTrip(ctx: Context, id: Long) {
        val dir = uk.noammm.kav.data.SavedTrips.dir(ctx)
        savedTrips = savedTrips.filter { it.id != id }
        SavedTripReminders.remove(ctx, id)
        viewModelScope.launch { savedTripsFile { uk.noammm.kav.data.SavedTrips.remove(dir, id) } }
    }
    fun orderSavedTrips(ctx: Context, ids: List<Long>) {
        val dir = uk.noammm.kav.data.SavedTrips.dir(ctx)
        savedTrips = ids.mapNotNull { id -> savedTrips.firstOrNull { it.id == id } } + savedTrips.filter { it.id !in ids }
        val all = savedTrips.map { it.id }
        viewModelScope.launch { savedTripsFile { uk.noammm.kav.data.SavedTrips.reorder(dir, all) } }
    }
    var lineAlerts by mutableStateOf(ctx?.let { Prefs.lineAlerts(it) } ?: emptyList())
    // The rider adding or deleting a line alert: an extension holding line.alerts.save is told the whole list as it would
    // be kept, and keeps it itself.
    fun saveAlerts(ctx: Context, alerts: List<LineAlert>) {
        if (uk.noammm.kav.ext.Actions.take(null, "line.alerts.save") { org.json.JSONObject().put("alerts", org.json.JSONArray(alerts.map { it.json() })) }) return
        saveAlertsOwn(ctx, alerts)
    }
    fun saveAlertsOwn(ctx: Context, alerts: List<LineAlert>) {
        lineAlerts = alerts
        Prefs.setLineAlerts(ctx, alerts)
        LineAlerts.reschedule(ctx)
        LastBus.reschedule(ctx)
        LeaveNow.reschedule(ctx)
    }

    var stationStop by mutableIntStateOf(-1)
    var lineRoute by mutableIntStateOf(-1)
    // The stop to open on the line shown, when it was opened from a trip.
    var lineFocusStop by mutableIntStateOf(-1)
    // A line from the timetable's provider (Schedules) in place of the week's, the provider it came from, and the code
    // of the stop to open on it.
    var scheduleLine by mutableStateOf<uk.noammm.kav.data.Schedules.Line?>(null)
    var scheduleSource by mutableStateOf(Source.KAV)
    var scheduleStop by mutableIntStateOf(-1)
    private data class ReturnPage(
        val destination: Tab, val tab: Tab, val stationStop: Int, val lineRoute: Int,
        val lineFocusStop: Int, val scheduleLine: uk.noammm.kav.data.Schedules.Line?,
        val scheduleSource: Source, val scheduleStop: Int,
    )
    private val returns = ArrayDeque<ReturnPage>()
    fun rememberReturn(destination: Tab) {
        if (tab != destination) returns.addLast(ReturnPage(
            destination, tab, stationStop, lineRoute, lineFocusStop, scheduleLine, scheduleSource, scheduleStop,
        ))
    }
    private fun returnTo(destination: Tab): Boolean {
        val page = returns.lastOrNull()?.takeIf { it.destination == destination } ?: return false
        returns.removeLast()
        stationStop = page.stationStop; lineRoute = page.lineRoute; lineFocusStop = page.lineFocusStop
        scheduleLine = page.scheduleLine; scheduleSource = page.scheduleSource; scheduleStop = page.scheduleStop
        tab = page.tab
        return true
    }
    fun backFromLine() { if (!returnTo(Tab.Lines)) { lineRoute = -1; scheduleLine = null } }
    // Whether back from the tab goes to where it was opened from (a line found from an alert, say).
    fun returnsTo(destination: Tab) = returns.lastOrNull()?.destination == destination
    fun backFromStation() { if (!returnTo(Tab.Stations)) stationStop = -1 }
    // A stop's board opened by a tap: an extension holding "stop.open" goes first (ext/Actions.kt).
    fun openStation(stop: Int) { if (!uk.noammm.kav.ui.stopTaken(this, stop)) openStationOwn(stop) }
    fun openStationOwn(stop: Int) {
        rememberReturn(Tab.Stations)
        stationStop = stop; tab = Tab.Stations
    }
    // A tab tapped, Kav's own (also for an extension's Kav.kavAction "tab.open").
    fun openTab(t: Tab) {
        val on = tab == t
        settingsOpen = false
        if (on) resetOpenPages()
        // Home goes back to its start when tapped while on it; from another tab it's where it was left.
        if (t == Tab.Directions && on) returnHome = true
        tab = t
    }
    fun resetOpenPages() {
        stationStop = -1; lineRoute = -1; scheduleLine = null; returns.clear()
    }
    fun openSchedule(line: uk.noammm.kav.data.Schedules.Line, code: Int) {
        if (uk.noammm.kav.ui.lineTaken(this, line.number, net?.code?.indexOfFirst { it == code } ?: -1)) return
        rememberReturn(Tab.Lines)
        scheduleLine = line; scheduleSource = uk.noammm.kav.data.Schedules.source; scheduleStop = code
        lineRoute = -1; tab = Tab.Lines
    }

    var stopQuery by mutableStateOf("")
    var lineQuery by mutableStateOf("")
    var placeQuery by mutableStateOf("")

    var fix by mutableStateOf<Fix?>(null)
    var here by mutableStateOf<Pair<Double, Double>?>(null)
    private var hereAt by mutableLongStateOf(0L)
    var restored by mutableStateOf(false)
    var heading by mutableStateOf<Float?>(null)
    // A trip's map is on screen before the trip starts: it shows where you are and which way you face.
    var tripMapShown by mutableStateOf(false)
    // A line's page is open, with its map: the same, for where you are on the line.
    var lineMapShown by mutableStateOf(false)
    // Home's map is on screen: it turns with the way you face.
    var homeMapShown by mutableStateOf(false)

    var filters by mutableStateOf(ctx?.let { Prefs.filters(it) } ?: ResultFilter.entries.toSet())
        private set

    fun setFilter(ctx: Context, f: ResultFilter, on: Boolean) {
        filters = if (on) filters + f else filters - f
        Prefs.setFilter(ctx, f, on)
    }

    var prefsVersion by mutableIntStateOf(0)
        private set

    fun reloadPrefs(ctx: Context) {
        prefsVersion++
        favourites = Prefs.favourites(ctx)
        savedStops = Prefs.savedStops(ctx)
        stopNames = Prefs.savedStopNames(ctx)
        savedLines = Prefs.savedLines(ctx)
        loadSavedTrips(ctx)
        lineAlerts = Prefs.lineAlerts(ctx)
        LineAlerts.reschedule(ctx)
        LastBus.reschedule(ctx)
        LeaveNow.reschedule(ctx)
        filters = Prefs.filters(ctx)
        K.accent = Color(Prefs.accent(ctx))
        K.applyTheme(Prefs.look(ctx))
        K.followsSystem = Prefs.followsSystem(ctx)
        K.liquid = Prefs.liquidGlass(ctx)
        K.lineBadgeAppearance = Prefs.lineBadges(ctx)
        Shown.co2 = Prefs.showCo2(ctx)
        Shown.accessibility = Prefs.showAccessibility(ctx)
        Shown.fareProfile = Prefs.fareProfile(ctx)
        uk.noammm.kav.ui.FareFromRavPass.load(ctx)
        uk.noammm.kav.data.RideAlerts.picked = Prefs.alertSources(ctx)
        uk.noammm.kav.data.RideAlerts.language = Prefs.alertLanguage(ctx)
        Prefs.applyCrowd(ctx)
        uk.noammm.kav.ui.StopPhotos.enabled = Prefs.stopPhotos(ctx)
        Shown.updatePrompts = Prefs.updatePrompts(ctx)
        Shown.usualLate = Prefs.usualLate(ctx)
        uk.noammm.kav.ui.PayMode.refresh(ctx)
        Checks.ensure(ctx)
        Shown.twelveHour = Prefs.twelveHour(ctx)
        GoogleMaps.shareLocation = !Prefs.privateSearch(ctx)
        uk.noammm.kav.data.Search.provider = uk.noammm.kav.data.Search.of(Prefs.placeSearch(ctx))
        uk.noammm.kav.data.Addresses.checkHouse = Prefs.houseCheck(ctx)
        Prefs.loadSources(ctx)
        StopNames.english = Prefs.stopNamesEnglish(ctx)
        MapFile.type = Prefs.mapType(ctx)
        MapFile.labels = Prefs.mapLabels(ctx)
        MapFile.buildings3d = Prefs.buildings3d(ctx)
        MapFile.ghostBuses = Prefs.ghostBuses(ctx)
        seen = Prefs.seen(ctx)
        seenPlace = Prefs.seenPlace(ctx)
        T.switchTo(Prefs.lang(ctx))
    }

    // One-off positions for maps and planning; only tracked fixes move a trip's steps on.
    fun locate(lat: Double, lon: Double) {
        here = lat to lon
        hereAt = System.currentTimeMillis() / 1000
        roughFix = Fix(lat, lon, hereAt)
    }

    fun track(lat: Double, lon: Double, speed: Float, at: Long, accuracy: Float) {
        here = lat to lon
        hereAt = at
        fix = Fix(lat, lon, at, speed, accuracy)
        stepFix = fix
    }

    // A one-off or rough position can guide the camera. Only a rough one that was tracked moves the trip's steps on (stepFix).
    var roughFix by mutableStateOf<Fix?>(null)
        private set

    fun glimpse(lat: Double, lon: Double, speed: Float, at: Long, accuracy: Float) {
        here = lat to lon
        hereAt = at
        roughFix = Fix(lat, lon, at, speed, accuracy)
        stepFix = roughFix
    }

    // What moves the trip's steps on: the latest tracked fix, a rough one too, as the steps allow for how rough it is.
    var stepFix: Fix? = null
        private set

    // Recent enough to plan a trip from.
    val hereFresh: Boolean get() = System.currentTimeMillis() / 1000 - hereAt <= 120

    var seen by mutableStateOf(ctx?.let { Prefs.seen(it) } ?: Seen.CITY)
        private set
    var seenPlace by mutableStateOf(ctx?.let { Prefs.seenPlace(it) })
        private set
    @Volatile private var city: Transit.Place? = null

    fun setSeen(ctx: Context, how: Seen, place: Transit.Place? = seenPlace) {
        seen = how
        seenPlace = place
        Prefs.setSeen(ctx, how, place)
    }

    fun standIn(ctx: Context): Pair<Double, Double>? = when (seen) {
        Seen.NONE -> null
        Seen.CITY -> cityAround(ctx)?.let { it.lat to it.lon }
        Seen.PLACE -> seenPlace?.let { it.lat to it.lon }
    }

    // The centre of the town or city the user is in, found on the phone from the nearest stops'
    // locality, or of the closest one when none of those has a locality. Needs the timetable loaded.
    fun cityAround(ctx: Context): Transit.Place? {
        val net = Loaded.net
        val at = here
        if (net != null && at != null) {
            val own = net.nearestStops(at.first, at.second, k = 8)
                .firstOrNull { net.cityOf(it.first).isNotBlank() }?.first?.let { net.cityOf[it] }
            val c = own ?: net.cityCentre.indices.filter { net.cityCentre[it] != null }
                .minByOrNull { net.cityCentre[it]!!.let { p -> metres(at.first, at.second, p.first, p.second) } }
            val centre = c?.let { net.cityCentre.getOrNull(it) }
            if (c != null && centre != null) {
                val found = Transit.Place(net.city[c], "", centre.first, centre.second)
                if (found.name != city?.name) Prefs.setSeenCity(ctx, found)
                city = found
                return found
            }
        }
        return lastCity(ctx)
    }

    fun lastCity(ctx: Context): Transit.Place? = city ?: Prefs.seenCity(ctx).also { city = it }

    var update by mutableStateOf<Updates.Release?>(null)
    var updateDismissed by mutableStateOf(false)
    var updateProgress by mutableStateOf<Float?>(null)
    // Made into words when shown (Updates.Said), so they follow the language Kav shows then.
    var updateError by mutableStateOf<(() -> String)?>(null)
    var updateChecked by mutableStateOf(false)
    var updateFailed by mutableStateOf(false)

    // Check now (Settings): asks GitHub now, as the rider asked, and keeps the answer as the background check does.
    suspend fun checkForUpdate(ctx: Context) {
        try {
            val installed = Updates.installedVersion(ctx)
            val latest = withContext(Dispatchers.IO) { Updates.latest().also { Updates.store(ctx, it) } }
            update = latest.takeIf { Updates.isNewer(it.version, installed) }
            updateFailed = false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("KavUpdate", "update check failed", e)
            updateFailed = true
        } finally {
            updateChecked = true
        }
    }

    // Each time Kav opens: GitHub's newest release, so a new version is offered at once. Only checked here; downloading
    // it is the background check's (Checks). Offline, or with both update switches off, the last answer kept.
    suspend fun loadUpdate(ctx: Context) {
        if (Prefs.autoUpdate(ctx) || Prefs.updatePrompts(ctx)) {
            checkForUpdate(ctx)
            if (!updateFailed) {
                if (update != null) updateDismissed = false
                return
            }
        }
        val kept = withContext(Dispatchers.IO) { Updates.stored(ctx) } ?: return
        update = kept.takeIf { Updates.isNewer(it.version, Updates.installedVersion(ctx)) }
        updateChecked = true
    }

    // Outlives the dialog, so closing it doesn't drop the download.
    fun startUpdate(ctx: Context) {
        if (updateProgress != null) return
        val app = ctx.applicationContext
        viewModelScope.launch { installUpdate(app) }
    }

    private suspend fun installUpdate(ctx: Context) {
        val release = update ?: return
        if (!Updates.canInstall(ctx)) { Updates.askInstallPermission(ctx); return }
        updateError = null
        updateProgress = 0f
        try {
            // Checked as the background check's download is (AutoUpdate.accept); one turned away isn't fetched again.
            fun notKav() = Updates.Said("This update isn't signed as the Kav on this phone is", "העדכון הזה לא חתום כמו הKav שבטלפון")
            val file = withContext(Dispatchers.IO) {
                if (AutoUpdate.refused(ctx, release)) throw notKav()
                Updates.download(ctx, release) { done, total ->
                    updateProgress = if (total > 0) done.toFloat() / total else 0f
                }.also { if (!AutoUpdate.accept(ctx, release, it)) throw notKav() }
            }
            updateProgress = 1f
            Updates.install(ctx, file)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.e("KavUpdate", "update failed", e)
            updateError = { e.message ?: e.javaClass.simpleName }
        } finally {
            updateProgress = null
        }
    }
}

private val netLoadMutex = Mutex()

suspend fun loadNet(ctx: Context): Net = withContext(Dispatchers.Default) {
    netLoadMutex.withLock {
        Loaded.net ?: run {
            // The seven days from today as last downloaded. Kav doesn't come with a week: there's none before the first
            // download (Timetable.fetch).
            val n = uk.noammm.kav.data.Timetable.load(ctx) ?: throw java.io.IOException("No timetable on the phone yet")
            Loaded.store(n)
            n
        }
    }
}

@Composable
private fun Root() {
    val ctx = LocalContext.current
    var onboarded by remember { mutableStateOf(Prefs.onboarded(ctx)) }
    val app = ctx.applicationContext
    val model: KavModel = viewModel { KavModel(Loaded.net, app) }
    // Kav's own handling of its actions, for an extension's Kav.kavAction (ui/ExtActions.kt).
    remember(model) { uk.noammm.kav.ui.kavActions(model) }
    // Without a week on the phone (a fresh install, setup included, or a copy that didn't read) it's fetched in the
    // background and Kav opens as always: what needs the week shows it arriving (WeekArriving) and fills in when it's
    // in. With one, it's read meanwhile.
    val week = uk.noammm.kav.data.Timetable.state
    // Kav back in front: a week still on its way is tried for now rather than after a failed try's pause.
    val front = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(front) { front.repeatOnLifecycle(Lifecycle.State.STARTED) { uk.noammm.kav.data.Timetable.tryNow() } }
    LaunchedEffect(week) {
        if (week == uk.noammm.kav.data.Timetable.State.Missing) uk.noammm.kav.data.Timetable.fetch(app)
        if (week == uk.noammm.kav.data.Timetable.State.Ready) runCatching { loadNet(app) }.onSuccess { if (model.net == null) model.net = it }
    }
    if (!onboarded) {
        // Its paying step sets paying up with the same popup as Settings.
        Box(Modifier.fillMaxSize()) {
            OnboardingScreen(model) { Prefs.setOnboarded(ctx); onboarded = true }
            uk.noammm.kav.ui.PaySetupHost()
            // Its switch turned off asks here, as in Settings, and is never left waiting for Home.
            uk.noammm.kav.ui.PayOffAskHost()
        }
        return
    }
    // A new version is asked of GitHub at each opening. Vela's recipe (fixes for Google that need no update) comes from
    // what the background check (Checks) kept, as does a newer week of the timetable, taken in at the next start.
    LaunchedEffect(model, Openings.count) { model.loadUpdate(app) }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            runCatching { Checks.recipesAtOpen(app) }
        }
    }
    // The server chosen for live times not answering: said once when the app opens, and its live times again as soon as
    // it answers. Without internet it isn't the server, and nothing changes. The ministry can also stop answering the
    // server about stations while its snapshot is fine: said once, until a station's answer comes again.
    // The same for the server chosen to plan, checked with it when it's the same one: while it isn't answering, or
    // doesn't plan, no trip is planned.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(KavLive.source, KavPlan.source, KavLive.ownServer) {
        var opening = true
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                if (hasNetwork(app)) {
                    val asked = HashMap<String, KavLive.Check>()
                    suspend fun check(at: String) = asked.getOrPut(at) {
                        withContext(Dispatchers.IO) { KavLive.check(at, KavLive.keyFor(at)) }
                    }
                    val live = KavLive.server
                    val answers = check(live) as? KavLive.Check.Answers
                    val answering = answers?.live == true
                    KavLive.feedDown = answers != null && !answers.live
                    if (!answering && opening) android.widget.Toast.makeText(
                        app,
                        when {
                            KavLive.feedDown -> T("The Ministry of Transport's live feed isn't working right now",
                                "המידע בזמן אמת של משרד התחבורה לא פועל כרגע")
                            KavLive.own -> T("Your server isn't answering", "השרת שלכם לא עונה")
                            else -> T("Kav's server is offline", "השרת של Kav לא זמין")
                        },
                        android.widget.Toast.LENGTH_LONG,
                    ).show()
                    KavLive.up = answering
                    if (answering && !KavLive.stopsUp) withContext(Dispatchers.IO) { KavLive.stopsAnswering() }
                    val plans = KavPlan.server
                    val c = check(plans) as? KavLive.Check.Answers
                    if (c == null && opening && plans != live) android.widget.Toast.makeText(
                        app,
                        if (plans != KavLive.KAV_SERVER) T("Your server isn't answering · no trip planning", "השרת שלכם לא עונה · אין תכנון מסלולים")
                        else T("Kav's server is offline · no trip planning", "השרת של Kav לא זמין · אין תכנון מסלולים"),
                        android.widget.Toast.LENGTH_LONG,
                    ).show()
                    KavPlan.up = c != null
                    KavPlan.offered = plans == KavLive.KAV_SERVER || c?.planner != null
                    opening = false
                }
                kotlinx.coroutines.withTimeoutOrNull(if (KavLive.up && KavPlan.up) 30_000L else 15_000L) { KavLive.recheck.receive() }
            }
        }
    }
    var toldStops by remember { mutableStateOf(false) }
    LaunchedEffect(KavLive.stopsUp, KavLive.enabled) {
        if (KavLive.stopsUp || !KavLive.enabled || toldStops) return@LaunchedEffect
        toldStops = true
        android.widget.Toast.makeText(
            app, T("The ministry isn't answering", "משרד התחבורה לא עונה"),
            android.widget.Toast.LENGTH_LONG,
        ).show()
    }
    Box(Modifier.fillMaxSize()) {
        Shell(model)
        // Popups as Kav opens go through StartPopups only, one at a time: none of their own here.
        if (!Pip.active) StartPopups(model)
        uk.noammm.kav.ui.PaySetupHost()
        uk.noammm.kav.ui.PayOffAskHost()
        uk.noammm.kav.ui.EntranceAskHost()
        uk.noammm.kav.ui.LocationAskHost()
        uk.noammm.kav.ui.PayHistoryHost()
        uk.noammm.kav.ui.TicketOpenHost(model)
        // Kav's place and stop search for an extension's settings or code (ExtPickers.kt).
        uk.noammm.kav.ui.ExtPickHost(model)
        // Extensions' views over the whole screen (the part screen.overlay).
        uk.noammm.kav.ui.ScreenOverlay.Host(model.tab)
        // Setup's logo taking off as Home comes, over everything, right after setup.
        uk.noammm.kav.ui.SetupLeavingLayer()
        // The small window shows the trip, over whatever was open (a ticket showed instead of it on 15 Dec 2026), which
        // stays as it was for when Kav is opened again.
        if (Pip.active) PipOverlay(model)
    }
}

@Composable
private fun Shell(model: KavModel) {
    val ctx = LocalContext.current
    DisposableEffect(model) {
        val app = ctx.applicationContext
        GoogleMaps.standIn = { model.standIn(app) }
        onDispose { GoogleMaps.standIn = { null } }
    }
    // Keeps the town search sees current. The timetable is only loaded for it when the last town
    // found is unknown or a few kilometres away.
    val roughly = model.here?.let { (it.first * 100).toInt() to (it.second * 100).toInt() }
    LaunchedEffect(model.seen, roughly, uk.noammm.kav.data.Timetable.state == uk.noammm.kav.data.Timetable.State.Ready) {
        val at = model.here ?: return@LaunchedEffect
        if (model.seen != Seen.CITY) return@LaunchedEffect
        val app = ctx.applicationContext
        val last = model.lastCity(app)
        if (Loaded.net == null && last != null && metres(at.first, at.second, last.lat, last.lon) < 3_000) return@LaunchedEffect
        runCatching { loadNet(app) }
        withContext(Dispatchers.Default) { model.cityAround(app) }
    }
    val askLocation = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { granted ->
        if (granted.values.any { it }) requestLocationOnce(ctx) { model.locate(it.first, it.second) }
    }
    LaunchedEffect(Unit) {
        if (!hasPreciseLocation(ctx) && !locationAskedThisRun) askLocation.launch(LOCATION_PERMISSIONS)
    }
    val shellLifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(shellLifecycle) {
        shellLifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (hasLocationPermission(ctx)) requestLocationOnce(ctx) { model.locate(it.first, it.second) }
            // The trip service can only start tracking while the app is in front.
            if (model.activeJourney != null) TripService.show(ctx)
        }
    }

    LaunchedEffect(model) {
        // A week still arriving is shown arriving there (WithTimetable), and read once it's in.
        val ready = { uk.noammm.kav.data.Timetable.state == uk.noammm.kav.data.Timetable.State.Ready }
        snapshotFlow { Triple(model.tab, model.netLoadAttempt, ready()) }.collect { (tab, _, have) ->
            if (tab != Tab.Stations && tab != Tab.Lines) return@collect
            if (!have || model.net != null || model.netLoading || model.netError != null) return@collect
            model.netLoading = true
            try {
                model.net = loadNet(ctx).also { net -> launch { uk.noammm.kav.ui.warmLines(ctx, net, model.here) } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // A copy that didn't read is fetched again (Timetable.load), and shown arriving meanwhile.
                if (ready()) model.netError = e.message ?: e.javaClass.simpleName
            } finally {
                model.netLoading = false
            }
        }
    }
    // Once the timetable is read, what the first search and the Stops and Lines lists need is worked out meanwhile, so
    // each opens whole and the first letters typed find at once. Side by side, each on a core of its own.
    LaunchedEffect(model) {
        val net = snapshotFlow { Loaded.net }.first { it != null }!!
        launch(Dispatchers.Default) { net.stopType.size }
        launch(Dispatchers.Default) { net.stopWords.size }
        launch { uk.noammm.kav.ui.warmStops(net, snapshotFlow { model.here }.first { it != null }) }
        launch { uk.noammm.kav.ui.warmLines(ctx, net, model.here) }
    }

    LaunchedEffect(model) { model.loadSavedTrips(ctx) }

    LaunchedEffect(model) {
        withContext(Dispatchers.IO) { JourneyFile.load(ctx) }?.let { (journey, step) ->
            if (model.activeJourney == null) {
                val last = journey.steps().size - 1
                model.journeyStep = step.coerceIn(0, last.coerceAtLeast(0))
                model.activeJourney = journey
            }
        }
        model.restored = true
        snapshotFlow { model.activeJourney to model.journeyStep }.collect { (journey, step) ->
            withContext(Dispatchers.IO) {
                if (journey == null) JourneyFile.clear(ctx) else JourneyFile.save(ctx, journey, step)
            }
        }
    }

    // Extensions listening to trips (Kav.onTrip) are told as the trip followed starts, moves on to another step, is
    // planned again on the way, and ends (TripEvents). Followed here whether any listens or not, so one that starts
    // listening during a trip is told what comes next right.
    LaunchedEffect(model) {
        var was: uk.noammm.kav.ext.TripEvents.Seen? = null
        var wasJourney: ActiveJourney? = null
        var steps: Triple<Transit.Itinerary, DestCut?, List<uk.noammm.kav.ui.Step>>? = null
        snapshotFlow { Triple(model.activeJourney, model.journeyStep, model.journeyShown) }.collect { (journey, step, shown) ->
            val now = journey?.let { j ->
                val s = steps?.takeIf { it.first === j.trip && it.second == j.cut }?.third
                    ?: j.steps().also { steps = Triple(j.trip, j.cut, it) }
                uk.noammm.kav.ext.TripEvents.Seen(j.trip, step, s.lastIndex, shown, j.cut)
            }
            val events = uk.noammm.kav.ext.TripEvents.changes(was, now)
            val before = was; val ended = wasJourney
            was = now; wasJourney = journey
            if (events.isEmpty() || !uk.noammm.kav.ext.Native.listensToTrips()) return@collect
            val stepsNow = steps?.third.orEmpty()
            val fix = model.fix
            withContext(Dispatchers.Default) {
                for (e in events) runCatching {
                    val json = if (e == "end" && ended != null && before != null)
                        uk.noammm.kav.ext.TripEvents.json(e, ended, before.step, ended.steps(),
                            uk.noammm.kav.ext.TripEvents.reason(before), before.shown, fix)
                    else if (journey != null) uk.noammm.kav.ext.TripEvents.json(e, journey, step, stepsNow, shown = shown, fix = fix)
                    else null
                    json?.let { uk.noammm.kav.ext.Native.tripEvent(it.toString()) }
                }
            }
        }
    }

    // A tap on an extension's home screen widget (ExtWidgets): Kav at a stop or a line, the extension's own page or Kav's
    // planner, as the widget's action says; its page in Settings › Extensions, with its settings and switches, for its
    // settings and for one that's off. A stop and a line open the way a service alert's do.
    LaunchedEffect(model) {
        snapshotFlow { ExtWidgets.pending }.collect { o ->
            if (o == null) return@collect
            ExtWidgets.pending = null
            if (o.page || (o.tap as? uk.noammm.kav.ext.Widgets.Tap.Page)?.action == uk.noammm.kav.ext.Blocks.Action.Settings) {
                model.settingsOpen = true
                SettingsNav.wanted = "extensions"
                if (o.identity.isNotEmpty()) ExtUi.wanted = "e:${o.identity}"
                return@collect
            }
            when (val t = o.tap) {
                is uk.noammm.kav.ext.Widgets.Tap.Stop -> AlertLink.stop = t.code
                is uk.noammm.kav.ext.Widgets.Tap.Line -> AlertLink.line = t.number
                is uk.noammm.kav.ext.Widgets.Tap.Screen -> ExtPageNav.open(ExtEntry(o.identity, t.page, t.args))
                is uk.noammm.kav.ext.Widgets.Tap.Page -> when (val a = t.action) {
                    uk.noammm.kav.ext.Blocks.Action.Settings -> {}
                    is uk.noammm.kav.ext.Blocks.Action.Plan -> planTo(model, a)
                    is uk.noammm.kav.ext.Blocks.Action.Link -> openLink(ctx, a.url)
                }
                is uk.noammm.kav.ext.Widgets.Tap.Call, null -> {}
            }
        }
    }

    LaunchedEffect(model) {
        snapshotFlow { PendingSavedTrip.id }.collect { id ->
            if (id != null) model.tab = Tab.Directions
        }
    }
    LaunchedEffect(model) {
        snapshotFlow { PendingStop.key }.collect { key ->
            if (key == null) return@collect
            PendingStop.key = null
            // Tapped before any screen has loaded the timetable.
            val net = model.net ?: runCatching { withContext(Dispatchers.Default) { loadNet(ctx) } }.getOrNull() ?: return@collect
            val stop = net.stopOfKey(key).takeIf { it >= 0 } ?: return@collect
            model.settingsOpen = false
            // As any stop opened: an extension holding stop.open goes first.
            if (!uk.noammm.kav.ui.stopTaken(model, stop)) { model.stationStop = stop; model.tab = Tab.Stations }
        }
    }

    // The tab an alert's stop or line was opened from, till the rider is back on it (or goes elsewhere).
    var alertFrom by remember { mutableStateOf<Tab?>(null) }
    val reopenAlert = uk.noammm.kav.ui.LocalServiceAlertOpener.current
    LaunchedEffect(model) {
        snapshotFlow { AlertLink.stop to AlertLink.line }.collect { (code, number) ->
            if (code == null && number == null) return@collect
            AlertLink.stop = null; AlertLink.line = null
            val from = model.tab
            model.settingsOpen = false
            if (code != null) {
                val net = model.net ?: runCatching { withContext(Dispatchers.Default) { loadNet(ctx) } }.getOrNull() ?: return@collect
                val stop = uk.noammm.kav.data.KavLive.stopOfCode(net, code).takeIf { it >= 0 } ?: return@collect
                model.openStation(stop)
            } else if (number != null) {
                model.rememberReturn(Tab.Lines)
                model.scheduleLine = null; model.lineRoute = -1; model.lineFocusStop = -1
                model.lineQuery = number; model.tab = Tab.Lines
            }
            alertFrom = from
        }
    }
    LaunchedEffect(model) {
        snapshotFlow { model.tab }.collect { tab ->
            val from = alertFrom ?: return@collect
            when (tab) {
                from -> { alertFrom = null; AlertLink.alert?.let(reopenAlert); AlertLink.alert = null }
                Tab.Lines, Tab.Stations -> {}
                else -> { alertFrom = null; AlertLink.alert = null }
            }
        }
    }

    LaunchedEffect(model) {
        snapshotFlow { PendingLink.plan }.collect { plan ->
            if (plan == null) return@collect
            PendingLink.plan = null
            val somewhere = plan.toLat != null && plan.toLon != null
            if (!somewhere && plan.toName == null && plan.shared == null) return@collect
            // A link Kav was opened with: an extension holding link.open is told the trip it asks for first.
            LinkAsked.plan = plan
            if (uk.noammm.kav.ext.Actions.take(null, "link.open") { LinkAsked.args(plan) }) return@collect
            model.openLinkOwn(plan)
        }
    }
    LaunchedEffect(model) {
        snapshotFlow { PendingShared.text }.collect { text ->
            if (text == null) return@collect
            PendingShared.text = null
            PendingShared.offered = text
            // Shared as Kav starts: its extensions may still be starting.
            withContext(Dispatchers.IO) { uk.noammm.kav.ext.ExtApp.awaitStarted(PendingShared.WAIT_MS) }
            if (uk.noammm.kav.ext.Actions.take(ctx, "link.shared") { PendingShared.args(text) }) return@collect
            android.widget.Toast.makeText(ctx, noTripLink(), android.widget.Toast.LENGTH_LONG).show()
        }
    }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(model, model.activeJourney?.trip) {
        // Asked at once as a trip starts or resumes: until then only the plan's own times are known, live at the
        // boarding stop alone, so the ride's other stops would show their estimates for a whole poll.
        var first = true
        while (true) {
            val journey = model.activeJourney ?: break
            // A trip Kav planned has its names already, and its live times come from where live locations do; an
            // extension's from its own publisher (KavPlan.live). Any other trip keeps what it was saved with.
            if (!KavPlan.refreshes(journey.trip)) break
            if (!first) delay(journey.resolved.pollSecs.coerceIn(15, 120) * 1000L)
            first = false
            val current = model.activeJourney?.takeIf { it.trip == journey.trip } ?: break
            val refreshed = withContext(Dispatchers.IO) { KavPlan.live(listOf(current.trip), current.resolved, ending = true) }
            val spots = withContext(Dispatchers.IO) { KavLive.tripSpots(current.trip, refreshed) }
            model.activeJourney?.takeIf { it.trip == journey.trip }?.let {
                val now = System.currentTimeMillis() / 1000
                val boarding = if (spots.isEmpty()) emptyMap() else refreshed.live.values.asSequence()
                    .filterNot { a -> a.hasLocation }
                    .map { a -> KavLive.tripPosition(a, spots, now) }
                    .filter { a -> a.hasLocation }.associateBy { a -> a.key }
                model.activeJourney = it.copy(resolved = refreshed.withLive(KavLive.fresher(refreshed.live, spots), boarding))
            }
        }
    }


    val journeyActive = model.activeJourney != null
    LaunchedEffect(journeyActive, lifecycle) {
        if (!journeyActive) return@LaunchedEffect
        // STARTED, not RESUMED: in picture-in-picture the activity is paused but still visible, and the small window
        // needs fresh fixes to advance; only when Kav goes to the background does it live on the trip service's fixes
        // (TripBridge.fix), which it asks for only as often as the step needs.
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val stop = trackLocation(ctx, onFix = { model.track(it.latitude, it.longitude, it.speed, it.fixTime(), it.fixAccuracy()) },
                onRough = { model.glimpse(it.latitude, it.longitude, it.speed, it.fixTime(), it.fixAccuracy()) })
            try { awaitCancellation() } finally { stop() }
        }
    }
    LaunchedEffect(model.activeJourney?.trip) {
        val journey = model.activeJourney ?: return@LaunchedEffect
        var arrivedAt = 0L
        while (true) {
            val current = model.activeJourney?.takeIf { it.trip === journey.trip } ?: break
            // Read with the journey each pass: a destination changed on the way (ActiveJourney.cut) shortens these.
            val steps = current.steps()
            val now = System.currentTimeMillis() / 1000
            val next = journeyProgress(
                steps, model.journeyStep, current.resolved, current.chosen,
                now, model.stepFix, canLocate(ctx), Prefs.beginTripsImmediately(ctx),
                current.fromHere,
            )
            // There: the trip shows it's arrived, and ends a little later, as its End trip would.
            if (arrivedAtEnd(steps, next, current.resolved, current.chosen, now, model.stepFix, current.cutTrip().arr)) {
                model.journeyStep = steps.lastIndex
                if (arrivedAt == 0L) arrivedAt = now
                else if (now - arrivedAt >= ARRIVED_END_S) { model.activeJourney = null; break }
            } else {
                arrivedAt = 0L
                if (next != model.journeyStep) model.journeyStep = next
            }
            // The trip service tells extensions the arrival (TripEvents.arrival); with notifications off it doesn't run.
            if (!TripService.showing) model.activeJourney?.let { j -> val step = model.journeyStep; val fix = model.fix
                withContext(Dispatchers.Default) { uk.noammm.kav.ext.TripEvents.arrival(j, step, fix) } }
            delay(2000)
        }
    }
    val askNotice = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }
    LaunchedEffect(journeyActive, model.restored) {
        if (!model.restored) return@LaunchedEffect
        if (!journeyActive) { TripService.stop(ctx); return@LaunchedEffect }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) askNotice.launch(Manifest.permission.POST_NOTIFICATIONS)
        while (true) {
            if (model.activeJourney != null) TripService.show(ctx)
            withTimeoutOrNull(30_000) {
                snapshotFlow { model.activeJourney to model.journeyStep }.drop(1).first()
            }
        }
    }
    DisposableEffect(model.restored) {
        if (model.restored) {
            TripBridge.end = { model.activeJourney = null }
            TripBridge.journey = { model.activeJourney?.let { it to model.journeyStep } }
            TripBridge.shown = { model.journeyShown }
            TripBridge.fix = {
                if (it.accuracy > ROUGH_FIX_M) model.glimpse(it.lat, it.lon, it.speed, it.at, it.accuracy)
                else model.track(it.lat, it.lon, it.speed, it.at, it.accuracy)
            }
            TripBridge.fixNow = { model.fix }
            // The step first, then the trip, as Kav's own New route from here sets them (ui/Navigate.kt).
            TripBridge.switchTo = { was, next, step ->
                (model.activeJourney === was).also { if (it) { model.journeyStep = step; model.activeJourney = next } }
            }
        }
        onDispose {
            TripBridge.end = null
            TripBridge.journey = null
            TripBridge.shown = null
            TripBridge.fix = null
            TripBridge.fixNow = null
            TripBridge.switchTo = null
        }
    }
    LaunchedEffect(model.navigating) {
        Pip.wanted = model.navigating
        (ctx as? MainActivity)?.updatePipParams()
    }
    // Starting the compass or the location is a few calls into the system that hold the main thread, frames missed,
    // so a map scrolled out of view or a tab left keeps them a while: scrolling back to it starts nothing.
    var tripMapKept by remember { mutableStateOf(false) }
    val mapShown = model.tripMapShown || model.lineMapShown
    LaunchedEffect(mapShown) {
        if (mapShown) tripMapKept = true else { delay(MAP_SENSORS_KEPT_MS); tripMapKept = false }
    }
    val headingWanted = model.navigating || tripMapKept || model.tab == Tab.Live || model.homeMapShown
    var headingKept by remember { mutableStateOf(false) }
    LaunchedEffect(headingWanted) {
        if (headingWanted) headingKept = true else { delay(MAP_SENSORS_KEPT_MS); headingKept = false }
    }
    LaunchedEffect(headingKept, lifecycle) {
        // The heading is kept while no map follows it, so one shown again draws the rider's arrow at once, turned the
        // last way, instead of the dot until the compass's first reading.
        if (!headingKept) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val stop = trackHeading(ctx, { model.here }) { model.heading = it }
            try { awaitCancellation() } finally { stop() }
        }
    }
    // The trip's map before it starts follows you as the Live tab's does, while it's on screen; a trip under way does
    // already.
    LaunchedEffect(tripMapKept && !journeyActive, lifecycle) {
        if (!tripMapKept || journeyActive) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val first = requestLocationOnce(ctx) { model.locate(it.first, it.second) }
            val follow = trackLocation(
                ctx, onFix = { model.locate(it.latitude, it.longitude) }, onRough = { model.locate(it.latitude, it.longitude) },
            )
            try { awaitCancellation() } finally { first(); follow() }
        }
    }

    // Whether the rider is on a bus, for Home's card, while Kav is in front (ui/OnBus.kt).
    uk.noammm.kav.ui.RideWatch()

    // The report form keeps Kav's own look under a theme (ExtLook); Settings and navigation are in the theme's.
    ExtLook.Protected(model.report != null)
    var exitAsk by remember { mutableStateOf(false) }
    BackHandler(enabled = !model.navigating) {
        when {
            // As Settings' own back button: it closes onto the tab it was opened over.
            model.settingsOpen -> model.settingsOpen = false
            model.tab != Tab.Directions -> {
                model.resetOpenPages()
                model.tab = Tab.Directions
            }
            else -> exitAsk = true
        }
    }
    if (exitAsk) ExitPrompt(tripKept = model.activeJourney != null, onStay = { exitAsk = false }) {
        exitAsk = false
        (ctx as? ComponentActivity)?.finish()
    }

    val liquid = rememberLiquidBackdrop()
    CompositionLocalProvider(LocalLiquidBackdrop provides liquid) {
    Box(Modifier.fillMaxSize().backdrop(maps = true) { drawRect(K.bg); K.skin?.background?.let { cover(it) } }) {
    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            // Clear over a skin's topBar, which screens draw on up behind it (topBar).
            Spacer(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.safeDrawing)
                .background(if (K.skin?.get("topBar") != null) Color.Transparent else K.bg))
        },
        bottomBar = {
            // Settings covers the bar in the overlay above this scaffold; its opening doesn't resize the tabs.
            val covered = model.report != null
            val shown = !model.navigating && !covered
            // While Settings or a sheet is open, the bar keeps its size but isn't placed: hidden only by its alpha it still
            // took taps, so a sheet's button over it (Done in the time sheet) opened a tab instead.
            androidx.compose.ui.layout.Layout({
                if (!shown) Spacer(Modifier.fillMaxWidth().windowInsetsBottomHeight(WindowInsets.safeDrawing))
                androidx.compose.animation.AnimatedVisibility(
                    shown,
                    enter = androidx.compose.animation.slideInVertically(spring(dampingRatio = 1f, stiffness = 400f)) { it } +
                        androidx.compose.animation.fadeIn(tween(200)),
                    exit = androidx.compose.animation.slideOutVertically(tween(200)) { it } +
                        androidx.compose.animation.fadeOut(tween(150)),
                ) { uk.noammm.kav.ui.KavPart("tabbar", model.tab, { org.json.JSONObject().put("tab", model.tab.name.lowercase()) }) { TabBar(model) } }
            }) { parts, limits ->
                val placed = parts.map { it.measure(limits.copy(minWidth = 0, minHeight = 0)) }
                val width = maxOf(limits.minWidth, placed.maxOfOrNull { it.width } ?: 0)
                val height = maxOf(limits.minHeight, placed.maxOfOrNull { it.height } ?: 0)
                layout(width, height) {
                    if (!model.settingsOpen && uk.noammm.kav.ui.Sheets.open == 0) placed.forEach { it.place(0, 0) }
                }
            }
        },
    ) { pad ->
        val direction = LocalLayoutDirection.current
        CompositionLocalProvider(LocalBottomBarInset provides pad.calculateBottomPadding()) {
        Box(Modifier.padding(
            start = pad.calculateStartPadding(direction), top = pad.calculateTopPadding(),
            end = pad.calculateEndPadding(direction),
        ).fillMaxSize().clipUnderTopBar()) {
        CompositionLocalProvider(LocalLiquidBackdrop provides null) {
            // Only the tabs feed the bar's glass.
            Box(Modifier.fillMaxSize()
                .then(if (K.liquid && liquid != null && StreetViewer.open == null) Modifier.liquidSource(liquid) else Modifier)) {
                TabStack(model.tab) { tab ->
                    when (tab) {
                        Tab.Directions -> DirectionsOnline(model)
                        Tab.Stations -> StationsScreen(model)
                        Tab.Lines -> LinesScreen(model)
                        Tab.Live -> LiveScreen(model)
                        Tab.Ext -> ExtTabScreen(model)
                    }
                }
            }
        }
        }
        }
    }
    val safe = WindowInsets.safeDrawing.asPaddingValues()
    val direction = LocalLayoutDirection.current
    CompositionLocalProvider(LocalLiquidBackdrop provides null, LocalBottomBarInset provides safe.calculateBottomPadding()) {
        Box(Modifier.padding(
            start = safe.calculateStartPadding(direction), top = safe.calculateTopPadding(),
            end = safe.calculateEndPadding(direction),
        ).fillMaxSize().clipUnderTopBar()) {
            // Prepare Settings after the first screen is drawn, before its first slide.
            var settingsReady by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) { delay(500); settingsReady = true }
            val settingsSlide = remember { androidx.compose.animation.core.Animatable(1f) }
            LaunchedEffect(model.settingsOpen) {
                settingsSlide.animateTo(if (model.settingsOpen) 0f else 1f, tween(300))
            }
            if (settingsReady || model.settingsOpen) {
                TabLifecycle(model.settingsOpen) {
                    Box(Modifier.fillMaxSize().graphicsLayer {
                        translationY = size.height * settingsSlide.value
                    }) {
                        SettingsScreen(model, active = model.settingsOpen || settingsSlide.isRunning) { model.settingsOpen = false }
                    }
                }
            }
            var lastReport by remember { mutableStateOf(model.report) }
            model.report?.let { lastReport = it }
            androidx.compose.animation.AnimatedVisibility(
                model.report != null,
                enter = uk.noammm.kav.ui.modalIn(), exit = uk.noammm.kav.ui.modalOut(),
            ) {
                lastReport?.let { key(it) { ReportScreen(it) { model.report = null } } }
            }
            // An extension's pages, opened over Kav's screens (ExtPages.kt).
            ExtPageOverlay(model)
            // A stop in Street View or on the map, over whatever screen opened it.
            StreetViewHost()
        }
    }
    // A map drawn out of sight once, so the first screen with a map shows it whole at once.
    uk.noammm.kav.ui.MapWarmUp(model.here)
    }
    }
}

// Back on a tab, it's where it was left: each tab once opened keeps its page, scroll and map while another is in front.
// Behind another it isn't laid out or drawn, and its own lifecycle waits at CREATED, so what it polls, its map and its
// back handlers pause until it's back.
// A change fades through: the tab left fades out first and only then the next one fades in, so two tabs never show
// through each other.
@Composable
private fun TabStack(current: Tab, content: @Composable (Tab) -> Unit) {
    val seen = remember { ArrayList<Tab>() }
    val opened = remember(current) { seen.apply { if (current !in this) add(current) }.toList() }
    var visible by remember { mutableStateOf(current) }
    val fade = remember { androidx.compose.animation.core.Animatable(1f) }
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    LaunchedEffect(current) {
        focus.clearFocus()
        if (current != visible) {
            fade.animateTo(0f, tween((90 * fade.value).toInt(), easing = androidx.compose.animation.core.FastOutLinearInEasing))
            visible = current
        }
        if (fade.value < 1f) fade.animateTo(1f, tween(210, easing = androidx.compose.animation.core.LinearOutSlowInEasing))
    }
    // Fade over the real surface. Fading the tab's layer requires a still, which can show old stops or a former camera.
    Box(Modifier.fillMaxSize()) {
        androidx.compose.ui.layout.Layout(content = {
            opened.forEach { tab ->
                key(tab) { TabLifecycle(tab == visible) { Box(Modifier.fillMaxSize()) { content(tab) } } }
            }
        }) { measurables, constraints ->
            val page = measurables[opened.indexOf(visible)].measure(constraints)
            layout(constraints.maxWidth, constraints.maxHeight) { page.place(0, 0) }
        }
        Spacer(Modifier.fillMaxSize().drawBehind {
            if (fade.value < 1f) drawRect(K.bg, alpha = 1f - fade.value)
        })
    }
}

// A tab's own lifecycle: the screen's while the tab is in front, held at CREATED behind another one.
private class TabLife : androidx.lifecycle.LifecycleOwner {
    val registry = androidx.lifecycle.LifecycleRegistry(this)
    override val lifecycle: Lifecycle get() = registry
}

@Composable
private fun TabLifecycle(shown: Boolean, content: @Composable () -> Unit) {
    val screen = LocalLifecycleOwner.current.lifecycle
    val life = remember { TabLife() }
    DisposableEffect(screen, shown) {
        val follow = androidx.lifecycle.LifecycleEventObserver { _, _ ->
            life.registry.currentState = if (shown) screen.currentState else minOf(screen.currentState, Lifecycle.State.CREATED)
        }
        screen.addObserver(follow)
        onDispose { screen.removeObserver(follow) }
    }
    CompositionLocalProvider(LocalLifecycleOwner provides life) { content() }
}

@Composable
internal fun ImportPrompt(model: KavModel) {
    val ctx = LocalContext.current
    val uri = PendingBackup.uri ?: return
    var failed by remember(uri) { mutableStateOf<String?>(null) }
    var busy by remember(uri) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    uk.noammm.kav.ui.StartDialog(onDismissRequest = { if (!busy) PendingBackup.uri = null }) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(K.rCard)).background(K.surface1).padding(K.gap5),
            verticalArrangement = Arrangement.spacedBy(K.gap4),
        ) {
            Text(T("Import this backup?", "לייבא את הגיבוי הזה?"), style = K.type.title)
            // A failed import fades in over what the import does, in red, and the dialog eases to its new height.
            uk.noammm.kav.ui.ChangingText(
                failed ?: T(
                    "It replaces your saved places, trips, searches and settings.",
                    "הוא מחליף את המקומות השמורים, הנסיעות, החיפושים וההגדרות שלכם.",
                ),
            ) { said -> Text(said, fontSize = 14.sp, color = if (said == failed) K.critical else K.dim, lineHeight = 20.sp) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(K.gap2)) {
                KavButton(
                    T("Cancel", "ביטול"), { if (!busy) PendingBackup.uri = null }, Modifier.weight(1f).heightIn(min = 52.dp),
                    style = ButtonStyle.Secondary,
                )
                KavButton(T("Import", "ייבוא"), {
                    busy = true
                    scope.launch {
                        Backup.read(ctx, uri)
                            .onSuccess { r ->
                                model.reloadPrefs(ctx)
                                if (PendingBackup.uri == uri) PendingBackup.uri = null
                                android.widget.Toast.makeText(
                                    ctx,
                                    T("Imported: ", "יובא: ") + listOf(
                                        T.count(r.favourites, "1 place", "מקום אחד", "places", "מקומות"),
                                        T.count(r.trips, "1 trip", "נסיעה אחת", "trips", "נסיעות"),
                                        T.count(r.recents, "1 search", "חיפוש אחד", "searches", "חיפושים"),
                                    ).joinToString(", "),
                                    android.widget.Toast.LENGTH_LONG,
                                ).show()
                            }
                            .onFailure { e -> failed = importError(e) }
                        busy = false
                    }
                }, Modifier.weight(1f), busy = busy)
            }
        }
    }
}

@Composable
internal fun LookPrompt(onDone: () -> Unit) {
    // Back and a tap outside keep the look as it is, as Done does.
    uk.noammm.kav.ui.StartDialog(onDismissRequest = onDone) {
        // A dialog is its own window, out of reach of the theme's fade: picking a look eases its colours instead.
        val surface = androidx.compose.animation.animateColorAsState(K.surface1, androidx.compose.animation.core.tween(300), label = "lookSurface").value
        val ink = androidx.compose.animation.animateColorAsState(K.text, androidx.compose.animation.core.tween(300), label = "lookInk").value
        val quiet = androidx.compose.animation.animateColorAsState(K.textSecondary, androidx.compose.animation.core.tween(300), label = "lookQuiet").value
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(K.rCard)).background(surface).padding(K.gap5),
        ) {
            Text(T("Pick a look", "בחרו מראה"), style = K.type.title, color = ink)
            LookChoices { Text(it, style = K.type.caption, color = quiet, modifier = Modifier.padding(top = K.gap4, bottom = K.gap2)) }
            KavButton(T("Done", "סיום"), onDone, Modifier.padding(top = K.gap5), wide = true)
        }
    }
}

// What happens to a trip under way is said only while there is one.
@Composable
private fun ExitPrompt(tripKept: Boolean, onStay: () -> Unit, onExit: () -> Unit) {
    Dialog(onDismissRequest = onStay) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(K.rCard)).background(K.surface1).padding(K.gap5),
            verticalArrangement = Arrangement.spacedBy(K.gap4),
        ) {
            Text(T("Exit Kav?", "לצאת מKav?"), style = K.type.title)
            if (tripKept) Text(T("A trip in progress is kept until you end it.", "נסיעה שמתבצעת נשמרת עד שתסיימו אותה."), fontSize = 14.sp, color = K.dim, lineHeight = 20.sp)
            // Back or a tap outside stays; no Stay button beside it (Noam, 27 Nov 2026).
            KavButton(T("Exit", "יציאה"), onExit, wide = true)
        }
    }
}

@Composable
private fun TabBar(model: KavModel) {
    // A glass block floating above the gesture area, which stays outside it, with the cards' corners and no hairline. The
    // chosen tab sits on the accent, its corners inside the bar's, and that one highlight slides from tab to tab; no
    // ripple, so nothing flashes.
    val pinned = ExtShown.tab
    val tabs = Tab.entries.filter { it != Tab.Ext || pinned != null }
    // Street View is a full-screen view of its own: the bar steps down while it's open, and no glass refracts the
    // moving picture.
    androidx.compose.animation.AnimatedVisibility(
        StreetViewer.open == null,
        enter = androidx.compose.animation.slideInVertically { it } + androidx.compose.animation.fadeIn(),
        exit = androidx.compose.animation.slideOutVertically { it } + androidx.compose.animation.fadeOut(),
    ) {
    // A skin's tabBar goes edge to edge and down behind the gesture area, its chosen tab on tabSelected.
    val bar = K.skin?.get("tabBar")
    val chosen = K.skin?.get("tabSelected")
    Box(contentAlignment = Alignment.BottomCenter) {
    // Under Kav's own bar, down to the screen's edge, is the background, as under the status bar: what scrolls behind
    // the bar fades out below it instead of showing under the gesture area (S Y, 13 Dec 2026).
    if (bar == null) Column(Modifier.fillMaxWidth()) {
        Spacer(Modifier.fillMaxWidth().height(K.gap2)
            .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, K.bg))))
        Spacer(Modifier.fillMaxWidth().windowInsetsBottomHeight(WindowInsets.navigationBars).background(K.bg))
    }
    BoxWithConstraints(
        if (bar != null) Modifier.skin(bar).navigationBarsPadding().fillMaxWidth().height(56.dp)
        else Modifier.navigationBarsPadding().padding(horizontal = K.gap4, vertical = K.gap2)
            .fillMaxWidth().height(64.dp).glassSurface(K.rCard, outline = false).padding(4.dp),
    ) {
        val thumb = if (chosen != null) androidx.compose.ui.graphics.RectangleShape else RoundedCornerShape(maxOf(K.rCard - 4.dp, 0.dp))
        val each = maxWidth / tabs.size
        val at by androidx.compose.animation.core.animateDpAsState(
            each * tabs.indexOf(model.tab).coerceAtLeast(0),
            androidx.compose.animation.core.spring(dampingRatio = 1f, stiffness = 500f), label = "tabThumb",
        )
        Box(Modifier.offset(x = at).width(each).fillMaxHeight().clip(thumb)
            .then(if (chosen != null) Modifier.skin(chosen) else Modifier.background(K.accent)))
        Row(Modifier.fillMaxSize().selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
            tabs.forEach { t ->
                val on = model.tab == t
                // A new look (a theme back as Settings closes) shows at once; only a change of tab eases.
                val ink = key(chosen?.ink, K.onAccent, bar?.ink, K.textSecondary) {
                    animateColorAsState(
                        if (on) chosen?.ink ?: K.onAccent else bar?.ink ?: K.textSecondary, androidx.compose.animation.core.tween(150), label = "tabInk",
                    ).value
                }
                Column(
                    Modifier.weight(1f).fillMaxHeight().clip(thumb).selectable(
                        on, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        indication = null, role = Role.Tab,
                    ) {
                        // The second tap of a double tap on a sheet's button (Done), which the bar is back under as the
                        // sheet goes down, was meant for the sheet: not a tab's.
                        val doubleTap = android.view.ViewConfiguration.getDoubleTapTimeout() + android.view.ViewConfiguration.getTapTimeout()
                        if (uk.noammm.kav.ui.Sheets.justClosed(SystemClock.uptimeMillis(), doubleTap.toLong())) return@selectable
                        // An extension holding "tab.open" goes first (ext/Actions.kt).
                        if (uk.noammm.kav.ext.Actions.take(null, "tab.open") { org.json.JSONObject().put("tab", t.name.lowercase()) }) return@selectable
                        model.openTab(t)
                    },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    val own = pinned?.icon?.takeIf { t == Tab.Ext }
                    if (own == null) TabGlyph(t, ink, 22.dp)
                    // The extension's own icon, its shape in the same color as the other tabs'. Drawn much smaller than it is.
                    else Image(
                        own, contentDescription = null, modifier = Modifier.size(22.dp),
                        colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(ink),
                        filterQuality = androidx.compose.ui.graphics.FilterQuality.Medium,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(t.label, style = K.type.caption, color = ink, maxLines = 1)
                }
            }
        }
    }
    }
}
}

@Composable
internal fun TabGlyph(tab: Tab, tint: Color, side: Dp = 18.dp) {
    Canvas(Modifier.size(side)) {
        val w = size.width; val h = size.height; val sw = w * 0.09f
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
            drawLine(tint, Offset(x1 * w, y1 * h), Offset(x2 * w, y2 * h), sw, StrokeCap.Round)
        when (tab) {
            Tab.Directions -> {
                line(.10f, .45f, .50f, .12f); line(.50f, .12f, .90f, .45f)
                line(.23f, .40f, .23f, .86f); line(.23f, .86f, .77f, .86f)
                line(.77f, .86f, .77f, .40f); line(.43f, .86f, .43f, .62f)
                line(.43f, .62f, .59f, .62f); line(.59f, .62f, .59f, .86f)
            }
            Tab.Stations -> {
                drawCircle(tint, w * .20f, Offset(w * .50f, h * .34f), style = androidx.compose.ui.graphics.drawscope.Stroke(sw))
                line(.50f, .54f, .50f, .86f); line(.32f, .86f, .68f, .86f)
            }
            // A list: its bullets at the start, on the right in Hebrew.
            Tab.Lines -> listOf(.22f, .50f, .78f).forEachIndexed { i, y ->
                fun x(f: Float) = if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl) 1f - f else f
                drawCircle(tint, w * .085f, Offset(w * x(.18f), h * y))
                line(x(.34f), y, x(if (i == 1) .86f else .70f), y)
            }
            // Four squares: a screen of someone else's.
            Tab.Ext -> listOf(.30f, .70f).forEach { x -> listOf(.30f, .70f).forEach { y ->
                drawRoundRect(tint, Offset(w * (x - .17f), h * (y - .17f)), androidx.compose.ui.geometry.Size(w * .34f, h * .34f),
                    androidx.compose.ui.geometry.CornerRadius(w * .08f), style = androidx.compose.ui.graphics.drawscope.Stroke(sw))
            } }
            Tab.Live -> {
                drawCircle(tint, w * .14f, Offset(w * .5f, h * .5f))
                drawCircle(tint, w * .30f, Offset(w * .5f, h * .5f), style = androidx.compose.ui.graphics.drawscope.Stroke(sw))
                drawCircle(tint, w * .46f, Offset(w * .5f, h * .5f), style = androidx.compose.ui.graphics.drawscope.Stroke(sw * .7f))
            }
        }
    }
}

fun hasLocationPermission(ctx: Context): Boolean =
    ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED

fun canLocate(ctx: Context): Boolean {
    val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return false
    return hasLocationPermission(ctx) && androidx.core.location.LocationManagerCompat.isLocationEnabled(lm)
}

fun hasPreciseLocation(ctx: Context): Boolean =
    ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED

val LOCATION_PERMISSIONS = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

// Setup's welcome asked for the location: whatever the answer, Kav doesn't ask again until it's next opened, and a
// rider who said no gets Live's own Use my location.
internal var locationAskedThisRun = false

private const val GOOD_FIX_M = 50f
private const val ROUGH_FIX_M = 75f
private const val VIEW_FIX_M = 200f
// How long the compass and the location stay on after the map that wanted them scrolled away or its tab was left.
private const val MAP_SENSORS_KEPT_MS = 15_000L

internal fun Location.fixTime(): Long =
    System.currentTimeMillis() / 1000 - (SystemClock.elapsedRealtimeNanos() - elapsedRealtimeNanos) / 1_000_000_000

internal fun Location.fixAccuracy(): Float = if (hasAccuracy()) accuracy else POOR_FIX_M

internal fun locationProviders(lm: LocationManager): List<String> {
    val available = runCatching { lm.allProviders }.getOrDefault(emptyList())
    return buildList {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(LocationManager.FUSED_PROVIDER)
        add(LocationManager.GPS_PROVIDER)
        add(LocationManager.NETWORK_PROVIDER)
    }.filter { it in available }
}

private fun lastKnownFixes(ctx: Context): List<Location> {
    if (!hasLocationPermission(ctx)) return emptyList()
    return try {
        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        (locationProviders(lm) + LocationManager.PASSIVE_PROVIDER)
            .mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
    } catch (e: SecurityException) { emptyList() }
}

private fun lastKnown(ctx: Context): Location? = lastKnownFixes(ctx).maxByOrNull { it.elapsedRealtimeNanos }

// How old a fix the phone already has may be and still count for a route's start.
private const val RECENT_FIX_S = 120L
// A route's start waits for a GOOD_FIX_M fix, but not forever: indoors, under a stop's roof or between tall buildings
// the phone often can't do better than 50-150 m, and until now the search then failed after half a minute although
// the map showed where the rider was. After SETTLE_AFTER_MS the best fix within SETTLE_FIX_M is taken, and at the
// timeout the best within FALLBACK_FIX_M, a few minutes' walk at most, before giving up.
private const val SETTLE_AFTER_MS = 10_000L
private const val SETTLE_FIX_M = 100f
private const val FALLBACK_FIX_M = 150f
private const val LOCATE_TIMEOUT_MS = 30_000L
// A fix the fused provider had worked out a moment before the request, and hands over as it starts, is new enough.
private const val FRESH_SLACK_NS = 5_000_000_000L

private fun Location.within(m: Float) = hasAccuracy() && accuracy in 0f..m

// Which of the fixes a route's start was given it takes once it has waited waitedMs, or null to wait on. Each fix by
// how accurate it is, in meters, below 0 for one that doesn't say. One within GOOD_FIX_M is taken at once; from
// SETTLE_AFTER_MS on the most accurate within SETTLE_FIX_M is, and at the timeout the most accurate within
// FALLBACK_FIX_M.
internal fun startFix(accuracies: List<Float>, waitedMs: Long): Int? {
    val limit = when {
        waitedMs >= LOCATE_TIMEOUT_MS -> FALLBACK_FIX_M
        waitedMs >= SETTLE_AFTER_MS -> SETTLE_FIX_M
        else -> GOOD_FIX_M
    }
    return accuracies.indices.filter { accuracies[it] in 0f..limit }.minByOrNull { accuracies[it] }
}

// Map previews may start with a cached fix. Route endpoints need an accurate fix from now or the last two minutes,
// or, if the phone can't give one, the best rough one it gave (see SETTLE_FIX_M).
// Cancelling removes the listener and timers without reporting failure.
fun requestLocationOnce(
    ctx: Context,
    onFail: () -> Unit = {},
    requireFresh: Boolean = false,
    onResult: (Pair<Double, Double>) -> Unit,
): () -> Unit {
    val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
    if (lm == null || !hasLocationPermission(ctx)) { onFail(); return {} }
    val started = SystemClock.elapsedRealtimeNanos()
    var reported = false
    var live = false
    var bestAccuracy = Float.MAX_VALUE
    fun offer(l: Location, fresh: Boolean) {
        val accuracy = if (l.hasAccuracy()) l.accuracy else 1_000f
        if (fresh && !live) {
            live = true
        } else if (accuracy >= bestAccuracy) {
            return
        }
        bestAccuracy = accuracy
        reported = true
        onResult(l.latitude to l.longitude)
    }
    // For a route's start: every fix it was given, the phone's recent ones first, for startFix to choose from.
    val given = mutableListOf<Location>()
    fun chosen(waitedMs: Long) = startFix(given.map { if (it.hasAccuracy()) it.accuracy else -1f }, waitedMs)?.let { given[it] }
    if (!requireFresh) {
        lastKnown(ctx)?.takeIf { System.currentTimeMillis() / 1000 - it.fixTime() in 0..RECENT_FIX_S }?.let { offer(it, false) }
    } else {
        // A precise fix from the last two minutes is as good as a new one, and plans without waiting for the GPS. The
        // most accurate of what each provider last had: the newest alone is often a rough network fix that came in
        // after a good GPS one, and the GPS one was then never looked at.
        given += lastKnownFixes(ctx).filter { System.currentTimeMillis() / 1000 - it.fixTime() in 0..RECENT_FIX_S }
        chosen(0)?.let { onResult(it.latitude to it.longitude); return {} }
    }

    var done = false
    val handler = Handler(Looper.getMainLooper())
    var listener: LocationListenerCompat? = null
    fun stop(failed: Boolean = false) {
        if (done) return
        done = true
        listener?.let { try { LocationManagerCompat.removeUpdates(lm, it) } catch (_: SecurityException) {} }
        handler.removeCallbacksAndMessages(null)
        if (failed && !reported) onFail()
    }
    fun finish(l: Location) {
        stop()
        reported = true
        onResult(l.latitude to l.longitude)
    }
    listener = object : LocationListenerCompat {
        override fun onLocationChanged(location: Location) {
            if (done || location.elapsedRealtimeNanos !in started - FRESH_SLACK_NS..SystemClock.elapsedRealtimeNanos()) return
            if (requireFresh) {
                given += location
                chosen((SystemClock.elapsedRealtimeNanos() - started) / 1_000_000)?.let { finish(it) }
                return
            }
            if (location.within(GOOD_FIX_M)) stop()
            offer(location, true)
        }
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
    }
    var any = false
    val request = LocationRequestCompat.Builder(1000L)
        .setQuality(LocationRequestCompat.QUALITY_HIGH_ACCURACY).build()
    for (provider in locationProviders(lm)) {
        if (!runCatching { lm.isProviderEnabled(provider) }.getOrDefault(false)) continue
        try {
            LocationManagerCompat.requestLocationUpdates(lm, provider, request, listener, Looper.getMainLooper())
            any = true
        } catch (e: SecurityException) {
        } catch (e: IllegalArgumentException) {
        }
    }
    if (!any) {
        // Nothing to listen to, but a rough fix from the last two minutes still beats failing.
        val rough = chosen(LOCATE_TIMEOUT_MS)
        if (rough != null) finish(rough) else stop(failed = true)
        return {}
    }
    // The handler is this request's own, so removeCallbacksAndMessages in stop() clears just these two.
    if (requireFresh) handler.postDelayed({ chosen(SETTLE_AFTER_MS)?.let { finish(it) } }, SETTLE_AFTER_MS)
    handler.postDelayed({
        val rough = chosen(LOCATE_TIMEOUT_MS)
        if (rough != null) finish(rough) else stop(failed = true)
    }, LOCATE_TIMEOUT_MS)
    return { stop() }
}

// A rough fix goes to onRough instead, to show where you are and to move a trip's steps, which allow for how rough it is,
// but not for anything else the rider's position is used for. Network fixes while a precise provider is talking are
// dropped, and one rougher than VIEW_FIX_M is no use at all.
// every and quality: how often and how precisely, by default every second as closely as the phone can.
fun trackLocation(
    ctx: Context, onFix: (Location) -> Unit, onRough: ((Location) -> Unit)? = null, every: Long = 1000L,
    quality: Int = LocationRequestCompat.QUALITY_HIGH_ACCURACY,
): () -> Unit {
    if (!hasLocationPermission(ctx)) return {}
    val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return {}
    var active = true
    var lastPrecise = 0L
    var lastAt = 0L
    val listener = object : LocationListenerCompat {
        override fun onLocationChanged(location: Location) {
            val at = location.elapsedRealtimeNanos
            val age = SystemClock.elapsedRealtimeNanos() - at
            if (!active || at < lastAt || age !in 0..15_000_000_000L) return
            if (!location.hasAccuracy() || location.accuracy !in 0f..VIEW_FIX_M) return
            val rough = location.accuracy > ROUGH_FIX_M
            val now = SystemClock.elapsedRealtime()
            if (location.provider == LocationManager.NETWORK_PROVIDER && now - lastPrecise < 10_000) return
            if (!rough && location.provider != LocationManager.NETWORK_PROVIDER) lastPrecise = now
            lastAt = at
            if (rough) onRough?.invoke(location) else onFix(location)
        }
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
    }
    var any = false
    for (provider in locationProviders(lm)) {
        try {
            val interval = if (provider == LocationManager.NETWORK_PROVIDER) maxOf(4000L, every) else every
            val request = LocationRequestCompat.Builder(interval).setQuality(quality).build()
            LocationManagerCompat.requestLocationUpdates(lm, provider, request, listener, Looper.getMainLooper())
            any = true
        } catch (e: SecurityException) {
        } catch (e: IllegalArgumentException) {
        }
    }
    if (!any) return {}
    return { active = false; try { LocationManagerCompat.removeUpdates(lm, listener) } catch (_: SecurityException) {} }
}

// place: where the rider is, for true north (the sensors give magnetic north, about 5 degrees east of it in Israel).
private const val NORTH_WAIT_MS = 400L

fun trackHeading(ctx: Context, place: () -> Pair<Double, Double>? = { null }, onHeading: (Float) -> Unit): () -> Unit {
    val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return {}
    val sensor = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) ?: return {}
    // North checked against the accelerometer and magnetometer (HeadingNorth).
    val accelerometer = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    val magnetometer = sm.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
    val startMs = android.os.SystemClock.elapsedRealtime()
    val north = HeadingNorth(startMs)
    val gravity = FloatArray(3); var hasGravity = false
    var magnetOk = true
    var declination: Float? = null
    val rotation = FloatArray(9); val magnetic = FloatArray(9); val remapped = FloatArray(9)
    var smoothed: Float? = null
    var published: Float? = null
    // The way the screen's top and the phone's back point, flat on the ground, together: lying flat it's the top, held
    // upright the back. The top alone (getOrientation) turned half round as the phone stood past upright, and swung
    // about near it.
    fun facing(m: FloatArray): Float {
        val display = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) ctx.display?.rotation
            else @Suppress("DEPRECATION") (ctx.getSystemService(Context.WINDOW_SERVICE) as? android.view.WindowManager)?.defaultDisplay?.rotation
        val (ax, ay) = when (display) {
            Surface.ROTATION_90 -> SensorManager.AXIS_Y to SensorManager.AXIS_MINUS_X
            Surface.ROTATION_180 -> SensorManager.AXIS_MINUS_X to SensorManager.AXIS_MINUS_Y
            Surface.ROTATION_270 -> SensorManager.AXIS_MINUS_Y to SensorManager.AXIS_X
            else -> SensorManager.AXIS_X to SensorManager.AXIS_Y
        }
        SensorManager.remapCoordinateSystem(m, ax, ay, remapped)
        val east = remapped[1] - remapped[2]
        val northward = remapped[4] - remapped[5]
        return ((Math.toDegrees(kotlin.math.atan2(east, northward).toDouble()) + 360.0) % 360.0).toFloat()
    }
    val listener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            val v = event.values
            when (event.sensor.type) {
                Sensor.TYPE_ACCELEROMETER -> {
                    for (i in 0..2) gravity[i] = if (hasGravity) gravity[i] * 0.8f + v[i] * 0.2f else v[i]
                    hasGravity = true
                    return
                }
                Sensor.TYPE_MAGNETIC_FIELD -> {
                    if (!hasGravity || !magnetOk) return
                    val field = kotlin.math.sqrt((v[0] * v[0] + v[1] * v[1] + v[2] * v[2]).toDouble())
                    val g = kotlin.math.sqrt((gravity[0] * gravity[0] + gravity[1] * gravity[1] + gravity[2] * gravity[2]).toDouble())
                    if (HeadingNorth.steadyField(field, g) && SensorManager.getRotationMatrix(magnetic, null, gravity, v))
                        north.magnetic(facing(magnetic), android.os.SystemClock.elapsedRealtime())
                    return
                }
            }
            SensorManager.getRotationMatrixFromVector(rotation, v)
            val own = facing(rotation)
            north.rotation(own)
            // Just after Kav starts listening, a moment for the magnetometer's north before any heading is told, so the
            // arrow never shows the rotation sensor's old north first.
            if (!north.ready && magnetometer != null && magnetOk &&
                android.os.SystemClock.elapsedRealtime() - startMs < NORTH_WAIT_MS) return
            if (declination == null) declination = place()?.let { (lat, lon) ->
                android.hardware.GeomagneticField(lat.toFloat(), lon.toFloat(), 0f, System.currentTimeMillis()).declination
            }
            val raw = ((north.heading(own) + (declination ?: 0f)) % 360f + 360f) % 360f
            val previous = smoothed
            val next = if (previous == null) raw else {
                var delta = raw - previous
                if (delta > 180f) delta -= 360f
                if (delta < -180f) delta += 360f
                ((previous + delta * 0.25f) + 360f) % 360f
            }
            smoothed = next
            // Only a turn of a degree or more is passed on: a phone lying still drifts by less at each reading, and each
            // one would have every screen with a map composed and drawn again.
            val told = published
            if (told != null) {
                var moved = kotlin.math.abs(next - told)
                if (moved > 180f) moved = 360f - moved
                if (moved < 1f) return
            }
            published = next
            onHeading(next)
        }
        // A magnetometer the phone itself calls unreliable (before its figure-eight) says nothing of north.
        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
            if (sensor?.type == Sensor.TYPE_MAGNETIC_FIELD) magnetOk = accuracy != SensorManager.SENSOR_STATUS_UNRELIABLE
        }
    }
    sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
    if (accelerometer != null && magnetometer != null) {
        sm.registerListener(listener, accelerometer, SensorManager.SENSOR_DELAY_UI)
        sm.registerListener(listener, magnetometer, SensorManager.SENSOR_DELAY_UI)
    }
    return { sm.unregisterListener(listener) }
}

fun hasNetwork(ctx: Context): Boolean = try {
    val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
    val n = cm.activeNetwork
    val caps = n?.let { cm.getNetworkCapabilities(it) }
    caps != null &&
        caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
        caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)
} catch (e: Exception) { false }

object Prefs {
    private const val FILE = "kav"

    private fun store(ctx: Context) = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    private const val RECENTS = "recents"
    private const val MAX_RECENTS = 8

    fun recents(ctx: Context): List<Transit.Place> = try {
        val raw = store(ctx).getString(RECENTS, "[]")
        val arr = org.json.JSONArray(raw)
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            place(o)
        }
    } catch (e: Exception) { emptyList() }

    fun remember(ctx: Context, p: Transit.Place) {
        val kept = (listOf(p) + recents(ctx))
            .distinctBy { "%.5f,%.5f".format(java.util.Locale.US, it.lat, it.lon) }
            .take(MAX_RECENTS)
        val arr = org.json.JSONArray()
        for (r in kept) arr.put(json(r))
        store(ctx).edit().putString(RECENTS, arr.toString()).apply()
    }

    private const val TRIPS = "trips"
    private const val MAX_TRIPS = 100

    private fun place(o: org.json.JSONObject) = Transit.Place(
        o.optString("n"), o.optString("d"), o.optDouble("lat"), o.optDouble("lon"),
        o.optInt("t", 5), o.optInt("m", -1), stayMin = o.optInt("s"),
    )

    private fun json(p: Transit.Place): org.json.JSONObject = org.json.JSONObject()
        .put("n", p.name).put("d", p.detail).put("lat", p.lat).put("lon", p.lon)
        .put("t", p.type).put("m", p.mode).apply { if (p.stayMin > 0) put("s", p.stayMin) }

    fun trips(ctx: Context): List<RecentTrip> = try {
        val raw = store(ctx).getString(TRIPS, "[]")
        val arr = org.json.JSONArray(raw)
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val to = o.optJSONObject("to") ?: return@mapNotNull null
            val stopovers = o.optJSONArray("stopovers")
            RecentTrip(
                o.optJSONObject("from")?.let { place(it) }, place(to), o.optLong("at"),
                stopovers = (0 until (stopovers?.length() ?: 0)).mapNotNull { j -> stopovers?.optJSONObject(j)?.let { place(it) } },
                planner = o.optString("planner"),
                times = o.optInt("n", 1).coerceAtLeast(1),
            )
        }
    } catch (e: Exception) { emptyList() }

    private fun tripKey(t: RecentTrip) =
        "%.4f,%.4f>%.4f,%.4f".format(java.util.Locale.US, t.from?.lat ?: 0.0, t.from?.lon ?: 0.0, t.to.lat, t.to.lon) +
            t.stopovers.joinToString("") { "+%.4f,%.4f".format(java.util.Locale.US, it.lat, it.lon) } +
            t.planner.takeIf { it.isNotEmpty() }?.let { " $it" }.orEmpty()

    private fun saveTrips(ctx: Context, trips: List<RecentTrip>) {
        val arr = org.json.JSONArray()
        for (t in trips) {
            arr.put(
                org.json.JSONObject()
                    .put("from", t.from?.let { json(it) }).put("to", json(t.to)).put("at", t.at)
                    .put("stopovers", org.json.JSONArray().apply { t.stopovers.forEach { put(json(it)) } })
                    .apply { if (t.planner.isNotEmpty()) put("planner", t.planner) }
                    .apply { if (t.times > 1) put("n", t.times) },
            )
        }
        store(ctx).edit().putString(TRIPS, arr.toString()).apply()
    }

    // Every search that found routes, newest first. Opening one plans again from its places.
    fun rememberTrip(ctx: Context, trip: RecentTrip) {
        val earlier = trips(ctx)
        val times = (earlier.firstOrNull { tripKey(it) == tripKey(trip) }?.times ?: 0) + 1
        val kept = (listOf(trip.copy(times = times)) + earlier).distinctBy(::tripKey).take(MAX_TRIPS)
        saveTrips(ctx, kept)
    }

    fun clearRecents(ctx: Context) = store(ctx).edit().remove(RECENTS).apply()

    private const val RECENT_LINES = "recentLines"
    private const val MAX_RECENT_LINES = 8

    fun recentLines(ctx: Context): List<String> = try {
        val arr = org.json.JSONArray(store(ctx).getString(RECENT_LINES, "[]"))
        (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotBlank() }
    } catch (e: Exception) { emptyList() }

    fun rememberLine(ctx: Context, key: String) {
        val kept = (listOf(key) + recentLines(ctx)).distinct().take(MAX_RECENT_LINES)
        store(ctx).edit().putString(RECENT_LINES, org.json.JSONArray(kept).toString()).apply()
    }

    // Stops (Net.stopKey) and lines (lineKey) the rider saved, and their line alerts.
    private fun strings(ctx: Context, key: String): List<String> = try {
        val arr = org.json.JSONArray(store(ctx).getString(key, "[]"))
        (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotBlank() }
    } catch (e: Exception) { emptyList() }

    fun savedStops(ctx: Context): List<String> = strings(ctx, "savedStops")
    // The saved stop each home-screen widget shows, by its widget id (#118): chosen as the widget is placed;
    // without a choice the first saved stop is shown, as before.
    fun widgetStop(ctx: Context, id: Int): String? = store(ctx).getString("widgetStop.$id", null)
    fun setWidgetStop(ctx: Context, id: Int, key: String) { store(ctx).edit().putString("widgetStop.$id", key).apply() }
    fun dropWidgetStop(ctx: Context, id: Int) { store(ctx).edit().remove("widgetStop.$id").apply() }
    fun setSavedStops(ctx: Context, keys: List<String>) =
        store(ctx).edit().putString("savedStops", org.json.JSONArray(keys).toString()).apply()
    // The names the rider gave saved stops (SavedStopNames), beside the list of them.
    fun savedStopNames(ctx: Context): Map<String, String> =
        uk.noammm.kav.data.SavedStopNames.read(store(ctx).getString(uk.noammm.kav.data.SavedStopNames.KEY, null))
    fun setSavedStopNames(ctx: Context, names: Map<String, String>) =
        store(ctx).edit().putString(uk.noammm.kav.data.SavedStopNames.KEY, uk.noammm.kav.data.SavedStopNames.json(names)).apply()

    fun savedLines(ctx: Context): List<String> = strings(ctx, "savedLines")
    fun setSavedLines(ctx: Context, keys: List<String>) =
        store(ctx).edit().putString("savedLines", org.json.JSONArray(keys).toString()).apply()

    fun lineAlerts(ctx: Context): List<LineAlert> = LineAlert.list(store(ctx).getString("lineAlerts", null))
    fun setLineAlerts(ctx: Context, alerts: List<LineAlert>) =
        store(ctx).edit().putString("lineAlerts", LineAlert.json(alerts)).apply()
    // Whether Kav has asked once to set the alerts' alarms to the minute (Android 12 and up).
    fun exactAsked(ctx: Context): Boolean = store(ctx).getBoolean("exactAsked", false)
    fun setExactAsked(ctx: Context) = store(ctx).edit().putBoolean("exactAsked", true).apply()

    // An alert swiped away stays quiet until its window ends.
    fun alertQuietUntil(ctx: Context, id: Long): Long =
        runCatching { org.json.JSONObject(store(ctx).getString("alertsQuiet", "{}")!!).optLong(id.toString()) }.getOrDefault(0L)
    fun quietAlert(ctx: Context, id: Long, until: Long) {
        val o = runCatching { org.json.JSONObject(store(ctx).getString("alertsQuiet", "{}")!!) }.getOrDefault(org.json.JSONObject())
        val now = System.currentTimeMillis() / 1000
        o.keys().asSequence().toList().forEach { if (o.optLong(it) < now) o.remove(it) }
        store(ctx).edit().putString("alertsQuiet", o.put(id.toString(), until).toString()).apply()
    }
    // The departures a When to leave alert has told of (LeaveNow.kt), newest last. alerts: the ones there are, so what
    // a deleted one told of goes.
    fun leaveTold(ctx: Context, id: Long): List<String> = runCatching {
        org.json.JSONObject(store(ctx).getString("leaveTold", "{}")!!).optJSONArray(id.toString())?.let { a -> List(a.length()) { a.getString(it) } }
    }.getOrNull().orEmpty()
    fun setLeaveTold(ctx: Context, id: Long, told: List<String>, alerts: Set<Long>) {
        val o = runCatching { org.json.JSONObject(store(ctx).getString("leaveTold", "{}")!!) }.getOrDefault(org.json.JSONObject())
        o.keys().asSequence().toList().forEach { if (it.toLongOrNull() !in alerts) o.remove(it) }
        store(ctx).edit().putString("leaveTold", o.put(id.toString(), org.json.JSONArray(told)).toString()).apply()
    }

    fun accent(ctx: Context): Int = store(ctx).getInt("accent", DefaultAccent.toArgb())
    fun setAccent(ctx: Context, argb: Int) = store(ctx).edit().putInt("accent", argb).apply()

    // Kav's language, Hebrew until chosen, as stop names and the map's names are. A rider set up before that, with no
    // language kept, had English: theirs is kept as English by upgrade(), and read as English here until it has run (a
    // line alert or a widget can come before Kav is opened after an update).
    fun lang(ctx: Context): Lang {
        val s = store(ctx)
        Lang.entries.firstOrNull { it.code == s.getString("lang", null) }?.let { return it }
        return if (s.getBoolean("onboarded", false) && s.getInt("prefsVersion", 0) < 8) Lang.EN else Lang.HE
    }
    fun setLang(ctx: Context, lang: Lang) = store(ctx).edit().putString("lang", lang.code).apply()

    // Stops', stations' and towns' names in English rather than the ministry's Hebrew (StopNames), Hebrew until chosen.
    fun stopNamesEnglish(ctx: Context): Boolean = store(ctx).getString("stopNames", null) == "en"
    fun setStopNamesEnglish(ctx: Context, on: Boolean) = store(ctx).edit().putString("stopNames", if (on) "en" else "he").apply()

    // The language of the map's own names (MapFile.labels), Hebrew until chosen: the map as it was before the choice.
    fun buildings3d(ctx: Context): Boolean = store(ctx).getBoolean("buildings3d", false)
    fun setBuildings3d(ctx: Context, on: Boolean) = store(ctx).edit().putBoolean("buildings3d", on).apply()
    fun ghostBuses(ctx: Context): Boolean = store(ctx).getBoolean("ghostBuses", false)
    fun setGhostBuses(ctx: Context, on: Boolean) = store(ctx).edit().putBoolean("ghostBuses", on).apply()
    fun mapLabels(ctx: Context): Lang = if (store(ctx).getString("mapLabels", null) == "en") Lang.EN else Lang.HE
    fun setMapLabels(ctx: Context, lang: Lang) = store(ctx).edit().putString("mapLabels", lang.code).apply()

    fun showCo2(ctx: Context): Boolean = store(ctx).getBoolean("showCo2", false)
    fun setShowCo2(ctx: Context, on: Boolean) = store(ctx).edit().putBoolean("showCo2", on).apply()

    fun showAccessibility(ctx: Context): Boolean = store(ctx).getBoolean("showAccessibility", true)
    fun setShowAccessibility(ctx: Context, on: Boolean) = store(ctx).edit().putBoolean("showAccessibility", on).apply()

    fun fareProfile(ctx: Context): uk.noammm.kav.data.FareProfile =
        uk.noammm.kav.data.FareProfile.entries.firstOrNull { it.name == store(ctx).getString("fareProfile", null) }
            ?: uk.noammm.kav.data.FareProfile.REGULAR
    fun setFareProfile(ctx: Context, profile: uk.noammm.kav.data.FareProfile) = store(ctx).edit().putString("fareProfile", profile.name).apply()
    // "Get it from Rav-Pass" (FareFromRavPass): when it was tapped, and what the reader found ("kind|profile|name shown").
    fun fareAskedAt(ctx: Context): Long = store(ctx).getLong("fareAskedAt", 0L)
    fun setFareAskedAt(ctx: Context, at: Long) = store(ctx).edit().putLong("fareAskedAt", at).apply()
    fun fareFromRavPass(ctx: Context): String? = store(ctx).getString("fareFromRavPass", null)
    fun setFareFromRavPass(ctx: Context, found: String?) = store(ctx).edit().putString("fareFromRavPass", found).apply()

    // The rider's planner settings, by their letters (PlanSettings).
    fun planSettings(ctx: Context): uk.noammm.kav.data.PlanSettings = uk.noammm.kav.data.PlanSettings.of(store(ctx).getString("planSettings", null))
    fun setPlanSettings(ctx: Context, settings: uk.noammm.kav.data.PlanSettings) =
        store(ctx).edit().putString("planSettings", settings.letters).apply()
    // The times kept in the When sheet (SavedTime), oldest first.
    fun savedTimes(ctx: Context): List<uk.noammm.kav.data.SavedTime> =
        uk.noammm.kav.data.SavedTime.list(store(ctx).getString(uk.noammm.kav.data.SavedTime.KEY, null))
    fun setSavedTimes(ctx: Context, times: List<uk.noammm.kav.data.SavedTime>) =
        store(ctx).edit().putString(uk.noammm.kav.data.SavedTime.KEY, uk.noammm.kav.data.SavedTime.text(times)).apply()

    // "Pay with Rav-Pass" (PayMode): turned on with every permission it needs; absent on a phone that hasn't decided yet.
    // And whether Home still offers it once, to a rider updating to Kav 5 without it.
    fun ravPassDecided(ctx: Context): Boolean = store(ctx).contains("ravPass")
    fun ravPass(ctx: Context): Boolean = store(ctx).getBoolean("ravPass", false)
    fun setRavPass(ctx: Context, on: Boolean) = store(ctx).edit().putBoolean("ravPass", on).apply()
    fun ravPassOffer(ctx: Context): Boolean = store(ctx).getBoolean("ravPassOffer", false)
    fun setRavPassOffer(ctx: Context, on: Boolean) = store(ctx).edit().putBoolean("ravPassOffer", on).apply()
    // Which app paying goes through (ui.PayApp): its enum name, empty until chosen (then Rav-Pass).
    fun payApp(ctx: Context): String = store(ctx).getString("payApp", "") ?: ""
    fun setPayApp(ctx: Context, app: String) = store(ctx).edit().putString("payApp", app).apply()

    // The button over Rav-Pass back to Kav (Kav payments' BackButton): on with "Pay with Rav-Pass".
    fun payOverlay(ctx: Context): Boolean = store(ctx).getBoolean("payOverlay", false)
    fun setPayOverlay(ctx: Context, on: Boolean) = store(ctx).edit().putBoolean("payOverlay", on).apply()

    // The ticket reader (Kav payments' TicketReader): the rider's yes, given in Kav's own sheet, and whether a ticket read after a Pay tap
    // brings them back to Kav.
    fun tickets(ctx: Context): Boolean = store(ctx).getBoolean("tickets", false)
    fun setTickets(ctx: Context, on: Boolean) = store(ctx).edit().putBoolean("tickets", on).apply()
    // When a Pay tap last opened Rav-Pass: Rav-Pass's Done screen soon after it is a purchase Kav saw.
    fun payTappedAt(ctx: Context): Long = store(ctx).getLong("payTappedAt", 0L)
    fun setPayTappedAt(ctx: Context, at: Long) = store(ctx).edit().putLong("payTappedAt", at).apply()
    // The Pay tap the button back to Kav is for (PayOverlay), 0 while Kav is in front: kept, so a Kav that Android ended
    // while the rider paid still says the button is wanted.
    fun payArmedAt(ctx: Context): Long = store(ctx).getLong("payArmedAt", 0L)
    fun setPayArmedAt(ctx: Context, at: Long) = store(ctx).edit().putLong("payArmedAt", at).apply()
    // Play Protect's scanning paused or turned off for Kav payments' install, from the rider's tap on Open Play Protect
    // until they've seen the reminder to turn it back on (PaySetup): kept, so no way out of setup skips it.
    fun payScanOff(ctx: Context): Boolean = store(ctx).getBoolean("payScanOff", false)
    fun setPayScanOff(ctx: Context, off: Boolean) = store(ctx).edit().putBoolean("payScanOff", off).apply()
    // Paying's move into Kav payments said once, to a rider whose paying was on before it (PayMode.refresh).
    fun kavPayMoveSaid(ctx: Context): Boolean = store(ctx).getBoolean("kavPayMoveSaid", false)
    fun setKavPayMoveSaid(ctx: Context) = store(ctx).edit().putBoolean("kavPayMoveSaid", true).apply()
    // A live ticket's quiet notification (TicketNotice): on until the rider turns it off.

    // How busy a ride usually is (CrowdChoice): from Kav's server (KavCrowd), from Google (GoogleCrowd), or not shown. A new
    // install starts on Kav's; one from before 5.0 keeps what Google's switch was, on unless turned off (upgrade()).
    const val CROWD_KAV = "kav"
    const val CROWD_GOOGLE = "google"
    const val CROWD_OFF = "off"
    val CROWDS = listOf(CROWD_KAV, CROWD_GOOGLE, CROWD_OFF)
    internal fun crowdOf(stored: String?): String = stored?.takeIf { it in CROWDS } ?: CROWD_KAV
    internal fun crowdFromGoogle(on: Boolean): String = if (on) CROWD_GOOGLE else CROWD_OFF
    fun crowdSource(ctx: Context): String = crowdOf(store(ctx).getString("crowdSource", null))
    fun setCrowdSource(ctx: Context, c: String) = store(ctx).edit().putString("crowdSource", c).apply()
    // Who's asked, as the choice has it. A train's meter shows Israel Railways' own prediction (RailCrowd) under either
    // source, from answers the railway already gives Kav, so no one more is asked for it.
    fun applyCrowd(ctx: Context) {
        val c = crowdSource(ctx)
        uk.noammm.kav.data.KavCrowd.enabled = c == CROWD_KAV
        uk.noammm.kav.data.GoogleCrowd.enabled = c == CROWD_GOOGLE
        uk.noammm.kav.data.RailCrowd.enabled = c != CROWD_OFF
    }
    // Where they come from (Source.ALERTS): Kav's server until another is picked.
    // The alerts' source picked in each of Kav's languages (RideAlerts.source); a language with none takes its default.
    fun alertSources(ctx: Context): Map<String, Source> = Lang.entries.mapNotNull { l ->
        Source.of(store(ctx).getString("alertSource.${l.code}", null))?.takeIf { it in Source.ALERTS }?.let { l.code to it }
    }.toMap()
    fun setAlertSource(ctx: Context, s: Source) = store(ctx).edit().putString("alertSource.${T.lang.code}", s.key).apply()
    // The line alerts' notices: "auto" in Kav's language, "en" or "he".
    fun alertLanguage(ctx: Context): String = store(ctx).getString("alertLanguage", null)?.takeIf { it in ALERT_LANGUAGES } ?: "auto"
    fun setAlertLanguage(ctx: Context, l: String) = store(ctx).edit().putString("alertLanguage", l).apply()
    val ALERT_LANGUAGES = listOf("auto", "en", "he")

    // Stops' photos from Street View (StopPhotos): on until the rider turns them off.
    fun stopPhotos(ctx: Context): Boolean = store(ctx).getBoolean("stopPhotos", true)
    fun setStopPhotos(ctx: Context, on: Boolean) = store(ctx).edit().putBoolean("stopPhotos", on).apply()
    fun confirmEndTrip(ctx: Context): Boolean = store(ctx).getBoolean("confirmEndTrip", true)
    fun setConfirmEndTrip(ctx: Context, on: Boolean) = store(ctx).edit().putBoolean("confirmEndTrip", on).apply()

    fun updatePrompts(ctx: Context): Boolean = store(ctx).getBoolean("updatePrompts", true)
    fun setUpdatePrompts(ctx: Context, on: Boolean) = store(ctx).edit().putBoolean("updatePrompts", on).apply()
    fun usualLate(ctx: Context): Boolean = store(ctx).getBoolean("usualLate", true)
    fun setUsualLate(ctx: Context, on: Boolean) = store(ctx).edit().putBoolean("usualLate", on).apply()
    // Kav downloading new versions by itself, to install when the rider says so (Checks, AutoUpdate): on unless turned
    // off, for riders from before it too.
    fun autoUpdate(ctx: Context): Boolean = store(ctx).getBoolean("autoUpdate", true)
    fun setAutoUpdate(ctx: Context, on: Boolean) = store(ctx).edit().putBoolean("autoUpdate", on).apply()

    fun spokenAlerts(ctx: Context): Boolean = store(ctx).getBoolean("spokenAlerts", false)
    fun setSpokenAlerts(ctx: Context, on: Boolean) = store(ctx).edit().putBoolean("spokenAlerts", on).apply()
    // A walk's turns said out loud as each comes (TripService), apart from the other alerts.
    fun spokenTurns(ctx: Context): Boolean = store(ctx).getBoolean("spokenTurns", false)
    fun setSpokenTurns(ctx: Context, on: Boolean) = store(ctx).edit().putBoolean("spokenTurns", on).apply()
    // A bus arriving and getting off said during a phone call too, into the call where only the rider hears it (Speaker).
    fun spokenInCalls(ctx: Context): Boolean = store(ctx).getBoolean("spokenInCalls", false)
    fun setSpokenInCalls(ctx: Context, on: Boolean) = store(ctx).edit().putBoolean("spokenInCalls", on).apply()

    // The phone's own clock until the rider picks one in Settings.
    fun twelveHour(ctx: Context): Boolean = store(ctx).let { s ->
        twelveHourOf(if (s.contains("twelveHour")) s.getBoolean("twelveHour", false) else null) { android.text.format.DateFormat.is24HourFormat(ctx) }
    }
    fun twelveHourOf(picked: Boolean?, phone24: () -> Boolean): Boolean = picked ?: !phone24()
    fun setTwelveHour(ctx: Context, on: Boolean) = store(ctx).edit().putBoolean("twelveHour", on).apply()

    // Settings' System look, kept as "system": it follows the phone's dark theme.
    internal const val SYSTEM_LOOK = "system"
    private val looks = Look.entries.map { it.name.lowercase() } + SYSTEM_LOOK

    // The look a stored choice gives: System's, also when none is stored, is OLED while the phone is dark and Light while it isn't.
    internal fun lookOf(stored: String?, night: Boolean): Look =
        if (stored == null || stored == SYSTEM_LOOK) (if (night) Look.OLED else Look.LIGHT)
        else Look.entries.firstOrNull { it.name.lowercase() == stored } ?: Look.OLED
    internal fun night(uiMode: Int): Boolean =
        (uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES

    fun look(ctx: Context): Look = lookOf(store(ctx).getString("look", null), night(ctx.resources.configuration.uiMode))
    fun followsSystem(ctx: Context): Boolean = store(ctx).getString("look", null).let { it == null || it == SYSTEM_LOOK }
    // null: System.
    fun setLook(ctx: Context, look: Look?) = store(ctx).edit().putString("look", look?.name?.lowercase() ?: SYSTEM_LOOK).apply()

    fun liquidGlass(ctx: Context): Boolean = liquidGlassReady && store(ctx).getBoolean("liquidGlass", true)
    fun setLiquidGlass(ctx: Context, on: Boolean) = store(ctx).edit().putBoolean("liquidGlass", on).apply()

    fun placeSearch(ctx: Context): String? = store(ctx).getString("placeSearch", null)
    fun setPlaceSearch(ctx: Context, key: String) = store(ctx).edit().putString("placeSearch", key).apply()
    fun privateSearch(ctx: Context): Boolean = store(ctx).getBoolean("privateSearch", true)
    fun setPrivateSearch(ctx: Context, on: Boolean) = store(ctx).edit().putBoolean("privateSearch", on).apply()
    fun houseCheck(ctx: Context): Boolean = store(ctx).getBoolean("houseCheck", false)
    fun setHouseCheck(ctx: Context, on: Boolean) = store(ctx).edit().putBoolean("houseCheck", on).apply()

    // Before live locations and trip planning were two choices: live times from a server, and Kav's planner on it.
    // Still written, for a backup an older Kav reads.
    private fun liveFromKav(ctx: Context): Boolean = store(ctx).getBoolean("liveFromKav", false)

    // A started trip goes straight to its first walk instead of waiting for its time or for the rider to move off.
    fun beginTripsImmediately(ctx: Context): Boolean = store(ctx).getBoolean("beginTripsImmediately", false)
    fun setBeginTripsImmediately(ctx: Context, on: Boolean) = store(ctx).edit().putBoolean("beginTripsImmediately", on).apply()

    // A walk's next turn on its trip card, on Home and in navigation.
    fun walkTurnsOnCards(ctx: Context): Boolean = store(ctx).getBoolean("walkTurnsOnCards", false)
    fun setWalkTurnsOnCards(ctx: Context, on: Boolean) = store(ctx).edit().putBoolean("walkTurnsOnCards", on).apply()

    private fun planWithKav(ctx: Context): Boolean = store(ctx).getBoolean("planWithKav", false)

    // Where live locations come from, and who plans trips: Kav's server or the rider's own, each on its own.
    fun liveSource(ctx: Context): Source = sources(ctx).first
    fun planSource(ctx: Context): Source = sources(ctx).second
    fun setLiveSource(ctx: Context, s: Source) {
        sources(ctx)
        store(ctx).edit().putString("liveSource", s.key).putBoolean("liveFromKav", true).apply()
    }
    fun setPlanSource(ctx: Context, s: Source) {
        sources(ctx)
        store(ctx).edit().putString("planSource", s.key).putBoolean("planWithKav", true).apply()
    }

    // Both choices; the first time, as the two old switches had them, and both kept then: the old switches are still
    // written for an older Kav, and one choice's mustn't move the other.
    private fun sources(ctx: Context): Pair<Source, Source> {
        val s = store(ctx)
        val live = Source.storedLive(s.getString("liveSource", null))
        val plan = Source.stored(s.getString("planSource", null))
        if (live != null && plan != null) return live to plan
        val old = Sources.fromOld(liveFromKav(ctx), planWithKav(ctx), ownServer(ctx).isNotEmpty())
        val both = (live ?: old.first) to (plan ?: old.second)
        s.edit().putString("liveSource", both.first.key).putString("planSource", both.second.key).apply()
        return both
    }

    // Where the timetable comes from, a choice of its own; the first time, where the week came from until then.
    fun timetableSource(ctx: Context): Source = Source.stored(store(ctx).getString("timetableSource", null))
        ?: Sources.timetableOf(liveSource(ctx), planSource(ctx), ownServer(ctx).isNotEmpty())
            .also { store(ctx).edit().putString("timetableSource", it.key).apply() }
    fun setTimetableSource(ctx: Context, s: Source) = store(ctx).edit().putString("timetableSource", s.key).apply()

    // The three choices and the rider's own server, from the settings.
    fun loadSources(ctx: Context) {
        KavLive.ownServer = ownServer(ctx)
        KavLive.ownKey = kavServerKey(ctx)
        KavLive.ownDevice = kavServerDevice(ctx)
        KavLive.ownUser = kavServerUser(ctx)
        KavLive.source = liveSource(ctx)
        KavPlan.source = planSource(ctx)
        KavPlan.everyPlanner = everyPlanner(ctx)
        KavPlan.askOnOpen = askOnOpen(ctx)
        KavPlan.tabOrder = plannerTabs(ctx)
        KavPlan.hiddenTabs = hiddenTabs(ctx)
        KavPlan.settings = planSettings(ctx)
        uk.noammm.kav.data.TripShare.picked = shareServer(ctx)
        uk.noammm.kav.data.Schedules.source = timetableSource(ctx)
    }

    internal fun linkStyle(ctx: Context): uk.noammm.kav.data.ShareStyle = runCatching {
        uk.noammm.kav.data.ShareStyle.read(org.json.JSONObject(store(ctx).getString("linkStyle", "{}")!!))
    }.getOrDefault(uk.noammm.kav.data.ShareStyle())
    internal fun setLinkStyle(ctx: Context, style: uk.noammm.kav.data.ShareStyle) =
        store(ctx).edit().putString("linkStyle", style.json().toString()).apply()

    // How tall Home's card's nearest-station page last was, in pixels; 0 before it ever showed. Kav opens the card with
    // the page and its dot from the first frame when it had one.
    fun nearPage(ctx: Context): Int = store(ctx).getInt("nearPage", 0)
    fun setNearPage(ctx: Context, height: Int) = store(ctx).edit().putInt("nearPage", height).apply()
    // Whether the rider refused Android's location prompt since Kav last had the location (ui/LocationTap.kt); null
    // before Kav first noted it.
    fun locationRefused(ctx: Context): Boolean? = store(ctx).let { if (it.contains("locationRefused")) it.getBoolean("locationRefused", false) else null }
    fun setLocationRefused(ctx: Context, on: Boolean) = store(ctx).edit().putBoolean("locationRefused", on).apply()

    fun everyPlanner(ctx: Context): Boolean = store(ctx).getBoolean("everyPlanner", false)
    fun setEveryPlanner(ctx: Context, on: Boolean) = store(ctx).edit().putBoolean("everyPlanner", on).apply()
    fun askOnOpen(ctx: Context): Boolean = store(ctx).getBoolean("askOnOpen", false)
    fun setAskOnOpen(ctx: Context, on: Boolean) = store(ctx).edit().putBoolean("askOnOpen", on).apply()
    // The tabs' order by their keys (KavPlan.plannerTabs): the planners the rider moved first, then any they haven't
    // placed, Kav's in Settings' order.
    fun plannerTabs(ctx: Context): List<String> {
        val kept = store(ctx).getString("plannerTabs", null).orEmpty().split(',')
            .filter { Source.of(it) in Source.PLANNING || uk.noammm.kav.ext.Extensions.isAddress(it) }.distinct()
        return kept + Source.PLANNING.map { it.key }.filter { it !in kept }
    }
    fun setPlannerTabs(ctx: Context, order: List<String>) =
        store(ctx).edit().putString("plannerTabs", order.joinToString(",")).apply()
    // The planners taken off the tabs.
    fun hiddenTabs(ctx: Context): Set<Source> =
        store(ctx).getString("plannerTabsHidden", null).orEmpty().split(',').mapNotNull(Source::of).filter { it in Source.PLANNING }.toSet()
    fun setHiddenTabs(ctx: Context, hidden: Set<Source>) =
        store(ctx).edit().putString("plannerTabsHidden", hidden.joinToString(",") { it.key }).apply()

    // The server share links are made on, Kav's or the rider's own; null until picked (Sources.shareOn).
    fun shareServer(ctx: Context): Source? = Source.of(store(ctx).getString("shareServer", null))?.takeIf { it == Source.KAV || it == Source.OWN }
    fun setShareServer(ctx: Context, s: Source) = store(ctx).edit().putString("shareServer", s.key).apply()

    // Keep the downloaded week fresh in the background, unless the rider has switched it off.
    fun timetableUpdates(ctx: Context): Boolean = store(ctx).getBoolean("timetableUpdates", true)
    fun setTimetableUpdates(ctx: Context, on: Boolean) = store(ctx).edit().putBoolean("timetableUpdates", on).apply()
    // The daily timetable and new versions on mobile data too, not only on Wi-Fi.
    fun timetableOnMobile(ctx: Context): Boolean = store(ctx).getBoolean("timetableOnMobile", false)
    fun setTimetableOnMobile(ctx: Context, on: Boolean) = store(ctx).edit().putBoolean("timetableOnMobile", on).apply()
    fun updatesOnMobile(ctx: Context): Boolean = store(ctx).getBoolean("updatesOnMobile", false)
    fun setUpdatesOnMobile(ctx: Context, on: Boolean) = store(ctx).edit().putBoolean("updatesOnMobile", on).apply()

    // The rider's own copy of Kav's server, empty while none is set up; the key it takes requests signed with (its
    // KAV_APP_KEY), and the public half of the key its timetable is signed with, as it gave it. Kept under the names
    // they had when Kav's server could be one of them.
    fun ownServer(ctx: Context): String =
        store(ctx).getString("kavServer", null)?.let(KavLive::serverAddress)?.takeIf { it != KavLive.KAV_SERVER }.orEmpty()
    fun kavServerKey(ctx: Context): String = store(ctx).getString("kavServerKey", null).orEmpty()
    // device and user: this phone's id there and who signed it in, on a server with accounts (KavLive.ownDevice).
    fun setOwnServer(ctx: Context, address: String, key: String, bundleKey: String, device: String = "", user: String = "") =
        store(ctx).edit().putString("kavServer", address).putString("kavServerKey", key).putString("kavServerBundleKey", bundleKey)
            .putString("kavServerDevice", device).putString("kavServerUser", user).apply()
    fun kavServerDevice(ctx: Context): String = store(ctx).getString("kavServerDevice", null).orEmpty()
    fun kavServerUser(ctx: Context): String = store(ctx).getString("kavServerUser", null).orEmpty()
    fun kavServerBundleKey(ctx: Context): String = store(ctx).getString("kavServerBundleKey", null).orEmpty()
    fun setKavServerBundleKey(ctx: Context, key: String) = store(ctx).edit().putString("kavServerBundleKey", key).apply()

    // PR 71's test builds called the standard map "offline".
    private val mapTypes = MapFile.Type.entries.map { it.name.lowercase() } + "offline"
    fun mapType(ctx: Context): MapFile.Type = store(ctx).getString("mapType", null).let { saved ->
        MapFile.Type.entries.firstOrNull { it.name.lowercase() == saved } ?: MapFile.Type.STANDARD
    }
    fun setMapType(ctx: Context, type: MapFile.Type) = store(ctx).edit().putString("mapType", type.name.lowercase()).apply()

    // Kav's own map kept on this phone (setup's Map, Settings' Map), null while setup hasn't asked yet. A rider from
    // before the question keeps the file they have, and is given none they don't: the first read writes that down.
    fun keepMap(ctx: Context, onPhone: () -> Boolean = { uk.noammm.kav.data.MapPacks.STANDARD.onPhone(ctx.applicationContext.filesDir) }): Boolean? {
        val s = store(ctx)
        val saved = if (s.contains("keepMap")) s.getBoolean("keepMap", false) else null
        return keepMapOf(saved, s.getBoolean("onboarded", false), onPhone).also { if (saved == null && it != null) setKeepMap(ctx, it) }
    }
    fun setKeepMap(ctx: Context, on: Boolean) = store(ctx).edit().putBoolean("keepMap", on).apply()
    internal fun keepMapOf(saved: Boolean?, onboarded: Boolean, onPhone: () -> Boolean): Boolean? =
        saved ?: if (onboarded) onPhone() else null

    fun seen(ctx: Context): Seen = Seen.entries.firstOrNull { it.name == store(ctx).getString("seen", null) } ?: Seen.CITY
    fun seenPlace(ctx: Context): Transit.Place? = savedPlace(ctx, "seenPlace")
    fun setSeen(ctx: Context, how: Seen, place: Transit.Place?) {
        val e = store(ctx).edit().putString("seen", how.name)
        if (place != null) e.putString("seenPlace", json(place).toString()) else e.remove("seenPlace")
        e.apply()
    }
    fun seenCity(ctx: Context): Transit.Place? = savedPlace(ctx, "seenCity")
    fun setSeenCity(ctx: Context, city: Transit.Place) = store(ctx).edit().putString("seenCity", json(city).toString()).apply()
    private fun savedPlace(ctx: Context, key: String): Transit.Place? =
        store(ctx).getString(key, null)?.let { runCatching { place(org.json.JSONObject(it)) }.getOrNull() }
            ?.takeIf(::inIsrael)
    private fun inIsrael(p: Transit.Place) = p.lat in 29.0..34.0 && p.lon in 34.0..36.5

    fun onboarded(ctx: Context): Boolean = store(ctx).getBoolean("onboarded", false)
    fun setOnboarded(ctx: Context) = store(ctx).edit().putBoolean("onboarded", true).apply()

    fun pickLook(ctx: Context): Boolean = store(ctx).getBoolean("pickLook", false)
    fun lookPicked(ctx: Context) {
        val e = store(ctx).edit().remove("pickLook").putString("look", if (K.followsSystem) SYSTEM_LOOK else K.look.name.lowercase())
        if (liquidGlassReady) e.putBoolean("liquidGlass", K.liquid)
        e.apply()
    }

    // Runs once, the first time 2.0, 3.0, 4.0, 4.3, 5.0 and then the release after 5.1 open on an install that had an older
    // version.
    fun upgrade(ctx: Context) {
        val s = store(ctx)
        val version = s.getInt("prefsVersion", 0)
        if (version >= 10) return
        val e = s.edit()
        if (version < 2) {
            s.getStringSet("filtersOff", null)?.let { off ->
                val cable = if ("CARMELIT" in off && "RAKAVLIT" in off) setOf("CARMELIT_RAKAVLIT") else emptySet()
                e.putStringSet("filtersOff", off - setOf("CARMELIT", "RAKAVLIT", "SHARE_TAXI") + cable)
            }
            if (s.getBoolean("onboarded", false)) {
                e.putBoolean("privateSearch", true).putBoolean("pickLook", true)
            }
        }
        // Stop names have a language of their own, Hebrew unless chosen. A rider who had Kav in English keeps English
        // names; after this the two settings never move each other.
        if (version < 3 && s.getBoolean("onboarded", false) && !s.contains("stopNames")) e.putString("stopNames", if (lang(ctx) == Lang.EN) "en" else "he")
        // 4.0: alerts take their language's source in place of the one setting all languages shared.
        if (version < 4) e.remove("alertSource")
        // 4.3: a choice of a provider this Kav no longer has is Kav's own from now on, and a shared trip's link is always
        // Kav's.
        if (version < 5) {
            for (key in listOf("planSource", "timetableSource") + Lang.entries.map { "alertSource.${it.code}" })
                s.getString(key, null)?.takeIf { Source.of(it) == null }?.let { e.putString(key, Source.KAV.key) }
            e.remove("shareLinks")
        }
        // 5.0: choices of the providers this Kav no longer has are Kav's own (Sources.migrated). The sign-in kept for paying
        // for rides and the device id made for sharing trips to those providers go; nothing is sent anywhere. Also on a
        // phone that ran a test build of 5.0 before this step was in it (prefsVersion 6).
        if (version < 7) {
            Sources.migrated(s.all).forEach { (key, value) -> e.putString(key, value) }
            e.remove("hopOnDevice")
            ctx.getSharedPreferences("rav-pass", Context.MODE_PRIVATE).edit().remove("session").apply()
        }
        // 5.0: how busy comes from Kav's server too; a rider from before keeps Google's switch as it was.
        if (version < 7 && s.getBoolean("onboarded", false) && !s.contains("crowdSource")) {
            e.putString("crowdSource", crowdFromGoogle(s.getBoolean("googleCrowd", true)))
        }
        // Hebrew is Kav's language until chosen (lang()); a rider from before who never chose one had English and keeps it.
        if (version < 8 && s.getBoolean("onboarded", false) && !s.contains("lang")) e.putString("lang", Lang.EN.code)
        // Kav no longer asks for support by itself: what kept that asking goes.
        if (version < 9) {
            e.remove("pickSupport")
            ctx.getSharedPreferences("notice", Context.MODE_PRIVATE).edit().remove("supportWaits").apply()
        }
        // System is the look until one is picked (lookOf()); a rider from before who never picked one had OLED and keeps it.
        // These two also run on a phone that had a test build already at 9.
        if (version < 10 && s.getBoolean("onboarded", false) && !s.contains("look")) e.putString("look", Look.OLED.name.lowercase())
        // Service alerts are always on, and a small window always allowed: their switches, under any name an older Kav
        // kept them by, go.
        if (version < 10) {
            s.all.keys.filter { it.endsWith("Alerts") && it != "lineAlerts" && it != "spokenAlerts" }.forEach(e::remove)
            e.remove("pipNavigation")
        }
        // The clock is the phone's until one is picked (twelveHour()); a rider from before who never picked one had 24
        // hours and keeps it.
        if (version < 10 && s.getBoolean("onboarded", false) && !s.contains("twelveHour")) e.putBoolean("twelveHour", false)
        e.putInt("prefsVersion", 10).apply()
    }

    fun filters(ctx: Context): Set<ResultFilter> {
        val off = store(ctx).getStringSet("filtersOff", emptySet()).orEmpty()
        return ResultFilter.entries.filter { it.name !in off }.toSet()
    }
    fun setFilter(ctx: Context, f: ResultFilter, on: Boolean) {
        val off = store(ctx).getStringSet("filtersOff", emptySet()).orEmpty().toMutableSet()
        if (on) off.remove(f.name) else off.add(f.name)
        store(ctx).edit().putStringSet("filtersOff", off).apply()
    }

    private val oldFilters = setOf(
        ResultFilter.BUS, ResultFilter.TRAIN, ResultFilter.LIGHT_RAIL, ResultFilter.TAXI, ResultFilter.BIKE, ResultFilter.WALK,
    )

    fun backupJson(ctx: Context): org.json.JSONObject {
        val s = store(ctx)
        fun arr(key: String) =
            runCatching { org.json.JSONArray(s.getString(key, "[]")) }.getOrElse { org.json.JSONArray() }
        val on = filters(ctx)
        // 1.5 reads filtersOff, where Carmelit and Rakavlit are apart and share taxis have their own switch.
        val off = ResultFilter.entries.filter { it !in on }.map { it.name } +
            (if (ResultFilter.CARMELIT_RAKAVLIT in on) emptyList() else listOf("CARMELIT", "RAKAVLIT")) +
            (if (ResultFilter.BUS in on) emptyList() else listOf("SHARE_TAXI"))
        return org.json.JSONObject()
            .put("favourites", arr("favourites"))
            .put("trips", arr("trips"))
            .put("recents", arr("recents"))
            .put("recentLines", arr(RECENT_LINES))
            .put("savedStops", arr("savedStops"))
            .put(uk.noammm.kav.data.SavedStopNames.KEY, uk.noammm.kav.data.SavedStopNames.backup(s.getString(uk.noammm.kav.data.SavedStopNames.KEY, null)))
            .put("savedLines", arr("savedLines"))
            .put("lineAlerts", arr("lineAlerts"))
            .put("lang", lang(ctx).code)
            .put("stopNames", if (stopNamesEnglish(ctx)) "en" else "he")
            .put("accent", accent(ctx))
            .put("look", if (followsSystem(ctx)) SYSTEM_LOOK else look(ctx).name.lowercase())
            .put("liquidGlass", s.getBoolean("liquidGlass", true))
            .put("privateSearch", privateSearch(ctx))
            .put("houseCheck", houseCheck(ctx))
            .put("placeSearch", placeSearch(ctx))
            .put("liveSource", liveSource(ctx).key)
            .put("planSource", planSource(ctx).key)
            .put("timetableSource", timetableSource(ctx).key)
            .put("everyPlanner", everyPlanner(ctx))
            .put("askOnOpen", askOnOpen(ctx))
            .put("linkStyle", linkStyle(ctx).json())
            .put("plannerTabs", plannerTabs(ctx).joinToString(","))
            .put("plannerTabsHidden", hiddenTabs(ctx).joinToString(",") { it.key })
            .apply { shareServer(ctx)?.let { put("shareServer", it.key) } }
            .put("liveFromKav", true)
            .put("planWithKav", true)
            .put("beginTripsImmediately", beginTripsImmediately(ctx))
            .put("walkTurnsOnCards", walkTurnsOnCards(ctx))
            .put("timetableUpdates", timetableUpdates(ctx))
            .put("timetableOnMobile", timetableOnMobile(ctx))
            // Kav's server by the address every Kav knows as Kav's, an older one too (KavLive.serverAddress).
            .put("kavServer", ownServer(ctx).ifEmpty { KavLive.OLD_KAV_SERVER })
            // A phone's own sign-in is its alone: a backup restored on another phone signs that one in afresh.
            .put("kavServerKey", if (kavServerDevice(ctx).isEmpty()) kavServerKey(ctx) else "")
            .put("mapType", mapType(ctx).name.lowercase())
            .put("buildings3d", buildings3d(ctx))
            .put("ghostBuses", ghostBuses(ctx))
            .put("seen", seen(ctx).name)
            .apply { seenPlace(ctx)?.let { put("seenPlace", json(it)) } }
            .put("filters", org.json.JSONObject().apply { ResultFilter.entries.forEach { put(it.name, it in on) } })
            .put("filtersOff", org.json.JSONArray(off))
            .put("showCo2", showCo2(ctx))
            .put("showAccessibility", showAccessibility(ctx))
            .put("fareProfile", fareProfile(ctx).name)
            .put("planSettings", planSettings(ctx).letters)
            .put(uk.noammm.kav.data.SavedTime.KEY, uk.noammm.kav.data.SavedTime.text(savedTimes(ctx)))
            .apply { alertSources(ctx).forEach { (lang, s) -> put("alertSource.$lang", s.key) } }
            .put("alertLanguage", alertLanguage(ctx))
            .put("crowdSource", crowdSource(ctx))
            // For an older Kav restoring this backup.
            .put("googleCrowd", crowdSource(ctx) == CROWD_GOOGLE)
            .put("stopPhotos", stopPhotos(ctx))
            .put("ravPass", ravPass(ctx))
            .put("payApp", payApp(ctx))
            .put("updatePrompts", updatePrompts(ctx))
            .put("autoUpdate", autoUpdate(ctx))
            .put("updatesOnMobile", updatesOnMobile(ctx))
            .put("spokenAlerts", spokenAlerts(ctx))
            .put("spokenTurns", spokenTurns(ctx))
            .put("spokenInCalls", spokenInCalls(ctx))
            .apply { store(ctx).let { s -> if (s.contains("twelveHour")) put("twelveHour", s.getBoolean("twelveHour", false)) } }
    }

    // Only what the file holds is restored, so settings an older backup lacks stay as they are.
    fun restoreBackup(ctx: Context, o: org.json.JSONObject) {
        val on = filters(ctx)
        val e = store(ctx).edit()
        for (key in listOf("favourites", "trips", "recents", RECENT_LINES, "savedStops", "savedLines", "lineAlerts")) {
            o.optJSONArray(key)?.let { e.putString(key, it.toString()) }
        }
        uk.noammm.kav.data.SavedStopNames.restored(o)?.let { e.putString(uk.noammm.kav.data.SavedStopNames.KEY, it) }
        if (o.has("lang")) e.putString("lang", o.optString("lang"))
        o.optString("stopNames").takeIf { it == "en" || it == "he" }?.let { e.putString("stopNames", it) }
        if (o.has("accent")) e.putInt("accent", o.optInt("accent"))
        o.optString("look").takeIf { it in looks }?.let { e.putString("look", it) }
        if (o.has("liquidGlass")) e.putBoolean("liquidGlass", o.optBoolean("liquidGlass"))
        if (o.has("privateSearch")) e.putBoolean("privateSearch", o.optBoolean("privateSearch"))
        uk.noammm.kav.data.Search.ALL.firstOrNull { it.key == o.optString("placeSearch") }?.let { e.putString("placeSearch", it.key) }
        if (o.has("beginTripsImmediately")) e.putBoolean("beginTripsImmediately", o.optBoolean("beginTripsImmediately"))
        if (o.has("walkTurnsOnCards")) e.putBoolean("walkTurnsOnCards", o.optBoolean("walkTurnsOnCards"))
        // A backup from before the timetable was downloaded (no timetableSource) wrote this off by default, when off
        // meant the week Kav came with; now off means a week that's never refreshed, so it's left at its default.
        if (o.has("timetableUpdates") && o.has("timetableSource")) e.putBoolean("timetableUpdates", o.optBoolean("timetableUpdates"))
        val server = KavLive.serverAddress(o.optString("kavServer"))
        server?.let {
            // The server's timetable key is asked of it again (Timetable.refresh).
            if (it != (ownServer(ctx).ifEmpty { KavLive.KAV_SERVER })) e.remove("kavServerBundleKey")
            e.putString("kavServer", it)
        }
        if (o.has("kavServerKey")) e.putString("kavServerKey", o.optString("kavServerKey"))
        // Each choice as the file has it, or as its old switches had it.
        val (live, plan) = Sources.fromBackup(o, (server ?: ownServer(ctx).ifEmpty { KavLive.KAV_SERVER }) != KavLive.KAV_SERVER)
        live?.let { e.putString("liveSource", it.key).putBoolean("liveFromKav", true) }
        plan?.let { e.putString("planSource", it.key).putBoolean("planWithKav", true) }
        Source.stored(o.optString("timetableSource"))?.let { e.putString("timetableSource", it.key) }
        for (l in Lang.entries) Source.of(o.optString("alertSource.${l.code}"))?.takeIf { it in Source.ALERTS }
            ?.let { e.putString("alertSource.${l.code}", it.key) }
        o.optString("alertLanguage").takeIf { it in ALERT_LANGUAGES }?.let { e.putString("alertLanguage", it) }
        o.optString("crowdSource").takeIf { it in CROWDS }?.let { e.putString("crowdSource", it) }
            ?: run { if (o.has("googleCrowd")) e.putString("crowdSource", crowdFromGoogle(o.optBoolean("googleCrowd"))) }
        o.optString("mapType").takeIf { it in mapTypes }?.let { e.putString("mapType", it) }
        if (o.has("buildings3d")) e.putBoolean("buildings3d", o.optBoolean("buildings3d"))
        if (o.has("ghostBuses")) e.putBoolean("ghostBuses", o.optBoolean("ghostBuses"))
        o.optString("seen").takeIf { n -> Seen.entries.any { it.name == n } }?.let { e.putString("seen", it) }
        o.optJSONObject("seenPlace")?.let { place(it) }?.takeIf(::inIsrael)?.let { e.putString("seenPlace", json(it).toString()) }
        if (o.has("showCo2")) e.putBoolean("showCo2", o.optBoolean("showCo2"))
        if (o.has("showAccessibility")) e.putBoolean("showAccessibility", o.optBoolean("showAccessibility"))
        o.optString("fareProfile").takeIf { name -> uk.noammm.kav.data.FareProfile.entries.any { it.name == name } }
            ?.let { e.putString("fareProfile", it) }
        o.optString("payApp").takeIf { it.isNotEmpty() }?.let { e.putString("payApp", it) }
        o.optString("planSettings").takeIf { it.isNotEmpty() }?.let { e.putString("planSettings", uk.noammm.kav.data.PlanSettings.of(it).letters) }
        uk.noammm.kav.data.SavedTime.restored(o)?.let { e.putString(uk.noammm.kav.data.SavedTime.KEY, uk.noammm.kav.data.SavedTime.text(it)) }
        o.optString("plannerTabs").takeIf { it.isNotEmpty() }?.let { e.putString("plannerTabs", it) }
        if (o.has("plannerTabsHidden")) e.putString("plannerTabsHidden", o.optString("plannerTabsHidden"))
        Source.of(o.optString("shareServer"))?.takeIf { it == Source.KAV || it == Source.OWN }?.let { e.putString("shareServer", it.key) }
        o.optJSONObject("linkStyle")?.let { e.putString("linkStyle", uk.noammm.kav.data.ShareStyle.read(it).json().toString()) }
        for (key in listOf("ravPass", "updatePrompts", "autoUpdate", "updatesOnMobile", "timetableOnMobile", "everyPlanner", "askOnOpen", "stopPhotos", "houseCheck")) {
            if (o.has(key)) e.putBoolean(key, o.optBoolean(key))
        }
        if (o.has("spokenAlerts")) e.putBoolean("spokenAlerts", o.optBoolean("spokenAlerts"))
        if (o.has("spokenTurns")) e.putBoolean("spokenTurns", o.optBoolean("spokenTurns"))
        if (o.has("spokenInCalls")) e.putBoolean("spokenInCalls", o.optBoolean("spokenInCalls"))
        if (o.has("twelveHour")) e.putBoolean("twelveHour", o.optBoolean("twelveHour"))
        val chosen = o.optJSONObject("filters")
        val oldOff = o.optJSONArray("filtersOff")?.let { a -> (0 until a.length()).map { a.optString(it) }.toSet() }
        val off = ResultFilter.entries.filter { f ->
            when {
                chosen != null && chosen.has(f.name) -> !chosen.optBoolean(f.name)
                chosen == null && oldOff != null && f in oldFilters -> f.name in oldOff
                else -> f !in on
            }
        }
        e.putStringSet("filtersOff", off.map { it.name }.toSet())
        e.apply()
    }

    fun favourites(ctx: Context): List<Favourite> = try {
        val arr = org.json.JSONArray(store(ctx).getString("favourites", "[]"))
        val saved = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            Favourite(
                o.optString("id"), o.optString("name"), o.optString("icon"),
                o.optJSONObject("place")?.let { place(it) },
            )
        }
        if (saved.any { it.id == Favourite.HOME }) saved else listOf(Favourite.home()) + saved
    } catch (e: Exception) { listOf(Favourite.home()) }

    fun saveFavourites(ctx: Context, list: List<Favourite>) {
        val arr = org.json.JSONArray()
        for (f in list) {
            arr.put(
                org.json.JSONObject().put("id", f.id).put("name", f.name).put("icon", f.icon)
                    .put("place", f.place?.let { json(it) }),
            )
        }
        store(ctx).edit().putString("favourites", arr.toString()).apply()
    }
    fun lineBadges(ctx: Context): LineBadgeAppearance =
        LineBadgeAppearance.of(store(ctx).getString("lineBadgeAppearance", null))
    fun setLineBadges(ctx: Context, a: LineBadgeAppearance) = store(ctx).edit().putString("lineBadgeAppearance", a.name).apply()
}
