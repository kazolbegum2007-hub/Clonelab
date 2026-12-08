package com.clonelab.app.util

import android.app.ActivityManager
import android.content.Context
import android.os.Debug
import android.os.Handler
import android.os.Looper
import android.os.Process
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Patch 95 (diagnostic only, not a fix): 5-second memory sampler for the
 * CloneLab host processes (main / :black / :pN).
 *
 * Phase 2 F3 found the memory story had ZERO measurement: no
 * getProcessMemoryInfo / Debug.getPss call anywhere, Diagnostics could
 * not show kill lines (logcat is own-UID only), and the clone's
 * /proc/meminfo is fake. This sampler closes the measurement gap with
 * the binder API only — ActivityManager.getProcessMemoryInfo() — never
 * /proc/meminfo.
 *
 * Rules:
 * - Runs only in the main (host) process; App.onCreate calls start()
 *   in every process, so start() checks the own process name first.
 * - Samples only while at least one clone (:pN) process is running;
 *   idle time writes nothing, so the ring buffer holds only clone runs.
 * - Never throws and never touches a crash path: any failure in a tick
 *   is swallowed, and 3 consecutive failures stop the sampler silently.
 * - Ring buffer: filesDir/diagnostics/memory.log, capped at 128 KB
 *   (oldest half dropped), ~1 hour of 5 s samples at most.
 */
object MemorySampler {
    private const val SAMPLE_INTERVAL_MS = 5000L
    private const val FILE_NAME = "memory.log"
    private const val MAX_BYTES = 128 * 1024L
    private const val MAX_KEEP_LINES = 360
    private const val MAX_CONSECUTIVE_FAILURES = 3

    private val handler = Handler(Looper.getMainLooper())
    private var appContext: Context? = null
    private var running = false
    private var consecutiveFailures = 0

    // Patch 96: :p0 PSS growth warnings — mylog #2 showed :p0 climbing
    // 1,090 -> 1,263 MB in 93 s during a login spin, and the system
    // kills the app group while it grows. The sampler only measures,
    // but a crossing must be visible in the export: once per process
    // per threshold, a WARN marker is appended to that sample's line.
    // (Runs on the main-looper handler thread only, so no locking.)
    private val warnedThresholds = HashMap<String, Int>()
    private val WARN_THRESHOLDS_MB = intArrayOf(800, 1024)

    private val tickRunnable = object : Runnable {
        override fun run() {
            if (!running) return
            try {
                sampleOnce()
                consecutiveFailures = 0
            } catch (e: Throwable) {
                // Sampler failure is never a host failure: count it, and
                // stop silently after repeated failures instead of
                // retrying forever.
                consecutiveFailures++
                if (consecutiveFailures >= MAX_CONSECUTIVE_FAILURES) {
                    stop()
                    return
                }
            }
            if (running) {
                handler.postDelayed(this, SAMPLE_INTERVAL_MS)
            }
        }
    }

    /**
     * Starts the 5 s sampler. Safe to call from App.onCreate in any
     * process: only the main process (process name == package name)
     * actually starts; :black and :pN return immediately. Idempotent.
     */
    fun start(context: Context) {
        if (running) return
        try {
            val pkg = context.packageName
            if (!isMainProcess(context, pkg)) return
            appContext = context.applicationContext
            running = true
            consecutiveFailures = 0
            handler.postDelayed(tickRunnable, SAMPLE_INTERVAL_MS)
        } catch (e: Throwable) {
            // Never let sampler startup break app startup.
            running = false
        }
    }

