package com.example.stepraid

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.text.InputFilter
import android.text.InputType
import android.view.MotionEvent
import android.view.View
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.button.MaterialButtonToggleGroup
import kotlinx.coroutines.*
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.tileprovider.tilesource.XYTileSource
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.CopyrightOverlay

class SpoofingPanel(private val activity: AppCompatActivity) : DefaultLifecycleObserver {
    private val map = activity.findViewById<MapView>(R.id.gpsMap)
    private val status = activity.findViewById<TextView>(R.id.gpsStatus)
    private var selected: GpsPoint? = null
    private var marker: Marker? = null
    private var pending: (() -> Unit)? = null
    private var lastActive = GpsService.active
    private var lastFlying = false
    private var locating = false
    private val permission = activity.registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val action = pending
        pending = null
        if (GpsLocation.permitted(activity)) action?.invoke()
        else {
            status.text = "Precise location permission is required. Allow precise location in app settings."
            Toast.makeText(activity, status.text, Toast.LENGTH_LONG).show()
        }
    }

    fun setup() {
        refreshBackend()
        val mode = activity.findViewById<MaterialButtonToggleGroup>(R.id.gpsMode)
        mode.addOnButtonCheckedListener { _, id, checked ->
            if (checked) showMode(id)
        }
        showMode(mode.checkedButtonId)
        val movement = activity.findViewById<MaterialButtonToggleGroup>(R.id.gpsMovement)
        movement.check(if (Prefs.flyToWaypoint(activity)) R.id.gpsMoveFly else R.id.gpsMoveWalk)
        movement.addOnButtonCheckedListener { _, id, checked ->
            if (checked) {
                Prefs.setFlyToWaypoint(activity, id == R.id.gpsMoveFly)
                refreshMovement()
            }
        }
        map.setTileSource(XYTileSource(
            "PokePalOSM", 0, 19, 256, ".png",
            arrayOf("https://tile.openstreetmap.org/"), "\u00a9 OpenStreetMap contributors"
        ))
        map.setMultiTouchControls(true)
        map.controller.setZoom(3.0)
        map.overlays.add(MapEventsOverlay(object : MapEventsReceiver {
            override fun singleTapConfirmedHelper(p: GeoPoint?) = false
            override fun longPressHelper(p: GeoPoint?): Boolean {
                if (p == null) return false
                val point = GpsPoint(p.latitude, p.longitude)
                selected = point
                marker?.let { map.overlays.remove(it) }
                marker = Marker(map).apply { position = p; title = "Selected waypoint" }
                map.overlays.add(marker)
                activity.findViewById<TextView>(R.id.gpsPicked).text =
                    "Selected: %.6f, %.6f".format(p.latitude, p.longitude)
                map.invalidate()
                if (GpsService.flying) {
                    AlertDialog.Builder(activity)
                        .setTitle("Adjust Fly location")
                        .setMessage("Walk here at 4.7 km/h, then roam within 2 metres until Stop. You can select another point after arrival or while moving.")
                        .setPositiveButton("Walk here") { _, _ -> adjustFlight(point) }
                        .setNeutralButton("Save waypoint") { _, _ -> promptMapWaypoint(point) }
                        .setNegativeButton("Cancel", null)
                        .show()
                } else promptMapWaypoint(point)
                return true
            }
        }))
        map.overlays.add(CopyrightOverlay(activity))
        map.setOnTouchListener { view, event ->
            view.parent.requestDisallowInterceptTouchEvent(
                event.actionMasked != MotionEvent.ACTION_UP && event.actionMasked != MotionEvent.ACTION_CANCEL
            )
            false
        }
        refreshMovement()
        activity.lifecycle.addObserver(this)
        activity.findViewById<Button>(R.id.gpsSettings).setOnClickListener {
            openDeveloperOptions()
        }
        activity.findViewById<Button>(R.id.gpsCenter).setOnClickListener {
            realLocation { point ->
                map.controller.setZoom(16.0)
                map.controller.setCenter(GeoPoint(point.lat, point.lon))
            }
        }
        activity.findViewById<Button>(R.id.gpsSaveCurrent).setOnClickListener {
            val name = name(R.id.gpsWaypointName) ?: return@setOnClickListener
            realLocation { point -> saveWaypoint(name, point) }
        }
        activity.findViewById<Button>(R.id.gpsSaveMap).setOnClickListener {
            val point = selected
            if (point == null) {
                status.text = "Long-press the map to select a waypoint first"
                Toast.makeText(activity, status.text, Toast.LENGTH_LONG).show()
            } else promptMapWaypoint(point)
        }
        activity.findViewById<Button>(R.id.gpsAdjustFly).setOnClickListener {
            val point = selected
            if (point == null) {
                status.text = "Long-press the map to select a point first"
                Toast.makeText(activity, status.text, Toast.LENGTH_LONG).show()
            } else adjustFlight(point)
        }
        activity.findViewById<Button>(R.id.gpsCenterFly).setOnClickListener { centerFlight() }
        activity.findViewById<Button>(R.id.gpsTravel).setOnClickListener {
            val waypoint = activity.findViewById<Spinner>(R.id.gpsWaypoints).selectedItem as? GpsStore.Waypoint
            val minutes = activity.findViewById<EditText>(R.id.gpsStay).text.toString().toLongOrNull()
            val fly = Prefs.flyToWaypoint(activity)
            when {
                waypoint == null -> status.text = "Save and select a waypoint first"
                GpsService.flying -> adjustFlight(waypoint.point)
                fly -> start(Intent(activity, GpsService::class.java).setAction(GpsService.FLY)
                    .putExtra("lat", waypoint.point.lat).putExtra("lon", waypoint.point.lon))
                minutes == null || minutes !in 0..1440 -> status.text = "Enter a stay duration between 0 and 1,440 minutes"
                else -> start(Intent(activity, GpsService::class.java).setAction(GpsService.TRAVEL)
                    .putExtra("lat", waypoint.point.lat).putExtra("lon", waypoint.point.lon).putExtra("stayMs", minutes * 60_000))
            }
        }
        activity.findViewById<Button>(R.id.gpsRecord).setOnClickListener {
            val name = name(R.id.gpsWalkName) ?: return@setOnClickListener
            start(Intent(activity, GpsService::class.java).setAction(GpsService.RECORD).putExtra("name", name))
        }
        activity.findViewById<Button>(R.id.gpsReplay).setOnClickListener {
            val walk = activity.findViewById<Spinner>(R.id.gpsWalks).selectedItem as? GpsStore.Walk
            if (walk == null || walk.count < 2) status.text = "Select a recorded walk with at least two GPS fixes"
            else start(Intent(activity, GpsService::class.java).setAction(GpsService.REPLAY).putExtra("walk", walk.id))
        }
        activity.findViewById<Button>(R.id.gpsStop).setOnClickListener {
            if (GpsService.active) activity.startService(Intent(activity, GpsService::class.java).setAction(GpsService.STOP))
            else status.text = "No GPS session is running"
        }
        activity.lifecycleScope.launch {
            activity.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (isActive) {
                    if (GpsService.active || lastActive) {
                        status.text = GpsService.status(activity)
                        if (!GpsService.active && lastActive) task {
                            val walkId = GpsService.recordedWalkId(activity)
                            load(selectedWalkId = walkId)
                            if (walkId != null) {
                                Toast.makeText(activity, status.text, Toast.LENGTH_LONG).show()
                                activity.findViewById<ScrollView>(R.id.tabScroll).smoothScrollTo(0, 0)
                            }
                        }
                    }
                    refreshMovement()
                    lastActive = GpsService.active
                    delay(1_000)
                }
            }
        }
        status.text = GpsService.status(activity) +
            (if (!GpsService.active) "\nNo active session. Previously interrupted recordings may be partial." else "")
        task { load(selectedWalkId = GpsService.recordedWalkId(activity)) }
    }

    fun refreshBackend() {
        activity.findViewById<TextView>(R.id.gpsBackend).text =
            if (Prefs.rootedGps(activity)) "Backend: Rooted GPS; companion hook verification required. Data is still simulated."
            else "Backend: Android mock GPS (isMock=true)."
    }

    fun requestGpsPermissions() = permitted {
        Toast.makeText(activity, "Precise GPS permission granted", Toast.LENGTH_SHORT).show()
    }

    fun openDeveloperOptions() {
        try { activity.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)) }
        catch (e: android.content.ActivityNotFoundException) {
            status.text = "Developer options unavailable: ${e.message}"
            Toast.makeText(activity, status.text, Toast.LENGTH_LONG).show()
        }
    }

    private fun refreshMovement() {
        val flying = GpsService.flying
        val fly = Prefs.flyToWaypoint(activity)
        activity.findViewById<View>(R.id.gpsStay).visibility = if (fly || flying) View.GONE else View.VISIBLE
        activity.findViewById<View>(R.id.gpsAdjustFly).visibility = if (flying) View.VISIBLE else View.GONE
        activity.findViewById<View>(R.id.gpsCenterFly).visibility = if (flying) View.VISIBLE else View.GONE
        if (flying && !lastFlying) centerFlight()
        lastFlying = flying
        activity.findViewById<Button>(R.id.gpsTravel).text = when {
            flying -> "Walk Fly location to saved waypoint"
            fly -> "Fly to waypoint until Stop"
            else -> "Travel, roam, then return"
        }
        activity.findViewById<TextView>(R.id.gpsTravelHint).text = when {
            flying -> "Fly is active. Pick a saved waypoint or long-press another point in Map mode to walk there at 4.7 km/h, then roam within 2 metres until Stop. Keep adding or selecting waypoints after arrival."
            fly -> "Jumps instantly to the waypoint, then roams within 2 metres until Stop. During Fly, select another map point to walk there. Stop restores device location without a return walk."
            else -> "Starts at your fresh real location, walks directly at 4.7 km/h, roams within 2 metres during the timed stay, then returns. Generated locations may be rejected by other apps."
        }
    }

    private fun centerFlight() {
        val point = GpsService.flyPoint
        if (point == null) {
            status.text = "No active Fly location; start Fly first"
            Toast.makeText(activity, status.text, Toast.LENGTH_LONG).show()
            return
        }
        map.controller.setZoom(19.0)
        map.controller.setCenter(GeoPoint(point.lat, point.lon))
    }

    private fun adjustFlight(point: GpsPoint) {
        if (!GpsService.flying) {
            status.text = "Start Fly before adjusting its location"
            Toast.makeText(activity, status.text, Toast.LENGTH_LONG).show()
            return
        }
        task {
            activity.startService(Intent(activity, GpsService::class.java).setAction(GpsService.ADJUST_FLY)
                .putExtra("lat", point.lat).putExtra("lon", point.lon))
            status.text = "Requested walking adjustment; Fly will keep running after arrival"
            Toast.makeText(activity, status.text, Toast.LENGTH_SHORT).show()
        }
    }

    private fun showMode(id: Int) {
        val mapMode = id == R.id.gpsModeMap
        val waypointMode = id == R.id.gpsModeWaypoint
        val walkMode = id == R.id.gpsModeWalk
        for ((viewId, visible) in listOf(
            R.id.gpsMapControls to mapMode,
            R.id.gpsWaypointControls to (mapMode || waypointMode),
            R.id.gpsWaypointAddControls to (mapMode || waypointMode),
            R.id.gpsSaveCurrent to waypointMode,
            R.id.gpsWaypointName to waypointMode,
            R.id.gpsWalkControls to walkMode
        )) {
            activity.findViewById<View>(viewId).visibility = if (visible) View.VISIBLE else View.GONE
        }
    }

    private fun promptMapWaypoint(point: GpsPoint) {
        val input = EditText(activity).apply {
            hint = "Waypoint name"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            filters = arrayOf(InputFilter.LengthFilter(80))
            setSingleLine()
        }
        val dialog = AlertDialog.Builder(activity)
            .setTitle("Save map waypoint")
            .setMessage("%.6f, %.6f".format(point.lat, point.lon))
            .setView(input)
            .setPositiveButton("Save", null)
            .setNegativeButton("Cancel", null)
            .create()
        dialog.setOnShowListener {
            val save = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            val cancel = dialog.getButton(AlertDialog.BUTTON_NEGATIVE)
            save.setOnClickListener {
                val name = input.text.toString().trim()
                if (name.isEmpty()) {
                    input.error = "Enter a waypoint name"
                    return@setOnClickListener
                }
                save.isEnabled = false
                save.text = "Saving..."
                cancel.isEnabled = false
                dialog.setCancelable(false)
                task {
                    try {
                        saveWaypoint(name, point)
                        dialog.dismiss()
                    } finally {
                        save.isEnabled = true
                        save.text = "Save"
                        cancel.isEnabled = true
                        dialog.setCancelable(true)
                    }
                }
            }
        }
        dialog.show()
    }

    private fun name(id: Int): String? {
        val input = activity.findViewById<EditText>(id)
        val value = input.text.toString().trim()
        if (value.isEmpty()) {
            input.error = "Enter a name first"
            input.requestFocus()
            status.text = "Enter a name first"
            return null
        }
        return value
    }

    private fun permitted(action: () -> Unit) {
        if (GpsLocation.permitted(activity)) action()
        else {
            pending = action
            permission.launch(buildList {
                add(Manifest.permission.ACCESS_FINE_LOCATION)
                add(Manifest.permission.ACCESS_COARSE_LOCATION)
                if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
            }.toTypedArray())
        }
    }

    private fun realLocation(onFix: suspend (GpsPoint) -> Unit) {
        if (GpsService.active) { status.text = "Stop the active GPS session before requesting the real location"; return }
        if (locating) { status.text = "A real location request is already in progress"; return }
        permitted {
            task {
                locating = true
                val save = activity.findViewById<Button>(R.id.gpsSaveCurrent)
                val center = activity.findViewById<Button>(R.id.gpsCenter)
                val label = save.text
                save.isEnabled = false
                center.isEnabled = false
                save.text = "Please wait..."
                try {
                    status.text = "Waiting for a fresh real location (up to 45 seconds)"
                    val point = GpsLocation.fresh(activity)
                    status.text = "Real location received"
                    onFix(point)
                } finally {
                    locating = false
                    save.isEnabled = true
                    center.isEnabled = true
                    save.text = label
                }
            }
        }
    }

    private fun start(intent: Intent) {
        if (GpsService.active) { status.text = "Stop the current GPS session first"; return }
        permitted {
            try {
                ContextCompat.startForegroundService(activity, intent)
                status.text = "Starting GPS session"
                activity.findViewById<ScrollView>(R.id.tabScroll).smoothScrollTo(0, 0)
            } catch (e: Exception) {
                android.util.Log.e("SpoofingPanel", "Could not start GPS session", e)
                status.text = "Could not start GPS session: ${e.message ?: e.javaClass.simpleName}"
            }
        }
    }

    private suspend fun saveWaypoint(name: String, point: GpsPoint) {
        status.text = "Saving waypoint \"$name\""
        val id = withContext(Dispatchers.IO) { GpsStore(activity).use { it.addWaypoint(name, point) } }
        load(id)
        status.text = "Saved waypoint \"$name\""
        Toast.makeText(activity, status.text, Toast.LENGTH_SHORT).show()
        activity.findViewById<ScrollView>(R.id.tabScroll).smoothScrollTo(0, 0)
    }

    private suspend fun load(selectedWaypointId: Long? = null, selectedWalkId: Long? = null) {
        val (waypoints, walks) = withContext(Dispatchers.IO) {
            GpsStore(activity).use { it.waypoints() to it.walks() }
        }
        fun <T> fill(id: Int, entries: List<T>) {
            val spinner = activity.findViewById<Spinner>(id)
            val previous = spinner.selectedItem
            spinner.adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_dropdown_item, entries)
            entries.indexOf(previous).takeIf { it >= 0 }?.let { spinner.setSelection(it) }
        }
        fill(R.id.gpsWaypoints, waypoints)
        if (selectedWaypointId != null) {
            val index = waypoints.indexOfFirst { it.id == selectedWaypointId }
            check(index >= 0) { "Saved waypoint could not be loaded" }
            activity.findViewById<Spinner>(R.id.gpsWaypoints).setSelection(index)
        }
        fill(R.id.gpsWalks, walks)
        if (selectedWalkId != null) {
            val index = walks.indexOfFirst { it.id == selectedWalkId }
            check(index >= 0) { "Recorded walk could not be loaded" }
            activity.findViewById<Spinner>(R.id.gpsWalks).setSelection(index)
        }
    }

    private fun task(block: suspend () -> Unit) = activity.lifecycleScope.launch {
        try { block() }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            android.util.Log.e("SpoofingPanel", "GPS action failed", e)
            status.text = "GPS action failed: ${e.message ?: e.javaClass.simpleName}"
            Toast.makeText(activity, status.text, Toast.LENGTH_LONG).show()
        }
    }

    override fun onResume(owner: LifecycleOwner) { map.onResume() }
    override fun onPause(owner: LifecycleOwner) { map.onPause() }
    override fun onDestroy(owner: LifecycleOwner) { map.onDetach() }
}
