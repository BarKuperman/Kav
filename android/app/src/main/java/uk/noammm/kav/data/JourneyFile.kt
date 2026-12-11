package uk.noammm.kav.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import uk.noammm.kav.ActiveJourney
import uk.noammm.kav.ext.RefTable
import java.io.File

object JourneyFile {
    private const val NAME = "journey.json"

    const val KEEP_S = 3 * 3600L

    @Volatile private var lastKey: Int? = null

    private fun key(journey: ActiveJourney, step: Int): Int = listOf(
        System.identityHashCode(journey.trip), journey.chosen, step,
        journey.fromLabel, journey.toLabel, journey.cut,
        journey.resolved.lines.size, journey.resolved.stops.size,
        journey.resolved.routeTypes.size, journey.resolved.shapes.size,
    ).hashCode()

    private fun file(ctx: Context) = File(ctx.filesDir, NAME)

    fun load(ctx: Context): Pair<ActiveJourney, Int>? {
        val f = file(ctx)
        val o = try { JSONObject(f.readText()) } catch (e: Exception) { return null }
        val now = System.currentTimeMillis() / 1000
        val arr = o.optJSONObject("trip")?.optLong("arr") ?: 0L
        if (now > maxOf(arr, o.optLong("saved")) + KEEP_S) { f.delete(); return null }
        val out = parse(o)
        if (out == null) f.delete() else lastKey = key(out.first, out.second)
        return out
    }

    fun save(ctx: Context, journey: ActiveJourney, step: Int) {
        val k = key(journey, step)
        if (k == lastKey) return
        val body = json(journey, step).put("saved", System.currentTimeMillis() / 1000).toString()
        val tmp = File(ctx.filesDir, "$NAME.tmp")
        try {
            tmp.writeText(body)
            val f = file(ctx)
            if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
            lastKey = k
        } catch (e: Exception) {
            tmp.delete()
        }
    }

    fun clear(ctx: Context) {
        file(ctx).delete()
        lastKey = null
    }

    fun mtime(ctx: Context): Long = file(ctx).lastModified()

    internal fun json(journey: ActiveJourney, step: Int): JSONObject = JSONObject()
        .put("step", step)
        .put("from", journey.fromLabel)
        .put("to", journey.toLabel)
        .put("chosen", JSONObject().apply { journey.chosen.forEach { (leg, opt) -> put(leg.toString(), opt) } })
        .put("fromHere", journey.fromHere)
        .put("cut", journey.cut?.let { JSONObject().put("leg", it.leg).put("stop", it.stop) })
        .put("stopovers", JSONArray().apply {
            journey.stopovers.forEach {
                put(JSONObject().put("name", it.name).put("detail", it.detail).put("lat", it.lat).put("lon", it.lon).put("stay", it.stayMin))
            }
        })
        .put("trip", json(journey.trip))
        .put("lines", JSONObject().apply { journey.resolved.lines.forEach { (id, l) -> put(id.toString(), json(l)) } })
        .put("stops", JSONObject().apply { journey.resolved.stops.forEach { (id, s) -> put(id.toString(), json(s)) } })
        .put("types", JSONObject().apply { journey.resolved.routeTypes.forEach { (a, t) -> put(a.toString(), t) } })
        .put("shapes", JSONObject().apply { journey.resolved.shapes.forEach { (id, s) -> put(id.toString(), coords(s)) } })
        .withRefs(listOf(journey.trip), journey.resolved, journey.resolved.shapes.keys)

    // An extension's handles are only this run's: the references behind them go beside them, and are read back as this
    // run's handles (RefTable.Remap). A file with only Kav's own ids is as it always was.
    private fun JSONObject.withRefs(trips: List<Transit.Itinerary>, r: Transit.Resolved, more: Collection<Int> = emptyList()): JSONObject {
        val legs = trips.flatMap { it.legs }.flatMap { listOf(it) + it.alternatives }
        val ints = legs.flatMap { listOf(it.lineId, it.fromStop, it.toStop) + it.stops + it.alternativeLineIds } +
            r.lines.keys + r.lines.values.map { it.agencyId } + r.stops.keys + r.routeTypes.keys + more
        val trips2 = legs.flatMap { listOf(it.tripId) + it.nextDeps.map { d -> d.tripId } }
        val refs = RefTable.refs(ints, trips2)
        return if (refs.length() == 0) this else put("refs", refs)
    }

