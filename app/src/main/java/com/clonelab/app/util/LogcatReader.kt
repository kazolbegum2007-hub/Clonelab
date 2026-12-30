package com.clonelab.app.util

import java.io.BufferedReader
import java.io.InputStreamReader

/**
 * Reads the phone's log buffer for this app only and returns the lines
 * that matter for diagnosing a cloned app that will not open.
 *
 * Android only lets an app read its own UID's logcat (READ_LOGS is a
 * system permission), so other apps' logs never appear here. That is
 * enough for CloneLab: cloned apps run under CloneLab's own UID, so
 * their crashes (AndroidRuntime FATAL EXCEPTION, "Process ... has
 * died") and the BlackBox engine's own log lines are all in this UID's
 * buffer. This reader never clears the buffer (no "logcat -c"), so it
 * cannot erase the crash lines it is trying to show.
 *
 * Runs on a background thread: callers must not call [read] on the UI
 * thread, because "logcat -d" can take a few seconds on a busy phone.
 */
object LogcatReader {
    // Patch 99 (d): 2000 lines / 512 KB (was 500 / 200 KB). The system-log section is still only
    // the ring buffer's recent tail — the continuous record is the LOGCAT DIARY section (LogcatTee)
    // — but 500 lines under the Pine storm was one screen of noise; 2000 lines of FILTERED lines
    // (see `interesting` below) is a usable tail. The export's total size stays bounded.
    private const val MAX_LINES = 2000
    private const val MAX_CHARS = 512 * 1024
    private const val TIMEOUT_SECONDS = 15L

    data class Result(
        val text: String,
        val matchedLines: Int,
        val truncated: Boolean,
        val failed: Boolean = false,
        val error: String? = null
    )

    // Patch 99 (d): "pine" / "Pine" were REMOVED from this list. The Pine tag matches every
    // handleBridge storm line (File.exists/isDirectory/getDatabasePath, thousands per second),
    // so the old 500-line budget was spent on the storm and the crash lines never survived to the
    // export (Diagnostics #16). Pine lines are still kept when their MESSAGE matches a kept
    // substring below (e.g. "loadUrl"). Added the crash-relevant substrings the mylog #3
    // investigation actually needed — Chromium (cr_*), WebView, ChildProcessService, loadUrl,
    // MakoGate, the LibraryProcessType collision — plus the three Patch 100 (Q2) substrings
    // (cr_JniAndroid, "Crashing due to uncaught Java exception", "Service not registered",
    // needed because Diagnostics #17's crash lines matched none of the old ones) — kept in
    // sync with LogcatTee's KEEP list where they overlap. The hook-install lines
    // ("Hooking method ...") no longer appear here; their content is covered by the Hook
    // Health section instead.
    private val interesting = listOf(
        "AndroidRuntime",
        "FATAL EXCEPTION",
        "has died",
        "CloneLabDiagnostics",
        "BlackBox",
        "BlackBoxLoader",
        "Patch135",
        "MakoGate",
        "MAKO",
        "cr_",
        // Patch 100 (Q2): same three as LogcatTee's KEEP list — the
        // two lists are kept in sync (see the comment above this list).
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
        // Patch 105 (P105-2): same four as LogcatTee's KEEP list —
        // the two lists are kept in sync (see the comment above this
        // list). BActivityThread's "Unable to instantiate service"
        // Slog line matched none of the old substrings on its own
        // merits (in #29 it survived here via the E-level fallback
        // below (\s[EF]\s) — the line is E-level; the DexPathList
        // path holds only lowercase "com.google.android.webview",
        // no capital-W "WebView", so the case-sensitive "WebView"
        // substring never matched — Patch 105-fix1 correction of
        // the P105 "via WebView" claim); the heartbeat line
        // proves the main process was alive at export time.
        "BActivityThread",
        "Unable to instantiate service",
        "ClassNotFoundException",
        "SandboxedProcessService",
        "LogcatTeeHeartbeat"
    )

    fun read(): Result {
        val process = try {
            Runtime.getRuntime().exec(arrayOf("logcat", "-d", "-v", "threadtime"))
        } catch (e: Exception) {
            AppLogger.failure("LOGCAT", "Could not start logcat", e)
            return Result("", 0, false, failed = true, error = e.message ?: e.javaClass.simpleName)
        }
        val allLines = ArrayList<String>()
        try {
            BufferedReader(InputStreamReader(process.inputStream, Charsets.UTF_8)).use { reader ->
                var line: String?
                while (reader.readLine().also { line = it } != null) {
                    allLines.add(line!!)
                    if (allLines.size > 20000) {
                        // The buffer can be huge; keep only the tail.
                        allLines.subList(0, 5000).clear()
                    }
                }
            }
            // No Process.waitFor(long, TimeUnit) here on purpose: it needs
            // API 26 and this app's minSdk is 21. Poll exitValue() (API 1)
            // instead, and kill the process if it still runs past the deadline.
            val deadline = System.currentTimeMillis() + TIMEOUT_SECONDS * 1000
            var exited = false
            while (System.currentTimeMillis() < deadline) {
                try {
                    process.exitValue()
                    exited = true
                    break
                } catch (e: IllegalThreadStateException) {
                    Thread.sleep(100)
                }
            }
            if (!exited) {
                process.destroy()
            }
        } catch (e: Exception) {
            process.destroy()
            AppLogger.failure("LOGCAT", "Could not read system log", e)
            return Result("", 0, false, failed = true, error = e.message ?: e.javaClass.simpleName)
        }
        val matched = allLines.filter { line -> isInteresting(line) }
        val chosen: List<String>
        val truncated: Boolean
        if (matched.size >= 20) {
            chosen = matched.takeLast(MAX_LINES)
            truncated = matched.size > MAX_LINES
        } else {
            // Nothing crashed (yet): show the most recent lines so the
            // screen is still useful instead of empty.
            chosen = allLines.takeLast(150)
            truncated = allLines.size > 150
        }
        val body = chosen.joinToString("\n") { AppLogger.redact(it) }
        val header = buildString {
            append("System log — this app's UID only. Android does not let an app read other apps' logs.\n")
            append("Cloned apps run under CloneLab's UID, so their crashes appear here.\n")
            // Patch 99 (d): this is only the ring buffer's recent tail — older lines expire from
            // the buffer within ~30 s under heavy logging, so a crash from minutes ago is NOT
            // here. The LOGCAT DIARY section of the export holds the continuous record from
            // app open (LogcatTee, flushed per line, survives crashes).
            append("Recent tail only — older lines expire from this buffer; see the LOGCAT DIARY section for the continuous record from app open.\n")
            append("Lines kept: ${chosen.size}")
            if (truncated) append(" (oldest lines dropped)")
            append("\n\n")
        }
        val text = (header + body).take(MAX_CHARS)
        return Result(text, chosen.size, truncated)
    }

    private fun isInteresting(line: String): Boolean {
        // Patch 99 (d): the ClassInvocationStub ENOENT misses are known noise (mylog #3: 367/383
        // E-lines) — never interesting, even though they are E-level.
        if (line.contains("ClassInvocationStub")) return false
        if (interesting.any { line.contains(it) }) return true
        // threadtime format: "MM-DD HH:MM:SS.mmm  PID  TID LEVEL TAG: msg".
        // Level E (error) or F (fatal) anywhere in the line.
        val level = Regex("\\s[EF]\\s").find(line)
        return level != null
    }
}
