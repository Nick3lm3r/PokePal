package com.example.stepraid

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

class StepWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result =
        try {
            val err = when (Prefs.mode(applicationContext)) {
                "daily" -> StepWriter.writeToday(applicationContext)
                "spread" -> StepWriter.writeSpread(applicationContext)
                else -> null
            }
            if (err == null) Result.success() else Result.retry()
        } catch (e: Exception) {
            Result.retry()
        }
}
