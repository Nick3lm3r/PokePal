package com.example.stepraid

import android.content.Context

object Prefs {
    private fun p(c: Context) = c.getSharedPreferences("stepraid", Context.MODE_PRIVATE)

    /** Daily distance target in km. Steps are derived from it with the stride length. */
    fun dailyKm(c: Context): Float = p(c).getFloat("dailyKm", 6f)
    fun setDailyKm(c: Context, v: Float) = p(c).edit().putFloat("dailyKm", v.coerceIn(0.1f, 100f)).apply()

    /** Steps that cover [km] at the saved stride length. */
    fun kmToSteps(c: Context, km: Double): Long = Math.round(km * 1000.0 / strideM(c))

    fun steps(c: Context): Long = kmToSteps(c, dailyKm(c).toDouble())

    fun tab(c: Context): Int = p(c).getInt("tab", 0)
    fun setTab(c: Context, v: Int) = p(c).edit().putInt("tab", v).apply()

    fun watch(c: Context): Set<String> = p(c).getStringSet("watch", emptySet()) ?: emptySet()
    fun setWatch(c: Context, v: Set<String>) = p(c).edit().putStringSet("watch", v).apply()

    fun notified(c: Context): MutableSet<String> =
        (p(c).getStringSet("notified", emptySet()) ?: emptySet()).toMutableSet()
    fun setNotified(c: Context, v: Set<String>) = p(c).edit().putStringSet("notified", v).apply()

    fun notifiedUpcoming(c: Context): MutableSet<String> =
        (p(c).getStringSet("notifiedUpcoming", emptySet()) ?: emptySet()).toMutableSet()
    fun setNotifiedUpcoming(c: Context, v: Set<String>) = p(c).edit().putStringSet("notifiedUpcoming", v).apply()

    fun raidMinuteOfDay(c: Context): Int = p(c).getInt("raidMinuteOfDay", 9 * 60)
    fun setRaidMinuteOfDay(c: Context, v: Int) = p(c).edit().putInt("raidMinuteOfDay", v).apply()

    fun missing(c: Context, dex: Dex): Set<String> = p(c).getStringSet(dex.prefKey, emptySet()) ?: emptySet()
    fun setMissing(c: Context, dex: Dex, v: Set<String>) = p(c).edit().putStringSet(dex.prefKey, v).apply()
    fun missing(c: Context) = Missing(missing(c, Dex.REGULAR), missing(c, Dex.MEGA), missing(c, Dex.GMAX))

    /** Which dex the Scan button reads (Dex enum name). */
    fun dexType(c: Context): Dex = Dex.of(p(c).getString("dexType", null))
    fun setDexType(c: Context, v: Dex) = p(c).edit().putString("dexType", v.name).apply()

    fun scanSummary(c: Context, dex: Dex): String =
        p(c).getString("scanSummary_${dex.name}", null)
            ?: (if (dex == Dex.REGULAR) p(c).getString("scanSummary", null) else null) // pre-selector key
            ?: "none yet"
    fun setScanSummary(c: Context, dex: Dex, v: String) = p(c).edit().putString("scanSummary_${dex.name}", v).apply()

    fun dexCache(c: Context): String? = p(c).getString("dexCache", null)
    fun setDexCache(c: Context, v: String) = p(c).edit().putString("dexCache", v).apply()


    /** "daily" = one record near 22:00, "spread" = small records through the window, "off" */
    fun mode(c: Context): String = p(c).getString("mode", "off") ?: "off"
    fun setMode(c: Context, v: String) = p(c).edit().putString("mode", v).apply()

    fun windowStart(c: Context): Int = p(c).getInt("winStart", 8 * 60)
    fun setWindowStart(c: Context, v: Int) = p(c).edit().putInt("winStart", v).apply()
    fun windowEnd(c: Context): Int = p(c).getInt("winEnd", 22 * 60)
    fun setWindowEnd(c: Context, v: Int) = p(c).edit().putInt("winEnd", v).apply()

    fun intervalMin(c: Context): Int = p(c).getInt("interval", 30).coerceAtLeast(15)
    fun setIntervalMin(c: Context, v: Int) = p(c).edit().putInt("interval", v.coerceIn(15, 720)).apply()

    fun strideM(c: Context): Float = p(c).getFloat("stride", 0.75f)
    fun setStrideM(c: Context, v: Float) = p(c).edit().putFloat("stride", v.coerceIn(0.3f, 1.5f)).apply()

    fun lastSpreadEnd(c: Context): Long = p(c).getLong("lastSpreadEnd", 0L)
    fun setLastSpreadEnd(c: Context, v: Long) = p(c).edit().putLong("lastSpreadEnd", v).apply()

    fun lastStepWrite(c: Context): String = p(c).getString("lastStepWrite", "never") ?: "never"
    fun setLastStepWrite(c: Context, v: String) = p(c).edit().putString("lastStepWrite", v).apply()

    fun lastRaidCheck(c: Context): String = p(c).getString("lastRaidCheck", "never") ?: "never"
    fun setLastRaidCheck(c: Context, v: String) = p(c).edit().putString("lastRaidCheck", v).apply()
}
