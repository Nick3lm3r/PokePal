package com.example.stepraid

import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.time.Instant

class HealthHistoryReaderTest {
    private fun entry(second: Long) = HealthHistoryReader.Entry(
        "$second", Instant.ofEpochSecond(second), Instant.ofEpochSecond(second + 1),
        Metadata.autoRecorded(Device(type = Device.TYPE_PHONE))
    )

    @Test
    fun mergesAllSourcesNewestFirstWithoutLosingBufferedRecordsBetweenPages() = runBlocking {
        val reader = HealthHistoryReader(
            { token -> if (token == null) HealthHistoryReader.Page(listOf(entry(100), entry(80)), "older")
                else HealthHistoryReader.Page(listOf(entry(60)), null) },
            { token -> if (token == null) HealthHistoryReader.Page(listOf(entry(90)), "older")
                else HealthHistoryReader.Page(listOf(entry(70), entry(50)), null) }
        )
        val result = mutableListOf<String>()
        while (reader.hasMore) result += reader.nextPage(2).map { it.title }
        assertEquals(listOf("100", "90", "80", "70", "60", "50"), result)
        assertTrue(reader.nextPage().isEmpty())
    }

    @Test
    fun failedPageCanBeRetriedWithoutSkippingAlreadyBufferedEntries() = runBlocking {
        var fail = true
        val reader = HealthHistoryReader(
            { token ->
                if (token == null) HealthHistoryReader.Page(listOf(entry(100), entry(80)), "older")
                else {
                    if (fail) { fail = false; throw IOException("Temporary read failure") }
                    HealthHistoryReader.Page(listOf(entry(60)), null)
                }
            },
            { HealthHistoryReader.Page(listOf(entry(90), entry(70)), null) }
        )
        assertEquals(listOf("100"), reader.nextPage(1).map { it.title })
        try {
            reader.nextPage(3)
            fail("Expected the temporary read failure")
        } catch (_: IOException) {
            assertEquals(listOf("90", "80", "70"), reader.nextPage(3).map { it.title })
        }
        assertEquals(listOf("60"), reader.nextPage().map { it.title })
    }

    @Test
    fun emptyIntermediatePagesDoNotHideOlderHistory() = runBlocking {
        val reader = HealthHistoryReader(
            { token -> if (token == null) HealthHistoryReader.Page(emptyList(), "older")
                else HealthHistoryReader.Page(listOf(entry(1)), null) },
            { HealthHistoryReader.Page(emptyList(), null) }
        )
        assertEquals(listOf("1"), reader.nextPage().map { it.title })
        assertFalse(reader.hasMore)
    }
}
