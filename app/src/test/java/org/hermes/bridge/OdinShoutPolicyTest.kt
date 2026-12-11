package org.hermes.bridge

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OdinShoutPolicyTest {
    @Test
    fun recognizesOnlyExplicitSendControls() {
        assertTrue(OdinShoutPolicy.isSendControl("Send message", null))
        assertTrue(OdinShoutPolicy.isSendControl(null, "chatgpt_send_button"))
        assertFalse(OdinShoutPolicy.isSendControl("Stop generating", "stop_button"))
        assertFalse(OdinShoutPolicy.isSendControl("Share", "share_button"))
    }

    @Test
    fun visibleContentFingerprintIsDeterministicAndDoesNotExposeText() {
        val first = OdinShoutPolicy.fingerprint(listOf("assistant response", "button"))
        val same = OdinShoutPolicy.fingerprint(listOf("assistant response", "button"))
        val changed = OdinShoutPolicy.fingerprint(listOf("different response", "button"))
        assertTrue(first == same)
        assertFalse(first == changed)
        assertFalse(first.contains("assistant response"))
    }

    @Test
    fun requiresFullSixtySecondTimeout() {
        assertFalse(OdinShoutPolicy.timeoutElapsed(59_999L))
        assertTrue(OdinShoutPolicy.timeoutElapsed(60_000L))
    }

    @Test
    fun insertionRequiresIdleVisibleChatAndEmptyComposer() {
        assertTrue(OdinShoutPolicy.mayInsert(60_000L, false, true, true, false, false))
        assertFalse(OdinShoutPolicy.mayInsert(59_999L, false, true, true, false, false))
        assertFalse(OdinShoutPolicy.mayInsert(60_000L, true, true, true, false, false))
        assertFalse(OdinShoutPolicy.mayInsert(60_000L, false, false, true, false, false))
        assertFalse(OdinShoutPolicy.mayInsert(60_000L, false, true, false, false, false))
        assertFalse(OdinShoutPolicy.mayInsert(60_000L, false, true, true, true, false))
        assertFalse(OdinShoutPolicy.mayInsert(60_000L, false, true, true, false, true))
    }
}
