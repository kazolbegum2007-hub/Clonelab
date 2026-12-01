package com.clonelab.app.util

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Process
import android.os.SystemClock
import kotlin.system.exitProcess

/**
 * Restarts CloneLab by scheduling its launcher intent and then ending this
 * process. Used after settings that are only read at attachBaseContext time
 * (Hide Root, Hide Xposed, Daemon, Xposed enable) are changed, so the new
 * value actually takes effect instead of only showing a toast.
 */
object AppRestart {

    fun restart(context: Context) {
        val appContext = context.applicationContext
        val launchIntent = appContext.packageManager
            .getLaunchIntentForPackage(appContext.packageName)
            ?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            } ?: return
        val pendingIntent = PendingIntent.getActivity(
            appContext,
            0,
            launchIntent,
            PendingIntent.FLAG_CANCEL_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarmManager.set(
            AlarmManager.ELAPSED_REALTIME,
            SystemClock.elapsedRealtime() + 200,
            pendingIntent
        )
        Process.killProcess(Process.myPid())
        exitProcess(0)
    }
}
