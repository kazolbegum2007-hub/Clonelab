package com.clonelab.app.app

import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import android.os.SystemClock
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

        // Patch 114 (item 5): install-once guard for the crash
        // recorder below. attachBaseContext runs once per
        // process, but the guard makes a hypothetical second
        // call harmless instead of chaining the recorder to
        // itself (which would double-write every crash).
        @Volatile
        private var crashRecorderInstalled = false

        // Patch 115 (item 6): cold-start stage timing base,
        // elapsedRealtime at attachBaseContext entry. Diary
        // lines already carry wall timestamps; these durations
        // name which stage ate the time in a slow cold start.
        @Volatile
        private var attachStartElapsedMs = 0L
    }

    /**
     * Patch 114 (item 5): crash recorder, installed from
     * attachBaseContext (was: onCreate) so a crash inside
     * AppManager.doAttachBaseContext / BlackBoxCore attach —
     * before onCreate ever runs — is still recorded. Writes the
     * stack to the diagnostics diary via AppLogger.failure
     * (appendText open/write/close, so the line is on disk when
     * the call returns), then ALWAYS chains to the previous
     * handler in a finally: the crash is never swallowed, and a
     * failure inside the recorder itself cannot suppress the
     * system's handler. If there is no previous handler (not
     * expected — RuntimeInit always installs one), the process
     * is killed explicitly rather than left running after an
     * uncaught exception. In clone processes BActivityThread
     * later installs Bcore's CrashHandler on top of this one;
     * its chain reaches this recorder, then the system handler.
     * Never throws.
     */
    private fun installCrashRecorder() {
        try {
            if (crashRecorderInstalled) return
            crashRecorderInstalled = true
            val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                try {
                    AppLogger.failure("UNCAUGHT_EXCEPTION", "Uncaught exception on thread ${thread.name}", throwable)
                } catch (ignored: Throwable) {
                    // The recorder must never break the chain below.
                } finally {
                    if (previousHandler != null) {
                        previousHandler.uncaughtException(thread, throwable)
                    } else {
                        // No system handler to chain to: do not
                        // swallow — end the process the way the
                        // default handler would have.
                        try {
                            throwable.printStackTrace()
                        } catch (ignored: Throwable) {
                        }
                        android.os.Process.killProcess(android.os.Process.myPid())
                        System.exit(10)
                    }
                }
            }
        } catch (ignored: Throwable) {
            // Installing the recorder must never break startup;
            // the system handler stays in place.
            crashRecorderInstalled = false
        }
    }

    override fun attachBaseContext(base: Context?) {
        // Patch 115 (item 6): stage timer, before any work.
        attachStartElapsedMs = SystemClock.elapsedRealtime()
        if (base == null) {
            super.attachBaseContext(null)
            return
        }
        super.attachBaseContext(base)
        mContext = base
        AppLogger.initialize(base)
        // Patch 114 (item 5): record crashes from here on,
        // including inside doAttachBaseContext below. After
        // AppLogger.initialize so the diary file/context exist.
        installCrashRecorder()
        AppLogger.info("LIFECYCLE", "attachBaseContext completed")
        AppManager.doAttachBaseContext(base)
        // Patch 115 (item 6): attach stage duration (includes
        // BlackBoxCore attach). One diary line per process.
        AppLogger.info("COLD_START", "stage=attach doneMs=" +
                (SystemClock.elapsedRealtime() - attachStartElapsedMs))

    }

    override fun onCreate() {
        // Patch 115 (item 6): onCreate stage timer.
        val onCreateStartMs = SystemClock.elapsedRealtime()
        super.onCreate()
        // Patch 114 (item 5): the uncaught-exception recorder
        // moved to attachBaseContext (installCrashRecorder) so
        // attach-time crashes are recorded too. This call is a
        // no-op when attach already installed it; it only covers
        // a path where attachBaseContext got a null base.
        installCrashRecorder()
        try {
            AppManager.doOnCreate(getContext())
            AppLogger.success("STARTUP", "AppManager initialization completed")
            // Patch 115 (item 6): AppManager stage duration.
            AppLogger.info("COLD_START", "stage=appManager doneMs=" +
                    (SystemClock.elapsedRealtime() - onCreateStartMs) +
                    " sinceAttachMs=" +
                    (SystemClock.elapsedRealtime() - attachStartElapsedMs))
        } catch (error: Throwable) {
            AppLogger.failure("STARTUP", "AppManager initialization failed", error)
            throw error
        }
        // Patch 95: 5 s memory sampler (diagnostic only). start() runs
        // only in the main process — :black / :pN return immediately —
        // and never throws, so it cannot break startup.
        // Patch 117: mirror the Diagnostics toggle to the flag
        // file the clone-side ANR watchdog reads (main only,
        // never throws). Before the tee/sampler starts below.
        LogcatTee.syncPatch117Flag(this)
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
        // Patch 114 (item 4): cold-start lighten — arm after a
        // 30 s grace instead of synchronously in onCreate. The
        // WorkManager enqueue + exact-alarm set are not needed
        // for the first frame (the alarm/worker only check every
        // 15 min, and only act while a clone runs; no clone can
        // be running seconds after a cold start of main).
        // armDeferred falls back to immediate arm() on any
        // failure, and BlackWatchdog's tick still calls arm()
        // directly while a clone runs.
        CloneSessionWatchdog.armDeferred(this)
        // Patch 115 (item 6): whole onCreate + attach-to-ready
        // duration, the cold-start number to compare across
        // launches and processes (pid is on every diary line).
        AppLogger.info("COLD_START", "stage=onCreate doneMs=" +
                (SystemClock.elapsedRealtime() - onCreateStartMs) +
                " sinceAttachMs=" +
                (SystemClock.elapsedRealtime() - attachStartElapsedMs))
    }
}
