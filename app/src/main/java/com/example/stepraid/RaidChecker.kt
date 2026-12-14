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

    /** [tier] without " Raids": "1-Star", "3-Star", "5-Star", "Mega". [image] is the sprite URL. */
    data class Raid(val name: String, val tier: String, val shiny: Boolean, val image: String?)

    fun fetch(): List<Raid> {
        val conn = URL(FEED).openConnection() as HttpURLConnection
        conn.connectTimeout = 15000
        conn.readTimeout = 15000
        val text = try { conn.inputStream.bufferedReader().readText() } finally { conn.disconnect() }
        val arr = JSONArray(text)
        return (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            Raid(
                o.getString("name"),
                o.getString("tier").removeSuffix(" Raids"),
                o.optBoolean("canBeShiny", false),
                o.optString("image").ifBlank { null }
            )
        }
    }

    /** Returns the raids that newly matched the alert settings (and notifies). Throws on network failure. */
    fun check(ctx: Context): List<Raid> {
        val rules = AlertRules.load(ctx)
        val raids = fetch()
        Prefs.setLastRaidCheck(ctx, LocalDateTime.now().format(DateTimeFormatter.ofPattern("MMM d HH:mm")))
        if (rules.cats.isEmpty()) return emptyList()

        val today = LocalDate.now().toString()
        val notified = Prefs.notified(ctx).filter { it.startsWith(today) }.toMutableSet()
        val hits = raids.filter { r ->
            rules.matches(r.name, r.tier) && notified.add("$today|${r.name}|${r.tier}")
        }
        Prefs.setNotified(ctx, notified)
        if (hits.isNotEmpty())
            notify(ctx, 1, "Raid alert", hits.map { r ->
                "${r.name} (${r.tier}): " + rules.reasons(r.name, r.tier).joinToString { it.label }
            })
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