    fun stop() {
        running = false
        handler.removeCallbacks(tickRunnable)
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

    /**
     * One sample: PSS per host process via the binder API. Writes a line
     * only while a clone (:pN) is running. Throws on any failure; the
     * tick wrapper swallows it.
     */
    private fun sampleOnce() {
        val context = appContext ?: return
        val pkg = context.packageName
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val list = am.runningAppProcesses ?: return
        val own = ArrayList<ActivityManager.RunningAppProcessInfo>()
        var cloneRunning = false
        for (info in list) {
            val name = info.processName ?: continue
            if (name == pkg || name.startsWith("$pkg:")) {
                own.add(info)
                if (name.startsWith("$pkg:p")) cloneRunning = true
            }
        }
        if (!cloneRunning || own.isEmpty()) return
        val pids = IntArray(own.size)
        for (i in own.indices) pids[i] = own[i].pid
        // Binder API only — never /proc/meminfo (fake inside clones).
        val infos: Array<Debug.MemoryInfo?> = am.getProcessMemoryInfo(pids)
        val time = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        val line = StringBuilder()
        line.append(time)
        var totalKb = 0
        for (i in own.indices) {
            val mem = if (i < infos.size) infos[i] else null
            if (mem == null) continue
            val pssKb = mem.totalPss
            totalKb += pssKb
            val shortName = own[i].processName!!.substring(pkg.length)
            line.append("  ").append(if (shortName.isEmpty()) "main" else shortName)
                .append("=").append(own[i].pid).append(":")
                .append(String.format(Locale.US, "%.1f", pssKb / 1024.0)).append("MB")
            // Patch 96: warn once per :pN process per threshold, so a
            // climbing :p0 shows its crossings in the export instead
            // of needing the reader to subtract consecutive lines.
            if (shortName.startsWith(":p")) {
                val pssMb = pssKb / 1024
                val warned = warnedThresholds[shortName] ?: 0
                for (t in WARN_THRESHOLDS_MB) {
                    if (pssMb >= t && warned < t) {
                        line.append("  WARN ").append(shortName).append("=")
                            .append(pssMb).append("MB>").append(t).append("MB")
                        warnedThresholds[shortName] = t
                        break
                    }
                }
            }
        }
        line.append("  TOTAL=").append(String.format(Locale.US, "%.1f", totalKb / 1024.0)).append("MB")
        appendLine(context, line.toString())
    }

    private fun appendLine(context: Context, line: String) {
        val dir = File(context.filesDir, "diagnostics")
        if (!dir.exists()) dir.mkdirs()
        val file = File(dir, FILE_NAME)
        if (file.exists() && file.length() > MAX_BYTES) {
            // Ring buffer: keep only the newest half of the lines.
            val kept = try {
                file.readLines(Charsets.UTF_8).takeLast(MAX_KEEP_LINES)
            } catch (e: Exception) {
                emptyList<String>()
            }
            try {
                file.writeText(kept.joinToString("\n") + "\n", Charsets.UTF_8)
            } catch (e: Exception) {
                return
            }
        }
        try {
            file.appendText(line + "\n", Charsets.UTF_8)
        } catch (e: Exception) {
            // A failed write is a failed sample; the tick counts it.
            throw e
        }
    }

    /**
     * The "=== MEMORY ===" export section. No getString() calls: the
     * export thread calls this too. Returns a "no samples yet" note
     * instead of an empty section so the export alone proves whether
     * the sampler ever ran.
     */
    fun exportText(context: Context): String {
        val out = StringBuilder()
        out.append("Memory (PSS) of the CloneLab host processes, sampled every 5 s while a clone (:pN) runs — ActivityManager.getProcessMemoryInfo(), never /proc/meminfo (fake inside clones). PSS is the memory the system counts against the app group; a climbing :p0 during a login spin is the number that decides a low-memory kill. Lines carry a WARN marker the first time a :pN process crosses 800 MB / 1 GB (Patch 96).\n")
        val file = File(File(context.filesDir, "diagnostics"), FILE_NAME)
        val text = try {
            if (file.exists()) file.readText(Charsets.UTF_8) else ""
        } catch (e: Exception) {
            ""
        }
        if (text.isBlank()) {
            out.append("No memory samples yet — no clone has run since this build was installed, or sampling stopped (3 consecutive failures stop it silently).\n")
        } else {
            out.append(text)
        }
        return out.toString()
    }
}