    internal fun parse(o: JSONObject): Pair<ActiveJourney, Int>? = try {
        val m = RefTable.Remap.of(o.optJSONObject("refs"))
        val journey = ActiveJourney(
            trip = itinerary(o.getJSONObject("trip"), m),
            resolved = Transit.Resolved(
                lines = keyed(o.optJSONObject("lines"), m) { line(it, m) },
                stops = keyed(o.optJSONObject("stops"), m) { stop(it, m) },
                routeTypes = counts(o.optJSONObject("types"), m),
                shapes = paths(o.optJSONObject("shapes"), m),
            ),
            fromLabel = o.optString("from"),
            toLabel = o.optString("to"),
            chosen = counts(o.optJSONObject("chosen"), RefTable.Remap.NONE),
            fromHere = o.optBoolean("fromHere", true),
            cut = o.optJSONObject("cut")?.let { uk.noammm.kav.DestCut(it.optInt("leg", -1), m.id(it.optInt("stop", -1))) }
                ?.takeIf { it.leg >= 0 && it.stop >= 0 },
            stopovers = o.optJSONArray("stopovers")?.let { a ->
                (0 until a.length()).mapNotNull { i -> a.optJSONObject(i) }.map {
                    Transit.Place(it.optString("name"), it.optString("detail"), it.optDouble("lat"), it.optDouble("lon"),
                        stayMin = it.optInt("stay"))
                }
            }.orEmpty(),
        )
        journey to o.optInt("step")
    } catch (e: Exception) { null }

    // A search's routes as a recent trip keeps them, without live times or line shapes: those only follow a bus.
    internal fun routesJson(routes: List<Transit.Itinerary>, r: Transit.Resolved, sections: List<Transit.Section>): JSONObject =
        JSONObject()
            .put("trips", JSONArray().apply { routes.forEach { put(json(it)) } })
            .put("lines", JSONObject().apply { r.lines.forEach { (id, l) -> put(id.toString(), json(l)) } })
            .put("stops", JSONObject().apply { r.stops.forEach { (id, s) -> put(id.toString(), json(s)) } })
            .put("types", JSONObject().apply { r.routeTypes.forEach { (a, t) -> put(a.toString(), t) } })
            .put("sections", JSONArray().apply {
                sections.forEach {
                    put(JSONObject().put("id", it.id).put("name", it.name).put("max", it.maxItems)
                        .put("type", it.type).put("index", it.index))
                }
            })
            .withRefs(routes, r)

    internal fun routes(o: JSONObject): RecentRoutes.Saved? = try {
        val m = RefTable.Remap.of(o.optJSONObject("refs"))
        RecentRoutes.Saved(
            objects(o.optJSONArray("trips")).map { itinerary(it, m) },
            Transit.Resolved(
                lines = keyed(o.optJSONObject("lines"), m) { line(it, m) },
                stops = keyed(o.optJSONObject("stops"), m) { stop(it, m) },
                routeTypes = counts(o.optJSONObject("types"), m),
            ),
            objects(o.optJSONArray("sections")).map {
                Transit.Section(it.optInt("id", -1), it.optString("name"), it.optInt("max", Int.MAX_VALUE),
                    it.optInt("type"), it.optInt("index"))
            },
        ).takeIf { it.routes.isNotEmpty() }
    } catch (e: Exception) { null }

    private fun json(t: Transit.Itinerary): JSONObject = JSONObject()
        .put("guid", t.guid).put("group", t.group)
        .put("legs", JSONArray().apply { t.legs.forEach { put(json(it)) } })
        .put("dep", t.dep).put("arr", t.arr)
        .put("fare", t.fare).put("cur", t.currency).put("co2", t.co2g)
        .put("acc", t.accessible).put("tags", JSONArray(t.tags))
        .put("sec", t.section).put("secId", t.sectionId)
        .put("singles", t.singleFares)
        .apply { if (t.provider.isNotEmpty()) put("provider", t.provider) }
        .apply { if (t.policy.isNotEmpty()) put("policy", t.policy) }

