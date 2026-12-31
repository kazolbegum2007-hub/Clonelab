package com.clonelab.app.data

import android.app.ActivityManager
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.clonelab.app.app.App
import com.clonelab.app.util.AppLogger
import java.io.File
import top.niunaijun.blackbox.BlackBoxCore
import top.niunaijun.blackbox.core.env.BEnvironment
import top.niunaijun.blackbox.fake.frameworks.BActivityManager
import top.niunaijun.blackbox.utils.FileUtils

/**
 * Patch 119/120/121: MANUAL clean of accumulated WorkManager /
 * background_downloader records + cache cap.
 *
 * Evidence: Patch 118 watchdog proved the clone main thread parks on
 * the WorkManager init future inside Mako's background_downloader
 * plugin while WM.task-* reconciles the WorkDatabase. Old profile
 * (accumulated records) cold stall ~42 s; new profile 6-13 s and
 * growing. Patch 121 (user instruction 2026-12-20): the
 * pre-launch AUTO-clean path and its Settings switch are REMOVED
 * (it kept skipping on a system-revived job slot). Nothing runs
 * on launch any more; cleaning happens only when the user taps
 * Manual Clean (tile button or Settings), after a confirm.
 *
 * Hard rules (data-loss zero tolerance):
 * - NEVER touches shared_prefs (login/token), files/,
 *   app_webview (cookies), or any database other than the
 *   WorkManager DB (androidx.work.workdb) in no_backup/ or
 *   databases/ (Patch 120 locate; no_backup first).
 * - Prune deletes ONLY terminal WorkSpec rows (state SUCCEEDED=2,
 *   FAILED=3, CANCELLED=5) regardless of age (revised 2026-12-20:
 *   accumulation happens within 1 day, so no age threshold),
 *   plus their tag/name/progress/dependency/system-id rows.
 *   ENQUEUED (0), RUNNING (1) and BLOCKED (4) are never deleted.
 * - First run per (package,user) with a large WorkDB quarantines it
 *   by rename to .patch119.bak (recoverable A/B test) instead of
 *   deleting; a marker file records what happened. Restore: stop
 *   the clone, delete the fresh androidx.work.workdb* files, rename
 *   the .patch119.bak files back, KEEP the marker (prevents re-quarantine).
 * - Patch 122: Manual Clean also permanently deletes the old
 *   quarantine set (androidx.work.workdb*.patch119.bak in
 *   no_backup/ and databases/) and its marker, so a stale .bak
 *   (tens of MB on the proven profile) does not sit forever and
 *   Restore after a clean honestly reports nothing to restore.
 *   Exact filenames only, regular files only, never a symlink.
 * - Cache: internal cache/ only (never code_cache, never external),
 *   files older than 1 h deleted, then oldest-first down to a 20 MB
 *   cap (files younger than 10 min are never deleted). Symlinked dirs are
 *   never descended into.
 */
object Patch119AutoClean {
    private const val TAG = "PATCH119"
    private const val WORKDB = "androidx.work.workdb"
    private const val MARKER = "patch119-autoclean.marker"
    private const val ONE_HOUR_MS = 60L * 60 * 1000
    private const val TEN_MIN_MS = 10L * 60 * 1000
    private const val CACHE_CAP_BYTES = 20L * 1024 * 1024
    private const val MAX_SCAN_FILES = 20000

    /**
     * Patch 120 running-check: detailed reasons. Target list
     * from :black plus any-live-slot block (orphan protection,
     * audit B1). A system-revived job slot can false-positive
     * the auto path; the manual buttons bypass it by design.
     */
    private fun stoppedCheck(packageName: String, userId: Int): Pair<Boolean, String> {
        return try {
            val info = BActivityManager.get().getRunningAppProcesses(packageName, userId)
            val list = info?.mAppProcessInfoList
                ?: return Pair(false, "unknown-null-process-list")
            if (!list.isEmpty()) {
                val who = list.joinToString(",") { "${it.processName}:${it.pid}" }
                return Pair(false, "target-running[$who]")
            }
            // Audit B1 (Patch 120): the :black map is NOT
            // authoritative after a :black restart (orphan clone
            // survives in a slot, map empty) or when a stored
            // pid is -1. Auto path stays conservative like
            // Patch 119: ANY live slot blocks auto clean, with
            // the slot names in the reason. The manual buttons
            // (user design) are the bypass for the job-slot
            // false positive.
            if (!App.isAttached()) return Pair(false, "unknown-not-attached")
            val ctx = App.getContext()
            val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                ?: return Pair(false, "unknown-no-activity-manager")
            val running = am.runningAppProcesses
                ?: return Pair(false, "unknown-null-android-list")
            val slotPrefix = ctx.packageName + ":p"
            val slots = running
                .filter { it.processName != null && it.processName.startsWith(slotPrefix) }
                .joinToString(",") { it.processName }
            if (slots.isNotEmpty()) {
                return Pair(false, "slot-alive[$slots] (auto blocked; use manual button if clone is stopped)")
            }
            Pair(true, "proven-stopped")
        } catch (e: Throwable) {
            Pair(false, "unknown-exception:${e.javaClass.simpleName}")
        }
    }

