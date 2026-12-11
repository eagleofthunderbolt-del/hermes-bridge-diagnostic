package org.hermes.bridge

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SendCandidateDiagnosticsTest {
    private fun snapshot(
        sourceViewId: String = "chat.send.label",
        targetViewId: String = "chat.container",
        targetHasSendLabel: Boolean = false,
        intersectsComposer: Boolean = false,
        containedInComposer: Boolean = false
    ) = SendCandidateSnapshot(
        candidateIndex = 2,
        sourceMatch = "CONTENT_DESCRIPTION",
        sourceViewId = sourceViewId,
        sourceClassName = "android.widget.TextView",
        sourceClickable = false,
        targetViewId = targetViewId,
        targetClassName = "android.view.ViewGroup",
        targetClickable = true,
        targetEnabled = true,
        targetVisible = true,
        targetEditable = false,
        ancestorDepth = 1,
        targetBounds = "[277,0][1176,312]",
        composerBounds = "[900,1700][1100,1950]",
        intersectsComposer = intersectsComposer,
        containedInComposer = containedInComposer,
        targetHasSendLabel = targetHasSendLabel
    )

    @Test
    fun formatsSourceAndResolvedTargetSeparately() {
        val report = SendCandidateDiagnostics.format(snapshot())
        assertTrue(report.contains("source_match=CONTENT_DESCRIPTION"))
        assertTrue(report.contains("source_class=android.widget.TextView"))
        assertTrue(report.contains("target_class=android.view.ViewGroup"))
        assertTrue(report.contains("ancestor_depth=1"))
        assertTrue(report.contains("target_has_send_label=false"))
        assertTrue(report.contains("intersects_composer=false"))
        assertTrue(report.contains("contained_in_composer=false"))
    }

    @Test
    fun includesComposerRelationshipAndDirectLabelEvidence() {
        val report = SendCandidateDiagnostics.format(
            snapshot(targetHasSendLabel = true, intersectsComposer = true, containedInComposer = true)
        )
        assertTrue(report.contains("target_has_send_label=true"))
        assertTrue(report.contains("intersects_composer=true"))
        assertTrue(report.contains("contained_in_composer=true"))
    }

    @Test
    fun sanitizesSeparatorsAndBoundsDiagnosticTokens() {
        val report = SendCandidateDiagnostics.format(
            snapshot(sourceViewId = "id|with\nnewlines" + "x".repeat(150))
        )
        assertFalse(report.contains("\nnewlines"))
        assertFalse(report.contains("|with"))
        assertTrue(report.contains("source_view_id=id_with_newlines"))
        assertTrue(report.length < 1200)
    }
}


class SendCandidateSelectorTest {
    private fun candidate(
        index: Int,
        area: Long,
        distance: Long,
        depth: Int,
        source: String,
        targetHasSendLabel: Boolean = true
    ) = SendCandidateSelectionMetrics(
        candidateIndex = index,
        targetAreaPx = area,
        composerAreaPx = 350000L,
        distanceToComposerPx = distance,
        composerMaxDimensionPx = 876,
        ancestorDepth = depth,
        sourceMatch = source,
        targetHasSendLabel = targetHasSendLabel
    )

    @Test
    fun selectsCompactComposerAdjacentSendCandidateOverBroadEarlierAncestor() {
        val broadEarlierCandidate = candidate(
            index = 1, area = 899L * 312L, distance = 1120L,
            depth = 3, source = "TEXT", targetHasSendLabel = false
        )
        val compactSendCandidate = candidate(
            index = 2, area = 72L * 72L, distance = 6L,
            depth = 1, source = "CONTENT_DESCRIPTION"
        )

        assertTrue(
            SendCandidateSelector.select(
                listOf(broadEarlierCandidate, compactSendCandidate)
            )?.candidateIndex == 2
        )
    }

    @Test
    fun rejectsOversizedOrDistantClickableAncestors() {
        val oversized = candidate(1, 200000L, 6L, 1, "CONTENT_DESCRIPTION")
        val distant = candidate(2, 5000L, 500L, 1, "CONTENT_DESCRIPTION")

        assertTrue(SendCandidateSelector.select(listOf(oversized, distant)) == null)
    }

    @Test
    fun rejectsNearbyClickableControlWithoutPositiveSendLabelEvidence() {
        val unrelatedNearbyControl = candidate(
            index = 1, area = 5000L, distance = 6L, depth = 1, source = "UNKNOWN",
            targetHasSendLabel = false
        )
        val labelledSendControl = candidate(
            index = 2, area = 5000L, distance = 20L, depth = 1, source = "CONTENT_DESCRIPTION"
        )

        assertTrue(
            SendCandidateSelector.select(
                listOf(unrelatedNearbyControl, labelledSendControl)
            )?.candidateIndex == 2
        )
        assertTrue(SendCandidateSelector.select(listOf(unrelatedNearbyControl)) == null)
    }


    @Test
    fun rejectsGenericClickableAncestorWhenOnlyDescendantHasSendLabel() {
        val genericAncestor = candidate(
            index = 1, area = 5000L, distance = 6L, depth = 1,
            source = "CONTENT_DESCRIPTION", targetHasSendLabel = false
        )
        assertTrue(SendCandidateSelector.select(listOf(genericAncestor)) == null)
    }

    @Test
    fun usesDeterministicEvidenceTieBreakers() {
        val deeper = candidate(1, 5000L, 6L, 2, "TEXT")
        val shallower = candidate(2, 5000L, 6L, 1, "TEXT")

        assertTrue(
            SendCandidateSelector.select(listOf(deeper, shallower))?.candidateIndex == 2
        )
    }
}


class ContextContinuePolicyTest {
    @Test
    fun acceptsOnlyExactVisibleControlLabels() {
        assertTrue(ContextContinuePolicy.isExactControlLabel("Continue in a new chat", null))
        assertTrue(ContextContinuePolicy.isExactControlLabel(null, "Continue in a new chat"))
        assertFalse(ContextContinuePolicy.isExactControlLabel("Continue in a new chat later", null))
        assertFalse(ContextContinuePolicy.isExactControlLabel("Old message: Continue in a new chat", null))
        assertFalse(ContextContinuePolicy.isExactControlLabel(null, null))
    }

    @Test
    fun defersWhenAttemptedActionPendingOrAssistantGenerating() {
        assertTrue(ContextContinuePolicy.canAttempt(false, false, false))
        assertFalse(ContextContinuePolicy.canAttempt(true, false, false))
        assertFalse(ContextContinuePolicy.canAttempt(false, true, false))
        assertFalse(ContextContinuePolicy.canAttempt(false, false, true))
    }
}


class ContextHandoffPolicyTest {
    @Test
    fun requiresAcceptedNavigationAndSettledNewChatBeforeInsert() {
        assertTrue(ContextHandoffPolicy.canInsert(true, true, 1200L, false, false, false))
        assertFalse(ContextHandoffPolicy.canInsert(true, false, 5000L, false, false, false))
        assertFalse(ContextHandoffPolicy.canInsert(true, true, 1199L, false, false, false))
    }

    @Test
    fun blocksHandoffWhileOldContextOrGenerationRemains() {
        assertFalse(ContextHandoffPolicy.canInsert(true, true, 2000L, true, false, false))
        assertFalse(ContextHandoffPolicy.canInsert(true, true, 2000L, false, true, false))
        assertFalse(ContextHandoffPolicy.canInsert(true, true, 2000L, false, false, true))
        assertFalse(ContextHandoffPolicy.canInsert(false, true, 2000L, false, false, false))
    }
}
