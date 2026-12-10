package uk.noammm.kav.data

import org.json.JSONObject

// The names a rider gives their saved stops ("Home", "Work"), by stop key (Net.stopKey). Kept beside the saved stops'
// own list, which stays a plain list of keys for older Kav versions, backups, the widget's setup and extensions. A name
// is trimmed and at most MAX characters, an empty one is no name, and only a stop that is saved has one.
object SavedStopNames {
    const val KEY = "savedStopNames"
    const val MAX = 30

    // A name as typed, cut at MAX characters (never inside a character made of two).
    fun limit(name: String): String {
        if (name.length <= MAX) return name
        return name.take(if (name[MAX - 1].isHighSurrogate()) MAX - 1 else MAX)
    }

    // A name as it is kept.
    fun clean(name: String): String = limit(name.trim()).trimEnd()

    fun read(text: String?): Map<String, String> = runCatching {
        val o = JSONObject(text ?: return emptyMap())
        o.keys().asSequence().mapNotNull { k -> clean(o.optString(k)).takeIf { it.isNotEmpty() }?.let { k to it } }.toMap()
    }.getOrDefault(emptyMap())

    fun json(names: Map<String, String>): String = JSONObject(names).toString()

    // The names with this stop's set, or gone when the name is empty.
    fun named(names: Map<String, String>, key: String, name: String): Map<String, String> =
        clean(name).let { if (it.isEmpty()) names - key else names + (key to it) }

    // Only the names of stops still saved: unsaving a stop drops its name, reordering keeps it.
    fun kept(names: Map<String, String>, saved: List<String>): Map<String, String> = names.filterKeys { it in saved }

    // As a backup keeps them, from what is stored.
    fun backup(text: String?): JSONObject = JSONObject(read(text))

    // What a backup restores: its names of the stops it saves, none from a backup made before names. Null when the file
    // has no saved stops, so those here and their names stay.
    fun restored(o: JSONObject): String? {
        val keys = o.optJSONArray("savedStops") ?: return null
        return json(kept(read(o.optJSONObject(KEY)?.toString()), List(keys.length()) { keys.optString(it) }))
    }

    // The saved stops, in their order, whose given name has every typed word starting one of its words.
    fun matching(names: Map<String, String>, saved: List<String>, q: String): List<String> {
        val need = searchWords(q)
        if (need.isEmpty()) return emptyList()
        return saved.filter { k -> names[k]?.let { n -> spacedWords(n).let { h -> need.all { h.contains(" $it") } } } == true }
    }
}
