package uk.noammm.kav.data

import org.junit.Assert.*
import org.junit.Test

class SavedTripDepartureTest {
    private val a = Transit.Leg(Transit.LegKind.RIDE, lineId = 1, fromStop = 2, toStop = 3)
    private val b = Transit.Leg(Transit.LegKind.RIDE, lineId = 4, fromStop = 3, toStop = 5)
    private fun trip(vararg rides: Transit.Leg, provider: String = "") = Transit.Itinerary("trip", 0, rides.toList(), 0, 0, provider = provider)

    @Test fun sameRideSequenceOnly() {
        val kept = trip(a, b)
        assertTrue(SavedTripDeparture.sameRoute(kept, trip(a.copy(tripId = 23), b.copy(tripId = 87))))
        assertFalse(SavedTripDeparture.sameRoute(kept, trip(a)))
        assertFalse(SavedTripDeparture.sameRoute(kept, trip(b, a)))
        assertFalse(SavedTripDeparture.sameRoute(kept, trip(a, b.copy(fromStop = 7))))
        assertFalse(SavedTripDeparture.sameRoute(kept, trip(a, b, provider = "other")))
        val unknown = trip(a.copy(fromStop = -1), b)
        assertFalse(SavedTripDeparture.sameRoute(unknown, unknown))
    }
}
