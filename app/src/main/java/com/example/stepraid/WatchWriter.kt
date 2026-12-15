package com.example.stepraid

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.Length
import java.time.Instant
import java.time.ZoneId

/**
 * Writes readings reported by the watch to Health Connect, labeled as recorded automatically by a watch.
 * Real sensor readings and generated readings from [StepWriter] use this writer.
 */
object WatchWriter {
    /** One reading window from the watch. [readingId] must be unique per window so a resend replaces it. */
    data class Reading(
        val readingId: String,
        val start: Instant,
        val end: Instant,
        val steps: Long,
        val distanceM: Double,
        val version: Long = 0
    )

    /** Identity of the watch hardware, as the watch reports it. */
    data class WatchInfo(val manufacturer: String, val model: String)

    private fun device(w: WatchInfo) =
        Device(type = Device.TYPE_WATCH, manufacturer = w.manufacturer, model = w.model)

    /** Writes a steps record and a distance record for [r]. Returns the inserted record ids, or throws. */
    suspend fun write(
        ctx: Context, watch: WatchInfo, r: Reading, clientRecordIdPrefix: String = "watch-"
    ): List<String> {
        require(r.end.isAfter(r.start)) { "Reading end must be after start" }
        require(r.steps >= 0 && r.distanceM >= 0) { "Steps and distance must not be negative" }
        ensureWriteAccess(ctx)

        val records = records(watch, r, clientRecordIdPrefix)
        if (records.isEmpty()) return emptyList()
        return HealthConnectClient.getOrCreate(ctx).insertRecords(records).recordIdsList
    }

    suspend fun ensureWriteAccess(ctx: Context) {
        if (HealthConnectClient.getSdkStatus(ctx) != HealthConnectClient.SDK_AVAILABLE)
            error("Health Connect not available")
        val client = HealthConnectClient.getOrCreate(ctx)
        if (!client.permissionController.getGrantedPermissions().containsAll(StepWriter.PERMISSIONS))
            error("Permissions not granted (steps and distance)")
    }

    internal fun records(watch: WatchInfo, r: Reading, clientRecordIdPrefix: String = "watch-"): List<Record> {
        val zone = ZoneId.systemDefault()
        val so = zone.rules.getOffset(r.start)
        val eo = zone.rules.getOffset(r.end)
        val dev = device(watch)
        return buildList {
            if (r.steps > 0) add(
                StepsRecord(
                    count = r.steps,
                    startTime = r.start, startZoneOffset = so,
                    endTime = r.end, endZoneOffset = eo,
                    metadata = Metadata.autoRecorded(device = dev, clientRecordId = "$clientRecordIdPrefix${r.readingId}-steps", clientRecordVersion = r.version)
                )
            )
            if (r.distanceM > 0) add(
                DistanceRecord(
                    distance = Length.meters(r.distanceM),
                    startTime = r.start, startZoneOffset = so,
                    endTime = r.end, endZoneOffset = eo,
                    metadata = Metadata.autoRecorded(device = dev, clientRecordId = "$clientRecordIdPrefix${r.readingId}-dist", clientRecordVersion = r.version)
                )
            )
        }
    }

    /**
     * Debug self-test: writes one small reading, reads it back to check the watch label, then deletes it,
     * so nothing is left in Health Connect. Returns a one-line result.
     */
    suspend fun selfTest(ctx: Context): String {
        val end = Instant.now()
        val r = Reading("selftest-${end.toEpochMilli()}", end.minusSeconds(60), end, 10, 7.0)
        val ids = write(ctx, WatchInfo("PokePal", "self-test"), r)
        val client = HealthConnectClient.getOrCreate(ctx)
        val check = try {
            val s = client.readRecord(StepsRecord::class, ids[0]).record.metadata
            val d = client.readRecord(DistanceRecord::class, ids[1]).record.metadata
            "steps: method=${s.recordingMethod} device=${s.device?.type}; " +
                "distance: method=${d.recordingMethod} device=${d.device?.type}"
        } catch (e: SecurityException) {
            "read-back not allowed (${e.message})"
        } finally {
            client.deleteRecords(StepsRecord::class, listOf(ids[0]), emptyList())
            client.deleteRecords(DistanceRecord::class, listOf(ids[1]), emptyList())
        }
        return "Watch self-test wrote ${ids.size} records and deleted them. $check " +
            "(expected method=${Metadata.RECORDING_METHOD_AUTOMATICALLY_RECORDED} device=${Device.TYPE_WATCH})"
    }
}
