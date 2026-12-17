package uk.noammm.kav.ui

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.pow

// Allow highway speed and a little error in the two fixes. Use the length around a bend, not the chord.
internal fun possibleBusMove(seconds: Long, distance: Double) =
    seconds > 0 && distance <= 32 * seconds + 30

internal data class BusFix(val at: Long, val point: Pair<Double, Double>, val speed: Int, val bearing: Int)
internal class BusCall(val point: Pair<Double, Double>, val seconds: Int)

// Measured once per trip, off the drawing thread. Only a binary search and interpolation remain per frame.
internal class BusRoad(val path: List<Pair<Double, Double>>, calls: List<BusCall>, profile: BusProfile? = null) {
    private val at = DoubleArray(path.size)
    private val east = 111320 * cos(Math.toRadians(path.first().first))
    private val stops: List<Pair<Double, Int>>

    init {
        for (i in 1 until path.size) {
            val a = path[i - 1]; val b = path[i]
            at[i] = at[i - 1] + hypot((b.second - a.second) * east, (b.first - a.first) * 110574)
        }
        var last = -1.0
        stops = calls.mapNotNull { call ->
            val m = locate(call.point, last, stop = true) ?: return@mapNotNull null
            last = m
            m to call.seconds
        }
    }

    // A profile learned on a road of another length (another variant of the route) doesn't fit this one.
    private val learned = profile?.takeIf { abs(it.cells - (at.last() / it.cell).toInt() - 1) <= 1 }
    private val paced = HashMap<Int, Pair<DoubleArray, DoubleArray>>()

    // Each cell's seconds and the time from the road's start to each cell, for a day kind and hour band: as learned
    // then, else on a weekday at that hour, else at the nearest hour (the same day kind first), else at the
    // timetable's pace between the stops either side.
    private fun paces(p: BusProfile, kind: Int, band: Int) = paced.getOrPut(kind * 8 + band) {
        val n = (at.last() / p.cell).toInt() + 1
        val t = DoubleArray(n) { Double.NaN }
        val order = listOf(kind to band, 0 to band) + (0 until 3).flatMap { k -> PROFILE_BANDS.indices.map { k to it } }
            .sortedWith(compareBy({ it.first != kind }, { abs(it.second - band) }, { it.first }, { it.second }))
        for ((k, b) in order) for (c in 0 until n) if (t[c].isNaN()) p.seconds(k, b, c).takeIf { it > 0 }?.let { t[c] = it }
        for (c in 0 until n) {
            if (t[c].isNaN()) {
                val m = (c + .5) * p.cell
                val i = stops.indexOfFirst { it.first > m }
                t[c] = p.cell / if (i > 0 && stops[i].second > stops[i - 1].second)
                    ((stops[i].first - stops[i - 1].first) / (stops[i].second - stops[i - 1].second)).coerceIn(2.0, 28.0)
                else 6.0
            }
            t[c] = maxOf(t[c], .5)
        }
        val tau = DoubleArray(n + 1)
        for (c in 0 until n) tau[c + 1] = tau[c] + t[c]
        t to tau
    }

    // With a learned profile: from the last report along the route's usual time on each stretch (its stops, lights and
    // traffic at this hour), a little faster or slower as this bus has been against it. Measured on reports held out
    // from learning, this beat the timetable's pace at every distance from the report, so it also covers buses
    // standing at a stop or a light, which the timetable's pace can't. Where the server also sent shares, that pace is
    // scaled by how far buses in this state at this place went by their next report: one long at a light or a timing stop
    // goes less far, one already rolling through goes further (stood: seconds it has stood at one spot).
    // The report before only tunes the pace a little (rate below), so the estimate starts from the first report; a pair
    // that can't be trusted (too far apart or too close in time, set out before the trip, either report off the road, the
    // bus gone back or further than a bus can) leaves it to this report alone instead of dropping it.
    private fun learnedEstimate(previous: BusFix?, fix: BusFix, first: Long, fresh: Int, p: BusProfile, stood: Long): BusGuess? {
        val m = locate(fix.point) ?: return null
        if (at.last() - m < 80) return null
        val dt = previous?.let { fix.at - it.at } ?: 0L
        val moved = previous?.takeIf { first > 0 && it.at >= first && dt in 4L until fresh.toLong() }
            ?.let { locate(it.point) }?.let { m - it }?.takeIf { it >= -30 && possibleBusMove(dt, maxOf(it, 0.0)) }
        // Only a bus heading back along the road is refused: on live buses, reports 65 to 120 degrees off the road's way
        // (bends, slow buses) were nearly all further along it at their next report.
        if (fix.speed >= 7 && fix.bearing in 0..359) {
            val a = point(m - 12); val b = point(m + 12)
            if (abs((fix.bearing - bearing(a.first, a.second, b.first, b.second) + 540) % 360 - 180) > 120) return null
        }
        val local = java.time.Instant.ofEpochSecond(fix.at).atZone(ISRAEL.toZoneId())
        val kind = when (local.dayOfWeek) { java.time.DayOfWeek.FRIDAY -> 1; java.time.DayOfWeek.SATURDAY -> 2; else -> 0 }
        val (t, tau) = paces(p, kind, PROFILE_BANDS.indexOfLast { it <= local.hour })
        fun timeAt(x: Double): Double {
            val c = (x / p.cell).toInt().coerceIn(0, t.size - 1)
            return tau[c] + (x - c * p.cell) / p.cell * t[c]
        }
        val start = timeAt(m)
        val rate = if (moved == null) 1.0 else ((start - timeAt(m - moved)) / dt).coerceIn(.5, 2.0).pow(.2)
        val share = busState(fix.speed, stood)?.let { p.share(it, (m / p.cell).toInt()) } ?: 1.0
        return LearnedEstimate(m, start, rate * share, t, tau, p.cell, at.last(), fix.at, fresh)
    }

