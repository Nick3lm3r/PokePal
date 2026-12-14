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
}
