package com.example.stepraid

import android.content.Context
import org.json.JSONObject
import java.time.Instant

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

    fun spoofingEnabled(c: Context) = p(c).getBoolean("spoofingEnabled", false)
    fun setSpoofingEnabled(c: Context, enabled: Boolean) = p(c).edit().putBoolean("spoofingEnabled", enabled).apply()
    fun rootedGps(c: Context) = p(c).getBoolean("rootedGps", false)
    fun setRootedGps(c: Context, enabled: Boolean) = p(c).edit().putBoolean("rootedGps", enabled).apply()
    fun flyToWaypoint(c: Context) = p(c).getBoolean("flyToWaypoint", false)
    fun setFlyToWaypoint(c: Context, enabled: Boolean) = p(c).edit().putBoolean("flyToWaypoint", enabled).apply()

    /** Old free-text watchlist; only read once to seed the starred list. */
    private fun watch(c: Context): Set<String> = p(c).getStringSet("watch", emptySet()) ?: emptySet()

    /** Moves the old text watchlist into the Regular starred list, once. */
    private fun migrateWatch(c: Context) {
        val sp = p(c)
        if (sp.getBoolean("watchMigrated", false)) return
        val moved = watch(c).map { Species.key(it) }.filter { it.isNotEmpty() }
        val cur = sp.getStringSet(Dex.REGULAR.prefKey, emptySet()) ?: emptySet()
        sp.edit().putStringSet(Dex.REGULAR.prefKey, cur + moved).putBoolean("watchMigrated", true).apply()
    }

    /** Switched-on alert categories. Default: Starred, which is what the old watchlist did. */
    fun alertCats(c: Context): Set<AlertCat> =
        (p(c).getStringSet("alertCats", null) ?: setOf(AlertCat.ALL.name))
            // "Starred" was merged into All (both meant "anything you're missing")
            .map { if (it == "STARRED") AlertCat.ALL.name else it }
            .mapNotNull { runCatching { AlertCat.valueOf(it) }.getOrNull() }.toSet()
    fun setAlertCats(c: Context, v: Set<AlertCat>) =
        p(c).edit().putStringSet("alertCats", v.map { it.name }.toSet()).apply()

    fun notified(c: Context): MutableSet<String> =
        (p(c).getStringSet("notified", emptySet()) ?: emptySet()).toMutableSet()
    fun setNotified(c: Context, v: Set<String>) = p(c).edit().putStringSet("notified", v).apply()

    fun notifiedUpcoming(c: Context): MutableSet<String> =
        (p(c).getStringSet("notifiedUpcoming", emptySet()) ?: emptySet()).toMutableSet()
    fun setNotifiedUpcoming(c: Context, v: Set<String>) = p(c).edit().putStringSet("notifiedUpcoming", v).apply()

    fun raidMinuteOfDay(c: Context): Int = p(c).getInt("raidMinuteOfDay", 9 * 60)
    fun setRaidMinuteOfDay(c: Context, v: Int) = p(c).edit().putInt("raidMinuteOfDay", v).apply()

    fun missing(c: Context, dex: Dex): Set<String> {
        migrateWatch(c)
        return p(c).getStringSet(dex.prefKey, emptySet()) ?: emptySet()
    }
    fun setMissing(c: Context, dex: Dex, v: Set<String>) = p(c).edit().putStringSet(dex.prefKey, v).apply()
    fun missing(c: Context) =
        Missing(missing(c, Dex.REGULAR), missing(c, Dex.MEGA), missing(c, Dex.GMAX), missing(c, Dex.SHADOW), missing(c, Dex.FORMS))

    /** Which dex the Scan button reads (Dex enum name). */
    fun dexType(c: Context): Dex = Dex.of(p(c).getString("dexType", null))
    fun setDexType(c: Context, v: Dex) = p(c).edit().putString("dexType", v.name).apply()

    fun scanSummary(c: Context, dex: Dex): String =
        p(c).getString("scanSummary_${dex.name}", null)
            ?: (if (dex == Dex.REGULAR) p(c).getString("scanSummary", null) else null) // pre-selector key
            ?: "none yet"
    fun setScanSummary(c: Context, dex: Dex, v: String) = p(c).edit().putString("scanSummary_${dex.name}", v).apply()

    fun formsCache(c: Context): String? = p(c).getString("formsCache", null)
    fun setFormsCache(c: Context, v: String) = p(c).edit().putString("formsCache", v).apply()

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

    fun pendingWatchReading(c: Context): WatchWriter.Reading? {
        val json = p(c).getString("pendingWatchReading", null) ?: return null
        val value = JSONObject(json)
        return WatchWriter.Reading(
            value.getString("id"), Instant.ofEpochMilli(value.getLong("start")),
            Instant.ofEpochMilli(value.getLong("end")), value.getLong("steps"), value.getDouble("distanceM")
        )
    }

    fun setPendingWatchReading(c: Context, r: WatchWriter.Reading) {
        val value = JSONObject().put("id", r.readingId).put("start", r.start.toEpochMilli())
            .put("end", r.end.toEpochMilli()).put("steps", r.steps).put("distanceM", r.distanceM)
        check(p(c).edit().putString("pendingWatchReading", value.toString()).commit()) {
            "Could not save pending simulated watch reading"
        }
    }

    fun completeWatchReading(c: Context, r: WatchWriter.Reading) {
        check(p(c).edit().putLong("lastSpreadEnd", r.end.toEpochMilli())
            .remove("pendingWatchReading").commit()) { "Could not save simulated watch progress" }
    }

    fun watchTrialStatus(c: Context): String = p(c).getString("watchTrialStatus", "No trial activity yet")!!
    fun setWatchTrialStatus(c: Context, v: String) = p(c).edit().putString("watchTrialStatus", v).apply()

    fun lastStepWrite(c: Context): String = p(c).getString("lastStepWrite", "never") ?: "never"
    fun setLastStepWrite(c: Context, v: String) = p(c).edit().putString("lastStepWrite", v).apply()

    /** True after a scan of the in-app recording threw an error; cleared when a scan finishes. Shows the rescan button. */
    fun scanFailed(c: Context) = p(c).getBoolean("scanFailed", false)
    fun setScanFailed(c: Context, v: Boolean) = p(c).edit().putBoolean("scanFailed", v).apply()

    fun lastRaidCheck(c: Context): String = p(c).getString("lastRaidCheck", "never") ?: "never"
    fun setLastRaidCheck(c: Context, v: String) = p(c).edit().putString("lastRaidCheck", v).apply()
}
