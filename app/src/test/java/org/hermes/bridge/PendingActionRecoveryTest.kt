package org.hermes.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PendingActionRecoveryTest {
    @Test
    fun recoveryRequiresExactUncertainDeviceTimeAction() {
        assertTrue(canConfirmNotSentRecovery(
            "pending-1", "pending-1", "DEVICE_TIME", "SEND_ATTEMPTED", "UNCERTAIN"
        ))
        assertFalse(canConfirmNotSentRecovery(
            "other-id", "pending-1", "DEVICE_TIME", "SEND_ATTEMPTED", "UNCERTAIN"
        ))
        assertFalse(canConfirmNotSentRecovery(
            "pending-1", "pending-1", "UPDATE_SELF", "SEND_ATTEMPTED", "UNCERTAIN"
        ))
        assertFalse(canConfirmNotSentRecovery(
            "pending-1", "pending-1", "DEVICE_TIME", "DRAFT_SET", "UNCERTAIN"
        ))
        assertFalse(canConfirmNotSentRecovery(
            "pending-1", "pending-1", "DEVICE_TIME", "SEND_ATTEMPTED", "SENT"
        ))
    }

    @Test
    fun recoveryOnlyInsertsIntoAnEmptyComposerOrAcceptsExactDraft() {
        assertEquals(
            PendingRecoveryDraftState.INSERT,
            classifyPendingRecoveryDraft("", "ODIN_RESULT id=pending-1")
        )
        assertEquals(
            PendingRecoveryDraftState.INSERT,
            classifyPendingRecoveryDraft("  \n", "ODIN_RESULT id=pending-1")
        )
        assertEquals(
            PendingRecoveryDraftState.ALREADY_PRESENT,
            classifyPendingRecoveryDraft("ODIN_RESULT  id=pending-1", "ODIN_RESULT id=pending-1")
        )
        assertEquals(
            PendingRecoveryDraftState.BLOCKED,
            classifyPendingRecoveryDraft("User's own draft", "ODIN_RESULT id=pending-1")
        )
    }
}
