package com.clonelab.app.util

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import top.niunaijun.blackbox.BlackBoxCore
import top.niunaijun.blackbox.core.system.MainKeepAliveService

/**
 * Patch 106 (P106-1): start the main-process keep-alive foreground service.
 *
 * Diagnostics #31: the MAIN process died 3 times (system kills under severe
 * memory pressure, FATAL real = 0) while a guest was foreground — main was
 * background/cached with NO foreground service at all (DaemonService
 * protects only :black; ProxyVpnService runs only with the proxy VPN on).
 * The keep-alive service (MainKeepAliveService, Bcore — no
 * android:process, so it runs in the main process) makes main a
 * perceptible process instead of a cached one, so the pruner / LMK kill
 * cached processes first.
 *
 * Same rules as MemorySampler / LogcatTee / BlackWatchdog: safe to call
 * from App.onCreate in any process (only main actually starts it),
 * idempotent, never throws. A failed start is one loud AppLogger FAILURE
 * line — the app still works, main just stays as killable as in #31.
 */
object MainKeepAlive {

    @Volatile
    private var started = false

    /**
     * Starts the keep-alive service in the main process only.
     * Safe to call from App.onCreate in any process: :black and :pN
     * return immediately, so the service never runs in a stub.
     */
    fun start(context: Context) {
        if (started) return
        try {
            val appContext = context.applicationContext
            if (!isMainProcess(appContext)) return
            started = true
            val intent = Intent(appContext, MainKeepAliveService::class.java)
            try {
                // BlackWatchdog.restartDaemon's exact branch (Patch 101):
                // startForegroundService on Oreo+, startService before.
                // targetSdk is 30, so Android 12's background-FGS-start
                // ban (targetSdk 31+) should not apply — but vivo
                // Android 16 may still throw
                // ForegroundServiceStartNotAllowedException (cannot be
                // named here: compileSdk is 29, the class is API 31).
                // Caught below: loud log, no crash, app still works.
                val foreground = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                if (foreground) {
                    appContext.startForegroundService(intent)
                } else {
                    appContext.startService(intent)
                }
                val via = if (foreground) "startForegroundService" else "startService"
                AppLogger.info("KEEP_ALIVE", "Patch106 main-process keep-alive service started via " + via + " (foreground service in main process)")
            } catch (e: Throwable) {
                started = false
                AppLogger.failure("KEEP_ALIVE", "Patch106 main-process keep-alive service FAILED to start — main process has no foreground protection", e)
            }
        } catch (e: Throwable) {
            // Never let keep-alive startup break app startup.
            started = false
        }
    }

    /**
     * True only in the main host process. Primary: BlackBoxCore
     * already computed the process type in doAttachBaseContext
     * (getProcessName — a direct /proc read, no ActivityManager
     * race, and it runs before App.onCreate). Fallback: the
     * ActivityManager check (LogcatTee's isMainProcess pattern),
     * used only if BlackBoxCore.get() is null / not initialized yet.
     * A transient false in the fallback just skips the start for
     * this launch (fail-open, never a crash) — the primary path is
     * the reliable one.
     */
    private fun isMainProcess(context: Context): Boolean {
        try {
            // BlackBoxCore.get() returns null when uninitialized;
            // calling isMainProcess() on null throws, caught below.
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
