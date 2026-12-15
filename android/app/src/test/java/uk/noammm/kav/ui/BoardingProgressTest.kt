package uk.noammm.kav.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import uk.noammm.kav.data.KavLive
import uk.noammm.kav.data.Transit

class BoardingProgressTest {
    private val now = 10_000L
    private val shape = listOf(32.0 to 34.0, 32.02 to 34.0)
    private val ride = Transit.Leg(kind = Transit.LegKind.RIDE, lineId = 2_000_000_471, tripId = 10,
        dep = now + 250, arr = now + 3600, fromStop = 1, toStop = 5, shape = shape)
    private val steps = listOf(Step.Wait(ride, null, 0, shape), Step.Ride(ride, null, 0, shape),
        Step.Arrive("end", ride.arr, shape))
    private val mid = Fix(32.005, 34.0, now, accuracy = 6f)
    private val end = mid.copy(lat = 32.01955) // Roughly 50 m before the end of the ride.
    private val vehicle = "471_9900_1234567"
    private val arrival = Transit.Arrival(1, ride.lineId, 10, ride.dep, ride.dep, 0, 0, 1, 0, false, false,
        false, vehicleId = vehicle)

    private fun reported(at: Fix) = KavLive.tripPosition(arrival,
        mapOf(vehicle to KavLive.Spot(at.lat, at.lon, now)), now)

    private fun resolved(spot: Transit.Arrival, ordinary: Transit.Arrival = arrival) = Transit.Resolved(
        live = mapOf(ordinary.key to ordinary), boarding = mapOf(spot.key to spot))

    private fun move(current: Int, fix: Fix, r: Transit.Resolved, route: List<Step> = steps) =
        journeyProgress(route, current, r, emptyMap(), now, fix, true)

    @Test fun supplementaryPositionDoesNotAdvanceWaitingStraightToArrival() {
        val spot = reported(end)
        assertEquals(0, move(0, end, resolved(spot)))
        assertEquals(2, move(1, end, resolved(spot))) // An already-active ride can finish.
        assertEquals(2, move(0, end, resolved(spot, ordinary = spot))) // Original live feed behavior is unchanged.
    }

    @Test fun supplementaryPositionAppliesOnlyToCurrentWait() {
        val spot = reported(mid)
        assertEquals(1, move(0, mid, resolved(spot)))
        assertEquals(1, move(0, mid, resolved(spot), route = listOf(Step.Start("start", now, shape)) + steps))
        assertEquals(0, move(0, mid, resolved(spot.movedTo(mid.lat, mid.lon, now - 91))))
        assertFalse(resolved(spot).live.getValue(spot.key).hasLocation)
    }

    @Test fun supplementaryPositionDoesNotSkipUnfinishedRideOrResetRestoredStep() {
        val prev = ride.copy(lineId = 2_000_000_472, tripId = 12, dep = now - 600)
        val transfer = listOf(Step.Ride(prev, null, 0, shape), Step.Wait(ride, null, 1, shape, prev),
            Step.Ride(ride, null, 1, shape), Step.Arrive("end", ride.arr, shape))
        val r = resolved(reported(mid))
        assertEquals(0, move(0, mid, r, transfer))
        assertEquals(2, move(1, mid, r, transfer))
        assertEquals(2, move(2, mid, r))
    }
}