    // Discard an ambiguous fix where the route passes the same place twice.
    fun locate(p: Pair<Double, Double>, after: Double = -1.0, stop: Boolean = false): Double? {
        var best = if (stop) 60.0 else 32.0
        var found = -1.0
        var other = Double.MAX_VALUE
        for (i in 1 until path.size) {
            if (at[i] <= after) continue
            val x = (path[i - 1].second - p.second) * east
            val y = (path[i - 1].first - p.first) * 110574
            val length = at[i] - at[i - 1]
            if (length <= 0 || abs(x) > length + best + 10 || abs(y) > length + best + 10) continue
            val dx = (path[i].second - path[i - 1].second) * east
            val dy = (path[i].first - path[i - 1].first) * 110574
            val t = (-(x * dx + y * dy) / (length * length)).coerceIn(0.0, 1.0)
            val m = at[i - 1] + length * t
            if (m <= after) continue
            val gap = hypot(x + dx * t, y + dy * t)
            if (found >= 0 && abs(m - found) > 75) other = minOf(other, maxOf(best, gap))
            if (gap < best) { best = gap; found = m }
        }
        return found.takeIf { it >= 0 && (stop || other > best + 10) }
    }

    fun point(m: Double): Pair<Double, Double> {
        val j = at.binarySearch(m)
        if (j >= 0) return path[j]
        val i = -j - 1
        if (i == 0) return path.first()
        if (i == path.size) return path.last()
        val t = (m - at[i - 1]) / (at[i] - at[i - 1])
        val a = path[i - 1]; val b = path[i]
        return (a.first + t * (b.first - a.first)) to (a.second + t * (b.second - a.second))
    }

    // previous: the bus's report before this one, null before a second one has come (only a learned profile goes
    // without it).
    fun estimate(previous: BusFix?, fix: BusFix, first: Long, fresh: Int, stood: Long = 0): BusGuess? {
        learned?.let { return learnedEstimate(previous, fix, first, fresh, it, stood) }
        if (previous == null) return null
        val dt = fix.at - previous.at
        if (first <= 0 || previous.at < first || dt !in 4L until fresh.toLong() || fix.speed !in 7..115) return null
        val m = locate(fix.point) ?: return null
        val moved = m - (locate(previous.point) ?: return null)
        if (m < 80 || at.last() - m < 80 || moved < 15 || !possibleBusMove(dt, moved)) return null
        val a = point(m - 12); val b = point(m + 12)
        val direction = bearing(a.first, a.second, b.first, b.second)
        if (fix.bearing !in 0..359 || abs((fix.bearing - direction + 540) % 360 - 180) > 65) return null
        val i = stops.indexOfFirst { it.first > m }
        if (i <= 0) return null
        val (start, depart) = stops[i - 1]
        val (end, arrive) = stops[i]
        if (arrive <= depart || end - m < 25 || m - start < 15) return null
        val pace = ((end - start) / (arrive - depart)).coerceIn(2.0, 28.0)
        val current = fix.speed / 3.6
        val recent = moved / dt
        val next = stops.getOrNull(i + 1)
        val beyond = if (next == null || next.second <= arrive) 0.0
            else ((next.first - end) / (next.second - arrive)).coerceIn(2.0, 28.0)
        return BusEstimate(m, end, next?.first ?: end, current, 0.25 * pace + 0.75 * recent,
            beyond, pace >= 10, at.last(), fix.at, fresh)
    }
}

internal interface BusGuess {
    fun distance(now: Long): Double?
}

