package com.makeyourphoneyours.feature.blocker.ui.permissions

import android.Manifest
import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.makeyourphoneyours.feature.blocker.service.UsageMonitorService

data class BlockerPermissionStatus(
    val usageAccessGranted: Boolean,
    val overlayAllowed: Boolean,
    val notificationsGranted: Boolean,
    val ignoringBatteryOptimizations: Boolean,
    val monitorServiceRunning: Boolean,
) {
    val allRequiredGranted: Boolean
        get() = usageAccessGranted && overlayAllowed
}

object PermissionChecker {

    fun check(context: Context): BlockerPermissionStatus {
        return BlockerPermissionStatus(
            usageAccessGranted = hasUsageAccess(context),
            overlayAllowed = Settings.canDrawOverlays(context),
            notificationsGranted = hasNotificationPermission(context),
            ignoringBatteryOptimizations = isIgnoringBatteryOptimizations(context),
            monitorServiceRunning = UsageMonitorService.isRunning,
        )
    }

    fun hasUsageAccess(context: Context): Boolean {
        val appOps = context.getSystemService(AppOpsManager::class.java) ?: return false
        val mode = appOps.unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            context.packageName,
        )
        return when (mode) {
            AppOpsManager.MODE_ALLOWED -> true
            AppOpsManager.MODE_DEFAULT -> {
                val usm = context.getSystemService(UsageStatsManager::class.java) ?: return false
                val now = System.currentTimeMillis()
                val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, now - 86_400_000L, now)
                !stats.isNullOrEmpty()
            }
            else -> false
        }
    }

    fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val powerManager = context.getSystemService(PowerManager::class.java) ?: return false
        return powerManager.isIgnoringBatteryOptimizations(context.packageName)
    }
}
