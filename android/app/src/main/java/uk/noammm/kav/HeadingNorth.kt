package uk.noammm.kav

import kotlin.math.exp

// North for the rotation sensor's heading. Kav is often the only app listening to that sensor, and some phones start it
// again, after Kav was in the background, from the north it had then: turns are right but north isn't, until the phone
// corrects it by itself (Noam, 15 Dec 2026: the arrow faced the way he had faced before leaving Kav). The accelerometer
// and magnetometer give north with no memory, if noisily, so the heading is the rotation sensor's with its north pulled
// to theirs: at once and then quickly just after Kav starts listening, slowly after that.
internal class HeadingNorth(private val startMs: Long) {
    private var rotation: Float? = null
    private var offset: Double? = null
    private var lastMs = 0L

    val ready get() = offset != null

    fun rotation(heading: Float) { rotation = heading }

    // The accelerometer and magnetometer's heading at atMs, taken only while the phone is steady and the field is the
    // earth's (steadyField).
    fun magnetic(heading: Float, atMs: Long) {
        val r = rotation ?: return
        val seen = turn(heading - r)
        val was = offset
        if (was == null) { offset = seen; lastMs = atMs; return }
        val dt = ((atMs - lastMs).coerceAtLeast(0)) / 1000.0
        lastMs = atMs
        val tau = if (atMs - startMs < FAST_MS) FAST_TAU_S else SLOW_TAU_S
        offset = turn(was + turn(seen - was) * (1 - exp(-dt / tau)))
    }

    fun heading(rotationHeading: Float): Float = (((rotationHeading + (offset ?: 0.0)) % 360 + 360) % 360).toFloat()

    companion object {
        const val FAST_MS = 3_000L
        const val FAST_TAU_S = 0.4
        const val SLOW_TAU_S = 10.0

        // The earth's field is 25 to 65 microtesla; a phone shaken in a hand or a bus braking isn't steady.
        fun steadyField(field: Double, gravity: Double) = field in 25.0..65.0 && gravity in 8.3..11.3

        // An angle as the shorter turn, -180 to 180.
        fun turn(degrees: Double): Double = ((degrees % 360 + 540) % 360) - 180
        fun turn(degrees: Float): Double = turn(degrees.toDouble())
    }
}
