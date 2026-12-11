package org.hermes.bridge

internal enum class PendingRecoveryDraftState {
    INSERT,
    ALREADY_PRESENT,
    BLOCKED
}

internal fun canConfirmNotSentRecovery(
    targetId: String,
    pendingId: String?,
    pendingTool: String?,
    pendingStage: String?,
    verificationState: String?
): Boolean =
    targetId.isNotBlank() &&
        pendingId == targetId &&
        pendingTool == "DEVICE_TIME" &&
        pendingStage == "SEND_ATTEMPTED" &&
        verificationState == "UNCERTAIN"

internal fun classifyPendingRecoveryDraft(
    draft: String,
    savedResult: String
): PendingRecoveryDraftState {
    if (draft.isBlank()) return PendingRecoveryDraftState.INSERT
    return if (draft.filterNot { it.isWhitespace() } ==
        savedResult.filterNot { it.isWhitespace() }
    ) PendingRecoveryDraftState.ALREADY_PRESENT else PendingRecoveryDraftState.BLOCKED
}
