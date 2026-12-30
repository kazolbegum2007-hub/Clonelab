package com.clonelab.app.util

import android.app.ActivityManager
import android.content.Context
import android.os.Process
import android.util.Log
import androidx.preference.PreferenceManager
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter

/**
 * Patch 99 (d): continuous filtered logcat tee — the fix for "the export misses the crash".
 *
 * Why the export missed it (verified, not assumed): the AppLogger diary (clonelab-diagnostics.log)
 * never contained the crash lines — it only has the ~29 AppLogger call sites, and the Task-click
 * kill (renderer System.exit, aw_browser_terminator, ChildProcessService destroy, loadUrl) lives
 * only in logcat. And logcat itself is a ring buffer: under the Pine File.exists/isDirectory storm
 * it holds only ~30 s, so by the time the user re-opens CloneLab and exports, the crash window has
 * expired (Diagnostics #16: 500 lines / 33 s, 0 kill lines). Raising LogcatReader's cap cannot fix
 * that — the lines are already gone from the buffer. So this tee captures them WHILE they happen.
 *
 * How it works: one daemon thread in the MAIN process only (started from App.onCreate, same
 * main-process-only rule as MemorySampler/BlackWatchdog) runs `logcat -v threadtime` as a stream
 * — without -d it first dumps the current buffer, then follows live — and appends every
 * crash-relevant line to filesDir/diagnostics/logcat-diary.log, flushing after EVERY line, so a
 * crash loses nothing already written. The writer is held open (one FileOutputStream, flushed per
 * line) instead of AppLogger's open/write/close per call: same crash safety, far less syscall
 * overhead at tee rates. The tee reads the app's OWN UID only (READ_LOGS is system-only), which
 * is exactly the UID the clones run under — :p0 / :p1 / :black / main lines are all visible. If
 * the main process itself is force-stopped, the tee dies with it, but everything flushed before
 * the kill is already on disk.
 *
 * Filter (isTeeWorthy): a substring list, NOT the Pine tag — the Pine handleBridge storm
 * (thousands of File.exists/isDirectory lines per second) would fill any cap in ~a minute, so
 * Pine-tagged lines are kept ONLY when their message matches a kept substring (e.g. "loadUrl").
 * The known noise ClassInvocationStub ENOENT lines are excluded outright (mylog #3: 367/383
 * E-lines, audit-verified noise). Keep the list in sync with LogcatReader's `interesting` list
 * where they overlap; the tee list is narrower on purpose (no bare "Pine").
 *
 * Cap / rotation (exact rule, quotable): logcat-diary.log is capped at 4 MB per file; when it
 * exceeds 4 MB the writer closes, the file is renamed to logcat-diary.log.1 (deleting the older
 * .1), and a fresh file is opened. Maximum on disk: 8 MB (current + previous). The file is NEVER
 * wiped on launch and AppLogger.clear() deliberately does NOT delete it (no Diagnostics view
 * shows it, so Clear must not silently erase crash evidence). A crashed session survives unless
 * more than 8 MB of FILTERED lines are written after the crash — at filtered rates (tens of
 * lines per second worst case, a few per second idle) that is hours of use, far beyond one
 * re-open + export. The export (LogsActivity) includes BOTH files, oldest first.
 *
 * What this still cannot capture (honest limits): lines from OTHER UIDs are invisible to any
 * app — system_server's am_proc_died / am_kill / PEM force-stop lines can only come from a full
 * logcat capture (adb / mylog). What the tee DOES capture is the dying process's own last lines
 * (FATAL, System.exit, Chromium terminator, ChildProcessService destroy) plus CloneLab's own
 * watchdog/diary mirrors — the same evidence mylog #3 used to find the Task-click killer, minus
 * the system_server half. The tee also cannot run before the main process starts (App.onCreate);
 * the buffer dump on start backfills the ~30 s before that.
 *
 * Never throws, never blocks startup: start() swallows everything; a failed exec logs one
 * AppLogger FAILURE line and the tee retries with backoff (Patch 104 watchdog, below) instead
 * of silently never running for this launch. A failed tee write drops that line and reopens
 * the writer — the tee never dies because of one bad line.
 *
 * Patch 104 (P104-4) watchdog: the tee used to die silently — readLine() returning null
 * (logcat stream EOF) broke the loop with no log at all, and openWriter() returning null
 * dropped every kept line with a bare `continue`. Both paths now log a FAILURE line, and
 * when an attempt ends the watchdog restarts the tee (up to MAX_TEE_RESTARTS times, with
 * growing backoff, never a spin-loop) and logs each restart with the previous exit reason.
 * If restarts are exhausted it logs one FAILURE line and stops trying for this launch.
 * No death TIME is ever asserted: the log says only what happened (EOF / read failed /
 * writer null / restart attempt N), because a gap with no tee-worthy lines looks exactly
 * like a dead tee until a kept line arrives.
 *
 * Patch 105 (P105-3) — why P104-4 still missed the stall, proven from the code (the
 * #28/#29 exports only confirm the symptom): P104-4 is an EXIT watchdog — it runs only
 * AFTER runTeeAttempt returns. A tee thread blocked forever in BufferedReader.readLine(),
 * with a live logcat child that emits nothing, NEVER returns: no exit line, no restart,
 * and `running` stays true (it is cleared only in runTeeAttempt's finally, or by stop()), so the export
 * says "Tee running now: yes" while the diary gains nothing. That is exactly #28/#29:
 * tee instances 2 (pid 21289, from 21:53:27) and 4 (pid 16121, from ~22:18) captured ZERO
 * lines — not even their own "tee started" line — with zero watchdog lines, while instances
 * 1 and 3 worked for minutes; instance 3 then stopped mid-session at 22:10:02, again with
 * no exit line. So the P104-4 loop cannot be the repair for a stuck read — a second,
 * concurrent watchdog is needed that watches PROGRESS, not thread life: it emits a
 * heartbeat log line every 10 s (LogcatTeeHeartbeat, kept by the filter below) and, if no
 * heartbeat has been seen back for 30 s while `running` is true, destroys the logcat
 * child — which forces readLine() to EOF/throw, so the P104-4 loop restarts the attempt
 * and logs it. A heartbeat the tee itself logs proves the stream flows even when the app
 * is idle (an idle app legitimately produces no kept lines, so "no kept line" alone can
 * never prove death). The child's stderr is drained on its own thread too: Runtime.exec
 * leaves it undrained, and a child blocked on a full stderr pipe stalls stdout the same
 * way — the other candidate cause for a silent-but-live child. The export header now also
 * prints the age of the last line read and the last heartbeat seen, so the next audit can
 * tell stuck from live from the export alone.
 */
object LogcatTee {
    private const val FILE_NAME = "logcat-diary.log"
    private const val ROTATED_NAME = "logcat-diary.log.1"
    private const val MAX_BYTES = 4 * 1024 * 1024L
    private const val ROTATION_CHECK_EVERY_LINES = 50
    /** Patch 104 (P104-4): bounded tee restarts after an attempt ends. */
    private const val MAX_TEE_RESTARTS = 5
    /** Patch 104 (P104-4): backoff before restart attempts 1..5 (ms). */
    private val TEE_RESTART_DELAYS_MS = longArrayOf(2000L, 5000L, 10000L, 20000L, 30000L)

