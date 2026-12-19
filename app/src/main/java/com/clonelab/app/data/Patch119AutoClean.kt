package com.clonelab.app.data

import android.app.ActivityManager
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.preference.PreferenceManager
import com.clonelab.app.app.App
import com.clonelab.app.util.AppLogger
import java.io.File
import top.niunaijun.blackbox.core.env.BEnvironment
import top.niunaijun.blackbox.fake.frameworks.BActivityManager

/**
 * Patch 119: pre-launch auto-clean of accumulated WorkManager /
 * background_downloader records + cache cap.
 *
 * Evidence: Patch 118 watchdog proved the clone main thread parks on
 * the WorkManager init future inside Mako's background_downloader
 * plugin while WM.task-* reconciles the WorkDatabase. Old profile
 * (accumulated records) cold stall ~42 s; new profile 6-13 s and
 * growing. This clean runs in the HOST process before launch, only
 * when the clone is proven NOT running, and is fail-open: any
 * failure is logged and launch proceeds untouched.
 *
 * Hard rules (data-loss zero tolerance):
 * - NEVER touches shared_prefs (login/token), files/, no_backup,
 *   app_webview (cookies), or any database other than the
 *   WorkManager DB (androidx.work.workdb) in databases/.
 * - Prune deletes ONLY terminal WorkSpec rows (state SUCCEEDED=2,
 *   FAILED=3, CANCELLED=5) whose last_enqueue_time is >7 days old,
 *   plus their tag/name/progress/dependency/system-id rows.
 *   ENQUEUED (0), RUNNING (1) and BLOCKED (4) are never deleted.
 * - First run per (package,user) with a large WorkDB quarantines it
 *   by rename to .patch119.bak (recoverable A/B test) instead of
 *   deleting; a marker file records what happened. Restore: stop
 *   the clone, delete the fresh androidx.work.workdb* files, rename
 *   the .patch119.bak files back, KEEP the marker (prevents re-quarantine).
 * - Cache: internal cache/ only (never code_cache, never external),
 *   files older than 7 days, then oldest-first down to a 50 MB cap
 *   (files younger than 24 h are never deleted). Symlinked dirs are
 *   never descended into.
 */
object Patch119AutoClean {
    private const val TAG = "PATCH119"
    // User design 2026-12-20: Settings switch, default OFF.
    // OFF = rename-only (first-run quarantine .bak, recoverable,
    // no record/cache deletion). ON = actual clean (terminal+7d
    // WorkDB prune + cache cap) before launch. User flips it
    // after log review; both modes ship in this one patch.
    const val REAL_CLEAN_KEY = "patch119_autoclean_real_clean"
    private const val WORKDB = "androidx.work.workdb"
    private const val MARKER = "patch119-autoclean.marker"
    private const val SEVEN_DAYS_MS = 7L * 24 * 60 * 60 * 1000
    private const val ONE_DAY_MS = 24L * 60 * 60 * 1000
    private const val CACHE_CAP_BYTES = 50L * 1024 * 1024
    private const val QUARANTINE_MIN_BYTES = 256L * 1024
    private const val QUARANTINE_MIN_ROWS = 100
    private const val MAX_SCAN_FILES = 20000

    fun runBeforeLaunch(packageName: String, userId: Int) {
        try {
            if (!isProvenStopped(packageName, userId)) {
                AppLogger.info(TAG, "skip pkg=$packageName user=$userId reason=running-or-unknown")
                return
            }
            val dataDir = BEnvironment.getDataDir(packageName, userId)
            if (!dataDir.isDirectory) return
            val realClean = isRealCleanEnabled()
            AppLogger.info(
                TAG,
                "mode=" + (if (realClean) "real-clean(switch ON)" else "rename-only(switch OFF)") +
                    " pkg=$packageName user=$userId"
            )
            cleanWorkDb(packageName, userId, dataDir, realClean)
            if (realClean) cleanCache(packageName, userId, dataDir)
        } catch (e: Throwable) {
            // Fail-open: clean failure never blocks launch.
            try {
                AppLogger.failure(TAG, "auto-clean failed pkg=$packageName user=$userId (launch proceeds)", e as? Exception)
            } catch (ignored: Throwable) {
            }
        }
    }

