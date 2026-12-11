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

/**
 * ChatGPT may expose one rendered message as several accessibility text fragments.
 * Normalize whitespace and join only visible, non-composer fragments before matching
 * the exact saved payload. The unique action ID inside the payload prevents loose matches.
 */
internal fun containsNormalizedResultAcrossFragments(
    fragments: Iterable<String>,
    savedResult: String
): Boolean {
    val expected = savedResult.filterNot { it.isWhitespace() }
    if (expected.isBlank()) return false
    val visibleText = fragments.joinToString(separator = "") { fragment ->
        fragment.filterNot { it.isWhitespace() }
    }
    return visibleText.contains(expected)
}