// How far behind where a bus is drawn a new report's estimate may start for the bus to wait there instead of going back.
// Measured at live rhythm on Open Bus days: going back 50 m or more falls from 30% of new reports to 10%, for 2.6 m more
// error at the median and none at the 90th percentile; a bus waits on 39% of new reports, 13 s at the median, 40 s at
// the 90th percentile. Further behind than this, the drawn bus was well off and goes back.
internal const val WAIT_BACK_M = 150.0

// The new estimate, or, when it starts up to WAIT_BACK_M behind `drawn` (where the bus is drawn at `now`), the bus
// waiting there until the estimate passes it.
internal fun waitingFor(guess: BusGuess?, drawn: Double?, now: Long): BusGuess? {
    if (guess == null || drawn == null) return guess
    val m = guess.distance(now) ?: return guess
    return if (m < drawn && drawn - m <= WAIT_BACK_M) WaitingGuess(guess, drawn) else guess
}

private class WaitingGuess(private val guess: BusGuess, private val drawn: Double) : BusGuess {
    override fun distance(now: Long) = guess.distance(now)?.let { maxOf(it, drawn) }
}

internal class BusEstimate(
    val from: Double, private val stop: Double, private val limit: Double, private val current: Double,
    private val cruise: Double, private val beyond: Double, fast: Boolean, private val terminal: Double,
    val at: Long, private val fresh: Int,
) : BusGuess {
    // Speed lasts longer on a fast stretch. Between stops, ease toward the bus's recent pace and this trip's
    // scheduled pace. Allow one stop for boarding, then go no farther than the following stop.
    private val decay = if (fast) 35.0 else 12.0
    private val dwell = if (fast) 25 else 15

    override fun distance(now: Long): Double? {
        val age = (now - at * 1000) / 1000.0
        if (age < 0 || age >= fresh) return null
        val m = from + cruise * age + (current - cruise) * decay * (1 - exp(-age / decay))
        val after = ((m - stop) / cruise - dwell).coerceAtLeast(0.0)
        val position = if (m <= stop) m else minOf(stop + after * beyond, limit)
        return position.takeIf { it < terminal - 35 }
    }
}

// A route's learned pace from Kav's server: the seconds its buses take on each `cell` metres of its road, in quarter
// seconds (0: too few rides seen), for each day kind (Sunday to Thursday, Friday, Saturday) and each hour band
// (PROFILE_BANDS), kind by kind and band by band. With its shares (server/pace.py shares()): for each BUS_STATES state,
// the median over the route, then state by state and cell by cell, in 64ths (0: too few reports seen).
internal class BusProfile(val cell: Double, private val steps: ByteArray, private val shares: ByteArray? = null) {
    val cells = steps.size / (3 * PROFILE_BANDS.size)

    fun seconds(kind: Int, band: Int, c: Int): Double =
        if (c !in 0 until cells) 0.0 else (steps[(kind * PROFILE_BANDS.size + band) * cells + c].toInt() and 0xff) / 4.0

    // How much of the profile's time a bus in this state covers by its next report against what the estimate assumes, at
    // cell c: learned there, else over the route, else 1.
    fun share(state: Int, c: Int): Double {
        val s = shares?.takeIf { it.size == BUS_STATES * (cells + 1) } ?: return 1.0
        val here = s[BUS_STATES + state * cells + c.coerceIn(0, cells - 1)].toInt() and 0xff
        val b = if (here > 0) here else s[state].toInt() and 0xff
        return if (b > 0) b / 64.0 else 1.0
    }
}

// How a bus was going at a report (server/pace.py's state()): standing, standing 80 s or more at one spot, under 20 km/h,
// faster. Null without a speed.
internal const val BUS_STATES = 4

internal fun busState(speed: Int, stood: Long): Int? = when {
    speed !in 0..199 -> null
    speed == 0 -> if (stood >= 80) 1 else 0
    speed < 20 -> 2
    else -> 3
}

// The hours each band starts at, Israel time.
internal val PROFILE_BANDS = intArrayOf(0, 6, 10, 15, 19)

internal class LearnedEstimate(
    private val from: Double, private val start: Double, private val rate: Double, private val t: DoubleArray,
    private val tau: DoubleArray, private val cell: Double, private val terminal: Double, val at: Long, private val fresh: Int,
) : BusGuess {
    override fun distance(now: Long): Double? {
        val age = (now - at * 1000) / 1000.0
        if (age < 0 || age >= fresh) return null
        val x = start + age * rate
        val i = tau.binarySearch(x)
        val c = (if (i >= 0) i else -i - 2).coerceIn(0, t.size - 1)
        val m = maxOf(c * cell + (x - tau[c]) / t[c] * cell, from)
        return m.takeIf { it < terminal - 35 }
    }
}
