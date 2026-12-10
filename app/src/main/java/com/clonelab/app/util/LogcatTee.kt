package com.clonelab.app.util

import android.app.ActivityManager
import android.content.Context
import android.os.Process
import android.util.Log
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
 * and `running` stays true (it is cleared only in runTeeAttempt's finally), so the export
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
    /** Patch 104 (P104-4): bounded tee restarts after an attempt ends.
     * Patch 106-fix1: was 5 (6 attempts) — under #31's PROVEN
     * recurring-stall pattern (tee stalls within ~1-10 s of every
     * start) 6 attempts burn out in ~5.8 min, WORSE than P105's
     * 120 s threshold (~11 min survival). 19 restarts (20 attempts)
     * is the fix: each cycle is ~40-70 s (30 s stuck wait + backoff
     * 2 s growing to 30 s, capped), so 20 attempts survive ~14-23 min
     * (conservative floor 14+ min) in the same pattern — same-or-better
     * than P105, with 4x faster detection (30 s blind window, not
     * 120 s). Still finite: on a very long run the tee CAN still give
     * up, and the give-up line says so plainly (attempt + 1). */
    private const val MAX_TEE_RESTARTS = 19
    /** Patch 104 (P104-4): backoff before restarts (ms). Grows for the
     * first 5 restarts, then stays at 30000 ms — attempts 6..19 reuse
     * the last value (see runTee's clamp), so the array need not grow
     * with MAX_TEE_RESTARTS. */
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
     */
    private const val WATCHDOG_POLL_MS = 10000L
    private const val HEARTBEAT_STUCK_AFTER_MS = 30000L
    private const val STUCK_DESTROY_QUIET_MS = 60000L
    /** Tag of the watchdog heartbeat log line (also a KEEP entry). */
    private const val HEARTBEAT_TAG = "LogcatTeeHeartbeat"

    @Volatile private var started = false
    @Volatile private var running = false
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
        "LogcatTeeHeartbeat"
    )

    /** Fatal-level logcat lines (threadtime format: "... PID TID F TAG: msg"). */
    private val fatalLevel = Regex("\\sF\\s")

    /**
     * Starts the tee. Safe to call from App.onCreate in any process: only the main process
     * (process name == package name) actually starts; :black and :pN return immediately, so
     * there is exactly one tee (and one writer) per app launch. Idempotent.
     */
    fun start(context: Context) {
        if (started) return
        try {
            val appContext = context.applicationContext
            if (!isMainProcess(appContext, appContext.packageName)) return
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
            started = true
            val thread = Thread({ runTee(appContext) }, "logcat-tee")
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
    private fun runTee(context: Context) {
        var attempt = 0
        while (true) {
            val reason = runTeeAttempt(context, attempt)
            if (attempt >= MAX_TEE_RESTARTS) {
                AppLogger.failure("LOGCAT_TEE", "Logcat tee gave up after " + (attempt + 1)
                        + " attempts (last exit: " + reason + "); no further restarts this launch")
                started = false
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
                started = false
                return
            }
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
    private fun runTeeAttempt(context: Context, attempt: Int): String {
        // Streaming logcat (no -d): dumps the current buffer first, then follows live.
        // No "-T" / time filter: the buffer dump is the backfill for the seconds before the
        // tee started, and the KEEP filter drops the storm from it.
        val process = try {
            Runtime.getRuntime().exec(arrayOf("logcat", "-v", "threadtime"))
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
        var writer: BufferedWriter? = null
        var linesSinceRotationCheck = 0
        var droppedWhileWriterNull = 0
        var writerNullLogged = false
        var exitReason = "stopped"
        try {
            BufferedReader(InputStreamReader(process.inputStream, Charsets.UTF_8)).use { reader ->
                while (running) {
                    val raw: String? = try {
                        reader.readLine()
                    } catch (e: Exception) {
                        AppLogger.failure("LOGCAT_TEE", "Logcat tee stopped: read failed", e)
                        exitReason = if (stuckDestroyIssued) "stuck" else "read-failed"
                        stuckDestroyIssued = false
                        break
                    }
                    if (raw == null) {
                        AppLogger.failure("LOGCAT_TEE", "Logcat tee stopped: logcat stream reached EOF (readLine returned null)")
                        exitReason = if (stuckDestroyIssued) "stuck" else "eof"
                        stuckDestroyIssued = false
                        break
                    }
                    // Patch 105 (P105-3): progress bookkeeping for the
                    // liveness watchdog — every line read (kept or
                    // not) proves the stream flows, and a heartbeat
                    // line read back proves the child is live right
                    // now. Checked BEFORE the filter, so a heartbeat
                    // counts even if the filter list ever changes.
                    lastLineReadMs = System.currentTimeMillis()
                    if (raw.contains(HEARTBEAT_TAG)) {
                        lastHeartbeatSeenMs = lastLineReadMs
                    }
                    if (!isTeeWorthy(raw)) continue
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
                        // Flush per line: this is what makes the file crash-surviving.
                        w.flush()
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
            running = false
            // Patch 105 (P105-3): unpublish the child first, so the
            // liveness watchdog can never destroy a NEXT attempt's
            // process through a stale reference.
            currentLogcatProcess = null
            try {
                writer?.close()
            } catch (ignored: Exception) {
            }
            try {
                process.destroy()
            } catch (ignored: Exception) {
            }
        }
        return exitReason
    }

    /**
     * Patch 106 (P106-2a/c), fix2: the native pid of a
     * java.lang.Process child — reflection ONLY. Android's
     * java.lang.Process (from the compileSdk's android.jar, the
     * bootclasspath for Android builds) has NO pid() method: the
     * JDK's Process.pid() is Java 9+ and does not exist on Android,
     * so a direct call does not compile — "Unresolved reference:
     * pid" killed both P106 GitHub runs (fix2 deletes the call).
     * The only way is reflection on the "pid" field — and Android's
     * hidden-API rules may block even that read on the phone, so
     * any failure returns -1 and the Log.d line reports
     * success/failure; the tee works either way. Never throws.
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
        if (pid <= 0) return "pid=unknown (reflection failed)"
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
     * The "=== LOGCAT DIARY ===" export section: previous (.1) + current, oldest first — the
     * full continuous record from app open, including crashed sessions. No getString() calls:
     * the export thread calls this too. Returns a "no diary yet" note instead of an empty
     * section so the export alone proves whether the tee ever ran.
     */
    fun exportText(context: Context): String {
        val out = StringBuilder()
        out.append("Continuous filtered logcat, from app open — every line below was written to this file the moment it appeared, flushed per line, so a crash loses nothing already written. Own UID only (Android does not let an app read other apps' logs). The Pine File.exists/isDirectory storm is excluded by design; kept: crashes, FATAL, process deaths this UID can see, Chromium (cr_*) + WebView + ChildProcessService lines, loadUrl, MakoGate, the LibraryProcessType collision, Patch 100: cr_JniAndroid + \"Crashing due to uncaught Java exception\" + \"Service not registered\". System-server lines (am_proc_died, am_kill, PEM force-stop) are NOT visible to any app and can only come from a full logcat capture (adb / mylog). Cap: 4 MB per file, current + previous = 8 MB max; the file is never wiped on launch. Patch 105: BActivityThread \"Unable to instantiate service\" / ClassNotFoundException / SandboxedProcessService lines are kept too, and the watchdog heartbeat (LogcatTeeHeartbeat, one line per 10 s) proves the tee was alive — a heartbeat older than 30 s with \"running: yes\" means the stream is stuck, and the watchdog destroys the logcat child and restarts (see the \"Patch105 Diary tee restarted\" line). Patch 106: the stuck threshold is 30 s (was 120 s), and the watchdog logs the logcat child's /proc state (state char + oom_score) at destroy time, so the next audit can tell whether the stall was a freeze.\n")
        out.append("Tee running now: ").append(if (running) "yes" else "no")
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