    private fun itinerary(o: JSONObject, m: RefTable.Remap) = Transit.Itinerary(
        guid = o.optString("guid"), group = o.optInt("group"),
        legs = objects(o.optJSONArray("legs")).map { leg(it, m) },
        dep = o.optLong("dep"), arr = o.optLong("arr"),
        fare = o.optInt("fare", -1), currency = o.optString("cur"), singleFares = o.optInt("singles", -1),
        co2g = o.optInt("co2", -1), accessible = o.optBoolean("acc"),
        tags = strings(o.optJSONArray("tags")).mapNotNull(KavPlan::tagOf),
        section = o.optString("sec"), sectionId = o.optInt("secId", -1),
        provider = o.optString("provider"),
        // The extensions it was judged by, and the words of their tags on it.
        policy = o.optString("policy").also { if (it.isNotEmpty()) uk.noammm.kav.ext.Tags.learn(uk.noammm.kav.ext.Snapshot.parse(it)) },
    )

    private fun json(l: Transit.Leg): JSONObject {
        val o = JSONObject()
            .put("kind", l.kind.name)
            .put("line", l.lineId).put("trip", l.tripId)
            .put("dep", l.dep).put("arr", l.arr)
            .put("stops", JSONArray(l.stops))
            .put("fromStop", l.fromStop).put("toStop", l.toStop)
            .put("m", l.meters)
            .apply { if (l.insideMeters > 0) put("im", l.insideMeters) }
            .apply { if (l.insideSeconds > 0) put("is", l.insideSeconds) }
            .apply { if (l.platform.isNotEmpty()) put("platform", l.platform) }
            .apply { if (l.toPlatform.isNotEmpty()) put("toPlatform", l.toPlatform) }
            .put("deps", JSONArray().apply { l.nextDeps.forEach { put(json(it)) } })
            .put("name", l.shortName).put("pathway", l.pathway)
            .put("fare", l.fare).put("cur", l.currency)
            .put("shape", coords(l.shape))
            .put("alertCat", l.alertCategory).put("alertText", l.alertText).put("alertIds", JSONArray(l.alertIds))
            .put("alts", JSONArray().apply { l.alternatives.forEach { put(json(it)) } })
            .put("altLines", JSONArray(l.alternativeLineIds))
            .put("shared", l.shared).put("sharedBy", l.sharedBy)
        if (l.turns.isNotEmpty()) o.put("turns", JSONArray().apply {
            l.turns.forEach { put(JSONArray().put(it.way).put(it.street).put(it.metres).put(it.lat).put(it.lon)) }
        })
        l.visit?.let { o.put("visit", JSONObject().put("place", it.place).put("from", it.from).put("until", it.until).put("stay", it.stay)) }
        l.taxiPickup?.let { o.put("pickup", coords(listOf(it))) }
        l.taxiDropoff?.let { o.put("dropoff", coords(listOf(it))) }
        return o
    }

    private fun leg(o: JSONObject, m: RefTable.Remap): Transit.Leg = Transit.Leg(
        kind = Transit.LegKind.valueOf(o.getString("kind")),
        lineId = m.id(o.optInt("line", -1)), tripId = m.trip(o.optLong("trip")),
        dep = o.optLong("dep"), arr = o.optLong("arr"),
        stops = ints(o.optJSONArray("stops")).map(m::id),
        fromStop = m.id(o.optInt("fromStop", -1)), toStop = m.id(o.optInt("toStop", -1)),
        meters = o.optInt("m"), insideMeters = o.optInt("im"), insideSeconds = o.optInt("is"),
        nextDeps = objects(o.optJSONArray("deps")).map { departure(it, m) },
        shortName = o.optString("name"), pathway = o.optBoolean("pathway"),
        platform = KavPlan.planPlatform(o.opt("platform")), toPlatform = KavPlan.planPlatform(o.opt("toPlatform")),
        fare = o.optInt("fare", -1), currency = o.optString("cur"),
        shape = points(o.optJSONArray("shape")),
        alertCategory = o.optInt("alertCat"), alertText = o.optString("alertText"),
        alertIds = o.optJSONArray("alertIds")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty(),
        taxiPickup = o.optJSONArray("pickup")?.let { points(it).firstOrNull() },
        taxiDropoff = o.optJSONArray("dropoff")?.let { points(it).firstOrNull() },
        alternatives = objects(o.optJSONArray("alts")).map { leg(it, m) },
        alternativeLineIds = ints(o.optJSONArray("altLines")).map(m::id),
        shared = o.optInt("shared"), sharedBy = o.optString("sharedBy"),
        turns = KavPlan.turnsOf(o.optJSONArray("turns")),
        visit = o.optJSONObject("visit")?.let {
            Transit.Visit(it.optString("place"), it.optLong("from"), it.optLong("until"), it.optBoolean("stay"))
        },
    )

