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
