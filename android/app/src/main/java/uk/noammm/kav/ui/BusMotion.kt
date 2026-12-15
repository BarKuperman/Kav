package uk.noammm.kav.ui

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot

// Allow highway speed and a little error in the two fixes. Use the length around a bend, not the chord.
internal fun possibleBusMove(seconds: Long, distance: Double) =
    seconds > 0 && distance <= 32 * seconds + 30

internal data class BusFix(val at: Long, val point: Pair<Double, Double>, val speed: Int, val bearing: Int)
internal class BusCall(val point: Pair<Double, Double>, val seconds: Int)

// Measured once per trip, off the drawing thread. Only a binary search and interpolation remain per frame.
internal class BusRoad(val path: List<Pair<Double, Double>>, calls: List<BusCall>) {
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

    fun estimate(previous: BusFix, fix: BusFix, first: Long, fresh: Int): BusEstimate? {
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

internal class BusEstimate(
    val from: Double, private val stop: Double, private val limit: Double, private val current: Double,
    private val cruise: Double, private val beyond: Double, fast: Boolean, private val terminal: Double,
    val at: Long, private val fresh: Int,
) {
    // Speed lasts longer on a fast stretch. Between stops, ease toward the bus's recent pace and this trip's
    // scheduled pace. Allow one stop for boarding, then go no farther than the following stop.
    private val decay = if (fast) 35.0 else 12.0
    private val dwell = if (fast) 25 else 15

    fun distance(now: Long): Double? {
        val age = (now - at * 1000) / 1000.0
        if (age < 0 || age >= fresh) return null
        val m = from + cruise * age + (current - cruise) * decay * (1 - exp(-age / decay))
        val after = ((m - stop) / cruise - dwell).coerceAtLeast(0.0)
        val position = if (m <= stop) m else minOf(stop + after * beyond, limit)
        return position.takeIf { it < terminal - 35 }
    }
}
