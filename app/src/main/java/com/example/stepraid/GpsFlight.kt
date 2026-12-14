package com.example.stepraid

class GpsFlight(destination: GpsPoint) {
    private var center = destination
    private var segment = GpsRoute.roam(center, 60_000)
    private var segmentStartedMs = 0L
    var walking = false
        private set

    fun at(elapsedMs: Long): GpsPoint {
        require(elapsedMs >= segmentStartedMs) { "Flight time precedes the current movement" }
        if (elapsedMs - segmentStartedMs >= segment.durationMs) {
            segmentStartedMs += segment.durationMs
            segment = GpsRoute.roam(center, 60_000)
            segmentStartedMs += (elapsedMs - segmentStartedMs) / segment.durationMs * segment.durationMs
            walking = false
        }
        return segment.at(elapsedMs - segmentStartedMs)
    }

    fun walkTo(destination: GpsPoint, elapsedMs: Long) {
        val current = at(elapsedMs)
        center = destination
        segment = GpsRoute.walk(current, destination)
        segmentStartedMs = elapsedMs
        walking = true
    }
}
