package org.hermes.bridge

internal data class SendCandidateSnapshot(
    val candidateIndex: Int,
    val sourceMatch: String,
    val sourceViewId: String,
    val sourceClassName: String,
    val sourceClickable: Boolean,
    val targetViewId: String,
    val targetClassName: String,
    val targetClickable: Boolean,
    val targetEnabled: Boolean,
    val targetVisible: Boolean,
    val targetEditable: Boolean,
    val ancestorDepth: Int,
    val targetBounds: String,
    val composerBounds: String,
    val intersectsComposer: Boolean,
    val containedInComposer: Boolean,
    val targetHasSendLabel: Boolean
)

internal object SendCandidateDiagnostics {
    fun format(snapshot: SendCandidateSnapshot): String = buildString {
        append("candidate=").append(snapshot.candidateIndex)
        append(" source_match=").append(token(snapshot.sourceMatch))
        append(" source_view_id=").append(token(snapshot.sourceViewId))
        append(" source_class=").append(token(snapshot.sourceClassName))
        append(" source_clickable=").append(snapshot.sourceClickable)
        append(" target_view_id=").append(token(snapshot.targetViewId))
        append(" target_class=").append(token(snapshot.targetClassName))
        append(" target_clickable=").append(snapshot.targetClickable)
        append(" target_enabled=").append(snapshot.targetEnabled)
        append(" target_visible=").append(snapshot.targetVisible)
        append(" target_editable=").append(snapshot.targetEditable)
        append(" ancestor_depth=").append(snapshot.ancestorDepth)
        append(" target_bounds=").append(token(snapshot.targetBounds))
        append(" composer_bounds=").append(token(snapshot.composerBounds))
        append(" intersects_composer=").append(snapshot.intersectsComposer)
        append(" contained_in_composer=").append(snapshot.containedInComposer)
        append(" target_has_send_label=").append(snapshot.targetHasSendLabel)
    }

    private fun token(value: String): String =
        value.replace(Regex("[\\s|\\r\\n]+"), "_").take(120).ifBlank { "none" }
}


internal data class SendCandidateSelectionMetrics(
    val candidateIndex: Int,
    val targetAreaPx: Long,
    val composerAreaPx: Long,
    val distanceToComposerPx: Long,
    val composerMaxDimensionPx: Int,
    val ancestorDepth: Int,
    val sourceMatch: String,
    val targetHasSendLabel: Boolean
)

internal object SendCandidateSelector {
    fun select(candidates: List<SendCandidateSelectionMetrics>): SendCandidateSelectionMetrics? =
        candidates.asSequence()
            .filter { candidate ->
                candidate.targetHasSendLabel &&
                    candidate.targetAreaPx > 0L &&
                    candidate.composerAreaPx > 0L &&
                    candidate.targetAreaPx <= candidate.composerAreaPx / 2L &&
                    candidate.composerMaxDimensionPx > 0 &&
                    candidate.distanceToComposerPx >= 0L &&
                    candidate.distanceToComposerPx <= candidate.composerMaxDimensionPx / 2L &&
                    candidate.ancestorDepth >= 0 &&
                    candidate.sourceMatch in VALID_SOURCE_MATCHES
            }
            .sortedWith(
                compareBy<SendCandidateSelectionMetrics> { it.distanceToComposerPx }
                    .thenByDescending { it.targetHasSendLabel }
                    .thenBy { it.ancestorDepth }
                    .thenBy { sourceMatchRank(it.sourceMatch) }
                    .thenBy { it.candidateIndex }
            )
            .firstOrNull()

    private val VALID_SOURCE_MATCHES = setOf("CONTENT_DESCRIPTION", "RESOURCE_ID", "TEXT")

    private fun sourceMatchRank(sourceMatch: String): Int = when (sourceMatch) {
        "CONTENT_DESCRIPTION" -> 0
        "RESOURCE_ID" -> 1
        "TEXT" -> 2
        else -> 3
    }
}
