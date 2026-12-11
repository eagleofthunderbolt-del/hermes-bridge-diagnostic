package org.hermes.bridge

/** Canonical public release location shared by the updater and release workflow. */
internal object OdinReleaseConfig {
    const val REPOSITORY = "eagleofthunderbolt-del/oden-bridge-diagnostic"
    const val LATEST_RELEASE_API = "https://api.github.com/repos/$REPOSITORY/releases/latest"
    const val OFFICIAL_RELEASE_DOWNLOAD_PREFIX =
        "https://github.com/$REPOSITORY/releases/download/"

    fun isOfficialReleaseAsset(url: String): Boolean =
        url.startsWith(OFFICIAL_RELEASE_DOWNLOAD_PREFIX)
}
