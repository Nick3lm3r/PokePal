package com.example.stepraid

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.app.TimePickerDialog
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.tabs.TabLayout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : AppCompatActivity() {

    companion object { private const val POGO = "com.nianticlabs.pokemongo" }

    private lateinit var kmInput: EditText
    private lateinit var dailySwitch: MaterialSwitch
    private lateinit var spreadSwitch: MaterialSwitch
    private lateinit var watchInput: EditText
    private lateinit var status: TextView

    private val hcPermissions = registerForActivityResult(
        PermissionController.createRequestPermissionResultContract()
    ) { refreshStatus() }

    private val pickVideo = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scanDex(uri)
    }

    private val notifPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { refreshStatus() }

    /** Screen capture prompt result: start recording, then open Pokémon GO. */
    private val captureConsent = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        val data = res.data
        if (res.resultCode != RESULT_OK || data == null) {
            status.text = "Screen recording was not allowed."
            return@registerForActivityResult
        }
        ContextCompat.startForegroundService(
            this,
            Intent(this, ScreenRecordService::class.java)
                .putExtra(ScreenRecordService.EXTRA_CODE, res.resultCode)
                .putExtra(ScreenRecordService.EXTRA_DATA, data)
        )
        val go = packageManager.getLaunchIntentForPackage(POGO)
        if (go != null) startActivity(go)
        else status.text = "Recording. Pokémon GO was not found; open it yourself and scroll the Pokédex."
        updateScanButton()
    }

    /** Asks for notifications first (the Stop and scan button lives there), then for screen capture. */
    private val notifThenCapture = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { launchCapturePrompt() }

    private fun launchCapturePrompt() {
        val mpm = getSystemService(MediaProjectionManager::class.java)
        captureConsent.launch(mpm.createScreenCaptureIntent())
    }

    private fun startDexRecording() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) notifThenCapture.launch(Manifest.permission.POST_NOTIFICATIONS)
        else launchCapturePrompt()
    }

    private fun stopRecordingAndScan() {
        val file = ScreenRecordService.instance?.finish() ?: ScreenRecordService.takeStopped()
        updateScanButton()
        if (file == null) {
            status.text = "Nothing was recorded. Try again and scroll the Pokédex before stopping."
            return
        }
        scanDex(Uri.fromFile(file))
    }

    private fun updateScanButton() {
        val label = Prefs.dexType(this).label
        findViewById<Button>(R.id.scanBtn).text =
            if (ScreenRecordService.isRecording) "Stop recording and scan"
            else "Scan $label Pokédex"
        // Don't let the dex change while a recording for it is running
        findViewById<MaterialButtonToggleGroup>(R.id.dexToggle).isEnabled = !ScreenRecordService.isRecording
        for (id in listOf(R.id.dexRegular, R.id.dexMega, R.id.dexGmax))
            findViewById<View>(id).isEnabled = !ScreenRecordService.isRecording
    }

    private fun updateDexLabels() {
        val d = Prefs.dexType(this)
        findViewById<Button>(R.id.clearBtn).text = "Clear ${d.label} list"
        findViewById<TextView>(R.id.dexHint).text = when (d) {
            Dex.REGULAR -> "Missing Pokémon alert for any form of that species in raids."
            Dex.MEGA -> "Open the Mega section of the Pokédex. Missing Megas alert only for Mega raids."
            Dex.GMAX -> "Open the Gigantamax section of the Pokédex. Missing ones alert only when a Gigantamax boss is listed."
        }
        updateScanButton()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == ScreenRecordService.ACTION_STOP_AND_SCAN) stopRecordingAndScan()
    }

    override fun onResume() {
        super.onResume()
        updateScanButton()
        // Recording stopped from the system "stop sharing" control while we were in the background
        ScreenRecordService.takeStopped()?.let { scanDex(Uri.fromFile(it)) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        kmInput = findViewById(R.id.kmInput)
        watchInput = findViewById(R.id.watchInput)
        status = findViewById(R.id.status)

        val tabPages = listOf<View>(findViewById(R.id.tabDistance), findViewById(R.id.tabRaids), findViewById(R.id.tabDex))
        fun showTab(i: Int) { tabPages.forEachIndexed { j, v -> v.visibility = if (i == j) View.VISIBLE else View.GONE } }
        val tabs = findViewById<TabLayout>(R.id.tabs)
        tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(t: TabLayout.Tab) { showTab(t.position); Prefs.setTab(this@MainActivity, t.position) }
            override fun onTabUnselected(t: TabLayout.Tab) {}
            override fun onTabReselected(t: TabLayout.Tab) {}
        })
        val startTab = Prefs.tab(this).coerceIn(0, tabPages.size - 1)
        tabs.getTabAt(startTab)?.select()
        showTab(startTab)

        kmInput.setText(Prefs.dailyKm(this).toString())
        watchInput.setText(Prefs.watch(this).joinToString(", "))

        // Daily and Spread runs: at most one on. Flipping a switch saves and schedules immediately.
        dailySwitch = findViewById(R.id.dailySwitch)
        spreadSwitch = findViewById(R.id.spreadSwitch)
        dailySwitch.isChecked = Prefs.mode(this) == "daily"
        spreadSwitch.isChecked = Prefs.mode(this) == "spread"
        updateRunOptions()
        dailySwitch.setOnCheckedChangeListener { _, on -> onRunSwitch(if (on) "daily" else null) }
        spreadSwitch.setOnCheckedChangeListener { _, on -> onRunSwitch(if (on) "spread" else null) }

        findViewById<EditText>(R.id.intervalInput).setText(Prefs.intervalMin(this).toString())
        findViewById<EditText>(R.id.strideInput).setText(Prefs.strideM(this).toString())

        val winStartBtn = findViewById<Button>(R.id.winStartBtn)
        val winEndBtn = findViewById<Button>(R.id.winEndBtn)
        fun fmt(m: Int) = "%02d:%02d".format(m / 60, m % 60)
        fun updateWindowLabels() {
            winStartBtn.text = "From ${fmt(Prefs.windowStart(this))}"
            winEndBtn.text = "Until ${fmt(Prefs.windowEnd(this))}"
        }
        updateWindowLabels()
        fun pick(current: Int, onPicked: (Int) -> Unit) =
            TimePickerDialog(this, { _, h, min -> onPicked(h * 60 + min); updateWindowLabels() },
                current / 60, current % 60, android.text.format.DateFormat.is24HourFormat(this)).show()
        winStartBtn.setOnClickListener { pick(Prefs.windowStart(this)) { Prefs.setWindowStart(this, it) } }
        winEndBtn.setOnClickListener { pick(Prefs.windowEnd(this)) { Prefs.setWindowEnd(this, it) } }

        findViewById<Button>(R.id.onceBtn).setOnClickListener {
            val km = findViewById<EditText>(R.id.onceKm).text.toString().toDoubleOrNull()
            val mins = findViewById<EditText>(R.id.onceMinutes).text.toString().toLongOrNull()
            if (km == null || km <= 0) { status.text = "Enter how many km to add."; return@setOnClickListener }
            save()
            val n = Prefs.kmToSteps(this, km).coerceIn(1, 100000)
            lifecycleScope.launch {
                val err = try { StepWriter.writeOnce(this@MainActivity, n, mins) } catch (e: Exception) { e.message }
                status.text = err?.let { "One-time write failed: $it" } ?: "Added $km km."
                refreshStatus(keep = true)
            }
        }

        findViewById<Button>(R.id.scanBtn).setOnClickListener {
            if (ScreenRecordService.isRecording) stopRecordingAndScan() else startDexRecording()
        }
        findViewById<Button>(R.id.scanFileBtn).setOnClickListener { pickVideo.launch("video/*") }
        // Which dex the scan reads; each dex keeps its own missing list
        val dexToggle = findViewById<MaterialButtonToggleGroup>(R.id.dexToggle)
        val dexButtons = mapOf(Dex.REGULAR to R.id.dexRegular, Dex.MEGA to R.id.dexMega, Dex.GMAX to R.id.dexGmax)
        dexToggle.check(dexButtons.getValue(Prefs.dexType(this)))
        dexToggle.addOnButtonCheckedListener { _, id, checked ->
            if (!checked) return@addOnButtonCheckedListener
            Prefs.setDexType(this, dexButtons.entries.first { it.value == id }.key)
            updateDexLabels()
            refreshStatus()
        }
        updateDexLabels()

        findViewById<Button>(R.id.clearBtn).setOnClickListener {
            val d = Prefs.dexType(this)
            Prefs.setMissing(this, d, emptySet())
            Prefs.setScanSummary(this, d, "cleared")
            refreshStatus()
        }

        val timeBtn = findViewById<Button>(R.id.timeBtn)
        fun updateTimeLabel() {
            val m = Prefs.raidMinuteOfDay(this)
            timeBtn.text = "Check and notify at %02d:%02d".format(m / 60, m % 60)
        }
        updateTimeLabel()
        timeBtn.setOnClickListener {
            val m = Prefs.raidMinuteOfDay(this)
            TimePickerDialog(this, { _, h, min ->
                Prefs.setRaidMinuteOfDay(this, h * 60 + min)
                updateTimeLabel()
                Scheduler.schedule(this)
                refreshStatus()
            }, m / 60, m % 60, android.text.format.DateFormat.is24HourFormat(this)).show()
        }

        findViewById<Button>(R.id.saveBtn).setOnClickListener { save(); Scheduler.schedule(this); refreshStatus() }
        findViewById<Button>(R.id.permBtn).setOnClickListener { requestPermissions() }

        findViewById<Button>(R.id.stepsNowBtn).setOnClickListener {
            save()
            lifecycleScope.launch {
                val err = try { StepWriter.writeToday(this@MainActivity) } catch (e: Exception) { e.message }
                status.text = err?.let { "Distance write failed: $it" } ?: "Today's distance written."
                refreshStatus(keep = true)
            }
        }

        findViewById<Button>(R.id.raidNowBtn).setOnClickListener {
            save()
            lifecycleScope.launch {
                status.text = "Checking raids..."
                val msg = withContext(Dispatchers.IO) {
                    try {
                        val watch = Prefs.watch(this@MainActivity).map { it.lowercase() }
                        val all = RaidChecker.fetch()
                        val missing = Prefs.missing(this@MainActivity)
                        val matches = all.filter { r -> RaidChecker.isWatched(r.name, watch, missing) }
                        val up = UpcomingChecker.fetch().filter { it.start.isAfter(java.time.LocalDateTime.now()) }
                        "Live now (${all.size} raids). Watchlist matches: " +
                            (if (matches.isEmpty()) "none" else matches.joinToString { "${it.name} (${it.tier})" }) +
                            "\n\nUpcoming:\n" +
                            up.joinToString("\n") { (if (it.matches(watch, missing)) "* " else "  ") + it.name + "\n    " + it.whenText() }
                    } catch (e: Exception) { "Raid check failed: ${e.message}" }
                }
                status.text = msg
            }
        }

        refreshStatus()
        if (intent?.action == ScreenRecordService.ACTION_STOP_AND_SCAN) stopRecordingAndScan()
    }

    private fun scanDex(uri: android.net.Uri) {
        lifecycleScope.launch {
            try {
                status.text = "Loading Pokédex list..."
                val type = Prefs.dexType(this@MainActivity)
                val dex = Species.dex(this@MainActivity)
                val r = DexScanner.scan(this@MainActivity, uri, type.fillGaps) { status.text = "${type.label} dex: $it" }
                if (r.read == 0) {
                    status.text = "No Pokédex numbers found in that video (${r.frames} frames). " +
                        "Record the ${type.label} Pokédex grid while scrolling slowly."
                    return@launch
                }
                val keys = r.missing.mapNotNull { dex[it] }.map { Species.key(it) }.toSet()
                Prefs.setMissing(this@MainActivity, type, keys)
                val sample = r.missing.sorted().take(8).mapNotNull { dex[it] }.joinToString { Species.title(it) }
                val summary = if (type.fillGaps)
                    "#${r.low} to #${r.high}: ${r.read} read, ${r.caught.size} caught, " +
                        "${r.missing.size} on watchlist (${r.unread.size} unreadable counted as missing). " +
                        "First missing: $sample"
                else
                    "${r.read} read, ${r.caught.size} caught, ${r.missing.size} missing. First missing: $sample"
                Prefs.setScanSummary(this@MainActivity, type, summary)
                refreshStatus()
            } catch (e: Exception) {
                status.text = "Scan failed: ${e.message}"
            }
        }
    }

    private var switching = false

    private fun currentMode() = when {
        dailySwitch.isChecked -> "daily"
        spreadSwitch.isChecked -> "spread"
        else -> "off"
    }

    /** [turnedOn] is the run just switched on, or null when a run was switched off. */
    private fun onRunSwitch(turnedOn: String?) {
        if (switching) return
        switching = true
        if (turnedOn == "daily") spreadSwitch.isChecked = false
        if (turnedOn == "spread") dailySwitch.isChecked = false
        switching = false
        save()
        Scheduler.schedule(this)
        updateRunOptions()
        status.text = when (currentMode()) {
            "daily" -> "Daily run on. It writes around 22:00 every day."
            "spread" -> "Spread run on. It writes every ${Prefs.intervalMin(this)} min inside the window."
            else -> "Automatic runs off. One-time entries still work."
        }
        refreshStatus(keep = true)
    }

    private fun updateRunOptions() {
        val mode = currentMode()
        findViewById<View>(R.id.runOptions).visibility = if (mode == "off") View.GONE else View.VISIBLE
        findViewById<View>(R.id.spreadOptions).visibility = if (mode == "spread") View.VISIBLE else View.GONE
        findViewById<View>(R.id.stepsNowBtn).visibility = if (mode == "daily") View.VISIBLE else View.GONE
    }

    private fun save() {
        kmInput.text.toString().toFloatOrNull()?.let { Prefs.setDailyKm(this, it) }
        Prefs.setMode(this, currentMode())
        findViewById<EditText>(R.id.intervalInput).text.toString().toIntOrNull()
            ?.let { Prefs.setIntervalMin(this, it) }
        findViewById<EditText>(R.id.strideInput).text.toString().toFloatOrNull()
            ?.let { Prefs.setStrideM(this, it) }
        Prefs.setWatch(
            this,
            watchInput.text.toString().split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        )
    }

    private fun requestPermissions() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (HealthConnectClient.getSdkStatus(this) == HealthConnectClient.SDK_AVAILABLE) {
            hcPermissions.launch(StepWriter.PERMISSIONS)
        } else {
            status.text = "Health Connect is missing. Install or update it from Google Play."
        }
    }

    private fun refreshStatus(keep: Boolean = false) {
        lifecycleScope.launch {
            val hc = when (HealthConnectClient.getSdkStatus(this@MainActivity)) {
                HealthConnectClient.SDK_AVAILABLE -> {
                    val g = HealthConnectClient.getOrCreate(this@MainActivity)
                        .permissionController.getGrantedPermissions()
                    if (g.containsAll(StepWriter.PERMISSIONS)) "granted" else "not granted"
                }
                else -> "Health Connect unavailable"
            }
            if (!keep) status.text = ""
            status.append(
                (if (status.text.isEmpty()) "" else "\n\n") +
                    "Health Connect access: $hc\n" +
                    "Automatic run: ${when (Prefs.mode(this@MainActivity)) { "daily" -> "daily"; "spread" -> "spread"; else -> "off" }}\n" +
                    "Last distance write: ${Prefs.lastStepWrite(this@MainActivity)}\n" +
                    Dex.entries.joinToString("") { "${it.label} dex: ${Prefs.scanSummary(this@MainActivity, it)}\n" } +
                    "Last raid check: ${Prefs.lastRaidCheck(this@MainActivity)}"
            )
        }
    }
}
