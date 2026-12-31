package com.makeyourphoneyours.feature.blocker.service

import android.app.usage.UsageEvents

data class UsageEventSample(
    val packageName: String,
    val eventType: Int,
    val timestampMs: Long,
)

/**
 * Tracks the currently active foreground app package from Android UsageEvents without
 * relying on AccessibilityService.
 */
class ForegroundAppTracker {

    private val lock = Any()
    private var currentPackage: String? = null

    val currentForegroundPackage: String?
        get() = synchronized(lock) { currentPackage }

    fun processEvents(events: List<UsageEventSample>): String? = synchronized(lock) {
        if (events.isEmpty()) return currentPackage

        val sorted = events.sortedBy { it.timestampMs }
        for (sample in sorted) {
            when (sample.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> {
                    if (sample.packageName.isNotBlank()) {
                        currentPackage = sample.packageName
                    }
                }
                UsageEvents.Event.SCREEN_NON_INTERACTIVE,
                UsageEvents.Event.KEYGUARD_SHOWN -> {
                    currentPackage = null
                }
            }
        }
        currentPackage
    }

    fun clear() {
        synchronized(lock) {
            currentPackage = null
        }
    }
}
