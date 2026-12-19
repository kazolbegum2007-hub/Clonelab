package com.clonelab.app.util

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.widget.Toast
import top.niunaijun.blackbox.BlackBoxCore
import top.niunaijun.blackbox.core.system.DaemonService
import top.niunaijun.blackbox.core.system.ServiceManager

/**
 * Patch 95 (diagnostic only, not a fix): host watchdog for the :black
 * server. Polls every 120 s (Patch 107: was 30 s — a 30 s tick is
 * background activity vivo PEM counts; the DeathRecipient fast path
 * below still catches a :black death in milliseconds, the tick is
 * only the backstop that retries a failed restart) and toasts once
 * when the :black binder is dead while a clone (:pN) is running — the
 * silent-spin death Phase 1 F3 described (binderDied only nulls the
 * service, RemoteException swallowed, so the user sees nothing but a
 * spinner).
 *
 * Why App-level, not MainActivity: MainActivity is paused while a
 * clone is in the foreground, so an Activity-bound poller would sleep
 * exactly when a clone runs. This object lives on the main process's
 * main looper and is started once from App.onCreate (main process
 * only). It polls forever while the process lives but checks the
 * binder ONLY while a clone runs; with no clone it just skips the
 * check and re-posts (never stops itself, so it cannot miss a later
 * clone launch). Never throws: every check is wrapped.
 *
 * The toast is best-effort (the system may drop a background toast);
 * the AppLogger WATCHDOG line is the reliable record and shows up in
 * the Diagnostics export.
 *
 * Patch 101: the watchdog now also RESTARTS :black — the P95
 * "only reports" limit is what let :black stay dead ~165 s in mylog
 * #4 (pruner kill 3, 16 s AMS backoff, vivo freeze cancelled the
 * pending restart, main alive and unfrozen for 5.5 s after the kill
 * with nobody watching). Three layers, all best-effort, none
 * claiming to stop the pruner or PEM:
 *  1. Fast path — a DeathRecipient on the activity-manager binder
 *     (linkToDeath in linkDeathRecipient): binderDied() fires
 *     within milliseconds of :black's death and calls
 *     restartDaemon() at once, before vivo's freezer gets to the
 *     UID; the recipient is re-linked after the next successful
 *     getService().
 *  2. Backstop — the 120 s tick: where it used to toast only, it
 *     now calls restartDaemon() on EVERY tick while :black is dead
 *     (a restart attempt can fail, e.g. background-FGS rules, so
 *     it must be retried, not once-only); the toast stays once-only.
 *  3. Foreground re-check — MainActivity.onResume calls
 *     recheckNow(): if :black is dead when the user foregrounds
 *     CloneLab, restartDaemon() runs immediately.
 * Caveats (honest): targetSdk is 30, so Android 12's
 * background-FGS-start restriction (targetSdk 31+) should not
 * apply — but this MUST be verified on the vivo Android 16 phone;
 * if ForegroundServiceStartNotAllowedException is thrown, the
 * call fails loudly in the log and the tick/backstop still works
 * once the app is foregrounded, and the AMS path still works when
 * unfrozen. If main itself is dead/frozen when :black dies, no
 * in-app code can restart it — only the AMS path or the user
 * foregrounding the app. DaemonService ALREADY IS a foreground
 * service (P95) — nothing is added on that axis; foreground-ness
 * protects a running service, not a pending restart.
 */
object BlackWatchdog {
    /** Patch 107 (Rank 1 — Quiet Host): was 30000L. The DeathRecipient fast path still fires in milliseconds; only the retry backstop slows down. */
    private const val WATCHDOG_INTERVAL_MS = 120000L
    private const val RELINK_DELAY_MS = 2000L
    /**
     * Patch 114 (item 4, cold-start lighten): grace before the
     * first DeathRecipient link. The tick already waits
     * WATCHDOG_INTERVAL_MS (120 s); the only cold-start cost was
     * linkDeathRecipient() running synchronously inside
     * App.onCreate (a getService binder round-trip to :black,
     * which may itself still be starting). Deferring the first
     * link by 30 s keeps it off the cold-start path. Restart
     * logic is not weakened in any window that matters: a
     * :black death inside the grace is still caught by the
     * 120 s tick backstop and by recheckNow() on foreground,
     * and no clone is running yet in the first seconds of a
     * cold main start (the tick only acts while a clone runs).
     * Every later link (tick, recheckNow, binderDied re-link)
     * is immediate, exactly as before.
     */
    private const val INITIAL_LINK_GRACE_MS = 30000L

