package com.example.stepraid

import android.content.Context
import android.os.SystemClock
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.StepsRecord
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.ceil
import kotlin.math.roundToLong

internal const val MAX_ONCE_MINUTES = 720L

object StepWriter {
    val PERMISSIONS = setOf(
        HealthPermission.getWritePermission(StepsRecord::class),
        HealthPermission.getWritePermission(DistanceRecord::class)
    )
    /** Slower than this is a believable walk; the one-time writer stretches its duration to stay under it. */
    private const val MAX_CADENCE = 150.0 // steps per minute

    /** Writes a steps record and a matching distance record. Returns an error message or null. */
    private suspend fun write(
        ctx: Context, start: Instant, end: Instant, steps: Long, id: String, strideM: Float = Prefs.strideM(ctx)
    ): String? {
        if (steps < 1) return null
        val reading = WatchWriter.Reading(
            id, start, end, steps, steps * strideM.toDouble(), end.toEpochMilli()
        )
        WatchWriter.write(ctx, simulatedWatch, reading, clientRecordIdPrefix = "")
        Prefs.setLastStepWrite(ctx, LocalDateTime.now().format(DateTimeFormatter.ofPattern("MMM d HH:mm")))
        logReading(ctx, reading)
        return null
    }

    private val simulatedWatch = WatchWriter.WatchInfo("PokePal", "SIMULATED watch")

    /** Daily mode: one record from midnight to now. Same id per day, so re-running replaces it. */
    suspend fun writeToday(ctx: Context): String? {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val start = today.atStartOfDay(zone).toInstant()
        var end = Instant.now()
        if (!end.isAfter(start.plusSeconds(60))) end = start.plusSeconds(60)
        return write(ctx, start, end, Prefs.steps(ctx), "stepraid-$today")
    }

    /** Spread mode: start at the first run in the window, then write only elapsed intervals. */
    suspend fun writeSpread(ctx: Context): String? {
        Prefs.pendingWatchReading(ctx)?.let {
            writeSimulatedWatch(ctx, it)
            if (!it.end.isBefore(Instant.ofEpochMilli(Prefs.spreadRunStart(ctx)))) {
                Prefs.activeRuns(ctx).firstOrNull { run -> run.mode == "spread" && !it.end.isBefore(run.plannedEnd) }
                    ?.let { run -> Prefs.finishActiveRun(ctx, run.id) }
            }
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
        var runStart = Instant.ofEpochMilli(Prefs.spreadRunStart(ctx))
        if (runStart.isBefore(ws) || !runStart.isBefore(we)) {
            if (!now.isBefore(we)) return null
            runStart = now
            val id = "spread-${LocalDate.now(zone)}"
            Prefs.beginSpreadRun(ctx, ActiveRun(
                id, "spread", runStart, we, Prefs.steps(ctx),
                Prefs.steps(ctx) * Prefs.strideM(ctx).toDouble()
            ))
            return null
        }

        var last = Instant.ofEpochMilli(Prefs.lastSpreadEnd(ctx))
        if (last.isBefore(runStart)) last = runStart
        if (!effNow.isAfter(last.plusSeconds(60))) return null

        val run = Prefs.activeRuns(ctx).firstOrNull { it.mode == "spread" }
            ?: return "Spread run is not initialized"
        val targetByNow = spreadStepsThrough(run.targetSteps, runStart, we, effNow)
        val steps = (targetByNow - run.loggedSteps).coerceAtLeast(0)
        if (steps > 0) {
            val strideM = if (run.targetSteps > 0) run.targetDistanceM / run.targetSteps else Prefs.strideM(ctx).toDouble()
            val r = WatchWriter.Reading(
                "simulation-${last.toEpochMilli()}-${effNow.toEpochMilli()}",
                last, effNow, steps, steps * strideM
            )
            Prefs.setPendingWatchReading(ctx, r)
            writeSimulatedWatch(ctx, checkNotNull(Prefs.pendingWatchReading(ctx)))
        } else {
            Prefs.setLastSpreadEnd(ctx, effNow.toEpochMilli())
        }
        if (!effNow.isBefore(we)) Prefs.finishActiveRun(ctx, run.id)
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

    /** One-time: add [steps] over [minutes] minutes (stretched if that would be too fast a pace). */
    suspend fun writeOnce(ctx: Context, steps: Long, minutes: Long?, onProgress: (Int) -> Unit = {}): String? {
        require(steps >= 0) { "Steps must not be negative" }
        require(minutes == null || minutes in 1..MAX_ONCE_MINUTES) {
            "One-time duration must be between 1 and $MAX_ONCE_MINUTES minutes"
        }
        val minMinutes = ceil(steps / MAX_CADENCE).toLong().coerceAtLeast(1)
        val m = (minutes ?: (steps / 100).coerceIn(1, MAX_ONCE_MINUTES)).coerceAtLeast(minMinutes)
        val durationMillis = Duration.ofMinutes(m).toMillis()
        val chunks = oneTimeStepChunks(steps, durationMillis)
        WatchWriter.ensureWriteAccess(ctx)
        val startedAt = SystemClock.elapsedRealtime()
        val start = Instant.now()
        val id = "once-${start.toEpochMilli()}"
        val strideM = Prefs.strideM(ctx)
        val run = ActiveRun(
            id, "one-time", start, start.plusMillis(durationMillis), steps,
            steps * strideM.toDouble()
        )
        Prefs.beginActiveRun(ctx, run)
        var previousEnd = start
        try {
            chunks.forEachIndexed { index, chunkSteps ->
                val targetElapsed = durationMillis * (index + 1) / chunks.size
                delay((targetElapsed - (SystemClock.elapsedRealtime() - startedAt)).coerceAtLeast(0))
                val end = Instant.now()
                val distanceM = chunkSteps * strideM.toDouble()
                val error = write(ctx, previousEnd, end, chunkSteps, "stepraid-once-${start.toEpochMilli()}-$index", strideM)
                if (error != null) return error
                Prefs.updateActiveRunProgress(ctx, id, chunkSteps, distanceM)
                previousEnd = end
                onProgress((index + 1) * 100 / chunks.size)
            }
        } finally {
            Prefs.finishActiveRun(ctx, id)
        }
        return null
    }
}

internal fun spreadStepsThrough(totalSteps: Long, start: Instant, end: Instant, at: Instant): Long {
    require(totalSteps >= 0) { "Steps must not be negative" }
    require(end.isAfter(start)) { "Spread window must have a positive duration" }
    if (!at.isAfter(start)) return 0
    val elapsedEnd = if (at.isBefore(end)) at else end
    val elapsed = Duration.between(start, elapsedEnd).toMillis().toDouble()
    val total = Duration.between(start, end).toMillis().toDouble()
    return (totalSteps * elapsed / total).roundToLong().coerceIn(0, totalSteps)
}

internal fun oneTimeStepChunks(steps: Long, durationMillis: Long): List<Long> {
    require(steps >= 0) { "Steps must not be negative" }
    require(durationMillis > 0) { "Duration must be positive" }
    val chunkCount = ceil(durationMillis / 60_000.0).toInt().coerceAtLeast(1)
    var allocated = 0L
    return (1..chunkCount).map { index ->
        val cumulative = if (index == chunkCount) steps else steps * index / chunkCount
        (cumulative - allocated).also { allocated = cumulative }
    }
}
