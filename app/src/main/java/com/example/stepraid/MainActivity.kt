package com.example.stepraid

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.app.TimePickerDialog
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import androidx.core.widget.doAfterTextChanged
import com.google.android.material.snackbar.Snackbar

class MainActivity : AppCompatActivity() {

    companion object { private const val POGO = "com.nianticlabs.pokemongo" }

    private lateinit var kmInput: EditText
    private lateinit var dailySwitch: MaterialSwitch
    private lateinit var spreadSwitch: MaterialSwitch
    private lateinit var raidsPanel: RaidsPanel
    private lateinit var tabLayout: TabLayout

    // Horizontal swipe anywhere on the screen moves to the next or previous tab.
    // Once a drag is clearly sideways, the views underneath get a cancel, so no button is tapped.
    private var downX = 0f
    private var downY = 0f
    private var swiping = false

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (!::tabLayout.isInitialized) return super.dispatchTouchEvent(ev)
        val density = resources.displayMetrics.density
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = ev.x; downY = ev.y; swiping = false }
            MotionEvent.ACTION_MOVE -> {
                val dx = ev.x - downX
                val dy = ev.y - downY
                if (!swiping && Math.abs(dx) > 24 * density && Math.abs(dx) > Math.abs(dy) * 1.5f) {
                    swiping = true
                    val cancel = MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL }
                    super.dispatchTouchEvent(cancel)
                    cancel.recycle()
                }
                if (swiping) return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (swiping) {
                swiping = false
                val dx = ev.x - downX
                if (ev.actionMasked == MotionEvent.ACTION_UP && Math.abs(dx) > 80 * density) {
                    val next = tabLayout.selectedTabPosition + if (dx < 0) 1 else -1
                    if (next in 0 until tabLayout.tabCount) tabLayout.getTabAt(next)?.select()
                }
                return true
            }
        }
        return super.dispatchTouchEvent(ev)
    }
    private lateinit var status: TextView
    private val tabMessages = mutableMapOf<Int, String>()
    private var statusJob: Job? = null
    private var windowStart = 8 * 60
    private var windowEnd = 22 * 60
    private var distanceWriting = false

    private fun report(tab: Int, message: String) {
        tabMessages[tab] = message
        refreshStatus()
    }

    private val hcPermissions = registerForActivityResult(
        PermissionController.createRequestPermissionResultContract()
    ) { refreshStatus(); checkPermissions() }

    private val pickVideo = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scanDex(uri)
    }

    private val notifPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { requestHealthConnect(); checkPermissions() }

    /** Screen capture prompt result: start recording, then open Pokémon GO. */
    private val captureConsent = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        val data = res.data
        if (res.resultCode != RESULT_OK || data == null) {
            report(2, "Screen recording was not allowed.")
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
        else report(2, "Recording. Pokémon GO was not found; open it yourself and scroll the Pokédex.")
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
            report(2, "Nothing was recorded. Try again and scroll the Pokédex before stopping.")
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
        for (id in listOf(R.id.dexRegular, R.id.dexMega, R.id.dexGmax, R.id.dexShadow, R.id.dexForms))
            findViewById<View>(id).isEnabled = !ScreenRecordService.isRecording
        // Shadow has no Pokédex section to scan; its list is filled by hand or by starring raids
        val scannable = Prefs.dexType(this).scannable || ScreenRecordService.isRecording
        for (id in listOf(R.id.scanBtn, R.id.scanFileBtn))
            findViewById<View>(id).visibility = if (scannable) View.VISIBLE else View.GONE
        // After a failed scan, the recording (kept until the next one) can be scanned again without re-recording
        findViewById<Button>(R.id.rescanBtn).apply {
            text = "Rescan last recording as $label"
            visibility = if (scannable && !ScreenRecordService.isRecording && Prefs.scanFailed(this@MainActivity) &&
                ScreenRecordService.outputFile(this@MainActivity).length() > 0) View.VISIBLE else View.GONE
        }
    }

    private fun updateDexLabels() {
        val d = Prefs.dexType(this)
        findViewById<Button>(R.id.clearBtn).text = "Clear ${d.label} list"
        findViewById<Button>(R.id.viewMissingBtn).text =
            "View and edit ${d.label} list (${Prefs.missing(this, d).size})"
        findViewById<TextView>(R.id.dexHint).text = when (d) {
            Dex.REGULAR -> "A scan puts every missing Pokémon on this list. Any form of them alerts (Shadow, regional)."
            Dex.MEGA -> "Open the Mega section of the Pokédex to scan. Only Mega and Primal raids of these alert."
            Dex.GMAX -> "Open the Gigantamax section of the Pokédex to scan. Only Gigantamax bosses of these alert."
            Dex.SHADOW -> "Open the Shadow section of the Pokédex to scan. Only Shadow raids of these alert."
            Dex.FORMS -> "Special legendary forms such as Black Kyurem or Crowned Sword Zacian. Add the ones you're missing; there is no scan for these."
        }
        updateScanButton()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == ScreenRecordService.ACTION_STOP_AND_SCAN) stopRecordingAndScan()
        debugRescan(intent)
        debugWatchTest(intent)
    }

    /** Debug builds only: `adb shell am start -n com.example.stepraid/.MainActivity --ez debugRescan true` rescans the last recording. */
    private fun debugRescan(intent: Intent?) {
        val debuggable = (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
        if (!debuggable || intent?.getBooleanExtra("debugRescan", false) != true) return
        intent.removeExtra("debugRescan")
        scanDex(Uri.fromFile(ScreenRecordService.outputFile(this)))
    }

    /** Debug builds only: `adb shell am start -n com.example.stepraid/.MainActivity --ez debugWatchTest true`. */
    private fun debugWatchTest(intent: Intent?) {
        val debuggable = (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
        if (!debuggable || intent?.getBooleanExtra("debugWatchTest", false) != true) return
        intent.removeExtra("debugWatchTest")
        lifecycleScope.launch {
            val msg = try { WatchWriter.selfTest(this@MainActivity) } catch (e: Exception) { "Watch self-test failed: ${e.message}" }
            android.util.Log.i("WatchWriter", msg)
            Toast.makeText(this@MainActivity, msg, Toast.LENGTH_LONG).show()
        }
    }

    override fun onResume() {
        super.onResume()
        updateDexLabels()
        // Live raids load whenever the app is opened (reuses data younger than 2 minutes)
        if (::raidsPanel.isInitialized) raidsPanel.refresh()
        // Permissions can be granted or revoked in system settings while we are away
        checkPermissions()
        findViewById<TextView>(R.id.watchTrialStatus).text = Prefs.watchTrialStatus(this)
        for (id in listOf(R.id.onceFeedback, R.id.todayFeedback, R.id.autoFeedback)) {
            findViewById<TextView>(id).apply { visibility = if (text.isEmpty()) View.GONE else View.VISIBLE }
        }
        refreshStatus()
        // Recording stopped from the system "stop sharing" control while we were in the background
        ScreenRecordService.takeStopped()?.let { scanDex(Uri.fromFile(it)) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        kmInput = findViewById(R.id.kmInput)
        status = findViewById(R.id.status)
        windowStart = savedInstanceState?.getInt("distanceWindowStart") ?: Prefs.windowStart(this)
        windowEnd = savedInstanceState?.getInt("distanceWindowEnd") ?: Prefs.windowEnd(this)

        val tabPages = listOf<View>(findViewById(R.id.tabDistance), findViewById(R.id.tabRaids), findViewById(R.id.tabDex))
        var shownTab = -1
        fun showTab(i: Int) {
            tabPages.forEachIndexed { j, v -> v.visibility = if (i == j) View.VISIBLE else View.GONE }
            // Slide the new page in from the side it came from
            if (shownTab >= 0 && shownTab != i) {
                val page = tabPages[i]
                page.translationX = (if (i > shownTab) 1 else -1) * page.width.coerceAtLeast(1) * 0.25f
                page.alpha = 0f
                page.animate().translationX(0f).alpha(1f).setDuration(180).start()
            }
            shownTab = i
            findViewById<View>(R.id.tabScroll).scrollTo(0, 0)
            if (i == 1 && ::raidsPanel.isInitialized) raidsPanel.refresh()
            refreshStatus()
            if (::dailySwitch.isInitialized) updateActionBar()
        }
        val tabs = findViewById<TabLayout>(R.id.tabs)
        tabLayout = tabs
        tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(t: TabLayout.Tab) { showTab(t.position); Prefs.setTab(this@MainActivity, t.position) }
            override fun onTabUnselected(t: TabLayout.Tab) {}
            override fun onTabReselected(t: TabLayout.Tab) {}
        })
        val startTab = Prefs.tab(this).coerceIn(0, tabPages.size - 1)
        tabs.getTabAt(startTab)?.select()
        showTab(startTab)

        kmInput.setText(Prefs.dailyKm(this).toString())

        // Daily and Spread are mutually exclusive; changes remain pending until Save.
        dailySwitch = findViewById(R.id.dailySwitch)
        spreadSwitch = findViewById(R.id.spreadSwitch)
        dailySwitch.isChecked = Prefs.mode(this) == "daily"
        spreadSwitch.isChecked = Prefs.mode(this) == "spread"
        updateRunOptions()
        dailySwitch.setOnCheckedChangeListener { _, on -> onRunSwitch(if (on) "daily" else null) }
        spreadSwitch.setOnCheckedChangeListener { _, on -> onRunSwitch(if (on) "spread" else null) }
        findViewById<EditText>(R.id.intervalInput).setText(Prefs.intervalMin(this).toString())
        findViewById<EditText>(R.id.strideInput).setText(Prefs.strideM(this).toString())
        // Save shows up only while one of these differs from what is saved
        listOf(kmInput, findViewById<EditText>(R.id.intervalInput), findViewById<EditText>(R.id.strideInput))
            .forEach { it.doAfterTextChanged { updateActionBar() } }

        val winStartBtn = findViewById<Button>(R.id.winStartBtn)
        val winEndBtn = findViewById<Button>(R.id.winEndBtn)
        fun fmt(m: Int) = "%02d:%02d".format(m / 60, m % 60)
        fun updateWindowLabels() {
            winStartBtn.text = "From ${fmt(windowStart)}"
            winEndBtn.text = "Until ${fmt(windowEnd)}"
        }
        updateWindowLabels()
        fun pick(current: Int, onPicked: (Int) -> Unit) =
            TimePickerDialog(this, { _, h, min -> onPicked(h * 60 + min); updateWindowLabels(); updateActionBar() },
                current / 60, current % 60, android.text.format.DateFormat.is24HourFormat(this)).show()
        winStartBtn.setOnClickListener { pick(windowStart) { windowStart = it } }
        winEndBtn.setOnClickListener { pick(windowEnd) { windowEnd = it } }

        findViewById<Button>(R.id.onceBtn).setOnClickListener {
            val km = findViewById<EditText>(R.id.onceKm).text.toString().toDoubleOrNull()
            val minuteInput = findViewById<EditText>(R.id.onceMinutes)
            val mins = minuteInput.text.toString().toLongOrNull()
            if (km == null || !km.isFinite() || km <= 0) {
                distanceFeedback(R.id.onceFeedback, "Enter a positive distance in km.")
                return@setOnClickListener
            }
            if (minuteInput.text.isNotBlank() && (mins == null || mins !in 1..MAX_ONCE_MINUTES)) {
                minuteInput.error = "Enter 1 to $MAX_ONCE_MINUTES minutes, or leave blank for automatic"
                distanceFeedback(R.id.onceFeedback, "Enter 1 to $MAX_ONCE_MINUTES minutes, or leave blank for automatic.")
                return@setOnClickListener
            }
            val n = Prefs.kmToSteps(this, km).coerceIn(1, 100000)
            val actualKm = n * Prefs.strideM(this).toDouble() / 1000
            writeDistance(R.id.onceBtn, R.id.onceFeedback, "Distance added successfully: %.3f km (%d steps).".format(actualKm, n)) {
                StepWriter.writeOnce(this, n, mins) { progress ->
                    distanceFeedback(R.id.onceFeedback, "One-time run in progress: $progress%.")
                }
            }
        }
        findViewById<Button>(R.id.historyBtn).setOnClickListener {
            startActivity(Intent(this, HealthHistoryActivity::class.java))
        }

        findViewById<Button>(R.id.scanBtn).setOnClickListener {
            if (ScreenRecordService.isRecording) stopRecordingAndScan() else startDexRecording()
        }
        findViewById<Button>(R.id.scanFileBtn).setOnClickListener { pickVideo.launch("video/*") }
        findViewById<Button>(R.id.rescanBtn).setOnClickListener {
            scanDex(Uri.fromFile(ScreenRecordService.outputFile(this)))
        }
        // Which dex the scan reads; each dex keeps its own missing list
        val dexToggle = findViewById<MaterialButtonToggleGroup>(R.id.dexToggle)
        val dexButtons = mapOf(
            Dex.REGULAR to R.id.dexRegular, Dex.MEGA to R.id.dexMega,
            Dex.GMAX to R.id.dexGmax, Dex.SHADOW to R.id.dexShadow, Dex.FORMS to R.id.dexForms
        )
        dexToggle.check(dexButtons.getValue(Prefs.dexType(this)))
        dexToggle.addOnButtonCheckedListener { _, id, checked ->
            if (!checked) return@addOnButtonCheckedListener
            Prefs.setDexType(this, dexButtons.entries.first { it.value == id }.key)
            updateDexLabels()
            refreshStatus()
        }
        updateDexLabels()

        findViewById<Button>(R.id.viewMissingBtn).setOnClickListener {
            MissingEditor.show(this, Prefs.dexType(this)) { updateDexLabels() }
        }

        findViewById<Button>(R.id.clearBtn).setOnClickListener {
            val d = Prefs.dexType(this)
            Prefs.setMissing(this, d, emptySet())
            Prefs.setScanSummary(this, d, "cleared")
            updateDexLabels()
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

        findViewById<Button>(R.id.saveBtn).setOnClickListener {
            if (save()) {
                currentFocus?.let {
                    it.clearFocus()
                    getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(it.windowToken, 0)
                }
            }
        }
        findViewById<Button>(R.id.permBtn).setOnClickListener { requestPermissions() }

        findViewById<Button>(R.id.stepsNowBtn).setOnClickListener {
            if (hasUnsavedChanges()) {
                distanceFeedback(R.id.todayFeedback, "Save your distance settings before writing today's distance.")
                return@setOnClickListener
            }
            val actualKm = Prefs.steps(this) * Prefs.strideM(this).toDouble() / 1000
            writeDistance(R.id.stepsNowBtn, R.id.todayFeedback, "Distance added successfully: %.3f km. Today's entry was updated.".format(actualKm)) {
                StepWriter.writeToday(this)
            }
        }

        raidsPanel = RaidsPanel(this) { updateDexLabels() }
        raidsPanel.setup()
        debugRescan(intent)
        debugWatchTest(intent)

        refreshStatus()
        if (intent?.action == ScreenRecordService.ACTION_STOP_AND_SCAN) stopRecordingAndScan()
    }

    private var scanning = false

    private fun scanDex(uri: android.net.Uri) {
        // One scan at a time: two would share the status line, and a new recording replaces the file being read
        if (scanning) { Toast.makeText(this, "A scan is already running", Toast.LENGTH_SHORT).show(); return }
        scanning = true
        lifecycleScope.launch {
            try {
                report(2, "Loading Pokédex list...")
                val type = Prefs.dexType(this@MainActivity)
                val dex = Species.dex(this@MainActivity)
                // Mega and Gigantamax: only numbers of Pokémon that have that form count
                val valid = if (type == Dex.MEGA || type == Dex.GMAX) {
                    val forms = Species.formSpecies(this@MainActivity, type)
                    dex.filterValues { it in forms }.keys
                } else null
                // Progress arrives on the scanning thread; views may only be touched on the main thread
                val r = DexScanner.scan(this@MainActivity, uri, type.fillGaps, valid) { msg ->
                    runOnUiThread { report(2, "${type.label} dex: $msg") }
                }
                if (r.read == 0) {
                    report(2, "No Pokédex numbers found in that video (${r.frames} frames). " +
                        "Record the ${type.label} Pokédex grid while scrolling slowly.")
                    return@launch
                }
                val keys = r.missing.mapNotNull { dex[it] }.map { Species.key(it) }.toSet()
                Prefs.setMissing(this@MainActivity, type, keys)
                val sample = r.missing.sorted().take(8).mapNotNull { dex[it] }.joinToString { Species.title(it) }
                val summary = if (type.fillGaps)
                    "#${r.low} to #${r.high}: ${r.read} read, ${r.caught.size} caught, " +
                        "${r.missing.size} on the list (${r.unread.size} unreadable counted as missing). " +
                        "First missing: $sample"
                else
                    "${r.read} read, ${r.caught.size} caught, ${r.missing.size} missing. First missing: $sample"
                Prefs.setScanSummary(this@MainActivity, type, summary)
                Prefs.setScanFailed(this@MainActivity, false)
                updateDexLabels()
                tabMessages.remove(2)
                refreshStatus()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                report(2, "Scan failed: ${e.message}")
                Prefs.setScanFailed(this@MainActivity, true)
                updateScanButton()
            } finally {
                scanning = false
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
        updateRunOptions()
        updateActionBar()
    }

    private fun updateRunOptions() {
        val mode = currentMode()
        findViewById<View>(R.id.runOptions).visibility = if (mode == "off") View.GONE else View.VISIBLE
        findViewById<View>(R.id.spreadOptions).visibility = if (mode == "spread") View.VISIBLE else View.GONE
        findViewById<View>(R.id.stepsNowBtn).visibility = if (mode == "daily") View.VISIBLE else View.GONE
    }

    private fun save(): Boolean {
        return try {
            val settings = DistanceSettings(
                currentMode(),
                kmInput.text.toString().toFloatOrNull() ?: error("Enter a valid daily distance"),
                findViewById<EditText>(R.id.intervalInput).text.toString().toIntOrNull() ?: error("Enter valid minutes between writes"),
                findViewById<EditText>(R.id.strideInput).text.toString().toFloatOrNull() ?: error("Enter a valid stride"),
                windowStart, windowEnd
            )
            Prefs.saveDistanceSettings(this, settings)
            Scheduler.schedule(this)
            updateActionBar()
            distanceFeedback(R.id.autoFeedback, "Saved successfully. Automatic reporting: ${settings.mode}.", notify = true)
            true
        } catch (e: Exception) {
            android.util.Log.e("MainActivity", "Distance settings could not be saved", e)
            distanceFeedback(R.id.autoFeedback, "Settings not saved: ${e.message ?: e.javaClass.simpleName}")
            false
        }
    }

    private fun distanceFeedback(id: Int, message: String, notify: Boolean = false) {
        findViewById<TextView>(id).apply { text = message; visibility = View.VISIBLE }
        report(0, message)
        if (notify && tabLayout.selectedTabPosition == 0) {
            Snackbar.make(findViewById(android.R.id.content), message, Snackbar.LENGTH_LONG).show()
        }
    }

    private fun writeDistance(buttonId: Int, feedbackId: Int, success: String, write: suspend () -> String?) {
        if (distanceWriting) return
        distanceWriting = true
        val button = findViewById<Button>(buttonId)
        val label = button.text
        button.text = "Adding distance..."
        for (id in listOf(R.id.onceBtn, R.id.stepsNowBtn)) findViewById<Button>(id).isEnabled = false
        distanceFeedback(feedbackId, "Adding distance to Health Connect...")
        lifecycleScope.launch {
            try {
                val error = write()
                check(error == null) { error.orEmpty() }
                distanceFeedback(feedbackId, success, notify = true)
                findViewById<TextView>(R.id.watchTrialStatus).text = Prefs.watchTrialStatus(this@MainActivity)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("MainActivity", "Distance write failed", e)
                distanceFeedback(feedbackId, "Distance write failed: ${e.message ?: e.javaClass.simpleName}", notify = true)
            } finally {
                distanceWriting = false
                button.text = label
                for (id in listOf(R.id.onceBtn, R.id.stepsNowBtn)) findViewById<Button>(id).isEnabled = true
            }
        }
    }

    private var permsMissing = false

    private fun hasUnsavedChanges(): Boolean {
        return kmInput.text.toString().toFloatOrNull() != Prefs.dailyKm(this) ||
            findViewById<EditText>(R.id.intervalInput).text.toString().toIntOrNull() != Prefs.intervalMin(this) ||
            findViewById<EditText>(R.id.strideInput).text.toString().toFloatOrNull() != Prefs.strideM(this) ||
            currentMode() != Prefs.mode(this) || windowStart != Prefs.windowStart(this) || windowEnd != Prefs.windowEnd(this)
    }

    /** The bottom bar holds Save (unsaved changes) and Grant permissions (something missing); it hides when neither applies. */
    private fun updateActionBar() {
        val changed = hasUnsavedChanges()
        val dirty = tabLayout.selectedTabPosition == 0 && changed
        val feedback = findViewById<TextView>(R.id.autoFeedback)
        val pendingMessage = "Unsaved changes. Tap Save changes to apply automatic reporting settings."
        if (changed) {
            feedback.text = pendingMessage
            feedback.visibility = View.VISIBLE
        } else if (feedback.text.toString() == pendingMessage) {
            feedback.text = ""
            feedback.visibility = View.GONE
        }
        val save = findViewById<Button>(R.id.saveBtn)
        val perm = findViewById<Button>(R.id.permBtn)
        save.visibility = if (dirty) View.VISIBLE else View.GONE
        perm.visibility = if (permsMissing) View.VISIBLE else View.GONE
        // Drop the gap between the buttons when only one is showing
        val both = dirty && permsMissing
        (save.layoutParams as ViewGroup.MarginLayoutParams).marginStart = if (both) dp(6) else 0
        (perm.layoutParams as ViewGroup.MarginLayoutParams).marginEnd = if (both) dp(6) else 0
        findViewById<View>(R.id.actionBar).visibility = if (dirty || permsMissing) View.VISIBLE else View.GONE
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun notificationsMissing() = Build.VERSION.SDK_INT >= 33 &&
        ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED

    /** Missing = notifications off, or Health Connect absent or without step and distance write access. */
    private fun checkPermissions() {
        lifecycleScope.launch {
            val hcMissing = if (HealthConnectClient.getSdkStatus(this@MainActivity) == HealthConnectClient.SDK_AVAILABLE) {
                !HealthConnectClient.getOrCreate(this@MainActivity)
                    .permissionController.getGrantedPermissions().containsAll(StepWriter.PERMISSIONS)
            } else true
            permsMissing = notificationsMissing() || hcMissing
            updateActionBar()
        }
    }

    /** Asks for notifications first, then Health Connect, one prompt at a time. */
    private fun requestPermissions() {
        if (notificationsMissing()) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        else requestHealthConnect()
    }

    private fun requestHealthConnect() {
        if (HealthConnectClient.getSdkStatus(this) == HealthConnectClient.SDK_AVAILABLE) {
            lifecycleScope.launch {
                val granted = HealthConnectClient.getOrCreate(this@MainActivity)
                    .permissionController.getGrantedPermissions()
                if (!granted.containsAll(StepWriter.PERMISSIONS)) hcPermissions.launch(StepWriter.PERMISSIONS)
                else refreshStatus()
            }
        } else {
            report(0, "Health Connect is missing. Install or update it from Google Play.")
            Toast.makeText(this, "Health Connect is missing. Install or update it from Google Play.", Toast.LENGTH_LONG).show()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("distanceWindowStart", windowStart)
        outState.putInt("distanceWindowEnd", windowEnd)
        super.onSaveInstanceState(outState)
    }

    private fun refreshStatus() {
        if (!::tabLayout.isInitialized) return
        statusJob?.cancel()
        val tab = tabLayout.selectedTabPosition.coerceAtLeast(0)
        statusJob = lifecycleScope.launch {
            val detail = when (tab) {
                0 -> {
                    val hc = try {
                        when (HealthConnectClient.getSdkStatus(this@MainActivity)) {
                            HealthConnectClient.SDK_AVAILABLE -> {
                                val granted = HealthConnectClient.getOrCreate(this@MainActivity)
                                    .permissionController.getGrantedPermissions()
                                if (granted.containsAll(StepWriter.PERMISSIONS)) "granted" else "not granted"
                            }
                            else -> "Health Connect unavailable"
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        android.util.Log.e("MainActivity", "Health Connect access check failed", e)
                        "Could not check access: ${e.message ?: e.javaClass.simpleName}"
                    }
                    "Health Connect write access: $hc\n" +
                        "Saved automatic run: ${Prefs.mode(this@MainActivity)}\n" +
                        "Last distance write: ${Prefs.lastStepWrite(this@MainActivity)}"
                }
                1 -> "Last raid check: ${Prefs.lastRaidCheck(this@MainActivity)}"
                else -> Dex.entries.joinToString("\n") { "${it.label} dex: ${Prefs.scanSummary(this@MainActivity, it)}" }
            }
            if (tabLayout.selectedTabPosition.coerceAtLeast(0) == tab) {
                status.text = listOfNotNull(tabMessages[tab], detail).joinToString("\n\n")
            }
        }
    }
}
