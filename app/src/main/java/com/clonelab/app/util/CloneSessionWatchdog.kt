package com.clonelab.app.util

import android.app.ActivityManager
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import top.niunaijun.blackbox.BlackBoxCore
import top.niunaijun.blackbox.core.system.DaemonService
import top.niunaijun.blackbox.core.system.ServiceManager
import java.util.concurrent.TimeUnit

/**
 * Patch 107 (Rank 3): secondary watchdog for LMK / pruner deaths
 * ONLY — two independent wake-up mechanisms that check :black
 * while a clone runs and restart it when it is dead.
 *
 * Why this exists: the main process can be frozen by vivo's
 * fast_freezer while a clone is in the foreground, so the
 * main-looper handlers (BlackWatchdog's 120 s tick, the tee
 * watchdog) do not run while frozen. An exact alarm and a
 * WorkManager periodic job wake the process independently, so a
 * :black death during a freeze is still caught within ~15 min.
 *
 * What it is NOT (read this before assuming it fixes the crash):
 * it does NOT recover from a vivo PEM force-stop. A force-stop
 * cancels all alarms and all WorkManager jobs and stops every
 * receiver until the user reopens the app — nothing in the app
 * can wake itself after one. The PEM kill can only be PREVENTED
 * (Rank 1 quiet host + Rank 2 mediaPlayback), never recovered
 * from. This watchdog only recovers the deaths PEM does not
 * cause: a single :black pruner/LMK kill while main is frozen.
 *
 * Two layers, both gated on "a clone is running":
 *  1. AlarmManager chain — setExactAndAllowWhileIdle, 15 min.
 *     The receiver does the check and re-arms itself ONLY while
 *     a clone runs; when no clone runs the chain ends by itself
 *     (and is re-armed by App.onCreate or by BlackWatchdog's tick
 *     when a clone starts while main is alive).
 *  2. WorkManager periodic — PeriodicWorkRequest, 15 min
 *     (the minimum interval), enqueued once with KEEP policy.
 *     The worker no-ops when no clone runs. The schedule itself
 *     persists across app restarts (that is how periodic work
 *     works); only the CHECK is gated on a running clone.
 *
 * Never throws, never blocks startup: arm() is main-process-only
 * (same gate as MainKeepAlive) and every step is guarded; a
 * failed arm just means the secondary watchdog is not running
 * for this launch, and BlackWatchdog's own tick still applies.
 */
object CloneSessionWatchdog {
    private const val WORK_NAME = "clonelab-clone-session-check"
    /** 15 min — the minimum PeriodicWorkRequest interval, and the alarm chain interval. */
    private const val ALARM_INTERVAL_MS = 15 * 60 * 1000L
    private const val ALARM_REQUEST_CODE = 0xDAE107
    private const val ACTION_CHECK = "com.clonelab.app.action.CLONE_SESSION_CHECK"

    @Volatile private var workEnqueued = false
    @Volatile private var alarmArmed = false
    /** Patch 114 (item 4): a deferred arm is already scheduled. */
    @Volatile private var armScheduled = false

    /**
     * Patch 114 (item 4, cold-start lighten): arm after a 30 s
     * grace instead of synchronously during App.onCreate. The
     * WorkManager enqueue (binder + its own init) and the
     * exact-alarm set do no work the first frame needs: both
     * layers check only every 15 min and act only while a clone
     * runs, and no clone is running in the first seconds of a
     * cold main-process start. There is no decorView here (this
     * is armed from Application.onCreate; MainActivity has no
     * enqueue site, and a clone-shortcut launch may never show
     * MainActivity), so a main-looper delay is the fail-open
     * form of "after first frame": 30 s is far past first frame
     * and still far inside the first 15-min check window.
     * Idempotent; any failure falls back to immediate arm().
     * The warm path is untouched: BlackWatchdog's tick calls
     * arm() directly while a clone runs, so restart logic and
     * re-arming after the alarm chain ends are unchanged.
     * Never throws.
     */
    fun armDeferred(context: Context) {
        try {
            if (workEnqueued && alarmArmed) return
            if (armScheduled) return
            armScheduled = true
            val appContext = context.applicationContext
            Handler(Looper.getMainLooper()).postDelayed({
                armScheduled = false
                arm(appContext)
            }, 30000L)
        } catch (e: Throwable) {
            armScheduled = false
            // Fail open: arm now rather than not at all.
            try {
                arm(context)
            } catch (ignored: Throwable) {
            }
        }
    }

