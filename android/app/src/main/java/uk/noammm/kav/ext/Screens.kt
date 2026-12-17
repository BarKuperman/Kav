package uk.noammm.kav.ext

import org.json.JSONObject
import java.io.File

// What the rider chose an extension for on Kav's own screens, in its own versioned file beside the selections
// (PLAN.md section 2, Selections store): the Home body, the one pinned tab, the theme and the font pack. Each is the rider's explicit
// choice; an extension can't make it. A choice whose extension isn't there (off, uninstalled, blocked, safe mode) stays
// a choice and shows as unavailable: Home shows Kav's own with a line saying why, the tab steps out of the bar, and Kav
// draws in its own look. None of them ever turns into another extension's.
//
// A choice keeps what Kav needs to show it at once as it starts, before any package is read: the extension's name, the
// tab's title and icon, and the theme's look as it resolved when it was chosen (Looks), with the package digest it came
// from. The background check after start (ui/ExtLook.kt) confirms each against the registry, or takes it back.
object Screens {
    private const val FORMAT = 1

    class Home(val identity: String, val name: String)
    // icon: the path of its picture in the package sha256 names, null for Kav's four squares.
    class Tab(val identity: String, val page: String, val title: Pair<String, String>, val name: String,
        val sha256: String = "", val icon: String? = null)
    class Theme(val identity: String, val sha256: String, val name: String, val looks: Map<String, Looks.Colours>,
        val badges: String? = null, val corners: Looks.Corners? = null, val font: String? = null, val outline: String? = null,
        val map: Map<String, Looks.MapTone> = emptyMap(), val skin: Looks.Skin? = null) {
        // The one immutable value Kav draws with.
        fun resolved() = Looks.Theme(identity, name, looks, badges, corners, font, outline, map, skin)
    }

    @Volatile var home: Home? = null
        private set
    @Volatile var tab: Tab? = null
        private set
    @Volatile var theme: Theme? = null
        private set
    // The font pack (Themes), kept as a theme is: drawn over the theme's own font.
    @Volatile var font: Theme? = null
        private set
    @Volatile private var file: File? = null

    fun open(dir: File) {
        val f = File(dir, "screens.json")
        file = f
        if (!f.isFile) return
        runCatching {
            val o = JSONObject(f.readText())
            if (o.optInt("format") != FORMAT) return
            home = o.optJSONObject("home")?.let { Home(it.getString("identity"), it.getString("name")) }
            tab = o.optJSONObject("tab")?.let {
                val t = it.getJSONObject("title")
                Tab(it.getString("identity"), it.getString("page"), t.getString("en") to t.optString("he"), it.getString("name"),
                    it.optString("sha256"), it.optString("icon").ifEmpty { null })
            }
            fun kept(it: JSONObject): Theme {
                val t = it.getJSONObject("theme")
                val r = Looks.resolve(t, it.getString("identity"), it.getString("name"))
                return Theme(it.getString("identity"), it.getString("sha256"), it.getString("name"), Looks.read(t), r?.badges, r?.corners, r?.font, r?.outline,
                    Looks.readMap(t), r?.skin)
            }
            theme = o.optJSONObject("theme")?.let(::kept)
            font = o.optJSONObject("font")?.let(::kept)
            // A font pack chosen as the theme, before Kav kept them apart (5.3 and older), is the font pack.
            if (font == null && theme?.resolved()?.fontOnly == true) { font = theme; theme = null }
        }
    }

    // Tests only: forgotten in memory, the file left alone.
    internal fun forget() { home = null; tab = null; theme = null; font = null; file = null }

    @Synchronized fun chooseHome(dir: File, h: Home?) { home = h; save(dir) }
    @Synchronized fun chooseTab(dir: File, t: Tab?) { tab = t; save(dir) }
    // The pinned tab as its extension's release now has it, so the next start shows its icon at once. Nothing when the rider
    // chose another meanwhile.
    @Synchronized fun renewTab(dir: File, was: Tab, now: Tab) { if (tab === was) { tab = now; save(dir) } }
    @Synchronized fun chooseTheme(dir: File, t: Theme?) { theme = t; save(dir) }
    @Synchronized fun chooseFont(dir: File, t: Theme?) { font = t; save(dir) }

    // One extension's Home, tab, theme and font pack, no longer chosen (it was uninstalled). Nothing written when none was its.
    @Synchronized fun drop(dir: File, identity: String) {
        if (home?.identity != identity && tab?.identity != identity && theme?.identity != identity && font?.identity != identity) return
        if (home?.identity == identity) home = null
        if (tab?.identity == identity) tab = null
        if (theme?.identity == identity) theme = null
        if (font?.identity == identity) font = null
        save(dir)
    }

    private fun save(dir: File) {
        val f = file ?: File(dir, "screens.json").also { file = it }
        val o = JSONObject().put("format", FORMAT)
        home?.let { o.put("home", JSONObject().put("identity", it.identity).put("name", it.name)) }
        tab?.let { o.put("tab", JSONObject().put("identity", it.identity).put("page", it.page).put("name", it.name)
            .put("title", JSONObject().put("en", it.title.first).put("he", it.title.second)).put("sha256", it.sha256).putOpt("icon", it.icon)) }
        fun kept(t: Theme) = JSONObject().put("identity", t.identity).put("sha256", t.sha256).put("name", t.name).put("theme", t.resolved().json())
        theme?.let { o.put("theme", kept(it)) }
        font?.let { o.put("font", kept(it)) }
        Files.replace(f, o.toString().toByteArray())
    }

    // A choice made now from an installed extension, or null when it doesn't offer that.
    fun homeOf(i: Registry.Installed): Home? = runCatching { PageSpecs.of(i.manifest) }.getOrNull()?.takeIf { it.home }?.let { Home(i.identity, i.displayName) }

    fun tabOf(i: Registry.Installed, page: String): Tab? = runCatching { PageSpecs.of(i.manifest) }.getOrNull()?.tabs?.firstOrNull { it.id == page }
        ?.let { Tab(i.identity, it.id, it.title, i.displayName, i.sha256, it.icon) }

    fun themeOf(i: Registry.Installed): Theme? = runCatching { Looks.of(i.manifest, i.identity) }.getOrNull()
        ?.let { Theme(i.identity, i.sha256, i.displayName, it.looks, it.badges, it.corners, it.font, it.outline, it.map, it.skin) }
}
