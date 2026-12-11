package org.hermes.bridge

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StagedApkCleanupTest {
    private val hash = "a".repeat(64)

    private fun snapshot(
        pathMatches: Boolean = true,
        fileExists: Boolean = true,
        storedCode: Long = 55L,
        packageName: String? = "org.hermes.bridge.v2",
        apkCode: Long? = 55L,
        storedHash: String? = hash,
        actualHash: String? = hash,
        installedCode: Long = 60L,
        targetCode: Long = 60L
    ) = StagedApkCleanupSnapshot(
        recordedPathMatchesCanonical = pathMatches,
        fileExists = fileExists,
        storedVersionCode = storedCode,
        apkPackageName = packageName,
        apkVersionCode = apkCode,
        storedSha256 = storedHash,
        actualSha256 = actualHash,
        installedVersionCode = installedCode,
        updateTargetVersionCode = targetCode
    )

    @Test
    fun allowsCleanupOnlyForMatchingObsoleteApkAfterInstalledTargetIsVerified() {
        assertTrue(shouldCleanupStagedApk(snapshot(), "org.hermes.bridge.v2"))
    }

    @Test
    fun clearsStaleMetadataWhenCanonicalFileIsAlreadyMissing() {
        assertTrue(
            shouldCleanupStagedApk(
                snapshot(fileExists = false, packageName = null, apkCode = null,
                    storedHash = null, actualHash = null),
                "org.hermes.bridge.v2"
            )
        )
    }

    @Test
    fun preservesFileWhenInstalledTargetHasNotBeenReached() {
        assertFalse(
            shouldCleanupStagedApk(snapshot(installedCode = 59L), "org.hermes.bridge.v2")
        )
    }

    @Test
    fun preservesFileWhenRecordedPathIsNotCanonical() {
        assertFalse(
            shouldCleanupStagedApk(snapshot(pathMatches = false), "org.hermes.bridge.v2")
        )
    }

    @Test
    fun preservesFileWhenPackageOrArchiveVersionDoesNotMatchMetadata() {
        assertFalse(
            shouldCleanupStagedApk(snapshot(packageName = "other.package"), "org.hermes.bridge.v2")
        )
        assertFalse(
            shouldCleanupStagedApk(snapshot(apkCode = 54L), "org.hermes.bridge.v2")
        )
        assertFalse(
            shouldCleanupStagedApk(snapshot(apkCode = 61L, storedCode = 61L), "org.hermes.bridge.v2")
        )
    }

    @Test
    fun preservesFileWhenChecksumIsMissingInvalidOrDifferent() {
        assertFalse(
            shouldCleanupStagedApk(snapshot(storedHash = null), "org.hermes.bridge.v2")
        )
        assertFalse(
            shouldCleanupStagedApk(snapshot(storedHash = "bad"), "org.hermes.bridge.v2")
        )
        assertFalse(
            shouldCleanupStagedApk(snapshot(actualHash = "b".repeat(64)), "org.hermes.bridge.v2")
        )
    }

    @Test
    fun preservesMetadataWhenFileDeletionFails() {
        var deleteAttempted = false
        val result = deleteStagedApkIfSafe(
            snapshot(),
            "org.hermes.bridge.v2"
        ) {
            deleteAttempted = true
            false
        }
        assertTrue(deleteAttempted)
        assertFalse(result)
    }

    @Test
    fun doesNotAttemptDeletionWhenEligibilityChecksFail() {
        var deleteAttempted = false
        val result = deleteStagedApkIfSafe(
            snapshot(packageName = "wrong.package"),
            "org.hermes.bridge.v2"
        ) {
            deleteAttempted = true
            true
        }
        assertFalse(deleteAttempted)
        assertFalse(result)
    }

    @Test
    fun preservesMetadataWhenStagedVersionIsNewerThanInstalled() {
        assertFalse(
            shouldCleanupStagedApk(
                snapshot(storedCode = 61L, apkCode = 61L, installedCode = 60L),
                "org.hermes.bridge.v2"
            )
        )
    }
}
