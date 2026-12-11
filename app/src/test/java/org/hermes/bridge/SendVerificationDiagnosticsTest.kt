package org.hermes.bridge

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SendVerificationDiagnosticsTest {
    @Test
    fun formatsBoundedPrivacySafeScanMetadata() {
        val report = SendVerificationDiagnostics.format(
            SendVerificationDiagnosticsSnapshot(
                scanTime = 1234L,
                rootAvailable = true,
                nodesVisited = 600,
                fragmentCount = 18,
                fragmentCharacters = 4200,
                traversalLimited = true,
                matchOutcome = "NO_MATCH"
            )
        ) { "time-$it" }

        assertTrue(report.contains("time=time-1234"))
        assertTrue(report.contains("root_available=true"))
        assertTrue(report.contains("nodes_visited=600"))
        assertTrue(report.contains("fragments=18"))
        assertTrue(report.contains("fragment_chars=4200"))
        assertTrue(report.contains("traversal_limited=true"))
        assertTrue(report.contains("match=NO_MATCH"))
        assertFalse(report.contains("message"))
    }

    @Test
    fun doesNotExposeUnboundedOrUnknownValues() {
        val report = SendVerificationDiagnostics.format(
            SendVerificationDiagnosticsSnapshot(
                scanTime = 0L,
                rootAvailable = false,
                nodesVisited = -1,
                fragmentCount = -2,
                fragmentCharacters = Int.MAX_VALUE,
                traversalLimited = false,
                matchOutcome = "private conversation text"
            )
        ) { "unused" }

        assertTrue(report.contains("time=never"))
        assertTrue(report.contains("nodes_visited=0"))
        assertTrue(report.contains("fragments=0"))
        assertTrue(report.contains("fragment_chars=1000000"))
        assertTrue(report.contains("match=INVALID"))
        assertFalse(report.contains("private conversation text"))
    }
}
