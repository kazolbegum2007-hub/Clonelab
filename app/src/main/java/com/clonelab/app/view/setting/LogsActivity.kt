package com.clonelab.app.view.setting

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.clonelab.app.R
import com.clonelab.app.data.Patch119AutoClean
import com.clonelab.app.data.profile.VirtualProfileStore
import com.clonelab.app.util.AppLogger
import com.clonelab.app.util.LogcatReader
import com.clonelab.app.util.LogcatTee
import com.clonelab.app.util.MemorySampler
import java.io.File
import top.niunaijun.blackbox.BlackBoxCore
import top.niunaijun.blackbox.core.system.accounts.BAccountManagerService
import top.niunaijun.blackbox.app.HookHealth
import top.niunaijun.blackbox.app.LiveTrace
import top.niunaijun.blackbox.app.PersonaConsistency
import top.niunaijun.blackbox.app.ProfileFakeCheck
import top.niunaijun.blackbox.app.VirtualUserSettings
import top.niunaijun.blackbox.fake.frameworks.BLocationManager

class LogsActivity : AppCompatActivity() {
    private lateinit var logText: TextView
    private lateinit var appLogButton: Button
    private lateinit var systemLogButton: Button
    private lateinit var identityButton: Button
    private lateinit var hookAuditButton: Button
    private lateinit var personaButton: Button
    private lateinit var hookHealthButton: Button
    private lateinit var liveTraceButton: Button
    private lateinit var traceToggleButton: Button
    private val createDocument = 4107

    companion object {
        // Patch 63: 5000 lines (was 500) — the Diagnostics export
        // shows the last 5000 Live Trace / hook-audit lines so earlier
        // logs survive a flood. No longer the same cap as the system
        // log view (LogcatReader.MAX_LINES stays 500 — out of scope).
        private const val HOOK_AUDIT_MAX_LINES = 5000
    }