    private fun isRealCleanEnabled(): Boolean {
        return try {
            if (!App.isAttached()) false
            else PreferenceManager.getDefaultSharedPreferences(App.getContext())
                .getBoolean(REAL_CLEAN_KEY, false)
        } catch (e: Throwable) {
            false
        }
    }

    /**
     * True only when BOTH proofs agree no clone is live:
     * (1) :black process map has no live process for this
     * package/user, and (2) Android's own running-process list
     * shows no host ":pN" clone slot process at all. (2) closes
     * the orphan hole: if :black restarted while a keep-alive
     * clone survived, its map is empty but the slot process is
     * still in Android's list. Conservative: ANY live slot
     * blocks clean for every package. Unknown = false.
     */
    private fun isProvenStopped(packageName: String, userId: Int): Boolean {
        return try {
            val info = BActivityManager.get().getRunningAppProcesses(packageName, userId)
            val list = info?.mAppProcessInfoList
            if (list == null || !list.isEmpty()) return false
            if (!App.isAttached()) return false
            val ctx = App.getContext()
            val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                ?: return false
            val running = am.runningAppProcesses ?: return false
            val slotPrefix = ctx.packageName + ":p"
            running.none { it.processName != null && it.processName.startsWith(slotPrefix) }
        } catch (e: Throwable) {
            false
        }
    }

    /** Marker state: quarantined/real-clean = consumed; small-observed/absent = not. */
    private fun markerConsumed(marker: File): Boolean {
        return try {
            if (!marker.isFile) false
            else {
                val text = marker.readText(Charsets.UTF_8)
                text.contains("state=quarantined") || text.contains("state=real-clean")
            }
        } catch (e: Throwable) {
            true
        }
    }

    private fun cleanWorkDb(packageName: String, userId: Int, dataDir: File, realClean: Boolean) {
        val dbDir = File(dataDir, "databases")
        val dbFile = File(dbDir, WORKDB)
        val marker = File(dbDir, MARKER)
        if (!dbFile.isFile) return
        val counts = workDbCounts(dbFile)
        val consumed = markerConsumed(marker)
        if (!realClean) {
            if (consumed) {
                AppLogger.info(TAG, "rename-only pkg=$packageName user=$userId rows=${counts?.first ?: -1} (already quarantined/cleaned, no deletion, switch OFF)")
                return
            }
            val big = dbFile.length() >= QUARANTINE_MIN_BYTES ||
                (counts != null && counts.first >= QUARANTINE_MIN_ROWS)
            if (!big) {
                writeMarker(marker, "state=small-observed size=${dbFile.length()} rows=${counts?.first ?: -1}")
                AppLogger.info(TAG, "rename-only pkg=$packageName user=$userId small WorkDB, no rename, no deletion (switch OFF)")
                return
            }
            if (!isProvenStopped(packageName, userId)) {
                AppLogger.info(TAG, "quarantine skip pkg=$packageName user=$userId reason=clone-live-recheck")
                return
            }
            quarantine(packageName, userId, dbDir, dbFile, marker, counts)
            return
        }
        if (!isProvenStopped(packageName, userId)) {
            AppLogger.info(TAG, "prune skip pkg=$packageName user=$userId reason=clone-live-recheck")
            return
        }
        if (prune(packageName, userId, dbFile) && !consumed) {
            writeMarker(marker, "state=real-clean firstRun=switch-ON")
        }
    }

