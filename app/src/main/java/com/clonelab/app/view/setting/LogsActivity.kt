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
import com.clonelab.app.util.AppLogger
import com.clonelab.app.util.LogcatReader

class LogsActivity : AppCompatActivity() {
    private lateinit var logText: TextView
    private lateinit var appLogButton: Button
    private lateinit var systemLogButton: Button
    private val createDocument = 4107

    private var showSystemLog = false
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
                showSystemLog = false
                updateViewButtons()
                refreshLogs()
            }
        }
        systemLogButton = Button(this).apply {
            text = getString(R.string.diagnostics_system_log)
            setOnClickListener {
                showSystemLog = true
                updateViewButtons()
                refreshLogs()
            }
        }
        viewSwitch.addView(appLogButton, LinearLayout.LayoutParams(0, -2, 1f))
        viewSwitch.addView(systemLogButton, LinearLayout.LayoutParams(0, -2, 1f))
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
        appLogButton.isEnabled = showSystemLog
        systemLogButton.isEnabled = !showSystemLog
    }

    private fun refreshLogs() {
        if (!showSystemLog) {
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
                if (showSystemLog) logText.text = text
            }
        }.start()
    }

    private fun clearLogs() {
        if (showSystemLog) {
            // The system log comes from the phone's log buffer and cannot
            // be cleared from here; clearing it would also erase the
            // crash lines it exists to show.
            Toast.makeText(this, R.string.diagnostics_system_log_readonly, Toast.LENGTH_LONG).show()
            return
        }
        AppLogger.clear(this@LogsActivity)
        refreshLogs()
    }

    private fun exportLogs() {
        Thread {
            val appLog = AppLogger.exportText(this@LogsActivity)
            val systemResult = LogcatReader.read()
            val systemLog = if (systemResult.failed) {
                "Could not read system log: " + (systemResult.error ?: "?")
            } else {
                systemResult.text
            }
            val text = "=== CLONELAB APP LOG ===\n$appLog\n\n=== SYSTEM LOGCAT (this app's UID only) ===\n$systemLog\n"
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
