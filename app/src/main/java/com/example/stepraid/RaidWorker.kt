package com.example.stepraid

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class RaidWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            RaidChecker.check(applicationContext)
            UpcomingChecker.check(applicationContext)
            Result.success()
        } catch (e: Exception) {
            Result.retry()
        }
    }
}
