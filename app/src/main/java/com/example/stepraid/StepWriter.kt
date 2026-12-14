package com.example.stepraid

import android.content.Context
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.StepsRecord
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.ceil
import kotlin.math.roundToLong

object StepWriter {
    val PERMISSIONS = setOf(
        HealthPermission.getWritePermission(StepsRecord::class),
        HealthPermission.getWritePermission(DistanceRecord::class)
    )
    /** Slower than this is a believable walk; the one-time writer stretches its duration to stay under it. */
    private const val MAX_CADENCE = 150.0 // steps per minute

    /** Writes a steps record and a matching distance record. Returns an error message or null. */
    private suspend fun write(ctx: Context, start: Instant, end: Instant, steps: Long, id: String): String? {
        if (steps < 1) return null
        val reading = WatchWriter.Reading(
            id, start, end, steps, steps * Prefs.strideM(ctx).toDouble(), end.toEpochMilli()
        )
        WatchWriter.write(ctx, simulatedWatch, reading, clientRecordIdPrefix = "")
        Prefs.setLastStepWrite(ctx, LocalDateTime.now().format(DateTimeFormatter.ofPattern("MMM d HH:mm")))
        logReading(ctx, reading)
        return null
    }

    private val simulatedWatch = WatchWriter.WatchInfo("Poke Pal", "SIMULATED watch")

    /** Daily mode: one record from midnight to now. Same id per day, so re-running replaces it. */
    suspend fun writeToday(ctx: Context): String? {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val start = today.atStartOfDay(zone).toInstant()
        var end = Instant.now()
        if (!end.isAfter(start.plusSeconds(60))) end = start.plusSeconds(60)
        return write(ctx, start, end, Prefs.steps(ctx), "stepraid-$today")
    }

    /**
     * Spread mode: called every few minutes. Writes the share of the daily total that matches the time
     * elapsed since the last write, inside the daily window (default 08:00 to 22:00).
     * A run after the window closes writes whatever remains up to the window end.
     */
    suspend fun writeSpread(ctx: Context): String? {
        Prefs.pendingWatchReading(ctx)?.let {
            writeSimulatedWatch(ctx, it)
            return null
        }
        val zone = ZoneId.systemDefault()
        val day = LocalDate.now(zone).atStartOfDay(zone)
        val ws = day.plusMinutes(Prefs.windowStart(ctx).toLong()).toInstant()
        val we = day.plusMinutes(Prefs.windowEnd(ctx).toLong()).toInstant()
        if (!we.isAfter(ws)) return "Window end must be after window start"

        val now = Instant.now()
        if (!now.isAfter(ws)) return null
        val effNow = if (now.isBefore(we)) now else we
        var last = Instant.ofEpochMilli(Prefs.lastSpreadEnd(ctx))
        if (last.isBefore(ws)) last = ws
        if (!effNow.isAfter(last.plusSeconds(60))) return null

        val share = Duration.between(last, effNow).seconds.toDouble() / Duration.between(ws, we).seconds
        val steps = (Prefs.steps(ctx) * share).roundToLong()
        if (steps > 0) {
            val r = WatchWriter.Reading(
                "simulation-${last.toEpochMilli()}-${effNow.toEpochMilli()}",
                last, effNow, steps, steps * Prefs.strideM(ctx).toDouble()
            )
            Prefs.setPendingWatchReading(ctx, r)
            writeSimulatedWatch(ctx, checkNotNull(Prefs.pendingWatchReading(ctx)))
            return null
        }
        Prefs.setLastSpreadEnd(ctx, effNow.toEpochMilli())
        return null
    }

    private suspend fun writeSimulatedWatch(ctx: Context, r: WatchWriter.Reading) {
        WatchWriter.write(ctx, simulatedWatch, r)
        Prefs.completeWatchReading(ctx, r)
        Prefs.setLastStepWrite(ctx, LocalDateTime.now().format(DateTimeFormatter.ofPattern("MMM d HH:mm")))
        logReading(ctx, r)
    }

    private fun logReading(ctx: Context, r: WatchWriter.Reading) {
        WatchTrialLog.record(ctx, "WRITE id=${r.readingId} start=${r.start} end=${r.end} steps=${r.steps} distance_m=${r.distanceM}")
    }

    /** One-time: [steps] spread over the last [minutes] minutes (stretched if that would be too fast a pace). */
    suspend fun writeOnce(ctx: Context, steps: Long, minutes: Long?): String? {
        val minMinutes = ceil(steps / MAX_CADENCE).toLong().coerceAtLeast(1)
        val m = (minutes ?: (steps / 100).coerceAtLeast(1)).coerceAtLeast(minMinutes)
        val end = Instant.now()
        return write(ctx, end.minus(Duration.ofMinutes(m)), end, steps, "stepraid-once-${end.toEpochMilli()}")
    }
}
