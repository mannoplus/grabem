package com.grabem.core.media.player

import android.app.Activity
import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.Settings

sealed interface PipSupportStatus {
    data object Supported : PipSupportStatus
    data object BlockedByPermission : PipSupportStatus
    data object UnsupportedDevice : PipSupportStatus
}

/**
 * Evaluates whether Android System Picture-in-Picture is available and permitted for Grab'em,
 * and launches the system Picture-in-Picture Special App Access settings screen on demand.
 */
object PipAvailabilityGuard {

    fun canEnterPip(context: Context): PipSupportStatus {
        val hasFeature = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
        if (!hasFeature) {
            return evaluatePipSupport(
                sdkInt = Build.VERSION.SDK_INT,
                hasPipFeature = false,
                appOpsMode = AppOpsManager.MODE_IGNORED,
            )
        }
        val appOpsMode = runCatching {
            val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager
            if (appOps == null) {
                AppOpsManager.MODE_ALLOWED
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                appOps.unsafeCheckOpNoThrow(
                    AppOpsManager.OPSTR_PICTURE_IN_PICTURE,
                    Process.myUid(),
                    context.packageName,
                )
            } else {
                @Suppress("DEPRECATION")
                appOps.checkOpNoThrow(
                    AppOpsManager.OPSTR_PICTURE_IN_PICTURE,
                    Process.myUid(),
                    context.packageName,
                )
            }
        }.getOrDefault(AppOpsManager.MODE_ALLOWED)

        return evaluatePipSupport(
            sdkInt = Build.VERSION.SDK_INT,
            hasPipFeature = true,
            appOpsMode = appOpsMode,
        )
    }

    internal fun evaluatePipSupport(
        sdkInt: Int,
        hasPipFeature: Boolean,
        appOpsMode: Int,
    ): PipSupportStatus = when {
        sdkInt < Build.VERSION_CODES.O || !hasPipFeature -> PipSupportStatus.UnsupportedDevice
        appOpsMode != AppOpsManager.MODE_ALLOWED -> PipSupportStatus.BlockedByPermission
        else -> PipSupportStatus.Supported
    }

    fun openSystemPipSettings(activity: Activity) {
        val packageUri = Uri.parse("package:${activity.packageName}")
        val pipSettingsIntent = Intent("android.settings.PICTURE_IN_PICTURE_SETTINGS", packageUri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val opened = runCatching {
            activity.startActivity(pipSettingsIntent)
            true
        }.getOrDefault(false)

        if (!opened) {
            runCatching {
                activity.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    },
                )
            }
        }
    }
}
