package uk.noammm.kav.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WalkDistanceTest {
    private fun at(p: Pair<Double, Double>, time: Long = 100, accuracy: Float = 5f) =
        Fix(p.first, p.second, time, accuracy = accuracy)

    @Test fun countsDownAlongTheStreetEvenWhileWalkingAwayFromTheStop() {
        val start = 32.0 to 34.0
        val corner = 32.0 to 34.002
        val stop = 32.001 to 34.0
        val shape = listOf(start, corner, stop)
        val distance = WalkDistance(shape)
        assertTrue(at(corner).distanceTo(stop) > at(start).distanceTo(stop))
        assertEquals(pathLength(shape), distance.remaining(at(start))!!, 0.01)
        assertEquals(pathLength(shape.drop(1)), distance.remaining(at(corner, 101))!!, 0.01)
        assertEquals(0.0, distance.remaining(at(stop, 102))!!, 0.01)
    }

    @Test fun doesNotJumpToTheNearbyReturnLeg() {
        val shape = listOf(32.0 to 34.0, 32.002 to 34.0, 32.002 to 34.0001, 32.0 to 34.0001)
        val distance = WalkDistance(shape)
        val firstPass = at(32.0003 to 34.00009)
        assertTrue(distance.remaining(firstPass)!! > 350)
        distance.remaining(at(shape[1], 110))
        val returnPass = at(32.0010 to 34.0001, 120)
        assertEquals(111.2, distance.remaining(returnPass)!!, 1.0)
    }

    @Test fun handlesBacktrackingNearTheRoute() {
        val start = 32.0 to 34.0
        val shape = listOf(start, 32.002 to 34.0)
        val distance = WalkDistance(shape)
        val outbound = distance.remaining(at(32.0014 to 34.0))!!
        val backtracked = distance.remaining(at(32.0007 to 34.0, 110))!!
        assertTrue(backtracked > outbound + 75)
    }

    @Test fun addsTheShortDistanceBackToThePathButDoesNotGuessFarAway() {
        val shape = listOf(32.0 to 34.0, 32.001 to 34.0)
        val distance = WalkDistance(shape)
        val point = 32.0005 to 34.0002
        val projected = 32.0005 to 34.0
        assertEquals(at(point).distanceTo(projected) + at(projected).distanceTo(shape.last()), distance.remaining(at(point))!!, 0.3)
        assertNull(distance.remaining(at(32.0005 to 34.001, 110)))
        assertEquals(0.0, distance.remaining(at(shape.last(), 120))!!, 0.01)
    }

    @Test fun aRoughFixSoonAfterASharpOneKeepsItsDistance() {
        val shape = listOf(32.0 to 34.0, 32.002 to 34.0)
        val distance = WalkDistance(shape)
        val sharp = distance.remaining(at(32.0005 to 34.0, 100))!!
        // One rough fix: the card keeps the distance it showed, not the plan's figures.
        assertEquals(sharp, distance.remaining(at(32.0006 to 34.0, 105, accuracy = 80f))!!, 0.01)
        // The next sharp one counts on from where the rider is.
        assertTrue(distance.remaining(at(32.0010 to 34.0, 110))!! < sharp - 40)
        // Only rough fixes for a while: nothing is known any more.
        assertNull(distance.remaining(at(32.0012 to 34.0, 141, accuracy = 80f)))
    }

    @Test fun rejectsInaccurateOrOutOfOrderFixesAndMissingGeometry() {
        val shape = listOf(32.0 to 34.0, 32.001 to 34.0)
        val distance = WalkDistance(shape)
        assertNull(distance.remaining(at(shape.first(), accuracy = 75f)))
        val end = at(shape.last(), 110)
        assertEquals(0.0, distance.remaining(end)!!, 0.01)
        assertNull(distance.remaining(at(shape.first(), 105)))
        assertEquals(0.0, distance.remaining(end)!!, 0.01)
        assertNull(WalkDistance(emptyList()).remaining(end))
        assertNull(WalkDistance(listOf(shape.first(), shape.first())).remaining(at(shape.first())))
    }
}
