package org.hermes.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ActionMarkerCaptureTest {
    @Test
    fun capturesMarkerSplitAcrossAccessibilityFragments() {
        val captured = findActionMarkerAcrossFragments(
            listOf("Assistant text", "[[ODIN_", "ACTION: DEV", "ICE_TIME", "id=req", "uest_42]]"),
            maxChars = 512
        )
        assertEquals("ODIN_ACTION: DEVICE_TIME id=request_42", captured)
    }

    @Test
    fun capturesSplitTargetAndLegacyPrefix() {
        val captured = findActionMarkerAcrossFragments(
            listOf("HERMES_", "ACTION: DIAG", "NOSTICS id=diag-1 tar", "get=pending_2"),
            maxChars = 512
        )
        assertEquals("ODIN_ACTION: DIAGNOSTICS id=diag-1 target=pending_2", captured)
    }

    @Test
    fun rejectsUnknownToolsAndIncompleteIdentifiers() {
        assertNull(findActionMarkerAcrossFragments(
            listOf("ODIN_ACTION: DELETE_ALL id=unsafe"), 512
        ))
        assertNull(findActionMarkerAcrossFragments(
            listOf("ODIN_ACTION: DEVICE_TIME id="), 512
        ))
    }

    @Test
    fun failsClosedWhenCharacterBudgetIsTooSmall() {
        assertNull(findActionMarkerAcrossFragments(
            listOf("ODIN_ACTION: DEVICE_TIME id=req-1"), 8
        ))
    }
}
