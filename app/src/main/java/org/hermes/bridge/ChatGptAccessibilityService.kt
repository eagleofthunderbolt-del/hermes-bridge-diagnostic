package org.hermes.bridge

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale

class ChatGptAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() {
        super.onServiceConnected()
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        // Pause must freeze every diagnostic write, including lifecycle timestamps.
        if (!prefs.getBoolean(KEY_MONITORING_PAUSED, false)) {
            val now = System.currentTimeMillis()
            prefs.edit().putLong("service_connected_time", now).apply()
            recordEvent(now, "SERVICE_CONNECTED", "", "ACCESSIBILITY_SERVICE_CONNECTED")
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return

        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        // Pausing stops all diagnostic processing and event-history collection.
        if (prefs.getBoolean(KEY_MONITORING_PAUSED, false)) return

        val eventPackage = event.packageName?.toString().orEmpty()
        val eventTime = System.currentTimeMillis()
        if (eventPackage != CHATGPT_PACKAGE) {
            // Read only the active window's package name; never inspect its content.
            val activeRoot = rootInActiveWindow
            val activeRootPackage = activeRoot?.packageName?.toString().orEmpty()
            activeRoot?.recycle()
            incrementCounter("other_event_count")
            recordEvent(
                eventTime,
                eventTypeName(event.eventType),
                eventPackage,
                "IGNORED_NON_CHATGPT_EVENT activeRootPackage=" +
                    (activeRootPackage.ifEmpty { "NONE" })
            )
            return
        }

        incrementCounter("chatgpt_event_count")
        val root = rootInActiveWindow
        if (root == null) {
            recordEvent(eventTime, eventTypeName(event.eventType), eventPackage, "NO_ACTIVE_ROOT")
            return
        }
        val rootPackage = root.packageName?.toString().orEmpty()
        if (rootPackage != CHATGPT_PACKAGE) {
            root.recycle()
            recordEvent(eventTime, eventTypeName(event.eventType), eventPackage, "REJECTED_ROOT_NOT_CHATGPT: " + rootPackage)
            return
        }

        val textOutput = StringBuilder()
        val seenText = HashSet<String>()
        val nodeOutput = StringBuilder()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        var textNodes = 0
        var clickableNodes = 0
        var editableNodes = 0

        while (queue.isNotEmpty() && visited < MAX_NODES) {
            val node = queue.removeFirst()
            visited++
            try {
                if (node.packageName?.toString() != CHATGPT_PACKAGE) continue

                val text = node.text?.toString()?.trim().orEmpty()
                val description = node.contentDescription?.toString()?.trim().orEmpty()
                if (text.isNotEmpty() || description.isNotEmpty()) {
                    textNodes++
                    appendValue(textOutput, seenText, text)
                    appendValue(textOutput, seenText, description)
                }
                if (node.isClickable) clickableNodes++
                if (node.isEditable) editableNodes++

                if (nodeOutput.length < MAX_NODE_REPORT_CHARS &&
                    (text.isNotEmpty() || description.isNotEmpty() ||
                        node.isClickable || node.isEditable)
                ) {
                    val className = node.className?.toString() ?: "unknown"
                    val viewId = node.viewIdResourceName ?: "no-view-id"
                    val flags = buildList {
                        if (node.isClickable) add("clickable")
                        if (node.isEditable) add("editable")
                        if (node.isFocusable) add("focusable")
                        if (node.isScrollable) add("scrollable")
                    }.joinToString(",").ifEmpty { "no-special-flags" }
                    nodeOutput.append("class=").append(className)
                        .append(" | id=").append(viewId)
                        .append(" | ").append(flags).append('\n')
                    if (text.isNotEmpty()) nodeOutput.append("  text: ").append(text).append('\n')
                    if (description.isNotEmpty()) nodeOutput.append("  description: ").append(description).append('\n')
                    nodeOutput.append('\n')
                }

                for (i in 0 until node.childCount) {
                    val child = node.getChild(i)
                    if (child != null) {
                        if (child.packageName?.toString() == CHATGPT_PACKAGE) {
                            queue.add(child)
                        } else {
                            child.recycle()
                        }
                    }
                }
            } finally {
                node.recycle()
            }
        }

        while (queue.isNotEmpty()) queue.removeFirst().recycle()

        val captured = textOutput.toString().take(MAX_CHARS)
        val timestamp = System.currentTimeMillis()
        val eventName = eventTypeName(event.eventType)
        val metadata = buildString {
            append("Captured: ").append(formatTimestamp(timestamp)).append('\n')
            append("Event: ").append(eventName).append(" (").append(event.eventType).append(")\n")
            append("Event package: ").append(event.packageName).append('\n')
            append("Active root package: ").append(rootPackage).append('\n')
            append("Visited nodes: ").append(visited).append(" / ").append(MAX_NODES).append('\n')
            append("Nodes containing text/description: ").append(textNodes).append('\n')
            append("Clickable nodes: ").append(clickableNodes).append('\n')
            append("Editable nodes: ").append(editableNodes).append('\n')
            append("Captured characters: ").append(captured.length)
        }

        if (captured.isNotBlank()) {
            val previousText = prefs.getString("latest_text", null)
            if (captured == previousText) {
                val duplicateCount = prefs.getInt("duplicate_capture_count", 0) + 1
                prefs.edit().putInt("duplicate_capture_count", duplicateCount).apply()
                if (duplicateCount == 1 || duplicateCount % 25 == 0) {
                    recordEvent(timestamp, eventName, eventPackage,
                        "DUPLICATE_CONTENT total=" + duplicateCount + " nodes=" + visited)
                }
            } else {
                prefs.edit()
                    .putString("latest_text", captured)
                    .putString("latest_meta", metadata)
                    .putString("latest_nodes", nodeOutput.toString().take(MAX_NODE_REPORT_CHARS))
                    .putLong("latest_capture_time", timestamp)
                    .apply()
                incrementCounter("capture_count")
                recordEvent(timestamp, eventName, eventPackage, "CAPTURED_NEW_CONTENT root=" + rootPackage + " nodes=" + visited + " editable=" + editableNodes)
            }
        } else {
            recordEvent(timestamp, eventName, eventPackage, "EMPTY_CAPTURE nodes=" + visited)
        }

        // Handle ChatGPT's explicit context-limit transition before normal tool actions.
        processContextLimitContinuation()
        verifyPendingAction(captured)

        // First real HERMES round-trip: a tiny, explicit local-tool allowlist.
        // Only DEVICE_TIME is accepted; no shell, network, file, or arbitrary commands.
        processHermesAction(captured)
    }


