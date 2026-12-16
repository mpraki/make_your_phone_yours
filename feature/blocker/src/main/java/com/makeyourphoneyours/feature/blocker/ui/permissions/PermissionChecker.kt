package com.makeyourphoneyours.feature.blocker.ui.permissions

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.text.TextUtils
import androidx.core.content.ContextCompat
import com.makeyourphoneyours.feature.blocker.service.BlockerAccessibilityService

data class BlockerPermissionStatus(
    val accessibilityEnabled: Boolean,
    val overlayAllowed: Boolean,
    val notificationsGranted: Boolean,
    val ignoringBatteryOptimizations: Boolean,
) {
    val allRequiredGranted: Boolean
        get() = accessibilityEnabled && overlayAllowed
}

object PermissionChecker {

    fun check(context: Context): BlockerPermissionStatus {
        return BlockerPermissionStatus(
            accessibilityEnabled = isAccessibilityServiceEnabled(context),
            overlayAllowed = Settings.canDrawOverlays(context),
            notificationsGranted = hasNotificationPermission(context),
            ignoringBatteryOptimizations = isIgnoringBatteryOptimizations(context),
        )
    }

    fun isAccessibilityServiceEnabled(context: Context): Boolean {
        val enabled = Settings.Secure.getInt(
            context.contentResolver,
            Settings.Secure.ACCESSIBILITY_ENABLED,
            0,
        )
        if (enabled != 1) return false

        val expectedComponent = ComponentName(context, BlockerAccessibilityService::class.java)
        val enabledServices = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ) ?: return false

        val splitter = TextUtils.SimpleStringSplitter(':')
        splitter.setString(enabledServices)
        while (splitter.hasNext()) {
            val componentName = ComponentName.unflattenFromString(splitter.next())
            if (componentName == expectedComponent) return true
        }
        return false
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