    /**
     * Patch 105 (P105-3): liveness-watchdog tuning. The watchdog
     * thread polls every WATCHDOG_POLL_MS and emits one heartbeat
     * log line per poll (tag LogcatTeeHeartbeat — kept by the filter
     * below, so each heartbeat also lands in the diary as proof the
     * tee was alive then). A heartbeat not seen back within
     * HEARTBEAT_STUCK_AFTER_MS means the stream is stuck, not idle:
     * 3 missed heartbeats is far beyond any GC pause or buffer-dump
     * backlog, and an idle app still logs its own heartbeat. After a
     * forced destroy the watchdog waits at least
     * STUCK_DESTROY_QUIET_MS before acting again, so a destroy that
     * did not unblock readLine() cannot spam the diary.
     *
     * Patch 107 (Rank 1 — Quiet Host): vivo PEM force-stops the
     * whole app every ~150 s, and its trigger (vivo's own doc) is
     * an app "active in the background frequently" with power
     * consumption "higher than the preset threshold". The tee was
     * the host's biggest background cost: a continuous logcat
     * stream that flushed to disk after EVERY kept line, 24/7,
     * even while the user was inside a clone. Two changes,
     * neither deletes the tee (the user's whole diagnostic
     * workflow depends on the diary): (a) batched flush — the
     * writer is flushed at most once per second
     * (FLUSH_INTERVAL_MS) instead of after every line, so a burst
     * of kept lines costs one write, not N; a hard kill can lose
     * at most ~1 s of kept lines (the writer's 8 KB buffer is
     * also flushed on rotation and on attempt end). (b) a
     * Settings toggle ("tee_disable_during_clone", default ON =
     * tee pauses during clone sessions): when ON and a clone is
     * in the foreground, the watchdog pauses the tee — it destroys
     * the logcat child, the attempt exits with reason "paused"
     * (NOT counted against MAX_TEE_RESTARTS), and the tee restarts
     * by itself when the clone leaves the foreground (or the toggle
     * is turned off). Default ON is safe because mylog (full system
     * logcat, started before CloneLab) contains every diary line
     * AND the system lines the diary cannot see (am_kill/PEM,
     * am_proc_start, F/libc SIGSEGV — the diary covers only this
     * app's own UID); the Diagnostics export's internal-state
     * sections (HOOK HEALTH, gate, NativeLib .so size, WebView
     * resolver, MEMORY) are computed live at export time and do
     * not depend on the tee. While paused the watchdog emits no
     * heartbeat and does no stuck-destroy. The export header says
     * when the tee is paused, so a "no diary" export is
     * explainable instead of looking like a dead tee.
     *
     * Patch 107 (Diagnostics master toggle, user decision
     * 2026-12-10 — OFF normally, ON only when debugging is
     * needed): the tee and the sampler are gated on the
     * Diagnostics switch in Settings (DIAGNOSTICS_ENABLED_KEY,
     * default OFF). start() returns without starting when it is
     * OFF, and stop() ends a running tee at once (the toggle
     * takes effect right away, no restart needed). The export
     * header labels the off state ("Diagnostics OFF — diary not
     * running"), so an empty diary reads as a setting, not a dead
     * tee. BlackWatchdog is NOT gated — it is a keep-alive, not a
     * diagnostic.
     */
    private const val WATCHDOG_POLL_MS = 10000L
    private const val HEARTBEAT_STUCK_AFTER_MS = 30000L
    private const val STUCK_DESTROY_QUIET_MS = 60000L
    /** Tag of the watchdog heartbeat log line (also a KEEP entry). */
    private const val HEARTBEAT_TAG = "LogcatTeeHeartbeat"
    /**
     * Patch 107 (Rank 1): batched flush — the diary writer is
     * flushed at most once per this interval instead of after
     * every kept line.
     */
    private const val FLUSH_INTERVAL_MS = 1000L
    /** Patch 107: how long runTee sleeps between pause checks while paused. */
    private const val PAUSED_WAIT_MS = 5000L
    /** Patch 107: Settings toggle key (SwitchPreferenceCompat in setting.xml). */
    private const val PREF_KEY_TEE_DISABLE_DURING_CLONE = "tee_disable_during_clone"
    /**
     * Patch 107 (Diagnostics master toggle, user decision
     * 2026-12-10): the Settings key for the Diagnostics ON/OFF
     * switch ("diagnostics_enabled", default OFF). Public so
     * MemorySampler reads the same key — one source of truth,
     * no drift. When OFF, the tee never starts and the sampler
     * never runs; the host's background diagnostic work is fully
     * off (mylog covers the log lines). When ON, the tee runs
     * with the 1 s batched flush and the sampler at 60 s.
     */
    const val DIAGNOSTICS_ENABLED_KEY = "diagnostics_enabled"

    @Volatile private var started = false
    @Volatile private var running = false
    // Patch 107-fix (second audit, blocker B1): the tee's
    // generation/epoch. Every start() and every stop() bumps it;
    // a runTee thread captures the generation it was spawned with
    // and returns as soon as it is stale. Without this, stop()
    // left a sleeping runTee thread alive (pause-wait 5 s, or
    // restart backoff up to 30 s) and a quick Diagnostics
    // OFF->ON flip let start() spawn a second runTee thread —
    // two concurrent logcat children writing the same diary
    // through separate writers, plus the stale thread later
    // clearing `started` and killing the new tee.
    @Volatile private var teeGeneration = 0
    /** Patch 107: true while the tee is paused by the Settings toggle (clone in foreground). */
    @Volatile private var teePaused = false
    /** Patch 114/117: the tee-pause line was already logged for this clone session. */
    @Volatile private var pauseSuppressedLogged = false
    /** Patch 107: set by the watchdog before destroying a child for a pause; the attempt then reports reason "paused". */
    @Volatile private var pausedDestroyIssued = false
    /** Patch 107: application context, kept so the watchdog thread can read the toggle and check for a foreground clone. */
    @Volatile private var appContext: Context? = null
    /** Patch 105 (P105-3): true once the watchdog thread is running. */
    @Volatile private var watchdogStarted = false
    /** Patch 105 (P105-3): the logcat child of the current attempt. Fully qualified: this file imports android.os.Process, which is a different class. */
    @Volatile private var currentLogcatProcess: java.lang.Process? = null
    /** Patch 105 (P105-3): wall time of the last line readLine() returned (any line, kept or not). */
    @Volatile private var lastLineReadMs = 0L
    /** Patch 105 (P105-3): wall time the tee last read back a heartbeat line (0 = never). */
    @Volatile private var lastHeartbeatSeenMs = 0L
    /** Patch 105 (P105-3): wall time of the first heartbeat the watchdog emitted (0 = none yet). */
    @Volatile private var firstHeartbeatSentMs = 0L
    /** Patch 105 (P105-3): wall time the watchdog last destroyed a stuck child (0 = never). */
    @Volatile private var lastStuckDestroyMs = 0L
    /** Patch 105 (P105-3): set by the watchdog before destroying a stuck child; the attempt then reports reason "stuck" instead of "eof". */
    @Volatile private var stuckDestroyIssued = false
    // Patch 115 (item 2): diary watermark — threadtime timestamp
    // (first 18 chars, "MM-DD HH:MM:SS.mmm") and full text of
    // the last kept line written. A restart re-dumps the logcat
    // ring buffer; kept lines older than the watermark are
    // duplicates of lines already in the diary and are skipped
    // instead of written again. Seeded once from the diary
    // tail so a process restart dedupes too. Null = no
    // watermark yet (nothing written / tail unreadable): every
    // kept line is written, exactly as before.
    @Volatile private var watermarkTimestamp: String? = null
    @Volatile private var watermarkLine: String? = null
    @Volatile private var watermarkSeeded = false
    // Patch 115 (item 2): set when a tail-start (-T) attempt
    // ends with zero lines read — the logcat on this device
    // may not accept -T. Later attempts then use the plain
    // full-dump command (Patch 114 behaviour).
    @Volatile private var tailStartFailed = false

