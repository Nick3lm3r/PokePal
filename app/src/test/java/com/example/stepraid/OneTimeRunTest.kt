package com.example.stepraid

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

class OneTimeRunTest {
    @Test
    fun distributesAllStepsAcrossMinuteSizedChunks() {
        val chunks = oneTimeStepChunks(7, 120_000)

        assertEquals(listOf(3L, 4L), chunks)
        assertEquals(7L, chunks.sum())
    }

    @Test
    fun allowsZeroStepChunksWhenDistanceIsSmall() {
        val chunks = oneTimeStepChunks(1, 180_000)

        assertEquals(listOf(0L, 0L, 1L), chunks)
        assertEquals(1L, chunks.sum())
    }

    @Test
    fun spreadCountsOnlyElapsedTimeSinceItsStart() {
        val start = Instant.parse("2026-12-16T10:00:00Z")
        val end = Instant.parse("2026-12-16T14:00:00Z")

        assertEquals(0L, spreadStepsThrough(1000, start, end, start.minusSeconds(60)))
        assertEquals(250L, spreadStepsThrough(1000, start, end, start.plusSeconds(3600)))
        assertEquals(1000L, spreadStepsThrough(1000, start, end, end.plusSeconds(60)))
    }
}