    // Click only ChatGPT's exact context-limit action. This is intentionally not
    // a generic dialog/button clicker: unrelated prompts and buttons are ignored.
    private fun processContextLimitContinuation() {
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        val root = rootInActiveWindow ?: return
        if (root.packageName?.toString() != CHATGPT_PACKAGE) {
            root.recycle()
            return
        }
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var button: AccessibilityNodeInfo? = null
        var phraseVisible = false
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            if (node.packageName?.toString() == CHATGPT_PACKAGE) {
                val label = (node.text?.toString() ?: "") + " " +
                    (node.contentDescription?.toString() ?: "")
                val normalized = label.trim().lowercase(Locale.ROOT)
                if (normalized.contains("continue in a new chat")) {
                    phraseVisible = true
                    if (node.isVisibleToUser) {
                        val target = if (node.isClickable) {
                            AccessibilityNodeInfo.obtain(node)
                        } else {
                            findClickableAncestor(node, 5)
                        }
                        if (target != null && target.isVisibleToUser) {
                            button = target
                            while (queue.isNotEmpty()) queue.removeFirst().recycle()
                            break
                        } else {
                            target?.recycle()
                        }
                    }
                }
                for (i in 0 until node.childCount) {
                    val child = node.getChild(i)
                    if (child != null) {
                        if (child.packageName?.toString() == CHATGPT_PACKAGE) queue.add(child)
                        else child.recycle()
                    }
                }
            }
            if (button !== node) node.recycle()
        }
        while (queue.isNotEmpty()) queue.removeFirst().recycle()

