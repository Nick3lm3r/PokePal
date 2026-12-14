package com.example.stepraid

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import androidx.core.location.LocationCompat
import androidx.core.location.LocationListenerCompat
import com.example.stepraid.gps.GpsProtocol
import java.io.Closeable
import java.util.UUID
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

internal class GpsBackend(
    ctx: Context,
    private val providers: List<String>,
    private val rooted: Boolean
) : Closeable {
    private val manager = ctx.getSystemService(LocationManager::class.java)
    private val session = UUID.randomUUID().toString()
    private val responses = Channel<String>(Channel.BUFFERED)
    private var failure: String? = null
    private var observing = false
    private val listener = object : LocationListenerCompat {
        override fun onLocationChanged(location: Location) {
            if (!observing || location.extras?.getString(GpsProtocol.SESSION) != session) return
            if (!GpsProtocol.matchesMode(rooted, LocationCompat.isMock(location),
                    location.extras?.getBoolean(GpsProtocol.ACK) == true)) {
                failure = if (rooted)
                    "Root hook is inactive or incompatible. Enable the Poke Pal GPS root hook for System Framework on Android 16, then reboot. No mock-mode route was started."
                else "Standard GPS mode did not retain the mock flag. Disable other location-changing modules."
            }
            location.provider?.let { responses.trySend(it) }
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun verify(origin: GpsPoint) {
        observing = true
        providers.forEach { manager.requestLocationUpdates(it, 0L, 0f, listener, Looper.getMainLooper()) }
        val verified = mutableSetOf<String>()
        try {
            withTimeout(7_000) {
                while (!verified.containsAll(providers)) {
                    emit(origin, 0.0)
                    val provider = withTimeoutOrNull(500) { responses.receive() }
                    checkHealthy()
                    if (provider != null) verified += provider
                }
            }
        } catch (e: TimeoutCancellationException) {
            error("Could not verify ${if (rooted) "rooted" else "mock"} GPS delivery on every provider. Check the root hook, precise-location permission and device location settings.")
        }
    }

    fun emit(point: GpsPoint, speed: Double) {
        checkHealthy()
        providers.forEach { provider ->
            manager.setTestProviderLocation(provider, Location(provider).apply {
                latitude = point.lat
                longitude = point.lon
                accuracy = 5f
                time = System.currentTimeMillis()
                elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
                this.speed = speed.toFloat()
                extras = Bundle().apply {
                    putBoolean(GpsProtocol.SIMULATED, true)
                    putBoolean(GpsProtocol.ROOTED, rooted)
                    putInt(GpsProtocol.VERSION, GpsProtocol.CURRENT_VERSION)
                    putString(GpsProtocol.SESSION, session)
                    putBoolean(GpsProtocol.ACK, false)
                }
            })
        }
    }

    private fun checkHealthy() {
        check(failure == null) { checkNotNull(failure) }
    }

    override fun close() {
        observing = false
        manager.removeUpdates(listener)
        responses.close()
    }
}
