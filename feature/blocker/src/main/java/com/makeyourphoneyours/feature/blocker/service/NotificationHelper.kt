package com.makeyourphoneyours.feature.blocker.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.makeyourphoneyours.core.featureapi.NavigationExtras
import com.makeyourphoneyours.feature.blocker.R
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NotificationHelper @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val manager: NotificationManager by lazy {
        context.getSystemService(NotificationManager::class.java)
    }

    fun ensureChannel() {
        if (manager.getNotificationChannel(CHANNEL_WARNINGS) == null) {
            val warningsChannel = NotificationChannel(
                CHANNEL_WARNINGS,
                "Limit Warnings",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Alerts 5 minutes and 1 minute before an app or website reaches its daily limit."
            }
            manager.createNotificationChannel(warningsChannel)
        }

        if (manager.getNotificationChannel(CHANNEL_MONITOR) == null) {
            val monitorChannel = NotificationChannel(
                CHANNEL_MONITOR,
                context.getString(R.string.blocker_monitor_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Quiet foreground notification while monitoring daily app limits."
                setShowBadge(false)
            }
            manager.createNotificationChannel(monitorChannel)
        }
    }

    fun buildMonitorNotification(): Notification {
        ensureChannel()
        val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)?.apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(NavigationExtras.EXTRA_OPEN_ROUTE, "blocker/dashboard")
        }
        val contentIntent = launchIntent?.let {
            PendingIntent.getActivity(
                context,
                MONITOR_PENDING_INTENT_ID,
                it,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        return NotificationCompat.Builder(context, CHANNEL_MONITOR)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(context.getString(R.string.blocker_monitor_notification_title))
            .setContentText(context.getString(R.string.blocker_monitor_notification_text))
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .apply {
                if (contentIntent != null) setContentIntent(contentIntent)
            }
            .build()
    }

    @SuppressLint("MissingPermission")
    fun showWarningNotification(
        ruleId: Long,
        ruleName: String,
        minutesRemaining: Int,
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        ensureChannel()

        val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)?.apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(NavigationExtras.EXTRA_OPEN_ROUTE, "blocker/detail/$ruleId")
        }
        val contentIntent = launchIntent?.let {
            PendingIntent.getActivity(
                context,
                ruleId.toInt(),
                it,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        val unit = if (minutesRemaining == 1) "minute" else "minutes"
        val notification = NotificationCompat.Builder(context, CHANNEL_WARNINGS)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("$minutesRemaining $unit left for $ruleName")
            .setContentText("Your daily limit for $ruleName is almost reached.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .apply {
                if (contentIntent != null) setContentIntent(contentIntent)
            }
            .build()

        val notificationId = (ruleId * 10 + minutesRemaining).toInt()
        runCatching {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
        }
    }

    companion object {
        const val CHANNEL_WARNINGS = "blocker_warnings"
        const val CHANNEL_MONITOR = "blocker_monitor"
        private const val MONITOR_PENDING_INTENT_ID = 1001
    }
}
