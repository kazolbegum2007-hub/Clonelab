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
import com.clonelab.app.data.profile.VirtualProfileStore
import com.clonelab.app.util.AppLogger
import com.clonelab.app.util.LogcatReader
import java.io.File
import top.niunaijun.blackbox.BlackBoxCore
import top.niunaijun.blackbox.app.VirtualUserSettings

class LogsActivity : AppCompatActivity() {
    private lateinit var logText: TextView
    private lateinit var appLogButton: Button
    private lateinit var systemLogButton: Button
    private lateinit var identityButton: Button
    private lateinit var hookAuditButton: Button
    private val createDocument = 4107

    companion object {
        // Same line cap as the system log view (LogcatReader.MAX_LINES).
        private const val HOOK_AUDIT_MAX_LINES = 500
    }

    // 0 = App log, 1 = System logcat, 2 = Identity (what clones see), 3 = Hook audit.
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
        viewSwitch.addView(appLogButton, LinearLayout.LayoutParams(0, -2, 1f))
        viewSwitch.addView(systemLogButton, LinearLayout.LayoutParams(0, -2, 1f))
        viewSwitch.addView(identityButton, LinearLayout.LayoutParams(0, -2, 1f))
        viewSwitch.addView(hookAuditButton, LinearLayout.LayoutParams(0, -2, 1f))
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
    }

    private fun refreshLogs() {
        if (viewMode == 2) {
            logText.text = buildIdentityText()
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
     * Hook-audit lines, newest first, capped at the same 500 lines the
     * system log view keeps. The file lives next to the App log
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
        out.append("Device model (real, NOT faked): ")
            .append(android.os.Build.MODEL).append(" / ").append(android.os.Build.BRAND).append("\n")
        out.append("Also NOT faked: public IP, camera/mic/sensors, native model/CPU reads (model-level only — every phone of this model reports the same).\n\n")
        val userIds = try {
            BlackBoxCore.get().getUsers().map { it.id }.sorted()
        } catch (e: Throwable) {
            emptyList()
        }.takeIf { it.isNotEmpty() } ?: listOf(0)
        for (userId in userIds) {
            val s = VirtualProfileStore.getSettings(this, userId)
            out.append("--- User ").append(userId)
            if (!s.configured) out.append(" (profile not set up yet)")
            out.append(" ---\n")
            out.append("Language: ").append(s.languageTag ?: "system default").append("\n")
            out.append("Timezone: ").append(s.timezoneId ?: "system default").append("\n")
            out.append("Country: ").append(s.countryCode ?: if (s.configured) "(none — clones report no country)" else "system default (no profile — real country)").append("\n")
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
            out.append("Phone number: ").append(s.phoneNumber ?: "(none)").append("\n")
            out.append("Wi-Fi SSID: ").append(s.wifiSsid ?: "BlackBox_Wifi").append("\n")
            val operator = VirtualUserSettings.effectiveOperatorCode(s.countryCode, s.imsi, s.configured)
            out.append("Operator (MCC+MNC): ").append(when (operator) {
                null -> "REAL operator (no profile)"
                "" -> "(none — no SIM)"
                else -> operator
            }).append("\n")
            out.append("SIM serial: ").append(VirtualUserSettings.effectiveSimSerial(userId, s.imsi, s.countryCode)).append("\n")
            out.append("Widevine device ID: ").append(VirtualUserSettings.effectiveWidevineHex(userId, s.widevineId))
            out.append(if (s.widevineId != null) " (from profile)" else " (auto per-user, never the real one)").append("\n")
            out.append("Device name: ").append(VirtualUserSettings.effectiveDeviceName(s.deviceName)).append("\n")
            val screen = if (s.screenWidth != null && s.screenHeight != null && s.screenDensityDpi != null) {
                "${s.screenWidth} x ${s.screenHeight} @ ${s.screenDensityDpi} dpi"
            } else {
                "system default (real screen)"
            }
            out.append("Screen: ").append(screen).append("\n")
            out.append("Wi-Fi scan results: (none — empty)\n")
            out.append("Saved Wi-Fi networks: (none — empty)\n")
            out.append("Subscriptions: (none)\n")
            out.append("Bluetooth bonded devices: (none)\n")
            out.append("Bluetooth address: 02:00:00:00:00:00\n")
            out.append("Local IP: ").append(VirtualUserSettings.effectiveLocalIp(userId, s.localIp))
            out.append(if (s.localIp != null) " (from profile)" else " (auto per-user)").append("\n")
            out.append("/sys wlan MAC: ").append(VirtualUserSettings.effectiveMacAddress(userId, s.wifiMac)).append("\n")
            val proxy = if (s.proxyHost != null) "${s.proxyHost}:${s.proxyPort ?: 8080}" else "(none)"
            out.append("Proxy: ").append(proxy).append("\n")
            val location = if (s.locationLatitude != null && s.locationLongitude != null) {
                "${s.locationLatitude}, ${s.locationLongitude}"
            } else {
                "(not set)"
            }
            out.append("Default location: ").append(location).append("\n")
            out.append("Fake location: turns ON for this user's apps when a default location is saved (pattern OWN_MODE)\n\n")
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
        AppLogger.clear(this@LogsActivity)
        refreshLogs()
    }

    private fun exportLogs() {
        // Read on the UI thread: the export thread must not call getString.
        val hookAuditEmpty = getString(R.string.diagnostics_hook_audit_empty)
        val hookAuditHeader = getString(R.string.diagnostics_hook_audit_header)
        Thread {
            val identity = buildIdentityText()
            val hookAuditLines = readHookAuditLines()
            val hookAudit = if (hookAuditLines == null) hookAuditEmpty else hookAuditHeader + "\n\n" + hookAuditLines
            val appLog = AppLogger.exportText(this@LogsActivity)
            val systemResult = LogcatReader.read()
            val systemLog = if (systemResult.failed) {
                "Could not read system log: " + (systemResult.error ?: "?")
            } else {
                systemResult.text
            }
            val text = "$identity\n=== HOOK AUDIT ===\n$hookAudit\n\n=== CLONELAB APP LOG ===\n$appLog\n\n=== SYSTEM LOGCAT (this app's UID only) ===\n$systemLog\n"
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
                contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use {
                    it.write(pendingExportText ?: AppLogger.exportText(this))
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