    private fun isProvenStopped(packageName: String, userId: Int): Boolean =
        stoppedCheck(packageName, userId).first

    // ---- Patch 120 manual override (user design 2026-12-20:
    // "manually clear/copy so nothing can block"). User-initiated
    // from Settings after an explicit confirm dialog warning to
    // Stop the clone first. Bypasses the running-check ONLY;
    // every data rule below still applies (never login/chat/
    // shared_prefs/NIM/files, terminal rows only, cache rules).
    // Returns a short result string for the UI; logs PATCH120.

    fun manualQuarantine(packageName: String, userId: Int): String {
        return try {
            val dataDir = BEnvironment.getDataDir(packageName, userId)
            val dbFile = locateWorkDb(dataDir)
                ?: return "WorkDB পাওয়া যায়নি (databases/no_backup দুটোতেই নেই)"
            val dbDir = dbFile.parentFile!!
            val marker = File(dbDir, MARKER)
            val counts = workDbCounts(dbFile)
            AppLogger.info(TAG, "PATCH120 manual-quarantine pkg=$packageName user=$userId dir=${dbDir.name} rows=${counts?.first ?: -1}")
            if (quarantine(packageName, userId, dbDir, dbFile, marker, counts)) {
                "Quarantine হয়েছে (.bak তৈরি, ফেরত আনা যাবে)"
            } else {
                "Quarantine হয়নি — আগের .bak আছে বা rename ব্যর্থ, log দেখো"
            }
        } catch (e: Throwable) {
            "ব্যর্থ: ${e.message}"
        }
    }

    fun manualClean(packageName: String, userId: Int): String {
        return try {
            val dataDir = BEnvironment.getDataDir(packageName, userId)
            AppLogger.info(TAG, "PATCH120 manual-clean pkg=$packageName user=$userId")
            val dbFile = locateWorkDb(dataDir)
            var msg = "WorkDB পাওয়া যায়নি"
            var pruned = false
            if (dbFile != null) {
                val counts = workDbCounts(dbFile)
                pruned = prune(packageName, userId, dbFile)
                msg = if (pruned) {
                    "Clean হয়েছে (terminal ${counts?.second ?: -1} record সরানো হয়েছে)"
                } else "Prune হয়নি — log দেখো"
            }
            cleanCache(packageName, userId, dataDir, bypassRunningCheck = true)
            // Patch 122: old quarantine .bak set + marker go too
            // (exact names, both DB dirs). Done even when the
            // fresh WorkDB is missing/prune failed: the .bak is
            // not open by anything (it is a renamed-aside file),
            // and the confirm dialog warned it is permanent.
            val bak = deleteQuarantineBak(packageName, userId, dataDir)
            if (pruned && dbFile != null) {
                // Fresh marker AFTER the marker sweep above, so
                // the surviving marker describes this clean, not
                // a stale quarantine whose .bak no longer exists.
                writeMarker(
                    File(dbFile.parentFile, MARKER),
                    "state=real-clean manual=patch122 bakDeleted=${bak.first}"
                )
            }
            val bakMsg = if (bak.first > 0) {
                " + পুরনো .bak মোছা হয়েছে (${bak.first} ফাইল, ${bak.second / 1024} KB)"
            } else " + পুরনো .bak নেই"
            // Patch 162: legacy host-dir WebView folders for
            // this clone only (strict uid+package prefix).
            // Virtual WebView data/cookies are NOT touched, so
            // WebView login survives Manual Clean. Runs in the
            // host process; host data dir from App context.
            val legacyWebView = try {
                val hostDataDir = App.getContext().filesDir.parentFile
                FileUtils.deleteLegacyHostWebViewDirs(
                    hostDataDir, userId, packageName
                )
            } catch (e: Throwable) {
                AppLogger.info(
                    TAG,
                    "PATCH162 legacy webview clean error pkg=$packageName user=$userId err=${e.message}"
                )
                0
            }
            if (legacyWebView > 0) {
                AppLogger.info(
                    TAG,
                    "PATCH162 legacy webview dirs deleted pkg=$packageName user=$userId count=$legacyWebView"
                )
            }
            val legacyMsg = if (legacyWebView > 0) {
                " + পুরনো WebView folder মোছা হয়েছে ($legacyWebView)"
            } else ""
            "$msg + cache clean$bakMsg$legacyMsg"
        } catch (e: Throwable) {
            "ব্যর্থ: ${e.message}"
        }
    }

