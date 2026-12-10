package org.hermes.bridge

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.util.ArrayDeque

class ChatGptAccessibilityService : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.packageName?.toString() != CHATGPT_PACKAGE) return
        val root = rootInActiveWindow ?: return
        val output = StringBuilder()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        while (queue.isNotEmpty() && visited < MAX_NODES) {
            val node = queue.removeFirst()
            visited++
            val text = node.text?.toString()?.trim().orEmpty()
            val description = node.contentDescription?.toString()?.trim().orEmpty()
            if (text.isNotEmpty()) appendUnique(output, text)
            if (description.isNotEmpty()) appendUnique(output, description)
            for (i in 0 until node.childCount) {
                val child = node.getChild(i)
                if (child != null) queue.add(child)
            }
        }
        val captured = output.toString().take(MAX_CHARS)
        if (captured.isNotBlank()) {
            getSharedPreferences("diagnostic", MODE_PRIVATE)
                .edit().putString("latest_text", captured).apply()
        }
    }

    override fun onInterrupt() = Unit

    companion object {
        private const val CHATGPT_PACKAGE = "com.openai.chatgpt"
        private const val MAX_NODES = 600
        private const val MAX_CHARS = 16000

        private fun appendUnique(output: StringBuilder, value: String) {
            if (output.contains(value)) return
            if (output.isNotEmpty()) output.append('\n')
            output.append(value)
        }

        fun isEnabled(context: Context): Boolean {
            val expected = ComponentName(context, ChatGptAccessibilityService::class.java)
            val enabled = Settings.Secure.getString(
                context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            return enabled.split(':').any { it.equals(expected.flattenToString(), ignoreCase = true) }
        }
    }
}