    private val handler = Handler(Looper.getMainLooper())
    private var appContext: Context? = null
    private var running = false
    private var deathToastShown = false

    // Patch 101: the binder the DeathRecipient is currently linked
    // to (null when no recipient is linked). Replaced whenever
    // getService() returns a different live binder.
    private var linkedBinder: IBinder? = null

    private val deathRecipient = object : IBinder.DeathRecipient {
        override fun binderDied() {
            onBlackBinderDied()
        }
    }

    private val tickRunnable = object : Runnable {
        override fun run() {
            if (!running) return
            try {
                val context = appContext
                if (context == null) {
                    return
                }
                if (isCloneRunning(context)) {
                    // Patch 107 (Rank 3): keep the secondary
                    // watchdog chain armed while a clone runs — it
                    // ends by itself when no clone runs, and this
                    // tick re-arms it when a clone starts while
                    // main is alive. Best-effort: never break the
                    // tick.
                    try {
                        CloneSessionWatchdog.arm(context)
                    } catch (ignored: Throwable) {
                    }
                    if (isBlackServerAlive()) {
                        linkDeathRecipient()
                        deathToastShown = false
                    } else {
                        // Patch 101 backstop: restart, not just
                        // toast. Every tick while dead (a restart
                        // attempt can fail and must be retried);
                        // the toast stays once-only.
                        restartDaemon()
                        if (!deathToastShown) {
                            deathToastShown = true
                            try {
                                Toast.makeText(
                                    context,
                                    ":black server is not responding — restarting it",
                                    Toast.LENGTH_LONG
                                ).show()
                            } catch (e: Throwable) {
                                // Toast is best-effort; the AppLogger line
                                // below is the reliable record.
                            }
                            AppLogger.warning("WATCHDOG", ":black server binder dead while a clone is running — restart attempted")
                        }
                    }
                }
            } catch (e: Throwable) {
                // A failed check just skips this round; the watchdog
                // must never crash the host.
            }
            if (running) {
                handler.postDelayed(this, WATCHDOG_INTERVAL_MS)
            }
        }
    }

    /**
     * Starts the 120 s watchdog. Safe to call from App.onCreate in any
     * process: only the main process (process name == package name)
     * actually starts; :black and :pN return immediately. Idempotent.
     */
    fun start(context: Context) {
        if (running) return
        try {
            val pkg = context.packageName
            if (!isMainProcess(context, pkg)) return
            appContext = context.applicationContext
            running = true
            deathToastShown = false
            // Patch 101: link the fast path so a :black death is
            // caught in milliseconds instead of at the next
            // 120 s tick. Patch 114 (item 4): the FIRST link is
            // deferred by INITIAL_LINK_GRACE_MS (cold-start
            // lighten, see the constant); guarded by `running`
            // so a stop() inside the grace cancels it in effect.
            handler.postDelayed({
                if (running) linkDeathRecipient()
            }, INITIAL_LINK_GRACE_MS)
            handler.postDelayed(tickRunnable, WATCHDOG_INTERVAL_MS)
        } catch (e: Throwable) {
            // Never let watchdog startup break app startup.
            running = false
        }
    }

    fun stop() {
        running = false
        handler.removeCallbacks(tickRunnable)
        try {
            linkedBinder?.unlinkToDeath(deathRecipient, 0)
        } catch (ignored: Throwable) {
            // The binder is dead already; nothing to unlink.
        }
        linkedBinder = null
    }

