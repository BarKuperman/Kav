package uk.noammm.kav.ui

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import uk.noammm.kav.ext.ExtApp
import uk.noammm.kav.ext.Looks
import uk.noammm.kav.ext.PageHost
import uk.noammm.kav.ext.SafeMode
import uk.noammm.kav.ext.Screens
import uk.noammm.kav.ext.SourceImages

// What Kav's own screens read of the rider's extension choices (ext/Screens.kt): the theme and font pack in force, the
// pinned tab and the Home body. Only ExtApp.start fills them, and only when the extensions folder exists, so with nothing installed
// every screen reads null and does exactly what it did before (PLAN.md section 4: zero added work). In safe mode none
// is filled: Kav's look, Kav's Home, four tabs.
object ExtShown {
    // icon: its own picture, drawn in the tab bar's colors; null for Kav's four squares.
    class Tab(val identity: String, val page: String, private val title: Pair<String, String>, val icon: ImageBitmap? = null) {
        val label get() = T(title.first, title.second.ifEmpty { title.first })
    }
    class Home(val identity: String, val name: String)

    var tab by mutableStateOf<Tab?>(null)
    var home by mutableStateOf<Home?>(null)
    // The slots the rider switched on ("<identity>|<slot>", ext/Slots.kt), in their order. Empty with no extensions.
    var slots by mutableStateOf<List<String>>(emptyList())
    // The rider has chosen any of the three, so a change in Settings (an extension off, on or gone) is checked again.
    @Volatile var anyChosen = false
        private set

    @Volatile private var host: PageHost? = null
    private val main = Handler(Looper.getMainLooper())

    // As Kav starts: the choices as they were kept, shown at once; then, off the main thread, each checked against
    // what's installed and on.
    fun start(ctx: Context) {
        if (SafeMode.active) return
        ExtLook.root = ExtApp.dir(ctx)
        publish()
        if (Screens.tab == null && Screens.theme == null && Screens.font == null) return
        val app = ctx.applicationContext
        Thread({ runCatching { refresh(app) } }, "kav-ext-screens").start()
    }

    // The page host, made with the hub (off the main thread, the first time an extension's page is asked).
    fun host(ctx: Context): PageHost = host ?: ExtApp.hub(ctx).let { h -> PageHost(h.registry) }.also { host = it }

    // After a choice changed: shown at once.
    fun publish() {
        val t = Screens.tab?.let(::shown)
        val h = Screens.home?.let { Home(it.identity, it.name) }
        val look = Screens.theme
        val font = Screens.font
        val s = uk.noammm.kav.ext.Slots.Picks.on
        anyChosen = Screens.tab != null || Screens.home != null || look != null || font != null || s.isNotEmpty()
        onMain { tab = t; home = h; slots = s; ExtLook.set(look, font) }
    }

    // Each choice checked against the registry: a tab, theme or font pack whose extension is off or gone steps out, and
    // comes back when it's on again; a theme updated since it was chosen takes the new release's colours. The Home body
    // says for itself why it isn't there (ExtHome).
    fun refresh(ctx: Context) {
        if (SafeMode.active) return
        val hub = ExtApp.hub(ctx)
        fun on(identity: String) = hub.registry.get(identity)?.takeIf { hub.active(it) }
        val t = Screens.tab?.let { p ->
            val now = on(p.identity)?.let { Screens.tabOf(it, p.page) } ?: return@let null
            // Updated since it was pinned (or pinned before Kav kept icons): the new release's icon, kept for the next start.
            if (now.sha256 != p.sha256 || now.icon != p.icon) Screens.renewTab(ExtApp.dir(ctx), p, now)
            shown(now)
        }
        fun current(p: Screens.Theme?) = p?.let {
            val i = on(it.identity) ?: return@let null
            if (i.sha256 == it.sha256) it else Screens.themeOf(i)
        }
        val look = current(Screens.theme)
        val font = current(Screens.font)
        onMain { tab = t; ExtLook.set(look, font) }
    }

    private fun shown(t: Screens.Tab) = Tab(t.identity, t.page, t.title, t.icon?.let { iconOf(t.sha256, it) })

