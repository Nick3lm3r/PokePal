package com.example.stepraid

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

data class ActiveRun(
    val id: String,
    val mode: String,
    val startedAt: Instant,
    val plannedEnd: Instant,
    val targetSteps: Long,
    val targetDistanceM: Double,
    val loggedSteps: Long = 0,
    val loggedDistanceM: Double = 0.0
)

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

    fun saveDistanceSettings(c: Context, settings: DistanceSettings) {
        check(p(c).edit().putString("mode", settings.mode).putFloat("dailyKm", settings.dailyKm)
            .putInt("interval", settings.intervalMin).putFloat("stride", settings.strideM)
            .putInt("winStart", settings.windowStart).putInt("winEnd", settings.windowEnd).commit()) {
            "Could not save distance settings"
        }
    }

    fun lastSpreadEnd(c: Context): Long = p(c).getLong("lastSpreadEnd", 0L)
    fun setLastSpreadEnd(c: Context, v: Long) = p(c).edit().putLong("lastSpreadEnd", v).apply()
    fun spreadRunStart(c: Context): Long = p(c).getLong("spreadRunStart", 0L)

    fun activeRuns(c: Context): List<ActiveRun> {
        val json = p(c).getString("activeRuns", null) ?: return emptyList()
        val array = JSONArray(json)
        return (0 until array.length()).map { index ->
            val value = array.getJSONObject(index)
            ActiveRun(
                value.getString("id"), value.getString("mode"),
                Instant.ofEpochMilli(value.getLong("startedAt")),
                Instant.ofEpochMilli(value.getLong("plannedEnd")),
                value.getLong("targetSteps"), value.getDouble("targetDistanceM"),
                value.getLong("loggedSteps"), value.getDouble("loggedDistanceM")
            )
        }
    }

    private fun activeRunsJson(runs: List<ActiveRun>) = JSONArray().apply {
        runs.forEach { run ->
            put(JSONObject().put("id", run.id).put("mode", run.mode)
                .put("startedAt", run.startedAt.toEpochMilli()).put("plannedEnd", run.plannedEnd.toEpochMilli())
                .put("targetSteps", run.targetSteps).put("targetDistanceM", run.targetDistanceM)
                .put("loggedSteps", run.loggedSteps).put("loggedDistanceM", run.loggedDistanceM))
        }
    }.toString()

    fun beginActiveRun(c: Context, run: ActiveRun) {
        val now = Instant.now()
        val runs = activeRuns(c).filter {
            it.plannedEnd.isAfter(now) && it.id != run.id && (run.mode != "spread" || it.mode != "spread")
        } + run
        check(p(c).edit().putString("activeRuns", activeRunsJson(runs)).commit()) {
            "Could not save active run"
        }
    }

    fun updateActiveRunProgress(c: Context, id: String, steps: Long, distanceM: Double) {
        val runs = activeRuns(c)
        val index = runs.indexOfFirst { it.id == id }
        check(index >= 0) { "Active run is no longer available" }
        val updated = runs.toMutableList()
        updated[index] = updated[index].copy(
            loggedSteps = updated[index].loggedSteps + steps,
            loggedDistanceM = updated[index].loggedDistanceM + distanceM
        )
        check(p(c).edit().putString("activeRuns", activeRunsJson(updated)).commit()) {
            "Could not save active run progress"
        }
    }

    fun finishActiveRun(c: Context, id: String) {
        val remaining = activeRuns(c).filterNot { it.id == id }
        check(p(c).edit().putString("activeRuns", activeRunsJson(remaining)).commit()) {
            "Could not finish active run"
        }
    }

    fun beginSpreadRun(c: Context, run: ActiveRun) {
        val remaining = activeRuns(c).filterNot { it.mode == "spread" || it.id == run.id } + run
        check(p(c).edit().putString("activeRuns", activeRunsJson(remaining))
            .putLong("spreadRunStart", run.startedAt.toEpochMilli())
            .putLong("lastSpreadEnd", run.startedAt.toEpochMilli()).commit()) {
            "Could not start spread run"
        }
    }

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
        val runs = activeRuns(c).map { run ->
            if (run.mode == "spread" && !r.start.isBefore(run.startedAt) && !r.end.isAfter(run.plannedEnd))
                run.copy(loggedSteps = run.loggedSteps + r.steps, loggedDistanceM = run.loggedDistanceM + r.distanceM)
            else run
        }
        check(p(c).edit().putLong("lastSpreadEnd", r.end.toEpochMilli())
            .putString("activeRuns", activeRunsJson(runs))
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
