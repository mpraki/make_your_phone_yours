package com.makeyourphoneyours.feature.blocker.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SelfControlGuardDetectorTest {

    @Test
    fun `protects accessibility list and our app info or uninstall screens`() {
        assertTrue(
            SelfControlGuardDetector.isProtectedWindow(
                packageName = "com.android.settings",
                visibleTexts = listOf("Accessibility", "Downloaded apps", "Screen readers"),
            ),
        )
        assertTrue(
            SelfControlGuardDetector.isProtectedWindow(
                packageName = "com.android.settings",
                visibleTexts = listOf("App info", "Make Your Phone Yours", "Force stop", "Uninstall"),
            ),
        )
        assertTrue(
            SelfControlGuardDetector.isProtectedWindow(
                packageName = "com.google.android.packageinstaller",
                visibleTexts = listOf("Make Your Phone Yours", "Do you want to uninstall this app?", "Uninstall"),
            ),
        )
    }

    @Test
    fun `ignores unrelated settings and unrelated apps`() {
        assertFalse(
            SelfControlGuardDetector.isProtectedWindow(
                packageName = "com.android.settings",
                visibleTexts = listOf("Network & internet", "Wi-Fi", "Mobile network"),
            ),
        )
        assertFalse(
            SelfControlGuardDetector.isProtectedWindow(
                packageName = "com.android.settings",
                visibleTexts = listOf("App info", "Instagram", "Force stop", "Uninstall"),
            ),
        )
        assertFalse(
            SelfControlGuardDetector.isProtectedWindow(
                packageName = "com.instagram.android",
                visibleTexts = listOf("Accessibility", "Make Your Phone Yours"),
            ),
        )
    }
}
