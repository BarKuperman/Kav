package uk.noammm.kav.ui

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import uk.noammm.kav.BuildConfig
import uk.noammm.kav.data.PayCalls
import java.io.File
import java.security.MessageDigest

// Kav payments, the second app paying needs: Kav's ticket reader and the button back to Kav, kept out of Kav itself so
// that Kav declares nothing Google Play Protect blocks a sideloaded app for. Kav carries the exact build it was made with
// (assets/kavpay/kavpay.apk, its version and SHA-256 in kavpay.json beside it): checked and handed to Android's installer
// the way Kav updates itself. F-Droid's build carries only the version and sends the rider to the store (openStore).
internal object KavPay {
    // Where the install is, as the setup popup shows it.
    sealed class Step {
        data object Idle : Step()
        // Back from Android's "Install unknown apps" for Kav without allowing it.
        data object Refused : Step()
        // Checked and handed to Android's installer (its prompt, Play Protect's scan).
        data object Installing : Step()
        data object Canceled : Step()
        // Refused by the package verifier (Google Play Protect on a phone with Google Play).
        data object Blocked : Step()
        // Refused by something else of the phone's (a device policy).
        data object Policy : Step()
        data object Damaged : Step()
        data class Failed(val message: String?) : Step()
    }

    var step by mutableStateOf<Step>(Step.Idle)
        private set
    // Bumped whenever Android's installer answers, so what reads the phone reads it again.
    var changes by mutableIntStateOf(0)
        private set
    // The install session Kav made last: Android's answers about any other are not this one's.
    @Volatile private var session = -1
    // Android's prompt for that session, once it was put up (its pending user action): only from then on does an idle
    // session mean the prompt is waiting on the rider (waiting). Kept to put the same prompt up again: Android's
    // installer keeps an unanswered prompt in its own task, and another session's prompt, equal to it but for its
    // extras, would only bring that task back with the old prompt (ActivityStarter, Task.isSameIntentFilter).
    @Volatile private var confirm: Intent? = null
    private val main by lazy { Handler(Looper.getMainLooper()) }

    // sha256 is empty in F-Droid's build, which carries no APK to check.
    class Pinned(val sha256: String, val versionCode: Long)

    // Read once: it's part of Kav's own APK.
    @Volatile private var pin: Pinned? = null

    fun pinned(ctx: Context): Pinned? = pin ?: runCatching {
        pinnedOf(ctx.assets.open("kavpay/kavpay.json").use { it.readBytes().decodeToString() })
    }.getOrNull()?.also { pin = it }

    // kavpay.json as the build wrote it.
    internal fun pinnedOf(json: String): Pinned = JSONObject(json).let { Pinned(it.optString("sha256"), it.getLong("versionCode")) }

    private fun version(ctx: Context): Long? = runCatching {
        ctx.packageManager.getPackageInfo(BuildConfig.PAY_PACKAGE, 0).longVersionCode
    }.getOrNull()

    fun installed(ctx: Context) = version(ctx) != null

    // There, at least the version this Kav was built with, and signed by Kav's own key (else PayBridge won't answer it).
    fun ready(ctx: Context): Boolean {
        val v = version(ctx) ?: return false
        val pinned = pinned(ctx)
        return (pinned == null || v >= pinned.versionCode) &&
            ctx.packageManager.checkSignatures(ctx.packageName, BuildConfig.PAY_PACKAGE) == PackageManager.SIGNATURE_MATCH
    }

    private fun sameSigner(ctx: Context) =
        ctx.packageManager.checkSignatures(ctx.packageName, BuildConfig.PAY_PACKAGE) == PackageManager.SIGNATURE_MATCH

    // There and signed by Kav's key, but older than this Kav's: an update, which Android's installer makes without asking
    // (Kav installed it).
    fun outdated(ctx: Context) = installed(ctx) && sameSigner(ctx) && !ready(ctx)

    // An app under Kav payments' name signed by another key (another build's, or not Kav's at all): Kav can't use it,
    // and Android won't install Kav's own over it until it's removed.
    fun foreign(ctx: Context) = installed(ctx) && !sameSigner(ctx)

    // Kav's own updater is left out of the F-Droid build: there Kav payments comes from F-Droid too.
    val installs get() = BuildConfig.UPDATER

    fun mayInstall(ctx: Context) = ctx.packageManager.canRequestPackageInstalls()

    // Android's "Install unknown apps" switch for Kav. Setup's page stays as it was until the rider is back (resumed).
    private var allowing = false

