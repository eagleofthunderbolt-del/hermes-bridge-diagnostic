package org.hermes.bridge

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.view.ContextThemeWrapper
import android.content.ClipData
import android.content.ClipboardManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Button
import android.widget.ImageView
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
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
    private lateinit var nightModeButton: Button
    private lateinit var heartbeatButton: Button
    private lateinit var rootLayout: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(20), dp(18), dp(28))
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(18))
        }
        val logo = ImageView(this).apply {
            setImageResource(R.drawable.odin_app_icon)
            contentDescription = "ODIN logo"
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        header.addView(logo, LinearLayout.LayoutParams(dp(62), dp(62)).apply {
            setMargins(0, 0, dp(14), 0)
        })
        val brandText = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        brandText.addView(TextView(this).apply {
            text = "ODIN"
            textSize = 27f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            letterSpacing = 0.12f
        })
        brandText.addView(TextView(this).apply {
            text = "DEVICE BRIDGE  •  " + installedOdinVersionLabel(this@MainActivity)
            textSize = 11f
            letterSpacing = 0.06f
        })
        header.addView(brandText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        status = TextView(this).apply {
            textSize = 14f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }
        val explain = TextView(this).apply {
            text = "Odin is a permissioned bridge for explicit ChatGPT actions. It stores operational diagnostics, not ordinary conversation text. Only allowlisted actions are processed, and results are protected against draft loss and uncertain duplicate sends.\n\nChatGPT error alerts are optional and require Notification Access below. Odin checks only explicit error phrases in ChatGPT notifications; silent hangs and missing notifications cannot be detected. Heartbeat is OFF by default. Network access is limited to explicit update checks."
            textSize = 13f
            setLineSpacing(dp(3).toFloat(), 1f)
            setPadding(dp(3), dp(8), dp(3), dp(14))
        }
        val refreshButton = Button(this).apply {
            text = "Refresh diagnostics"
            setOnClickListener { refreshDiagnostics(); Toast.makeText(this@MainActivity, "Diagnostics refreshed", Toast.LENGTH_SHORT).show() }
        }
        val settings = Button(this).apply {
            text = "Accessibility settings"
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        }
        val notificationSettings = Button(this).apply {
            text = "Notification access"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            }
        }
        val updateButton = Button(this).apply {
            text = "Update Odin"
            setOnClickListener { clickedView ->
                clickedView.isEnabled = false
                (clickedView as Button).text = "Checking releases..."
                UpdateManager.checkForUpdate(this@MainActivity) { result ->
                    runOnUiThread {
                        clickedView.isEnabled = true
                        (clickedView as Button).text = "Update Odin"
                        Toast.makeText(this@MainActivity, result.message, Toast.LENGTH_LONG).show()
                        if (result.updateReady) {
                            val installMessage = UpdateManager.installDownloadedUpdate(this@MainActivity)
                            Toast.makeText(this@MainActivity, installMessage, Toast.LENGTH_LONG).show()
                        }
                        refreshDiagnostics()
                    }
                }
            }
        }
        nightModeButton = Button(this).apply {
            setOnClickListener {
                val prefs = getSharedPreferences(ChatGptAccessibilityService.PREFS_NAME, MODE_PRIVATE)
                val dark = !prefs.getBoolean("ui_dark_mode", false)
                prefs.edit().putBoolean("ui_dark_mode", dark).apply()
                applyUiTheme()
            }
        }
        monitoringButton = Button(this).apply {
            setOnClickListener { toggleMonitoring() }
        }
        heartbeatButton = Button(this).apply {
            setOnClickListener {
                val prefs = getSharedPreferences(ChatGptAccessibilityService.PREFS_NAME, MODE_PRIVATE)
                val enabled = !prefs.getBoolean("heartbeat_enabled", false)
                prefs.edit().putBoolean("heartbeat_enabled", enabled).apply()
                sendBroadcast(Intent(ChatGptAccessibilityService.ACTION_HEARTBEAT_SETTING_CHANGED).setPackage(packageName))
                refreshDiagnostics()
                Toast.makeText(this@MainActivity,
                    if (enabled) "Heartbeat enabled" else "Heartbeat disabled",
                    Toast.LENGTH_SHORT).show()
            }
        }
        val copy = Button(this).apply {
            text = "Copy all diagnostic logs"
            setOnClickListener { copyAllLogs() }
        }
        val clear = Button(this).apply {
            text = "Clear logs…"
            setOnClickListener {
                AlertDialog.Builder(ContextThemeWrapper(this@MainActivity,
                    if (getSharedPreferences(ChatGptAccessibilityService.PREFS_NAME, MODE_PRIVATE)
                        .getBoolean("ui_dark_mode", false)) android.R.style.Theme_Material_Dialog_Alert
                    else android.R.style.Theme_Material_Light_Dialog_Alert))
                    .setTitle("Clear diagnostic history?")
                    .setMessage("This clears diagnostic logs and counters only. Pending actions, processed-action protection, monitoring state, and operational settings are preserved. Copy logs first if you need a record.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Clear") { _, _ ->
                        val prefs = getSharedPreferences(ChatGptAccessibilityService.PREFS_NAME, MODE_PRIVATE)
                        val diagnosticKeys = arrayOf(
                            "latest_text", "latest_meta", "latest_nodes", "latest_capture_time",
                            "action_history", "event_history", "action_history_records",
                            "event_history_records", "service_connected_time",
                            "last_service_event_time", "last_chatgpt_event_time",
                            "last_other_event_time", "chatgpt_event_count", "other_event_count",
                            "capture_count", "duplicate_capture_count", "no_active_root_count",
                            "rejected_root_count", "chat_health_notification_count",
                            "chat_health_last_notification_time", "chat_health_signal_count",
                            "chat_health_last_signal_time", "chat_health_last_signal_category",
                            "chat_health_alert_attempt_count", "chat_health_last_alert_attempt_time",
                            "chat_health_last_alert_post_outcome", "chat_health_alert_post_accepted_count",
                            "chat_health_alert_cooldown_suppressed_count", "chat_health_alert_post_blocked_count"
                        )
                        val edit = prefs.edit()
                        diagnosticKeys.forEach { edit.remove(it) }
                        edit.apply()
                        metadata.text = "No diagnostic event captured yet."
                        captured.text = "Privacy mode: ordinary conversation text is not collected or stored."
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
        fun addFullWidthButton(button: Button) {
            val row = LinearLayout(this)
            row.addView(button, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, 4, 0, 4) })
            buttonGrid.addView(row)
        }
        addButtonRow(monitoringButton, nightModeButton)
        addButtonRow(settings, notificationSettings)
        addButtonRow(heartbeatButton, updateButton)
        addButtonRow(refreshButton, copy)
        addFullWidthButton(clear)

        val metaTitle = sectionTitle("Latest capture diagnostics")
        metadata = bodyText()
        val textTitle = sectionTitle("Conversation text collection")
        captured = bodyText()
        val nodesTitle = sectionTitle("Accessibility node details")
        nodeReport = bodyText()
        eventSummary = bodyText()
        eventHistory = bodyText()

        rootLayout = layout
        layout.addView(header)
        layout.addView(panel(status))
        layout.addView(explain)
        layout.addView(sectionTitle("CONTROLS"))
        layout.addView(buttonGrid)
        layout.addView(panel(sectionTitle("Background and event summary"), eventSummary))
        layout.addView(panel(metaTitle, metadata))
        layout.addView(panel(textTitle, captured))
        layout.addView(panel(nodesTitle, nodeReport))
        layout.addView(panel(
            sectionTitle("Recent accessibility event history"),
            TextView(this).apply {
                text = "Up to 200 events are retained automatically."
                textSize = 12f
            },
            eventHistory
        ))

        setContentView(ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            addView(layout)
        })
        applyUiTheme()
        refreshDiagnostics()
    }

    private fun applyUiTheme() {
        val dark = getSharedPreferences(ChatGptAccessibilityService.PREFS_NAME, MODE_PRIVATE)
            .getBoolean("ui_dark_mode", false)
        nightModeButton.text = if (dark) "Use light mode" else "Use night mode"
        heartbeatButton.text = if (getSharedPreferences(ChatGptAccessibilityService.PREFS_NAME, MODE_PRIVATE)
            .getBoolean("heartbeat_enabled", false)) "Disable heartbeat" else "Enable heartbeat"
        val systemBarColor = if (dark) android.graphics.Color.rgb(18, 18, 18) else android.graphics.Color.rgb(250, 250, 250)
        window.statusBarColor = systemBarColor
        window.navigationBarColor = systemBarColor
        window.decorView.systemUiVisibility = if (dark) 0 else
            (View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR)
        val background = if (dark) android.graphics.Color.rgb(13, 19, 25) else android.graphics.Color.rgb(244, 246, 248)
        val foreground = if (dark) android.graphics.Color.rgb(240, 244, 247) else android.graphics.Color.rgb(17, 24, 32)
        val panelBackground = if (dark) android.graphics.Color.rgb(25, 34, 43) else android.graphics.Color.WHITE
        val buttonBackground = if (dark) android.graphics.Color.rgb(43, 57, 69) else android.graphics.Color.rgb(224, 231, 236)
        fun style(view: android.view.View) {
            when (view) {
                is Button -> {
                    view.setTextColor(foreground)
                    view.background = android.graphics.drawable.GradientDrawable().apply {
                        setColor(buttonBackground)
                        cornerRadius = dp(12).toFloat()
                    }
                }
                is TextView -> view.setTextColor(foreground)
                is LinearLayout -> if (view.tag == "odin-panel") {
                    view.background = android.graphics.drawable.GradientDrawable().apply {
                        setColor(panelBackground)
                        cornerRadius = dp(18).toFloat()
                    }
                }
            }
            if (view is ViewGroup) for (i in 0 until view.childCount) style(view.getChildAt(i))
        }
        rootLayout.setBackgroundColor(background)
        style(rootLayout)
        (rootLayout.parent as? ScrollView)?.setBackgroundColor(background)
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
            if (paused) "Odin monitoring paused" else "Odin monitoring resumed",
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun refreshDiagnostics() {
        val prefs = getSharedPreferences(ChatGptAccessibilityService.PREFS_NAME, MODE_PRIVATE)
        val enabled = ChatGptAccessibilityService.isEnabled(this)
        val paused = prefs.getBoolean(ChatGptAccessibilityService.KEY_MONITORING_PAUSED, false)
        val notificationAccess = ChatGptNotificationListener.isAccessEnabled(this)
        status.text = "ACCESSIBILITY  " + (if (enabled) "ON" else "OFF") +
            "     •     MONITORING  " + (if (paused) "PAUSED" else "RUNNING") +
            "\nCHATGPT NOTIFICATION ACCESS  " + (if (notificationAccess) "ON" else "OFF") +
            if (!enabled) "\nEnable Accessibility in Android settings to receive actions." else ""
        monitoringButton.text = if (paused) "Resume monitoring" else "Pause monitoring"
        heartbeatButton.text = if (prefs.getBoolean("heartbeat_enabled", false)) "Disable heartbeat" else "Enable heartbeat"
        // Keep the tablet awake while the user leaves Odin's monitoring screen open.
        // Android automatically releases this flag when the activity is no longer visible.
        if (enabled && !paused) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }

        metadata.text = prefs.getString("latest_meta", "No diagnostic event captured yet.")
        captured.text = "Privacy mode: ordinary conversation text is not collected or stored."
        nodeReport.text = "Accessibility node text is not retained."
        eventHistory.text = prefs.getString("event_history", "No accessibility events recorded yet.")

        val connected = prefs.getLong("service_connected_time", 0L)
        val lastEvent = prefs.getLong("last_service_event_time", 0L)
        val lastChatGpt = prefs.getLong("last_chatgpt_event_time", 0L)
        val lastOther = prefs.getLong("last_other_event_time", 0L)
        eventSummary.text = buildString {
            appendLine("Installed app version: ").append(installedOdinVersionLabel(this@MainActivity))
            appendLine("Service enabled in Android settings: ").append(if (enabled) "YES" else "NO")
            appendLine("ChatGPT notification access: ").append(if (notificationAccess) "ENABLED" else "NOT ENABLED")
            appendLine("Last ChatGPT error signal: ").append(formatTime(prefs.getLong("chat_health_last_signal_time", 0L)))
            appendLine("Last local alert: ").append(formatTime(prefs.getLong("chat_health_last_alert_time", 0L)))
            appendLine("Last signal source: ").append(prefs.getString("chat_health_last_source", "none"))
            appendLine("Notification listener last reported state: ")
                .append(if (prefs.getBoolean("chat_health_listener_connected", false)) "CONNECTED" else "NOT CONNECTED")
            appendLine("Last notification listener connection: ")
                .append(formatTime(prefs.getLong("chat_health_listener_last_connected_time", 0L)))
            appendLine("Last notification listener disconnection: ")
                .append(formatTime(prefs.getLong("chat_health_listener_last_disconnected_time", 0L)))
            appendLine("ChatGPT notifications observed: ").append(prefs.getInt("chat_health_notification_count", 0))
            appendLine("Last ChatGPT notification: ").append(formatTime(prefs.getLong("chat_health_last_notification_time", 0L)))
            appendLine("Explicit ChatGPT error signals detected: ").append(prefs.getInt("chat_health_signal_count", 0))
            appendLine("Last signal category: ").append(prefs.getString("chat_health_last_signal_category", "none"))
            appendLine("Alert attempts: ").append(prefs.getInt("chat_health_alert_attempt_count", 0))
            appendLine("Last alert attempt: ").append(formatTime(prefs.getLong("chat_health_last_alert_attempt_time", 0L)))
            appendLine("Last alert post outcome: ").append(prefs.getString("chat_health_last_alert_post_outcome", "NOT_ATTEMPTED"))
            appendLine("Alerts accepted by NotificationManager: ").append(prefs.getInt("chat_health_alert_post_accepted_count", 0))
            appendLine("Alerts suppressed by cooldown: ").append(prefs.getInt("chat_health_alert_cooldown_suppressed_count", 0))
            appendLine("Alert posts blocked by SecurityException: ").append(prefs.getInt("chat_health_alert_post_blocked_count", 0))
            appendLine("Monitoring: ").append(if (paused) "PAUSED (events are not processed)" else "RUNNING")
            appendLine("Keep screen awake: ").append(if (enabled && !paused) "ON while Odin screen is visible" else "OFF")
            appendLine("Last service connection: ").append(formatTime(connected))
            appendLine("Last accessibility callback processed: ").append(formatTime(lastEvent))
            appendLine("Last ChatGPT event: ").append(formatTime(lastChatGpt))
            appendLine("Last non-ChatGPT event: ").append(formatTime(lastOther))
            appendLine("ChatGPT events: ").append(prefs.getInt("chatgpt_event_count", 0))
            appendLine("Other-app events: ").append(prefs.getInt("other_event_count", 0))
            appendLine("Unique text captures: ").append(prefs.getInt("capture_count", 0))
            appendLine("Duplicate text captures skipped: ").append(prefs.getInt("duplicate_capture_count", 0))
            appendLine("Diagnostic storage estimate: ").append(formatBytes(diagnosticStorageBytes(prefs)))
            appendLine("Retention: routine logs 7 days; important failures 30 days; hard budget 1 MB")
            appendLine("Updater status: " + prefs.getString("updater_status", "No update request yet"))
            appendLine("Updater phase: " + prefs.getString("updater_phase", "IDLE"))
            appendLine(UpdateManager.stagedUpdateDiagnostics(this@MainActivity))
            appendLine("Heartbeat: " + if (prefs.getBoolean("heartbeat_enabled", false)) "ENABLED" else "DISABLED")
            val pendingId = prefs.getString("pending_action_id", null)
            appendLine("Pending action ID: " + (pendingId ?: "none"))
            appendLine("Pending action tool: " + (if (pendingId != null) prefs.getString("pending_action_tool", "unknown") else "none"))
            appendLine("Pending action stage: " + (if (pendingId != null) prefs.getString("pending_action_stage", "unknown") else "none"))
            appendLine("Pending action age ms: " + (if (pendingId != null && prefs.getLong("pending_action_detected_time", 0L) > 0L) System.currentTimeMillis() - prefs.getLong("pending_action_detected_time", 0L) else -1L))
            appendLine("Pending action verification state: " + (if (pendingId != null) prefs.getString("pending_action_verification_state", "unset") else "none"))
            appendLine("Pending action submit age ms: " + (if (pendingId != null && prefs.getLong("pending_action_submit_time", 0L) > 0L) System.currentTimeMillis() - prefs.getLong("pending_action_submit_time", 0L) else -1L))
            appendLine("Pending action retry count: " + (if (pendingId != null) prefs.getInt("pending_action_retry_count", 0) else 0))
            appendLine("Pending result saved: " + (pendingId != null && prefs.getString("pending_action_result", null) != null) + " (chars=" + (if (pendingId != null) prefs.getString("pending_action_result", null)?.length ?: 0 else 0) + ")")
            appendLine("ChatGPT events with no active root: ").append(prefs.getInt("no_active_root_count", 0))
            append("ChatGPT events rejected because root was another package: ")
                .append(prefs.getInt("rejected_root_count", 0))
        }
    }

    private fun formatTime(time: Long): String =
        if (time <= 0L) "Not recorded"
        else SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date(time))

    private fun diagnosticStorageBytes(prefs: android.content.SharedPreferences): Long {
        val keys = arrayOf(
            "latest_meta", "action_history", "event_history",
            "action_history_records", "event_history_records"
        )
        return keys.sumOf { key ->
            val value = prefs.all[key] ?: return@sumOf 0L
            key.toByteArray(Charsets.UTF_8).size.toLong() +
                value.toString().toByteArray(Charsets.UTF_8).size.toLong()
        }
    }

    private fun formatBytes(bytes: Long): String =
        String.format(Locale.US, "%.1f KB / 1024 KB", bytes / 1024.0)

    private fun copyAllLogs() {
        val prefs = getSharedPreferences(ChatGptAccessibilityService.PREFS_NAME, MODE_PRIVATE)
        val log = buildString {
            appendLine(installedOdinVersionLabel(this@MainActivity))
            appendLine()
            appendLine("=== Background and event summary ===")
            appendLine(eventSummary.text)
            appendLine()
            appendLine("=== Latest capture diagnostics ===")
            appendLine(metadata.text)
            appendLine()
            appendLine("=== Conversation text collection ===")
            appendLine(captured.text)
            appendLine()
            appendLine("=== Accessibility node details ===")
            appendLine(nodeReport.text)
            appendLine()
            appendLine("=== Persistent Odin action history (last 20) ===")
            appendLine(prefs.getString("action_history", "No Odin action attempts recorded."))
            appendLine()
            appendLine("=== Recent accessibility event history (last 40) ===")
            appendLine(eventHistory.text)
            appendLine()
            appendLine("=== Monitoring state ===")
            appendLine("Paused: " + isMonitoringPaused())
            appendLine("Service enabled in Android settings: " + ChatGptAccessibilityService.isEnabled(this@MainActivity))
        }
        val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Odin diagnostic logs", log))
        Toast.makeText(this, "All Odin diagnostic logs copied. Paste them into ChatGPT.", Toast.LENGTH_LONG).show()
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private fun panel(vararg children: View) = LinearLayout(this).apply {
        tag = "odin-panel"
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(8), dp(16), dp(16))
        children.forEach { addView(it) }
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(0, dp(7), 0, dp(7)) }
    }

    private fun sectionTitle(value: String) = TextView(this).apply {
        text = value
        textSize = 15f
        setTypeface(typeface, android.graphics.Typeface.BOLD)
        setPadding(0, dp(12), 0, dp(8))
    }

    private fun bodyText() = TextView(this).apply {
        textSize = 13f
        setLineSpacing(dp(3).toFloat(), 1f)
        setTextIsSelectable(true)
    }

    override fun onResume() {
        super.onResume()
        refreshDiagnostics()
        UpdateManager.resumeWaitingInstall(this)?.let { installStatus ->
            Toast.makeText(this, installStatus, Toast.LENGTH_LONG).show()
        }
        status.append("\n" + UpdateManager.recoverAfterUpdate(this))
    }
}
