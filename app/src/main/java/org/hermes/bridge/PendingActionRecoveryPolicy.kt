package org.hermes.bridge

/**
 * Keeps an interrupted draft recovery separate from an already-attempted send.
 * A blocked draft may be restored only before any submission timestamp exists.
 */
internal object PendingActionRecoveryPolicy {
    fun canRecoverBlockedDraft(
        stage: String?,
        verificationState: String?,
        submitTime: Long
    ): Boolean {
        if (submitTime > 0L || verificationState == "UNCERTAIN") return false
        return stage == "BLOCKED_USER_DRAFT" ||
            (stage == "DRAFT_SET" && verificationState == "BLOCKED_BY_USER_DRAFT")
    }

    fun canScheduleSend(stage: String?, verificationState: String?): Boolean =
        stage == "DRAFT_SET" &&
            verificationState != "BLOCKED_BY_USER_DRAFT" &&
            verificationState != "UNCERTAIN"
}
