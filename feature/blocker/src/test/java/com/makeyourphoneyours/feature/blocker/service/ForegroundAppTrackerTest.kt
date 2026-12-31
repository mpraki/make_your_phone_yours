package com.makeyourphoneyours.feature.blocker.service

import android.app.usage.UsageEvents
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ForegroundAppTrackerTest {

    @Test
    fun `updates foreground package in chronological order`() {
        val tracker = ForegroundAppTracker()
        val result = tracker.processEvents(
            listOf(
                UsageEventSample("com.instagram.android", UsageEvents.Event.ACTIVITY_RESUMED, 2_000L),
                UsageEventSample("com.sec.android.app.launcher", UsageEvents.Event.ACTIVITY_RESUMED, 1_000L),
            ),
        )
        assertEquals("com.instagram.android", result)
        assertEquals("com.instagram.android", tracker.currentForegroundPackage)
    }

    @Test
    fun `retains foreground package on empty batch and clears on screen off or keyguard`() {
        val tracker = ForegroundAppTracker()
        tracker.processEvents(
            listOf(UsageEventSample("com.twitter.android", UsageEvents.Event.ACTIVITY_RESUMED, 1_000L)),
        )
        assertEquals("com.twitter.android", tracker.processEvents(emptyList()))

        assertNull(
            tracker.processEvents(
                listOf(UsageEventSample("android", UsageEvents.Event.SCREEN_NON_INTERACTIVE, 2_000L)),
            ),
        )

        tracker.processEvents(
            listOf(UsageEventSample("com.twitter.android", UsageEvents.Event.ACTIVITY_RESUMED, 3_000L)),
        )
        assertNull(
            tracker.processEvents(
                listOf(UsageEventSample("com.android.systemui", UsageEvents.Event.KEYGUARD_SHOWN, 4_000L)),
            ),
        )
    }

    @Test
    fun `clear resets tracked package`() {
        val tracker = ForegroundAppTracker()
        tracker.processEvents(
            listOf(UsageEventSample("com.twitter.android", UsageEvents.Event.ACTIVITY_RESUMED, 1_000L)),
        )
        tracker.clear()
        assertNull(tracker.currentForegroundPackage)
    }
}
