package com.example.stepraid

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URL
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Raids tab: live raids with sprites, why each one alerts, and a star to put it on a list;
 * upcoming raid events; and the alert category chips.
 * Data loads by itself when the app or tab opens, at most every [STALE_MS].
 */
class RaidsPanel(private val act: AppCompatActivity, private val onListsChanged: () -> Unit) {

    companion object {
        private const val STALE_MS = 2 * 60 * 1000L
        private val sprites = LruCache<String, Bitmap>(80)

        // Kept for the life of the process so switching tabs doesn't refetch
        private var raids: List<RaidChecker.Raid>? = null
        private var upcoming: List<UpcomingChecker.Upcoming> = emptyList()
        private var loadedAt = 0L
        private var error: String? = null

        // Whether the "Not alerting" sections are expanded; kept while the app is open
        private var liveOpen = false
        private var upcomingOpen = false
    }

    private val list = act.findViewById<LinearLayout>(R.id.raidList)
    private val upcomingList = act.findViewById<LinearLayout>(R.id.upcomingList)
    private val updated = act.findViewById<TextView>(R.id.raidUpdated)
    private val empty = act.findViewById<TextView>(R.id.raidEmpty)
    private val progress = act.findViewById<View>(R.id.raidProgress)
    private val chips = act.findViewById<ChipGroup>(R.id.alertChips)
    private var loading = false

    fun setup() {
        act.findViewById<View>(R.id.raidNowBtn).setOnClickListener { refresh(force = true) }

        val on = Prefs.alertCats(act)
        for (cat in AlertCat.entries) {
            chips.addView(Chip(act).apply {
                text = cat.label
                isCheckable = true
                isChecked = cat in on
                setOnCheckedChangeListener { _, _ ->
                    val now = AlertCat.entries.filter { c ->
                        (0 until chips.childCount).any { (chips.getChildAt(it) as Chip).let { ch -> ch.text == c.label && ch.isChecked } }
                    }.toSet()
                    Prefs.setAlertCats(act, now)
                    render()
                }
            })
        }
        render()
    }

    /** Loads live and upcoming raids unless the last load is still fresh. */
    fun refresh(force: Boolean = false) {
        if (loading) return
        if (!force && raids != null && System.currentTimeMillis() - loadedAt < STALE_MS) { render(); return }
        loading = true
        progress.visibility = View.VISIBLE
        act.lifecycleScope.launch {
            try {
                val (r, u) = withContext(Dispatchers.IO) { RaidChecker.fetch() to UpcomingChecker.fetch() }
                raids = r
                upcoming = u.filter { it.start.isAfter(LocalDateTime.now()) }
                loadedAt = System.currentTimeMillis()
                error = null
            } catch (e: Exception) {
                error = e.message ?: "network error"
            } finally {
                loading = false
                progress.visibility = View.GONE
                render()
            }
        }
    }

    fun render() {
        val rules = AlertRules.load(act)
        val all = raids
        val time = java.time.Instant.ofEpochMilli(loadedAt).atZone(java.time.ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern("HH:mm"))

        // Live raids: alerting ones shown, the rest behind a "Not alerting" expander
        list.removeAllViews()
        empty.visibility = View.GONE
        if (all == null) {
            updated.text = error?.let { "Couldn't load raids: $it" } ?: "Loading…"
        } else {
            val sorted = all.map { it to rules.reasons(it.name, it.tier) }
                .sortedWith(compareBy({ tierOrder(it.first.tier) }, { it.first.name }))
            val (hits, rest) = sorted.partition { it.second.isNotEmpty() }
            updated.text = "Updated $time · ${all.size} live · ${hits.size} alerting" + (error?.let { " · refresh failed" } ?: "")
            if (all.isEmpty()) {
                empty.text = "No raids are live."
                empty.visibility = View.VISIBLE
            } else {
                if (hits.isEmpty()) list.addView(note("None of the live raids match your alerts."))
                for ((raid, reasons) in hits) list.addView(row(raid, reasons, rules))
                if (rest.isNotEmpty()) {
                    list.addView(expander("Not alerting (${rest.size})", liveOpen) { liveOpen = !liveOpen; render() })
                    if (liveOpen) for ((raid, reasons) in rest) list.addView(row(raid, reasons, rules))
                }
            }
        }

        // Upcoming events, same split
        upcomingList.removeAllViews()
        if (upcoming.isEmpty()) {
            upcomingList.addView(caption(if (all == null) "" else "No raid events coming up."))
        } else {
            val (hits, rest) = upcoming.map { it to it.reasons(rules) }.partition { it.second.isNotEmpty() }
            if (hits.isEmpty()) upcomingList.addView(note("None of the upcoming events match your alerts."))
            for ((u, reasons) in hits) upcomingList.addView(eventRow(u, reasons))
            if (rest.isNotEmpty()) {
                upcomingList.addView(expander("Not alerting (${rest.size})", upcomingOpen) { upcomingOpen = !upcomingOpen; render() })
                if (upcomingOpen) for ((u, reasons) in rest) upcomingList.addView(eventRow(u, reasons))
            }
        }

        act.findViewById<View>(R.id.gmaxNote).visibility =
            if (AlertCat.GMAX in rules.cats && all != null && all.none { Species.form(it.name) == Species.Form.GMAX })
                View.VISIBLE else View.GONE
    }