    private fun json(d: Transit.Departure): JSONObject = JSONObject()
        .put("trip", d.tripId).put("static", d.staticUtc)
        .put("rt", d.rtUtc).put("stat", d.statisticalUtc).put("given", d.givenUtc)
        .put("status", d.status).put("cert", d.certainty).put("traffic", d.traffic)
        .put("freq", d.frequency).put("dropped", d.rtDropped)
        .put("veh", d.vehicleStatus).put("alert", d.alert)
        .put("platform", d.platform)

    // With the moment its live time was given (Transit.departures() ages it). A file from before that was kept has a
    // live time of unknown age: its time stays, not as live.
    private fun departure(o: JSONObject, m: RefTable.Remap): Transit.Departure {
        val dated = o.has("given")
        val rt = o.optLong("rt")
        return Transit.Departure(
            tripId = m.trip(o.optLong("trip")), staticUtc = o.optLong("static"),
            rtUtc = if (dated) rt else 0L, statisticalUtc = if (!dated && rt > 0) rt else o.optLong("stat"),
            status = o.optInt("status"), certainty = o.optInt("cert"),
            traffic = o.optInt("traffic"), frequency = o.optBoolean("freq"),
            rtDropped = o.optBoolean("dropped"), vehicleStatus = o.optInt("veh"),
            alert = o.optInt("alert"), platform = o.optString("platform"), givenUtc = o.optLong("given"),
        )
    }

    private fun json(l: Transit.LineInfo): JSONObject = JSONObject()
        .put("group", l.groupId).put("number", l.number).put("agency", l.agencyId)
        .put("origin", l.origin).put("dest", l.destination).put("caption", l.caption).put("route", l.routeName)

    private fun line(o: JSONObject, m: RefTable.Remap) = Transit.LineInfo(
        o.optInt("group", -1), o.optString("number"), m.id(o.optInt("agency", -1)),
        o.optString("origin"), o.optString("dest"), o.optString("caption"), o.optString("route"),
    )

    private fun json(s: Transit.StopInfo): JSONObject {
        val o = JSONObject().put("id", s.id).put("name", s.name).put("code", s.code)
        if (s.lat.isFinite() && s.lon.isFinite()) o.put("lat", s.lat).put("lon", s.lon)
        return o
    }

    private fun stop(o: JSONObject, m: RefTable.Remap) = Transit.StopInfo(
        m.id(o.optInt("id")), o.optString("name"), o.optString("code"),
        o.optDouble("lat", Double.NaN), o.optDouble("lon", Double.NaN),
    )

    private fun coords(path: List<Pair<Double, Double>>): JSONArray =
        JSONArray().apply { path.forEach { (lat, lon) -> put(lat); put(lon) } }

    private fun points(a: JSONArray?): List<Pair<Double, Double>> {
        if (a == null) return emptyList()
        val out = ArrayList<Pair<Double, Double>>(a.length() / 2)
        var i = 0
        while (i + 1 < a.length()) { out.add(a.optDouble(i) to a.optDouble(i + 1)); i += 2 }
        return out
    }

    private fun <V> keyed(o: JSONObject?, m: RefTable.Remap, value: (JSONObject) -> V): Map<Int, V> {
        if (o == null) return emptyMap()
        val out = HashMap<Int, V>()
        for (k in o.keys()) out[m.id(k.toIntOrNull() ?: continue)] = value(o.getJSONObject(k))
        return out
    }

    private fun counts(o: JSONObject?, m: RefTable.Remap): Map<Int, Int> {
        if (o == null) return emptyMap()
        val out = HashMap<Int, Int>()
        for (k in o.keys()) out[m.id(k.toIntOrNull() ?: continue)] = o.optInt(k)
        return out
    }

    private fun paths(o: JSONObject?, m: RefTable.Remap): Map<Int, List<Pair<Double, Double>>> {
        if (o == null) return emptyMap()
        val out = HashMap<Int, List<Pair<Double, Double>>>()
        for (k in o.keys()) out[m.id(k.toIntOrNull() ?: continue)] = points(o.optJSONArray(k))
        return out
    }

    private fun ints(a: JSONArray?): List<Int> =
        (0 until (a?.length() ?: 0)).map { a!!.optInt(it) }

    private fun strings(a: JSONArray?): List<String> =
        (0 until (a?.length() ?: 0)).map { a!!.optString(it) }

    private fun objects(a: JSONArray?): List<JSONObject> =
        (0 until (a?.length() ?: 0)).mapNotNull { a!!.optJSONObject(it) }
}
