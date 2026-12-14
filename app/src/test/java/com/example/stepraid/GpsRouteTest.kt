package com.example.stepraid

import org.junit.Assert.*
import org.junit.Test

class GpsRouteTest {
    @Test
    fun waypointTripStartsAtOriginHoldsAndReturnsAtWalkingSpeed() {
        val origin = GpsPoint(0.0, 0.0)
        val target = GpsPoint(0.001, 0.0)
        val route = GpsRoute.trip(origin, target, 60_000)
        val arrival = route.samples[1].ms
        assertEquals(origin, route.at(0))
        assertEquals(target, route.at(arrival + 30_000))
        assertEquals(origin, route.at(route.durationMs))
        assertEquals(GpsRoute.WALK_MPS, origin.distanceTo(target) / (arrival / 1000.0), 0.001)
        assertEquals(arrival * 2 + 60_000, route.durationMs)
    }

    @Test
    fun replayApproachesRecordedStartPreservesStopsAndReturns() {
        val origin = GpsPoint(0.0, 0.0)
        val start = GpsPoint(0.001, 0.0)
        val finish = GpsPoint(0.002, 0.0)
        val recorded = GpsRoute(listOf(GpsSample(start, 0), GpsSample(start, 20_000), GpsSample(finish, 30_000)))
        val route = GpsRoute.replay(origin, recorded)
        val approach = route.samples[1].ms
        assertEquals(origin, route.at(0))
        assertEquals(start, route.at(approach + 10_000))
        assertEquals(20_000L, route.samples[2].ms - approach)
        assertEquals(finish, route.at(approach + 30_000))
        assertEquals(origin, route.at(route.durationMs))
    }

    @Test
    fun interpolationCrossesDateLineWithoutCirclingTheWorld() {
        val midpoint = GpsPoint(0.0, 179.0).towards(GpsPoint(0.0, -179.0), 0.5)
        assertEquals(180.0, kotlin.math.abs(midpoint.lon), 0.001)
        assertEquals(0.0, midpoint.lat, 0.001)
    }

    @Test(expected = IllegalArgumentException::class)
    fun duplicateRecordingTimesAreRejected() {
        GpsRoute(listOf(GpsSample(GpsPoint(0.0, 0.0), 0), GpsSample(GpsPoint(0.0, 0.0), 0)))
    }

    @Test
    fun sameLocationTripStillHasAValidHoldAndReturn() {
        val origin = GpsPoint(5.0, 6.0)
        val route = GpsRoute.trip(origin, origin, 1000)
        assertEquals(origin, route.at(500))
        assertEquals(origin, route.at(route.durationMs))
    }

    @Test
    fun timedRoamingStaysWithinTwoMetresAtWalkingSpeedAndReturnsOnTime() {
        for (center in listOf(GpsPoint(37.4, -122.0), GpsPoint(0.0, 179.999999), GpsPoint(89.99999, 0.0))) {
            val origin = center.offset(10.0, Math.PI)
            val route = GpsRoute.trip(origin, center, 60_000, roam = true)
            val arrival = GpsRoute.walk(origin, center).durationMs
            val distances = (arrival..arrival + 60_000 step 50).map { center.distanceTo(route.at(it)) }
            assertTrue(distances.all { it <= 2.0001 })
            assertTrue(distances.max() > 1.99)
            for ((a, b) in route.samples.zipWithNext()) {
                assertTrue(a.point.distanceTo(b.point) * 1000 / (b.ms - a.ms) <= GpsRoute.WALK_MPS + 0.001)
            }
            assertEquals(center, route.at(arrival + 60_000))
            assertEquals(arrival * 2 + 60_000, route.durationMs)
            assertEquals(origin, route.at(route.durationMs))
        }
    }

    @Test
    fun roamingHandlesZeroAndShortStaysWithoutOvershootingTheirDeadline() {
        val center = GpsPoint(5.0, 6.0)
        for (stay in listOf(0L, 1L, 2L, 100L, 3_063L, 3_064L)) {
            val route = GpsRoute.trip(center, center, stay, roam = true)
            assertEquals(stay + 2, route.durationMs)
            assertEquals(center, route.at(stay + 1))
            assertTrue(route.samples.all { center.distanceTo(it.point) <= 2.00001 })
            for ((a, b) in route.samples.zipWithNext()) {
                assertTrue(a.point.distanceTo(b.point) * 1000 / (b.ms - a.ms) <= GpsRoute.WALK_MPS + 0.001)
            }
        }
    }

    @Test
    fun flyStartsAtDestinationAndKeepsRoamingForMultipleWeeks() {
        val destination = GpsPoint(37.4, -122.0)
        val flight = GpsFlight(destination)
        assertEquals(destination, flight.at(0))
        assertTrue(destination.distanceTo(flight.at(1_000)) > 1.0)
        val eightWeeks = 8 * 7 * 24 * 60 * 60 * 1000L
        assertTrue(destination.distanceTo(flight.at(eightWeeks + 1_234)) <= 2.00001)
        assertFalse(flight.walking)
    }

    @Test
    fun flyCanWalkToAnotherWaypointAfterArrivalAndBeRedirectedWhileMoving() {
        val origin = GpsPoint(0.0, 179.999999)
        val first = origin.offset(20.0, Math.PI / 2)
        val second = first.offset(20.0, 0.0)
        val third = second.offset(20.0, Math.PI)
        val flight = GpsFlight(origin)
        val start = flight.at(1_000)
        flight.walkTo(first, 1_000)
        assertEquals(start, flight.at(1_000))
        val arrival = 1_000 + GpsRoute.walk(start, first).durationMs
        assertEquals(GpsRoute.WALK_MPS, start.distanceTo(flight.at(2_000)), 0.001)
        assertEquals(first, flight.at(arrival))
        assertFalse(flight.walking)
        assertTrue(first.distanceTo(flight.at(arrival + 1_000)) <= 2.00001)

        val restart = flight.at(arrival + 2_000)
        flight.walkTo(second, arrival + 2_000)
        assertEquals(restart, flight.at(arrival + 2_000))
        val moving = flight.at(arrival + 3_000)
        assertEquals(GpsRoute.WALK_MPS, restart.distanceTo(moving), 0.001)
        flight.walkTo(third, arrival + 3_000)
        assertEquals(moving, flight.at(arrival + 3_000))
        assertEquals(GpsRoute.WALK_MPS, moving.distanceTo(flight.at(arrival + 4_000)), 0.001)
        val finalArrival = arrival + 3_000 + GpsRoute.walk(moving, third).durationMs
        assertEquals(third, flight.at(finalArrival))
        assertTrue(third.distanceTo(flight.at(finalArrival + 1_000)) <= 2.00001)
        assertFalse(flight.walking)
    }
}
