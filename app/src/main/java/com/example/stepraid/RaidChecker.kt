package com.example.stepraid

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

object RaidChecker {
    private const val FEED = "https://raw.githubusercontent.com/bigfoott/ScrapedDuck/data/raids.json"

    data class Raid(val name: String, val tier: String)

    fun fetch(): List<Raid> {
        val conn = URL(FEED).openConnection() as HttpURLConnection
        conn.connectTimeout = 15000
        conn.readTimeout = 15000
        val text = try { conn.inputStream.bufferedReader().readText() } finally { conn.disconnect() }
        val arr = JSONArray(text)
        return (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            Raid(o.getString("name"), o.getString("tier").removeSuffix(" Raids"))
        }
    }

    fun isWatched(name: String, watch: List<String>, missing: Set<String>) =
        watch.any { name.lowercase().contains(it) } || Species.key(name) in missing

    /** Returns the raids that newly matched the watchlist (and notifies). Throws on network failure. */
    fun check(ctx: Context): List<Raid> {
        val watch = Prefs.watch(ctx).map { it.lowercase() }.filter { it.isNotBlank() }
        val missing = Prefs.missing(ctx)
        val raids = fetch()
        Prefs.setLastRaidCheck(ctx, LocalDateTime.now().format(DateTimeFormatter.ofPattern("MMM d HH:mm")))
        if (watch.isEmpty() && missing.isEmpty()) return emptyList()

        val today = LocalDate.now().toString()
        val notified = Prefs.notified(ctx).filter { it.startsWith(today) }.toMutableSet()
        val hits = raids.filter { r ->
            isWatched(r.name, watch, missing) && notified.add("$today|${r.name}|${r.tier}")
        }
        Prefs.setNotified(ctx, notified)
        if (hits.isNotEmpty())
            notify(ctx, 1, "Watched raid is live", hits.map { "${it.name} (${it.tier})" })
        return hits
    }

    fun notify(ctx: Context, id: Int, title: String, lines: List<String>) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel("raids", "Watched raids", NotificationManager.IMPORTANCE_HIGH)
        )
        val n = NotificationCompat.Builder(ctx, "raids")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(lines.joinToString(", "))
            .setStyle(NotificationCompat.BigTextStyle().bigText(lines.joinToString("\n")))
            .setAutoCancel(true)
            .build()
        nm.notify(id, n)
    }
}
