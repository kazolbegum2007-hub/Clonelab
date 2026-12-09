package com.clonelab.app.util

import android.app.ActivityManager
import android.content.Context
import android.os.Process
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

    @Volatile private var started = false
    @Volatile private var running = false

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
        "UNCAUGHT_EXCEPTION"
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
        started = true
        try {
            val appContext = context.applicationContext
            if (!isMainProcess(appContext, appContext.packageName)) return
            val thread = Thread({ runTee(appContext) }, "logcat-tee")
            thread.isDaemon = true
            thread.start()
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
     * ("eof", "read-failed", "exec-failed", "exception", "stopped") for the watchdog to log.
     * Patch 104 (P104-4): the two previously silent failure paths now log — a null readLine
     * (EOF) logs a FAILURE line instead of breaking quietly, and a null writer logs once
     * (plus a recovery line with the dropped-line count when it opens again) instead of
     * dropping every kept line with a bare `continue`.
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
                        exitReason = "read-failed"
                        break
                    }
                    if (raw == null) {
                        AppLogger.failure("LOGCAT_TEE", "Logcat tee stopped: logcat stream reached EOF (readLine returned null)")
                        exitReason = "eof"
                        break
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
     * The "=== LOGCAT DIARY ===" export section: previous (.1) + current, oldest first — the
     * full continuous record from app open, including crashed sessions. No getString() calls:
     * the export thread calls this too. Returns a "no diary yet" note instead of an empty
     * section so the export alone proves whether the tee ever ran.
     */
    fun exportText(context: Context): String {
        val out = StringBuilder()
        out.append("Continuous filtered logcat, from app open — every line below was written to this file the moment it appeared, flushed per line, so a crash loses nothing already written. Own UID only (Android does not let an app read other apps' logs). The Pine File.exists/isDirectory storm is excluded by design; kept: crashes, FATAL, process deaths this UID can see, Chromium (cr_*) + WebView + ChildProcessService lines, loadUrl, MakoGate, the LibraryProcessType collision, Patch 100: cr_JniAndroid + \"Crashing due to uncaught Java exception\" + \"Service not registered\". System-server lines (am_proc_died, am_kill, PEM force-stop) are NOT visible to any app and can only come from a full logcat capture (adb / mylog). Cap: 4 MB per file, current + previous = 8 MB max; the file is never wiped on launch.\n")
        out.append("Tee running now: ").append(if (running) "yes" else "no").append("\n\n")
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
