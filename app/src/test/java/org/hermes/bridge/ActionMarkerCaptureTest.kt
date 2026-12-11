package org.hermes.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ActionMarkerCaptureTest {
    @Test
    fun reconstructsMarkersSplitAcrossAccessibilityFragments() {
        assertEquals(
            "ODIN_ACTION: DEVICE_TIME id=req-42 target=pending_7",
            findActionMarkerAcrossFragments(
                listOf("ODIN_", "ACTION: DEV", "ICE_TIME id=req-", "42 target=pending_7"),
                4096
            )
        )
    }

    @Test
    fun sharesRegistryAllowlistAndRejectsUnknownTools() {
        OdinTool.values().forEach { tool ->
            val marker = "ODIN_ACTION: " + tool.name + " id=request_1"
            assertEquals(
                marker,
                findActionMarkerAcrossFragments(listOf(marker), 4096)
            )
        }
        assertNull(findActionMarkerAcrossFragments(
            listOf("ODIN_ACTION: DELETE_ALL id=unsafe"), 4096
        ))
    }

    @Test
    fun rejectsOversizedOrEmptyCaptureWindows() {
        val marker = "ODIN_ACTION: DIAGNOSTICS id=diag-1"
        assertNull(findActionMarkerAcrossFragments(listOf(marker), 0))
        assertNull(findActionMarkerAcrossFragments(listOf(marker), 8))
    }

    @Test
    fun doesNotJoinDistantFragmentsBeyondWindowBound() {
        val fragments = listOf("ODIN_ACTION:") + List(8) { "unrelated" } +
            listOf("DIAGNOSTICS id=diag-1")
        assertNull(findActionMarkerAcrossFragments(fragments, 4096))
    }
}
