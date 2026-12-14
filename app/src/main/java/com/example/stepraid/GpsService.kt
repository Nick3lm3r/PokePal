package com.example.stepraid

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.AppOpsManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationManager
import android.location.provider.ProviderProperties
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlin.math.min

class GpsService : Service() {
    companion object {
        const val TRAVEL = "gps.travel"
        const val FLY = "gps.fly"
        const val ADJUST_FLY = "gps.fly.adjust"
        const val REPLAY = "gps.replay"
        const val RECORD = "gps.record"
        const val STOP = "gps.stop"
        private const val CHANNEL = "gps-session"
        private const val NOTIFICATION = 21
        @Volatile var active = false
            private set
        @Volatile var flying = false
            private set
        @Volatile var flyPoint: GpsPoint? = null
            private set
        private fun prefs(ctx: Context) = ctx.getSharedPreferences("gps-session", Context.MODE_PRIVATE)
        fun status(ctx: Context) = prefs(ctx).getString("status", "No GPS session yet").orEmpty()
        fun recordedWalkId(ctx: Context) = prefs(ctx).getLong("recordedWalkId", -1).takeIf { it >= 0 }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var running: Job? = null
    private var stopRequested = false
    private var recording = false
    private val ownedProviders = mutableListOf<String>()
    private var wakeLock: PowerManager.WakeLock? = null
    private val flyAdjustments = Channel<GpsPoint>(Channel.CONFLATED)

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "GPS test sessions", NotificationManager.IMPORTANCE_LOW)
        )
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            stopRequested = true
            if (!recording) running?.cancel()
            if (running == null) stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ADJUST_FLY) {
            try {
                check(flying && running?.isActive == true) { "Start Fly before adjusting its location" }
                val point = GpsPoint(intent.getDoubleExtra("lat", Double.NaN), intent.getDoubleExtra("lon", Double.NaN))
                flyAdjustments.trySend(point).getOrThrow()
            } catch (e: IllegalArgumentException) {
                android.util.Log.e("GpsService", "Invalid Fly adjustment", e)
                update("Fly adjustment failed: ${e.message}")
            } catch (e: IllegalStateException) {
                android.util.Log.e("GpsService", "Fly adjustment unavailable", e)
                update("Fly adjustment failed: ${e.message}")
            }
            if (running?.isActive != true) stopSelf()
            return START_NOT_STICKY
        }
        if (running?.isActive == true) {
            update("A GPS session is already running; stop it before starting another")
            return START_NOT_STICKY
        }
        if (intent == null || intent.action !in setOf(TRAVEL, FLY, REPLAY, RECORD)) {
            update("GPS session failed: unknown action")
            stopSelf()
            return START_NOT_STICKY
        }
        stopRequested = false
        prefs(this).edit().remove("recordedWalkId").apply()
        recording = intent.action == RECORD
        active = true
        running = scope.launch {
            try {
                check(Prefs.spoofingEnabled(this@GpsService)) { "Enable Spoofing in GPS settings first" }
                check(GpsLocation.permitted(this@GpsService)) { "Precise location permission is required" }
                ServiceCompat.startForeground(
                    this@GpsService, NOTIFICATION, notification("Preparing GPS session"),
                    if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0
                )
                wakeLock = getSystemService(PowerManager::class.java)
                    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PokePal:GpsSession").apply {
                        setReferenceCounted(false)
                        acquire(24 * 60 * 60 * 1000L)
                    }
                if (intent.action == RECORD) record(intent.getStringExtra("name").orEmpty())
                else simulate(intent)
            } catch (e: CancellationException) {
                update(if (stopRequested) "GPS session stopped; restoring device location"
                    else "GPS session interrupted; any recorded samples remain saved")
                throw e
            } catch (e: Exception) {
                android.util.Log.e("GpsService", "GPS session failed", e)
                update("GPS session failed: ${e.message ?: e.javaClass.simpleName}")
            } finally {
                flying = false
                flyPoint = null
                cleanProviders()
                wakeLock?.let { if (it.isHeld) it.release() }
                active = false
                ServiceCompat.stopForeground(this@GpsService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private suspend fun record(name: String) {
        val fixes = Channel<Location>(Channel.CONFLATED)
        val id = withContext(Dispatchers.IO) { GpsStore(this@GpsService).use { it.startWalk(name) } }
        prefs(this).edit().putLong("recordedWalkId", id).apply()
        var firstNanos: Long? = null
        var last: GpsSample? = null
        var count = 0
        val recordingStarted = SystemClock.elapsedRealtime()
        var lastFixReceived = SystemClock.elapsedRealtime()
        update("Recording \"$name\"; waiting for a real GPS fix")
        val stop = GpsLocation.listen(this, { fixes.trySend(it) }, { update("Recording: $it") })
        try {
            while (!stopRequested) {
                check(SystemClock.elapsedRealtime() - recordingStarted < 86_400_000L) {
                    "Recording reached the 24-hour limit; partial walk saved"
                }
                val fix = withTimeoutOrNull(1_000) { fixes.receive() }
                if (fix == null) {
                    if (SystemClock.elapsedRealtime() - lastFixReceived > 45_000) {
                        update("Recording has no fresh real fix; check GPS. Gaps remain in the saved timing.")
                    }
                    continue
                }
                lastFixReceived = SystemClock.elapsedRealtime()
                val base = firstNanos ?: fix.elapsedRealtimeNanos.also { firstNanos = it }
                val ms = (fix.elapsedRealtimeNanos - base) / 1_000_000
                if (last != null && ms <= checkNotNull(last).ms) continue
                val sample = GpsSample(GpsPoint(fix.latitude, fix.longitude), ms)
                withContext(Dispatchers.IO) { GpsStore(this@GpsService).use { it.addSample(id, sample) } }
                last = sample
                count++
                update("Recording \"$name\": $count real fixes. Stop to save; interruptions leave a partial walk.")
                check(count < 50_000) { "Recording reached 50,000 samples; partial walk saved" }
            }
            update("Saved \"$name\": $count samples. Replay requires at least two fixes.")
        } finally {
            stop()
            fixes.close()
        }
    }

    private suspend fun simulate(intent: Intent) {
        val rooted = Prefs.rootedGps(this)
        check(!rooted || Build.VERSION.SDK_INT == 36) {
            "The rooted GPS backend currently supports Android 16 / API 36 only"
        }
        requireMockAuthorization()
        val recorded = if (intent.action == REPLAY) withContext(Dispatchers.IO) {
            GpsStore(this@GpsService).use { it.route(intent.getLongExtra("walk", -1)) }
        } else null
        val destination = if (recorded == null) GpsPoint(
            intent.getDoubleExtra("lat", Double.NaN), intent.getDoubleExtra("lon", Double.NaN)
        ) else null
        val stayMs = intent.getLongExtra("stayMs", 0)
        if (intent.action == TRAVEL) require(stayMs in 0..86_400_000L) { "Stay duration must be between 0 and 1,440 minutes" }
        update("Waiting for a fresh real starting location (up to 45 seconds)")
        val origin = GpsLocation.fresh(this)
        if (stopRequested) {
            update("GPS session stopped before simulation")
            return
        }
        val route = when {
            recorded != null -> GpsRoute.replay(origin, recorded)
            intent.action == FLY -> null
            else -> GpsRoute.trip(origin, checkNotNull(destination), stayMs, roam = true)
        }
        if (route != null) require(route.durationMs <= 86_400_000L) { "Trip including the return must fit within 24 hours" }
        installProviders()
        GpsBackend(this, ownedProviders.toList(), rooted).use { backend ->
            update("Verifying ${if (rooted) "rooted" else "mock"} GPS backend at the real starting point")
            backend.verify(origin)
            val flags = if (rooted) "Root hook verified: isMock=false; data is still simulated."
                else "Android mock GPS: isMock=true."
            if (intent.action == FLY) {
                fly(checkNotNull(destination), backend, flags)
                return@use
            }
            checkNotNull(route)
            val started = SystemClock.elapsedRealtime()
            var previous = origin
            var previousElapsed = 0L
            while (!stopRequested) {
                val elapsed = min(SystemClock.elapsedRealtime() - started, route.durationMs)
                val point = route.at(elapsed)
                val speed = if (elapsed > previousElapsed) previous.distanceTo(point) * 1000 / (elapsed - previousElapsed) else 0.0
                backend.emit(point, speed)
                if (elapsed == route.durationMs) break
                if (elapsed / 5_000 != previousElapsed / 5_000 || elapsed == 0L) {
                    update("Simulated GPS active: ${elapsed / 1000}s / ${route.durationMs / 1000}s (includes return). $flags")
                }
                previous = point
                previousElapsed = elapsed
                delay(min(1_000L, route.durationMs - elapsed))
            }
        }
        update(if (stopRequested) "Simulation stopped; restoring device location" else "Returned to start; restoring device location")
    }

    private suspend fun fly(destination: GpsPoint, backend: GpsBackend, flags: String) {
        val flight = GpsFlight(destination)
        val started = SystemClock.elapsedRealtime()
        var previous = destination
        var previousElapsed = 0L
        var renewedAt = 0L
        backend.emit(destination, 0.0)
        flyPoint = destination
        flying = true
        update("Fly active: roaming within 2 metres until Stop. Select another map point to walk there. $flags")
        while (!stopRequested) {
            delay(1_000)
            val elapsed = SystemClock.elapsedRealtime() - started
            val adjustment = flyAdjustments.tryReceive().getOrNull()
            if (adjustment != null) flight.walkTo(adjustment, elapsed)
            val point = flight.at(elapsed)
            val speed = previous.distanceTo(point) * 1000 / (elapsed - previousElapsed)
            backend.emit(point, speed)
            flyPoint = point
            if (adjustment != null || elapsed / 5_000 != previousElapsed / 5_000) {
                val movement = if (flight.walking) "walking to selected waypoint at 4.7 km/h"
                    else "roaming within 2 metres"
                update("Fly active: $movement until Stop. You can select another map point at any time. $flags")
            }
            if (elapsed - renewedAt >= 3_600_000) {
                checkNotNull(wakeLock).acquire(24 * 60 * 60 * 1000L)
                renewedAt = elapsed
            }
            previous = point
            previousElapsed = elapsed
        }
    }

    @Suppress("DEPRECATION")
    private fun installProviders() {
        requireMockAuthorization()
        val manager = getSystemService(LocationManager::class.java)
        for (provider in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
            if (Build.VERSION.SDK_INT >= 31) {
                manager.addTestProvider(provider, ProviderProperties.Builder()
                    .setHasSpeedSupport(true).setHasBearingSupport(true)
                    .setPowerUsage(ProviderProperties.POWER_USAGE_LOW)
                    .setAccuracy(ProviderProperties.ACCURACY_FINE).build())
            } else {
                manager.addTestProvider(provider, false, false, false, false, false, true, true,
                    ProviderProperties.POWER_USAGE_LOW, ProviderProperties.ACCURACY_FINE)
            }
            ownedProviders += provider
            manager.setTestProviderEnabled(provider, true)
        }
    }

    @Suppress("DEPRECATION")
    private fun requireMockAuthorization() {
        check(getSystemService(AppOpsManager::class.java).checkOpNoThrow(
            AppOpsManager.OPSTR_MOCK_LOCATION, android.os.Process.myUid(), packageName
        ) == AppOpsManager.MODE_ALLOWED) {
            "Select Poke Pal as the mock location app in Developer options"
        }
    }

    private fun cleanProviders() {
        val manager = getSystemService(LocationManager::class.java)
        ownedProviders.toList().forEach {
            try {
                manager.removeTestProvider(it)
                ownedProviders.remove(it)
            } catch (e: Exception) {
                android.util.Log.e("GpsService", "Could not remove test provider $it", e)
                update("Could not restore $it: ${e.message}. Disable Poke Pal as the mock location app.")
            }
        }
    }

    private fun update(message: String) {
        prefs(this).edit().putString("status", message).apply()
        if (active) getSystemService(NotificationManager::class.java).notify(NOTIFICATION, notification(message))
    }

    private fun notification(message: String) = NotificationCompat.Builder(this, CHANNEL)
        .setSmallIcon(R.drawable.ic_launcher_foreground)
        .setContentTitle("Poke Pal GPS test")
        .setContentText(message)
        .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
        .setOngoing(true)
        .addAction(0, "Stop / save recording", PendingIntent.getService(
            this, 0, Intent(this, GpsService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE
        ))
        .build()

    override fun onDestroy() {
        scope.cancel()
        flyAdjustments.close()
        cleanProviders()
        active = false
        flying = false
        flyPoint = null
        super.onDestroy()
    }
}