    /**
     * Patch 101: foreground re-check, called from
     * MainActivity.onResume. If :black is dead when the user
     * foregrounds CloneLab, restart it at once instead of waiting
     * for the next 120 s tick. Never throws. No-op when the
     * watchdog was never started (appContext null).
     */
    fun recheckNow() {
        try {
            if (appContext == null) return
            if (!isBlackServerAlive()) {
                AppLogger.warning("WATCHDOG", ":black server binder dead on foreground re-check — restart attempted")
                restartDaemon()
            } else {
                linkDeathRecipient()
            }
        } catch (e: Throwable) {
            // Never throw out of a lifecycle callback.
        }
    }

    /**
     * Patch 101: restart :black by starting its DaemonService
     * (a foreground service, P95 — starting it re-creates the
     * :black process, which runs BlackBoxCore.doAttachBaseContext
     * and starts the daemon). One attempt only; callers retry on
     * their own schedule (death path once + 2 s re-link, tick
     * every 120 s while dead, recheckNow on foreground). Never
     * throws: a failed start is logged, and the AMS START_STICKY
     * path plus the next retry still apply.
     */
    private fun restartDaemon() {
        val context = appContext ?: return
        try {
            val intent = Intent(context, DaemonService::class.java)
            // Patch 101 repair: the log names the branch actually
            // taken — the old line always said startForegroundService
            // even on the pre-O startService path.
            val foreground = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
            if (foreground) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
            val via = if (foreground) "startForegroundService" else "startService"
            AppLogger.info("WATCHDOG", ":black restart requested via DaemonService (" + via + ")")
        } catch (e: Throwable) {
            AppLogger.warning("WATCHDOG", ":black restart FAILED: " + e.javaClass.simpleName
                    + " — AMS path / foreground retry still applies")
        }
    }

    /**
     * Patch 101: (re-)link the DeathRecipient to the current live
     * activity-manager binder. No-op when :black is dead (no
     * binder to link to) or when the same binder is already
     * linked. Never throws.
     */
    private fun linkDeathRecipient() {
        try {
            val binder = BlackBoxCore.get().getService(ServiceManager.ACTIVITY_MANAGER)
            if (binder == null || !binder.isBinderAlive()) return
            if (binder === linkedBinder) return
            try {
                linkedBinder?.unlinkToDeath(deathRecipient, 0)
            } catch (ignored: Throwable) {
                // The old binder is dead already; nothing to unlink.
            }
            binder.linkToDeath(deathRecipient, 0)
            linkedBinder = binder
        } catch (e: Throwable) {
            // Never throw out of the watchdog.
        }
    }

    /**
     * Patch 101: runs on a binder thread the moment :black's
     * activity-manager binder dies — milliseconds after the kill,
     * before vivo's freezer gets to the UID and before any AMS
     * backoff gap. Restarts :black at once, then schedules a
     * re-link attempt (the tick re-links too, but up to 120 s
     * later). Never throws, never touches the UI thread
     * (no toast here — the tick owns the toast).
     */
    private fun onBlackBinderDied() {
        linkedBinder = null
        try {
            AppLogger.warning("WATCHDOG", ":black binder died (DeathRecipient fast path) — restarting DaemonService now, before any AMS backoff gap")
        } catch (ignored: Throwable) {
            // Logging must never break the restart.
        }
        restartDaemon()
        try {
            handler.postDelayed({ linkDeathRecipient() }, RELINK_DELAY_MS)
        } catch (ignored: Throwable) {
            // The tick re-links when :black is alive again.
        }
    }

    /** True only when this process is the main host process. */
    private fun isMainProcess(context: Context, pkg: String): Boolean {
        return try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val mine = Process.myPid()
            val list = am.runningAppProcesses ?: return false
            for (info in list) {
                if (info.pid == mine) return info.processName == pkg
            }
            false
        } catch (e: Throwable) {
            false
        }
    }

    /** True when at least one clone (:pN) process is alive. */
    private fun isCloneRunning(context: Context): Boolean {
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
     * :black liveness via the activity_manager binder's isBinderAlive().
     * getService() itself can throw when :black is dead — that throw IS
     * the dead signal, so it returns false instead of propagating.
     */
    private fun isBlackServerAlive(): Boolean {
        return try {
            val binder = BlackBoxCore.get().getService(ServiceManager.ACTIVITY_MANAGER)
            binder != null && binder.isBinderAlive()
        } catch (e: Throwable) {
            false
        }
    }
}