    private fun quarantine(
        packageName: String, userId: Int, dbDir: File, dbFile: File,
        marker: File, counts: Pair<Int, Int>?
    ) {
        val sizeBefore = dbFile.length()
        // Side files first, main DB last; all-or-nothing with
        // rollback so a .bak set is never mixed-generation and
        // WAL is never separated from its main file by a
        // half-finished rename. Marker only on full success.
        val suffixes = listOf("-wal", "-shm", "-journal", "")
        val present = suffixes.map { File(dbDir, WORKDB + it) }.filter { it.isFile }
        for (src in present) {
            if (File(dbDir, src.name + ".patch119.bak").exists()) {
                AppLogger.info(TAG, "quarantine abort pkg=$packageName user=$userId reason=bak-exists file=${src.name}")
                return
            }
        }
        val renamed = ArrayList<File>()
        for (src in present) {
            val dst = File(dbDir, src.name + ".patch119.bak")
            if (src.renameTo(dst)) {
                renamed.add(dst)
            } else {
                for (done in renamed) {
                    done.renameTo(File(dbDir, done.name.removeSuffix(".patch119.bak")))
                }
                AppLogger.info(TAG, "quarantine abort+rollback pkg=$packageName user=$userId failed=${src.name}")
                return
            }
        }
        writeMarker(
            marker,
            "state=quarantined renamed=${renamed.size} size=$sizeBefore rows=${counts?.first ?: -1} " +
                "terminalOld=${counts?.second ?: -1} restore=stop clone, delete fresh $WORKDB* , " +
                "rename $WORKDB*.patch119.bak back, KEEP this marker (prevents re-quarantine)"
        )
        AppLogger.info(
            TAG,
            "quarantine pkg=$packageName user=$userId renamed=${renamed.size} rows=${counts?.first ?: -1} " +
                "terminalOld=${counts?.second ?: -1} (WorkDB renamed .patch119.bak, recoverable)"
        )
    }

    /** (total WorkSpec rows, terminal+7d rows) read-only, or null if unreadable/not a WorkDB. */
    private fun workDbCounts(dbFile: File): Pair<Int, Int>? {
        var db: SQLiteDatabase? = null
        return try {
            db = SQLiteDatabase.openDatabase(
                dbFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY
            )
            if (!hasTable(db, "WorkSpec")) return null
            val cutoff = System.currentTimeMillis() - SEVEN_DAYS_MS
            val total = queryInt(db, "SELECT COUNT(*) FROM WorkSpec")
            val terminalOld = if (hasColumn(db, "WorkSpec", "last_enqueue_time")) {
                queryInt(
                    db,
                    "SELECT COUNT(*) FROM WorkSpec WHERE state IN (2,3,5) " +
                        "AND last_enqueue_time > 0 AND last_enqueue_time < $cutoff"
                )
            } else 0
            Pair(total, terminalOld)
        } catch (e: Throwable) {
            null
        } finally {
            try { db?.close() } catch (ignored: Throwable) {}
        }
    }

