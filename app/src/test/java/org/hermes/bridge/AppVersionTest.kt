package org.hermes.bridge

import org.junit.Assert.assertEquals
import org.junit.Test

class AppVersionTest {
    @Test
    fun formatsInstalledVersionNameAndCode() {
        assertEquals(
            "Odin 0.6.21 (versionCode=56)",
            formatOdinVersionLabel("0.6.21", 56L)
        )
    }

    @Test
    fun missingVersionMetadataIsExplicit() {
        assertEquals(
            "Odin unknown (versionCode=unknown)",
            formatOdinVersionLabel(null, null)
        )
        assertEquals(
            "Odin unknown (versionCode=unknown)",
            formatOdinVersionLabel(" ", 0L)
        )
    }
}
