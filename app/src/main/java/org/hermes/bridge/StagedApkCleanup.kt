package org.hermes.bridge

internal data class StagedApkCleanupSnapshot(
    val recordedPathMatchesCanonical: Boolean,
    val fileExists: Boolean,
    val storedVersionCode: Long,
    val apkPackageName: String?,
    val apkVersionCode: Long?,
    val storedSha256: String?,
    val actualSha256: String?,
    val installedVersionCode: Long,
    val updateTargetVersionCode: Long
)

internal fun isInstalledTargetVerifiedDespiteFailure(
    phase: String,
    installedVersionCode: Long,
    targetVersionCode: Long
): Boolean =
    phase == "INSTALL_DECLINED_OR_FAILED" &&
        targetVersionCode > 0L &&
        installedVersionCode >= targetVersionCode

internal fun shouldCleanupStagedApk(
    snapshot: StagedApkCleanupSnapshot,
    expectedPackageName: String
): Boolean {
    if (!snapshot.recordedPathMatchesCanonical) return false
    if (snapshot.updateTargetVersionCode <= 0L ||
        snapshot.installedVersionCode < snapshot.updateTargetVersionCode
    ) return false
    if (snapshot.storedVersionCode <= 0L ||
        snapshot.storedVersionCode > snapshot.installedVersionCode
    ) return false

    // A missing canonical file can have only stale metadata left to clear.
    if (!snapshot.fileExists) return true

    val apkCode = snapshot.apkVersionCode ?: return false
    if (snapshot.apkPackageName != expectedPackageName ||
        apkCode != snapshot.storedVersionCode ||
        apkCode > snapshot.installedVersionCode
    ) return false

    val hashPattern = Regex("^[0-9a-fA-F]{64}$")
    val storedHash = snapshot.storedSha256 ?: return false
    val actualHash = snapshot.actualSha256 ?: return false
    if (!hashPattern.matches(storedHash) || !hashPattern.matches(actualHash)) return false
    return storedHash.equals(actualHash, ignoreCase = true)
}

internal fun cleanupStagedApkIfSafe(
    snapshot: StagedApkCleanupSnapshot,
    expectedPackageName: String,
    deleteFile: () -> Boolean,
    clearMetadata: () -> Unit
): Boolean {
    if (!shouldCleanupStagedApk(snapshot, expectedPackageName)) return false
    if (snapshot.fileExists && !deleteFile()) return false
    clearMetadata()
    return true
}
