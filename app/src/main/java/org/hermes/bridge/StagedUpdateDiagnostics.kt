package org.hermes.bridge

internal data class StagedUpdateSnapshot(
    val recordedPathMatchesExpected: Boolean?,
    val fileExists: Boolean,
    val fileSizeBytes: Long?,
    val storedVersionCode: Long?,
    val storedVersionName: String?,
    val storedSha256: String?,
    val actualSha256: String?,
    val apkPackageName: String?,
    val apkVersionName: String?,
    val apkVersionCode: Long?,
    val checksumError: String?,
    val metadataError: String?
)

internal object StagedUpdateDiagnostics {
    private val sha256Pattern = Regex("^[0-9a-fA-F]{64}$")

    fun format(snapshot: StagedUpdateSnapshot): String = buildString {
        append("Staged updater APK (read-only):\\n")
        append("Expected file: files/odin-update.apk\\n")
        append("Recorded path matches expected: ")
            .append(snapshot.recordedPathMatchesExpected?.let { if (it) "YES" else "NO" } ?: "NOT_RECORDED")
            .append('\\n')
        append("File exists: ").append(if (snapshot.fileExists) "YES" else "NO").append('\\n')
        append("File size bytes: ").append(snapshot.fileSizeBytes?.toString() ?: "UNKNOWN").append('\\n')
        append("Stored target version: ").append(formatVersion(snapshot.storedVersionName, snapshot.storedVersionCode)).append('\\n')
        append("Stored SHA-256: ").append(snapshot.storedSha256 ?: "UNKNOWN").append('\\n')
        append("Actual SHA-256: ").append(snapshot.actualSha256 ?: if (snapshot.fileExists) "UNKNOWN" else "NOT_CHECKED").append('\\n')
        append("SHA-256 matches stored: ").append(checksumStatus(snapshot)).append('\\n')
        append("APK package: ").append(snapshot.apkPackageName ?: if (snapshot.fileExists) "UNKNOWN" else "NOT_CHECKED").append('\\n')
        append("APK version: ").append(
            if (snapshot.apkVersionName != null || snapshot.apkVersionCode != null)
                formatVersion(snapshot.apkVersionName, snapshot.apkVersionCode)
            else if (snapshot.fileExists) "UNKNOWN" else "NOT_CHECKED"
        ).append('\\n')
        append("Checksum inspection error: ").append(snapshot.checksumError ?: "none").append('\\n')
        append("APK metadata inspection error: ").append(snapshot.metadataError ?: "none")
    }

    private fun checksumStatus(snapshot: StagedUpdateSnapshot): String {
        val expected = snapshot.storedSha256?.removePrefix("sha256:")
        val actual = snapshot.actualSha256
        if (!snapshot.fileExists || expected == null || actual == null ||
            !sha256Pattern.matches(expected) || !sha256Pattern.matches(actual)
        ) return "UNKNOWN"
        return if (expected.equals(actual, ignoreCase = true)) "YES" else "NO"
    }

    private fun formatVersion(name: String?, code: Long?): String {
        val safeName = name?.takeIf { it.isNotBlank() } ?: "unknown"
        val safeCode = code?.takeIf { it > 0L }?.toString() ?: "unknown"
        return "$safeName (versionCode=$safeCode)"
    }
}