    /**
     * Patch 122: delete the quarantine set for this package/user:
     * androidx.work.workdb{-wal,-shm,-journal,}.patch119.bak and
     * the marker, in no_backup/ and databases/ only. Exact
     * filenames, regular files only, symlinks never followed or
     * deleted. Returns (files deleted, bytes freed); marker
     * deletions are not counted in either number. Never touches
     * the live WorkDB, shared_prefs, files/, or any other name.
     */
    private fun deleteQuarantineBak(
        packageName: String, userId: Int, dataDir: File
    ): Pair<Int, Long> {
        var deleted = 0
        var freed = 0L
        for (sub in listOf("no_backup", "databases")) {
            val dir = File(dataDir, sub)
            if (!dir.isDirectory || isSymlink(dir)) continue
            for (suffix in listOf("-wal", "-shm", "-journal", "")) {
                val bak = File(dir, WORKDB + suffix + ".patch119.bak")
                try {
                    if (!bak.isFile || isSymlink(bak)) continue
                    val len = bak.length()
                    if (bak.delete()) {
                        deleted++
                        freed += len
                    } else {
                        AppLogger.info(
                            TAG,
                            "PATCH122 bak delete failed pkg=$packageName user=$userId dir=$sub file=${bak.name}"
                        )
                    }
                } catch (e: Throwable) {
                    AppLogger.info(
                        TAG,
                        "PATCH122 bak delete error pkg=$packageName user=$userId dir=$sub err=${e.message}"
                    )
                }
            }
            // Marker describes a quarantine that no longer exists
            // once the .bak set is gone; manualClean writes a
            // fresh real-clean marker when the prune succeeded.
            try {
                val marker = File(dir, MARKER)
                if (marker.isFile && !isSymlink(marker)) marker.delete()
            } catch (ignored: Throwable) {
            }
        }
        if (deleted > 0) {
            AppLogger.info(
                TAG,
                "PATCH122 bak deleted pkg=$packageName user=$userId files=$deleted freedBytes=$freed"
            )
        }
        return Pair(deleted, freed)
    }

    /**
     * Patch 122 (Item 3): is THIS package/user running right now?
     * Target-specific (unlike stoppedCheck, whose any-live-slot
     * rule would popup for another clone). True = a live process
     * record exists, false = proven no record, null = unknown
     * (binder/list failure) — callers fail open to the existing
     * confirm flow on null, never block clean on an unknown.
     */
    fun isTargetRunning(packageName: String, userId: Int): Boolean? {
        return try {
            val info = BActivityManager.get().getRunningAppProcesses(packageName, userId)
            val list = info?.mAppProcessInfoList ?: return null
            !list.isEmpty()
        } catch (e: Throwable) {
            null
        }
    }

