package com.example.stepraid

import org.junit.Assert.assertThrows
import org.junit.Test

class DistanceSettingsTest {
    @Test
    fun rejectsInvalidReportingWindowsAndNumericSettings() {
        val valid = DistanceSettings("spread", 6.1f, 30, 0.7f, 480, 1320)
        assertThrows(IllegalArgumentException::class.java) { valid.copy(windowEnd = 480) }
        assertThrows(IllegalArgumentException::class.java) { valid.copy(intervalMin = 14) }
        assertThrows(IllegalArgumentException::class.java) { valid.copy(strideM = Float.NaN) }
        assertThrows(IllegalArgumentException::class.java) { valid.copy(dailyKm = Float.POSITIVE_INFINITY) }
    }
}
