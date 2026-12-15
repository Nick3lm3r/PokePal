package com.example.stepraid

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.HealthConnectFeatures
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class HealthHistoryActivity : AppCompatActivity() {
    private val entries = mutableListOf<HealthHistoryReader.Entry>()
    private var reader: HealthHistoryReader? = null
    private var job: Job? = null
    private var loading = false
    private var permissionDenied = false
    private lateinit var status: TextView
    private fun sourceName(pkg: String) = if (pkg == packageName) "PokePal" else pkg
    private val activeRunHandler = Handler(Looper.getMainLooper())
    private val activeRunUpdater = object : Runnable {
        override fun run() {
            renderActiveRuns()
            activeRunHandler.postDelayed(this, 15_000)
        }
    }

    private val dates = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss XXX").withZone(ZoneId.systemDefault())
    private val permission = registerForActivityResult(PermissionController.createRequestPermissionResultContract()) { granted ->
        permissionDenied = !granted.containsAll(HealthHistoryReader.READ_PERMISSIONS)
        refresh()
    }
    private val adapter = object : RecyclerView.Adapter<Row>() {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Row(TextView(parent.context).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            val pad = (16 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, pad)
            minHeight = (64 * resources.displayMetrics.density).toInt()
            setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyMedium)
            isFocusable = true
        })
        override fun getItemCount() = entries.size
        override fun onBindViewHolder(holder: Row, position: Int) {
            val entry = entries[position]
            holder.text.text = "${entry.title}\n${dates.format(entry.start)} → ${dates.format(entry.end)}\nSource: ${sourceName(entry.metadata.dataOrigin.packageName)}"
            holder.text.setOnClickListener { showDetails(entry) }
        }
    }
    private class Row(val text: TextView) : RecyclerView.ViewHolder(text)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_health_history)
        status = findViewById(R.id.historyStatus)
        findViewById<RecyclerView>(R.id.historyRecords).apply {
            layoutManager = LinearLayoutManager(this@HealthHistoryActivity)
            adapter = this@HealthHistoryActivity.adapter
        }
        findViewById<Button>(R.id.historyBack).setOnClickListener { finish() }
        findViewById<Button>(R.id.historyRefresh).setOnClickListener { refresh() }
        findViewById<Button>(R.id.historyMore).setOnClickListener { loadMore() }
        findViewById<Button>(R.id.historyPermission).setOnClickListener {
            if (HealthConnectClient.getSdkStatus(this) != HealthConnectClient.SDK_AVAILABLE) {
                status.text = "Health Connect is unavailable. Install or update it before granting history access."
                return@setOnClickListener
            }
            val client = HealthConnectClient.getOrCreate(this)
            permission.launch(HealthHistoryReader.READ_PERMISSIONS + if (supportsOlderHistory(client)) {
                setOf(HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY)
            } else emptySet())
        }
    }

    override fun onResume() {
        super.onResume()
        activeRunHandler.post(activeRunUpdater)
        refresh()
    }

    override fun onPause() {
        activeRunHandler.removeCallbacks(activeRunUpdater)
        super.onPause()
    }

    override fun onStop() {
        job?.cancel()
        super.onStop()
    }

    private fun supportsOlderHistory(client: HealthConnectClient) =
        client.features.getFeatureStatus(HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_HISTORY) ==
            HealthConnectFeatures.FEATURE_STATUS_AVAILABLE

    private fun refresh() {
        if (loading) return
        renderActiveRuns()
        reader = null
        val count = entries.size
        entries.clear()
        adapter.notifyItemRangeRemoved(0, count)
        findViewById<View>(R.id.historyMore).visibility = View.GONE
        runRead {
            if (HealthConnectClient.getSdkStatus(this@HealthHistoryActivity) != HealthConnectClient.SDK_AVAILABLE) {
                status.text = "Health Connect is unavailable. Install or update it to view history."
                return@runRead
            }

            val client = HealthConnectClient.getOrCreate(this@HealthHistoryActivity)
            val granted = client.permissionController.getGrantedPermissions()
            val canRead = granted.containsAll(HealthHistoryReader.READ_PERMISSIONS)
            val older = HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY in granted
            findViewById<Button>(R.id.historyPermission).apply {
                visibility = if (!canRead || (!older && supportsOlderHistory(client))) View.VISIBLE else View.GONE
                text = if (canRead) "Allow older history" else "Allow history access"
            }
            findViewById<TextView>(R.id.historyAccess).text = if (older) "All available steps and distance history."
                else "Limited to the last 30 days. Older records require additional history permission and a supported Health Connect version."
            if (!canRead) {
                status.text = if (permissionDenied) "Read access was not granted. Allow steps and distance access to view all sources."
                    else "Allow read access to view your history. This does not change write permissions or add records."
                return@runRead
            }
            val end = Instant.now()
            val range = if (older) TimeRangeFilter.before(end)
                else TimeRangeFilter.between(end.minus(30, ChronoUnit.DAYS), end)
            reader = HealthHistoryReader(client, range)
            appendPage()
        }
    }

    private fun renderActiveRuns() {
        val view = findViewById<TextView>(R.id.historyActiveRun)
        val active = Prefs.activeRuns(this).filter { it.plannedEnd.isAfter(Instant.now()) }
        view.visibility = if (active.isEmpty()) View.GONE else View.VISIBLE
        view.text = active.joinToString("\n\n") { run ->
            val name = if (run.mode == "spread") "Spread" else "One-time"
            val percent = if (run.targetSteps > 0) run.loggedSteps * 100 / run.targetSteps else 100
            "$name run in progress ($percent%)\n" +
                "Target: %.3f km (%d steps)\n".format(run.targetDistanceM / 1000, run.targetSteps) +
                "Logged so far: %.3f km (%d steps)\n".format(run.loggedDistanceM / 1000, run.loggedSteps) +
                "Started: ${dates.format(run.startedAt)}\nExpected finish: ${dates.format(run.plannedEnd)}\n" +
                "In-app run status; logged portions appear separately in Health Connect history."
        }
    }

    private fun loadMore() {
        if (loading) return
        runRead { appendPage() }
    }

    private fun runRead(block: suspend () -> Unit) {
        loading = true
        status.text = "Loading history..."
        findViewById<Button>(R.id.historyMore).isEnabled = false
        findViewById<Button>(R.id.historyRefresh).isEnabled = false
        job = lifecycleScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("HealthHistory", "Could not read history (${e.javaClass.simpleName})")
                status.text = "Could not read history: ${e.message ?: e.javaClass.simpleName}. Check read permissions, then retry."
            } finally {
                loading = false
                findViewById<Button>(R.id.historyMore).isEnabled = true
                findViewById<Button>(R.id.historyRefresh).isEnabled = true
            }
        }
    }

    private suspend fun appendPage() {
        val source = checkNotNull(reader) { "Refresh history before loading more" }
        val page = source.nextPage()
        val start = entries.size
        entries += page
        adapter.notifyItemRangeInserted(start, page.size)
        findViewById<View>(R.id.historyMore).visibility = if (source.hasMore) View.VISIBLE else View.GONE
        status.text = when {
            entries.isEmpty() -> "No steps or distance records in the accessible history."
            source.hasMore -> "${entries.size} raw records loaded. Load more to continue."
            else -> "${entries.size} raw records loaded. End of accessible history."
        }
    }

    private fun showDetails(entry: HealthHistoryReader.Entry) {
        val metadata = entry.metadata
        val device = metadata.device
        val method = when (metadata.recordingMethod) {
            Metadata.RECORDING_METHOD_AUTOMATICALLY_RECORDED -> "Automatically recorded"
            Metadata.RECORDING_METHOD_ACTIVELY_RECORDED -> "Actively recorded"
            Metadata.RECORDING_METHOD_MANUAL_ENTRY -> "Manual entry"
            else -> "Unknown (${metadata.recordingMethod})"
        }
        val deviceType = when (device?.type) {
            null -> "Not supplied"
            Device.TYPE_WATCH -> "Watch"
            Device.TYPE_PHONE -> "Phone"
            else -> "Type ${device.type}"
        }
        val details = "${entry.title}\nStart: ${dates.format(entry.start)}\nEnd: ${dates.format(entry.end)}\n" +
            "Source: ${sourceName(metadata.dataOrigin.packageName)}\nRecording: $method\n" +
            "Device: $deviceType; ${device?.manufacturer.orEmpty()} ${device?.model.orEmpty()}\n" +
            "Record ID: ${metadata.id}\nClient ID: ${metadata.clientRecordId ?: "Not supplied"}\n" +
            "Client version: ${metadata.clientRecordVersion}\nLast modified: ${metadata.lastModifiedTime}\n\n" +
            "These are raw records. Overlapping records from different sources must not be added together as an activity total."
        val text = TextView(this).apply {
            this.text = details
            setTextIsSelectable(true)
            val pad = (24 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, pad)
        }
        AlertDialog.Builder(this).setTitle("Health Connect record")
            .setView(ScrollView(this).apply { addView(text) }).setPositiveButton("Done", null).show()
    }
}
