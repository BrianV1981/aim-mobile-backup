package com.aim.mobilebackup

import android.content.Context

/**
 * Single source of truth for application semantic version across UI headers,
 * DiagnosticLog clipboard reports, and unit-tested Gradle version parity.
 */
object AimBuildInfo {
    const val VERSION_NAME = "0.8.0"
    const val VERSION_CODE = 29

    fun resolveVersionName(context: Context): String {
        return try {
            @Suppress("DEPRECATION")
            val pkgInfo = context.packageManager.getPackageInfo(context.packageName, 0)
            pkgInfo.versionName?.takeIf { it.isNotBlank() } ?: VERSION_NAME
        } catch (_: Exception) {
            VERSION_NAME
        }
    }
}
