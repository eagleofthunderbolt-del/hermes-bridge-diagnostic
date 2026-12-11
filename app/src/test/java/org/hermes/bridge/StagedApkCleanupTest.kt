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
    fun reconcilesFailureStatusWhenPackageManagerConfirmsTargetIsInstalled() {
        assertTrue(
            isInstalledTargetVerifiedDespiteFailure(
                "INSTALL_DECLINED_OR_FAILED", 61L, 61L
            )
        )
        assertTrue(
            isInstalledTargetVerifiedDespiteFailure(
                "INSTALL_DECLINED_OR_FAILED", 62L, 61L
            )
        )
    }

    @Test
    fun doesNotReconcileFailureStatusWhenTargetIsNotInstalledOrPhaseIsDifferent() {
        assertFalse(
            isInstalledTargetVerifiedDespiteFailure(
                "INSTALL_DECLINED_OR_FAILED", 60L, 61L
            )
        )
        assertFalse(
            isInstalledTargetVerifiedDespiteFailure(
                "INSTALL_STAGING_FAILED", 61L, 61L
            )
        )
        assertFalse(
            isInstalledTargetVerifiedDespiteFailure(
                "INSTALL_DECLINED_OR_FAILED", 61L, -1L
            )
        )
    }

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
    fun doesNotClearMetadataWhenFileDeletionFails() {
        var deleteAttempted = false
        var metadataCleared = false
        val result = cleanupStagedApkIfSafe(
            snapshot(),
            "org.hermes.bridge.v2",
            deleteFile = {
                deleteAttempted = true
                false
            },
            clearMetadata = { metadataCleared = true }
        )
        assertTrue(deleteAttempted)
        assertFalse(metadataCleared)
        assertFalse(result)
    }

    @Test
    fun doesNotDeleteOrClearMetadataWhenEligibilityChecksFail() {
        var deleteAttempted = false
        var metadataCleared = false
        val result = cleanupStagedApkIfSafe(
            snapshot(packageName = "wrong.package"),
            "org.hermes.bridge.v2",
            deleteFile = {
                deleteAttempted = true
                true
            },
            clearMetadata = { metadataCleared = true }
        )
        assertFalse(deleteAttempted)
        assertFalse(metadataCleared)
        assertFalse(result)
    }

    @Test
    fun clearsMetadataOnlyAfterSuccessfulFileDeletion() {
        var deleteAttempted = false
        var metadataCleared = false
        val result = cleanupStagedApkIfSafe(
            snapshot(),
            "org.hermes.bridge.v2",
            deleteFile = {
                deleteAttempted = true
                true
            },
            clearMetadata = { metadataCleared = true }
        )
        assertTrue(deleteAttempted)
        assertTrue(metadataCleared)
        assertTrue(result)
    }

    @Test
    fun clearsOnlyMetadataWhenCanonicalFileIsAlreadyMissing() {
        var deleteAttempted = false
        var metadataCleared = false
        val result = cleanupStagedApkIfSafe(
            snapshot(fileExists = false, packageName = null, apkCode = null,
                storedHash = null, actualHash = null),
            "org.hermes.bridge.v2",
            deleteFile = { deleteAttempted = true; true },
            clearMetadata = { metadataCleared = true }
        )
        assertFalse(deleteAttempted)
        assertTrue(metadataCleared)
        assertTrue(result)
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
