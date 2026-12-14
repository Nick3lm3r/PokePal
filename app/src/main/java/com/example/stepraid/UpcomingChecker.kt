package com.example.stepraid

import android.content.Context
import org.json.JSONObject
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

object UpcomingChecker {
    private const val FEED = "https://raw.githubusercontent.com/bigfoott/ScrapedDuck/data/events.json"
    private val TYPES = setOf("raid-battles", "raid-hour", "raid-day")
    private val FMT = DateTimeFormatter.ofPattern("MMM d, HH:mm")

    data class Upcoming(
        val id: String,
        val name: String,
        val type: String,
        val start: LocalDateTime,
        val end: LocalDateTime,
        val bosses: List<String>
    ) {
        fun whenText() = "${start.format(FMT)} to ${end.format(FMT)}"
        /** Boss names: the listed bosses, or the names split out of the event title. */
        fun bossNames(): List<String> {
            if (bosses.isNotEmpty()) return bosses
            val base = name.replace(Regex("\\s+(Raid Hour|Raid Day|Raid Battles?)$", RegexOption.IGNORE_CASE), "")
            return base.split(Regex(",\\s*(and\\s+)?|\\s+and\\s+|\\s+in\\s+")).map { it.trim() }.filter { it.isNotEmpty() }
        }

        /** Raid Hours are 5-star bosses; other events don't say their tier. */
        private fun tierGuess() = if (type == "raid-hour") "5-Star" else null

        fun reasons(rules: AlertRules): List<AlertCat> =
            bossNames().flatMap { rules.reasons(it, tierGuess()) }.distinct()

        fun matches(rules: AlertRules) = reasons(rules).isNotEmpty()
    }

    /** Raid events that have not ended yet, soonest first. Times are local to the player. */
    fun fetch(): List<Upcoming> {
        val conn = URL(FEED).openConnection() as HttpURLConnection
        conn.connectTimeout = 15000
        conn.readTimeout = 15000
        val text = try { conn.inputStream.bufferedReader().readText() } finally { conn.disconnect() }
        val arr = JSONArray(text)
        val now = LocalDateTime.now()
        val out = mutableListOf<Upcoming>()
        for (i in 0 until arr.length()) {
            val o: JSONObject = arr.getJSONObject(i)
            if (o.getString("eventType") !in TYPES) continue
            val start = LocalDateTime.parse(o.getString("start"))
            val end = LocalDateTime.parse(o.getString("end"))
            if (!end.isAfter(now)) continue
            val bosses = o.optJSONObject("extraData")?.optJSONObject("raidbattles")
                ?.optJSONArray("bosses")?.let { b ->
                    (0 until b.length()).map { b.getJSONObject(it).getString("name") }
                } ?: emptyList()
            out += Upcoming(o.getString("eventID"), o.getString("name"), o.getString("eventType"), start, end, bosses)
        }
        return out.sortedBy { it.start }
    }

    /** Notifies once per event that is still in the future and matches the alert settings. */
    fun check(ctx: Context): List<Upcoming> {
        val rules = AlertRules.load(ctx)
        val events = fetch()
        if (rules.cats.isEmpty()) return emptyList()

        val now = LocalDateTime.now()
        val seen = Prefs.notifiedUpcoming(ctx)
        val hits = events.filter { it.start.isAfter(now) && it.matches(rules) && seen.add(it.id) }
        Prefs.setNotifiedUpcoming(ctx, seen.intersect(events.map { it.id }.toSet()))
        if (hits.isNotEmpty())
            RaidChecker.notify(ctx, 2, "Raid coming up", hits.map { "${it.name}: ${it.whenText()}" })
        return hits
    }
}
