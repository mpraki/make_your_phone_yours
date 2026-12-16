package com.makeyourphoneyours.feature.blocker.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Listens for device boot so the app initializes cleanly alongside the system-restarted
 * AccessibilityService.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            // AccessibilityService is re-bound automatically by Android when enabled.
        }
    }
}
