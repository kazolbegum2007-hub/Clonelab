package com.clonelab.app.app

import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import com.clonelab.app.util.AppLogger
import com.clonelab.app.util.BlackWatchdog
import com.clonelab.app.util.CloneSessionWatchdog
import com.clonelab.app.util.LogcatTee
import com.clonelab.app.util.MainKeepAlive
import com.clonelab.app.util.MemorySampler

/**
 *
 * @Description:
 * @Author: wukaicheng
 * @CreateDate: 2021/4/29 21:21
 */
class App : Application() {

    companion object {

        @SuppressLint("StaticFieldLeak")
        @Volatile
        private var mContext: Context? = null

        @JvmStatic
        fun getContext(): Context {
            return mContext
                ?: throw IllegalStateException("App.getContext() called before attachBaseContext()")
        }

        @JvmStatic
        fun isAttached(): Boolean {
            return mContext != null
        }
    }

    override fun attachBaseContext(base: Context?) {
        if (base == null) {
            super.attachBaseContext(null)
            return
        }
        super.attachBaseContext(base)
        mContext = base
        AppLogger.initialize(base)
        AppLogger.info("LIFECYCLE", "attachBaseContext completed")
        AppManager.doAttachBaseContext(base)

    }

    override fun onCreate() {
        super.onCreate()
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            AppLogger.failure("UNCAUGHT_EXCEPTION", "Uncaught exception on thread ${thread.name}", throwable)
            previousHandler?.uncaughtException(thread, throwable)
        }
        try {
            AppManager.doOnCreate(getContext())
            AppLogger.success("STARTUP", "AppManager initialization completed")
        } catch (error: Throwable) {
            AppLogger.failure("STARTUP", "AppManager initialization failed", error)
            throw error
        }
        // Patch 95: 5 s memory sampler (diagnostic only). start() runs
        // only in the main process — :black / :pN return immediately —
        // and never throws, so it cannot break startup.
        MemorySampler.start(this)
        // Patch 99 (d): continuous filtered logcat tee (diagnostic
        // only). Same main-process-only, never-throws rules as the
        // sampler: the tee captures the crash lines the ring buffer
        // would otherwise expire, flushed per line into
        // filesDir/diagnostics/logcat-diary.log from app open.
        LogcatTee.start(this)
        // Patch 95: :black watchdog (diagnostic only, App-level — a
        // MainActivity-bound poller would sleep while a clone is in
        // the foreground). Same main-process-only, never-throws rules.
        BlackWatchdog.start(this)
        // Patch 106 (P106-1): main-process keep-alive foreground
        // service. Same main-process-only, never-throws rules as the
        // sampler/tee/watchdog above: only the main process starts
        // it, :black / :pN return immediately. Diagnostics #31: main
        // died 3 times (system kills under memory pressure) while a
        // guest was foreground — main was background/cached with NO
        // foreground service at all (DaemonService protects only
        // :black). The service keeps main at perceptible adj
        // instead of cached, so the pruner / LMK kill cached
        // processes first. Probabilistic protection, not a
        // guarantee — see NOT_DONE.md.
        MainKeepAlive.start(this)
        // Patch 107 (Rank 3): secondary watchdog for LMK/pruner
        // deaths only — exact-alarm chain + 15-min WorkManager
        // periodic check, both acting only while a clone runs.
        // Same main-process-only, never-throws rules as above.
        // It does NOT recover from a PEM force-stop (nothing can —
        // force-stop cancels alarms and jobs); see
        // CloneSessionWatchdog.kt.
        CloneSessionWatchdog.arm(this)
    }
}
