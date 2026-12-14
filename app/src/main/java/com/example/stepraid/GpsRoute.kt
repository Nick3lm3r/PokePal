package com.example.stepraid

import kotlin.math.*

data class GpsPoint(val lat: Double, val lon: Double) {
    init {
        require(lat.isFinite() && lat in -90.0..90.0 && lon.isFinite() && lon in -180.0..180.0) {
            "Invalid GPS coordinates"
        }
    }

    fun distanceTo(other: GpsPoint): Double {
        val a = Math.toRadians(lat)
        val b = Math.toRadians(other.lat)
        val h = sin((b - a) / 2).pow(2) +
            cos(a) * cos(b) * sin(Math.toRadians(other.lon - lon) / 2).pow(2)
        return 6_371_000.0 * 2 * asin(sqrt(h.coerceIn(0.0, 1.0)))
    }

    fun towards(other: GpsPoint, fraction: Double): GpsPoint {
        if (fraction <= 0) return this
        if (fraction >= 1) return other
        val a = Math.toRadians(lat)
        val b = Math.toRadians(other.lat)
        val delta = Math.toRadians(other.lon - lon)
        val bearing = atan2(sin(delta) * cos(b), cos(a) * sin(b) - sin(a) * cos(b) * cos(delta))
        val angle = distanceTo(other) / 6_371_000.0 * fraction
        val resultLat = asin((sin(a) * cos(angle) + cos(a) * sin(angle) * cos(bearing)).coerceIn(-1.0, 1.0))
        val resultLon = Math.toRadians(lon) +
            atan2(sin(bearing) * sin(angle) * cos(a), cos(angle) - sin(a) * sin(resultLat))
        return GpsPoint(Math.toDegrees(resultLat), (Math.toDegrees(resultLon) + 540) % 360 - 180)
    }
}

data class GpsSample(val point: GpsPoint, val ms: Long)

class GpsRoute(val samples: List<GpsSample>) {
    init {
        require(samples.size >= 2 && samples.first().ms == 0L) { "A walk needs at least two timed locations" }
        require(samples.zipWithNext().all { (a, b) -> b.ms > a.ms }) { "Walk timestamps must increase" }
    }

    val durationMs get() = samples.last().ms

    fun at(ms: Long): GpsPoint {
        if (ms <= 0) return samples.first().point
        if (ms >= durationMs) return samples.last().point
        val found = samples.binarySearchBy(ms) { it.ms }
        if (found >= 0) return samples[found].point
        val right = -found - 1
        val a = samples[right - 1]
        val b = samples[right]
        return a.point.towards(b.point, (ms - a.ms).toDouble() / (b.ms - a.ms))
    }

    companion object {
        const val WALK_MPS = 4.7 / 3.6

        fun trip(origin: GpsPoint, destination: GpsPoint, stayMs: Long): GpsRoute {
            require(stayMs >= 0) { "Stay duration must not be negative" }
            val points = mutableListOf(GpsSample(origin, 0))
            fun travel(to: GpsPoint) {
                val last = points.last()
                val duration = ceil(last.point.distanceTo(to) / WALK_MPS * 1000).toLong().coerceAtLeast(1)
                points += GpsSample(to, Math.addExact(last.ms, duration))
            }
            travel(destination)
            if (stayMs > 0) points += GpsSample(destination, Math.addExact(points.last().ms, stayMs))
            travel(origin)
            return GpsRoute(points)
        }

        fun replay(origin: GpsPoint, recorded: GpsRoute): GpsRoute {
            val first = recorded.samples.first().point
            val approach = ceil(origin.distanceTo(first) / WALK_MPS * 1000).toLong().coerceAtLeast(1)
            val points = mutableListOf(GpsSample(origin, 0))
            points += recorded.samples.map { it.copy(ms = Math.addExact(approach, it.ms)) }
            val end = points.last()
            val home = ceil(end.point.distanceTo(origin) / WALK_MPS * 1000).toLong().coerceAtLeast(1)
            points += GpsSample(origin, Math.addExact(end.ms, home))
            return GpsRoute(points)
        }
    }
}