    // A tab's icon in its package's folder, or null (Kav's four squares) when it isn't there, isn't a PNG within
    // SourceImages' limits, or has nothing see-through or nothing to show: drawn in one color, it would be a plain square
    // or nothing at all.
    private fun iconOf(sha256: String, path: String): ImageBitmap? = runCatching {
        val dir = uk.noammm.kav.ext.Registry.packageDir(ExtLook.root ?: return null, sha256)
        val file = java.io.File(dir, path)
        if (!file.canonicalPath.startsWith(dir.canonicalPath + java.io.File.separator) || !file.isFile || file.length() > SourceImages.MAX) return null
        val bytes = file.readBytes()
        val (w, h) = SourceImages.size(bytes) ?: return null
        val small = android.graphics.BitmapFactory.Options().apply { inSampleSize = iconSample(maxOf(w, h)) }
        val b = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, small) ?: return null
        val row = IntArray(b.width)
        var clear = false
        var drawn = false
        for (y in 0 until b.height) {
            b.getPixels(row, 0, b.width, 0, y, b.width, 1)
            for (p in row) if ((p ushr 24) < 128) clear = true else drawn = true
            if (clear && drawn) return b.asImageBitmap()
        }
        null
    }.getOrNull()

    private fun onMain(block: () -> Unit) { if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block) }
}

// How much smaller a tab's icon is decoded: the largest power of two that leaves its longer side at least 96 px. A tab
// draws it at 22 dp, under 80 px on any phone, so a 1024 px icon takes 64 KB instead of 4 MB, and is read as Kav starts.
internal fun iconSample(side: Int): Int {
    var s = 1
    while (side / (s * 2) >= 96) s *= 2
    return s
}

// The theme in force, resolved once to one value (Looks.Theme), and Kav's protected surfaces: while one is on the screen
// (the start popups and notices, the report form) every colour is Kav's own (PLAN.md section 2).
// K reads its palette here (Theme.kt, applyTheme).
object ExtLook {
    @Volatile private var theme: Looks.Theme? = null
    // The font pack in force (Screens.font), whose font is drawn over the theme's.
    @Volatile private var pack: Looks.Theme? = null
    @Volatile private var palettes: Map<String, Palette> = emptyMap()
    @Volatile private var font: FontFamily? = null
    @Volatile private var skin: Skin? = null
    // The extensions folder, where a theme's font and skin are read from (ExtShown.start, ExtApp.hub).
    @Volatile internal var root: java.io.File? = null
    private var holds by mutableIntStateOf(0)
    // A protected surface is on the screen: extension pages under it pause.
    val protectedNow get() = holds > 0

    // The theme's accent for a look, its line badges and its corners, or null for the rider's own (Kav's own corners),
    // as for the colours.
    fun accentFor(look: Look): Color? = theme?.colours(look.name.lowercase(), protectedShown = holds > 0)?.get("accent")?.let(::Color)
    fun badges(): LineBadgeAppearance? = theme?.takeIf { holds == 0 }?.badges?.let { if (it == "strip") LineBadgeAppearance.STRIP else LineBadgeAppearance.KAV }
    fun corners(): Looks.Corners? = theme?.takeIf { holds == 0 }?.corners
    // The font pack's font or the theme's, and the theme's outlines (Looks.OUTLINES, "kav" being Kav's own), or null for
    // Kav's own, likewise.
    fun font(): FontFamily? = font?.takeIf { (theme != null || pack != null) && holds == 0 }
    fun outline(): String? = theme?.takeIf { holds == 0 }?.outline?.takeIf { it != "kav" }
    // The colors of Kav's own map in a look (MapFile.toned), or null for Kav's own map, likewise.
    fun mapTone(look: Look): Looks.MapTone? = theme?.takeIf { holds == 0 }?.map?.get(look.name.lowercase())
    // Its skin's pictures as read, or null for Kav's own parts, likewise.
    fun skin(): Skin? = skin?.takeIf { theme != null && holds == 0 }

    // The theme's colours for a look (Looks.Theme.colours decides), or Kav's own.
    fun paletteFor(look: Look): Palette {
        val key = look.name.lowercase()
        return theme?.colours(key, protectedShown = holds > 0)?.let { palettes[key] } ?: palette(look)
    }

    internal fun set(t: Screens.Theme?, f: Screens.Theme? = null) {
        if (t == null && theme == null && f == null && pack == null) return
        val r = t?.resolved()
        palettes = r?.looks?.mapValues { (k, c) -> paletteOf(c, palette(Look.entries.first { it.name.lowercase() == k })) }.orEmpty()
        val d = root
        fun fontIn(s: Screens.Theme?) = if (s == null || d == null) null else s.resolved().font?.let { fontOf(uk.noammm.kav.ext.Registry.packageDir(d, s.sha256), it) }
        font = fontIn(f) ?: fontIn(t)
        skin = if (t == null || d == null) null else r?.skin?.let { skinOf(uk.noammm.kav.ext.Registry.packageDir(d, t.sha256), it) }
        pack = f?.resolved()
        theme = r
        K.applyTheme(K.look)
    }