    /**
     * Patch 122 (Item 3): Force Stop, wait for the process
     * record to clear, then Manual Clean automatically. Runs on
     * the caller's background thread. Bounded wait (~3 s): a
     * short settle first (killPackageAsUser removes the record
     * synchronously, before the process actually dies), then
     * poll. If the clone is still (or again) running at the
     * deadline, clean is ABORTED and nothing is deleted — the
     * user retries from the popup instead of cleaning a live
     * database. Unknown state at the deadline also aborts.
     */
    fun forceStopThenManualClean(packageName: String, userId: Int): String {
        return try {
            AppLogger.info(TAG, "PATCH122 force-stop-then-clean pkg=$packageName user=$userId")
            BlackBoxCore.get().stopPackage(packageName, userId)
            var waitedMs = 0L
            // Settle: let the killed process actually die and
            // release the WorkDB before pruning it.
            Thread.sleep(600L)
            waitedMs += 600L
            while (isTargetRunning(packageName, userId) != false && waitedMs < 3000L) {
                Thread.sleep(200L)
                waitedMs += 200L
            }
            if (isTargetRunning(packageName, userId) != false) {
                AppLogger.info(
                    TAG,
                    "PATCH122 force-stop-then-clean abort pkg=$packageName user=$userId waitedMs=$waitedMs still-running-or-unknown"
                )
                return "Force Stop-এর পরও app চলছে মনে হচ্ছে — clean বাতিল, কিছু মোছা হয়নি। আবার চেষ্টা করো।"
            }
            "Force Stop হয়েছে। " + manualClean(packageName, userId)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            "ব্যর্থ: interrupted"
        } catch (e: Throwable) {
            "ব্যর্থ: ${e.message}"
        }
    }

    fun manualRestore(packageName: String, userId: Int): String {
        return try {
            val dataDir = BEnvironment.getDataDir(packageName, userId)
            val bakDir = listOf("no_backup", "databases")
                .map { File(dataDir, it) }
                .firstOrNull { File(it, "$WORKDB.patch119.bak").isFile }
                ?: return ".bak পাওয়া যায়নি, restore করার কিছু নেই"
            val bakMain = File(bakDir, "$WORKDB.patch119.bak")
            if (bakMain.length() <= 0 || workDbCounts(bakMain) == null) {
                return ".bak নষ্ট/খালি মনে হচ্ছে, restore বাতিল (fresh DB অক্ষত)"
            }
            AppLogger.info(TAG, "PATCH120 manual-restore pkg=$packageName user=$userId dir=${bakDir.name}")
            // Verified .bak: delete fresh set, rename .bak back.
            for (suffix in listOf("-wal", "-shm", "-journal", "")) {
                File(bakDir, WORKDB + suffix).delete()
            }
            var restored = 0
            for (suffix in listOf("-wal", "-shm", "-journal", "")) {
                val bak = File(bakDir, WORKDB + suffix + ".patch119.bak")
                if (bak.isFile && bak.renameTo(File(bakDir, WORKDB + suffix))) restored++
            }
            if (!File(bakDir, WORKDB).isFile) {
                return "Restore ব্যর্থ — main ফাইল ফেরেনি, log দেখো"
            }
            // Keep marker consumed so auto rename does not loop.
            writeMarker(File(bakDir, MARKER), "state=quarantined restored=manual")
            "Restore হয়েছে ($restored ফাইল ফেরত)"
        } catch (e: Throwable) {
            "ব্যর্থ: ${e.message}"
        }
    }

    /**
     * WorkManager keeps its DB in noBackupFilesDir on current
     * versions (no_backup/), older in databases/. Patch 119
     * only looked in databases/, so inventory printed no WorkDB
     * line and clean found nothing. Search both, no_backup first.
     */
    private fun locateWorkDb(dataDir: File): File? {
        for (sub in listOf("no_backup", "databases")) {
            val f = File(File(dataDir, sub), WORKDB)
            if (f.isFile) return f
        }
        return null
    }