    fun openAllow(ctx: Context) = runCatching {
        ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + ctx.packageName)))
        allowing = true
    }.isSuccess

    // Kav's setup in front (PaySetup), and the one look at the install session while it is.
    private var front = false
    private var check: Runnable? = null

    private fun stopCheck() { check?.let { main.removeCallbacks(it) }; check = null }

    fun away() { front = false; stopCheck() }

    // Back in Kav: from Android's switch, the install goes on by itself once allowed. Installing with no answer from
    // Android yet: its session says whether it's still at work (Android or Play Protect checking it, or Kav only in front
    // for a moment between their prompts) or waiting on a prompt left behind Kav, looked at each second while Kav is in
    // front.
    fun resumed(ctx: Context) {
        front = true
        if (allowing) { allowing = false; if (mayInstall(ctx)) install(ctx) else step = Step.Refused }
        if (step == Step.Installing) watch(ctx.applicationContext)
        if (ready(ctx)) step = Step.Idle
    }

    private fun watch(ctx: Context) {
        stopCheck()
        val look = object : Runnable {
            override fun run() {
                if (!front || step != Step.Installing) return
                val info = runCatching { ctx.packageManager.packageInstaller.getSessionInfo(session) }.getOrNull()
                Log.i("KavPay", "session $session active=${info?.isActive} progress=${info?.progress}")
                when (val next = waiting(info?.isActive, ready(ctx), confirm != null)) {
                    null -> main.postDelayed(this, 1_000)
                    else -> { check = null; step = next; changes++ }
                }
            }
        }
        check = look
        main.postDelayed(look, 1_000)
    }

    fun reset() { if (step != Step.Installing) step = Step.Idle }

    // The rider left setup: a prompt Android asks for after that isn't shown (Status).
    fun leave() { stopCheck(); allowing = false; reset() }

    // The rider says Play Protect's refusal was their own Don't install: not installed, Install again.
    fun chose() { if (step == Step.Blocked) step = Step.Canceled }

    // The F-Droid build: Kav payments' page in the store the phone has. The Play Store and Aurora Store answer the same
    // link and can't have Kav payments, so they're passed over; with no other store, its page on F-Droid's site.
    internal fun storeFor(answering: Collection<String>): String? = answering.firstOrNull { pkg -> RavPass.Store.entries.none { it.pkg == pkg } }

    fun openStore(ctx: Context): Boolean {
        val page = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + BuildConfig.PAY_PACKAGE))
        val store = storeFor(runCatching {
            @Suppress("DEPRECATION") ctx.packageManager.queryIntentActivities(page, 0).map { it.activityInfo.packageName }
        }.getOrDefault(emptyList()))
        fun go(i: Intent) = runCatching { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
        return store != null && go(page.setPackage(store)) ||
            go(Intent(Intent.ACTION_VIEW, Uri.parse("https://f-droid.org/packages/" + BuildConfig.PAY_PACKAGE + "/")))
    }

    fun install(ctx: Context) {
        // One at a time: a second tap (the button fading out still takes one) doesn't start another.
        if (step == Step.Installing) return
        val app = ctx.applicationContext
        if (!mayInstall(app)) { openAllow(ctx); return }
        // Its prompt left unanswered (Home, then back to Kav): that prompt again, not a new session.
        val prompt = confirm?.takeIf { again(runCatching { app.packageManager.packageInstaller.getSessionInfo(session) }.getOrNull()?.isActive) }
        step = Step.Installing
        if (prompt != null && runCatching { app.startActivity(prompt) }.isSuccess) return
        confirm = null
        Thread {
            val next = runCatching { installPacked(app) }.getOrElse { Log.w("KavPay", "install: $it"); Step.Failed(it.message) }
            // Handed over: Android's answer (Status) says what comes next.
            if (next != Step.Installing) main.post { step = next; changes++ }
        }.start()
    }

    // Blocks: the packed APK copied out, checked against the pinned SHA-256, and committed to Android's installer.
    private fun installPacked(ctx: Context): Step {
        val pinned = pinned(ctx) ?: return Step.Damaged
        val apk = File(ctx.cacheDir, "kavpay.apk")
        try {
            ctx.assets.open("kavpay/kavpay.apk").use { input -> apk.outputStream().use { input.copyTo(it) } }
            val sha = MessageDigest.getInstance("SHA-256").let { md ->
                apk.inputStream().use { s -> val b = ByteArray(64 * 1024); while (true) { val n = s.read(b); if (n < 0) break; md.update(b, 0, n) } }
                md.digest().joinToString("") { "%02x".format(it) }
            }
            if (!sha.equals(pinned.sha256, ignoreCase = true)) return Step.Damaged
            val installer = ctx.packageManager.packageInstaller
            // The one before given up first, so its own aborted answer is another session's (Status).
            val before = session; session = -1
            if (before >= 0) runCatching { installer.abandonSession(before) }
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(BuildConfig.PAY_PACKAGE)
                setSize(apk.length())
                setInstallReason(PackageManager.INSTALL_REASON_USER)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                // Neither a file the rider opened nor one a browser downloaded: an app installing its own part.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) setPackageSource(PackageInstaller.PACKAGE_SOURCE_OTHER)
            }
            val id = installer.createSession(params)
            session = id
            try {
                installer.openSession(id).use { s ->
                    s.openWrite("kavpay.apk", 0, apk.length()).use { out -> apk.inputStream().use { it.copyTo(out) }; s.fsync(out) }
                    s.commit(PendingIntent.getBroadcast(ctx, id, Intent(ctx, Status::class.java),
                        PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)).intentSender)
                }
            } catch (e: Exception) {
                runCatching { installer.abandonSession(id) }
                throw e
            }
            return Step.Installing
        } finally {
            apk.delete()
        }
    }

    // Paying turned off: Kav payments' reader turns itself off (only Kav can send this).
    fun off(ctx: Context) {
        runCatching {
            ctx.sendBroadcast(Intent(PayCalls.ACTION_OFF).setPackage(BuildConfig.PAY_PACKAGE), PayCalls.permission(ctx.packageName))
        }
    }

    // Android's answer about an install Kav handed it.
    class Status : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
            val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
            val id = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
            Log.i("KavPay", "install status $status $message (session $id, Kav's $session)")
            // An older session's answer (abandoned for a new one) says nothing about this one.
            if (id != session) return
            stopCheck()
            if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                // The rider has left setup: Android's prompt doesn't come up over whatever they're doing now.
                if (!PaySetup.open) {
                    runCatching { ctx.packageManager.packageInstaller.abandonSession(id) }
                    step = Step.Idle; changes++; return
                }
                val confirm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                    else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_INTENT)
                if (confirm != null && runCatching { ctx.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) { KavPay.confirm = confirm; return }
            }
            step = stepOf(status, message)
            changes++
        }
    }

    // Android's answer as setup shows it. Play Protect's Don't install comes back as aborted, and a block of the
    // verifier's may come as blocked: both with the verifier's refusal in the message. A verifier that never answered is
    // not the rider's cancel.
    internal fun stepOf(status: Int, message: String?): Step {
        val m = message.orEmpty()
        return when {
            status == PackageInstaller.STATUS_SUCCESS -> Step.Idle
            m.contains("VERIFICATION_FAILURE") -> Step.Blocked
            m.contains("VERIFICATION_TIMEOUT") -> Step.Failed(message)
            status == PackageInstaller.STATUS_FAILURE_BLOCKED -> Step.Policy
            status == PackageInstaller.STATUS_PENDING_USER_ACTION || status == PackageInstaller.STATUS_FAILURE_ABORTED -> Step.Canceled
            else -> Step.Failed(message)
        }
    }

    // Install tapped with a prompt of Kav's already put up: its session still there and waiting on the rider (idle, as
    // below) gets that prompt again; gone, or at work, a new session.
    internal fun again(active: Boolean?): Boolean = active == false

    // Installing with no answer yet while Kav is in front, from its session. Android keeps a committed session active
    // while it works on it and makes it idle the moment it asks the rider, until they allow it (PackageInstallerSession's
    // handleInstall), so idle says nothing before its prompt is up. Still at work (Android or Play Protect checking it),
    // or idle before the prompt: left to finish. Idle after it (the prompt left unanswered behind Kav): the install step
    // as at first, saying nothing about it. Gone after the prompt: whether it went in. Cancel and Back in the prompt
    // answer for themselves (Status, aborted).
    internal fun waiting(active: Boolean?, ready: Boolean, asked: Boolean): Step? = when {
        active == null && ready -> Step.Idle
        !asked || active == true -> null
        active == null -> Step.Canceled
        else -> Step.Idle
    }
}

// Google Play Protect, on a phone with Google Play. When it blocks Kav payments, setup offers its settings, where the
// rider may pause or turn off "Scan apps with Play Protect" for the install and turn it back on after. Kav only opens
// them. Google Play services' settings action opens Play Protect in the Play Store, its switch behind the gear.
internal object PlayProtect {
    // Where setup offers it: after an install Play Protect refused, or (-PkavProtectFirst) before the first try too.
    val FIRST = BuildConfig.PROTECT_FIRST

    private fun page() = Intent("com.google.android.gms.settings.VERIFY_APPS_SETTINGS").setPackage("com.google.android.gms")

    fun offered(ctx: Context) = ctx.packageManager.resolveActivity(page(), 0) != null

    fun open(ctx: Context) = runCatching { ctx.startActivity(page()) }.isSuccess

    // Its scanning, as Google Play services keeps it in Android's settings: 1 on, -1 turned off. A pause isn't kept
    // there and reads as on; null on a phone without the setting.
    fun scanning(ctx: Context): Boolean? =
        runCatching { Settings.Global.getInt(ctx.contentResolver, "package_verifier_user_consent") }.getOrNull()?.let { it > 0 }
}
