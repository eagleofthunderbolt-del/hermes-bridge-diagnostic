package org.hermes.bridge

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StagedUpdateDiagnosticsTest {
    private val validHash = "a".repeat(64)

    @Test
    fun missingStagedFileIsReportedWithoutInventingMetadata() {
        val report = StagedUpdateDiagnostics.format(
            StagedUpdateSnapshot(
                recordedPathMatchesExpected = true,
                fileExists = false,
                fileSizeBytes = null,
                storedVersionCode = 55L,
                storedVersionName = "0.6.20",
                storedSha256 = validHash,
                actualSha256 = null,
                apkPackageName = null,
                apkVersionName = null,
                apkVersionCode = null,
                checksumError = null,
                metadataError = null
            )
        )

        assertTrue(report.contains("File exists: NO"))
        assertTrue(report.contains("File size bytes: UNKNOWN"))
        assertTrue(report.contains("Stored target version: 0.6.20 (versionCode=55)"))
        assertTrue(report.contains("Actual SHA-256: NOT_CHECKED"))
        assertTrue(report.contains("SHA-256 matches stored: UNKNOWN"))
        assertTrue(report.contains("APK package: NOT_CHECKED"))
    }

    @Test
    fun stagedFileReportsMatchingChecksumAndArchiveIdentity() {
        val report = StagedUpdateDiagnostics.format(
            StagedUpdateSnapshot(
                recordedPathMatchesExpected = true,
                fileExists = true,
                fileSizeBytes = 123456L,
                storedVersionCode = 55L,
                storedVersionName = "0.6.20",
                storedSha256 = validHash,
                actualSha256 = validHash,
                apkPackageName = "org.hermes.bridge.v2",
                apkVersionName = "0.6.20",
                apkVersionCode = 55L,
                checksumError = null,
                metadataError = null
            )
        )

        assertTrue(report.contains("File exists: YES"))
        assertTrue(report.contains("File size bytes: 123456"))
        assertTrue(report.contains("SHA-256 matches stored: YES"))
        assertTrue(report.contains("APK package: org.hermes.bridge.v2"))
        assertTrue(report.contains("APK version: 0.6.20 (versionCode=55)"))
    }

    @Test
    fun checksumMismatchAndUnreadableMetadataRemainExplicit() {
        val report = StagedUpdateDiagnostics.format(
            StagedUpdateSnapshot(
                recordedPathMatchesExpected = false,
                fileExists = true,
                fileSizeBytes = 100L,
                storedVersionCode = 55L,
                storedVersionName = "0.6.20",
                storedSha256 = validHash,
                actualSha256 = "b".repeat(64),
                apkPackageName = null,
                apkVersionName = null,
                apkVersionCode = null,
                checksumError = null,
                metadataError = "IllegalArgumentException"
            )
        )

        assertTrue(report.contains("Recorded path matches expected: NO"))
        assertTrue(report.contains("SHA-256 matches stored: NO"))
        assertTrue(report.contains("APK version: UNKNOWN"))
        assertTrue(report.contains("APK metadata inspection error: IllegalArgumentException"))
        assertFalse(report.contains("APK package: NOT_CHECKED"))
    }

    @Test
    fun invalidOrMissingHashesAreNeverReportedAsMatching() {
        val report = StagedUpdateDiagnostics.format(
            StagedUpdateSnapshot(
                recordedPathMatchesExpected = null,
                fileExists = true,
                fileSizeBytes = 10L,
                storedVersionCode = null,
                storedVersionName = null,
                storedSha256 = "bad-hash",
                actualSha256 = validHash,
                apkPackageName = null,
                apkVersionName = null,
                apkVersionCode = null,
                checksumError = "IOException",
                metadataError = null
            )
        )

        assertTrue(report.contains("Recorded path matches expected: NOT_RECORDED"))
        assertTrue(report.contains("SHA-256 matches stored: UNKNOWN"))
        assertTrue(report.contains("Checksum inspection error: IOException"))
    }
}