    /**
     * Arms both layers. Safe to call from App.onCreate in any
     * process (only main actually arms) and from
     * BlackWatchdog's tick while a clone runs; idempotent.
     * Never throws.
     */
    fun arm(context: Context) {
        try {
            val appContext = context.applicationContext
            if (!isMainProcess(appContext)) return
            if (!workEnqueued) {
                try {
                    // 2.4.0 form: PeriodicWorkRequestBuilder is a
                    // top-level inline reified function in
                    // work-runtime-ktx (there is NO builder class
                    // taking a Class in 2.4.0 — the class form came
                    // in a later release). Verified against the
                    // published 2.4.0 artifacts.
                    val request = PeriodicWorkRequestBuilder<CloneSessionCheckWorker>(
                            15, TimeUnit.MINUTES).build()
                    WorkManager.getInstance(appContext).enqueueUniquePeriodicWork(
                            WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
                    workEnqueued = true
                    AppLogger.info("CLONE_WATCHDOG", "Patch107 secondary watchdog: WorkManager periodic check enqueued (15 min, only acts while a clone runs)")
                } catch (e: Throwable) {
                    AppLogger.warning("CLONE_WATCHDOG", "Patch107 secondary watchdog: WorkManager enqueue FAILED: "
                            + e.javaClass.simpleName + " — alarm chain still applies")
                }
            }
            if (!alarmArmed) {
                try {
                    setExactAlarm(appContext)
                    alarmArmed = true
                    AppLogger.info("CLONE_WATCHDOG", "Patch107 secondary watchdog: exact-alarm chain armed (15 min, only acts while a clone runs)")
                } catch (e: Throwable) {
                    AppLogger.warning("CLONE_WATCHDOG", "Patch107 secondary watchdog: exact alarm FAILED: "
                            + e.javaClass.simpleName + " — WorkManager layer still applies")
                }
            }
        } catch (e: Throwable) {
            // Never let watchdog arming break app startup.
        }
    }

    /**
     * Called by CloneSessionCheckReceiver when the exact alarm
     * fires. If a clone is running, runs the recovery check and
     * re-arms the chain for another 15 min; if no clone runs,
     * the chain ends here (alarmArmed=false) until App.onCreate
     * or BlackWatchdog's tick re-arms it. Never throws.
     */
    fun onAlarmFired(context: Context) {
        try {
            if (!isCloneRunning(context)) {
                alarmArmed = false
                return
            }
            doRecoveryCheck(context)
            try {
                setExactAlarm(context.applicationContext)
                alarmArmed = true
            } catch (e: Throwable) {
                alarmArmed = false
                AppLogger.warning("CLONE_WATCHDOG", "Patch107 secondary watchdog: re-arm FAILED: "
                        + e.javaClass.simpleName + " — chain ends until App.onCreate / BlackWatchdog re-arms it")
            }
        } catch (e: Throwable) {
            // A failed alarm check must not crash the receiver.
        }
    }

    /**
     * The recovery check itself: while a clone runs, :black must
     * be alive — restart its DaemonService when the binder is
     * dead (same check and restart as BlackWatchdog). Does
     * nothing when no clone runs. Never throws. This is also what
     * CloneSessionCheckWorker calls.
     */
    fun doRecoveryCheck(context: Context) {
        try {
            if (!isCloneRunning(context)) return
            if (isBlackServerAlive()) return
            AppLogger.warning("CLONE_WATCHDOG", "Patch107 secondary watchdog: :black binder dead while a clone is running — restart attempted")
            restartDaemon(context.applicationContext)
        } catch (e: Throwable) {
            // A failed check just skips this round.
        }
    }

    /** True when at least one clone (:pN) process is alive (any importance). */
    fun isCloneRunning(context: Context): Boolean {
        return try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val pkg = context.packageName
            val list = am.runningAppProcesses ?: return false
            for (info in list) {
                if (info.processName != null && info.processName.startsWith("$pkg:p")) return true
            }
            false
        } catch (e: Throwable) {
            false
        }
    }

