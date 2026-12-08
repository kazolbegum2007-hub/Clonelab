package com.clonelab.app.util

import android.app.ActivityManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.widget.Toast
import top.niunaijun.blackbox.BlackBoxCore
import top.niunaijun.blackbox.core.system.ServiceManager

/**
 * Patch 95 (diagnostic only, not a fix): host watchdog for the :black
 * server. Polls every 30 s and toasts once when the :black binder is
 * dead while a clone (:pN) is running — the silent-spin death Phase 1
 * F3 described (binderDied only nulls the service, RemoteException
 * swallowed, so the user sees nothing but a spinner).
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
 * the Diagnostics export. The watchdog only reports — it never
 * restarts :black (no re-attach protocol exists yet; see NOT_DONE).
 */
object BlackWatchdog {
    private const val WATCHDOG_INTERVAL_MS = 30000L

    private val handler = Handler(Looper.getMainLooper())
    private var appContext: Context? = null
    private var running = false
    private var deathToastShown = false

    private val tickRunnable = object : Runnable {
        override fun run() {
            if (!running) return
            try {
                val context = appContext
                if (context == null) {
                    return
                }
                if (isCloneRunning(context)) {
                    if (isBlackServerAlive()) {
                        deathToastShown = false
                    } else if (!deathToastShown) {
                        deathToastShown = true
                        try {
                            Toast.makeText(
                                context,
                                ":black server is not responding — restart CloneLab",
                                Toast.LENGTH_LONG
                            ).show()
                        } catch (e: Throwable) {
                            // Toast is best-effort; the AppLogger line
                            // below is the reliable record.
                        }
                        AppLogger.warning("WATCHDOG", ":black server binder dead while a clone is running")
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
     * Starts the 30 s watchdog. Safe to call from App.onCreate in any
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
            handler.postDelayed(tickRunnable, WATCHDOG_INTERVAL_MS)
        } catch (e: Throwable) {
            // Never let watchdog startup break app startup.
            running = false
        }
    }

    fun stop() {
        running = false
        handler.removeCallbacks(tickRunnable)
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
