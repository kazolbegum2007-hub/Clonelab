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
    private const val MAX_LINES = 500
    private const val MAX_CHARS = 200 * 1024
    private const val TIMEOUT_SECONDS = 15L

    data class Result(
        val text: String,
        val matchedLines: Int,
        val truncated: Boolean,
        val failed: Boolean = false,
        val error: String? = null
    )

    private val interesting = listOf(
        "AndroidRuntime",
        "FATAL EXCEPTION",
        "has died",
        "CloneLabDiagnostics",
        "BlackBox",
        "BlackBoxLoader",
        "pine",
        "Pine"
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
            append("Lines kept: ${chosen.size}")
            if (truncated) append(" (oldest lines dropped)")
            append("\n\n")
        }
        val text = (header + body).take(MAX_CHARS)
        return Result(text, chosen.size, truncated)
    }

    private fun isInteresting(line: String): Boolean {
        if (interesting.any { line.contains(it) }) return true
        // threadtime format: "MM-DD HH:MM:SS.mmm  PID  TID LEVEL TAG: msg".
        // Level E (error) or F (fatal) anywhere in the line.
        val level = Regex("\\s[EF]\\s").find(line)
        return level != null
    }
}
