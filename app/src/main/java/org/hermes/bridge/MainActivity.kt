package org.hermes.bridge

import android.app.Activity
import android.content.Intent
import android.content.ClipData
import android.content.ClipboardManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var metadata: TextView
    private lateinit var captured: TextView
    private lateinit var nodeReport: TextView
    private lateinit var eventHistory: TextView
    private val handler = Handler(Looper.getMainLooper())
    private val refresh = object : Runnable {
        override fun run() {
            val prefs = getSharedPreferences("diagnostic", MODE_PRIVATE)
            status.text = if (ChatGptAccessibilityService.isEnabled(this@MainActivity)) {
                "Accessibility service: ENABLED in Android settings (live connection is not guaranteed)"
            } else {
                "Accessibility service: OFF"
            }
            metadata.text = prefs.getString("latest_meta", "No diagnostic event captured yet.")
            captured.text = prefs.getString("latest_text", "No ChatGPT text captured yet.")
            nodeReport.text = prefs.getString("latest_nodes", "No node details captured yet.")
            eventHistory.text = prefs.getString("event_history", "No accessibility events recorded yet.")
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
            text = "HERMES Bridge Diagnostic 0.2.2"
            textSize = 22f
        }
        status = TextView(this).apply { textSize = 16f; setPadding(0, 18, 0, 12) }
        val explain = TextView(this).apply {
            text = "READ-ONLY diagnostic. It cannot click, type, send messages, or execute commands. Captures stay in this app's local preferences. Node flags are clues, not guaranteed labels for message text or interface controls."
            textSize = 14f
            setPadding(0, 0, 0, 12)
        }
        val settings = Button(this).apply {
            text = "Open Accessibility Settings"
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        }
        val copy = Button(this).apply {
            text = "Copy all diagnostic logs"
            setOnClickListener {
                val log = buildString {
                    appendLine("HERMES Bridge Diagnostic 0.2.2")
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
            appendLine("=== Recent accessibility event history (last 40) ===")
            appendLine(eventHistory.text)
                }
                val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("HERMES diagnostic logs", log))
                Toast.makeText(this@MainActivity, "All diagnostic logs copied. Paste them into ChatGPT.", Toast.LENGTH_LONG).show()
            }
        }
        val clear = Button(this).apply {
            text = "Clear captured text and diagnostics"
            setOnClickListener {
                getSharedPreferences("diagnostic", MODE_PRIVATE).edit().clear().apply()
                metadata.text = "No diagnostic event captured yet."
                captured.text = "No ChatGPT text captured yet."
                nodeReport.text = "No node details captured yet."
                eventHistory.text = "No accessibility events recorded yet."
            }
        }
        val metaTitle = sectionTitle("Latest capture diagnostics")
        metadata = bodyText()
        val textTitle = sectionTitle("Extracted visible text")
        captured = bodyText()
        val nodesTitle = sectionTitle("Accessibility node details")
        nodeReport = bodyText()
        eventHistory = bodyText()

        layout.addView(title)
        layout.addView(status)
        layout.addView(explain)
        layout.addView(settings)
        layout.addView(copy)
        layout.addView(clear)
        layout.addView(metaTitle)
        layout.addView(metadata)
        layout.addView(textTitle)
        layout.addView(captured)
        layout.addView(nodesTitle)
        layout.addView(nodeReport)
        layout.addView(sectionTitle("Recent accessibility event history (last 40)"))
        layout.addView(eventHistory)

        val scroll = ScrollView(this).apply { addView(layout) }
        setContentView(scroll)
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
        handler.post(refresh)
    }

    override fun onPause() {
        handler.removeCallbacks(refresh)
        super.onPause()
    }
}
