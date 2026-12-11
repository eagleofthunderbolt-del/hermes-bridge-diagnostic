package org.hermes.bridge

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OdinReleaseConfigTest {
    @Test
    fun acceptsAssetsFromTheCurrentCanonicalRepository() {
        assertTrue(OdinReleaseConfig.isOfficialReleaseAsset(
            "https://github.com/eagleofthunderbolt-del/oden-bridge-diagnostic/releases/download/odin-v0.6.35/odin-update.json"
        ))
    }

    @Test
    fun rejectsTheFormerRepositoryNameAfterRename() {
        assertFalse(OdinReleaseConfig.isOfficialReleaseAsset(
            "https://github.com/eagleofthunderbolt-del/hermes-bridge-diagnostic/releases/download/odin-v0.6.35/odin-update.json"
        ))
    }

    @Test
    fun rejectsNonGithubAndLookalikeHosts() {
        assertFalse(OdinReleaseConfig.isOfficialReleaseAsset(
            "https://github.com.example.invalid/eagleofthunderbolt-del/oden-bridge-diagnostic/releases/download/odin-v0.6.35/odin-update.json"
        ))
    }
}