    /**
     * One exact alarm, 15 min from now. API 23+: setExactAndAllowWhileIdle
     * (fires even in Doze); below that, setExact. Never throws.
     */
    private fun setExactAlarm(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = checkPendingIntent(context)
        val triggerAt = System.currentTimeMillis() + ALARM_INTERVAL_MS
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
        } else {
            am.setExact(AlarmManager.RTC_WAKEUP, triggerAt, pi)
        }
    }

    /**
     * The alarm's PendingIntent. FLAG_IMMUTABLE (API 23+, a
     * compile-time constant, so safe to reference on older
     * runtimes): the receiver never mutates the intent.
     */
    private fun checkPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, CloneSessionCheckReceiver::class.java)
        intent.action = ACTION_CHECK
        return PendingIntent.getBroadcast(context, ALARM_REQUEST_CODE, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    /**
     * :black liveness via the activity_manager binder's isBinderAlive().
     * Same check as BlackWatchdog.isBlackServerAlive().
     */
    private fun isBlackServerAlive(): Boolean {
        return try {
            val binder = BlackBoxCore.get().getService(ServiceManager.ACTIVITY_MANAGER)
            binder != null && binder.isBinderAlive()
        } catch (e: Throwable) {
            false
        }
    }

    /**
     * Restart :black by starting its DaemonService (a foreground
     * service — starting it re-creates the :black process). Same
     * as BlackWatchdog.restartDaemon(). One attempt only; the
     * next alarm / worker tick retries. Never throws.
     */
    private fun restartDaemon(context: Context) {
        try {
            val intent = Intent(context, DaemonService::class.java)
            val foreground = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
            if (foreground) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
            val via = if (foreground) "startForegroundService" else "startService"
            AppLogger.info("CLONE_WATCHDOG", "Patch107 secondary watchdog: :black restart requested via DaemonService (" + via + ")")
        } catch (e: Throwable) {
            AppLogger.warning("CLONE_WATCHDOG", "Patch107 secondary watchdog: :black restart FAILED: " + e.javaClass.simpleName
                    + " — AMS path / next check still applies")
        }
    }

    /**
     * True only in the main host process. Same pattern as
     * MainKeepAlive: BlackBoxCore primary (computed in
     * doAttachBaseContext), ActivityManager fallback. A transient
     * false just skips arming for this call — App.onCreate and
     * BlackWatchdog's tick call arm() again later.
     */
    private fun isMainProcess(context: Context): Boolean {
        try {
            return BlackBoxCore.get().isMainProcess()
        } catch (ignored: Throwable) {
            // Fall through to the ActivityManager check.
        }
        return try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val mine = Process.myPid()
            val list = am.runningAppProcesses ?: return false
            for (info in list) {
                if (info.pid == mine) return info.processName == context.packageName
            }
            false
        } catch (e: Throwable) {
            false
        }
    }
}

/**
 * Patch 107 (Rank 3): the exact-alarm receiver. Registered in
 * the app manifest (exported=false). Runs on the main thread;
 * the check itself is one binder call plus, only when :black is
 * dead, one service start — the same work BlackWatchdog's tick
 * does. Never throws.
 */
class CloneSessionCheckReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        try {
            CloneSessionWatchdog.onAlarmFired(context.applicationContext)
        } catch (ignored: Throwable) {
            // Never crash the receiver.
        }
    }
}

/**
 * Patch 107 (Rank 3): the 15-min periodic worker. Runs on a
 * WorkManager background thread. A failed check reports success
 * on purpose: a Result.retry() loop would wake the process far
 * more often than every 15 min, which is exactly the background
 * activity Rank 1 is removing.
 */
class CloneSessionCheckWorker(appContext: Context, params: WorkerParameters) : Worker(appContext, params) {
    override fun doWork(): Result {
        return try {
            CloneSessionWatchdog.doRecoveryCheck(applicationContext)
            Result.success()
        } catch (e: Throwable) {
            Result.success()
        }
    }
}
