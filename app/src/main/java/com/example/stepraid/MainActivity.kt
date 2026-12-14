package com.example.stepraid

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.app.TimePickerDialog
import android.widget.Button
import android.widget.EditText
import android.widget.RadioGroup
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : AppCompatActivity() {

    companion object { private const val POGO = "com.nianticlabs.pokemongo" }

    private lateinit var stepsInput: EditText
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
        findViewById<Button>(R.id.scanBtn).text =
            if (ScreenRecordService.isRecording) "Stop recording and scan"
            else "Scan Pokédex (opens Pokémon GO and records the screen)"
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

        stepsInput = findViewById(R.id.stepsInput)
        watchInput = findViewById(R.id.watchInput)
        status = findViewById(R.id.status)

        stepsInput.setText(Prefs.steps(this).toString())
        watchInput.setText(Prefs.watch(this).joinToString(", "))

        val modeGroup = findViewById<RadioGroup>(R.id.modeGroup)
        modeGroup.check(
            when (Prefs.mode(this)) { "spread" -> R.id.modeSpread; "off" -> R.id.modeOff; else -> R.id.modeDaily }
        )
        findViewById<EditText>(R.id.intervalInput).setText(Prefs.intervalMin(this).toString())
        findViewById<EditText>(R.id.strideInput).setText(Prefs.strideM(this).toString())

        val winStartBtn = findViewById<Button>(R.id.winStartBtn)
        val winEndBtn = findViewById<Button>(R.id.winEndBtn)
        fun fmt(m: Int) = "%02d:%02d".format(m / 60, m % 60)
        fun updateWindowLabels() {
            winStartBtn.text = "Spread window starts: ${fmt(Prefs.windowStart(this))}"
            winEndBtn.text = "Spread window ends: ${fmt(Prefs.windowEnd(this))}"
        }
        updateWindowLabels()
        fun pick(current: Int, onPicked: (Int) -> Unit) =
            TimePickerDialog(this, { _, h, min -> onPicked(h * 60 + min); updateWindowLabels() },
                current / 60, current % 60, android.text.format.DateFormat.is24HourFormat(this)).show()
        winStartBtn.setOnClickListener { pick(Prefs.windowStart(this)) { Prefs.setWindowStart(this, it) } }
        winEndBtn.setOnClickListener { pick(Prefs.windowEnd(this)) { Prefs.setWindowEnd(this, it) } }

        findViewById<Button>(R.id.onceBtn).setOnClickListener {
            val n = findViewById<EditText>(R.id.onceSteps).text.toString().toLongOrNull()
            val mins = findViewById<EditText>(R.id.onceMinutes).text.toString().toLongOrNull()
            if (n == null || n < 1) { status.text = "Enter how many steps to add."; return@setOnClickListener }
            save()
            lifecycleScope.launch {
                val err = try { StepWriter.writeOnce(this@MainActivity, n.coerceAtMost(100000), mins) } catch (e: Exception) { e.message }
                status.text = err?.let { "One-time write failed: $it" } ?: "Added $n steps."
                refreshStatus(keep = true)
            }
        }

        findViewById<Button>(R.id.scanBtn).setOnClickListener {
            if (ScreenRecordService.isRecording) stopRecordingAndScan() else startDexRecording()
        }
        findViewById<Button>(R.id.scanFileBtn).setOnClickListener { pickVideo.launch("video/*") }
        findViewById<Button>(R.id.clearBtn).setOnClickListener {
            Prefs.setMissing(this, emptySet())
            Prefs.setScanSummary(this, "cleared")
            refreshStatus()
        }

        val timeBtn = findViewById<Button>(R.id.timeBtn)
        fun updateTimeLabel() {
            val m = Prefs.raidMinuteOfDay(this)
            timeBtn.text = "Daily raid check and notification time: %02d:%02d".format(m / 60, m % 60)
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
                status.text = err?.let { "Step write failed: $it" } ?: "Steps written."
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
                val dex = Species.dex(this@MainActivity)
                val r = DexScanner.scan(this@MainActivity, uri) { status.text = it }
                if (r.read == 0) {
                    status.text = "No Pokédex numbers found in that video (${r.frames} frames). " +
                        "Record the Pokédex grid while scrolling slowly."
                    return@launch
                }
                val keys = r.missing.mapNotNull { dex[it] }.map { Species.key(it) }.toSet()
                Prefs.setMissing(this@MainActivity, keys)
                val sample = r.missing.sorted().take(8).mapNotNull { dex[it] }.joinToString { Species.title(it) }
                val summary = "#${r.low} to #${r.high}: ${r.read} read, ${r.caught.size} caught, " +
                    "${r.missing.size} on watchlist (${r.unread.size} unreadable counted as missing). " +
                    "First missing: $sample"
                Prefs.setScanSummary(this@MainActivity, summary)
                refreshStatus()
            } catch (e: Exception) {
                status.text = "Scan failed: ${e.message}"
            }
        }
    }

    private fun save() {
        Prefs.setSteps(this, stepsInput.text.toString().toLongOrNull()?.coerceIn(1, 100000) ?: 8000)
        Prefs.setMode(
            this,
            when (findViewById<RadioGroup>(R.id.modeGroup).checkedRadioButtonId) {
                R.id.modeSpread -> "spread"; R.id.modeOff -> "off"; else -> "daily"
            }
        )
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
                    "Health Connect steps permission: $hc\n" +
                    "Pokédex scan: ${Prefs.scanSummary(this@MainActivity)}\n" +
                    "Last step write: ${Prefs.lastStepWrite(this@MainActivity)}\n" +
                    "Last raid check: ${Prefs.lastRaidCheck(this@MainActivity)}"
            )
        }
    }
}
