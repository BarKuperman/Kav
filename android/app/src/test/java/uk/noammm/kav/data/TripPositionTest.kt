package uk.noammm.kav.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class TripPositionTest {
    private val now = 10_000L
    private val candidate = "471_9900_1234567"
    private val fresh = KavLive.Spot(32.005, 34.0, now - 5)

    private fun arrival(key: String = candidate, line: Int = 2_000_000_471, status: Int = 0, vehicleStatus: Int = 0) = Transit.Arrival(
        stopId = 1, lineId = line, tripId = 10, staticUtc = now + 240, rtUtc = now + 240, statisticalUtc = 0,
        status = status, certainty = 1, traffic = 0, frequency = false, rtDropped = false, tracked = false,
        vehicleId = key, vehicleStatus = vehicleStatus,
    )

    @Test fun associatesOnlyExactVehicleAndKeepsItsDeparture() {
        val original = arrival()
        val pos = KavLive.tripPosition(original, mapOf(candidate to fresh), now)
        assertTrue(pos.hasLocation)
        assertEquals(fresh.at, pos.sampleUtc)
        assertEquals(original.key, pos.key)
        assertEquals(original.rtUtc, pos.rtUtc)
        assertSame(original, KavLive.tripPosition(original, mapOf("471_9910_2345678" to fresh), now))
    }

    @Test fun ignoresUnreliableOrUnmatchedPositions() {
        val old = KavLive.Spot(32.005, 34.0, now - 91)
        val future = KavLive.Spot(32.005, 34.0, now + 1)
        val bad = KavLive.Spot(0.0, 34.0, now)
        for (spot in listOf(old, future, bad)) {
            assertFalse(KavLive.tripPosition(arrival(), mapOf(candidate to spot), now).hasLocation)
        }
        for (entry in listOf(arrival(status = 3), arrival(vehicleStatus = 3), arrival(line = 2_000_000_472), arrival(key = "471_9900_"))) {
            assertFalse(KavLive.tripPosition(entry, mapOf(entry.vehicleId to fresh), now).hasLocation)
        }
    }
}
