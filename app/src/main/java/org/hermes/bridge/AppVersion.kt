package org.hermes.bridge

import android.content.Context
import android.os.Build

internal fun formatOdinVersionLabel(versionName: String?, versionCode: Long?): String {
    val name = versionName?.takeIf { it.isNotBlank() } ?: "unknown"
    val code = versionCode?.takeIf { it > 0L }?.toString() ?: "unknown"
    return "Odin $name (versionCode=$code)"
}

internal fun installedOdinVersionLabel(context: Context): String = try {
    @Suppress("DEPRECATION")
    val packageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
    @Suppress("DEPRECATION")
    val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        packageInfo.longVersionCode
    } else {
        packageInfo.versionCode.toLong()
    }
    formatOdinVersionLabel(packageInfo.versionName, versionCode)
} catch (_: Exception) {
    formatOdinVersionLabel(null, null)
}
