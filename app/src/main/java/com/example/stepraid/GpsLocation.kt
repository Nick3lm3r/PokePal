package com.example.stepraid

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.location.LocationCompat
import com.example.stepraid.gps.GpsProtocol
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

object GpsLocation {
    fun permitted(ctx: Context) = ContextCompat.checkSelfPermission(
        ctx, Manifest.permission.ACCESS_FINE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    fun listen(ctx: Context, onFix: (Location) -> Unit, onProblem: (String) -> Unit): () -> Unit {
        check(permitted(ctx)) { "Precise location permission is required" }
        val manager = ctx.getSystemService(LocationManager::class.java)
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                val age = SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos
                when {
                    location.extras?.getBoolean(GpsProtocol.SIMULATED) == true ->
                        onProblem("Ignoring Poke Pal simulated location; waiting for a real fix")
                    LocationCompat.isMock(location) -> onProblem("Ignoring mock location; waiting for a real GPS fix")
                    age < 0 || age > 30_000_000_000L -> onProblem("Ignoring stale location; waiting for a fresh fix")
                    !location.hasAccuracy() || !location.accuracy.isFinite() || location.accuracy > 100 ->
                        onProblem("Waiting for location accuracy within 100 meters")
                    else -> onFix(Location(location))
                }
            }
            override fun onProviderDisabled(provider: String) {
                onProblem("$provider is disabled; enable device location")
            }
            override fun onProviderEnabled(provider: String) {}
            @Deprecated("Legacy Android callback")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        }
        try {
            val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
                .filter { manager.allProviders.contains(it) && manager.isProviderEnabled(it) }
            check(providers.isNotEmpty()) { "Enable GPS/device location first" }
            providers.forEach { manager.requestLocationUpdates(it, 5_000L, 0f, listener, Looper.getMainLooper()) }
        } catch (e: Exception) {
            manager.removeUpdates(listener)
            throw e
        }
        return { manager.removeUpdates(listener) }
    }

    suspend fun fresh(ctx: Context): GpsPoint = withContext(Dispatchers.Main.immediate) {
        val result = CompletableDeferred<GpsPoint>()
        var problem = "No fresh real location received; enable GPS and try outdoors"
        val stop = listen(ctx, { result.complete(GpsPoint(it.latitude, it.longitude)) }, { problem = it })
        try {
            withTimeout(45_000) { result.await() }
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            error("Could not establish the real starting location: $problem")
        } finally {
            stop()
        }
    }
}
