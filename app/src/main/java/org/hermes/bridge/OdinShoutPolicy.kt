package org.hermes.bridge

/** Conservative trigger rules for the composer-only inactivity nudge. */
internal object OdinShoutPolicy {
    const val INACTIVITY_TIMEOUT_MS = 60_000L

    fun isSendControl(label: String?, viewId: String?): Boolean {
        val normalized = label.orEmpty().trim().lowercase()
        val id = viewId.orEmpty().lowercase()
        return normalized in setOf("send", "send message", "send prompt", "submit") ||
            (id.contains("send") && (id.contains("button") || id.endsWith("send")))
    }

    fun timeoutElapsed(elapsedMs: Long): Boolean = elapsedMs >= INACTIVITY_TIMEOUT_MS

    fun mayInsert(
        elapsedMs: Long,
        generationSeen: Boolean,
        composerEmpty: Boolean,
        chatGptVisible: Boolean,
        hasPendingAction: Boolean,
        contextHandoffPending: Boolean
    ): Boolean = timeoutElapsed(elapsedMs) && !generationSeen && composerEmpty &&
        chatGptVisible && !hasPendingAction && !contextHandoffPending
}
