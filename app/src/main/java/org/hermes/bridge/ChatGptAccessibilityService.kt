package org.hermes.bridge

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.os.BatteryManager
import android.os.PowerManager
import android.os.SystemClock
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
    private val mainHandler = Handler(Looper.getMainLooper())
    private var scheduledPendingSendId: String? = null
    private var pendingSendRunnable: Runnable? = null
    private var heartbeatRunnable: Runnable? = null
    private var contextHandoffRetryRunnable: Runnable? = null
    override fun onServiceConnected() {
        super.onServiceConnected()
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        // Privacy migration: older builds stored ordinary ChatGPT text and node dumps.
        // New builds retain only explicit Odin markers and bounded operational metadata.
        prefs.edit().remove("latest_text").remove("latest_nodes").apply()
        // Pause must freeze every diagnostic write, including lifecycle timestamps.
        if (!prefs.getBoolean(KEY_MONITORING_PAUSED, false)) {
            val now = System.currentTimeMillis()
            prefs.edit().putLong("service_connected_time", now).apply()
            recordEvent(now, "SERVICE_CONNECTED", "", "ACCESSIBILITY_SERVICE_CONNECTED")
            recoverPendingDraft(350L)
            scheduleHeartbeatCheck()
            scheduleContextHandoffRetry()
            if (prefs.getString("pending_action_stage", "") == "DRAFT_SET") {
                schedulePendingSend(350L)
            }
            UpdateManager.resumeWaitingInstall(applicationContext)?.let { installStatus ->
                prefs.edit().putString("updater_status", installStatus).apply()
            }
            val recoveryStatus = UpdateManager.recoverAfterUpdate(applicationContext)
            prefs.edit().putString("updater_recovery_status", recoveryStatus).apply()
        }
    }

    // Accessibility can emit many content-change callbacks for one visual update.
    // Coalesce them into one bounded scan instead of traversing the UI tree per callback.
    private var pendingAccessibilityPackage = ""
    private var pendingAccessibilityType = 0
    private var pendingAccessibilityCount = 0
    private var pendingOtherEventCount = 0
    private var pendingDuplicateCaptureCount = 0
    private var pendingAccessibilityRunnable: Runnable? = null

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val eventPackage = event.packageName?.toString().orEmpty()
        if (eventPackage != CHATGPT_PACKAGE) {
            // Other apps are deliberately ignored. Do not query the active window or
            // write diagnostic history for every unrelated system callback.
            pendingOtherEventCount++
            if (pendingOtherEventCount >= 20) {
                val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                prefs.edit().putInt(
                    "other_event_count",
                    prefs.getInt("other_event_count", 0) + pendingOtherEventCount
                ).apply()
                pendingOtherEventCount = 0
            }
            return
        }

        pendingAccessibilityPackage = eventPackage
        pendingAccessibilityType = event.eventType
        pendingAccessibilityCount++
        if (pendingAccessibilityRunnable != null) return

        val task = Runnable {
            pendingAccessibilityRunnable = null
            val packageName = pendingAccessibilityPackage
            val eventType = pendingAccessibilityType
            val batchCount = pendingAccessibilityCount
            pendingAccessibilityCount = 0
            processAccessibilityUpdate(packageName, eventType, batchCount)
        }
        pendingAccessibilityRunnable = task
        mainHandler.postDelayed(task, ACCESSIBILITY_BATCH_DELAY_MS)
    }

    private fun processAccessibilityUpdate(
        eventPackage: String,
        eventType: Int,
        eventBatchCount: Int
    ) {
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        // Pausing stops all diagnostic processing and event-history collection.
        if (prefs.getBoolean(KEY_MONITORING_PAUSED, false)) return

        UpdateManager.resumeWaitingInstall(applicationContext)?.let { installStatus ->
            prefs.edit().putString("updater_status", installStatus).apply()
            recordEvent(System.currentTimeMillis(), "UPDATER_INSTALL_RESUMED", CHATGPT_PACKAGE,
                "reason=INSTALL_SOURCE_PERMISSION_GRANTED")
        }

        val eventTime = System.currentTimeMillis()
        prefs.edit()
            .putInt("chatgpt_event_count", prefs.getInt("chatgpt_event_count", 0) + eventBatchCount)
            .putInt("coalesced_event_count", prefs.getInt("coalesced_event_count", 0) +
                (eventBatchCount - 1).coerceAtLeast(0))
            .apply()
        val root = rootInActiveWindow
        if (root == null) {
            val lastLog = prefs.getLong("last_no_active_root_log_time", 0L)
            if (eventTime - lastLog >= 5000L) {
                prefs.edit().putLong("last_no_active_root_log_time", eventTime).apply()
                recordEvent(eventTime, eventTypeName(eventType), eventPackage, "NO_ACTIVE_ROOT")
            }
            return
        }
        val rootPackage = root.packageName?.toString().orEmpty()
        if (rootPackage != CHATGPT_PACKAGE) {
            root.recycle()
            val lastLog = prefs.getLong("last_rejected_root_log_time", 0L)
            if (eventTime - lastLog >= 5000L) {
                prefs.edit().putLong("last_rejected_root_log_time", eventTime).apply()
                recordEvent(eventTime, eventTypeName(eventType), eventPackage, "REJECTED_ROOT_NOT_CHATGPT: " + rootPackage)
            }
            return
        }

        // Privacy-minimized scan: traverse only ChatGPT's accessibility tree, but do
        // not collect, persist, or expose ordinary conversation text. Retain only
        // explicit Odin markers, the exact context handoff phrase, or a pending
        // result that must be verified.
        val relevantOutput = StringBuilder()
        val pendingResult = prefs.getString("pending_action_result", null).orEmpty()
        val seenRelevant = HashSet<String>()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        var textNodes = 0
        var clickableNodes = 0
        var editableNodes = 0

        fun inspectCandidate(value: String) {
            val candidate = value.trim()
            if (candidate.isEmpty()) return
            val relevant = candidate.contains("ODIN_ACTION:", ignoreCase = true) ||
                candidate.contains("HERMES_ACTION:", ignoreCase = true) ||
                candidate.contains("[[ODIN_ACTION:", ignoreCase = true) ||
                candidate.contains("Continue in a new chat", ignoreCase = true) ||
                (pendingResult.isNotBlank() && candidate.contains(pendingResult))
            if (relevant && seenRelevant.add(candidate) &&
                relevantOutput.length < MAX_CHARS
            ) {
                relevantOutput.append(candidate).append('\n')
            }
        }

        while (queue.isNotEmpty() && visited < MAX_NODES) {
            val node = queue.removeFirst()
            visited++
            try {
                if (node.packageName?.toString() != CHATGPT_PACKAGE) continue
                val text = node.text?.toString().orEmpty()
                val description = node.contentDescription?.toString().orEmpty()
                if (text.isNotBlank() || description.isNotBlank()) textNodes++
                inspectCandidate(text)
                inspectCandidate(description)
                if (node.isClickable) clickableNodes++
                if (node.isEditable) editableNodes++
                for (i in 0 until node.childCount) {
                    val child = node.getChild(i)
                    if (child != null) {
                        if (child.packageName?.toString() == CHATGPT_PACKAGE) queue.add(child)
                        else child.recycle()
                    }
                }
            } finally {
                node.recycle()
            }
        }
        while (queue.isNotEmpty()) queue.removeFirst().recycle()

        val captured = relevantOutput.toString().take(MAX_CHARS)
        val timestamp = System.currentTimeMillis()
        val eventName = eventTypeName(eventType)
        // Store metadata only. No transcript text or full accessibility-node dump.
        val metadata = buildString {
            append("Captured: ").append(formatTimestamp(timestamp)).append('\n')
            append("Event: ").append(eventName).append(" (").append(eventType).append(")\n")
            append("Event package: ").append(eventPackage).append('\n')
            append("Active root package: ").append(rootPackage).append('\n')
            append("Visited nodes: ").append(visited).append(" / ").append(MAX_NODES).append('\n')
            append("Nodes containing text/description: ").append(textNodes).append('\n')
            append("Clickable nodes: ").append(clickableNodes).append('\n')
            append("Editable nodes: ").append(editableNodes).append('\n')
            append("Relevant marker characters: ").append(captured.length)
        }
        if (captured.isNotBlank()) {
            prefs.edit()
                .putString("latest_meta", metadata)
                .putString("latest_nodes", "")
                .putLong("latest_capture_time", timestamp)
                .apply()
            incrementCounter("capture_count")
        }

        // Context handoff and action detection now see only explicitly relevant text.
        val contextHandoffPending = prefs.getBoolean("context_handoff_pending", false)
        if (captured.contains("continue in a new chat", ignoreCase = true) || contextHandoffPending) {
            processContextLimitContinuation(captured)
        }
        // Retry the initial UPDATE_SELF status until it is safely staged in the
        // normal pending-action pipeline. A missing root or occupied composer must
        // not silently discard the report.
        if (prefs.getBoolean("updater_initial_report_pending", false) &&
            prefs.getString("pending_action_id", null) == null
        ) {
            val reportId = prefs.getString("updater_initial_report_id", null)
            val reportText = prefs.getString("updater_initial_report_text", null)
            if (!reportId.isNullOrBlank() && !reportText.isNullOrBlank()) {
                queueUpdaterResult(reportId, reportText)
                if (prefs.getString("pending_action_id", null) == reportId) {
                    prefs.edit().putBoolean("updater_initial_report_pending", false).apply()
                    recordEvent(System.currentTimeMillis(), "UPDATER_INITIAL_REPORT_QUEUED",
                        CHATGPT_PACKAGE, "id=" + reportId)
                }
            }
        }
        // Deliver a durable post-install or failure report only after the initial
        // update status has entered the send pipeline.
        if (prefs.getBoolean("updater_post_update_report_pending", false) &&
            !prefs.getBoolean("updater_initial_report_pending", false) &&
            prefs.getString("pending_action_id", null) == null
        ) {
            val reportId = prefs.getString("updater_post_update_report_id", null)
            val reportText = prefs.getString("updater_post_update_report_text", null)
            if (!reportId.isNullOrBlank() && !reportText.isNullOrBlank()) {
                queueUpdaterResult(reportId, reportText)
                if (prefs.getString("pending_action_id", null) == reportId) {
                    prefs.edit().putBoolean("updater_post_update_report_pending", false).apply()
                    recordEvent(System.currentTimeMillis(), "UPDATER_POST_UPDATE_REPORT_QUEUED",
                        CHATGPT_PACKAGE, "id=" + reportId)
                }
            }
        }
        // Process context/action state before draft recovery or send verification.
        // This prevents a saved result from being pasted into the exhausted chat.
        processHermesAction(captured)
        val handoffBarrierActive = prefs.getBoolean("context_handoff_pending", false)
        if (!handoffBarrierActive) {
            verifyPendingAction(captured)
            recoverPendingDraft(350L)
            recoverBlockedPendingDraft()
        }
        resumePendingContextHandoff(captured)
        scheduleContextHandoffRetry()
        trySendHeartbeatIfDue()
        schedulePendingSend(350L)
    }


    // Detect ChatGPT's visible stop-generation control. This prevents HERMES from
    // submitting an action or switching conversations while the assistant is still
    // composing its answer. A promotional banner is deliberately not a generation
    // or context-limit signal.
    private fun isAssistantGenerating(): Boolean {
        val root = rootInActiveWindow ?: return false
        if (root.packageName?.toString() != CHATGPT_PACKAGE) {
            root.recycle()
            return false
        }
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var generating = false
        while (queue.isNotEmpty() && !generating) {
            val node = queue.removeFirst()
            if (node.packageName?.toString() == CHATGPT_PACKAGE) {
                val label = ((node.text?.toString() ?: "") + " " +
                    (node.contentDescription?.toString() ?: "")).trim().lowercase(Locale.ROOT)
                val viewId = node.viewIdResourceName.orEmpty().lowercase(Locale.ROOT)
                val stopLabel = label in setOf(
                    "stop", "stop generating", "stop streaming", "stop response",
                    "stop answering", "cancel response"
                )
                val stopId = viewId.contains("stop") &&
                    (viewId.contains("generat") || viewId.contains("stream") ||
                        viewId.contains("response") || viewId.contains("message"))
                if (node.isVisibleToUser && node.isClickable && (stopLabel || stopId)) {
                    generating = true
                }
                for (i in 0 until node.childCount) {
                    val child = node.getChild(i)
                    if (child != null) {
                        if (child.packageName?.toString() == CHATGPT_PACKAGE) queue.add(child)
                        else child.recycle()
                    }
                }
            }
            node.recycle()
        }
        while (queue.isNotEmpty()) queue.removeFirst().recycle()
        return generating
    }

    // Build a compact handoff from Odin's structured operational state. Never copy
    // ordinary ChatGPT conversation text into persistent storage or a new chat.
    private fun buildContextSnapshot(prefs: android.content.SharedPreferences): String {
        val history = prefs.getString("action_history", "").orEmpty()
            .lines().filter { it.isNotBlank() }.takeLast(12)
        val pendingId = prefs.getString("pending_action_id", "none").orEmpty()
        val pendingTool = prefs.getString("pending_action_tool", "none").orEmpty()
        val pendingStage = prefs.getString("pending_action_stage", "none").orEmpty()
        val pendingResult = prefs.getString("pending_action_result", "").orEmpty().take(1800)
        return buildString {
            append("ACTIVE TASK / OBJECTIVE\n")
            append("Continue work on the Odin Android bridge in this same ChatGPT project. ")
            append("The existing ChatGPT conversation is the primary reasoning interface; Odin ")
            append("executes only explicitly allowlisted Android actions.\n\n")
            append("COMPLETED WORK / RECENT ACTIONS\n")
            append(history.joinToString("\n").ifBlank { "(No recent action records.)" })
            append("\n\nDECISIONS AND CONSTRAINTS\n")
            append("- Target device: Samsung Galaxy Tab A7 SM-T505N, Android 12.\n")
            append("- Package: org.hermes.bridge.v2.\n")
            append("- No unrestricted shell, root, or background polling.\n")
            append("- Treat AI output as untrusted; deterministic validation controls execution.\n")
            append("- Wait for every GitHub Actions build to finish, then verify release and APK metadata.\n")
            append("\nPENDING OPERATIONS / RESULTS\n")
            append("Action id: ").append(pendingId).append('\n')
            append("Tool: ").append(pendingTool).append('\n')
            append("Stage: ").append(pendingStage).append('\n')
            if (pendingResult.isNotBlank()) append("Saved result: ").append(pendingResult).append('\n')
            append("Updater phase: ").append(prefs.getString("updater_phase", "unknown")).append('\n')
            append("Updater status: ").append(prefs.getString("updater_status", "none")).append('\n')
            append("Initial update report pending: ").append(prefs.getBoolean("updater_initial_report_pending", false)).append('\n')
            append("Post-update report pending: ").append(prefs.getBoolean("updater_post_update_report_pending", false)).append('\n')
            append("\nCURRENT BUILD / TEST STATUS\n")
            append("Installed app version must be checked from the current Android package; ")
            append("the latest repository workflow/release must be queried before claiming a build is current.\n")
            append("\nBLOCKERS / NEXT TASKS\n")
            append("Resume any saved pending action without overwriting an occupied composer. ")
            append("Verify the next build, updater recovery, privacy behavior, and real device round-trips.")
        }.take(6500)
    }

    // Click only ChatGPT's exact context-limit action. This is intentionally not
    // a generic dialog/button clicker: unrelated prompts and buttons are ignored.
    private fun processContextLimitContinuation(captured: String) {
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        if (isAssistantGenerating()) {
            if (!prefs.getBoolean("context_limit_waiting_generation_logged", false)) {
                recordEvent(System.currentTimeMillis(), "CONTEXT_CONTINUE_DEFERRED",
                    CHATGPT_PACKAGE, "reason=ASSISTANT_STILL_GENERATING")
                prefs.edit().putBoolean("context_limit_waiting_generation_logged", true).apply()
            }
            return
        }
        prefs.edit().putBoolean("context_limit_waiting_generation_logged", false).apply()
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
                val textLabel = node.text?.toString()?.trim()?.lowercase(Locale.ROOT).orEmpty()
                val descriptionLabel = node.contentDescription?.toString()
                    ?.trim()?.lowercase(Locale.ROOT).orEmpty()
                // ChatGPT may expose the exact control label in either field,
                // while the other field contains extra accessibility metadata.
                val exactContinueLabel = textLabel == "continue in a new chat" ||
                    descriptionLabel == "continue in a new chat"
                if (exactContinueLabel) {
                    phraseVisible = true
                    if (node.isVisibleToUser) {
                        val target = if (node.isClickable) {
                            AccessibilityNodeInfo.obtain(node)
                        } else {
                            findClickableAncestor(node, 5, "continue in a new chat")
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
        // Text quoted in conversation history is not a navigation trigger.
        // Require the exact visible clickable control before creating a handoff.
        val selected = button
        if (selected == null) {
            if (phraseVisible) {
                recordEvent(System.currentTimeMillis(), "CONTEXT_CONTINUE_NOT_CLICKABLE",
                    CHATGPT_PACKAGE, "exact_label_visible=true no_clickable_control_found=true")
            }
            return
        }
        if (!prefs.getBoolean("context_handoff_pending", false)) {
            val oldActionId = Regex("(?:HERMES|ODIN)_ACTION: (?:DEVICE_TIME|DEVICE_STATUS|DIAGNOSTICS|UPDATE_SELF)\\s+id=([A-Za-z0-9_-]{1,64})")
                .find(captured)?.groupValues?.get(1)
                ?: prefs.getString("pending_action_id", "").orEmpty()
            val snapshot = buildContextSnapshot(prefs)
            prefs.edit()
                .putInt("context_handoff_retry_count", 0)
                .putString("context_handoff_snapshot", snapshot)
                .putString("context_handoff_old_action_id", oldActionId)
                .putBoolean("context_handoff_pending", true)
                .putBoolean("context_handoff_action_clicked", false)
                .remove("context_handoff_click_time")
                .apply()
            // If the old conversation already contains this exact unsent result,
            // hold it for the new chat and cancel the queued send.
            val pendingId = prefs.getString("pending_action_id", null)
            val pendingResult = prefs.getString("pending_action_result", null)
            if (pendingId != null && !pendingResult.isNullOrBlank() &&
                prefs.getString("pending_action_stage", "") == "DRAFT_SET") {
                pendingSendRunnable?.let(mainHandler::removeCallbacks)
                pendingSendRunnable = null
                scheduledPendingSendId = null
                val activeRoot = rootInActiveWindow
                if (activeRoot != null && activeRoot.packageName?.toString() == CHATGPT_PACKAGE) {
                    val composer = findNode(activeRoot) { it.isEditable }
                    if (composer != null) {
                        val draft = try { composer.text?.toString().orEmpty() } finally { composer.recycle() }
                        if (draft.filterNot { it.isWhitespace() } ==
                            pendingResult.filterNot { it.isWhitespace() }) {
                            val clearRoot = rootInActiveWindow
                            if (clearRoot != null && clearRoot.packageName?.toString() == CHATGPT_PACKAGE) {
                                val clearComposer = findNode(clearRoot) { it.isEditable }
                                if (clearComposer != null) {
                                    val args = Bundle().apply {
                                        putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "")
                                    }
                                    try { clearComposer.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args) }
                                    finally { clearComposer.recycle() }
                                }
                            } else clearRoot?.recycle()
                        }
                    }
                } else activeRoot?.recycle()
                prefs.edit().putString("pending_action_stage", "WAITING_NEW_CHAT").apply()
                recordEvent(System.currentTimeMillis(), "ACTION_RESULT_HELD_FOR_CONTEXT_HANDOFF",
                    CHATGPT_PACKAGE, "id=" + pendingId + " old_chat_send_cancelled=true")
            }
        }
        // If the exact control remains visible after a successful click, the
        // navigation did not complete. Retry after a short cooldown instead of
        // permanently treating ACTION_CLICK=true as proof of a transition.
        val previousClick = prefs.getLong("context_handoff_click_time", 0L)
        if (prefs.getBoolean("context_continue_clicked", false) &&
            previousClick > 0L && System.currentTimeMillis() - previousClick < 1800L) {
            selected.recycle()
            return
        }
        val bounds = Rect()
        selected.getBoundsInScreen(bounds)
        val accessibilityClick = try {
            selected.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        } finally {
            selected.recycle()
        }
        // Some ChatGPT builds expose a clickable ancestor but reject ACTION_CLICK.
        // Only after matching the exact context-control label, try one bounded tap.
        val gestureDispatched = if (!accessibilityClick) dispatchTap(bounds) else false
        val clicked = accessibilityClick || gestureDispatched
        if (clicked) {
            prefs.edit()
                .putBoolean("context_continue_clicked", true)
                .putBoolean("context_handoff_pending", true)
                .putBoolean("context_handoff_action_clicked", true)
                .putLong("context_handoff_click_time", System.currentTimeMillis())
                .apply()
        } else {
            prefs.edit()
                .putBoolean("context_continue_clicked", false)
                .putBoolean("context_handoff_action_clicked", false)
                .apply()
        }
        recordEvent(System.currentTimeMillis(),
            if (clicked) "CONTEXT_CONTINUE_CLICKED" else "CONTEXT_CONTINUE_CLICK_FAILED",
            CHATGPT_PACKAGE, "accessibility_click=$accessibilityClick gesture_dispatched=$gestureDispatched bounds=${bounds.flattenToString()}")
    }

    // ChatGPT sometimes exposes the button label on a non-clickable child.
    // Walk a short, bounded parent chain and return an owned copy of the clickable control.
    private fun findClickableAncestor(
        node: AccessibilityNodeInfo,
        maxDepth: Int,
        expectedLabel: String? = null
    ): AccessibilityNodeInfo? {
        var current = node.parent ?: return null
        repeat(maxDepth) {
            val currentLabel = ((current.text?.toString() ?: "") + " " +
                (current.contentDescription?.toString() ?: "")).trim().lowercase(Locale.ROOT)
            val labelMatches = expectedLabel == null || currentLabel.isBlank() || currentLabel.contains(expectedLabel)
            val clickable = current.isClickable && current.isVisibleToUser && labelMatches &&
                current.packageName?.toString() == CHATGPT_PACKAGE
            if (clickable) return current
            val parent = current.parent
            current.recycle()
            current = parent ?: return null
        }
        current.recycle()
        return null
    }

    // A click is only an attempt. Verify by independently checking both the
    // composer and the rendered conversation tree for this exact result.
    private fun verifyPendingAction(captured: String) {
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        val requestId = prefs.getString("pending_action_id", null) ?: return
        val result = prefs.getString("pending_action_result", null) ?: return
        val stage = prefs.getString("pending_action_stage", "") ?: ""
        val submittedAt = prefs.getLong("pending_action_submit_time", 0L)

        val composerRoot = rootInActiveWindow ?: return
        if (composerRoot.packageName?.toString() != CHATGPT_PACKAGE) {
            composerRoot.recycle()
            return
        }
        val composer = findNode(composerRoot) { it.isEditable }
        val composerText = try {
            composer?.text?.toString().orEmpty()
        } finally {
            composer?.recycle()
        }

        // Search a fresh tree. The captured summary alone is not enough because it
        // may contain the draft text even when the message was never submitted.
        val resultRoot = rootInActiveWindow
        val resultNode = if (resultRoot != null &&
            resultRoot.packageName?.toString() == CHATGPT_PACKAGE) {
            findNode(resultRoot) { node ->
                !node.isEditable && node.isVisibleToUser &&
                    ((node.text?.toString().orEmpty() + " " +
                        node.contentDescription?.toString().orEmpty()).contains(result))
            }
        } else {
            resultRoot?.recycle()
            null
        }
        // Exclude the editable composer: matching text there is a draft, not a sent message.
        val exactResultVisible = resultNode != null
        resultNode?.recycle()

        if (composerText.isBlank() && exactResultVisible) {
            val verifiedAt = System.currentTimeMillis()
            val detectedAt = prefs.getLong("pending_action_detected_time", 0L)
            val latency = if (detectedAt > 0L) verifiedAt - detectedAt else -1L
            val tool = prefs.getString("pending_action_tool", "DEVICE_TIME") ?: "DEVICE_TIME"
            rememberProcessedAction(requestId)
            clearPendingAction()
            recordEvent(verifiedAt, "ACTION_SEND_VERIFIED", CHATGPT_PACKAGE,
                "id=" + requestId + " tool=" + tool +
                    " composer_empty=true exact_result_visible=true detection_to_verified_ms=" + latency)
            if (tool == "HEARTBEAT") {
                prefs.edit()
                    .putLong("heartbeat_last_verified_time", verifiedAt)
                    .putLong("heartbeat_next_due_time", verifiedAt + HEARTBEAT_INTERVAL_MS)
                    .putBoolean("heartbeat_due", false)
                    .remove("heartbeat_last_defer_reason")
                    .apply()
                recordEvent(verifiedAt, "HEARTBEAT_DELIVERY_VERIFIED", CHATGPT_PACKAGE,
                    "id=" + requestId + " next_due=" + formatTimestamp(verifiedAt + HEARTBEAT_INTERVAL_MS))
                scheduleHeartbeatCheck(HEARTBEAT_INTERVAL_MS)
            }
            if (tool == "UPDATE_SELF" && prefs.getBoolean("updater_install_after_report", false)) {
                prefs.edit().putBoolean("updater_install_after_report", false).apply()
                val installStatus = UpdateManager.installDownloadedUpdate(applicationContext)
                prefs.edit().putString("updater_status",
                    prefs.getString("updater_status", "").orEmpty() + "\n" + installStatus).apply()
                recordEvent(System.currentTimeMillis(), "UPDATER_INSTALL_AFTER_REPORT", CHATGPT_PACKAGE,
                    "id=" + requestId + " installer_started=" + installStatus.startsWith("Android's installer"))
            }
            return
        }

        // If the exact payload is still in the composer after the grace period,
        // ChatGPT did not consume it. Mark it NOT_SENT and retry only through the
        // positively labeled Send control. Never infer delivery from a click result.
        if (stage == "SEND_ATTEMPTED" && submittedAt > 0L &&
            System.currentTimeMillis() - submittedAt > 10000L &&
            composerText.filterNot { it.isWhitespace() } ==
                result.filterNot { it.isWhitespace() }) {
            prefs.edit()
                .putString("pending_action_stage", "DRAFT_SET")
                .putString("pending_action_verification_state", "NOT_SENT")
                .remove("pending_action_submit_time")
                .apply()
            recordEvent(System.currentTimeMillis(), "ACTION_SEND_NOT_SENT_CONFIRMED",
                CHATGPT_PACKAGE, "id=" + requestId + " reason=EXACT_RESULT_REMAINS_IN_COMPOSER")
            schedulePendingSend(1200L)
            return
        }

        // Empty composer without the exact message in the conversation is
        // ambiguous. Preserve the pending record and never replay automatically.
        if (stage == "SEND_ATTEMPTED" && submittedAt > 0L &&
            System.currentTimeMillis() - submittedAt > 10000L &&
            composerText.isBlank() &&
            prefs.getString("pending_action_verification_state", "") != "UNCERTAIN") {
            prefs.edit().putString("pending_action_verification_state", "UNCERTAIN").apply()
            recordEvent(System.currentTimeMillis(), "ACTION_SEND_STATE_UNCERTAIN",
                CHATGPT_PACKAGE, "id=" + requestId +
                    " composer_empty=true exact_result_visible=false retry_blocked=true")
        }
    }

    // Return a privacy-minimized diagnostic bundle directly to the current ChatGPT
    // conversation. Never include captured conversation text or accessibility node text.
    private fun buildDeviceStatusResult(requestId: String): String {
        val battery = registerReceiver(null, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED))
        val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val batteryPercent = if (level >= 0 && scale > 0) (level * 100 / scale) else {
            val manager = getSystemService(BATTERY_SERVICE) as BatteryManager
            manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        }
        val batteryStatus = battery?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = batteryStatus == BatteryManager.BATTERY_STATUS_CHARGING ||
            batteryStatus == BatteryManager.BATTERY_STATUS_FULL
        val interactive = (getSystemService(POWER_SERVICE) as PowerManager).isInteractive
        return buildString {
            append("ODIN_RESULT id=").append(requestId).append(" tool=DEVICE_STATUS")
            append(" model=").append(Build.MODEL.replace(Regex("\\s+"), "_"))
            append(" android=").append(Build.VERSION.RELEASE)
            append(" api=").append(Build.VERSION.SDK_INT)
            append(" battery_pct=").append(batteryPercent)
            append(" charging=").append(charging)
            append(" screen_interactive=").append(interactive)
            append(" uptime_seconds=").append(SystemClock.elapsedRealtime() / 1000L)
        }
    }

    private fun buildDiagnosticsResult(requestId: String): String {
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        val actionHistory = prefs.getString("action_history", "").orEmpty()
            .lines().filter { it.isNotBlank() }.takeLast(40).joinToString("\n")
        val payloadBytes = listOf("latest_text", "latest_meta", "latest_nodes")
            .sumOf { key -> prefs.getString(key, "").orEmpty().toByteArray(Charsets.UTF_8).size }
        val pendingId = prefs.getString("pending_action_id", null)
        val report = buildString {
            append("Odin diagnostics\n")
            append("Snapshot note: this report is assembled before its own message is delivered; its own delivery events appear in the next report.\n")
            append("Heartbeat enabled: ").append(prefs.getBoolean("heartbeat_enabled", true)).append('\n')
            append("Heartbeat due: ").append(prefs.getBoolean("heartbeat_due", false)).append('\n')
            append("Heartbeat last verified: ").append(
                if (prefs.getLong("heartbeat_last_verified_time", 0L) > 0L)
                    formatTimestamp(prefs.getLong("heartbeat_last_verified_time", 0L)) else "never"
            ).append('\n')
            append("Heartbeat next due: ").append(
                if (prefs.getLong("heartbeat_next_due_time", 0L) > 0L)
                    formatTimestamp(prefs.getLong("heartbeat_next_due_time", 0L)) else "not scheduled"
            ).append('\n')
            append("Context handoff pending: ").append(prefs.getBoolean("context_handoff_pending", false)).append('\n')
            append("Context handoff retries: ").append(prefs.getInt("context_handoff_retry_count", 0)).append('\n')
            append("Monitoring: ").append(if (prefs.getBoolean(KEY_MONITORING_PAUSED, false)) "PAUSED" else "RUNNING").append('\n')
            append("Service enabled: ").append(isEnabled(this@ChatGptAccessibilityService)).append('\n')
            append("ChatGPT events: ").append(prefs.getInt("chatgpt_event_count", 0)).append('\n')
            append("Coalesced callbacks: ").append(prefs.getInt("coalesced_event_count", 0)).append('\n')
            append("Other-app events: ").append(prefs.getInt("other_event_count", 0)).append('\n')
            append("Unique captures: ").append(prefs.getInt("capture_count", 0)).append('\n')
            append("Duplicate captures skipped: ").append(prefs.getInt("duplicate_capture_count", 0)).append('\n')
            append("No active root: ").append(prefs.getInt("no_active_root_count", 0)).append('\n')
            append("Rejected non-ChatGPT roots: ").append(prefs.getInt("rejected_root_count", 0)).append('\n')
            append("Capture payload storage bytes (size only): ").append(payloadBytes).append('\n')
            append("Pending action id: ").append(pendingId ?: "none").append('\n')
            append("Pending action tool: ").append(if (pendingId != null) prefs.getString("pending_action_tool", "unknown") else "none").append('\n')
            append("Pending action stage: ").append(if (pendingId != null) prefs.getString("pending_action_stage", "unknown") else "none").append('\n')
            append("Pending action age ms: ").append(
                if (pendingId != null && prefs.getLong("pending_action_detected_time", 0L) > 0L)
                    System.currentTimeMillis() - prefs.getLong("pending_action_detected_time", 0L) else -1L
            ).append('\n')
            append("Last send attempt age ms: ").append(
                if (pendingId != null && prefs.getLong("pending_action_last_attempt", 0L) > 0L)
                    System.currentTimeMillis() - prefs.getLong("pending_action_last_attempt", 0L) else -1L
            ).append('\n')
            append("Send callback currently queued: ").append(pendingSendRunnable != null).append('\n')
            append("Recent action history (no captured conversation text):\n")
            append(actionHistory.ifBlank { "(empty)" })
        }
        return ("ODIN_RESULT id=" + requestId + " tool=DIAGNOSTICS\n" + report).take(10000)
    }


    // Deliver updater status through the guarded composer/send pipeline.
    // Installation is deferred until the status message is verified as sent.
    private fun queueUpdaterResult(requestId: String, result: String) {
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        if (prefs.getString("pending_action_id", null) != null) {
            prefs.edit().putString("updater_status_delivery", "WAITING_FOR_EXISTING_ACTION").apply()
            recordEvent(System.currentTimeMillis(), "UPDATER_RESULT_WAITING", CHATGPT_PACKAGE,
                "id=" + requestId + " reason=ANOTHER_ACTION_PENDING")
            return
        }
        if (prefs.getBoolean("context_handoff_pending", false)) {
            prefs.edit()
                .putString("pending_action_id", requestId)
                .putString("pending_action_result", result)
                .putString("pending_action_tool", "UPDATE_SELF")
                .putString("pending_action_stage", "WAITING_NEW_CHAT")
                .putString("updater_status_delivery", "WAITING_NEW_CHAT")
                .apply()
            return
        }
        val root = rootInActiveWindow
        if (root == null || root.packageName?.toString() != CHATGPT_PACKAGE) {
            root?.recycle()
            prefs.edit().putString("updater_status_delivery", "WAITING_FOR_CHATGPT_ROOT").apply()
            recordEvent(System.currentTimeMillis(), "UPDATER_RESULT_WAITING", CHATGPT_PACKAGE,
                "id=" + requestId + " reason=CHATGPT_ROOT_UNAVAILABLE")
            return
        }
        val composer = findNode(root) { it.isEditable }
        if (composer == null) {
            prefs.edit().putString("updater_status_delivery", "WAITING_FOR_COMPOSER").apply()
            recordEvent(System.currentTimeMillis(), "UPDATER_RESULT_WAITING", CHATGPT_PACKAGE,
                "id=" + requestId + " reason=COMPOSER_NOT_FOUND")
            return
        }
        val draft = try { composer.text?.toString().orEmpty() } finally { composer.recycle() }
        if (draft.isNotBlank()) {
            prefs.edit().putString("updater_status_delivery", "BLOCKED_COMPOSER_NOT_EMPTY").apply()
            recordEvent(System.currentTimeMillis(), "UPDATER_RESULT_BLOCKED", CHATGPT_PACKAGE,
                "id=" + requestId + " reason=COMPOSER_NOT_EMPTY")
            return
        }
        prefs.edit()
            .putString("pending_action_id", requestId)
            .putString("pending_action_result", result)
            .putString("pending_action_tool", "UPDATE_SELF")
            .putString("pending_action_stage", "SETTING_DRAFT")
            .putLong("pending_action_detected_time", System.currentTimeMillis())
            .apply()
        val freshRoot = rootInActiveWindow
        if (freshRoot == null || freshRoot.packageName?.toString() != CHATGPT_PACKAGE) {
            freshRoot?.recycle()
            clearPendingAction()
            return
        }
        val freshComposer = findNode(freshRoot) { it.isEditable }
        if (freshComposer == null) {
            clearPendingAction()
            return
        }
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, result)
        }
        val inserted = try { freshComposer.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args) }
            finally { freshComposer.recycle() }
        if (!inserted) {
            clearPendingAction()
            prefs.edit().putString("updater_status_delivery", "INSERT_FAILED").apply()
            recordEvent(System.currentTimeMillis(), "UPDATER_RESULT_BLOCKED", CHATGPT_PACKAGE,
                "id=" + requestId + " reason=SET_TEXT_FAILED")
            return
        }
        prefs.edit()
            .putString("pending_action_stage", "DRAFT_SET")
            .putString("updater_status_delivery", "DRAFT_SET")
            .apply()
        recordEvent(System.currentTimeMillis(), "ACTION_RESULT_INSERTED", CHATGPT_PACKAGE,
            "id=" + requestId + " tool=UPDATE_SELF")
        schedulePendingSend(350L)
    }

    private fun processHermesAction(captured: String) {
        val match = Regex("(?:\\[\\[ODIN_ACTION:\\s*|(?:HERMES|ODIN)_ACTION:\\s*)(DEVICE_TIME|DEVICE_STATUS|DIAGNOSTICS|UPDATE_SELF)\\s+id=([A-Za-z0-9_-]{1,64})(?:\\s*\\]\\])?")
            .find(captured) ?: return
        val tool = match.groupValues[1]
        val requestId = match.groupValues[2]
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        if (tool == "UPDATE_SELF") {
            val processedIds = prefs.getString("processed_action_ids", "").orEmpty()
                .split(",").filter { it.isNotBlank() }.toMutableSet()
            if (requestId in processedIds ||
                prefs.getString("updater_request_id", null) == requestId) return
            if (isAssistantGenerating()) return
            prefs.edit()
                .putString("updater_request_id", requestId)
                .putString("updater_phase", "CHECKING_RELEASE")
                .putLong("updater_request_time", System.currentTimeMillis())
                .apply()
            recordEvent(System.currentTimeMillis(), "UPDATER_CHECK_REQUESTED", CHATGPT_PACKAGE,
                "id=" + requestId + " source=explicit_chat_action")
            UpdateManager.checkForUpdate(applicationContext) { result ->
                val latest = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                val phase = if (result.updateReady) "DOWNLOADED_AND_VERIFIED" else
                    if (result.message.contains("up to date", true)) "UP_TO_DATE" else "CHECK_FAILED"
                val response = buildString {
                    append("ODIN_RESULT id=").append(requestId).append(" tool=UPDATE_SELF\n")
                    append("Check status: ").append(phase).append('\n')
                    append(result.message)
                    if (result.updateReady) {
                        append("\nInstallation: Odin will open Android's installer after this status is sent. ")
                        append("You must confirm installation in Android.")
                    }
                }
                latest.edit()
                    .putString("updater_status", result.message)
                    .putString("updater_phase", phase)
                    .putLong("updater_last_check_time", System.currentTimeMillis())
                    .putBoolean("updater_install_after_report", result.updateReady)
                    .putString("updater_initial_report_id", requestId)
                    .putString("updater_initial_report_text", response)
                    .putBoolean("updater_initial_report_pending", true)
                    .apply()
                mainHandler.post {
                    if (latest.getString("pending_action_id", null) == null) {
                        queueUpdaterResult(requestId, response)
                        if (latest.getString("pending_action_id", null) == requestId) {
                            latest.edit().putBoolean("updater_initial_report_pending", false).apply()
                        }
                    }
                }
                recordEvent(System.currentTimeMillis(), "UPDATER_CHECK_FINISHED", CHATGPT_PACKAGE,
                    "id=" + requestId + " update_ready=" + result.updateReady + " response_queued=true")
            }
            rememberProcessedAction(requestId)
            return
        }
        val processed = prefs.getString("processed_action_ids", "").orEmpty()
            .split(",").filter { it.isNotBlank() }.toMutableSet()
        if (requestId in processed ||
            prefs.getString("pending_action_id", null) == requestId
        ) return

        // The action marker can become visible before ChatGPT finishes streaming.
        // Leave it unconsumed; later accessibility events will retry after Stop disappears.
        if (isAssistantGenerating()) {
            if (prefs.getString("last_action_waiting_generation_id", null) != requestId) {
                prefs.edit().putString("last_action_waiting_generation_id", requestId).apply()
                recordEvent(System.currentTimeMillis(), "ACTION_WAITING_FOR_ASSISTANT_COMPLETE",
                    CHATGPT_PACKAGE, "id=" + requestId + " reason=ASSISTANT_STILL_GENERATING")
            }
            return
        }
        prefs.edit().remove("last_action_waiting_generation_id").apply()

        // Record the first moment this action becomes visible to Accessibility.
        // This is the practical start point for latency measurement; it may be
        // slightly later than the assistant's message-emission time.
        val detectedAt = System.currentTimeMillis()
        prefs.edit().putLong("pending_action_detected_time", detectedAt).apply()
        recordEvent(detectedAt, "ACTION_DETECTED", CHATGPT_PACKAGE,
            "id=" + requestId + " tool=" + tool)

        // If ChatGPT has reached its context limit, do not write into the old
        // conversation. Persist the exact result and wait for the new-chat handoff.
        val result = when (tool) {
            "DEVICE_TIME" -> "ODIN_RESULT id=" + requestId +
                " tool=DEVICE_TIME value=" + formatTimestamp(System.currentTimeMillis())
            "DEVICE_STATUS" -> buildDeviceStatusResult(requestId)
            "DIAGNOSTICS" -> buildDiagnosticsResult(requestId)
            else -> return
        }
        // Once the exact context-limit UI has been identified, never paste an
        // action result into the old conversation, even while the click is pending
        // or ChatGPT has not completed the transition yet.
        if (prefs.getBoolean("context_handoff_pending", false)) {
            prefs.edit()
                .putString("pending_action_id", requestId)
                .putString("pending_action_result", result)
                .putString("pending_action_tool", tool)
                .putString("pending_action_stage", "WAITING_NEW_CHAT")
                .apply()
            recordEvent(System.currentTimeMillis(), "ACTION_WAITING_NEW_CHAT", CHATGPT_PACKAGE,
                "id=" + requestId + " result_saved=true")
            return
        } else if (prefs.getBoolean("context_handoff_pending", false)) {
            prefs.edit()
                .putBoolean("context_handoff_pending", false)
                .putBoolean("context_handoff_action_clicked", false)
                .remove("context_handoff_click_time")
                .apply()
        }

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

        // Save intent before mutating the composer; a service restart can recover this stage.
        prefs.edit().putString("pending_action_id", requestId)
            .putString("pending_action_result", result)
            .putString("pending_action_tool", tool)
            .putString("pending_action_stage", "SETTING_DRAFT").apply()
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, result)
        }
        val textSet = try {
            composer.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        } finally {
            composer.recycle()
        }
        if (!textSet) {
            clearPendingAction()
            // Keep the request ID unprocessed so a later event can retry.
            recordEvent(System.currentTimeMillis(), "ACTION_RETRY_PENDING", CHATGPT_PACKAGE,
                "id=" + requestId + " reason=SET_TEXT_FAILED")
            return
        }

        prefs.edit().putString("pending_action_stage", "DRAFT_SET").apply()
        recordEvent(System.currentTimeMillis(), "ACTION_RESULT_INSERTED", CHATGPT_PACKAGE,
            "id=" + requestId + " tool=" + tool + " draft_saved=true")
        schedulePendingSend(350L)

    }


    // Restore a saved action result into the new conversation after ChatGPT's
    // exact context-limit transition. Never paste into the old transcript.
    private fun resumePendingContextHandoff(captured: String) {
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        if (!prefs.getBoolean("context_handoff_pending", false) ||
            !prefs.getBoolean("context_handoff_action_clicked", false)) return

        // If no tool result was waiting when the context barrier appeared, create
        // a generic continuation job so the new chat still receives resume-odin.
        if (prefs.getString("pending_action_stage", "") != "WAITING_NEW_CHAT") {
            if (prefs.getString("pending_action_id", null) != null) return
            val requestId = "resume-odin-" + System.currentTimeMillis()
            val snapshot = prefs.getString("context_handoff_snapshot", "").orEmpty()
            val continuation = buildString {
                append("resume-odin\n\n")
                append("The previous ChatGPT conversation reached its context limit. Continue the user's active task using this partial snapshot of the visible conversation. Older messages may be missing.\n\n")
                append("ODIN_CONTEXT_SNAPSHOT\n")
                append(snapshot)
            }
            prefs.edit()
                .putString("pending_action_id", requestId)
                .putString("pending_action_result", continuation)
                .putString("pending_action_tool", "CONTEXT_RESUME")
                .putString("pending_action_stage", "WAITING_NEW_CHAT")
                .putLong("pending_action_detected_time", System.currentTimeMillis())
                .apply()
            recordEvent(System.currentTimeMillis(), "CONTEXT_RESUME_QUEUED", CHATGPT_PACKAGE,
                "id=" + requestId + " snapshot_chars=" + snapshot.length)
        }

        val id = prefs.getString("pending_action_id", null) ?: return
        val result = prefs.getString("pending_action_result", null) ?: return
        val tool = prefs.getString("pending_action_tool", "DEVICE_TIME").orEmpty()
        val clickedAt = prefs.getLong("context_handoff_click_time", 0L)
        if (clickedAt <= 0L || System.currentTimeMillis() - clickedAt < 1200L) return
        if (isAssistantGenerating()) {
            recordEvent(System.currentTimeMillis(), "CONTEXT_HANDOFF_WAITING", CHATGPT_PACKAGE,
                "id=" + id + " reason=NEW_CHAT_ASSISTANT_STILL_GENERATING")
            return
        }

        val oldActionId = prefs.getString("context_handoff_old_action_id", "").orEmpty()
        if (oldActionId.isNotBlank() &&
            Regex("(?:HERMES|ODIN)_ACTION: (?:DEVICE_TIME|DEVICE_STATUS|DIAGNOSTICS|UPDATE_SELF)\\s+id=" +
                Regex.escape(oldActionId)).containsMatchIn(captured)) return
        if (captured.contains("continue in a new chat", ignoreCase = true)) return

        val continuationDraft = if (tool == "CONTEXT_RESUME") {
            result
        } else {
            val snapshotBudget = (12000 - result.length - 600).coerceAtLeast(0)
            val snapshot = prefs.getString("context_handoff_snapshot", "").orEmpty().takeLast(snapshotBudget)
            buildString {
                append("resume-odin\n\n")
                append("The previous ChatGPT conversation reached its context limit. Continue the user's active task using this partial snapshot of the visible conversation. Older messages may be missing.\n\n")
                append("ODIN_CONTEXT_SNAPSHOT\n")
                append(snapshot)
                append("\n\nPending Odin operation result:\n")
                append(result)
            }
        }

        val root = rootInActiveWindow ?: return
        if (root.packageName?.toString() != CHATGPT_PACKAGE) {
            root.recycle()
            return
        }
        val composer = findNode(root) { it.isEditable } ?: return
        val existingDraft = try { composer.text?.toString().orEmpty() } finally { composer.recycle() }
        if (existingDraft.isNotBlank()) {
            if (existingDraft.filterNot { it.isWhitespace() } ==
                continuationDraft.filterNot { it.isWhitespace() }) {
                prefs.edit()
                    .putString("pending_action_stage", "DRAFT_SET")
                    .putBoolean("context_handoff_pending", false)
                    .remove("context_handoff_snapshot")
                    .remove("context_handoff_old_action_id")
                    .apply()
                recordEvent(System.currentTimeMillis(), "CONTEXT_HANDOFF_DRAFT_RECOVERED", CHATGPT_PACKAGE,
                    "id=" + id + " existing_draft_matches_saved_continuation=true")
                return
            }
            recordEvent(System.currentTimeMillis(), "CONTEXT_HANDOFF_WAITING", CHATGPT_PACKAGE,
                "id=" + id + " reason=NEW_CHAT_COMPOSER_NOT_EMPTY")
            return
        }

        val freshRoot = rootInActiveWindow ?: return
        if (freshRoot.packageName?.toString() != CHATGPT_PACKAGE) {
            freshRoot.recycle()
            return
        }
        val freshComposer = findNode(freshRoot) { it.isEditable } ?: return
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, continuationDraft)
        }
        val inserted = try {
            freshComposer.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        } finally {
            freshComposer.recycle()
        }
        if (inserted) {
            prefs.edit()
                .putString("pending_action_stage", "DRAFT_SET")
                .putBoolean("context_handoff_pending", false)
                .remove("context_handoff_snapshot")
                .remove("context_handoff_old_action_id")
                .apply()
            recordEvent(System.currentTimeMillis(), "CONTEXT_HANDOFF_NEW_CHAT_READY", CHATGPT_PACKAGE,
                "id=" + id + " old_marker_absent=true continuation=resume-odin")
            recordEvent(System.currentTimeMillis(), "ACTION_RESULT_INSERTED", CHATGPT_PACKAGE,
                "id=" + id + " tool=" + tool + " destination=new_chat continuation=resume-odin")
        } else {
            recordEvent(System.currentTimeMillis(), "CONTEXT_HANDOFF_WAITING", CHATGPT_PACKAGE,
                "id=" + id + " reason=RESULT_INSERT_FAILED")
        }
    }

    // Resolve an interrupted SET_TEXT operation before any send attempt.
    private fun recoverPendingDraft(delayMs: Long) {
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        if (prefs.getString("pending_action_stage", "") != "SETTING_DRAFT") return
        val id = prefs.getString("pending_action_id", null) ?: return
        val result = prefs.getString("pending_action_result", null) ?: return
        val root = rootInActiveWindow ?: return
        if (root.packageName?.toString() != CHATGPT_PACKAGE) {
            root.recycle()
            return
        }
        val composer = findNode(root) { it.isEditable } ?: return
        val draft = try { composer.text?.toString().orEmpty() } finally { composer.recycle() }
        val compactDraft = draft.filterNot { it.isWhitespace() }
        val compactResult = result.filterNot { it.isWhitespace() }
        when {
            compactDraft == compactResult -> {
                prefs.edit().putString("pending_action_stage", "DRAFT_SET").apply()
                recordEvent(System.currentTimeMillis(), "ACTION_DRAFT_RECOVERED", CHATGPT_PACKAGE,
                    "id=$id result_matches_composer=true")
                schedulePendingSend(delayMs)
            }
            draft.isBlank() -> {
                clearPendingAction()
                recordEvent(System.currentTimeMillis(), "ACTION_DRAFT_RECOVERY_RETRY", CHATGPT_PACKAGE,
                    "id=$id reason=RESULT_NOT_PRESENT")
            }
            else -> {
                rememberProcessedAction(id)
                clearPendingAction()
                recordEvent(System.currentTimeMillis(), "ACTION_BLOCKED", CHATGPT_PACKAGE,
                    "id=$id reason=RECOVERY_FOUND_DIFFERENT_DRAFT")
            }
        }
    }

    // Keep an Odin result durable when the user has another draft in the composer.
    // Resume only after the composer becomes empty or already contains this exact result.
    private fun recoverBlockedPendingDraft() {
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        if (prefs.getString("pending_action_stage", "") != "BLOCKED_USER_DRAFT") return
        val id = prefs.getString("pending_action_id", null) ?: return
        val result = prefs.getString("pending_action_result", null) ?: return
        val root = rootInActiveWindow ?: return
        if (root.packageName?.toString() != CHATGPT_PACKAGE) {
            root.recycle()
            return
        }
        val composer = findNode(root) { it.isEditable } ?: return
        val draft = try { composer.text?.toString().orEmpty() } finally { composer.recycle() }
        val compactDraft = draft.filterNot { it.isWhitespace() }
        val compactResult = result.filterNot { it.isWhitespace() }
        if (compactDraft == compactResult) {
            prefs.edit().putString("pending_action_stage", "DRAFT_SET").apply()
            schedulePendingSend(350L)
        } else if (draft.isBlank()) {
            val freshRoot = rootInActiveWindow ?: return
            if (freshRoot.packageName?.toString() != CHATGPT_PACKAGE) {
                freshRoot.recycle()
                return
            }
            val freshComposer = findNode(freshRoot) { it.isEditable } ?: return
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, result)
            }
            val inserted = try { freshComposer.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args) }
                finally { freshComposer.recycle() }
            if (inserted) {
                prefs.edit().putString("pending_action_stage", "DRAFT_SET").apply()
                recordEvent(System.currentTimeMillis(), "ACTION_DRAFT_RECOVERED", CHATGPT_PACKAGE,
                    "id=" + id + " reason=COMPOSER_BECAME_EMPTY saved_result_restored=true")
                schedulePendingSend(350L)
            }
        }
    }

    private fun deferPendingSend(id: String, reason: String) {
        recordEvent(System.currentTimeMillis(), "ACTION_SEND_RETRY_WAITING", CHATGPT_PACKAGE,
            "id=" + id + " reason=" + reason)
        // A missing/temporarily disabled Send control must not strand the saved draft.
        // Retry conservatively; SEND_ATTEMPTED is still never replayed automatically.
        schedulePendingSend(1000L)
    }

    // Re-schedule a saved draft after a service reconnect or a fresh ChatGPT event.
    // SEND_ATTEMPTED is never replayed automatically, preventing duplicate messages.
    private fun schedulePendingSend(delayMs: Long) {
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        val id = prefs.getString("pending_action_id", null) ?: return
        val result = prefs.getString("pending_action_result", null) ?: return
        val stage = prefs.getString("pending_action_stage", "DRAFT_SET")
        if (stage != "DRAFT_SET") return

        // Accessibility events arrive in bursts. Keep one queued send callback
        // per pending action instead of stacking one callback per event.
        if (scheduledPendingSendId == id && pendingSendRunnable != null) return
        pendingSendRunnable?.let(mainHandler::removeCallbacks)
        scheduledPendingSendId = id
        recordEvent(System.currentTimeMillis(), "ACTION_SEND_SCHEDULED", CHATGPT_PACKAGE,
            "id=" + id + " delay_ms=" + delayMs)

        lateinit var task: Runnable
        task = Runnable {
            if (pendingSendRunnable === task) {
                pendingSendRunnable = null
                scheduledPendingSendId = null
            }
            if (!prefs.getBoolean(KEY_MONITORING_PAUSED, false) &&
                prefs.getString("pending_action_id", null) == id &&
                prefs.getString("pending_action_stage", "DRAFT_SET") == "DRAFT_SET") {
                recordEvent(System.currentTimeMillis(), "ACTION_SEND_CALLBACK_STARTED", CHATGPT_PACKAGE,
                    "id=" + id)
                attemptPendingSend(id, result)
            } else {
                recordEvent(System.currentTimeMillis(), "ACTION_SEND_CALLBACK_SKIPPED", CHATGPT_PACKAGE,
                    "id=" + id + " reason=STATE_CHANGED_OR_PAUSED")
            }
        }
        pendingSendRunnable = task
        mainHandler.postDelayed(task, delayMs)
    }

    private fun scheduleHeartbeatCheck(delayMs: Long? = null) {
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        if (!prefs.contains("heartbeat_enabled")) {
            prefs.edit().putBoolean("heartbeat_enabled", true).apply()
        }
        if (!prefs.getBoolean("heartbeat_enabled", true)) return
        heartbeatRunnable?.let(mainHandler::removeCallbacks)
        val now = System.currentTimeMillis()
        var dueAt = prefs.getLong("heartbeat_next_due_time", 0L)
        if (dueAt <= 0L) {
            dueAt = now + HEARTBEAT_INTERVAL_MS
            prefs.edit().putLong("heartbeat_next_due_time", dueAt).apply()
        }
        val delay = delayMs ?: (dueAt - now).coerceAtLeast(1000L)
        lateinit var task: Runnable
        task = Runnable {
            if (heartbeatRunnable === task) heartbeatRunnable = null
            if (prefs.getBoolean(KEY_MONITORING_PAUSED, false)) {
                scheduleHeartbeatCheck(60_000L)
                return@Runnable
            }
            trySendHeartbeatIfDue()
            val pendingTool = prefs.getString("pending_action_tool", "")
            val nextDue = prefs.getLong("heartbeat_next_due_time", 0L)
            val nextDelay = if (pendingTool == "HEARTBEAT" || nextDue <= System.currentTimeMillis()) {
                60_000L
            } else {
                (nextDue - System.currentTimeMillis()).coerceAtLeast(1000L)
            }
            scheduleHeartbeatCheck(nextDelay)
        }
        heartbeatRunnable = task
        mainHandler.postDelayed(task, delay.coerceAtLeast(1000L))
    }

    private fun trySendHeartbeatIfDue() {
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        if (prefs.getBoolean(KEY_MONITORING_PAUSED, false) ||
            !prefs.getBoolean("heartbeat_enabled", true)) return
        val now = System.currentTimeMillis()
        var dueAt = prefs.getLong("heartbeat_next_due_time", 0L)
        if (dueAt <= 0L) {
            dueAt = now + HEARTBEAT_INTERVAL_MS
            prefs.edit().putLong("heartbeat_next_due_time", dueAt).apply()
            return
        }
        if (now < dueAt) return
        prefs.edit().putBoolean("heartbeat_due", true).apply()
        fun defer(reason: String) {
            if (prefs.getString("heartbeat_last_defer_reason", "") != reason) {
                prefs.edit().putString("heartbeat_last_defer_reason", reason).apply()
                recordEvent(System.currentTimeMillis(), "HEARTBEAT_DEFERRED", CHATGPT_PACKAGE,
                    "reason=" + reason)
            }
        }
        if (prefs.getString("pending_action_id", null) != null) {
            defer("ANOTHER_ACTION_PENDING")
            return
        }
        if (prefs.getBoolean("context_handoff_pending", false)) {
            defer("CONTEXT_HANDOFF_PENDING")
            return
        }
        if (isAssistantGenerating()) {
            defer("ASSISTANT_STILL_GENERATING")
            return
        }
        val root = rootInActiveWindow
        if (root == null || root.packageName?.toString() != CHATGPT_PACKAGE) {
            root?.recycle()
            defer("CHATGPT_NOT_FOREGROUND")
            return
        }
        val composer = findNode(root) { it.isEditable }
        if (composer == null) {
            defer("COMPOSER_NOT_FOUND")
            return
        }
        val draft = try { composer.text?.toString().orEmpty() } finally { composer.recycle() }
        if (draft.isNotBlank()) {
            defer("COMPOSER_NOT_EMPTY")
            return
        }
        val requestId = "heartbeat-" + now
        val message = "ODIN_HEARTBEAT id=" + requestId +
            " status=RUNNING time=" + formatTimestamp(now) + " monitoring=ACTIVE"
        prefs.edit()
            .putString("pending_action_id", requestId)
            .putString("pending_action_result", message)
            .putString("pending_action_tool", "HEARTBEAT")
            .putString("pending_action_stage", "SETTING_DRAFT")
            .putLong("pending_action_detected_time", now)
            .apply()
        val freshRoot = rootInActiveWindow
        if (freshRoot == null || freshRoot.packageName?.toString() != CHATGPT_PACKAGE) {
            freshRoot?.recycle()
            clearPendingAction()
            defer("CHATGPT_ROOT_LOST")
            return
        }
        val freshComposer = findNode(freshRoot) { it.isEditable }
        if (freshComposer == null) {
            clearPendingAction()
            defer("COMPOSER_DISAPPEARED")
            return
        }
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, message)
        }
        val inserted = try { freshComposer.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args) }
            finally { freshComposer.recycle() }
        if (!inserted) {
            clearPendingAction()
            defer("SET_TEXT_FAILED")
            return
        }
        prefs.edit().putString("pending_action_stage", "DRAFT_SET").apply()
        recordEvent(System.currentTimeMillis(), "HEARTBEAT_DRAFT_INSERTED", CHATGPT_PACKAGE,
            "id=" + requestId + " interval_ms=" + HEARTBEAT_INTERVAL_MS)
        schedulePendingSend(350L)
    }

    private fun scheduleContextHandoffRetry() {
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        if (!prefs.getBoolean("context_handoff_pending", false) ||
            prefs.getBoolean(KEY_MONITORING_PAUSED, false)) {
            contextHandoffRetryRunnable?.let(mainHandler::removeCallbacks)
            contextHandoffRetryRunnable = null
            return
        }
        if (contextHandoffRetryRunnable != null) return
        lateinit var task: Runnable
        task = Runnable {
            if (contextHandoffRetryRunnable === task) contextHandoffRetryRunnable = null
            if (!prefs.getBoolean("context_handoff_pending", false) ||
                prefs.getBoolean(KEY_MONITORING_PAUSED, false)) return@Runnable
            val attempts = prefs.getInt("context_handoff_retry_count", 0)
            if (attempts >= MAX_CONTEXT_HANDOFF_RETRIES) {
                recordEvent(System.currentTimeMillis(), "CONTEXT_CONTINUE_RETRY_LIMIT",
                    CHATGPT_PACKAGE, "attempts=" + attempts)
                return@Runnable
            }
            prefs.edit().putInt("context_handoff_retry_count", attempts + 1).apply()
            processContextLimitContinuation("")
            scheduleContextHandoffRetry()
        }
        contextHandoffRetryRunnable = task
        mainHandler.postDelayed(task, CONTEXT_HANDOFF_RETRY_DELAY_MS)
    }

    override fun onDestroy() {
        pendingSendRunnable?.let(mainHandler::removeCallbacks)
        heartbeatRunnable?.let(mainHandler::removeCallbacks)
        contextHandoffRetryRunnable?.let(mainHandler::removeCallbacks)
        pendingSendRunnable = null
        heartbeatRunnable = null
        contextHandoffRetryRunnable = null
        scheduledPendingSendId = null
        super.onDestroy()
    }

    private fun attemptPendingSend(id: String, result: String) {
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        if (prefs.getString("pending_action_id", null) != id ||
            prefs.getString("pending_action_stage", "DRAFT_SET") != "DRAFT_SET") return
        val now = System.currentTimeMillis()
        if (now - prefs.getLong("pending_action_last_attempt", 0L) < 1000L) {
            recordEvent(now, "ACTION_SEND_ATTEMPT_SKIPPED", CHATGPT_PACKAGE,
                "id=" + id + " reason=THROTTLED")
            return
        }
        prefs.edit().putLong("pending_action_last_attempt", now).apply()
        recordEvent(now, "ACTION_SEND_ATTEMPT_STARTED", CHATGPT_PACKAGE,
            "id=" + id + " stage=" + prefs.getString("pending_action_stage", "unknown"))

        if (isAssistantGenerating()) {
            deferPendingSend(id, "ASSISTANT_STILL_GENERATING")
            return
        }
        val root = rootInActiveWindow
        if (root == null || root.packageName?.toString() != CHATGPT_PACKAGE) {
            root?.recycle()
            deferPendingSend(id, "CHATGPT_ROOT_UNAVAILABLE")
            return
        }
        val composer = findNode(root) { it.isEditable }
        if (composer == null) {
            deferPendingSend(id, "COMPOSER_NOT_FOUND")
            return
        }
        val bounds = Rect()
        val draft = try {
            composer.getBoundsInScreen(bounds)
            composer.text?.toString().orEmpty()
        } finally {
            composer.recycle()
        }

        val normalizedDraft = draft.filterNot { it.isWhitespace() }
        val normalizedResult = result.filterNot { it.isWhitespace() }
        if (normalizedDraft != normalizedResult) {
            if (draft.isBlank()) {
                deferPendingSend(id, "COMPOSER_EMPTY_AWAITING_VERIFICATION")
            } else {
                prefs.edit()
                    .putString("pending_action_stage", "BLOCKED_USER_DRAFT")
                    .putString("pending_action_verification_state", "BLOCKED_BY_USER_DRAFT")
                    .apply()
                recordEvent(now, "ACTION_BLOCKED", CHATGPT_PACKAGE,
                    "id=$id reason=DRAFT_MODIFIED_BY_USER saved_result_preserved=true")
            }
            return
        }

        val sendRoot = rootInActiveWindow
        if (sendRoot == null || sendRoot.packageName?.toString() != CHATGPT_PACKAGE) {
            sendRoot?.recycle()
            deferPendingSend(id, "SEND_ROOT_UNAVAILABLE")
            return
        }
        val density = resources.displayMetrics.density
        val candidates = ArrayList<Pair<AccessibilityNodeInfo, Rect>>()
        var disabledSendControlVisible = false
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(sendRoot)
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            if (node.packageName?.toString() == CHATGPT_PACKAGE) {
                if (node.isClickable && node.isVisibleToUser && !node.isEditable) {
                    val b = Rect()
                    node.getBoundsInScreen(b)
                    val label = (node.contentDescription?.toString() ?: node.text?.toString())
                        ?.trim()?.lowercase(Locale.ROOT).orEmpty()
                    val labelled = label in setOf("send", "send message", "send prompt")
                    val promotional = label.contains("upgrade") || label.contains("try pro") ||
                        label.contains("bring astra") || label.contains("full access")
                    if (labelled && !node.isEnabled) disabledSendControlVisible = true
                    // Fail closed: never infer that an unlabeled nearby icon is Send.
                    // Discard/stop/attachment controls can occupy the same composer area.
                    // Only an explicitly accessibility-labeled Send control is eligible.
                    if (!promotional && labelled && node.isEnabled) {
                        candidates.add(Pair(node, b))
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
            if (candidates.none { it.first === node }) node.recycle()
        }

        // No geometric fallback: if the exact Send label is unavailable, wait.
        val selected = candidates.firstOrNull { pair ->
            val label = (pair.first.contentDescription?.toString() ?: pair.first.text?.toString())
                ?.trim()?.lowercase(Locale.ROOT).orEmpty()
            label in setOf("send", "send message", "send prompt")
        }
        if (selected == null) {
            deferPendingSend(id, if (disabledSendControlVisible) "SEND_CONTROL_DISABLED" else
                "NO_SEND_CONTROL composerBounds=" + bounds.flattenToString())
            return
        }

        // Persist before the click. If the service dies during the click, verify only,
        // never replay a possibly successful send.
        prefs.edit().putString("pending_action_stage", "SEND_ATTEMPTED").apply()
        val click = try {
            selected.first.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        } finally {
            candidates.forEach { it.first.recycle() }
        }
        // Never gesture-tap a coordinate after the labeled control rejects
        // ACTION_CLICK. Leave the draft intact for safe recovery instead.
        val gesture = false
        val submitted = click
        recordEvent(System.currentTimeMillis(), "ACTION_SEND_CLICK_RESULT", CHATGPT_PACKAGE,
            "id=" + id + " accessibility_click=" + click + " gesture_dispatched=" + gesture +
                " submitted=" + submitted + " candidate_count=" + candidates.size)
        if (!submitted) {
            prefs.edit().putString("pending_action_stage", "DRAFT_SET").apply()
            deferPendingSend(id, "CLICK_AND_GESTURE_REJECTED candidates=" + candidates.size)
        } else {
            prefs.edit().putLong("pending_action_submit_time", System.currentTimeMillis()).apply()
            recordEvent(System.currentTimeMillis(), "ACTION_SUBMIT_TRIGGERED_WAITING_VERIFY",
                CHATGPT_PACKAGE, "id=$id method=" + (if (click) "ACCESSIBILITY_CLICK" else "GESTURE_TAP") +
                    " bounds=" + selected.second.flattenToString())
        }
    }

    private fun clearPendingAction() {
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit()
            .remove("pending_action_id").remove("pending_action_result")
            .remove("pending_action_tool").remove("pending_action_stage").remove("pending_action_submit_time")
            .remove("pending_action_last_attempt")
            .remove("pending_action_detected_time")
            .putBoolean("context_handoff_pending", false)
            .putBoolean("context_handoff_action_clicked", false)
            .putBoolean("context_continue_clicked", false)
            .remove("context_handoff_click_time").apply()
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
        val stamp = SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date(time))
        val entry = stamp + " | " + type + " | package=" + eventPackage + " | " + result
        val record = time.toString() + "\t" + entry
        val retentionCutoff = time - ROUTINE_RETENTION_MS
        val importantCutoff = time - IMPORTANT_RETENTION_MS

        fun isImportant(value: String): Boolean {
            val upper = value.uppercase(Locale.ROOT)
            return upper.contains("FAILED") || upper.contains("ERROR") ||
                upper.contains("UNCONFIRMED") || upper.contains("INTERRUPTED") ||
                upper.contains("NO_ACTIVE_ROOT") || upper.contains("REJECTED_ROOT")
        }
        fun loadRecords(key: String, legacyKey: String, limit: Int): MutableList<String> {
            val saved = prefs.getString(key, "").orEmpty()
            val records = saved.lines().filter { it.contains('\t') }.toMutableList()
            if (records.isEmpty()) {
                records.addAll(prefs.getString(legacyKey, "").orEmpty().lines()
                    .filter { it.isNotBlank() }
                    .map { time.toString() + "\t" + it })
            }
            val retained = records.filter { item ->
                val split = item.indexOf('\t')
                val timestamp = item.substring(0, split).toLongOrNull() ?: time
                val text = item.substring(split + 1)
                timestamp >= if (isImportant(text)) importantCutoff else retentionCutoff
            }.takeLast(limit).toMutableList()
            return retained
        }

        val eventRecords = loadRecords("event_history_records", "event_history", MAX_EVENT_RECORDS)
        val actionRecords = loadRecords("action_history_records", "action_history", MAX_ACTION_RECORDS)
        if (type.startsWith("ACTION_") || type.startsWith("CONTEXT_CONTINUE_") ||
            type.startsWith("CONTEXT_HANDOFF_") || type.startsWith("HEARTBEAT_")) {
            actionRecords.add(record)
        }
        eventRecords.add(record)

        fun removeOldestRoutine(records: MutableList<String>): Boolean {
            val index = records.indexOfFirst { item ->
                !isImportant(item.substringAfter('\t', item))
            }
            val removeIndex = if (index >= 0) index else if (records.isNotEmpty()) 0 else -1
            if (removeIndex < 0) return false
            records.removeAt(removeIndex)
            return true
        }
        while (eventRecords.size > MAX_EVENT_RECORDS) removeOldestRoutine(eventRecords)
        while (actionRecords.size > MAX_ACTION_RECORDS) removeOldestRoutine(actionRecords)

        // Enforce the storage budget on the diagnostic payload only. Pending actions,
        // processed IDs, monitoring state, and other operational state are never pruned.
        fun diagnosticBytes(): Int {
            val values = listOf(
                eventRecords.joinToString("\n"),
                actionRecords.joinToString("\n"),
                eventRecords.map { it.substringAfter('\t', it) }.joinToString("\n"),
                actionRecords.map { it.substringAfter('\t', it) }.joinToString("\n"),
                prefs.getString("latest_text", "").orEmpty(),
                prefs.getString("latest_meta", "").orEmpty(),
                prefs.getString("latest_nodes", "").orEmpty()
            )
            return values.sumOf { it.toByteArray(Charsets.UTF_8).size }
        }
        while (diagnosticBytes() > MAX_DIAGNOSTIC_STORAGE_BYTES &&
            (eventRecords.isNotEmpty() || actionRecords.isNotEmpty())) {
            val eventRoutine = eventRecords.indexOfFirst { !isImportant(it.substringAfter('\t', it)) }
            val actionRoutine = actionRecords.indexOfFirst { !isImportant(it.substringAfter('\t', it)) }
            when {
                eventRoutine >= 0 -> eventRecords.removeAt(eventRoutine)
                actionRoutine >= 0 -> actionRecords.removeAt(actionRoutine)
                eventRecords.isNotEmpty() -> eventRecords.removeAt(0)
                else -> actionRecords.removeAt(0)
            }
        }

        val eventDisplay = eventRecords.map { it.substringAfter('\t', it) }
        val actionDisplay = actionRecords.map { it.substringAfter('\t', it) }
        val edit = prefs.edit()
            .putString("event_history_records", eventRecords.joinToString("\n"))
            .putString("action_history_records", actionRecords.joinToString("\n"))
            .putString("event_history", eventDisplay.joinToString("\n"))
            .putString("action_history", actionDisplay.joinToString("\n"))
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
        private const val ACCESSIBILITY_BATCH_DELAY_MS = 180L
        private const val HEARTBEAT_INTERVAL_MS = 10L * 60L * 1000L
        private const val CONTEXT_HANDOFF_RETRY_DELAY_MS = 2000L
        private const val MAX_CONTEXT_HANDOFF_RETRIES = 20
        const val PREFS_NAME = "diagnostic"
        const val KEY_MONITORING_PAUSED = "monitoring_paused"
        private const val CHATGPT_PACKAGE = "com.openai.chatgpt"
        private const val MAX_NODES = 600
        private const val MAX_CHARS = 16000
        private const val MAX_NODE_REPORT_CHARS = 12000
        private const val MAX_EVENT_RECORDS = 200
        private const val MAX_ACTION_RECORDS = 100
        private const val MAX_DIAGNOSTIC_STORAGE_BYTES = 1024 * 1024
        private const val ROUTINE_RETENTION_MS = 7L * 24L * 60L * 60L * 1000L
        private const val IMPORTANT_RETENTION_MS = 30L * 24L * 60L * 60L * 1000L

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
