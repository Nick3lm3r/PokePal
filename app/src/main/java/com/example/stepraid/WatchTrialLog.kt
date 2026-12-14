package com.example.stepraid

import android.content.Context
import android.util.Log
import java.io.IOException
import java.time.Instant

object WatchTrialLog {
    const val FILE_NAME = "watch-trial.log"

    fun record(ctx: Context, message: String) {
        val line = "${Instant.now()} $message"
        try {
            ctx.openFileOutput(FILE_NAME, Context.MODE_APPEND).bufferedWriter().use {
                it.appendLine(line)
            }
            Prefs.setWatchTrialStatus(ctx, line)
        } catch (e: IOException) {
            Log.e("WatchTrial", "Could not save trial history", e)
            Prefs.setWatchTrialStatus(ctx, "Trial history could not be saved: ${e.message}")
        }
    }
}
