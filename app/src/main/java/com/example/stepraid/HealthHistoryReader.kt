package com.example.stepraid

import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import java.time.Instant

class HealthHistoryReader(
    private val readSteps: suspend (String?) -> Page,
    private val readDistance: suspend (String?) -> Page
) {
    data class Entry(val title: String, val start: Instant, val end: Instant, val metadata: Metadata)
    data class Page(val entries: List<Entry>, val nextToken: String?)
    private data class Cursor(
        var entries: List<Entry> = emptyList(),
        var token: String? = null,
        var finished: Boolean = false
    )
    private var steps = Cursor()
    private var distance = Cursor()
    val hasMore get() = !steps.finished || steps.entries.isNotEmpty() || !distance.finished || distance.entries.isNotEmpty()

    constructor(client: HealthConnectClient, range: TimeRangeFilter) : this(
        { token ->
            val page = client.readRecords(ReadRecordsRequest(
                StepsRecord::class, range, ascendingOrder = false, pageSize = 50, pageToken = token
            ))
            Page(page.records.map { Entry("${it.count} steps", it.startTime, it.endTime, it.metadata) }, page.pageToken)
        },
        { token ->
            val page = client.readRecords(ReadRecordsRequest(
                DistanceRecord::class, range, ascendingOrder = false, pageSize = 50, pageToken = token
            ))
            Page(page.records.map {
                Entry("Distance: %.3f km (%s m)".format(it.distance.inKilometers, it.distance.inMeters),
                    it.startTime, it.endTime, it.metadata)
            }, page.pageToken)
        }
    )

    suspend fun nextPage(size: Int = 50): List<Entry> {
        require(size > 0) { "Page size must be positive" }
        val s = steps.copy()
        val d = distance.copy()
        suspend fun head(cursor: Cursor, read: suspend (String?) -> Page): Entry? {
            while (cursor.entries.isEmpty() && !cursor.finished) {
                val page = read(cursor.token)
                check(page.nextToken == null || page.nextToken != cursor.token) { "Health Connect did not advance its history page" }
                cursor.entries = page.entries
                cursor.token = page.nextToken
                cursor.finished = page.nextToken == null
            }
            return cursor.entries.firstOrNull()
        }
        val result = mutableListOf<Entry>()
        while (result.size < size) {
            val first = head(s, readSteps)
            val second = head(d, readDistance)
            val selected = when {
                first == null && second == null -> break
                second == null || (first != null && first.start >= second.start) -> s
                else -> d
            }
            result += selected.entries.first()
            selected.entries = selected.entries.drop(1)
        }
        steps = s
        distance = d
        return result
    }

    companion object {
        val READ_PERMISSIONS = setOf(
            HealthPermission.getReadPermission(StepsRecord::class),
            HealthPermission.getReadPermission(DistanceRecord::class)
        )
    }
}
