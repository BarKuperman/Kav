package uk.noammm.kav.ui

// Estimate from the walk's own path, not the straight-line distance to the stop. A street can
// take the rider farther from the stop for a while even while every step brings arrival closer.
internal class WalkDistance(private val shape: List<Pair<Double, Double>>) {
    private val length = pathLength(shape)
    private var lastAlong = 0.0
    private var lastFix: Fix? = null
    private var lastRemaining: Double? = null
    private var sharpAt = 0L

    fun remaining(fix: Fix): Double? {
        if (fix == lastFix) return lastRemaining
        if (fix.at < (lastFix?.at ?: Long.MIN_VALUE)) return null
        lastFix = fix
        // A rough fix soon after a sharp one: the distance stays, so the card doesn't go back to the plan's figures for
        // one fix and to this again on the next.
        if (fix.accuracy !in 0f..50f && lastRemaining != null && fix.at - sharpAt <= HOLD_S) return lastRemaining
        lastRemaining = null
        if (length < 1.0 || !length.isFinite() || fix.accuracy !in 0f..50f) return null
        val off = distanceToPath(fix.lat, fix.lon, shape)
        // Near the path, count the short link back to it. Far away, don't claim to know the
        // remaining walking route before the existing detour logic has found one.
        if (off > ON_WALK_M || !off.isFinite()) return null
        val along = alongNext(fix.lat to fix.lon, shape, lastAlong - 30.0, maxOf(15.0, fix.accuracy.toDouble()))
        lastAlong = along
        sharpAt = fix.at
        return ((length - along).coerceAtLeast(0.0) + off).also { lastRemaining = it }
    }
}

// How long a sharp fix's distance stays through rough fixes after it.
private const val HOLD_S = 30L
