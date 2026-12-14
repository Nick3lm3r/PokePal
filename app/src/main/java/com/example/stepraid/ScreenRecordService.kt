package com.example.stepraid

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import java.io.File

/**
 * Records the screen to a file while the user scrolls the Pokédex in Pokémon GO.
 * Started with the result of the screen capture prompt. Stopped from the notification
 * ("Stop and scan"), which opens MainActivity, or from the scan button in MainActivity.
 */
class ScreenRecordService : Service() {

    companion object {
        const val EXTRA_CODE = "code"
        const val EXTRA_DATA = "data"
        const val ACTION_STOP_AND_SCAN = "com.example.stepraid.STOP_AND_SCAN"
        private const val NOTIF_ID = 10
        private const val CHANNEL = "recording"

        @Volatile var instance: ScreenRecordService? = null
            private set

        val isRecording get() = instance != null

        /** A recording that was stopped by the system, not by us, and still needs scanning. */
        @Volatile private var stopped: File? = null

        fun takeStopped(): File? = stopped.also { stopped = null }

        fun outputFile(ctx: Context) = File(ctx.cacheDir, "dex-recording.mp4")
    }

    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var recorder: MediaRecorder? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val code = intent?.getIntExtra(EXTRA_CODE, Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
        @Suppress("DEPRECATION")
        val data: Intent? = intent?.getParcelableExtra(EXTRA_DATA)
        if (code != Activity.RESULT_OK || data == null) { stopSelf(); return START_NOT_STICKY }

        // Must be in the foreground before getMediaProjection on Android 14+
        ServiceCompat.startForeground(
            this, NOTIF_ID, notification(),
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0
        )

        try {
            start(code, data)
            instance = this
        } catch (e: Exception) {
            Prefs.setScanSummary(this, Prefs.dexType(this), "recording failed to start: ${e.message}")
            release()
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun start(code: Int, data: Intent) {
        val mpm = getSystemService(MediaProjectionManager::class.java)
        val proj = mpm.getMediaProjection(code, data) ?: error("no projection")
        projection = proj
        proj.registerCallback(object : MediaProjection.Callback() {
            // User revoked capture from the system UI: keep what was recorded
            override fun onStop() { if (instance != null) stopped = finish() }
        }, Handler(Looper.getMainLooper()))

        val dm = resources.displayMetrics
        // Width 1080 max (DexScanner scales to 1080 anyway), even dimensions for the encoder
        val scale = minOf(1f, 1080f / dm.widthPixels)
        val w = ((dm.widthPixels * scale).toInt() / 2) * 2
        val h = ((dm.heightPixels * scale).toInt() / 2) * 2

        val out = outputFile(this)
        out.delete()
        val rec = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else @Suppress("DEPRECATION") MediaRecorder()
        rec.setVideoSource(MediaRecorder.VideoSource.SURFACE)
        rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        rec.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
        rec.setVideoSize(w, h)
        rec.setVideoFrameRate(30)
        rec.setVideoEncodingBitRate(8_000_000)
        rec.setOutputFile(out.absolutePath)
        rec.prepare()
        recorder = rec

        display = proj.createVirtualDisplay(
            "dex-scan", w, h, dm.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, rec.surface, null, null
        )
        rec.start()
    }

    /** Stops recording and returns the file, or null if nothing usable was recorded. */
    fun finish(): File? {
        instance = null
        var ok = true
        try { recorder?.stop() } catch (e: Exception) { ok = false } // throws if no frames were written
        release()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
        val f = outputFile(this)
        return if (ok && f.length() > 0) f else null
    }

    private fun release() {
        try { recorder?.release() } catch (_: Exception) {}
        recorder = null
        display?.release(); display = null
        val p = projection; projection = null
        try { p?.stop() } catch (_: Exception) {}
    }

    override fun onDestroy() {
        if (instance === this) { instance = null; release() }
        super.onDestroy()
    }

    private fun notification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Pokédex recording", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java)
                .setAction(ACTION_STOP_AND_SCAN)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.presence_video_online)
            .setContentTitle("Recording Pokédex")
            .setContentText("Scroll the whole Pokédex slowly, then tap Stop and scan.")
            .setOngoing(true)
            .setContentIntent(stop)
            .addAction(0, "Stop and scan", stop)
            .build()
    }
}
