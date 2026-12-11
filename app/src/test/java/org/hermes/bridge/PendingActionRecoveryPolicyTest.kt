package org.hermes.bridge

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PendingActionRecoveryPolicyTest {
    @Test
    fun recoversExplicitlyBlockedDraftBeforeAnySubmitAttempt() {
        assertTrue(
            PendingActionRecoveryPolicy.canRecoverBlockedDraft(
                "BLOCKED_USER_DRAFT", "BLOCKED_BY_USER_DRAFT", 0L
            )
        )
    }

    @Test
    fun recognizesInconsistentDraftSetWithStaleBlockedVerificationState() {
        assertTrue(
            PendingActionRecoveryPolicy.canRecoverBlockedDraft(
                "DRAFT_SET", "BLOCKED_BY_USER_DRAFT", 0L
            )
        )
    }

    @Test
    fun neverRecoversAfterSubmitAttemptOrUncertainDelivery() {
        assertFalse(
            PendingActionRecoveryPolicy.canRecoverBlockedDraft(
                "BLOCKED_USER_DRAFT", "BLOCKED_BY_USER_DRAFT", 123L
            )
        )
        assertFalse(
            PendingActionRecoveryPolicy.canRecoverBlockedDraft(
                "DRAFT_SET", "UNCERTAIN", 0L
            )
        )
    }

    @Test
    fun doesNotRecoverOrdinaryDraftSetWithoutBlockedState() {
        assertFalse(
            PendingActionRecoveryPolicy.canRecoverBlockedDraft(
                "DRAFT_SET", "NOT_SENT", 0L
            )
        )
    }

    @Test
    fun quarantinesOnlySubmittedUncertainActionsWhenArchiveIsEmpty() {
        assertTrue(PendingActionRecoveryPolicy.canQuarantineForContextHandoff(
            "SEND_ATTEMPTED", "UNCERTAIN", 123L, false
        ))
        assertFalse(PendingActionRecoveryPolicy.canQuarantineForContextHandoff(
            "SEND_ATTEMPTED", "UNCERTAIN", 123L, true
        ))
        assertFalse(PendingActionRecoveryPolicy.canQuarantineForContextHandoff(
            "DRAFT_SET", "UNCERTAIN", 123L, false
        ))
        assertFalse(PendingActionRecoveryPolicy.canQuarantineForContextHandoff(
            "SEND_ATTEMPTED", "NOT_SENT", 123L, false
        ))
        assertFalse(PendingActionRecoveryPolicy.canQuarantineForContextHandoff(
            "SEND_ATTEMPTED", "UNCERTAIN", 0L, false
        ))
    }

    @Test
    fun schedulerAllowsOnlyReadyDrafts() {
        assertTrue(PendingActionRecoveryPolicy.canScheduleSend("DRAFT_SET", null))
        assertTrue(
            PendingActionRecoveryPolicy.canScheduleSend(
                "DRAFT_SET", "NOT_SENT_CONFIRMED_BY_USER"
            )
        )
        assertFalse(
            PendingActionRecoveryPolicy.canScheduleSend(
                "DRAFT_SET", "BLOCKED_BY_USER_DRAFT"
            )
        )
        assertFalse(PendingActionRecoveryPolicy.canScheduleSend("DRAFT_SET", "UNCERTAIN"))
        assertFalse(PendingActionRecoveryPolicy.canScheduleSend("BLOCKED_USER_DRAFT", null))
    }
}