    /**
     * Substrings that make a logcat line worth keeping. Matched against the whole line (tag +
     * message), so "cr_" catches every Chromium tag and "loadUrl" catches the Pine loadUrl line
     * without keeping the Pine storm. Case-sensitive, like LogcatReader's list.
     */
    private val KEEP = listOf(
        "AndroidRuntime",
        "FATAL EXCEPTION",
        "FATAL",
        "has died",
        "CloneLabDiagnostics",
        "BlackBox",
        "BlackBoxLoader",
        "Patch135",
        "MakoGate",
        "MAKO",
        "cr_",
        // Patch 100 (Q2): Diagnostics #17's crash lines were missing
        // from the LOGCAT DIARY copy ("Crashing due to uncaught Java
        // exception" appears only in the SYSTEM LOGCAT copy) — the
        // "chromium" tag and the "Service not registered" message match
        // none of the old substrings ("cr_" does catch the cr_JniAndroid
        // tag, but the explicit entry documents the intent). Logcat is
        // system-wide, so :p0's diary can capture :p1's Chromium lines.
        "cr_JniAndroid",
        "Crashing due to uncaught Java exception",
        "Service not registered",
        "WebView",
        "ChildProcess",
        "System.exit",
        "System.err",
        "LibraryProcessType",
        "loadUrl",
        "web.matchu",
        "aw_browser_terminator",
        "tombstone",
        "SIGSEGV",
        "ANR",
        "WIN DEATH",
        "Force finishing",
        "Force stopping",
        "Killing ",
        "Uncaught",
        "UNCAUGHT_EXCEPTION",
        // Patch 105 (P105-2): the single most informative renderer
        // line — BActivityThread's Slog.e "Unable to instantiate
        // service ..." — matched NONE of the old substrings on its
        // own merits (in #29 it survived in the System Logcat section
        // via LogcatReader's E-level fallback (\s[EF]\s) — the line
        // is E-level; the DexPathList path holds only lowercase
        // "com.google.android.webview", no capital-W "WebView", so
        // the case-sensitive "WebView" substring never matched —
        // Patch 105-fix1 correction of the P105 "via WebView" claim).
        // The System.err CNFE stack lines were already kept
        // ("System.err" above) — the #28 "CNFE = 0" was NOT a tee
        // filter miss: the tee was stuck (P105-3) and the AppLogger
        // diary never receives printStackTrace lines at all (fixed
        // Bcore-side in BActivityThread.createService, P105-2).
        // "SandboxedProcessService" keeps every renderer bind/create
        // line whatever its tag.
        "BActivityThread",
        "Unable to instantiate service",
        "ClassNotFoundException",
        "SandboxedProcessService",
        // Patch 105 (P105-3): the watchdog heartbeat — kept so each
        // heartbeat lands in the diary as proof the tee was alive.
        "LogcatTeeHeartbeat",
        // Patch 117: ANR watchdog / cold-stage markers. The tee
        // pauses during clone foreground even with Diagnostics ON
        // (below), so these lines reach the diary only outside the
        // pause window; the watchdog's own patch117-anr.log file
        // is the complete record either way.
        "Patch117"
    )

    /** Fatal-level logcat lines (threadtime format: "... PID TID F TAG: msg"). */
    private val fatalLevel = Regex("\\sF\\s")

    /**
     * Starts the tee. Safe to call from App.onCreate in any process: only the main process
     * (process name == package name) actually starts; :black and :pN return immediately, so
     * there is exactly one tee (and one writer) per app launch. Idempotent.
     * Patch 107 (Diagnostics master toggle): returns without
     * starting when Diagnostics is OFF in Settings — the tee
     * must not run at all then. A later start() (after the user
     * turns Diagnostics on) works, because `started` stays false.
     */
    fun start(context: Context) {
        if (started) return
        try {
            val appContext = context.applicationContext
            if (!isMainProcess(appContext, appContext.packageName)) return
            if (!isDiagnosticsEnabled(appContext)) {
                AppLogger.info("LOGCAT_TEE", "Diagnostics off — logcat tee not started (turn Diagnostics on in Settings to record)")
                return
            }
            // Patch 105 (P105-3): set `started` ONLY after the
            // main-process check passed. Before, it was set first —
            // so a main process where isMainProcess() transiently
            // returned false at early startup (runningAppProcesses
            // not yet listing our own pid) kept started=true with no
            // thread ever spawned, and the tee silently never ran for
            // that launch. Non-main processes still return here with
            // started untouched, so a later start() call may retry.
            // Patch 105-fix1 (honest note): the benefit is
            // theoretical — the only caller is App.onCreate
            // (App.kt:73), once per process, so no second start()
            // call exists in practice to do the retry. The move is
            // kept: it is not worse than before, only unproven.
            // Patch 107-fix (third audit, nit N1): the watchdog
            // thread survives a stop()/start() (it is not
            // respawned — it only exits if it wakes while
            // `started` is false), so its heartbeat timestamps
            // would otherwise stay stale from before the flip
            // and it could spuriously destroy the new attempt's
            // child on its first poll (last heartbeat seen > 30 s
            // ago). Stamp them with now — a fresh 30 s grace
            // period, the same grace a fresh process start gets.
            // (Zero would be wrong: the stuck check treats a 0
            // lastSeen as "no heartbeat since firstHeartbeat",
            // and a 0 firstHeartbeat would read as infinitely
            // old — an immediate spurious destroy.) Stamped
            // BEFORE `started` is set, so the watchdog can never
            // wake up and read the stale values.
            val nowMs = System.currentTimeMillis()
            lastLineReadMs = nowMs
            lastHeartbeatSeenMs = nowMs
            firstHeartbeatSentMs = nowMs
            lastStuckDestroyMs = nowMs
            // Patch 107-fix (third audit): bump the generation
            // BEFORE setting `started` — a stale runTee thread
            // waking in between must see its generation already
            // retired, not `started` true with its own
            // generation still current.
            teeGeneration++
            val generation = teeGeneration
            started = true
            // Patch 107: keep the context so the watchdog thread
            // can read the tee toggle and check for a foreground
            // clone while the tee is paused.
            this.appContext = appContext
            val thread = Thread({ runTee(appContext, generation) }, "logcat-tee")
            thread.isDaemon = true
            thread.start()
            // Patch 105 (P105-3): the liveness watchdog runs on its
            // own daemon thread, concurrently with the tee — it must
            // be alive while the tee is blocked in readLine(), which
            // is exactly when the P104-4 exit-watchdog cannot run.
            if (!watchdogStarted) {
                watchdogStarted = true
                val watchdogThread = Thread({ runWatchdog() }, "logcat-tee-watchdog")
                watchdogThread.isDaemon = true
                // Patch 105-fix1: Thread.start() throwing (practically
                // unreachable) must not leave watchdogStarted=true
                // forever — reset it so a later start() can retry.
                // Deliberately NOT rethrown: the tee thread above
                // already started, and the outer catch would clear
                // `started` and kill it too.
                try {
                    watchdogThread.start()
                } catch (e: Throwable) {
                    watchdogStarted = false
                }
            }
        } catch (e: Throwable) {
            // Never let tee startup break app startup; a later launch retries.
            started = false
        }
    }

    /** True while the tee thread is alive and reading logcat. */
    fun isRunning(): Boolean = running

    /**
     * Patch 107 (Diagnostics master toggle): true when the user
     * turned Diagnostics on in Settings. Default false (OFF).
     * Read from the default SharedPreferences — the same store
     * the Settings switch persists to. Never throws.
     */
    fun isDiagnosticsEnabled(context: Context): Boolean {
        return try {
            PreferenceManager.getDefaultSharedPreferences(context.applicationContext)
                    .getBoolean(DIAGNOSTICS_ENABLED_KEY, false)
        } catch (e: Throwable) {
            false
        }
    }

