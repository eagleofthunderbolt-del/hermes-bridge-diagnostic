package org.hermes.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatHealthSignalsTest {
    @Test
    fun recognizesExplicitChatGptFailureMessages() {
        assertEquals(
            "CHATGPT_EXPLICIT_ERROR",
            ChatHealthSignals.classify("ChatGPT: Something went wrong. Please try again.")
        )
        assertEquals(
            "CHATGPT_EXPLICIT_ERROR",
            ChatHealthSignals.classify("Network error while generating response")
        )
        assertEquals(
            "CHATGPT_EXPLICIT_ERROR",
            ChatHealthSignals.classify("Request timed out")
        )
    }

    @Test
    fun ignoresNormalNotificationsAndUnrelatedUseOfGenericErrorWord() {
        assertNull(ChatHealthSignals.classify("ChatGPT finished answering your question"))
        assertNull(ChatHealthSignals.classify("You have a new message"))
        assertNull(ChatHealthSignals.classify("The word error appears in an ordinary message"))
        assertNull(ChatHealthSignals.classify(""))
    }

    @Test
    fun normalizesCaseAndWhitespace() {
        assertEquals(
            "CHATGPT_EXPLICIT_ERROR",
            ChatHealthSignals.classify("  THERE WAS AN ERROR   ")
        )
    }
    @Test
    fun alertCooldownOnlySuppressesSameCategoryWithinWindow() {
        assertEquals(true, ChatHealthAlertPolicy.isCooldownActive("CHATGPT_EXPLICIT_ERROR", "CHATGPT_EXPLICIT_ERROR", 1_000L, 2_000L, 5_000L))
        assertEquals(false, ChatHealthAlertPolicy.isCooldownActive("CHATGPT_EXPLICIT_ERROR", "OTHER_CATEGORY", 1_000L, 2_000L, 5_000L))
        assertEquals(false, ChatHealthAlertPolicy.isCooldownActive("CHATGPT_EXPLICIT_ERROR", "CHATGPT_EXPLICIT_ERROR", 1_000L, 6_000L, 5_000L))
        assertEquals(false, ChatHealthAlertPolicy.isCooldownActive("CHATGPT_EXPLICIT_ERROR", "CHATGPT_EXPLICIT_ERROR", 2_000L, 1_000L, 5_000L))
    }
    @Test
    fun formatsNotificationHealthDiagnosticsWithoutRawNotificationContent() {
        val report = ChatHealthDiagnostics.format(
            ChatHealthDiagnosticsSnapshot(
                accessEnabled = true,
                listenerConnected = true,
                lastConnectedTime = 100L,
                lastDisconnectedTime = 0L,
                notificationCount = 12,
                lastNotificationTime = 200L,
                signalCount = 2,
                lastSignalTime = 210L,
                lastSignalCategory = "CHATGPT_EXPLICIT_ERROR",
                alertAttemptCount = 2,
                lastAlertAttemptTime = 220L,
                lastAlertPostOutcome = "POST_ACCEPTED",
                acceptedPostCount = 1,
                cooldownSuppressedCount = 1,
                postBlockedCount = 0
            )
        ) { time -> if (time > 0L) "time-$time" else "never" }

        assertTrue(report.contains("ChatGPT notification access: ENABLED"))
        assertTrue(report.contains("Notification listener state: CONNECTED"))
        assertTrue(report.contains("ChatGPT notifications observed: 12"))
        assertTrue(report.contains("Explicit error signals detected: 2"))
        assertTrue(report.contains("Last alert post outcome: POST_ACCEPTED"))
        assertTrue(report.contains("Alerts suppressed by cooldown: 1"))
        assertTrue(!report.contains("notification body"))
    }
}