    private fun eventRow(u: UpcomingChecker.Upcoming, reasons: List<AlertCat>) = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(8), 0, dp(8))
        addView(TextView(act).apply {
            text = u.name
            setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleSmall)
            setTextColor(attrColor(com.google.android.material.R.attr.colorOnSurface))
        })
        addView(caption(u.whenText()))
        if (reasons.isNotEmpty()) addView(badge("Alert: " + reasons.joinToString { it.label }))
    }

    /** Tappable section header that shows or hides the entries under it. */
    private fun expander(label: String, open: Boolean, onToggle: () -> Unit) = TextView(act).apply {
        text = (if (open) "▾  " else "▸  ") + label
        setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_LabelLarge)
        setTextColor(attrColor(androidx.appcompat.R.attr.colorPrimary))
        setPadding(0, dp(14), 0, dp(14))
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        val tv = android.util.TypedValue()
        act.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
        setBackgroundResource(tv.resourceId)
        contentDescription = (if (open) "Hide " else "Show ") + label
        setOnClickListener { onToggle() }
    }

    private fun note(s: String) = caption(s).apply { setPadding(0, dp(8), 0, dp(4)) }

    private fun row(raid: RaidChecker.Raid, reasons: List<AlertCat>, rules: AlertRules): View {
        val v = LayoutInflater.from(act).inflate(R.layout.item_raid, list, false)
        v.findViewById<TextView>(R.id.raidName).text = raid.name
        v.findViewById<TextView>(R.id.raidInfo).text =
            raid.tier + (if (raid.shiny) " · ✨ shiny possible" else "")
        v.findViewById<TextView>(R.id.raidAlert).apply {
            visibility = if (reasons.isEmpty()) View.GONE else View.VISIBLE
            text = reasons.joinToString(" · ") { it.label }
        }
        val star = v.findViewById<ImageButton>(R.id.raidStar)
        val starred = rules.isStarred(raid.name)
        star.setImageResource(if (starred) R.drawable.ic_star else R.drawable.ic_star_border)
        star.contentDescription = if (starred) "Unstar ${raid.name}" else "Star ${raid.name}"
        star.setOnClickListener {
            AlertRules.toggleStar(act, raid.name)
            onListsChanged()
            render()
        }
        loadSprite(raid.image, v.findViewById(R.id.raidSprite))
        return v
    }

    private fun loadSprite(url: String?, into: ImageView) {
        if (url == null) return
        sprites.get(url)?.let { into.setImageBitmap(it); return }
        into.tag = url
        act.lifecycleScope.launch {
            val bmp = withContext(Dispatchers.IO) {
                runCatching { URL(url).openStream().use { BitmapFactory.decodeStream(it) } }.getOrNull()
            } ?: return@launch
            sprites.put(url, bmp)
            if (into.tag == url) into.setImageBitmap(bmp)
        }
    }

    private fun tierOrder(t: String) = when {
        t.startsWith("5") -> 0
        t.startsWith("Mega") -> 1
        t.startsWith("3") -> 2
        else -> 3
    }

    private fun caption(s: String) = TextView(act).apply {
        text = s
        setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodySmall)
        setTextColor(attrColor(com.google.android.material.R.attr.colorOnSurfaceVariant))
    }

    private fun badge(s: String) = TextView(act).apply {
        text = s
        setBackgroundResource(R.drawable.alert_badge)
        setTextColor(0xFFFFFFFF.toInt())
        setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_LabelSmall)
        setTextColor(0xFFFFFFFF.toInt())
        setPadding(dp(8), dp(2), dp(8), dp(2))
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(4) }
    }

    private fun attrColor(attr: Int): Int {
        val tv = android.util.TypedValue()
        act.theme.resolveAttribute(attr, tv, true)
        return tv.data
    }

    private fun dp(v: Int) = (v * act.resources.displayMetrics.density).toInt()
}