    private fun prune(packageName: String, userId: Int, dbFile: File): Boolean {
        var db: SQLiteDatabase? = null
        try {
            db = SQLiteDatabase.openDatabase(
                dbFile.absolutePath, null, SQLiteDatabase.OPEN_READWRITE
            )
            if (!hasTable(db, "WorkSpec") || !hasColumn(db, "WorkSpec", "last_enqueue_time")) {
                AppLogger.info(TAG, "prune skip pkg=$packageName user=$userId reason=not-workdb-schema")
                return false
            }
            val cutoff = System.currentTimeMillis() - SEVEN_DAYS_MS
            val where = "state IN (2,3,5) AND last_enqueue_time > 0 AND last_enqueue_time < $cutoff"
            val doomed = queryInt(db, "SELECT COUNT(*) FROM WorkSpec WHERE $where")
            if (doomed <= 0) {
                AppLogger.info(TAG, "prune pkg=$packageName user=$userId deleted=0")
                return true
            }
            db.beginTransaction()
            try {
                // Child rows first; each table/column guarded so an
                // older WorkManager schema can never break the prune.
                deleteChild(db, "WorkTag", "work_spec_id", where)
                deleteChild(db, "WorkName", "work_spec_id", where)
                deleteChild(db, "WorkProgress", "work_spec_id", where)
                deleteChild(db, "SystemIdInfo", "work_spec_id", where)
                if (hasTable(db, "Dependency")) {
                    if (hasColumn(db, "Dependency", "work_spec_id")) {
                        db.execSQL(
                            "DELETE FROM Dependency WHERE work_spec_id IN " +
                                "(SELECT id FROM WorkSpec WHERE $where)"
                        )
                    }
                    // prerequisite_id rows kept: a BLOCKED dependent is never touched.
                }
                db.execSQL("DELETE FROM WorkSpec WHERE $where")
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            AppLogger.info(TAG, "prune pkg=$packageName user=$userId deleted=$doomed terminal7d")
            return true
        } catch (e: Throwable) {
            AppLogger.info(TAG, "prune failed pkg=$packageName user=$userId err=${e.message}")
            return false
        } finally {
            try { db?.close() } catch (ignored: Throwable) {}
        }
    }

    private fun deleteChild(db: SQLiteDatabase, table: String, column: String, where: String) {
        if (hasTable(db, table) && hasColumn(db, table, column)) {
            db.execSQL(
                "DELETE FROM $table WHERE $column IN (SELECT id FROM WorkSpec WHERE $where)"
            )
        }
    }

    private fun cleanCache(packageName: String, userId: Int, dataDir: File) {
        val cacheDir = File(dataDir, "cache")
        if (!cacheDir.isDirectory || isSymlink(cacheDir)) return
        val now = System.currentTimeMillis()
        val files = ArrayList<File>()
        collectFiles(cacheDir, files)
        var total = 0L
        for (f in files) total += f.length()
        if (total <= CACHE_CAP_BYTES && files.none { now - it.lastModified() > SEVEN_DAYS_MS }) return
        if (!isProvenStopped(packageName, userId)) {
            AppLogger.info(TAG, "cache skip pkg=$packageName user=$userId reason=clone-live-recheck")
            return
        }
        val sorted = files.sortedBy { it.lastModified() }
        var deleted = 0
        var freed = 0L
        for (f in sorted) {
            val age = now - f.lastModified()
            val tooOld = age > SEVEN_DAYS_MS
            val overCap = total - freed > CACHE_CAP_BYTES && age > ONE_DAY_MS
            if (!tooOld && !overCap) continue
            val len = f.length()
            if (f.delete()) {
                deleted++
                freed += len
            }
        }
        if (deleted > 0) {
            AppLogger.info(
                TAG,
                "cache pkg=$packageName user=$userId deleted=$deleted freedBytes=$freed " +
                    "beforeBytes=$total capBytes=$CACHE_CAP_BYTES"
            )
        }
    }

    private fun collectFiles(dir: File, out: MutableList<File>) {
        if (out.size >= MAX_SCAN_FILES) return
        val children = try { dir.listFiles() } catch (e: Throwable) { null } ?: return
        for (child in children) {
            if (out.size >= MAX_SCAN_FILES) return
            if (isSymlink(child)) continue
            if (child.isDirectory) collectFiles(child, out)
            else if (child.isFile) out.add(child)
        }
    }

    private fun isSymlink(file: File): Boolean {
        // Same shape as AppsRepository.isSymlink: canonicalize the
        // PARENT first. Comparing the file itself false-positives
        // on every path under /data/user/0 (a symlink to
        // /data/data), which would disable cache clean/inventory.
        return try {
            val parent = file.parentFile ?: return false
            File(parent.canonicalFile, file.name).let { it.canonicalPath != it.absolutePath }
        } catch (e: Throwable) {
            true
        }
    }

    private fun hasTable(db: SQLiteDatabase, table: String): Boolean {
        return queryInt(
            db,
            "SELECT COUNT(*) FROM sqlite_master WHERE type='table' AND name='$table'"
        ) > 0
    }

    private fun hasColumn(db: SQLiteDatabase, table: String, column: String): Boolean {
        var cursor: android.database.Cursor? = null
        return try {
            cursor = db.rawQuery("PRAGMA table_info($table)", null)
            var found = false
            while (cursor.moveToNext()) {
                if (cursor.getString(1) == column) { found = true; break }
            }
            found
        } catch (e: Throwable) {
            false
        } finally {
            try { cursor?.close() } catch (ignored: Throwable) {}
        }
    }

    private fun queryInt(db: SQLiteDatabase, sql: String): Int {
        var cursor: android.database.Cursor? = null
        return try {
            cursor = db.rawQuery(sql, null)
            if (cursor.moveToFirst()) cursor.getInt(0) else 0
        } finally {
            try { cursor?.close() } catch (ignored: Throwable) {}
        }
    }

    private fun writeMarker(marker: File, text: String) {
        try {
            marker.parentFile?.mkdirs()
            marker.writeText("Patch119 auto-clean ${System.currentTimeMillis()} $text\n")
        } catch (ignored: Throwable) {
        }
    }

    /**
     * Diagnostics inventory: per user/package subdir sizes + file
     * counts + WorkDB row counts. Read-only; names/sizes only, never
     * file contents. Bounded scan.
     */
    fun inventoryText(userIds: List<Int>): String {
        val out = StringBuilder()
        out.append("Patch 119 data inventory (sizes/counts only, no contents). ")
        out.append("WorkDB rows = total WorkSpec / terminal+7d (prune candidates). ")
        out.append("Quarantine .patch119.bak present = first-run A/B rename happened; ")
        out.append("restore = stop clone, delete fresh $WORKDB*, rename .bak back, KEEP marker.\n")
        for (userId in userIds) {
            out.append("--- User ").append(userId).append(" ---\n")
            try {
                val userDir = BEnvironment.getUserDir(userId)
                val packages = userDir.listFiles()?.filter { it.isDirectory }?.sortedBy { it.name }
                if (packages.isNullOrEmpty()) {
                    out.append("(no package data dirs)\n")
                    continue
                }
                for (pkgDir in packages) {
                    out.append(pkgDir.name).append(":\n")
                    val subs = pkgDir.listFiles()?.sortedBy { it.name } ?: emptyList()
                    for (sub in subs) {
                        if (sub.isDirectory) {
                            val files = ArrayList<File>()
                            collectFiles(sub, files)
                            var bytes = 0L
                            for (f in files) bytes += f.length()
                            out.append("  ").append(sub.name).append("/ files=")
                                .append(files.size).append(" bytes=").append(bytes).append("\n")
                        } else if (sub.isFile) {
                            out.append("  ").append(sub.name).append(" bytes=")
                                .append(sub.length()).append("\n")
                        }
                    }
                    val dbFile = File(File(pkgDir, "databases"), WORKDB)
                    if (dbFile.isFile) {
                        val counts = workDbCounts(dbFile)
                        out.append("  WorkDB bytes=").append(dbFile.length())
                            .append(" rows=").append(counts?.first ?: -1)
                            .append(" terminal7d=").append(counts?.second ?: -1).append("\n")
                    }
                    val bak = File(File(pkgDir, "databases"), "$WORKDB.patch119.bak")
                    if (bak.isFile) {
                        out.append("  WorkDB quarantine .bak bytes=").append(bak.length()).append("\n")
                    }
                    val marker = File(File(pkgDir, "databases"), MARKER)
                    if (marker.isFile) {
                        val line = try {
                            marker.readText(Charsets.UTF_8).trim().take(300)
                        } catch (e: Throwable) { "?" }
                        out.append("  marker: ").append(line).append("\n")
                    }
                }
            } catch (e: Throwable) {
                out.append("(inventory failed: ").append(e.message ?: "?").append(")\n")
            }
        }
        return out.toString()
    }
}
