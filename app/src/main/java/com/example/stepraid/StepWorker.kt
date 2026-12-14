package com.example.stepraid

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException

class StepWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result {
        val mode = Prefs.mode(applicationContext)
        val trial = mode == "daily" || mode == "spread"
        return try {
            if (trial) WatchTrialLog.record(applicationContext, "ATTEMPT")
            val err = when (mode) {
                "daily" -> StepWriter.writeToday(applicationContext)
                "spread" -> StepWriter.writeSpread(applicationContext)
                else -> null
            }
            if (err == null) {
                if (trial) WatchTrialLog.record(applicationContext, "COMPLETE (a write may not have been due)")
                Result.success()
            } else {
                if (trial) WatchTrialLog.record(applicationContext, "FAILED: $err; will retry")
                Result.retry()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (trial) WatchTrialLog.record(applicationContext, "FAILED: ${e.javaClass.simpleName}: ${e.message}; will retry")
            android.util.Log.e("StepWorker", "Distance worker failed", e)
            Result.retry()
        }
    }
}
