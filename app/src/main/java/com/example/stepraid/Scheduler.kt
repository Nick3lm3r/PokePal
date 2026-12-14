package com.example.stepraid

import android.content.Context
import androidx.work.*
import java.time.Duration
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.concurrent.TimeUnit

object Scheduler {
    /** Step mode decides the "steps" job; the raid check runs once a day at the chosen time. */
    fun schedule(ctx: Context) {
        val wm = WorkManager.getInstance(ctx)

        val now = LocalDateTime.now()

        when (Prefs.mode(ctx)) {
            "daily" -> {
                var next = now.toLocalDate().atTime(LocalTime.of(22, 0))
                if (!next.isAfter(now)) next = next.plusDays(1)
                wm.enqueueUniquePeriodicWork(
                    "steps", ExistingPeriodicWorkPolicy.UPDATE,
                    PeriodicWorkRequestBuilder<StepWorker>(1, TimeUnit.DAYS)
                        .setInitialDelay(Duration.between(now, next).toMinutes(), TimeUnit.MINUTES)
                        .build()
                )
            }
            "spread" -> wm.enqueueUniquePeriodicWork(
                "steps", ExistingPeriodicWorkPolicy.UPDATE,
                PeriodicWorkRequestBuilder<StepWorker>(Prefs.intervalMin(ctx).toLong(), TimeUnit.MINUTES).build()
            )
            else -> wm.cancelUniqueWork("steps")
        }

        val mod = Prefs.raidMinuteOfDay(ctx)
        var raidNext = now.toLocalDate().atTime(LocalTime.of(mod / 60, mod % 60))
        if (!raidNext.isAfter(now)) raidNext = raidNext.plusDays(1)
        val raidDelay = Duration.between(now, raidNext).toMinutes()

        wm.enqueueUniquePeriodicWork(
            "raid-check", ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<RaidWorker>(1, TimeUnit.DAYS)
                .setInitialDelay(raidDelay, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
        )
    }
}
