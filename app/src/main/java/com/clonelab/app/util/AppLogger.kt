package com.clonelab.app.util

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Lightweight, privacy-conscious diagnostic log stored in the app's private files directory. */
object AppLogger {
    private const val TAG = "CloneLabDiagnostics"
    private const val MAX_BYTES = 2 * 1024 * 1024L
    private const val FILE_NAME = "clonelab-diagnostics.log"
    @Volatile private var appContext: Context? = null

    fun initialize(context: Context) {
        appContext = context.applicationContext
        info("APP", "Application process started")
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
            val stack = error?.let { "\n${Log.getStackTraceString(it)}" } ?: ""
            file.appendText("[$time] [$level] [$category] $safeMessage$stack\n\n", Charsets.UTF_8)
            when (level) {
                "FAILURE" -> Log.e(TAG, "$category: $safeMessage", error)
                "WARNING" -> Log.w(TAG, "$category: $safeMessage", error)
                else -> Log.i(TAG, "$category: $safeMessage")
            }
        } catch (ignored: Exception) {
            Log.e(TAG, "Unable to write diagnostic log", ignored)
        }
    }

    // Avoid accidentally persisting common credentials/tokens in diagnostic messages.
    internal fun redact(value: String): String = value
        .replace(Regex("(?i)(password|passwd|token|authorization|api[_-]?key)\\s*[:=]\\s*[^\\s,;]+"), "${'$'}1=[REDACTED]")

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

    fun exportText(context: Context): String = read(context)
    fun clear(context: Context) {
        val dir = File(context.filesDir, "diagnostics")
        File(dir, FILE_NAME).delete()
        File(dir, "$FILE_NAME.1").delete()
        info("LOG", "Diagnostic log cleared by user")
    }
}
