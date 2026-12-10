package org.hermes.bridge

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.ClipData
import android.content.ClipboardManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Button
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var monitoringButton: Button
    private lateinit var metadata: TextView
    private lateinit var captured: TextView
    private lateinit var nodeReport: TextView
    private lateinit var eventHistory: TextView
    private lateinit var eventSummary: TextView
    private val handler = Handler(Looper.getMainLooper())
    private val refresh = object : Runnable {
        override fun run() {
            refreshDiagnostics()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 28, 28, 28)
        }
        val title = TextView(this).apply {
            text = "HERMES Bridge 0.5.12"
            textSize = 22f
        }
        status = TextView(this).apply { textSize = 16f; setPadding(0, 18, 0, 12) }
        val explain = TextView(this).apply {
            text = "HERMES reads visible ChatGPT text. It accepts only the explicit local DEVICE_TIME action, checks that the composer is empty, and returns the result to this same conversation. While ChatGPT is generating, HERMES waits before processing action markers, switching chats, or sending. A promotional Astra/Pro banner is ignored and is never treated as a context-limit signal or send control. When ChatGPT reaches its context limit, HERMES selects the exact Continue in a new chat action, waits for the new conversation, restores the saved result there, and then submits it. Missing or disabled Send controls are retried conservatively while the exact generated draft remains unchanged; uncertain sends are never blindly repeated. It does not run shell commands, access files, or perform network actions. Pause stops monitoring."
            textSize = 14f
            setPadding(0, 0, 0, 12)
        }
        val settings = Button(this).apply {
            text = "Open Accessibility Settings"
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        }
        monitoringButton = Button(this).apply {
            setOnClickListener { toggleMonitoring() }
        }
        val copy = Button(this).apply {
            text = "Copy all diagnostic logs"
            setOnClickListener { copyAllLogs() }
        }
        val clear = Button(this).apply {
            text = "Clear diagnostics…"
            setOnClickListener {
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("Clear diagnostic history?")
                    .setMessage("This permanently clears the saved action history, event history, captured text, and counters. Copy the logs first if you need them.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Clear") { _, _ ->
                        val paused = isMonitoringPaused()
                        getSharedPreferences(ChatGptAccessibilityService.PREFS_NAME, MODE_PRIVATE)
                            .edit().clear()
                            .putBoolean(ChatGptAccessibilityService.KEY_MONITORING_PAUSED, paused)
                            .apply()
                        metadata.text = "No diagnostic event captured yet."
                        captured.text = "No ChatGPT text captured yet."
                        nodeReport.text = "No node details captured yet."
                        eventHistory.text = "No accessibility events recorded yet."
                        eventSummary.text = "Counters reset."
                        refreshDiagnostics()
                    }
                    .show()
            }
        }

        val buttonGrid = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, 12)
        }
        fun addButtonRow(first: Button, second: Button) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            val firstParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            firstParams.setMargins(0, 4, 6, 4)
            val secondParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            secondParams.setMargins(6, 4, 0, 4)
            row.addView(first, firstParams)
            row.addView(second, secondParams)
            buttonGrid.addView(row, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }
        addButtonRow(monitoringButton, settings)
        addButtonRow(copy, clear)

        val metaTitle = sectionTitle("Latest capture diagnostics")
        metadata = bodyText()
        val textTitle = sectionTitle("Extracted visible text")
        captured = bodyText()
        val nodesTitle = sectionTitle("Accessibility node details")
        nodeReport = bodyText()
        eventSummary = bodyText()
        eventHistory = bodyText()

        layout.addView(title)
        layout.addView(status)
        layout.addView(explain)
        layout.addView(buttonGrid)
        layout.addView(sectionTitle("Background and event summary"))
        layout.addView(eventSummary)
        layout.addView(metaTitle)
        layout.addView(metadata)
        layout.addView(textTitle)
        layout.addView(captured)
        layout.addView(nodesTitle)
        layout.addView(nodeReport)
        layout.addView(sectionTitle("Recent accessibility event history (last 40)"))
        layout.addView(eventHistory)

        setContentView(ScrollView(this).apply { addView(layout) })
        refreshDiagnostics()
    }

    private fun isMonitoringPaused(): Boolean =
        getSharedPreferences(ChatGptAccessibilityService.PREFS_NAME, MODE_PRIVATE)
            .getBoolean(ChatGptAccessibilityService.KEY_MONITORING_PAUSED, false)

    private fun toggleMonitoring() {
        val paused = !isMonitoringPaused()
        getSharedPreferences(ChatGptAccessibilityService.PREFS_NAME, MODE_PRIVATE)
            .edit()
            .putBoolean(ChatGptAccessibilityService.KEY_MONITORING_PAUSED, paused)
            .apply()
        refreshDiagnostics()
        Toast.makeText(
            this,
            if (paused) "HERMES monitoring paused" else "HERMES monitoring resumed",
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun refreshDiagnostics() {
        val prefs = getSharedPreferences(ChatGptAccessibilityService.PREFS_NAME, MODE_PRIVATE)
        val enabled = ChatGptAccessibilityService.isEnabled(this)
        val paused = prefs.getBoolean(ChatGptAccessibilityService.KEY_MONITORING_PAUSED, false)
        status.text = "Accessibility service: " +
            (if (enabled) "ENABLED in Android settings" else "OFF") +
            " | Monitoring: " + (if (paused) "PAUSED" else "RUNNING") +
            if (!enabled) "\nEnable the service in Android settings to receive events." else ""
        monitoringButton.text = if (paused) "Resume monitoring" else "Pause monitoring"

        metadata.text = prefs.getString("latest_meta", "No diagnostic event captured yet.")
        captured.text = prefs.getString("latest_text", "No ChatGPT text captured yet.")
        nodeReport.text = prefs.getString("latest_nodes", "No node details captured yet.")
        eventHistory.text = prefs.getString("event_history", "No accessibility events recorded yet.")

        val connected = prefs.getLong("service_connected_time", 0L)
        val lastEvent = prefs.getLong("last_service_event_time", 0L)
        val lastChatGpt = prefs.getLong("last_chatgpt_event_time", 0L)
        val lastOther = prefs.getLong("last_other_event_time", 0L)
        eventSummary.text = buildString {
            appendLine("Service enabled in Android settings: ").append(if (enabled) "YES" else "NO")
            appendLine("Monitoring: ").append(if (paused) "PAUSED (events are not processed)" else "RUNNING")
            appendLine("Last service connection: ").append(formatTime(connected))
            appendLine("Last accessibility callback processed: ").append(formatTime(lastEvent))
            appendLine("Last ChatGPT event: ").append(formatTime(lastChatGpt))
            appendLine("Last non-ChatGPT event: ").append(formatTime(lastOther))
            appendLine("ChatGPT events: ").append(prefs.getInt("chatgpt_event_count", 0))
            appendLine("Other-app events: ").append(prefs.getInt("other_event_count", 0))
            appendLine("Unique text captures: ").append(prefs.getInt("capture_count", 0))
            appendLine("Duplicate text captures skipped: ").append(prefs.getInt("duplicate_capture_count", 0))
            appendLine("ChatGPT events with no active root: ").append(prefs.getInt("no_active_root_count", 0))
            append("ChatGPT events rejected because root was another package: ")
                .append(prefs.getInt("rejected_root_count", 0))
        }
    }

    private fun formatTime(time: Long): String =
        if (time <= 0L) "Not recorded"
        else SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date(time))

    private fun copyAllLogs() {
        val prefs = getSharedPreferences(ChatGptAccessibilityService.PREFS_NAME, MODE_PRIVATE)
        val log = buildString {
            appendLine("HERMES Bridge 0.5.12")
            appendLine()
            appendLine("=== Background and event summary ===")
            appendLine(eventSummary.text)
            appendLine()
            appendLine("=== Latest capture diagnostics ===")
            appendLine(metadata.text)
            appendLine()
            appendLine("=== Extracted visible text ===")
            appendLine(captured.text)
            appendLine()
            appendLine("=== Accessibility node details ===")
            appendLine(nodeReport.text)
            appendLine()
            appendLine("=== Persistent HERMES action history (last 20) ===")
            appendLine(prefs.getString("action_history", "No HERMES action attempts recorded."))
            appendLine()
            appendLine("=== Recent accessibility event history (last 40) ===")
            appendLine(eventHistory.text)
            appendLine()
            appendLine("=== Monitoring state ===")
            appendLine("Paused: " + isMonitoringPaused())
            appendLine("Service enabled in Android settings: " + ChatGptAccessibilityService.isEnabled(this@MainActivity))
        }
        val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("HERMES diagnostic logs", log))
        Toast.makeText(this, "All diagnostic logs copied. Paste them into ChatGPT.", Toast.LENGTH_LONG).show()
    }

    private fun sectionTitle(value: String) = TextView(this).apply {
        text = value
        textSize = 17f
        setPadding(0, 20, 0, 8)
    }

    private fun bodyText() = TextView(this).apply {
        textSize = 13f
        setTextIsSelectable(true)
    }

    override fun onResume() {
        super.onResume()
        handler.removeCallbacks(refresh)
        handler.post(refresh)
    }

    override fun onPause() {
        handler.removeCallbacks(refresh)
        super.onPause()
    }
}
