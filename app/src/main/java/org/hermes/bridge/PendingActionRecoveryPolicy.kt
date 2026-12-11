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

    /**
     * An uncertain send may leave the active slot only when its exact result can
     * be preserved in an empty quarantine slot before an explicit context handoff.
     */
    fun canQuarantineForContextHandoff(
        stage: String?,
        verificationState: String?,
        submitTime: Long,
        archiveOccupied: Boolean
    ): Boolean =
        stage == "SEND_ATTEMPTED" &&
            verificationState == "UNCERTAIN" &&
            submitTime > 0L &&
            !archiveOccupied
}
