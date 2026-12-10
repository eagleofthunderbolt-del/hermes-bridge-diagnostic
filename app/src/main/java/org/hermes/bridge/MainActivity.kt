package org.hermes.bridge

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var captured: TextView
    private val handler = Handler(Looper.getMainLooper())
    private val refresh = object : Runnable {
        override fun run() {
            val prefs = getSharedPreferences("diagnostic", MODE_PRIVATE)
            status.text = if (ChatGptAccessibilityService.isEnabled(this@MainActivity)) {
                "Accessibility service: ENABLED"
            } else {
                "Accessibility service: OFF"
            }
            captured.text = prefs.getString("latest_text", "No ChatGPT text captured yet.")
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
            text = "HERMES Bridge Diagnostic 0.1.0"
            textSize = 22f
        }
        status = TextView(this).apply { textSize = 16f; setPadding(0, 18, 0, 18) }
        val explain = TextView(this).apply {
            text = "Milestone 1 checks whether Android exposes visible ChatGPT text. This build is READ-ONLY: it cannot click, type, send messages, or execute commands. Captured text stays in this app's local preferences."
            textSize = 14f
        }
        val settings = Button(this).apply {
            text = "Open Accessibility Settings"
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        }
        val clear = Button(this).apply {
            text = "Clear captured text"
            setOnClickListener {
                getSharedPreferences("diagnostic", MODE_PRIVATE).edit().remove("latest_text").apply()
                captured.text = "No ChatGPT text captured yet."
            }
        }
        val capturedTitle = TextView(this).apply {
            text = "Latest visible ChatGPT text:"
            textSize = 17f
            setPadding(0, 20, 0, 8)
        }
        captured = TextView(this).apply {
            textSize = 14f
            setTextIsSelectable(true)
            text = "No ChatGPT text captured yet."
        }
        layout.addView(title)
        layout.addView(status)
        layout.addView(explain)
        layout.addView(settings)
        layout.addView(clear)
        layout.addView(capturedTitle)
        val scroll = ScrollView(this).apply { addView(captured) }
        layout.addView(scroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ))
        setContentView(layout)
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