    // 0 = App log, 1 = System logcat, 2 = Identity (what clones see), 3 = Hook audit, 4 = Persona check, 5 = Hook health, 6 = Live trace.
    private var viewMode = 0
    private var pendingExportText: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Diagnostics / Logs"
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 12, 16, 16)
        }
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(Button(this).apply {
            text = "Refresh"
            setOnClickListener { refreshLogs() }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        actions.addView(Button(this).apply {
            text = "Export .txt"
            setOnClickListener { exportLogs() }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        actions.addView(Button(this).apply {
            text = "Clear"
            setOnClickListener { clearLogs() }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(actions)

        // Patch 46: Live trace start/stop — always visible, works
        // while a cloned app is running (the flag file reaches clone
        // processes within ~1 s, no restart needed).
        val traceRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        traceToggleButton = Button(this).apply {
            text = getString(R.string.diagnostics_live_trace_start)
            setOnClickListener { toggleLiveTrace() }
        }
        traceRow.addView(traceToggleButton, LinearLayout.LayoutParams(-1, -2, 1f))
        root.addView(traceRow)

        val viewSwitch = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        appLogButton = Button(this).apply {
            text = getString(R.string.diagnostics_app_log)
            setOnClickListener {
                viewMode = 0
                updateViewButtons()
                refreshLogs()
            }
        }
        systemLogButton = Button(this).apply {
            text = getString(R.string.diagnostics_system_log)
            setOnClickListener {
                viewMode = 1
                updateViewButtons()
                refreshLogs()
            }
        }
        identityButton = Button(this).apply {
            text = getString(R.string.diagnostics_identity)
            setOnClickListener {
                viewMode = 2
                updateViewButtons()
                refreshLogs()
            }
        }
        hookAuditButton = Button(this).apply {
            text = getString(R.string.diagnostics_hook_audit)
            setOnClickListener {
                viewMode = 3
                updateViewButtons()
                refreshLogs()
            }
        }
        personaButton = Button(this).apply {
            text = getString(R.string.diagnostics_persona_check)
            setOnClickListener {
                viewMode = 4
                updateViewButtons()
                refreshLogs()
            }
        }
        hookHealthButton = Button(this).apply {
            text = getString(R.string.diagnostics_hook_health)
            setOnClickListener {
                viewMode = 5
                updateViewButtons()
                refreshLogs()
            }
        }
        liveTraceButton = Button(this).apply {
            text = getString(R.string.diagnostics_live_trace)
            setOnClickListener {
                viewMode = 6
                updateViewButtons()
                refreshLogs()
            }
        }
        viewSwitch.addView(appLogButton, LinearLayout.LayoutParams(0, -2, 1f))
        viewSwitch.addView(systemLogButton, LinearLayout.LayoutParams(0, -2, 1f))
        viewSwitch.addView(identityButton, LinearLayout.LayoutParams(0, -2, 1f))
        viewSwitch.addView(hookAuditButton, LinearLayout.LayoutParams(0, -2, 1f))
        viewSwitch.addView(personaButton, LinearLayout.LayoutParams(0, -2, 1f))
        viewSwitch.addView(hookHealthButton, LinearLayout.LayoutParams(0, -2, 1f))
        viewSwitch.addView(liveTraceButton, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(viewSwitch)

        logText = TextView(this).apply {
            textSize = 12f
            setTextIsSelectable(true)
            gravity = Gravity.START
            typeface = android.graphics.Typeface.MONOSPACE
            setPadding(8, 12, 8, 12)
        }
        root.addView(ScrollView(this).apply { addView(logText) }, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        updateViewButtons()
        refreshLogs()
    }

    private fun updateViewButtons() {
        appLogButton.isEnabled = viewMode != 0
        systemLogButton.isEnabled = viewMode != 1
        identityButton.isEnabled = viewMode != 2
        hookAuditButton.isEnabled = viewMode != 3
        personaButton.isEnabled = viewMode != 4
        hookHealthButton.isEnabled = viewMode != 5
        liveTraceButton.isEnabled = viewMode != 6
        updateTraceToggle()
    }

    /** Patch 46: the start/stop button always shows the current flag-file state. */
    private fun updateTraceToggle() {
        val on = try {
            LiveTrace.isEnabled(this)
        } catch (e: Throwable) {
            false
        }
        traceToggleButton.text = getString(if (on) R.string.diagnostics_live_trace_stop else R.string.diagnostics_live_trace_start)
    }

    /** Patch 46: flip the flag file; clones pick it up within ~1 s, mid-run. */
    private fun toggleLiveTrace() {
        try {
            val on = LiveTrace.isEnabled(this)
            LiveTrace.setEnabled(this, !on)
            Toast.makeText(this, if (on) "Live trace stopped" else "Live trace started — open a cloned app now", Toast.LENGTH_SHORT).show()
        } catch (e: Throwable) {
            Toast.makeText(this, "Live trace toggle failed: ${e.message}", Toast.LENGTH_LONG).show()
        }
        updateTraceToggle()
        if (viewMode == 6) refreshLogs()
    }

    private fun refreshLogs() {
        if (viewMode == 2) {
            logText.text = buildIdentityText()
            return
        }
        if (viewMode == 4) {
            // Patch 33: on-demand only — the check runs when the user
            // taps "Persona check", never at clone start, so it cannot
            // slow down clone launches. It is cheap string work on the
            // UI thread (same effective* getters the Identity view
            // already calls on refresh), no file or network IO.
            logText.text = buildPersonaCheckText()
            return
        }
        if (viewMode == 5) {
            logText.text = buildHookHealthText()
            return
        }
        if (viewMode == 6) {
            // Patch 46: the live trace view — no getString() calls in
            // buildLiveTraceText, so the export thread can reuse it.
            logText.text = buildLiveTraceText()
            return
        }
        if (viewMode == 3) {
            val lines = readHookAuditLines()
            logText.text = if (lines == null) {
                getString(R.string.diagnostics_hook_audit_empty)
            } else {
                getString(R.string.diagnostics_hook_audit_header) + "\n\n" + lines
            }
            return
        }
        if (viewMode == 0) {
            logText.text = AppLogger.read(this)
            return
        }
        logText.text = getString(R.string.diagnostics_system_log_loading)
        Thread {
            val result = LogcatReader.read()
            val text = if (result.failed) {
                getString(R.string.diagnostics_system_log_failed, result.error ?: "?")
            } else if (result.matchedLines == 0) {
                getString(R.string.diagnostics_system_log_empty)
            } else {
                result.text
            }
            runOnUiThread {
                // Only apply if the user is still looking at the system log.
                if (viewMode == 1) logText.text = text
            }
        }.start()
    }

    /**
     * Hook-audit lines, newest first, capped at 5000 lines (Patch 63,
     * was 500). The file lives next to the App log
     * (filesDir/diagnostics/hook-audit.log) and is written by the hook
     * dispatcher; it may not exist yet when no hook call has been
     * recorded. Returns null when there is nothing to show, so callers
     * can fall back to the empty state.
     */
    private fun readHookAuditLines(): String? {
        val file = File(File(filesDir, "diagnostics"), "hook-audit.log")
        if (!file.exists()) return null
        val text = try {
            file.readLines(Charsets.UTF_8).takeLast(HOOK_AUDIT_MAX_LINES).asReversed().joinToString("\n")
        } catch (e: Exception) {
            return null
        }
        return text.takeIf { it.isNotBlank() }
    }

    /**
     * Patch 46: live-trace lines, newest first, capped at 5000 lines
     * (Patch 63, was 500 — same HOOK_AUDIT_MAX_LINES as the hook-audit
     * view). The file lives next to
     * the App log (filesDir/diagnostics/live-trace.log) and is
     * written by the clone processes while tracing is ON; the host
     * Diagnostics process only reads it (its own ring buffer is
     * always empty — clones run in their own processes). Returns
     * null when there is nothing to show.
     */
    private fun readLiveTraceLines(): String? {
        // Patch 116: live-trace writes are async now; wait
        // (bounded, usually instant) for this process queue to
        // drain before reading. Clone processes drain their own
        // queues within milliseconds and cannot be flushed from
        // here, so stopping a clone and exporting in the same
        // second can still miss its last queued lines.
        try {
            LiveTrace.flush(500L)
        } catch (e: Throwable) {
            // Fail-open: read whatever is already in the file.
        }
        val file = File(File(filesDir, "diagnostics"), "live-trace.log")
        if (!file.exists()) return null
        val text = try {
            file.readLines(Charsets.UTF_8).takeLast(HOOK_AUDIT_MAX_LINES).asReversed().joinToString("\n")
        } catch (e: Exception) {
            return null
        }
        return text.takeIf { it.isNotBlank() }
    }

    /**
     * Patch 46: the "Live trace" block — tracing status + the lines,
     * newest first. No getString() calls: the export thread calls
     * this too. When tracing was never started, the section says so
     * instead of showing an empty file.
     */
    private fun buildLiveTraceText(): String {
        val out = StringBuilder()
        val on = try {
            LiveTrace.isEnabled(this)
        } catch (e: Throwable) {
            false
        }
        out.append("=== LIVE TRACE — every intercepted call, newest first ===\n")
        if (on) {
            out.append("Tracing is ON — every intercepted call is recorded, repeats included (camera opened twice = two lines). ")
            out.append("High-frequency APIs (sensors, stat) are sampled 1/sec — \"x<N> calls\" counts the calls folded into that line. ")
            out.append("Open any cloned app now, then tap Refresh. Tap \"Stop live trace\" when done, then Export.\n\n")
        } else {
            out.append("Tracing is OFF. Tap \"Start live trace\", open a cloned app, tap \"Stop live trace\", then Refresh / Export.\n\n")
        }
        val lines = readLiveTraceLines()
        if (lines == null) {
            out.append("No live trace lines yet — trace was never started, or no cloned app ran while tracing was on.\n")
        } else {
            out.append(lines)
        }
        return out.toString()
    }

    /**
     * Patch 39: the "Hook health" block — install status of EVERY
     * hook, per virtual user, straight from the per-user health
     * file (filesDir/diagnostics/hook-health-<userId>.txt) that the
     * clone processes write at clone start via HookHealth. The file
     * is already in stable group order with one line per hook
     * ("<group> | <hook> | OK/FAILED/SKIPPED | <reason>"), so this
     * only concatenates the per-user files — it never reorders or
     * filters, so two exports stay comparable line by line. A
     * missing file means that user has no clone start yet. No
     * getString() calls: the export thread calls this too.
     */
    private fun buildHookHealthText(): String {
        val out = StringBuilder()
        out.append("=== CLONELAB HOOK HEALTH — install status per hook ===\n")
        out.append("OK = installed, FAILED = install failed (reason on the line), SKIPPED = never attempted (reason on the line). ")
        out.append("Unlike Hook audit (which only logs calls that happened), a hook that failed to install appears here as FAILED — that is the gap this block closes. ")
        out.append("A proxy line records its injectHook() REGISTRATION result — a proxy has no separate install().\n\n")
        val userIds = try {
            BlackBoxCore.get().getUsers().map { it.id }.sorted()
        } catch (e: Throwable) {
            emptyList()
        }.takeIf { it.isNotEmpty() } ?: listOf(0)
        for (userId in userIds) {
            out.append("--- User ").append(userId).append(" ---\n")
            val text = readHookHealthFile(userId)
            if (text == null) {
                out.append("Hook health: no data — no clone started yet for this user (open a cloned app first, then tap Refresh)\n")
            } else {
                out.append(text).append("\n")
            }
            out.append("\n")
        }
        return out.toString()
    }

    /**
     * One user's health files as written by HookHealth, or null
     * when there are none. Patch 137 step 6: per-process files
     * (hook-health-<userId>-<process>.txt) plus the legacy
     * per-user file, concatenated in name order so a secondary
     * process no longer overwrites the main process's evidence.
     */
    private fun readHookHealthFile(userId: Int): String? {
        val dir = File(filesDir, "diagnostics")
        val prefix = HookHealth.FILE_PREFIX + userId
        val files = try {
            dir.listFiles()
        } catch (e: Throwable) {
            null
        } ?: return null
        val matched = files.filter {
            it.isFile && it.name.startsWith(prefix)
                && it.name.endsWith(HookHealth.FILE_SUFFIX)
                && (it.name.length == prefix.length + HookHealth.FILE_SUFFIX.length
                    || it.name[prefix.length] == '-')
        }.sortedBy { it.name }
        if (matched.isEmpty()) return null
        val out = StringBuilder()
        for (file in matched) {
            val text = try {
                file.readText(Charsets.UTF_8)
            } catch (e: Exception) {
                continue
            }
            if (text.isNotBlank()) {
                if (out.isNotEmpty()) out.append("\n")
                out.append(text)
            }
        }
        return out.toString().takeIf { it.isNotBlank() }
    }

    /**
     * Patch 103 (P103-3b): the WebView renderer-state file
     * (filesDir/diagnostics/webview-renderer-state.txt), written by
     * :black at every renderer check via
     * BPackageManagerService.writeWebViewRendererStateFile — status
     * + resolver pool state, verbatim. When the file is missing no
     * :black renderer check has run since install, so the section
     * says so instead of showing nothing. Never crashes, never
     * returns null — the export always has the section. Same file
     * shape as readHookAuditLines above.
     */
    private fun buildWebViewRendererStateText(): String {
        val file = File(File(filesDir, "diagnostics"), "webview-renderer-state.txt")
        if (!file.exists()) {
            return "not written yet (no :black renderer check has run since install)"
        }
        return try {
            file.readText(Charsets.UTF_8).takeIf { it.isNotBlank() }
                ?: "not written yet (no :black renderer check has run since install)"
        } catch (e: Exception) {
            "could not read webview-renderer-state.txt (" + (e.message ?: "?") + ")"
        }
    }

    /**
     * Patch 54: the "Profile fake check" block — the generated fake
     * values, read back in the clone process at clone start by
     * ProfileFakeCheck (filesDir/diagnostics/profile-fake-check-<userId>.txt).
     * Same shape as buildHookHealthText: concatenate the per-user files,
     * never reorder or filter. A missing file means that user has no clone
     * start yet (the check runs at clone start, right after the fake
     * files are installed). No getString() calls: the export thread calls
     * this too.
     */
    private fun buildProfileFakeCheckText(): String {
        val out = StringBuilder()
        out.append("=== PROFILE FAKE CHECK — generated fake values, read back ===\n")
        out.append("Patch 54: the clone-start self-check reads the redirected files and queries the faked packages IN the clone process and writes the generated values here — not the install summaries. PROFILE = the value came from the profile fake. SKIPPED = no redirect installed / no clone started yet for this user. FAIL = the fake file could not be read. REAL = host fall-through (would leak).\n\n")
        val userIds = try {
            BlackBoxCore.get().getUsers().map { it.id }.sorted()
        } catch (e: Throwable) {
            emptyList()
        }.takeIf { it.isNotEmpty() } ?: listOf(0)
        for (userId in userIds) {
            out.append("--- User ").append(userId).append(" ---\n")
            val text = readProfileFakeCheckFile(userId)
            if (text == null) {
                out.append("Profile fake check: no data — no clone started yet for this user (open a cloned app first, then tap Refresh)\n")
            } else {
                out.append(text).append("\n")
            }
            out.append("\n")
        }
        return out.toString()
    }

    /** One user's fake-check file as written by ProfileFakeCheck, or null when there is none. */
    private fun readProfileFakeCheckFile(userId: Int): String? {
        val file = try {
            ProfileFakeCheck.checkFile(this, userId)
        } catch (e: Throwable) {
            null
        } ?: return null
        if (!file.exists()) return null
        val text = try {
            file.readText(Charsets.UTF_8)
        } catch (e: Exception) {
            return null
        }
        return text.takeIf { it.isNotBlank() }
    }

    /**
     * Patch 34: one "Build fields:" line per user — per-field PROFILE /
     * REAL straight from BuildFields.getFieldResults(), plus the
     * summary count ("N PROFILE / M REAL"). Reached by reflection:
     * the BuildFields module may be absent in a build predating
     * Patch 34, and Diagnostics must not crash then. This screen runs
     * in the host process, where BuildFields.apply() never runs, so
     * the line normally reports NOT APPLIED — that is the expected
     * outcome (the host still sees the real Build fields); per-field
     * PROFILE / REAL is proven only by a clone-side read (Hook audit
     * Build.* lines at clone runtime). No getString() calls: the
     * export thread calls buildIdentityText too.
     */
    private fun buildFieldsLine(): String {
        val out = StringBuilder()
        out.append("Build fields: ")
        try {
            val cls = Class.forName("top.niunaijun.blackbox.app.BuildFields")
            val applied = cls.getMethod("isApplied").invoke(null) as? Boolean ?: false
            if (!applied) {
                out.append("NOT APPLIED in this process (BuildFields.apply() runs only in clone processes — this host Diagnostics process still sees the real Build fields; per-field PROFILE/REAL is proven only by a clone-side read / Hook audit at clone runtime)")
                return out.toString()
            }
            val results = cls.getMethod("getFieldResults").invoke(null) as? Map<*, *>
            if (results == null || results.isEmpty()) {
                out.append("(no results — apply() ran but recorded nothing)")
                return out.toString()
            }
            var profile = 0
            var real = 0
            var naSdk = 0
            var first = true
            for ((key, value) in results) {
                if (!first) out.append(", ")
                first = false
                val name = key.toString()
                val status = value.toString()
                out.append(name).append(" ").append(status)
                if (status == "REAL") {
                    out.append(" (write failed or no profile value)")
                    real++
                } else if (status == "NA_SDK") {
                    // Patch 134: field absent on this Android.
                    naSdk++
                } else {
                    profile++
                }
            }
            out.append(" (").append(profile).append(" PROFILE / ").append(naSdk).append(" NA_SDK / ").append(real).append(" REAL)")
        } catch (e: Throwable) {
            out.append("(BuildFields module not present — Patch 34 not installed)")
        }
        return out.toString()
    }

    /**
     * What a clone in each virtual user actually reports, computed with
     * the same rules the engine hooks use — so if a value here is wrong,
     * the clone reports the wrong value too, and if it is right here,
     * the clone reports it right. Send this view (or the export, which
     * includes it) when asking why an app still recognises the phone.
     * It cannot show what a server sees (public IP, server-side
     * fingerprinting), only what the clone hands the app.
     */
    private fun buildIdentityText(): String {
        val out = StringBuilder()
        out.append("=== CLONELAB IDENTITY — what clones see ===\n")
        out.append("Values the hooks report for each virtual user, computed with the same rules the engine uses.\n")
        out.append("Device identity: per-user fakes from Patch 24 — the lines below are what the ro.* property hook, the serial proxy and the /proc + /sys file redirects report (model, brand, device, manufacturer, product, build id, fingerprint, serial). Direct Build.* field reads now see the profile values inside each clone process (Patch 34 reflection write — BuildFields.apply() at clone start); this Diagnostics screen runs in the host process, so IT still sees the real phone's Build fields (see the \"Build fields\" line per user).\n")
        out.append("Also NOT faked: public IP. Firebase ID (Patch 72/73) and advertising ID (Patch 71/85) ARE faked per user inside clones (stored profile value or derived); this host process cannot read them back directly, but clone-side recording is first-serve only, not every serve: Patch71.Gaid served / Patch72.Firebase served LiveTrace lines are written on the first serve of each distinct value and only while LiveTrace tracing was on (the HookHealth fake.GaidId / fake.FirebaseId rows likewise record first serve / value change), Pine.FirebaseMessaging.getToken / Pine.FirebaseAnalytics.getAppInstanceId Hook-audit lines are first-seen/source-change (LiveTrace repeats only while tracing is on), and the legacy FirebaseInstanceId.getToken path serves the same fake token with no recording at all; absence of such a line does NOT prove the app never asked or does not bundle the class. Native ro.* property reads ARE faked (Patch 26 native hook + Pine hook). Camera characteristics are faked per profile model (Patch 32); sensor inventory and values are faked per profile model (Patch 35 — native sensor reads and calibration fingerprints are not); camera/mic content is no longer faked (removed in Patch 44). Tap \"Persona check\" to cross-check every channel against the one persona — MATCH proves the channels agree, not that a server accepts them.\n\n")
        val userIds = try {
            BlackBoxCore.get().getUsers().map { it.id }.sorted()
        } catch (e: Throwable) {
            emptyList()
        }.takeIf { it.isNotEmpty() } ?: listOf(0)
        // Patch 22: the new fakes (scan SSIDs, saved SSID, bonded BT,
        // operator name, fake-SIM number) are holder-based in
        // VirtualUserSettings, so seed the holder from each user's
        // stored settings before reading them — exactly what
        // BlackBoxLoader does per clone process. The host holder is
        // diagnostics-only (clones run in their own processes), it is
        // cleared again after the loop, and the whole loop is
        // synchronized so a background export cannot interleave with
        // a UI refresh and mix two users' values.
        synchronized(VirtualUserSettings::class.java) {
        for (userId in userIds) {
            val s = VirtualProfileStore.getSettings(this, userId)
            VirtualUserSettings.setCurrentUserId(userId)
            VirtualUserSettings.setIdentitySalt(
                VirtualProfileStore.identitySalt(this, userId))
            VirtualUserSettings.setHasProfile(s.configured)
            VirtualUserSettings.setCountryCode(s.countryCode)
            VirtualUserSettings.setLocaleTag(s.languageTag)
            VirtualUserSettings.setImsi(s.imsi)
            VirtualUserSettings.setPhoneNumber(s.phoneNumber)
            VirtualUserSettings.setSsid(s.wifiSsid)
            VirtualUserSettings.setLocalIp(s.localIp)
            VirtualUserSettings.setMacAddress(s.wifiMac)
            VirtualUserSettings.setOperatorName(s.operatorName)
            VirtualUserSettings.setScanSsids(VirtualProfileStore.parseScanSsids(s.scanSsids))
            // Patch 24: seed the device-identity overrides so the
            // no-arg effective* getters below read this user's
            // values — exactly what BlackBoxLoader does per clone
            // process. The locale tag is seeded too, so the user
            // agent line shows this user's language.
            VirtualUserSettings.setModel(s.model)
            VirtualUserSettings.setBrand(s.brand)
            VirtualUserSettings.setDevice(s.device)
            VirtualUserSettings.setManufacturer(s.manufacturer)
            VirtualUserSettings.setProductName(s.productName)
            VirtualUserSettings.setBuildId(s.buildId)
            VirtualUserSettings.setFingerprint(s.fingerprint)
            VirtualUserSettings.setSerial(s.serial)
            // Patch 32: seed the profile location so the no-arg
            // effectiveLocation* getters below read this user's
            // values — exactly what BlackBoxLoader does per clone
            // process.
            VirtualUserSettings.setLocationLatitude(s.locationLatitude)
            VirtualUserSettings.setLocationLongitude(s.locationLongitude)
            // Patch 114 item 1: seed the profile Android ID too.
            // The scan SSIDs/BSSIDs and the bonded-BT address now
            // derive from it (profileSeedSuffixP114) when it is set,
            // exactly as in a clone process; without this seed the
            // lines below showed the unset-profile values while
            // clones reported the profile-seeded ones
            // (display != delivery). Seeded every iteration, null
            // included, so one user's ID never leaks into the next
            // user's lines.
            VirtualUserSettings.setAndroidId(s.androidId)
            // Patch 33: seed the remaining holder fields BlackBoxLoader
            // also seeds per clone process (UA override, Widevine,
            // proxy host/port/type/country, device name, screen), so
            // the no-arg effective* getters read this user's values.
            // This FIXES the "User agent" line below: it used to show
            // the derived UA even when the profile stores a hand-typed
            // UA override, because sUserAgent was never seeded here —
            // while clones (seeded by BlackBoxLoader) used the stored
            // override. The other lines are unaffected: they pass the
            // stored values explicitly (two-arg effective* calls) or
            // read s.* directly, so seeding changes nothing for them.
            // Proxy credentials are deliberately NOT seeded: Diagnostics
            // never needs them, and they must never sit in the host
            // holder (the proxy line already prints host:port only).
            VirtualUserSettings.setUserAgent(s.userAgent)
            VirtualUserSettings.setWidevineId(s.widevineId)
            VirtualUserSettings.setSystemId(s.systemId)
            VirtualUserSettings.setProvisioningId(s.provisioningId)
            VirtualUserSettings.setServiceCertificate(s.serviceCertificate)
            VirtualUserSettings.setSecurityLevel(s.securityLevel)
            VirtualUserSettings.setProxyHost(s.proxyHost)
            VirtualUserSettings.setProxyPort(s.proxyPort)
            VirtualUserSettings.setProxyType(s.proxyType)
            VirtualUserSettings.setProxyCountry(s.proxyCountry)
            VirtualUserSettings.setDeviceName(s.deviceName)
            VirtualUserSettings.setScreenWidth(s.screenWidth)
            VirtualUserSettings.setScreenHeight(s.screenHeight)
            VirtualUserSettings.setScreenDensityDpi(s.screenDensityDpi)
            out.append("--- User ").append(userId)
            if (!s.configured) out.append(" (profile not set up yet)")
            out.append(" ---\n")
            out.append("Language: ").append(s.languageTag ?: "system default").append("\n")
            out.append("Timezone: ").append(s.timezoneId ?: "system default").append("\n")
            out.append("Country: ").append(s.countryCode ?: if (s.configured) "(none — clones report no country)" else "system default (no profile — clones report no country)").append("\n")
            out.append("Android ID: ").append(VirtualUserSettings.effectiveAndroidId(userId, s.androidId))
            out.append(if (s.androidId != null) " (from profile)" else " (auto per-user)").append("\n")
            out.append("Wi-Fi MAC: ").append(VirtualUserSettings.effectiveMacAddress(userId, s.wifiMac))
            out.append(if (s.wifiMac != null) " (from profile)" else " (auto per-user)").append("\n")
            out.append("IMEI: ").append(VirtualUserSettings.effectiveImei(userId, s.imei))
            out.append(if (s.imei != null) " (from profile)" else " (auto per-user, valid Luhn)").append("\n")
            out.append("MEID: ").append(VirtualUserSettings.effectiveMeid(userId, s.meid))
            out.append(if (s.meid != null) " (from profile)" else " (auto per-user)").append("\n")
            out.append("IMSI: ").append(VirtualUserSettings.effectiveImsi(userId, s.imsi, s.countryCode))
            out.append(if (s.imsi != null) " (from profile)" else " (auto per-user, valid Luhn)").append("\n")
            // Patch 22: the number the line-1 hooks report — the
            // profile number when set, else the per-user derived
            // fallback (never "(none)" while the hooks return one).
            val phoneNumber = VirtualUserSettings.effectiveLine1Number()
            out.append("Phone number: ").append(if (phoneNumber.isNullOrEmpty()) "(none)" else phoneNumber)
                .append(if (s.phoneNumber != null) " (from profile)" else " (auto per-user)").append("\n")
            out.append("Wi-Fi SSID: ").append(s.wifiSsid ?: VirtualUserSettings.fakeSavedSsid()).append("\n")
            val operator = VirtualUserSettings.effectiveOperatorCode(s.countryCode, s.imsi, s.configured)
            // Operator name: the stored override when set, else the
            // name for the selected country from the operator table.
            val operatorName = s.operatorName
                ?: if (s.countryCode != null) VirtualUserSettings.operatorAlphaName(s.countryCode) else ""
            // One display for the operator, used by the operator line
            // and the fake-SIM line so they can never disagree.
            val operatorDisplay = when (operator) {
                null -> "REAL operator (no profile)"
                "" -> if (operatorName.isNullOrEmpty()) "(none — no SIM)" else "$operatorName (no numeric code)"
                else -> if (operatorName.isNullOrEmpty()) operator else "$operatorName ($operator)"
            }
            out.append("Operator (MCC+MNC): ").append(operatorDisplay)
                .append(", country: ").append(s.countryCode ?: "(none)").append("\n")
            out.append("SIM serial: ").append(VirtualUserSettings.effectiveSimSerial(userId, s.imsi, s.countryCode)).append("\n")
            out.append("Widevine device ID: ").append(VirtualUserSettings.effectiveWidevineHex(userId, s.widevineId))
            out.append(if (s.widevineId != null) " (from profile)" else " (auto per-user, never the real one)").append("\n")
            // Patch 27: the rest of the Widevine identity — the
            // values the MediaDrm hooks report (stored profile
            // value when set, else the per-user derived value).
            // The systemId is the small DECIMAL the hook returns
            // (the old 32-hex format was wrong); the service
            // certificate shows its first 16 hex chars only, to
            // keep the line short.
            out.append("Widevine system ID: ").append(VirtualUserSettings.effectiveSystemId(userId, s.systemId))
            out.append(if (s.systemId != null) " (from profile)" else " (auto per-user, decimal for this model)").append("\n")
            out.append("Widevine provisioning ID: ").append(VirtualUserSettings.effectiveProvisioningHex(userId, s.provisioningId))
            out.append(if (s.provisioningId != null) " (from profile)" else " (auto per-user)").append("\n")
            val serviceCert = VirtualUserSettings.effectiveServiceCertificateHex(userId, s.serviceCertificate)
            out.append("Widevine service certificate: ").append(serviceCert.substring(0, 16)).append("…")
            out.append(if (s.serviceCertificate != null) " (from profile, first 16 of 32 hex)" else " (auto per-user, first 16 of 32 hex)").append("\n")
            out.append("Widevine security level: ").append(VirtualUserSettings.effectiveSecurityLevel(userId, s.securityLevel))
            out.append(if (s.securityLevel != null) " (from profile)" else " (auto per-user)").append("\n")
            out.append("Device name: ").append(VirtualUserSettings.effectiveDeviceName(s.deviceName)).append("\n")
            // Patch 24: the per-user fake device identity — the values
            // the Build-field hooks report (stored override when set,
            // else the per-user derived value from the device table).
            // The user agent is built from the same fake model +
            // language/country, so it follows the model field.
            out.append("Device model: ").append(VirtualUserSettings.effectiveModel())
                .append(if (s.model != null) " (from profile)" else " (auto per-user)").append("\n")
            out.append("Device brand: ").append(VirtualUserSettings.effectiveBrand())
                .append(if (s.brand != null) " (from profile)" else " (auto per-user)").append("\n")
            out.append("Device codename: ").append(VirtualUserSettings.effectiveDevice())
                .append(if (s.device != null) " (from profile)" else " (auto per-user)").append("\n")
            out.append("Device manufacturer: ").append(VirtualUserSettings.effectiveManufacturer())
                .append(if (s.manufacturer != null) " (from profile)" else " (auto per-user)").append("\n")
            out.append("Device product: ").append(VirtualUserSettings.effectiveProductName())
                .append(if (s.productName != null) " (from profile)" else " (auto per-user)").append("\n")
            out.append("Build ID: ").append(VirtualUserSettings.effectiveBuildId())
                .append(if (s.buildId != null) " (from profile)" else " (auto per-user)").append("\n")
            out.append("Build fingerprint: ").append(VirtualUserSettings.effectiveFingerprint())
                .append(if (s.fingerprint != null) " (from profile)" else " (auto per-user)").append("\n")
            out.append("Serial: ").append(VirtualUserSettings.effectiveSerial())
                .append(if (s.serial != null) " (from profile)" else " (auto per-user)").append("\n")
            // Patch 34: per-field PROFILE/REAL for the Build.* static
            // fields, from BuildFields.getFieldResults() — normally
            // NOT APPLIED in this host process (see buildFieldsLine).
            out.append(buildFieldsLine()).append("\n")
            out.append("User agent: ").append(VirtualUserSettings.effectiveUserAgent()).append("\n")
            // Patch 111 item 7: show the EFFECTIVE screen (Patch
            // 110 rule: a preset set + known model = the model
            // panel wins), not the raw preset — the raw line
            // claimed 1240x2772 for a Pixel 7a profile while every
            // clone path reported 1080x2400. The holder is seeded
            // above (model + screen), so the effective getters
            // read this user's values.
            val effW = VirtualUserSettings.effectiveScreenWidth()
            val effH = VirtualUserSettings.effectiveScreenHeight()
            val effDpi = VirtualUserSettings.effectiveScreenDensityDpi()
            val screen = if (effW != null && effH != null && effDpi != null) {
                "$effW x $effH @ $effDpi dpi"
            } else {
                "system default (real screen)"
            }
            out.append("Screen: ").append(screen).append("\n")
            // Patch 22: the empties are filled now — the fake SIM, the
            // country-coded scan list, the saved network and the bonded
            // Bluetooth device are per-user derived values (never the
            // real ones, never one shared constant), from the profile
            // when set and derived per user otherwise. Each line shows
            // its country so the export alone proves per-country
            // correctness. Values come from the holder seeded above,
            // so this is what the hooks report for this user.
            val scanSsids = VirtualUserSettings.fakeScanSsids()
            val scanList = if (scanSsids == null || scanSsids.isEmpty()) {
                "(none)"
            } else {
                scanSsids.mapIndexed { index, ssid ->
                    ssid + " (" + (VirtualUserSettings.fakeScanBssid(index) ?: "?") + ")"
                }.joinToString(", ")
            }
            out.append("Wi-Fi scan results: ").append(scanList)
                .append(", country: ").append(s.countryCode ?: "(none)")
                .append(if (s.scanSsids != null) " (from profile)" else " (auto per-user)").append("\n")
            val savedSsid = VirtualUserSettings.fakeSavedSsid()
            out.append("Saved Wi-Fi networks: ")
                .append(if (savedSsid.isNullOrEmpty()) "(none — empty)" else savedSsid)
                .append(if (s.wifiSsid != null) " (from profile)" else " (auto per-user)").append("\n")
            val simNumber = VirtualUserSettings.effectiveLine1Number()
            out.append("Fake SIM: READY (state 5), subscription id ")
                .append(VirtualUserSettings.fakeSubscriptionId(userId)).append(", ICCID ")
                .append(VirtualUserSettings.effectiveSimSerial(userId, s.imsi, s.countryCode))
                .append(", number ").append(if (simNumber.isNullOrEmpty()) "(none)" else simNumber)
                .append(", operator ").append(operatorDisplay)
                .append(", country: ").append(s.countryCode ?: "(none)")
                .append(if (s.configured) "" else " (auto per-user, no profile)").append("\n")
            val btName = VirtualUserSettings.fakeBondedBtName()
            val btAddress = VirtualUserSettings.fakeBondedBtAddress()
            out.append("Bluetooth bonded devices: ")
                .append(if (btName.isNullOrEmpty() && btAddress.isNullOrEmpty()) {
                    "(none)"
                } else {
                    (if (btName.isNullOrEmpty()) "(unnamed device)" else btName) +
                        " (" + (if (btAddress.isNullOrEmpty()) "no address" else btAddress) + ")"
                })
                .append(", country: ").append(s.countryCode ?: "(none)")
                .append(" (auto per-user)").append("\n")
            // Patch 22: the adapter address the getAddress hook
            // returns is the Android placeholder, NOT the bonded
            // device's address shown on the line above.
            out.append("Bluetooth address: 02:00:00:00:00:00\n")
            out.append("Local IP: ").append(VirtualUserSettings.effectiveLocalIp(userId, s.localIp))
            out.append(if (s.localIp != null) " (from profile)" else " (auto per-user)").append("\n")
            out.append("/sys wlan MAC: ").append(VirtualUserSettings.effectiveMacAddress(userId, s.wifiMac)).append("\n")
            // Patch 31: proxy host:port + type + country — never
            // the username or password (they are not printed
            // anywhere in Diagnostics). The type is read from the
            // STORED value (effectiveProxyType(String)) because
            // this screen runs in the host process, where the
            // holder statics are not populated.
            val proxy = if (s.proxyHost != null) {
                val proxyCountry = s.proxyCountry?.let { ", $it" } ?: ""
                "${s.proxyHost}:${s.proxyPort ?: 8080} (${VirtualUserSettings.effectiveProxyType(s.proxyType)}$proxyCountry)"
            } else "(none)"
            out.append("Proxy: ").append(proxy).append("\n")
            out.append("Proxy covers: HttpURLConnection + OkHttp (default client) + WebView; OkHttp HTTP-auth, WebView-auth, Cronet NOT covered (NOT_DONE.md).\n")
            // Patch 32: camera characteristics — the profile
            // model's camera (rear + front), as the Camera2 /
            // Camera1 hooks report it. "No camera row" means the
            // model override matches no table row and the hooks
            // pass the real characteristics through.
            out.append("Camera characteristics: ").append(VirtualUserSettings.cameraSummary()).append("\n")
            // Patch 35: sensors — the profile model's roster
            // (inventory + seeded values), as the SensorManager
            // hooks report it. "No sensor row" means the model
            // override matches no table row and the hooks pass
            // the real sensors through.
            out.append("Sensors: ").append(VirtualUserSettings.sensorSummary()).append("\n")
            val location = if (s.locationLatitude != null && s.locationLongitude != null) {
                "${s.locationLatitude}, ${s.locationLongitude}"
            } else {
                "(not set)"
            }
            out.append("Default location: ").append(location).append("\n")
            // Patch 32: GPS consistency — location country ==
            // profile country == timezone country == operator
            // country (research Groups 7 + 10: one persona). The
            // effective location is the stored point, else the
            // profile country's capital; its country is found by
            // capital match. A map-picked point matches no capital:
            // CUSTOM (country unverifiable offline — not a
            // mismatch, not a match). A capital of a DIFFERENT
            // country is a MISMATCH.
            val effLat = VirtualUserSettings.effectiveLocationLatitude()
            val effLon = VirtualUserSettings.effectiveLocationLongitude()
            val locCountry = if (effLat != null && effLon != null) VirtualUserSettings.effectiveLocationCountry() else null
            val tzMatches = if (s.timezoneId != null && s.countryCode != null) VirtualUserSettings.timezoneMatchesCountry(s.timezoneId, s.countryCode) else false
            val gpsVerdict = when {
                s.countryCode == null -> "NO PROFILE COUNTRY (nothing to match)"
                effLat == null || effLon == null -> "NO LOCATION (clone reports real GPS)"
                locCountry == null -> "CUSTOM (map-picked point — country unverifiable offline)"
                locCountry == s.countryCode && tzMatches -> "MATCH"
                else -> "MISMATCH"
            }
            out.append("GPS consistency: location ")
                .append(if (effLat != null && effLon != null) "$effLat, $effLon" else "(none)")
                .append(" (country ").append(locCountry ?: "unknown/custom").append(")")
                .append(" | profile ").append(s.countryCode ?: "(none)")
                .append(" | timezone ").append(s.timezoneId ?: "(none)")
                .append(if (s.timezoneId != null && s.countryCode != null) (if (tzMatches) " (matches country)" else " (DIFFERS from country)") else "")
                .append(" | operator ").append(s.countryCode ?: "(none)")
                .append(" → ").append(gpsVerdict).append("\n")
            // Patch 113: per-app fake-location state. The lines
            // above show only the stored profile point, but what a
            // clone actually gets is decided per app
            // (BLocationManager pattern + stored point, the same
            // state the Fake Location screen edits): CLOSE_MODE
            // no longer means real GPS (Patch 136 step 1:
            // the clone gate is always on; no point = empty)
            // above still shows the profile point, and a stale
            // OWN/GLOBAL point delivers a different point than
            // the one shown. Read-only; built in a temp builder
            // so a read failure leaves the old display intact
            // (plus the unavailable note) instead of half a list.
            try {
                val perApp = StringBuilder()
                val installedApps = BlackBoxCore.get().getInstalledApplications(0, userId)
                if (installedApps.isEmpty()) {
                    perApp.append("Per-app fake location: (no clone apps installed for this user)\n")
                } else {
                    var ownCount = 0
                    var globalCount = 0
                    var offCount = 0
                    var otherCount = 0
                    val detail = StringBuilder()
                    for (app in installedApps) {
                        val pkg = app.packageName
                        val pattern = BLocationManager.get().getPattern(userId, pkg)
                        if (pattern == BLocationManager.CLOSE_MODE) {
                            offCount++
                            detail.append("WARNING per-app fake location OFF for ").append(pkg)
                                .append(" (CLOSE_MODE) -> gate still ON (Patch136 step1): profile/fake point if resolved, otherwise empty; never REAL GPS/cell\n")
                        } else if (pattern == BLocationManager.OWN_MODE) {
                            ownCount++
                            val own = BLocationManager.get().getLocation(userId, pkg)
                            detail.append("Per-app fake location: ").append(pkg).append(" OWN_MODE")
                            if (own == null) {
                                detail.append(" but no point stored -> no fake location delivered (last-known null, no updates; real GPS is not used while fake location is on)\n")
                            } else {
                                detail.append(" point ").append(own.latitude)
                                    .append(", ").append(own.longitude)
                                if (effLat != null && effLon != null) {
                                    if (own.latitude != effLat || own.longitude != effLon) {
                                        detail.append(" (DIFFERS from profile point ")
                                            .append(effLat).append(", ").append(effLon)
                                            .append(" above — this per-app point is what the clone gets)")
                                    } else {
                                        detail.append(" (matches profile point above)")
                                    }
                                } else {
                                    detail.append(" (profile has no point — this per-app point is what the clone gets)")
                                }
                                detail.append("\n")
                            }
                        } else if (pattern == BLocationManager.GLOBAL_MODE) {
                            globalCount++
                            val global = BLocationManager.get().getGlobalLocation()
                            detail.append("Per-app fake location: ").append(pkg).append(" GLOBAL_MODE")
                            if (global == null) {
                                detail.append(" but no global point stored -> no fake location delivered (last-known null, no updates; real GPS is not used while fake location is on)\n")
                            } else {
                                detail.append(" global point ").append(global.latitude)
                                    .append(", ").append(global.longitude)
                                if (effLat != null && effLon != null) {
                                    if (global.latitude != effLat || global.longitude != effLon) {
                                        detail.append(" (DIFFERS from profile point ")
                                            .append(effLat).append(", ").append(effLon)
                                            .append(" above — this global point is what the clone gets)")
                                    } else {
                                        detail.append(" (matches profile point above)")
                                    }
                                } else {
                                    detail.append(" (profile has no point — this global point is what the clone gets)")
                                }
                                detail.append("\n")
                            }
                        } else {
                            otherCount++
                            detail.append("Per-app fake location: ").append(pkg)
                                .append(" unknown pattern ").append(pattern)
                                .append(" -> fake location counts as ON but no point is delivered (last-known null, no updates)\n")
                        }
                    }
                    perApp.append("Per-app fake location: ").append(installedApps.size)
                        .append(" clone app(s): ").append(ownCount).append(" OWN, ")
                        .append(globalCount).append(" GLOBAL, ").append(offCount).append(" OFF")
                    if (otherCount > 0) {
                        perApp.append(", ").append(otherCount).append(" unknown-pattern")
                    }
                    perApp.append("\n").append(detail)
                }
                out.append(perApp)
            } catch (e: Throwable) {
                out.append("Per-app fake location: (unavailable — per-app state could not be read; the profile point above may not be what every clone gets)\n")
            }
            // Patch 28: per-user accounts (accounts-<userId>.conf) — names
            // never shown, only count + types.
            try {
                val userAccounts = BAccountManagerService.get().getAccounts(userId, packageName)
                out.append("Accounts: ").append(userAccounts.size)
                if (userAccounts.isNotEmpty()) {
                    out.append(" — types: ").append(userAccounts.map { it.type }.distinct().sorted().joinToString(", "))
                }
                out.append(" (per-user file accounts-").append(userId).append(".conf)").append("\n")
            } catch (e: Throwable) {
                out.append("Accounts: (unavailable)\n")
            }
            out.append("Fake location: turns ON for this user's apps when a default location is saved (pattern OWN_MODE); since Patch 32 the profile location is also seeded at clone start for apps installed before the profile was set — a per-app OFF choice is never re-enabled\n")
            // Patch 28: per-user install times (stored at install, never "now").
            try {
                val installed = BlackBoxCore.getBPackageManager().getInstalledPackagesAsUser(userId)
                val dateFormat = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US)
                for (pkg in installed) {
                    val pi = try { pkg.packageInfo } catch (e: Throwable) { null }
                    val first = pi?.firstInstallTime ?: 0L
                    val last = pi?.lastUpdateTime ?: 0L
                    out.append("Installed ").append(pkg.packageName).append(": first install ")
                        .append(if (first > 0) dateFormat.format(java.util.Date(first)) else "(not set)")
                        .append(", last update ")
                        .append(if (last > 0) dateFormat.format(java.util.Date(last)) else "(not set)")
                        .append(" (stored per user, never \"now\")").append("\n")
                }
            } catch (e: Throwable) {
                // install-time lines are diagnostics-only; never break the export.
            }
            out.append("\n")
        }
        // Leave the host holder clean: it is diagnostics-only, and a
        // later reader must not mistake the last user's values for
        // the host's own.
        VirtualUserSettings.clear()
        }
        return out.toString()
    }

    /**
     * Patch 33: cross-channel persona-consistency check — every channel
     * against the ONE persona (profile device-table row + profile
     * country), via PersonaConsistency.checkForUser. Same structure as
     * buildIdentityText: loop over users, seed the holder exactly what
     * BlackBoxLoader does per clone process, read through the same
     * effective* getters the hooks use. The holder is seeded with the
     * FULL buildIdentityText block PLUS setImei/setMeid (both blocks
     * seed setAndroidId since Patch 114 item 1):
     * PersonaConsistency uses only no-arg getters, so without those
     * seeds it would read derived values instead of the stored
     * profile values. Proxy credentials are deliberately NOT seeded
     * (same rule as buildIdentityText). No getString() calls in here:
     * the export thread calls this too. Cross-user values are collected
     * inside the loop, before clear() — after clear() the holder no
     * longer holds this user's values.
     */
    private fun buildPersonaCheckText(): String {
        val out = StringBuilder()
        out.append("=== CLONELAB PERSONA CHECK — cross-channel consistency ===\n")
        out.append("Every channel is compared against the ONE persona (profile device-table row + profile country). MATCH proves the channels agree — it does NOT prove a server accepts them. REAL / UNVERIFIED are never passes.\n\n")
        val userIds = try {
            BlackBoxCore.get().getUsers().map { it.id }.sorted()
        } catch (e: Throwable) {
            emptyList()
        }.takeIf { it.isNotEmpty() } ?: listOf(0)
        // Cross-user distinctness: values that must differ per user.
        // Each map holds value -> users that reported it.
        val seenAndroidIds = mutableMapOf<String, MutableList<Int>>()
        val seenLocalIps = mutableMapOf<String, MutableList<Int>>()
        val seenMacs = mutableMapOf<String, MutableList<Int>>()
        val seenWidevine = mutableMapOf<String, MutableList<Int>>()
        // Install times: package name -> userId -> firstInstallTime.
        val installTimes = mutableMapOf<String, MutableMap<Int, Long>>()
        synchronized(VirtualUserSettings::class.java) {
        for (userId in userIds) {
            val s = VirtualProfileStore.getSettings(this, userId)
            // Same seeding block as buildIdentityText (same order, same
            // values — exactly what BlackBoxLoader does per clone
            // process), so the no-arg effective* getters below read
            // this user's values.
            VirtualUserSettings.setCurrentUserId(userId)
            VirtualUserSettings.setHasProfile(s.configured)
            VirtualUserSettings.setCountryCode(s.countryCode)
            VirtualUserSettings.setLocaleTag(s.languageTag)
            VirtualUserSettings.setImsi(s.imsi)
            VirtualUserSettings.setPhoneNumber(s.phoneNumber)
            VirtualUserSettings.setSsid(s.wifiSsid)
            VirtualUserSettings.setLocalIp(s.localIp)
            VirtualUserSettings.setMacAddress(s.wifiMac)
            VirtualUserSettings.setOperatorName(s.operatorName)
            VirtualUserSettings.setScanSsids(VirtualProfileStore.parseScanSsids(s.scanSsids))
            // Patch 24: seed the device-identity overrides so the
            // no-arg effective* getters below read this user's
            // values — exactly what BlackBoxLoader does per clone
            // process. The locale tag is seeded too, so the user
            // agent shows this user's language.
            VirtualUserSettings.setModel(s.model)
            VirtualUserSettings.setBrand(s.brand)
            VirtualUserSettings.setDevice(s.device)
            VirtualUserSettings.setManufacturer(s.manufacturer)
            VirtualUserSettings.setProductName(s.productName)
            VirtualUserSettings.setBuildId(s.buildId)
            VirtualUserSettings.setFingerprint(s.fingerprint)
            VirtualUserSettings.setSerial(s.serial)
            // Patch 32: seed the profile location so the no-arg
            // effectiveLocation* getters below read this user's
            // values — exactly what BlackBoxLoader does per clone
            // process.
            VirtualUserSettings.setLocationLatitude(s.locationLatitude)
            VirtualUserSettings.setLocationLongitude(s.locationLongitude)
            // Patch 33: seed the remaining holder fields BlackBoxLoader
            // also seeds per clone process (UA override, Widevine,
            // proxy host/port/type/country, device name, screen), so
            // the no-arg effective* getters read this user's values.
            // Proxy credentials are deliberately NOT seeded: Diagnostics
            // never needs them, and they must never sit in the host
            // holder.
            VirtualUserSettings.setUserAgent(s.userAgent)
            VirtualUserSettings.setWidevineId(s.widevineId)
            VirtualUserSettings.setSystemId(s.systemId)
            VirtualUserSettings.setProvisioningId(s.provisioningId)
            VirtualUserSettings.setServiceCertificate(s.serviceCertificate)
            VirtualUserSettings.setSecurityLevel(s.securityLevel)
            VirtualUserSettings.setProxyHost(s.proxyHost)
            VirtualUserSettings.setProxyPort(s.proxyPort)
            VirtualUserSettings.setProxyType(s.proxyType)
            VirtualUserSettings.setProxyCountry(s.proxyCountry)
            VirtualUserSettings.setDeviceName(s.deviceName)
            VirtualUserSettings.setScreenWidth(s.screenWidth)
            VirtualUserSettings.setScreenHeight(s.screenHeight)
            VirtualUserSettings.setScreenDensityDpi(s.screenDensityDpi)
            // Patch 33: two more seeds buildIdentityText does not
            // need — it passes these stored values explicitly through
            // two-arg effective* calls, but PersonaConsistency only
            // calls the no-arg getters, so without these the check
            // would compare derived values against derived values.
            // BlackBoxLoader seeds the same values at clone start.
            // (setAndroidId is seeded by both blocks since Patch 114
            // item 1 — the scan/BT derivations read it.)
            VirtualUserSettings.setAndroidId(s.androidId)
            VirtualUserSettings.setImei(s.imei)
            VirtualUserSettings.setMeid(s.meid)
            out.append(PersonaConsistency.checkForUser(userId, s.timezoneId))
            out.append("\n")
            // Cross-user collection — BEFORE clear(): the holder values
            // below are this user's, and only readable until clear().
            seenAndroidIds.getOrPut(VirtualUserSettings.effectiveAndroidId()) { mutableListOf() }.add(userId)
            seenLocalIps.getOrPut(VirtualUserSettings.effectiveLocalIp()) { mutableListOf() }.add(userId)
            seenMacs.getOrPut(VirtualUserSettings.effectiveMacAddress()) { mutableListOf() }.add(userId)
            seenWidevine.getOrPut(VirtualUserSettings.effectiveWidevineHex()) { mutableListOf() }.add(userId)
            // Install times per package (same call as buildIdentityText):
            // firstInstallTime must differ per user (host install time
            // + 1h x userId, Patch 28) — identical times across users
            // would mean the per-user install time is not per-user.
            try {
                val installed = BlackBoxCore.getBPackageManager().getInstalledPackagesAsUser(userId)
                for (pkg in installed) {
                    val pi = try { pkg.packageInfo } catch (e: Throwable) { null }
                    val first = pi?.firstInstallTime ?: 0L
                    if (first > 0) {
                        installTimes.getOrPut(pkg.packageName) { mutableMapOf() }[userId] = first
                    }
                }
            } catch (e: Throwable) {
                // Install-time cross-user lines are diagnostics-only;
                // never break the export.
            }
        }
        // Leave the host holder clean: it is diagnostics-only, and a
        // later reader must not mistake the last user's values for
        // the host's own.
        VirtualUserSettings.clear()
        }
        // Cross-user block: any value shared by two users is a MISMATCH
        // — android_id, local IP, MAC and Widevine device ID must all
        // differ per user. Firebase/GAID are recorded clone-side
        // only on first serve / first-seen (see the identity header
        // above; legacy getToken is not recorded at all) and are
        // not cross-compared here; public IP cannot be measured
        // from Diagnostics.
        out.append("--- Cross-user check ---\n")
        val crossChecks = listOf(
            "android_id" to seenAndroidIds,
            "local IP" to seenLocalIps,
            "MAC" to seenMacs,
            "Widevine device ID" to seenWidevine
        )
        for ((label, seen) in crossChecks) {
            val shared = seen.filter { it.value.size > 1 }
            if (shared.isEmpty()) {
                out.append("Cross-user ").append(label).append(": differs per user (")
                    .append(userIds.size).append(" users)\n")
            } else {
                for ((value, users) in shared) {
                    out.append("Cross-user ").append(label).append(": MISMATCH — ")
                        .append(value).append(" shared by users ")
                        .append(users.joinToString(", ")).append("\n")
                }
            }
        }
        val sharedInstalls = installTimes.filter { it.value.values.toSet().size < it.value.size }
        if (sharedInstalls.isEmpty()) {
            out.append("Cross-user install time: firstInstallTime differs per user (")
                .append(installTimes.size).append(" packages checked)\n")
        } else {
            for ((pkgName, perUser) in sharedInstalls) {
                out.append("Cross-user install time: MISMATCH — ").append(pkgName)
                    .append(" firstInstallTime identical across users ")
                    .append(perUser.keys.sorted().joinToString(", ")).append("\n")
            }
        }
        return out.toString()
    }

    private fun clearLogs() {
        if (viewMode == 1) {
            // The system log comes from the phone's log buffer and cannot
            // be cleared from here; clearing it would also erase the
            // crash lines it exists to show.
            Toast.makeText(this, R.string.diagnostics_system_log_readonly, Toast.LENGTH_LONG).show()
            return
        }
        if (viewMode == 2) {
            Toast.makeText(this, R.string.diagnostics_identity_readonly, Toast.LENGTH_LONG).show()
            return
        }
        if (viewMode == 3) {
            // The hook audit is a plain log file like the App log, so it
            // can be cleared the same way.
            File(File(filesDir, "diagnostics"), "hook-audit.log").delete()
            refreshLogs()
            return
        }
        if (viewMode == 4) {
            // Patch 33: the persona check is computed from the user
            // profile on demand, not a log file — there is nothing to
            // clear, and falling through would delete the App log.
            Toast.makeText(this, R.string.diagnostics_persona_check_readonly, Toast.LENGTH_LONG).show()
            return
        }
        if (viewMode == 5) {
            // Patch 39: the health files are plain files like the
            // hook audit, one per user — delete them all so the next
            // clone start writes fresh ones.
            val dir = File(filesDir, "diagnostics")
            val files = try {
                dir.listFiles()
            } catch (e: Exception) {
                null
            }
            if (files != null) {
                for (file in files) {
                    if (file.name.startsWith(HookHealth.FILE_PREFIX) && file.name.endsWith(HookHealth.FILE_SUFFIX)) {
                        file.delete()
                    }
                    // Patch 54: the fake-check files are per-user plain
                    // files like the health files — delete them too, so
                    // the next clone start writes fresh ones.
                    if (file.name.startsWith(ProfileFakeCheck.FILE_PREFIX) && file.name.endsWith(ProfileFakeCheck.FILE_SUFFIX)) {
                        file.delete()
                    }
                }
            }
            refreshLogs()
            return
        }
        if (viewMode == 6) {
            // Patch 46: the live trace is a plain log file like the
            // hook audit — delete the file only, never the flag, so
            // tracing keeps running when it is ON.
            File(File(filesDir, "diagnostics"), "live-trace.log").delete()
            refreshLogs()
            return
        }
        AppLogger.clear(this@LogsActivity)
        refreshLogs()
    }

    /**
     * Patch 117, extended Patch 118: read
     * filesDir/diagnostics/patch117-anr.log (+ .1 rotation, oldest
     * first). File name kept from Patch 117 for continuity. Written
     * by the clone-side watchdog only while Diagnostics is ON (flag
     * file synced from the Settings toggle); absent file says so
     * plainly instead of looking like a dead watchdog. No
     * getString(): export thread.
     */
    private fun buildPatch117Text(): String {
        val out = StringBuilder()
        out.append("Clone main-thread heartbeat watchdog (Patch 117, all-thread dumps since Patch 118; log file name patch117-anr.log kept). Stall over 2 s and 4 s dumps ALL Java threads, main first, then CANDIDATE threads (BLOCKED, or background_downloader/MethodChannel/Flutter/WorkManager/Room/SQLite frames); header waitKind + channelHint classify the main wait (heuristic, not proof of lock owner; MethodChannel method name is not captured). mainTopSameAsFirstDump=1 at 4 s = same top frame as 2 s (blocked, not CPU-busy). Full episodes are rate-limited (1 per 60 s, 20 per process); rateLimited=1 episodes are main-only. Recovery line gives total stall. COLD lines are cold-start stage timestamps (deltaFromFirstMs). SAMPLE/STALL-SAMPLE lines are own-process PSS/heap/threads/CPU ticks. Written directly by the clone process, so the tee pause during clone foreground does not lose it. Stacks contain class/method/line and thread names only, no arguments or message data.\n")
        val dir = File(filesDir, "diagnostics")
        var any = false
        for (name in listOf("patch117-anr.log.1", "patch117-anr.log")) {
            try {
                val f = File(dir, name)
                if (f.exists()) {
                    val text = f.readText(Charsets.UTF_8)
                    if (text.isNotBlank()) {
                        out.append(text)
                        if (!text.endsWith("\n")) out.append("\n")
                        any = true
                    }
                }
            } catch (e: Exception) {
                out.append("(patch117 file could not be read: ")
                        .append(e.message ?: "?").append(")\n")
            }
        }
        if (!any) {
            out.append("No Patch117/Patch118 watchdog record yet — turn Diagnostics ON in Settings, open a cloned app, reproduce the freeze, then export again. (Diagnostics OFF disarms the watchdog.)\n")
        }
        return out.toString()
    }

    /**
     * Final-audit (2026-12-31): why did previous host/clone
     * processes die? ApplicationExitInfo (API 30+, read by
     * reflection — compileSdk is 29) distinguishes a Java
     * crash from an external kill (low memory, OEM battery
     * killer, user swipe) which leaves no stack trace.
     */
    private fun buildExitReasonsText(): String {
        val out = StringBuilder()
        try {
            val am = getSystemService(android.content.Context.ACTIVITY_SERVICE)
                as android.app.ActivityManager
            val method = am.javaClass.getMethod(
                "getHistoricalProcessExitReasons",
                String::class.java, Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType)
            val list = method.invoke(am, packageName, 0, 20) as List<*>
            if (list.isEmpty()) {
                out.append("No historical exit records.\n")
            }
            for (info in list) {
                if (info == null) continue
                val cls = info.javaClass
                fun call(name: String): Any? = try {
                    cls.getMethod(name).invoke(info)
                } catch (e: Throwable) { null }
                out.append("process=").append(call("getProcessName"))
                    .append(" pid=").append(call("getPid"))
                    .append(" reason=").append(call("getReason"))
                    .append(" status=").append(call("getStatus"))
                    .append(" importance=").append(call("getImportance"))
                    .append(" pssKb=").append(call("getPss"))
                    .append(" rssKb=").append(call("getRss"))
                    .append(" timestamp=").append(call("getTimestamp"))
                    .append(" description=").append(call("getDescription"))
                    .append("\n")
            }
            out.append("Reason codes: 1=EXIT_SELF 2=SIGNALED 3=LOW_MEMORY ")
                .append("4=CRASH 5=CRASH_NATIVE 6=ANR 7=INITIALIZATION_FAILURE ")
                .append("8=PERMISSION_CHANGE 9=EXCESSIVE_RESOURCE_USAGE ")
                .append("10=USER_REQUESTED 11=USER_STOPPED 12=DEPENDENCY_DIED ")
                .append("13=OTHER 14=FREEZER 15=PACKAGE_STATE_CHANGE ")
                .append("16=PACKAGE_UPDATED\n")
        } catch (e: Throwable) {
            out.append("(exit reasons unavailable: ")
                .append(e.javaClass.simpleName).append(")\n")
        }
        return out.toString()
    }

    private fun exportLogs() {
        // Read on the UI thread: the export thread must not call getString.
        val hookAuditEmpty = getString(R.string.diagnostics_hook_audit_empty)
        val hookAuditHeader = getString(R.string.diagnostics_hook_audit_header)
        Thread {
            val identity = buildIdentityText()
            val persona = buildPersonaCheckText()
            val hookHealth = buildHookHealthText()
            val hookAuditLines = readHookAuditLines()
            val hookAudit = if (hookAuditLines == null) hookAuditEmpty else hookAuditHeader + "\n\n" + hookAuditLines
            val profileFakeCheck = buildProfileFakeCheckText()
            val liveTrace = buildLiveTraceText()
            // Patch 95: 5 s PSS samples of the host processes, only
            // while a clone runs (MemorySampler, diagnostic only).
            val memory = MemorySampler.exportText(this@LogsActivity)
            val exitReasons = buildExitReasonsText()
            // Patch 117/118: clone-side ANR watchdog file (all-thread
            // stall dumps since 118, cold stages, PSS samples) —
            // written directly by the clone process, independent of
            // the logcat tee pause.
            val patch117 = buildPatch117Text()
            // Patch 119: per-profile data inventory (subdir sizes,
            // file counts, WorkDB row counts) — read-only.
            val patch119Inventory = try {
                val userIds = BlackBoxCore.get().getUsers().map { it.id }.sorted()
                    .takeIf { it.isNotEmpty() } ?: listOf(0)
                Patch119AutoClean.inventoryText(userIds)
            } catch (e: Throwable) {
                "(inventory failed: " + (e.message ?: "?") + ")"
            }
            val appLog = AppLogger.exportText(this@LogsActivity)
            // Patch 103 (P103-3b): the :black renderer-state file —
            // read on the export thread, no getString() calls.
            val webviewRendererState = buildWebViewRendererStateText()
            // Patch 99 (d): the continuous logcat diary — the full record from app open, including
            // crashed sessions. This is the section that must contain the crash: the SYSTEM LOGCAT
            // section below is only the ring buffer's recent tail and expires within ~30 s under
            // the Pine storm.
            val logcatDiary = LogcatTee.exportText(this@LogsActivity)
            val systemResult = LogcatReader.read()
            val systemLog = if (systemResult.failed) {
                "Could not read system log: " + (systemResult.error ?: "?")
            } else {
                systemResult.text
            }
            val text = "=== Patch136 diagnostics export ===\n$identity\n=== PERSONA CHECK ===\n$persona\n\n=== HOOK HEALTH ===\n$hookHealth\n=== HOOK AUDIT ===\n$hookAudit\n\n=== PROFILE FAKE CHECK ===\n$profileFakeCheck\n=== LIVE TRACE ===\n$liveTrace\n\n=== MEMORY ===\n$memory\n\n=== PROCESS EXIT REASONS (why previous processes died) ===\n$exitReasons\n=== PATCH118 ANR WATCHDOG (extends PATCH117: all-thread stall dumps, waitKind/candidates, cold stages, PSS samples; file patch117-anr.log) ===\n$patch117\n\n=== WEBVIEW RENDERER STATE ===\n$webviewRendererState\n\n=== PATCH119 DATA INVENTORY / MANUAL CLEAN ===\n$patch119Inventory\n\n=== CLONELAB APP LOG ===\n$appLog\n\n=== LOGCAT DIARY (continuous, from app open — survives crashes) ===\n$logcatDiary\n\n=== SYSTEM LOGCAT (this app's UID only — recent ring-buffer tail) ===\n$systemLog\n"
            runOnUiThread {
                pendingExportText = text
                val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TITLE, "CloneLab-diagnostics.txt")
                }
                startActivityForResult(intent, createDocument)
            }
        }.start()
    }

    @Deprecated("Deprecated in Android API; retained for minSdk compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == createDocument && resultCode == Activity.RESULT_OK) {
            val uri = data?.data ?: return
            try {
                // AuditFix UI-06: null stream or lost pending text (process
                // recreated while picker open; the text is far too large for
                // savedInstanceState) is a failure, never a truncated
                // "success" export missing its sections.
                val text = pendingExportText
                    ?: throw java.io.IOException(
                        "export was interrupted, please export again")
                val stream = contentResolver.openOutputStream(uri)
                    ?: throw java.io.IOException("cannot open the picked file")
                stream.bufferedWriter(Charsets.UTF_8).use {
                    it.write(text)
                }
                Toast.makeText(this, "Logs exported successfully", Toast.LENGTH_LONG).show()
            } catch (e: Exception) {
                AppLogger.failure("LOG_EXPORT", "Could not export diagnostic log", e)
                Toast.makeText(this, "Log export failed: ${e.message}", Toast.LENGTH_LONG).show()
            } finally {
                pendingExportText = null
            }
        }
    }
}
