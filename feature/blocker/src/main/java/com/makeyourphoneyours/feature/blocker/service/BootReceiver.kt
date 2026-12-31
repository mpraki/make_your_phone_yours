package com.makeyourphoneyours.feature.blocker.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Restarts the UsageStats foreground monitor after device reboot when Usage Access is granted. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            UsageMonitorService.startIfPermitted(context)
        }
    }
}
