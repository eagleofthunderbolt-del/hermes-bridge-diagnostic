package org.hermes.bridge

import java.security.MessageDigest

/** Conservative trigger rules for the composer-only inactivity nudge. */
internal object OdinShoutPolicy {
    const val INACTIVITY_TIMEOUT_MS = 60_000L

    fun isSendControl(label: String?, viewId: String?): Boolean {
        val normalized = label.orEmpty().trim().lowercase()
        val id = viewId.orEmpty().lowercase()
        return normalized in setOf("send", "send message", "send prompt", "submit") ||
            (id.contains("send") && (id.contains("button") || id.endsWith("send")))
    }

    /** Hashes visible UI fragments so response changes can be detected without persisting text. */
    fun fingerprint(fragments: Iterable<String>): String {
        val payload = fragments.joinToString("\u0000")
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(payload.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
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