    private fun quarantine(
        packageName: String, userId: Int, dbDir: File, dbFile: File,
        marker: File, counts: Pair<Int, Int>?
    ): Boolean {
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
                return false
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
                return false
            }
        }
        writeMarker(
            marker,
            "state=quarantined renamed=${renamed.size} size=$sizeBefore rows=${counts?.first ?: -1} " +
                "terminal=${counts?.second ?: -1} restore=stop clone, delete fresh $WORKDB* , " +
                "rename $WORKDB*.patch119.bak back, KEEP this marker (prevents re-quarantine)"
        )
        AppLogger.info(
            TAG,
            "quarantine pkg=$packageName user=$userId renamed=${renamed.size} rows=${counts?.first ?: -1} " +
                "terminal=${counts?.second ?: -1} (WorkDB renamed .patch119.bak, recoverable)"
        )
        return true
    }

    /** (total WorkSpec rows, terminal rows) read-only, or null if unreadable/not a WorkDB. */
    private fun workDbCounts(dbFile: File): Pair<Int, Int>? {
        var db: SQLiteDatabase? = null
        return try {
            db = SQLiteDatabase.openDatabase(
                dbFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY
            )
            if (!hasTable(db, "WorkSpec")) return null
            val total = queryInt(db, "SELECT COUNT(*) FROM WorkSpec")
            val terminal = queryInt(
                db, "SELECT COUNT(*) FROM WorkSpec WHERE state IN (2,3,5)"
            )
            Pair(total, terminal)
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
            if (!hasTable(db, "WorkSpec") || !hasColumn(db, "WorkSpec", "state")) {
                AppLogger.info(TAG, "prune skip pkg=$packageName user=$userId reason=not-workdb-schema")
                return false
            }
            // Revised 2026-12-20: ALL terminal rows every launch,
            // no age threshold (accumulation within 1 day).
            // ENQUEUED(0)/RUNNING(1)/BLOCKED(4) never match.
            val where = "state IN (2,3,5)"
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
            AppLogger.info(TAG, "prune pkg=$packageName user=$userId deleted=$doomed terminal-all-ages")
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

    private fun cleanCache(packageName: String, userId: Int, dataDir: File, bypassRunningCheck: Boolean = false) {
        val cacheDir = File(dataDir, "cache")
        if (!cacheDir.isDirectory || isSymlink(cacheDir)) return
        val now = System.currentTimeMillis()
        val files = ArrayList<File>()
        collectFiles(cacheDir, files)
        var total = 0L
        for (f in files) total += f.length()
        if (total <= CACHE_CAP_BYTES && files.none { now - it.lastModified() > ONE_HOUR_MS }) return
        if (!bypassRunningCheck && !isProvenStopped(packageName, userId)) {
            AppLogger.info(TAG, "cache skip pkg=$packageName user=$userId reason=clone-live-recheck")
            return
        }
        val sorted = files.sortedBy { it.lastModified() }
        var deleted = 0
        var freed = 0L
        for (f in sorted) {
            val age = now - f.lastModified()
            val tooOld = age > ONE_HOUR_MS
            val overCap = total - freed > CACHE_CAP_BYTES && age > TEN_MIN_MS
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
            marker.writeText("Patch119 manual-clean ${System.currentTimeMillis()} $text\n")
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
        out.append("WorkDB rows = total WorkSpec / terminal (prune candidates, all ages). ")
        out.append("Quarantine .patch119.bak present = manual quarantine rename happened; ")
        out.append("restore = stop clone, delete fresh $WORKDB*, rename .bak back, KEEP marker. ")
        out.append("Patch 122: Manual Clean permanently deletes the .bak set + marker.\n")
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
                    val dbFile = locateWorkDb(pkgDir)
                    if (dbFile != null) {
                        val counts = workDbCounts(dbFile)
                        out.append("  WorkDB dir=").append(dbFile.parentFile?.name)
                            .append(" bytes=").append(dbFile.length())
                            .append(" rows=").append(counts?.first ?: -1)
                            .append(" terminal=").append(counts?.second ?: -1).append("\n")
                    } else {
                        out.append("  WorkDB NOT FOUND (searched no_backup,databases)\n")
                    }
                    val dbBoth = listOf("no_backup", "databases")
                        .count { File(File(pkgDir, it), WORKDB).isFile }
                    if (dbBoth > 1) out.append("  WorkDB WARNING: present in BOTH dirs\n")
                    var bakFound = false
                    for (sub in listOf("no_backup", "databases")) {
                        val bak = File(File(pkgDir, sub), "$WORKDB.patch119.bak")
                        if (bak.isFile) {
                            bakFound = true
                            out.append("  WorkDB quarantine .bak dir=").append(sub)
                                .append(" bytes=").append(bak.length()).append("\n")
                        }
                    }
                    if (!bakFound) out.append("  WorkDB quarantine .bak: none\n")
                    val marker = listOf("no_backup", "databases")
                        .map { File(File(pkgDir, it), MARKER) }
                        .firstOrNull { it.isFile } ?: File(File(pkgDir, "databases"), MARKER)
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
