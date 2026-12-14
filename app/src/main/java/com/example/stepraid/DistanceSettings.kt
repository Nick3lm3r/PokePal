package com.example.stepraid

data class DistanceSettings(
    val mode: String,
    val dailyKm: Float,
    val intervalMin: Int,
    val strideM: Float,
    val windowStart: Int,
    val windowEnd: Int
) {
    init {
        require(mode in setOf("off", "daily", "spread")) { "Choose a valid automatic run mode" }
        require(dailyKm.isFinite() && dailyKm in 0.1f..100f) { "Daily distance must be between 0.1 and 100 km" }
        require(intervalMin in 15..720) { "Time between writes must be between 15 and 720 minutes" }
        require(strideM.isFinite() && strideM in 0.3f..1.5f) { "Stride must be between 0.3 and 1.5 metres" }
        require(windowStart in 0..1439 && windowEnd in 0..1439) { "Choose valid reporting times" }
        require(mode != "spread" || windowEnd > windowStart) { "Window end must be after window start" }
    }
}