    /**
     * Patch 117: mirror the Diagnostics toggle into
     * filesDir/diagnostics/patch117.enabled ("1"/"0") for the
     * clone-side ANR watchdog (Bcore cannot safely read the app
     * SharedPreferences from a guest process; the flag file is the
     * same cross-process pattern LiveTrace uses). Main process
     * only — a clone process must never write the host flag.
     * Called from App.onCreate and from the Settings toggle, so
     * the file always matches the switch from the first main
     * start after Patch 117. Absent file (clone launched before
     * any main start) means watchdog ON, fail-open. Never throws.
     */
    fun syncPatch117Flag(context: Context) {
        try {
            val appContext = context.applicationContext
            if (!isMainProcess(appContext, appContext.packageName)) return
            val dir = diagnosticsDir(appContext)
            if (!dir.exists()) dir.mkdirs()
            File(dir, "patch117.enabled").writeText(
                    if (isDiagnosticsEnabled(appContext)) "1" else "0",
                    Charsets.UTF_8)
        } catch (e: Throwable) {
            // A failed sync leaves the previous flag (or absent =
            // ON); instrumentation gating must never break startup.
        }
    }

    /**
     * Patch 107 (Diagnostics master toggle): stops a running tee
     * at once, so turning Diagnostics off takes effect right
     * away (no restart needed). Sets `started` false and destroys
     * the logcat child: the attempt's readLine() ends, runTee
     * sees `started` false and returns, and the watchdog loop
     * (while `started`) exits at its next poll. A later start()
     * works — `started` is false again. Safe to call when the tee
     * never started (no-op). Never throws.
     * Patch 107-fix (second audit, blocker B1): also bumps the
     * generation, so a runTee thread still asleep in the
     * pause-wait or the restart backoff retires instead of
     * restarting beside the next start(). Clears the shared
     * `running` flag and the child reference here too — the
     * stale attempt's finally guards both by generation, and
     * leaving them set would lie about the tee state when no
     * new tee starts.
     */
    fun stop() {
        try {
            teeGeneration++
            started = false
            running = false
            teePaused = false
            pausedDestroyIssued = false
            try {
                currentLogcatProcess?.destroy()
            } catch (ignored: Throwable) {
            }
            currentLogcatProcess = null
        } catch (ignored: Throwable) {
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

    private fun diagnosticsDir(context: Context): File {
        return File(context.filesDir, "diagnostics")
    }

    /** A logcat line is kept when it matches a KEEP substring or is fatal-level. */
    private fun isTeeWorthy(line: String): Boolean {
        // Known noise: the ClassInvocationStub ENOENT misses (mylog #3: 367/383 E-lines).
        if (line.contains("ClassInvocationStub")) return false
        for (sub in KEEP) {
            if (line.contains(sub)) return true
        }
        return fatalLevel.find(line) != null
    }

    private fun openWriter(context: Context): BufferedWriter? {
        return try {
            val dir = diagnosticsDir(context)
            if (!dir.exists()) dir.mkdirs()
            val file = File(dir, FILE_NAME)
            BufferedWriter(OutputStreamWriter(FileOutputStream(file, true), Charsets.UTF_8))
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Rotate when the file exceeds MAX_BYTES: close, rename current to .1 (deleting the older
     * .1), reopen a fresh file. Returns the writer to use next (the old one when no rotation
     * happened, a fresh one after rotation, null when reopening failed — the caller then
     * reopens on the next kept line).
     */
    private fun maybeRotate(context: Context, writer: BufferedWriter): BufferedWriter? {
        return try {
            val dir = diagnosticsDir(context)
            val file = File(dir, FILE_NAME)
            if (file.exists() && file.length() > MAX_BYTES) {
                try {
                    writer.close()
                } catch (ignored: Exception) {
                }
                val old = File(dir, ROTATED_NAME)
                if (old.exists()) old.delete()
                file.renameTo(old)
                openWriter(context)
            } else {
                writer
            }
        } catch (e: Exception) {
            writer
        }
    }

    /**
     * Patch 104 (P104-4): watchdog around one tee attempt. Runs on the same daemon thread
     * start() spawned; when an attempt ends (EOF, read failure, exec failure, unexpected
     * exception) it sleeps with growing backoff and restarts, up to MAX_TEE_RESTARTS times.
     * Bounded, so it can never spin-loop; after the last restart fails it logs one FAILURE
     * line, clears `started` so a later start() call may try again, and returns.
     */
    private fun runTee(context: Context, generation: Int) {
        var attempt = 0
        while (true) {
            // Patch 107 (Diagnostics master toggle): stop() sets
            // `started` false — return at once, never restart.
            // Patch 107-fix (second audit, blocker B1): the
            // generation check retires this thread after a
            // stop() — without it, a thread sleeping in the
            // pause-wait or the restart backoff would wake up
            // after an OFF->ON flip, see `started` true again,
            // and run beside the new tee thread. The loop-top
            // check also covers the backoff sleep (the loop
            // continues here after it).
            if (!started || generation != teeGeneration) return
            // Patch 107: a pause is NOT a failure — the watchdog
            // paused the tee because the Settings toggle says so
            // and a clone is in the foreground. Wait here (no
            // restart budget spent) until the watchdog unpauses,
            // then start a fresh attempt.
            if (teePaused) {
                try {
                    Thread.sleep(PAUSED_WAIT_MS)
                } catch (e: Exception) {
                    AppLogger.failure("LOGCAT_TEE", "Logcat tee pause-wait sleep interrupted; not restarting", e)
                    if (generation == teeGeneration) {
                        started = false
                    }
                    return
                }
                if (!started || generation != teeGeneration) return
                attempt = 0
                continue
            }
            val reason = runTeeAttempt(context, attempt, generation)
            // Patch 107 (Diagnostics master toggle): stop() may
            // have been called while the attempt ran — return
            // before any restart logic. (The generation check
            // also retires a thread whose attempt was running
            // when stop() bumped the generation.)
            if (!started || generation != teeGeneration) return
            // Patch 107: the attempt ended while paused (any exit
            // reason — e.g. the child died on its own during the
            // pause) OR with reason "paused" itself. Either way it
            // is a pause, not a failure: do not spend restart
            // budget on it. (Checking the reason as well as the
            // flag closes the narrow race where the watchdog
            // unpauses between the attempt's exit and this check —
            // without it, a "paused" exit would fall through to
            // the normal restart path and spend one budget.)
            if (reason == "paused" || teePaused) {
                attempt = 0
                continue
            }
            if (attempt >= MAX_TEE_RESTARTS) {
                AppLogger.failure("LOGCAT_TEE", "Logcat tee gave up after " + (attempt + 1)
                        + " attempts (last exit: " + reason + "); no further restarts this launch")
                // Patch 107-fix (second audit, blocker B1): only
                // the current generation may clear `started` — a
                // stale thread giving up after a stop() + start()
                // must not kill the new tee.
                if (generation == teeGeneration) {
                    started = false
                }
                return
            }
            val delayMs = if (attempt < TEE_RESTART_DELAYS_MS.size) TEE_RESTART_DELAYS_MS[attempt]
                    else TEE_RESTART_DELAYS_MS[TEE_RESTART_DELAYS_MS.size - 1]
            AppLogger.warning("LOGCAT_TEE", "Logcat tee exited (" + reason + "); restarting in "
                    + delayMs + " ms (attempt " + (attempt + 2) + " of " + (MAX_TEE_RESTARTS + 1) + ")")
            attempt++
            try {
                Thread.sleep(delayMs)
            } catch (e: Exception) {
                AppLogger.failure("LOGCAT_TEE", "Logcat tee watchdog sleep interrupted; not restarting", e)
                // Patch 107-fix (second audit, blocker B1): as
                // above — only the current generation may clear
                // `started`.
                if (generation == teeGeneration) {
                    started = false
                }
                return
            }
        }
    }

    /**
     * Patch 115 (item 2): threadtime timestamp prefix of a
     * logcat line ("MM-DD HH:MM:SS.mmm", 18 chars), or null
     * when the line does not carry one (banner lines such as
     * "--------- beginning of main"). Lexicographic order of
     * this prefix is chronological within a year; a year
     * rollover makes new lines compare older for one restart
     * window — diagnostics-only, and the watermark advances
     * again from the first line that passes.
     */
    private fun lineTimestamp(line: String): String? {
        if (line.length < 18) return null
        // Positions: 2 and 5 are '-', 8 is ' ', 11 and 14 are
        // ':', 17 is... "MM-DD HH:MM:SS.mmm": indexes
        // 0-1 MM, 2 '-', 3-4 DD, 5 ' ', 6-7 HH, 8 ':',
        // 9-10 MM, 11 ':', 12-13 SS, 14 '.', 15-17 mmm.
        if (line[2] != '-' || line[5] != ' ' || line[8] != ':'
                || line[11] != ':' || line[14] != '.') return null
        return line.substring(0, 18)
    }

    /**
     * Patch 115 (item 2): seed the watermark from the last
     * timestamped line of the current diary file, once per
     * process, on the tee thread. Reads only the file tail.
     * Any failure leaves the watermark null (no dedupe, Patch
     * 114 behaviour). Never throws.
     */
    private fun seedWatermark(context: Context) {
        if (watermarkSeeded) return
        watermarkSeeded = true
        try {
            val file = File(diagnosticsDir(context), FILE_NAME)
            if (!file.exists() || file.length() <= 0) return
            val tailBytes = 64 * 1024
            val skip = if (file.length() > tailBytes) file.length() - tailBytes else 0L
            val bytes = ByteArray((file.length() - skip).toInt())
            java.io.RandomAccessFile(file, "r").use { raf ->
                raf.seek(skip)
                raf.readFully(bytes)
            }
            val lines = String(bytes, Charsets.UTF_8).split("\n")
            for (i in lines.size - 1 downTo 0) {
                val ts = lineTimestamp(lines[i])
                if (ts != null) {
                    watermarkTimestamp = ts
                    watermarkLine = lines[i]
                    return
                }
            }
        } catch (ignored: Throwable) {
        }
    }

    /**
     * One tee attempt: exec logcat, stream it, write kept lines. Returns a short exit reason
     * ("eof", "read-failed", "exec-failed", "exception", "stopped", "stuck") for the watchdog
     * to log. Patch 104 (P104-4): the two previously silent failure paths now log — a null readLine
     * (EOF) logs a FAILURE line instead of breaking quietly, and a null writer logs once
     * (plus a recovery line with the dropped-line count when it opens again) instead of
     * dropping every kept line with a bare `continue`.
     * Patch 105 (P105-3): "stuck" is the reason when the P105-3 liveness watchdog destroyed
     * this attempt's logcat child (stuckDestroyIssued) — an EOF/read-failure right after a
     * forced destroy is a repair, not a fresh death, and the audit must be able to tell.
     */
    private fun runTeeAttempt(context: Context, attempt: Int, generation: Int): String {
        // Patch 115 (item 2): seed the dedupe watermark before
        // the first line of this process is read.
        seedWatermark(context)
        // Patch 115 (item 2): grace stamp per attempt. The
        // watchdog destroys the child when no heartbeat has
        // been seen for 30 s; without a fresh stamp a restart
        // attempt inherits the old lastSeen, so the watchdog
        // can destroy the new child while it is still working
        // through the buffer dump toward the first heartbeat —
        // a restart loop. Stamping here gives every attempt
        // the same 30 s the first attempt gets from start().
        val attemptStartMs = System.currentTimeMillis()
        lastLineReadMs = attemptStartMs
        lastHeartbeatSeenMs = attemptStartMs
        // Streaming logcat (no -d): dumps the current buffer first, then follows live.
        // Patch 115 (item 2): the FIRST attempt keeps the full
        // dump (crash backfill, Patch 99). Restart attempts
        // tail-start with "-T 500" (most recent 500 lines, then
        // follow): re-dumping the whole storm-filled buffer on
        // every restart delayed the first heartbeat and fed
        // the stuck/restart loop, and the watermark below
        // dedupes whatever overlap remains. If a tail attempt
        // reads zero lines, tailStartFailed flips and later
        // attempts use the plain command again.
        val useTail = attempt > 0 && !tailStartFailed
        val process = try {
            if (useTail) {
                Runtime.getRuntime().exec(arrayOf("logcat", "-v", "threadtime", "-T", "500"))
            } else {
                Runtime.getRuntime().exec(arrayOf("logcat", "-v", "threadtime"))
            }
        } catch (e: Exception) {
            AppLogger.failure("LOGCAT_TEE", "Could not start logcat tee", e)
            return "exec-failed"
        }
        // Patch 105 (P105-3): publish the child so the liveness
        // watchdog can destroy exactly this attempt's process, and
        // drain its stderr on its own thread — Runtime.exec leaves
        // stderr undrained, and a child blocked on a full stderr pipe
        // stalls stdout the same way a stuck read does (the other
        // candidate cause for a silent-but-live child). The drain
        // discards everything; logcat writes nothing useful there.
        currentLogcatProcess = process
        // Patch 106 (P106-2a): the logcat child is a component-less
        // process spawned by Runtime.exec — the system pushes it to
        // a high (cached) oom_adj, and #31's tee stalled within
        // seconds of every start while main kept writing heartbeats.
        // Best-effort: write a low oom_score_adj (0 — the lowest an
        // unprivileged process may write; negative needs
        // CAP_SYS_RESOURCE) so the child is no longer first in line
        // for the killer. Never throws, never breaks the tee: a
        // failed write is one debug line, and the tee runs exactly
        // as before.
        lowerLogcatChildOomScore(process)
        stuckDestroyIssued = false
        pausedDestroyIssued = false
        val stderrThread = Thread({
            try {
                process.errorStream.bufferedReader(Charsets.UTF_8).use { errReader ->
                    while (true) {
                        if (errReader.readLine() == null) break
                    }
                }
            } catch (ignored: Throwable) {
            }
        }, "logcat-tee-stderr")
        stderrThread.isDaemon = true
        stderrThread.start()
        running = true
        AppLogger.info("LOGCAT_TEE", "Continuous logcat tee started (filtered, main process only)"
                + if (attempt == 0) "" else " (restart attempt " + (attempt + 1) + ")")
        // Patch 107-fix (third audit, blocker B1 residual): the
        // attempt-entry window. runTee's loop-top check and
        // stop() can interleave — the thread passes the check,
        // stop() bumps the generation, and the thread still
        // execs a child here. Without this check it would
        // become a zombie tee (running forever after
        // Diagnostics OFF, writing the diary) and a second tee
        // would spawn on the next ON flip. Destroy the
        // just-exec'd child and return WITHOUT touching
        // `started` — the new tee (if any) owns it now.
        // Placed AFTER `running = true` on purpose: a check
        // before it would still leave a gap where stop() lands
        // between the check and `running = true`.
        if (!started || generation != teeGeneration) {
            try {
                process.destroy()
            } catch (ignored: Throwable) {
            }
            // Only clear the shared state if it is still ours
            // (a newer attempt publishes its own child first) —
            // never clear a newer attempt's `running` or child.
            // (Without this, `running` would stay true after
            // the zombie check and the export would lie about
            // "Tee running now".)
            if (currentLogcatProcess === process) {
                currentLogcatProcess = null
                running = false
            }
            return "stopped"
        }
        var writer: BufferedWriter? = null
        var linesSinceRotationCheck = 0
        // Patch 107 (Rank 1): wall time of the last diary flush
        // (0 = never flushed this attempt — flush on the first
        // kept line, so a short attempt still lands its lines).
        var lastFlushMs = 0L
        var droppedWhileWriterNull = 0
        var linesReadThisAttempt = 0
        var writerNullLogged = false
        var exitReason = "stopped"
        try {
            BufferedReader(InputStreamReader(process.inputStream, Charsets.UTF_8)).use { reader ->
                // Patch 107-fix (third audit, blocker B1 residual):
                // belt-and-braces — the generation is also checked
                // on every loop iteration, so a thread whose
                // generation goes stale between lines exits instead
                // of reading on. (The pre-loop check above is the
                // real fix; this closes any future gap. The child
                // is still destroyed by the finally below.)
                while (running && generation == teeGeneration) {
                    val raw: String? = try {
                        reader.readLine()
                    } catch (e: Exception) {
                        // Patch 107: a pause-destroy is not a
                        // failure — log it as an info line, not a
                        // FAILURE line, so the diary does not look
                        // like the tee died.
                        if (pausedDestroyIssued) {
                            AppLogger.info("LOGCAT_TEE", "Logcat tee paused (disabled during clone sessions); read ended by pause-destroy")
                            exitReason = "paused"
                        } else {
                            AppLogger.failure("LOGCAT_TEE", "Logcat tee stopped: read failed", e)
                            exitReason = if (stuckDestroyIssued) "stuck" else "read-failed"
                        }
                        stuckDestroyIssued = false
                        pausedDestroyIssued = false
                        break
                    }
                    if (raw == null) {
                        if (pausedDestroyIssued) {
                            AppLogger.info("LOGCAT_TEE", "Logcat tee paused (disabled during clone sessions); stream ended by pause-destroy")
                            exitReason = "paused"
                        } else {
                            AppLogger.failure("LOGCAT_TEE", "Logcat tee stopped: logcat stream reached EOF (readLine returned null)")
                            exitReason = if (stuckDestroyIssued) "stuck" else "eof"
                        }
                        stuckDestroyIssued = false
                        pausedDestroyIssued = false
                        break
                    }
                    // Patch 105 (P105-3): progress bookkeeping for the
                    // liveness watchdog — every line read (kept or
                    // not) proves the stream flows, and a heartbeat
                    // line read back proves the child is live right
                    // now. Checked BEFORE the filter, so a heartbeat
                    // counts even if the filter list ever changes.
                    lastLineReadMs = System.currentTimeMillis()
                    linesReadThisAttempt++
                    if (raw.contains(HEARTBEAT_TAG)) {
                        lastHeartbeatSeenMs = lastLineReadMs
                    }
                    if (!isTeeWorthy(raw)) continue
                    // Patch 115 (item 2): watermark dedupe. A
                    // restart re-dumps the ring buffer; kept
                    // lines older than the last written line are
                    // already in the diary. Same-timestamp lines
                    // pass unless they are the exact last line,
                    // so a burst sharing one millisecond is not
                    // dropped. Heartbeat bookkeeping above runs
                    // before this skip, so deduped heartbeats
                    // still prove the stream flows.
                    val rawTs = lineTimestamp(raw)
                    val wmTs = watermarkTimestamp
                    if (rawTs != null && wmTs != null
                            && (rawTs < wmTs || (rawTs == wmTs && raw == watermarkLine))) {
                        continue
                    }
                    try {
                        var w = writer
                        if (w == null) {
                            w = openWriter(context)
                            writer = w
                            if (w == null) {
                                droppedWhileWriterNull++
                                if (!writerNullLogged) {
                                    writerNullLogged = true
                                    AppLogger.failure("LOGCAT_TEE", "Logcat tee cannot open logcat-diary.log writer (openWriter returned null); dropping kept lines until the writer opens")
                                }
                                continue
                            }
                            if (droppedWhileWriterNull > 0) {
                                AppLogger.info("LOGCAT_TEE", "Logcat tee writer reopened after dropping " + droppedWhileWriterNull + " kept lines")
                                droppedWhileWriterNull = 0
                                writerNullLogged = false
                            }
                        }
                        // Redact before writing, same rule as the diary and LogcatReader.
                        w.write(AppLogger.redact(raw))
                        w.write("\n")
                        if (rawTs != null) {
                            watermarkTimestamp = rawTs
                            watermarkLine = raw
                        }
                        // Patch 107 (Rank 1): batched flush — flush
                        // at most once per second, not after every
                        // line. A burst of kept lines costs one
                        // write; a hard kill can lose at most ~1 s
                        // of kept lines (the writer's own buffer is
                        // also flushed on rotation and on attempt
                        // end, when the writer is closed).
                        val nowMs = System.currentTimeMillis()
                        if (nowMs - lastFlushMs >= FLUSH_INTERVAL_MS) {
                            w.flush()
                            lastFlushMs = nowMs
                        }
                        linesSinceRotationCheck++
                        if (linesSinceRotationCheck >= ROTATION_CHECK_EVERY_LINES) {
                            linesSinceRotationCheck = 0
                            writer = maybeRotate(context, w)
                        }
                    } catch (e: Exception) {
                        // One bad line never kills the tee: drop it, reopen on the next line.
                        try {
                            writer?.close()
                        } catch (ignored: Exception) {
                        }
                        writer = null
                    }
                }
            }
        } catch (e: Exception) {
            AppLogger.failure("LOGCAT_TEE", "Logcat tee stopped", e)
            exitReason = "exception"
        } finally {
            // Patch 107-fix (second audit, blocker B1): only the
            // current generation owns the shared state. A stale
            // attempt (retired by stop()) must not clear `running`
            // — the new attempt already set it true, and its read
            // loop would exit on the false — and must not
            // unpublish a newer attempt's child (only its own, by
            // identity). stop() itself already set running=false
            // and cleared the child reference, so leaving them
            // alone here is correct when stale. The per-attempt
            // cleanup below (close our writer, destroy our child)
            // still runs for a stale attempt — those are its own
            // resources, not shared state.
            if (generation == teeGeneration) {
                running = false
                // Patch 105 (P105-3): unpublish the child first, so the
                // liveness watchdog can never destroy a NEXT attempt's
                // process through a stale reference.
                if (currentLogcatProcess === process) {
                    currentLogcatProcess = null
                }
            }
            try {
                writer?.close()
            } catch (ignored: Exception) {
            }
            try {
                process.destroy()
            } catch (ignored: Exception) {
            }
            // Patch 115 (item 2): a tail-start attempt that read
            // nothing may mean this logcat rejects -T; fall back
            // to the plain command for later attempts.
            if (useTail && linesReadThisAttempt == 0 && !tailStartFailed) {
                tailStartFailed = true
                AppLogger.warning("LOGCAT_TEE", "Logcat tee tail-start (-T 500) read no lines; falling back to full buffer dump on later attempts")
            }
        }
        return exitReason
    }

    /**
     * Patch 106 (P106-2a/c), fixed in Patch 107-fix1: the native pid
     * of a java.lang.Process child. Direct java.lang.Process.pid()
     * does NOT compile against the Android compile stubs
     * (compileSdk 29, AGP 4.0.1, Kotlin 1.4.31) — the GitHub Actions
     * build failed with "Unresolved reference: pid" (LogcatTee.kt
     * 842), and the old comment claiming "compileSdk 29, so it
     * compiles" was WRONG. The ONLY path is reflection on the
     * "pid" field, resolved by String lookup, which has no
     * compile-time symbol to resolve — compile-safe by
     * construction. Returns -1 when reflection fails. Never throws.
     */
    private fun logcatChildPid(process: java.lang.Process): Int {
        try {
            val field = process.javaClass.getDeclaredField("pid")
            field.isAccessible = true
            val value = field.get(process)
            if (value is Number) return value.toInt()
        } catch (ignored: Throwable) {
        }
        return -1
    }

    /**
     * Patch 106 (P106-2a): best-effort low oom_score_adj for the
     * logcat child — one debug line per attempt (success or
     * failure), never throws. The line goes to logcat only (Log.d,
     * not the diary — no KEEP substring matches it, so the tee
     * cannot re-ingest its own line); the next audit reads it from
     * mylog / system logcat.
     */
    private fun lowerLogcatChildOomScore(process: java.lang.Process) {
        try {
            val pid = logcatChildPid(process)
            if (pid <= 0) {
                Log.d("LOGCAT_TEE", "Patch106 logcat child oom_score_adj NOT set (child pid unknown)")
                return
            }
            try {
                File("/proc/" + pid + "/oom_score_adj").writeText("0", Charsets.UTF_8)
                Log.d("LOGCAT_TEE", "Patch106 logcat child oom_score_adj set to 0 (pid=" + pid + ")")
            } catch (e: Throwable) {
                Log.d("LOGCAT_TEE", "Patch106 logcat child oom_score_adj NOT set (pid=" + pid + ": " + (e.message ?: e.javaClass.simpleName) + ")")
            }
        } catch (ignored: Throwable) {
        }
    }

    /**
     * Patch 106 (P106-2c): "pid=... state=X oom_score=N" for a
     * logcat child, or why it could not be read. /proc/pid/stat is
     * "pid (comm) state ..." — comm may contain spaces/parens, so
     * the state char is parsed from the LAST ')'. State meanings:
     * T = stopped/frozen (vivo fast_freezer uses SIGSTOP), R/S =
     * running/sleeping, Z = zombie. Never throws.
     */
    private fun describeLogcatChild(process: java.lang.Process): String {
        val pid = logcatChildPid(process)
        if (pid <= 0) return "pid=unknown (pid() and reflection both failed)"
        val stat = try {
            File("/proc/" + pid + "/stat").readText(Charsets.UTF_8)
        } catch (e: Throwable) {
            ""
        }
        val state = if (stat.isEmpty()) {
            "?"
        } else {
            val closeParen = stat.lastIndexOf(')')
            if (closeParen >= 0 && closeParen + 2 < stat.length) stat.substring(closeParen + 2, closeParen + 3) else "?"
        }
        val oomScore = try {
            File("/proc/" + pid + "/oom_score").readText(Charsets.UTF_8).trim()
        } catch (e: Throwable) {
            "?"
        }
        return "pid=" + pid + " state=" + state + " oom_score=" + oomScore
    }

    /**
     * Patch 105 (P105-3): the liveness watchdog. Runs on its own
     * daemon thread, concurrently with the tee — this is the whole
     * point: the P104-4 exit-watchdog lives inside runTee(), which
     * is blocked waiting for a stuck runTeeAttempt to return, so it
     * can never fire for a stuck read. This thread polls every
     * WATCHDOG_POLL_MS: it emits one heartbeat log line (which the
     * tee must read back — proof the stream flows even when the app
     * is idle and produces no kept lines) and, if no heartbeat has
     * been seen back for HEARTBEAT_STUCK_AFTER_MS while `running`
     * is true, destroys the current logcat child. Destroying the
     * child closes its stdout, so the stuck readLine() returns null
     * (or throws) and the P104-4 loop restarts the attempt and logs
     * it — the restart line then names reason "stuck" (see
     * runTeeAttempt). The watchdog never throws: a dead watchdog is
     * the P104-4 failure again, so every body is guarded and the
     * loop only ends when the tee gives up (started=false) or the
     * sleep is interrupted. One heartbeat per poll is ~6 lines/min
     * in the diary — negligible against the 4 MB cap, and each one
     * is dated proof the tee was alive then.
     */
    private fun runWatchdog() {
        var heartbeatCount = 0
        while (started) {
            try {
                Thread.sleep(WATCHDOG_POLL_MS)
            } catch (e: Exception) {
                // Patch 105-fix1: watchdog thread ending — reset so a
                // later start() can start a fresh one.
                watchdogStarted = false
                return
            }
            // Patch 105-fix1: `started` may have flipped false
            // during the sleep — do not emit one heartbeat after
            // stop.
            if (!started) {
                watchdogStarted = false
                return
            }
            try {
                // Patch 107: pause evaluation, before any
                // heartbeat. When the Settings toggle is ON and a
                // clone is in the foreground, the tee pauses — no
                // heartbeat, no stuck-destroy, the stream is
                // intentionally stopped. The destroy forces the
                // attempt's readLine() to end with reason
                // "paused" (see runTeeAttempt), and runTee waits
                // without spending restart budget until the
                // watchdog unpauses.
                val shouldPause = shouldPauseTee()
                if (shouldPause && !teePaused) {
                    teePaused = true
                    pausedDestroyIssued = true
                    AppLogger.info("LOGCAT_TEE", "Logcat tee paused (disabled during clone sessions — clone in foreground); restarts when the clone leaves the foreground")
                    try {
                        currentLogcatProcess?.destroy()
                    } catch (ignored: Throwable) {
                    }
                } else if (!shouldPause && teePaused) {
                    teePaused = false
                    AppLogger.info("LOGCAT_TEE", "Logcat tee resumed (clone no longer in foreground, or toggle off)")
                }
            } catch (e: Throwable) {
                // A failed pause check must never kill the
                // watchdog: fall through to the normal heartbeat
                // logic below.
            }
            if (teePaused) continue
            try {
                heartbeatCount++
                if (firstHeartbeatSentMs == 0L) {
                    firstHeartbeatSentMs = System.currentTimeMillis()
                }
                Log.d(HEARTBEAT_TAG, "LogcatTee heartbeat " + heartbeatCount)
                if (!running) continue
                val now = System.currentTimeMillis()
                val lastSeen = lastHeartbeatSeenMs
                val stuck = if (lastSeen == 0L) {
                    now - firstHeartbeatSentMs > HEARTBEAT_STUCK_AFTER_MS
                } else {
                    now - lastSeen > HEARTBEAT_STUCK_AFTER_MS
                }
                if (stuck && now - lastStuckDestroyMs > STUCK_DESTROY_QUIET_MS) {
                    lastStuckDestroyMs = now
                    stuckDestroyIssued = true
                    val waitedSec = if (lastSeen == 0L) {
                        (now - firstHeartbeatSentMs) / 1000
                    } else {
                        (now - lastSeen) / 1000
                    }
                    AppLogger.warning("LOGCAT_TEE", "Patch105 Diary tee restarted (stuck: no heartbeat seen for "
                            + waitedSec + " s; destroying logcat child to force a restart)")
                    // Patch 106 (P106-2c): BEFORE destroying, capture
                    // the stuck child's state — the next audit must be
                    // able to PROVE or REFUTE the freeze hypothesis
                    // (#31: tee stalled within seconds of every start
                    // while main kept writing heartbeats). state=T
                    // means frozen (SIGSTOP), R/S running/sleeping,
                    // Z zombie; oom_score shows how deep in the kill
                    // queue the child already was.
                    val child = currentLogcatProcess
                    if (child != null) {
                        AppLogger.warning("LOGCAT_TEE", "Patch106 logcat child state at destroy: " + describeLogcatChild(child))
                    }
                    try {
                        currentLogcatProcess?.destroy()
                    } catch (ignored: Throwable) {
                    }
                }
            } catch (e: Throwable) {
                // Never die: fall through to the next poll.
            }
        }
        // Patch 105-fix1: loop ended (started=false) — reset so a
        // later start() can start a fresh watchdog.
        watchdogStarted = false
    }

    /**
     * Patch 107: true when the Settings toggle says to pause the
     * tee during clone sessions AND a clone (:pN) is in the
     * foreground right now. The toggle defaults to true (tee
     * pauses during clone sessions) — mylog covers the log lines
     * (see the class KDoc); a missing context never pauses.
     */
    private fun shouldPauseTee(): Boolean {
        val context = appContext ?: return false
        return try {
            val disabled = PreferenceManager.getDefaultSharedPreferences(context)
                    .getBoolean(PREF_KEY_TEE_DISABLE_DURING_CLONE, true)
            if (!disabled || !isCloneRunning(context)) {
                pauseSuppressedLogged = false
                return false
            }
            // Patch 117 (reverses Patch 114 item 6): the pause now
            // applies even while Diagnostics is ON. Rationale: the
            // tee scans every logcat line of this UID (Mako/Agora
            // alone emit thousands) on a Helio G85 while the clone
            // is foreground/in call — that scan is own-code load
            // exactly when ANR freezes happen. Patch 114 kept the
            // tee running so the diary would capture the crash
            // window; Patch 117 captures that window differently:
            // the clone-side ANR watchdog writes its stack, cold
            // stages and PSS samples directly to patch117-anr.log
            // (exported as its own Diagnostics section), and mylog
            // still holds the full system logcat. What the diary
            // loses is only the clone-foreground window lines; the
            // pause toggle (default ON) can still be turned off in
            // Settings when a full diary is wanted. Logged once
            // per clone session, not per 10 s watchdog poll.
            if (!pauseSuppressedLogged) {
                pauseSuppressedLogged = true
                AppLogger.info("LOGCAT_TEE", "Patch117 logcat tee paused during clone session (also with Diagnostics ON; ANR stack goes to patch117-anr.log, full log in mylog)")
            }
            true
        } catch (e: Throwable) {
            false
        }
    }

    /** Patch 107: true when at least one clone (:pN) process is in the foreground. */
    private fun isCloneRunning(context: Context): Boolean {
        return try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val pkg = context.packageName
            val list = am.runningAppProcesses ?: return false
            for (info in list) {
                val name = info.processName ?: continue
                if (name.startsWith("$pkg:p")
                        && info.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND) return true
            }
            false
        } catch (e: Throwable) {
            false
        }
    }

    /**
     * The "=== LOGCAT DIARY ===" export section: previous (.1) + current, oldest first — the
     * full continuous record from app open, including crashed sessions. No getString() calls:
     * the export thread calls this too. Returns a "no diary yet" note instead of an empty
     * section so the export alone proves whether the tee ever ran.
     */
    fun exportText(context: Context): String {
        val out = StringBuilder()
        out.append("Continuous filtered logcat, from app open — every line below was written to this file the moment it appeared, flushed at most once per second (Patch 107 batched flush), so a hard kill can lose at most ~1 s of kept lines. Own UID only (Android does not let an app read other apps' logs). The Pine File.exists/isDirectory storm is excluded by design; kept: crashes, FATAL, process deaths this UID can see, Chromium (cr_*) + WebView + ChildProcessService lines, loadUrl, MakoGate, the LibraryProcessType collision, Patch 100: cr_JniAndroid + \"Crashing due to uncaught Java exception\" + \"Service not registered\". System-server lines (am_proc_died, am_kill, PEM force-stop) are NOT visible to any app and can only come from a full logcat capture (adb / mylog). Cap: 4 MB per file, current + previous = 8 MB max; the file is never wiped on launch. Patch 105: BActivityThread \"Unable to instantiate service\" / ClassNotFoundException / SandboxedProcessService lines are kept too, and the watchdog heartbeat (LogcatTeeHeartbeat, one line per 10 s) proves the tee was alive — a heartbeat older than 30 s with \"running: yes\" means the stream is stuck, and the watchdog destroys the logcat child and restarts (see the \"Patch105 Diary tee restarted\" line). Patch 106: the stuck threshold is 30 s (was 120 s), and the watchdog logs the logcat child's /proc state (state char + oom_score) at destroy time, so the next audit can tell whether the stall was a freeze. Patch 107: the diary is flushed at most once per second (not per line), and Settings has a toggle to pause the tee while a clone runs — when paused the header below says so.\n")
        // Patch 107 (Diagnostics master toggle): when Diagnostics
        // is OFF, say so plainly — an empty diary below is a
        // setting, not a dead tee. The HOOK HEALTH / gate / WebView
        // sections of the export are computed live and are
        // unaffected; only this diary section (and MEMORY, whose
        // sampler is off too) is empty/stale.
        if (!isDiagnosticsEnabled(context)) {
            out.append("Diagnostics OFF (Settings toggle) — the logcat diary is not running. Turn Diagnostics on in Settings to record; it takes effect right away. mylog (started before CloneLab) still has every log line. The HOOK HEALTH, gate and WebView sections below are computed live at export time and are unaffected; only this diary section and MEMORY are empty/stale.\n")
        }
        out.append("Tee running now: ").append(if (running) "yes" else "no")
        // Patch 107: say when the tee is paused on purpose, so a
        // "no diary" export reads as a setting, not a dead tee.
        if (teePaused) {
            out.append(" (PAUSED by Settings: logcat diary disabled while a clone runs)")
        }
        // Patch 105 (P105-3): "running: yes" alone lied in #28/#29
        // (stuck thread, running=true, zero lines) — so the header
        // now also prints how stale the stream is. Ages are computed
        // here, on the export thread, from the volatile timestamps
        // the tee and watchdog maintain.
        val nowMs = System.currentTimeMillis()
        if (lastLineReadMs == 0L) {
            out.append(" (no logcat line read yet)")
        } else {
            out.append(" (last logcat line read ").append((nowMs - lastLineReadMs) / 1000).append(" s ago)")
        }
        if (lastHeartbeatSeenMs == 0L) {
            out.append(" (heartbeat never seen)")
        } else {
            out.append(" (heartbeat seen ").append((nowMs - lastHeartbeatSeenMs) / 1000).append(" s ago)")
        }
        out.append("\n\n")
        val dir = diagnosticsDir(context)
        val current = File(dir, FILE_NAME)
        val previous = File(dir, ROTATED_NAME)
        var any = false
        try {
            if (previous.exists()) {
                val prevText = previous.readText(Charsets.UTF_8)
                if (prevText.isNotBlank()) {
                    out.append(prevText)
                    out.append("\n--- CURRENT LOGCAT DIARY ---\n")
                    any = true
                }
            }
        } catch (e: Exception) {
            out.append("(previous logcat diary could not be read: ").append(e.message ?: "?").append(")\n")
        }
        try {
            if (current.exists()) {
                val curText = current.readText(Charsets.UTF_8)
                if (curText.isNotBlank()) {
                    out.append(curText)
                    any = true
                }
            }
        } catch (e: Exception) {
            out.append("(current logcat diary could not be read: ").append(e.message ?: "?").append(")\n")
        }
        if (!any) {
            out.append("No logcat diary yet — the tee starts with the main process at app open; if this build just launched, open a cloned app, reproduce the crash, re-open CloneLab and export again.\n")
        }
        return out.toString()
    }
}
