package uk.noammm.kav.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import uk.noammm.kav.ActiveJourney
import uk.noammm.kav.ui.HERE

// Trips the rider kept from a trip's page. A kept trip is a way to go, not one departure of it: the same lines in the
// same order between the same two places. It opens as it was kept while its first ride is still ahead, and is planned
// again for now once that has left (DirectionsOnline). Each in its own file in the journey's format, named by when it
// was kept.
object SavedTrips {
    class Entry(val id: Long, val journey: ActiveJourney)

    private const val ORDER = "order.txt"

    fun dir(ctx: Context) = File(ctx.filesDir, "saved-trips")

    fun read(dir: File, id: Long): Entry? = runCatching {
        JourneyFile.parse(JSONObject(File(dir, "$id.json").readText()))?.first?.let { Entry(id, it) }
    }.getOrNull()

    // What is on the phone, in the rider's order. A file that can't be read (cut short as it was written) is removed,
    // as a journey's is.
    fun list(dir: File): List<Entry> {
        val byId = HashMap<Long, Entry>()
        for (f in dir.listFiles().orEmpty()) when (f.extension) {
            "tmp" -> f.delete()
            "json" -> {
                val id = f.nameWithoutExtension.toLongOrNull()
                val journey = id?.let { runCatching { JourneyFile.parse(JSONObject(f.readText())) }.getOrNull()?.first }
                if (id == null || journey == null) f.delete() else byId[id] = Entry(id, journey)
            }
        }
        val order = runCatching { File(dir, ORDER).readLines().mapNotNull { it.trim().toLongOrNull() } }.getOrDefault(emptyList())
        return ordered(byId.keys, order).mapNotNull(byId::get)
    }

    // Newest first until the rider drags them into an order; from then that order, with any kept since above it.
    internal fun ordered(ids: Collection<Long>, order: List<Long>): List<Long> {
        val ranked = order.filter { it in ids }.distinct()
        return ids.filter { it !in ranked }.sortedDescending() + ranked
    }

    // The rider's own order of the kept trips, by id, top first.
    fun reorder(dir: File, idsInOrder: List<Long>): Boolean = write(dir, ORDER, idsInOrder.joinToString("\n"))

    fun save(dir: File, entry: Entry): Boolean = write(dir, "${entry.id}.json", JourneyFile.json(entry.journey, 0).toString())

    fun remove(dir: File, id: Long) { File(dir, "$id.json").delete() }

    // Whole or not at all: a file half written is never one that is read.
    private fun write(dir: File, name: String, body: String): Boolean {
        val tmp = File(dir, "$name.tmp")
        val written = try {
            dir.mkdirs()
            tmp.writeText(body)
            val f = File(dir, name)
            tmp.renameTo(f) || (f.delete() && tmp.renameTo(f))
        } catch (e: Exception) {
            false
        }
        if (!written) tmp.delete()
        return written
    }

    // Whether a trip is the way that was kept: between the same two places, every ride on a line the kept one could
    // take. When it leaves isn't part of it, so the trip planned again from a kept one is still that kept one.
    fun same(kept: ActiveJourney, trip: Transit.Itinerary, fromLabel: String, toLabel: String): Boolean {
        if (kept.toLabel != toLabel || start(kept.fromLabel) != start(fromLabel)) return false
        val a = steps(kept.trip)
        val b = steps(trip)
        return a.size == b.size && a.indices.all { i ->
            a[i].kind == b[i].kind && (a[i].kind != Transit.LegKind.RIDE || a[i].lineId in b[i].lineChoices || b[i].lineId in a[i].lineChoices)
        }
    }

    // A trip from where the rider was is one from where they are, in whichever language it was named.
    private fun start(label: String) = if (label in HERE) "" else label

    private fun steps(trip: Transit.Itinerary) = trip.legs.filter { it.kind != Transit.LegKind.WALK && !it.pathway }

    // The kept trips as a backup file holds them, in the rider's order: each trip's file as one string, so the file
    // stays small beside its settings.
    fun backup(dir: File): JSONArray =
        JSONArray().apply { list(dir).forEach { put(JourneyFile.json(it.journey, 0).toString()) } }

    // A backup's kept trips in place of the phone's, in the backup's order; one that can't be read is left out.
    fun restore(dir: File, trips: JSONArray, now: Long = System.currentTimeMillis()) {
        dir.listFiles()?.forEach { it.delete() }
        val ids = ArrayList<Long>()
        for (i in 0 until trips.length()) {
            val journey = runCatching { JourneyFile.parse(JSONObject(trips.optString(i))) }.getOrNull()?.first ?: continue
            val id = now - i
            if (save(dir, Entry(id, journey))) ids.add(id)
        }
        reorder(dir, ids)
    }
}
