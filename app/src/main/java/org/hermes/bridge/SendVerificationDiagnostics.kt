package org.hermes.bridge

internal data class SendVerificationDiagnosticsSnapshot(
    val scanTime: Long,
    val rootAvailable: Boolean,
    val nodesVisited: Int,
    val fragmentCount: Int,
    val fragmentCharacters: Int,
    val traversalLimited: Boolean,
    val matchOutcome: String
)

internal object SendVerificationDiagnostics {
    fun format(
        snapshot: SendVerificationDiagnosticsSnapshot,
        formatTime: (Long) -> String
    ): String = buildString {
        append("time=").append(if (snapshot.scanTime > 0L) formatTime(snapshot.scanTime) else "never")
        append(" root_available=").append(snapshot.rootAvailable)
        append(" nodes_visited=").append(snapshot.nodesVisited.coerceAtLeast(0))
        append(" fragments=").append(snapshot.fragmentCount.coerceAtLeast(0))
        append(" fragment_chars=").append(snapshot.fragmentCharacters.coerceIn(0, 1_000_000))
        append(" traversal_limited=").append(snapshot.traversalLimited)
        append(" match=").append(
            snapshot.matchOutcome.takeIf {
                it in setOf("NOT_RUN", "ROOT_UNAVAILABLE", "MATCH", "NO_MATCH")
            } ?: "INVALID"
        )
    }
}
