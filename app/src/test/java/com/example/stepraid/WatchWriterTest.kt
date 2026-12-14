package com.example.stepraid

import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

class WatchWriterTest {
    @Test
    fun simulatedRecordsUseAutomaticWatchMetadataAndStableIds() {
        val reading = WatchWriter.Reading(
            "simulation-1-2", Instant.parse("2026-01-01T10:00:00Z"),
            Instant.parse("2026-01-01T10:30:00Z"), 100, 75.0
        )
        val records = WatchWriter.records(WatchWriter.WatchInfo("Poke Pal", "SIMULATED watch"), reading)
        val steps = records.filterIsInstance<StepsRecord>().single()
        val distance = records.filterIsInstance<DistanceRecord>().single()

        assertEquals(100L, steps.count)
        assertEquals(75.0, distance.distance.inMeters, 0.0001)
        assertEquals("watch-simulation-1-2-steps", steps.metadata.clientRecordId)
        assertEquals("watch-simulation-1-2-dist", distance.metadata.clientRecordId)
        for (record in records) {
            assertEquals(Metadata.RECORDING_METHOD_AUTOMATICALLY_RECORDED, record.metadata.recordingMethod)
            assertEquals(Device.TYPE_WATCH, record.metadata.device?.type)
            assertEquals("SIMULATED watch", record.metadata.device?.model)
        }
    }

    @Test
    fun dailyRecordsRetainTheirClientIdsAndCarryUpdatedVersion() {
        val reading = WatchWriter.Reading(
            "stepraid-2026-01-01", Instant.parse("2026-01-01T00:00:00Z"),
            Instant.parse("2026-01-01T10:00:00Z"), 100, 75.0, 123
        )
        val records = WatchWriter.records(WatchWriter.WatchInfo("Poke Pal", "SIMULATED watch"), reading, "")
        assertEquals("stepraid-2026-01-01-steps", records[0].metadata.clientRecordId)
        assertEquals("stepraid-2026-01-01-dist", records[1].metadata.clientRecordId)
        records.forEach { assertEquals(123L, it.metadata.clientRecordVersion) }
    }
}