        if (!phraseVisible) {
            prefs.edit().putBoolean("context_continue_clicked", false).apply()
            return
        }
        if (prefs.getBoolean("context_continue_clicked", false)) {
            button?.recycle()
            return
        }
        val selected = button
        if (selected == null) {
            recordEvent(System.currentTimeMillis(), "CONTEXT_CONTINUE_NOT_CLICKABLE",
                CHATGPT_PACKAGE, "exact_button_text_visible=true")
            return
        }
        val bounds = Rect()
        selected.getBoundsInScreen(bounds)
        val clicked = try {
            selected.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        } finally {
            selected.recycle()
        }
        if (clicked) {
            prefs.edit().putBoolean("context_continue_clicked", true).apply()
        }
        recordEvent(System.currentTimeMillis(),
            if (clicked) "CONTEXT_CONTINUE_CLICKED" else "CONTEXT_CONTINUE_CLICK_FAILED",
            CHATGPT_PACKAGE, "bounds=${bounds.flattenToString()}")
    }

    // ChatGPT sometimes exposes the button label on a non-clickable child.
    // Walk a short, bounded parent chain and return an owned copy of the clickable control.
    private fun findClickableAncestor(
        node: AccessibilityNodeInfo,
        maxDepth: Int
    ): AccessibilityNodeInfo? {
        var current = node.parent ?: return null
        repeat(maxDepth) {
            val clickable = current.isClickable && current.isVisibleToUser &&
                current.packageName?.toString() == CHATGPT_PACKAGE
            if (clickable) return current
            val parent = current.parent
            current.recycle()
            current = parent ?: return null
        }
        current.recycle()
        return null
    }

    // A successful Accessibility action is not proof that ChatGPT sent the message.
    // Confirm only when the composer is empty and the exact result appears in chat.
    private fun verifyPendingAction(captured: String) {
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        val requestId = prefs.getString("pending_action_id", null) ?: return
        val result = prefs.getString("pending_action_result", null) ?: return
        val submittedAt = prefs.getLong("pending_action_submit_time", 0L)
        val root = rootInActiveWindow ?: return
        if (root.packageName?.toString() != CHATGPT_PACKAGE) {
            root.recycle()
            return
        }
        val composer = findNode(root) { it.isEditable }
        val composerText = try {
            composer?.text?.toString().orEmpty()
        } finally {
            composer?.recycle()
        }
        if (composerText.isBlank() && captured.contains(result)) {
            rememberProcessedAction(requestId)
            prefs.edit().remove("pending_action_id")
                .remove("pending_action_result")
                .remove("pending_action_submit_time").apply()
            recordEvent(System.currentTimeMillis(), "ACTION_SEND_VERIFIED", CHATGPT_PACKAGE,
                "id=" + requestId + " tool=DEVICE_TIME composer_empty=true result_visible_in_chat=true")
        } else if (submittedAt > 0L && System.currentTimeMillis() - submittedAt > 10000L) {
            rememberProcessedAction(requestId)
            prefs.edit().remove("pending_action_id")
                .remove("pending_action_result")
                .remove("pending_action_submit_time").apply()
            recordEvent(System.currentTimeMillis(), "ACTION_SEND_UNCONFIRMED", CHATGPT_PACKAGE,
                "id=" + requestId + " composer_still_contains_result=" + (composerText == result))
        }
    }

    private fun processHermesAction(captured: String) {
        val match = Regex("HERMES_ACTION: DEVICE_TIME\\s+id=([A-Za-z0-9_-]{1,64})")
            .find(captured) ?: return
        val requestId = match.groupValues[1]
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        val processed = prefs.getString("processed_action_ids", "").orEmpty()
            .split(",").filter { it.isNotBlank() }.toMutableSet()
        if (requestId in processed ||
            prefs.getString("pending_action_id", null) == requestId
        ) return

        val activeRootForComposer = rootInActiveWindow
        if (activeRootForComposer == null) {
            recordEvent(System.currentTimeMillis(), "ACTION_RETRY_PENDING", CHATGPT_PACKAGE,
                "id=" + requestId + " reason=ACTIVE_ROOT_MISSING")
            return
        }
        val composer = findNode(activeRootForComposer) { it.isEditable }
        if (composer == null) {
            // Do not consume the request. Later accessibility events can retry it.
            recordEvent(System.currentTimeMillis(), "ACTION_RETRY_PENDING", CHATGPT_PACKAGE,
                "id=" + requestId + " reason=COMPOSER_NOT_FOUND")
            return
        }

        val existingDraft = composer.text?.toString().orEmpty()
        val composerLayoutDirection = resources.configuration.layoutDirection
        if (existingDraft.isNotBlank()) {
            composer.recycle()
            rememberProcessedAction(requestId)
            recordEvent(System.currentTimeMillis(), "ACTION_BLOCKED", CHATGPT_PACKAGE,
                "id=" + requestId + " reason=COMPOSER_NOT_EMPTY")
            return
        }

        val result = "HERMES_RESULT id=" + requestId +
            " tool=DEVICE_TIME value=" + formatTimestamp(System.currentTimeMillis())
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, result)
        }
        val textSet = try {
            composer.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        } finally {
            composer.recycle()
        }
        if (!textSet) {
            // Keep the request ID unprocessed so a later event can retry.
            recordEvent(System.currentTimeMillis(), "ACTION_RETRY_PENDING", CHATGPT_PACKAGE,
                "id=" + requestId + " reason=SET_TEXT_FAILED")
            return
        }

        prefs.edit().putString("pending_action_id", requestId).apply()
        Handler(Looper.getMainLooper()).postDelayed({
            fun finishPending() {
                rememberProcessedAction(requestId)
                prefs.edit().remove("pending_action_id").apply()
            }

            if (prefs.getBoolean(KEY_MONITORING_PAUSED, false)) {
                finishPending()
                recordEvent(System.currentTimeMillis(), "ACTION_DRAFT_ONLY", CHATGPT_PACKAGE,
                    "id=" + requestId + " reason=PAUSED_BEFORE_SEND")
                return@postDelayed
            }

            val activeRoot = rootInActiveWindow
            if (activeRoot == null) {
                finishPending()
                recordEvent(System.currentTimeMillis(), "ACTION_DRAFT_ONLY", CHATGPT_PACKAGE,
                    "id=" + requestId + " reason=ACTIVE_ROOT_MISSING")
                return@postDelayed
            }

            val currentComposer = findNode(activeRoot) { it.isEditable }
            val composerBounds = Rect()
            var observedDraft = ""
            val draftStillMatches = try {
                currentComposer?.getBoundsInScreen(composerBounds)
                observedDraft = currentComposer?.text?.toString().orEmpty()
                val compactDraft = observedDraft.filterNot { it.isWhitespace() }
                val compactResult = result.filterNot { it.isWhitespace() }
                compactDraft.contains(compactResult)
            } finally {
                currentComposer?.recycle()
                activeRoot.recycle()
            }
            if (!draftStillMatches) {
                finishPending()
                recordEvent(System.currentTimeMillis(), "ACTION_DRAFT_ONLY", CHATGPT_PACKAGE,
                    "id=" + requestId + " reason=COMPOSER_CHANGED observedLength=" +
                        observedDraft.length + " exactMatch=" + (observedDraft == result) +
                        " containsResult=" + observedDraft.contains(result) +
                        " composerBounds=" + composerBounds.flattenToString())
                return@postDelayed
            }

            var submitted = false
            var submitMethod = "NONE"
            var chosenBounds = "none"
            var candidateSummary = "none"
            val sendRoot = rootInActiveWindow
            if (sendRoot != null && sendRoot.packageName?.toString() == CHATGPT_PACKAGE) {
                val density = resources.displayMetrics.density
                val rowHeight = composerBounds.height().coerceAtLeast((40 * density).toInt())
                val minIcon = (20 * density).toInt()
                val maxIcon = (120 * density).toInt()
                val rowTolerance = (18 * density).toInt()
                val belowTolerance = (2 * rowHeight).coerceAtLeast((72 * density).toInt())
                val labelled = ArrayList<Pair<AccessibilityNodeInfo, Rect>>()
                val right = ArrayList<Pair<AccessibilityNodeInfo, Rect>>()
                val left = ArrayList<Pair<AccessibilityNodeInfo, Rect>>()
                val below = ArrayList<Pair<AccessibilityNodeInfo, Rect>>()
                val queue = ArrayDeque<AccessibilityNodeInfo>()
                queue.add(sendRoot)
                while (queue.isNotEmpty()) {
                    val node = queue.removeFirst()
                    if (node.packageName?.toString() == CHATGPT_PACKAGE) {
                        if (node.isClickable && node.isVisibleToUser && !node.isEditable) {
                            val bounds = Rect()
                            node.getBoundsInScreen(bounds)
                            val label = (node.contentDescription?.toString() ?: node.text?.toString())
                                ?.trim()?.lowercase(Locale.ROOT).orEmpty()
                            if (label in setOf("send", "send message", "send prompt")) {
                                labelled.add(Pair(node, bounds))
                            } else {
                                val w = bounds.width()
                                val h = bounds.height()
                                val ratio = if (h == 0) 0f else w.toFloat() / h.toFloat()
                                val iconLike = w in minIcon..maxIcon && h in minIcon..maxIcon &&
                                    ratio in 0.40f..2.50f
                                val sameRow = bounds.bottom >= composerBounds.top - rowTolerance &&
                                    bounds.top <= composerBounds.bottom + rowTolerance &&
                                    kotlin.math.abs(bounds.centerY() - composerBounds.centerY()) <=
                                        (rowHeight / 2 + rowTolerance)
                                val nearBelow = bounds.top >= composerBounds.bottom - rowTolerance &&
                                    bounds.top <= composerBounds.bottom + belowTolerance &&
                                    kotlin.math.abs(bounds.centerX() - composerBounds.centerX()) <=
                                        (composerBounds.width() / 2 + rowHeight)
                                if (iconLike && sameRow) {
                                    if (bounds.centerX() >= composerBounds.centerX()) right.add(Pair(node, bounds))
                                    else left.add(Pair(node, bounds))
                                } else if (iconLike && nearBelow) {
                                    below.add(Pair(node, bounds))
                                }
                            }
                        }
                        for (i in 0 until node.childCount) {
                            val child = node.getChild(i)
                            if (child != null) {
                                if (child.packageName?.toString() == CHATGPT_PACKAGE) queue.add(child)
                                else child.recycle()
                            }
                        }
                    }
                    val kept = labelled.any { it.first === node } || right.any { it.first === node } ||
                        left.any { it.first === node } || below.any { it.first === node }
                    if (!kept) node.recycle()
                }
                val rtl = composerLayoutDirection == android.view.View.LAYOUT_DIRECTION_RTL
                val horizontal = if (rtl) left else right
                val selected = labelled.firstOrNull()
                    ?: horizontal.minByOrNull {
                        kotlin.math.abs(it.second.centerX() - if (rtl) composerBounds.left else composerBounds.right) +
                            kotlin.math.abs(it.second.centerY() - composerBounds.centerY()) * 2
                    }
                    ?: below.minByOrNull {
                        kotlin.math.abs(it.second.centerY() - composerBounds.bottom) +
                            kotlin.math.abs(it.second.centerX() - composerBounds.centerX()) * 2
                    }
                candidateSummary = "labelled=" + labelled.size + ",right=" + right.size +
                    ",left=" + left.size + ",below=" + below.size +
                    ";rightBounds=" + right.joinToString("|") { it.second.flattenToString() } +
                    ";leftBounds=" + left.joinToString("|") { it.second.flattenToString() } +
                    ";belowBounds=" + below.joinToString("|") { it.second.flattenToString() } +
                    ";composerBounds=" + composerBounds.flattenToString()
                if (selected != null) {
                    chosenBounds = selected.second.flattenToString()
                    submitted = try {
                        selected.first.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    } finally {
                        selected.first.recycle()
                    }
                    if (!submitted) {
                        submitted = dispatchTap(selected.second)
                        if (submitted) submitMethod = "BOUNDED_GESTURE_TAP"
                    }
                    if (submitted && submitMethod == "NONE") submitMethod = when {
                        labelled.isNotEmpty() -> "LABELLED_ACCESSIBILITY_CLICK"
                        below.contains(selected) -> "GEOMETRY_VERTICAL_ICON"
                        rtl -> "GEOMETRY_RTL_LEFT_ICON"
                        else -> "GEOMETRY_LTR_RIGHT_ICON"
                    }
                }
                (labelled + right + left + below).forEach {
                    if (selected == null || it.first !== selected.first) it.first.recycle()
                }
            } else {
                sendRoot?.recycle()
            }
            if (!submitted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val imeRoot = rootInActiveWindow
                val imeComposer = if (imeRoot == null) null else findNode(imeRoot) { it.isEditable }
                submitted = try {
                    imeComposer?.performAction(
                        AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id
                    ) == true
                } finally {
                    imeComposer?.recycle()
                }
                if (submitted) submitMethod = "IME_ENTER"
            }
            if (submitted) {
                prefs.edit().putString("pending_action_result", result)
                    .putLong("pending_action_submit_time", System.currentTimeMillis()).apply()
                recordEvent(System.currentTimeMillis(), "ACTION_SUBMIT_TRIGGERED_WAITING_VERIFY",
                    CHATGPT_PACKAGE, "id=" + requestId + " method=" + submitMethod +
                        " bounds=" + chosenBounds + " candidates=" + candidateSummary)
            } else {
                finishPending()
                recordEvent(System.currentTimeMillis(), "ACTION_DRAFT_ONLY",
                    CHATGPT_PACKAGE, "id=" + requestId + " reason=NO_SUBMIT_CONTROL candidates=" +
                        candidateSummary + " bounds=" + chosenBounds)
            }
        }, 500L)
    }

    private fun dispatchTap(bounds: Rect): Boolean {
        if (bounds.isEmpty) return false
        val path = android.graphics.Path().apply {
            moveTo(bounds.exactCenterX(), bounds.exactCenterY())
        }
        val gesture = android.accessibilityservice.GestureDescription.Builder()
            .addStroke(android.accessibilityservice.GestureDescription.StrokeDescription(path, 0L, 80L))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    // Consumes the supplied root and returns the matching node, if any.
    private fun findNode(
        root: AccessibilityNodeInfo,
        predicate: (AccessibilityNodeInfo) -> Boolean
    ): AccessibilityNodeInfo? {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            if (node.packageName?.toString() == CHATGPT_PACKAGE && predicate(node)) {
                while (queue.isNotEmpty()) queue.removeFirst().recycle()
                return node
            }
            for (i in 0 until node.childCount) {
                val child = node.getChild(i)
                if (child != null) {
                    if (child.packageName?.toString() == CHATGPT_PACKAGE) queue.add(child)
                    else child.recycle()
                }
            }
            node.recycle()
        }
        return null
    }

    private fun rememberProcessedAction(requestId: String) {
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        val ids = prefs.getString("processed_action_ids", "").orEmpty()
            .split(",").filter { it.isNotBlank() }.toMutableList()
        if (!ids.contains(requestId)) ids.add(requestId)
        prefs.edit().putString("processed_action_ids", ids.takeLast(50).joinToString(",")).apply()
    }

    override fun onInterrupt() {
        if (!getSharedPreferences(PREFS_NAME, MODE_PRIVATE).getBoolean(KEY_MONITORING_PAUSED, false)) {
            recordEvent(System.currentTimeMillis(), "SERVICE_INTERRUPTED", "", "SERVICE_INTERRUPTED")
        }
    }

    private fun incrementCounter(key: String) {
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        prefs.edit().putInt(key, prefs.getInt(key, 0) + 1).apply()
    }

    private fun recordEvent(time: Long, type: String, eventPackage: String, result: String) {
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        val old = prefs.getString("event_history", "").orEmpty()
        val stamp = SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date(time))
        val entry = stamp + " | " + type + " | package=" + eventPackage + " | " + result
        if (type.startsWith("ACTION_") || type.startsWith("CONTEXT_CONTINUE_")) {
            val oldActions = prefs.getString("action_history", "").orEmpty()
            val actionEntries = (oldActions.lines().filter { it.isNotBlank() } + entry).takeLast(20)
            prefs.edit().putString("action_history", actionEntries.joinToString("\n")).apply()
        }
        val entries = (old.lines().filter { it.isNotBlank() } + entry).takeLast(40)
        val edit = prefs.edit()
            .putString("event_history", entries.joinToString("\n"))
            .putLong("last_service_event_time", time)
        if (eventPackage == CHATGPT_PACKAGE) edit.putLong("last_chatgpt_event_time", time)
        if (eventPackage.isNotEmpty() && eventPackage != CHATGPT_PACKAGE) {
            edit.putLong("last_other_event_time", time)
        }
        if (result == "NO_ACTIVE_ROOT") edit.putInt("no_active_root_count", prefs.getInt("no_active_root_count", 0) + 1)
        if (result.startsWith("REJECTED_ROOT_NOT_CHATGPT")) {
            edit.putInt("rejected_root_count", prefs.getInt("rejected_root_count", 0) + 1)
        }
        edit.apply()
    }

    private fun eventTypeName(type: Int): String = when (type) {
        AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> "WINDOW_STATE_CHANGED"
        AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> "WINDOW_CONTENT_CHANGED"
        AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED -> "VIEW_TEXT_CHANGED"
        else -> "OTHER"
    }

    companion object {
        const val PREFS_NAME = "diagnostic"
        const val KEY_MONITORING_PAUSED = "monitoring_paused"
        private const val CHATGPT_PACKAGE = "com.openai.chatgpt"
        private const val MAX_NODES = 600
        private const val MAX_CHARS = 16000
        private const val MAX_NODE_REPORT_CHARS = 12000

        private fun appendValue(output: StringBuilder, seen: MutableSet<String>, value: String) {
            if (value.isEmpty() || !seen.add(value)) return
            if (output.isNotEmpty()) output.append('\n')
            output.append(value)
        }

        fun formatTimestamp(time: Long): String =
            SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date(time))

        fun isEnabled(context: Context): Boolean {
            val expected = ComponentName(context, ChatGptAccessibilityService::class.java)
            val enabled = Settings.Secure.getString(
                context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            return enabled.split(':').any {
                it.equals(expected.flattenToString(), ignoreCase = true)
            }
        }
    }
}
