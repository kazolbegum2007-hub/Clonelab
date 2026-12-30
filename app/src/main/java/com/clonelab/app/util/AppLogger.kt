package com.clonelab.app.util

import android.content.Context
import android.os.Process
import android.util.Log
import java.io.File
import java.io.RandomAccessFile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Lightweight, privacy-conscious diagnostic log stored in the app's private files directory.
 *
 * Patch 99 (d) — crash-surviving sessions: every line carries the writer's pid, the main process
 * writes a "=== new session ===" line at launch and a "=== session ended cleanly ===" line from a
 * shutdown hook (best-effort: SIGKILL / force-stop / native crash never run shutdown hooks, so a
 * missing clean-shutdown line is the crash signal), and the next launch marks a previous session
 * that has no clean-shutdown line as ended WITHOUT clean shutdown. The file is never wiped on
 * launch — rotation only renames current to .1 (2 MB cap, see MAX_BYTES). Each write opens,
 * writes and closes the file (appendText), so a line is on disk the moment the call returns —
 * a crash loses nothing already written. NOTE: @Synchronized below is per-process only; :p0 /
 * :p1 / :black / main all append to this one file, so the length-check + rename rotation can
 * race across processes (two processes may both rotate; the .1 is then the loser's file). Lines
 * themselves are single O_APPEND writes and stay intact.
 */
object AppLogger {
    private const val TAG = "CloneLabDiagnostics"
    private const val MAX_BYTES = 2 * 1024 * 1024L
    private const val FILE_NAME = "clonelab-diagnostics.log"
    private const val SESSION_TAIL_BYTES = 64 * 1024
    @Volatile private var appContext: Context? = null
    @Volatile private var shutdownHookRegistered = false

    fun initialize(context: Context) {
        appContext = context
        // Patch 99 (d): session boundary, main process only — the
        // stub processes (:pN / :black) also run this Application and
        // would each write their own boundary, so only the process
        // whose name is the bare package writes one. Order matters:
        // read the previous session's tail FIRST, then the crash
        // marker (if any), then the new session line, then the
        // existing "process started" line below.
        if (isMainProcess(context)) {
            markPreviousSessionEnd()
            writeSessionStart()
            registerShutdownHook()
        }
        // Patch 89 (diagnostics only, not a fix): record WHICH process this
        // is. Diagnostics #22 showed a 3rd process starting 8s after the
        // first two at CloneLab launch, but the log did not name the
        // processes — so the slow-start cause could not be proven. With the
        // process name in the line, the next slow-start report shows whether
        // the late process is the main process, the :black service, or a
        // :pN clone stub.
        info("APP", "Application process started (process=${processName()})")
    }

    private fun processName(): String {
        return try {
            // /proc/self/cmdline holds the process name (null-terminated);
            // works on every API level, no permission needed for own process.
            val bytes = File("/proc/self/cmdline").readBytes()
            val end = bytes.indexOf(0.toByte())
            val name = if (end >= 0) String(bytes, 0, end, Charsets.UTF_8) else String(bytes, Charsets.UTF_8)
            if (name.isEmpty()) "?" else name
        } catch (e: Exception) {
            "?"
        }
    }

    /** True only in the main host process (process name == package name, no ":..." suffix). */
    private fun isMainProcess(context: Context): Boolean {
        return try {
            processName() == context.packageName
        } catch (e: Exception) {
            false
        }
    }

    private fun pid(): Int {
        return try {
            Process.myPid()
        } catch (e: Exception) {
            -1
        }
    }

    /**
     * Patch 99 (d): if the previous session's "=== new session ===" line has no
     * "=== session ended cleanly ===" after it, the previous session did NOT shut
     * down cleanly — crash, kill, or swipe-away — so mark it before the new
     * session's lines start. Honest limit: this cannot tell a crash from a
     * swipe-away (both skip the shutdown hook); the only crash-specific signal
     * is an UNCAUGHT_EXCEPTION line after the session start, which gets its own
     * marker wording. Reads only the last SESSION_TAIL_BYTES: a session writes
     * a few KB of diary lines, so its start line is always in the tail; a
     * first launch (no "new session" line yet) writes no marker. Never throws.
     */
    private fun markPreviousSessionEnd() {
        try {
            val context = appContext ?: return
            val file = File(File(context.filesDir, "diagnostics"), FILE_NAME)
            if (!file.exists()) return
            val tail = readTail(file, SESSION_TAIL_BYTES)
            val lastStart = tail.lastIndexOf("new session")
            if (lastStart < 0) return
            val afterStart = tail.substring(lastStart)
            if (afterStart.contains("ended cleanly")) return
            if (afterStart.contains("UNCAUGHT_EXCEPTION")) {
                write("WARNING", "SESSION", "=== previous session ended by UNCAUGHT EXCEPTION (see UNCAUGHT_EXCEPTION line above) ===", null)
            } else {
                write("WARNING", "SESSION", "=== previous session ended WITHOUT clean shutdown (crash, kill, or swipe-away — no clean-shutdown line) ===", null)
            }
        } catch (ignored: Exception) {
            // Session marking is diagnostics-only; never break startup.
        }
    }

    /** Patch 99 (d): the new session's boundary line (main process only). */
    private fun writeSessionStart() {
        write("INFO", "SESSION", "=== new session pid=${pid()} Patch131 ===", null)
    }

    /**
     * Patch 99 (d): best-effort clean-shutdown marker. The hook runs on a normal
     * VM exit (System.exit); it does NOT run on SIGKILL, force-stop, LMK kill or
     * a native crash, and Android's uncaught-exception path kills the process
     * (killProcess) instead of exiting — so a missing "ended cleanly" line is the
     * expected outcome for every crash AND every swipe-away, and its absence is
     * exactly what markPreviousSessionEnd() reports. Registered once, main
     * process only. Never throws.
     */
    private fun registerShutdownHook() {
        if (shutdownHookRegistered) return
        shutdownHookRegistered = true
        try {
            Runtime.getRuntime().addShutdownHook(Thread {
                try {
                    write("INFO", "SESSION", "=== session ended cleanly ===", null)
                } catch (ignored: Throwable) {
                    // Shutdown-hook writes are best-effort only.
                }
            })
        } catch (ignored: Throwable) {
            // addShutdownHook throws if the VM is already shutting down.
        }
    }

    /** Last [maxBytes] of the file as text, or "" when it cannot be read. */
    private fun readTail(file: File, maxBytes: Int): String {
        return try {
            val length = file.length()
            if (length <= 0) return ""
            val skip = if (length > maxBytes) length - maxBytes else 0
            val bytes = ByteArray((length - skip).toInt())
            RandomAccessFile(file, "r").use { raf ->
                raf.seek(skip)
                raf.readFully(bytes)
            }
            String(bytes, Charsets.UTF_8)
        } catch (e: Exception) {
            ""
        }
    }

    fun info(category: String, message: String) = write("INFO", category, message, null)
    fun success(category: String, message: String) = write("SUCCESS", category, message, null)
    fun warning(category: String, message: String) = write("WARNING", category, message, null)
    fun failure(category: String, message: String, error: Throwable? = null) = write("FAILURE", category, message, error)

    @Synchronized
    private fun write(level: String, category: String, message: String, error: Throwable?) {
        val context = appContext ?: return
        try {
            val dir = File(context.filesDir, "diagnostics").apply { if (!exists()) mkdirs() }
            val file = File(dir, FILE_NAME)
            if (file.exists() && file.length() > MAX_BYTES) {
                val old = File(dir, "$FILE_NAME.1")
                if (old.exists()) old.delete()
                file.renameTo(old)
            }
            val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
            val safeMessage = redact(message)
            // Patch 131: the stack string carries the exception
            // message and every cause message, which can embed the
            // same secrets redact() strips from the message itself
            // (URLs with userinfo, auth headers, JSON bodies). It
            // was appended raw before; redact it as a whole.
            val stack = error?.let { "\n" + redact(Log.getStackTraceString(it)) } ?: ""
            // Patch 99 (d): pid on every line, so a process death can be
            // matched to the process that wrote the lines before it.
            // appendText opens, writes and CLOSES the file on every call:
            // the close flushes, so a line is on disk the moment this call
            // returns and a crash loses nothing already written. (The OS
            // page cache still holds it until the kernel writes it out —
            // that survives any process death; only a kernel panic or a
            // power cut could lose it, and neither is a CloneLab crash.)
            file.appendText("[$time] [pid=${pid()}] [$level] [$category] $safeMessage$stack\n\n", Charsets.UTF_8)
            // Patch 131: do NOT pass the Throwable to Log.e/w — the
            // framework would print its message/causes unredacted to
            // logcat (which the tee then records). The redacted stack
            // string above carries the same frames safely.
            when (level) {
                "FAILURE" -> Log.e(TAG, "$category: $safeMessage$stack")
                "WARNING" -> Log.w(TAG, "$category: $safeMessage$stack")
                else -> Log.i(TAG, "$category: $safeMessage")
            }
        } catch (ignored: Exception) {
            Log.e(TAG, "Unable to write diagnostic log", ignored)
        }
    }

    // Patch 131: redaction keys. [_-]? between word parts also
    // matches the camelCase spellings under (?i): access[_-]?token
    // matches accessToken / access_token / access-token, likewise
    // sessionId, clientSecret, apiKey, refreshToken, idToken.
    private const val REDACT_KEYS =
        "access[_-]?token|refresh[_-]?token|id[_-]?token|auth[_-]?token|" +
        "session[_-]?id|session[_-]?token|client[_-]?secret|api[_-]?key|" +
        "private[_-]?key|set-cookie|cookie|authorization|password|passwd|" +
        "secret|token|credential"

    // Patch 131: precompiled — LogcatTee calls redact() per kept
    // logcat line, so building Regex objects per call was waste.
    // Order matters:
    //  1. URL userinfo first, so https://user:pass@host loses the
    //     credentials before any key pattern can mangle the URL.
    //  2. Bearer/Basic before the generic authorization pattern,
    //     otherwise it eats the scheme word and leaves the token
    //     (Patch 130) — Basic <base64> was not covered at all.
    //  3. Escaped JSON (\"key\":\"value\", as embedded in a logged
    //     JSON string) before plain JSON, then plain JSON.
    //  4. Cookie/Set-Cookie headers (whole rest of line: cookie
    //     values contain '=' and ';' the generic pattern would
    //     only partly eat).
    //  5. Generic key=value / key: value — covers cookie=,
    //     client_secret=, accessToken=, sessionId=, etc. Value
    //     stops at whitespace/comma/semicolon/ampersand so query
    //     strings keep their other parameters.
    //  6. Space-separated sensitive keys (sessionId abc123).
    private val REDACT_PATTERNS: List<Pair<Regex, String>> = listOf(
        Regex("(?i)([a-z][a-z0-9+.-]*://)[^/@\\s:]+:[^/@\\s]+@") to "${'$'}1[REDACTED]@",
        Regex("(?i)\\bBearer\\s+[^\\s,;]+") to "Bearer [REDACTED]",
        Regex("(?i)(Authorization\\s*:\\s*Basic)\\s+[^\\s,;]+") to "${'$'}1 [REDACTED]",
        Regex("(?i)\\bBasic\\s+(?=[A-Za-z0-9+/=_-]*[0-9+/=])[A-Za-z0-9+/=_-]{8,}") to "Basic [REDACTED]",
        Regex("(?i)\\\\\"($REDACT_KEYS)\\\\\"\\s*:\\s*\\\\\"(?:\\\\(?!\\\\\").|[^\"\\\\])*\\\\\"") to "\\\\\"${'$'}1\\\\\":\\\\\"[REDACTED]\\\\\"",
        Regex("(?i)\\\\\"($REDACT_KEYS)\\\\\"\\s*:\\s*(?!\\\\\")[^,\\s}\\]]+") to "\\\\\"${'$'}1\\\\\":[REDACTED]",
        Regex("(?i)\"($REDACT_KEYS)\"\\s*:\\s*\"(?:\\\\.|[^\"\\\\])*\"") to "\"${'$'}1\":\"[REDACTED]\"",
        Regex("(?i)\"($REDACT_KEYS)\"\\s*:\\s*[^,\\s}\\]\"]+") to "\"${'$'}1\":[REDACTED]",
        Regex("(?i)\\b(Set-Cookie|Cookie)\\s*:\\s*[^\\n]+") to "${'$'}1: [REDACTED]",
        Regex("(?i)\\b($REDACT_KEYS)\\s*[:=]\\s*(?!(?:Bearer|Basic)\\b|\\[REDACTED\\])(?:\"[^\"]*\"|'[^']*'|[^\\s,;&]+)") to "${'$'}1=[REDACTED]",
        Regex("(?i)\\b(access[_-]?token|refresh[_-]?token|session[_-]?id|client[_-]?secret)\\s+[^\\s,;]+") to "${'$'}1 [REDACTED]"
    )

    internal fun redact(value: String): String {
        var out = value
        for ((pattern, replacement) in REDACT_PATTERNS) {
            out = pattern.replace(out, replacement)
        }
        return out
    }

    fun read(context: Context): String {
        val dir = File(context.filesDir, "diagnostics")
        val current = File(dir, FILE_NAME)
        val previous = File(dir, "$FILE_NAME.1")
        return buildString {
            if (previous.exists()) append(previous.readText(Charsets.UTF_8)).append("\n--- CURRENT LOG ---\n")
            if (current.exists()) append(current.readText(Charsets.UTF_8))
            if (isEmpty()) {
                append("No diagnostic events recorded yet.")
                append("\nIf CloneLab has already been used, the log file may have been cleared,")
                append("\nor writing to it failed - search System logcat for")
                append("\n'Unable to write diagnostic log' to confirm.")
            }
        }
    }

    // Patch 131: redact again on export — lines already on disk
    // were written under older, narrower patterns, and the export
    // is the copy that leaves the phone.
    fun exportText(context: Context): String =
        "=== Patch131 diagnostics (AppLogger redaction v2) ===\n" + redact(read(context))
    fun clear(context: Context) {
        val dir = File(context.filesDir, "diagnostics")
        File(dir, FILE_NAME).delete()
        File(dir, "$FILE_NAME.1").delete()
        // Patch 99 (d): this deliberately does NOT delete the logcat
        // diary (LogcatTee.logcat-diary.log): no Diagnostics view shows
        // that file, so the user cannot know Clear would erase crash
        // evidence. The logcat diary is bounded by its own rotation
        // instead (4 MB x 2 files).
        info("LOG", "Diagnostic log cleared by user")
    }
}
