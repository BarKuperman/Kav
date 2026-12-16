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

    @Test fun rideOfSeveralLinesMatchesByAnyOfThem() {
        val other = a.copy(lineId = 9)
        val third = a.copy(lineId = 11)
        val kept = trip(a.copy(alternatives = listOf(a, other)), b)
        assertTrue(SavedTripDeparture.sameRoute(kept, trip(other.copy(alternatives = listOf(other, a)), b)))
        assertTrue(SavedTripDeparture.sameRoute(kept, trip(other, b)))
        assertFalse(SavedTripDeparture.sameRoute(kept, trip(third, b)))
        assertFalse(SavedTripDeparture.sameRoute(trip(a, b), trip(other, b)))
        assertFalse(SavedTripDeparture.sameRoute(kept, trip(other.copy(fromStop = 7), b)))
    }
}