    // The font file at path in a package's folder as a family Kav's type can use, or null (Kav's own type) when it isn't
    // there or Android can't read it: it is tried once here, so a broken file never reaches a screen. A variable font
    // is drawn at each weight Kav uses; one of a single weight is made bolder by Android where Kav asks for more.
    private fun fontOf(dir: java.io.File, path: String): FontFamily? = runCatching {
        val file = java.io.File(dir, path)
        if (!file.canonicalPath.startsWith(dir.canonicalPath + java.io.File.separator) || !file.isFile) return null
        android.graphics.Typeface.Builder(file).build() ?: return null
        val head = ByteArray(12 + 16 * 64).let { b ->
            file.inputStream().use { input ->
                var n = 0
                while (n < b.size) { val k = input.read(b, n, b.size - n); if (k < 0) break; n += k }
                b.copyOf(n)
            }
        }
        if (Looks.variable(head)) FontFamily(listOf(400, 500, 600, 700).map { Font(file, FontWeight(it)) })
        else FontFamily(Font(file))
    }.getOrNull()

    // The skin's pictures in a package's folder, each read once here, or null when none can be: a picture that isn't
    // there, that Android can't read, larger than PIECE_SIDE (a piece) or whose insets don't fit in it is left out. The
    // background is read at most BACKGROUND_SIDE on its longer side.
    private const val PIECE_SIDE = 1024
    private const val BACKGROUND_SIDE = 2048

    private fun skinOf(dir: java.io.File, s: Looks.Skin): Skin? {
        fun read(path: String, most: Int, shrink: Boolean): android.graphics.Bitmap? = runCatching {
            val file = java.io.File(dir, path)
            if (!file.canonicalPath.startsWith(dir.canonicalPath + java.io.File.separator) || !file.isFile) return null
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeFile(file.path, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            if (shrink) while (maxOf(bounds.outWidth, bounds.outHeight) / sample > most) sample *= 2
            else if (maxOf(bounds.outWidth, bounds.outHeight) > most) return null
            android.graphics.BitmapFactory.decodeFile(file.path, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
        }.getOrNull()
        val pieces = s.pieces.mapNotNull { (k, p) ->
            val b = read(p.image, PIECE_SIDE, shrink = false) ?: return@mapNotNull null
            val (l, t, r, bottom) = p.insets
            if (l + r > b.width || t + bottom > b.height) return@mapNotNull null
            k to SkinPiece(b.asImageBitmap(), p.insets.toIntArray(), p.scale.toFloat(), p.ink?.let(::Color))
        }.toMap()
        val background = s.background?.let { read(it, BACKGROUND_SIDE, shrink = true) }?.asImageBitmap()
        return if (pieces.isEmpty() && background == null) null else Skin(pieces, background)
    }

    // A role the theme leaves out stays Kav's own (base).
    private fun paletteOf(c: Looks.Colours, base: Palette): Palette {
        val k = base
        fun x(r: String) = c[r]?.let(::Color)
        return Palette(
            bg = x("bg") ?: k.bg, surface = x("surface") ?: k.surface, surfaceRaised = x("surfaceRaised") ?: k.surfaceRaised,
            fill = x("fill") ?: k.fill, fillStrong = x("fillStrong") ?: k.fillStrong, separator = x("separator") ?: k.separator,
            text = x("text") ?: k.text, textSecondary = x("textSecondary") ?: k.textSecondary, textTertiary = x("textTertiary") ?: k.textTertiary,
            surface2 = x("surface2") ?: k.surface2, surface3 = x("surface3") ?: k.surface3, surface4 = x("surface4") ?: k.surface4,
            borderStrong = x("borderStrong") ?: k.borderStrong, sunken = x("sunken") ?: k.sunken, routeIdle = x("routeIdle") ?: k.routeIdle,
            problem = x("problem") ?: k.problem, critical = x("critical") ?: k.critical, realtime = x("realtime") ?: k.realtime,
        )
    }

    private fun hold(d: Int) {
        val before = holds > 0
        holds = (holds + d).coerceAtLeast(0)
        if ((theme != null || pack != null) && before != holds > 0) K.applyTheme(K.look)
    }

    // On a protected surface: Kav's own look while it's shown. Costs nothing when no theme is chosen.
    @Composable
    fun Protected(shown: Boolean) {
        if (!shown) return
        DisposableEffect(Unit) {
            hold(1)
            onDispose { hold(-1) }
        }
    }
}
