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
import com.clonelab.app.util.AppLogger

class LogsActivity : AppCompatActivity() {
    private lateinit var logText: TextView
    private val createDocument = 4107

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
            setOnClickListener {
                AppLogger.clear(this@LogsActivity)
                refreshLogs()
            }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(actions)
        logText = TextView(this).apply {
            textSize = 12f
            setTextIsSelectable(true)
            gravity = Gravity.START
            typeface = android.graphics.Typeface.MONOSPACE
            setPadding(8, 12, 8, 12)
        }
        root.addView(ScrollView(this).apply { addView(logText) }, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        refreshLogs()
    }

    private fun refreshLogs() {
        logText.text = AppLogger.read(this)
    }

    private fun exportLogs() {
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "text/plain"
            putExtra(Intent.EXTRA_TITLE, "CloneLab-diagnostics.txt")
        }
        startActivityForResult(intent, createDocument)
    }

    @Deprecated("Deprecated in Android API; retained for minSdk compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == createDocument && resultCode == Activity.RESULT_OK) {
            val uri = data?.data ?: return
            try {
                contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use {
                    it.write(AppLogger.exportText(this))
                }
                Toast.makeText(this, "Logs exported successfully", Toast.LENGTH_LONG).show()
            } catch (e: Exception) {
                AppLogger.failure("LOG_EXPORT", "Could not export diagnostic log", e)
                Toast.makeText(this, "Log export failed: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }
}
