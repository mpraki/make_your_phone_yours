package com.makeyourphoneyours.feature.blocker.service

/**
 * Pure detector determining whether an Android Settings / Package Installer window could be used
 * to disable Accessibility, force-stop, or uninstall this app.
 */
object SelfControlGuardDetector {

    private val settingsPackages = setOf("com.android.settings")
    private val installerPackages = setOf(
        "com.google.android.packageinstaller",
        "com.android.packageinstaller",
        "com.samsung.android.packageinstaller",
    )

    fun isGuardedPackage(packageName: String): Boolean =
        packageName in settingsPackages || packageName in installerPackages

    fun isProtectedWindow(
        packageName: String,
        visibleTexts: List<String>,
        appLabel: String = "Make Your Phone Yours",
        appPackageName: String = "com.makeyourphoneyours",
    ): Boolean {
        if (!isGuardedPackage(packageName)) return false

        val normalized = visibleTexts
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }

        if (normalized.isEmpty()) return false

        val mentionsOurApp = normalized.any {
            it.contains(appLabel.lowercase()) ||
                it.contains(appPackageName.lowercase()) ||
                it.contains("blockeraccessibilityservice")
        }

        if (packageName in installerPackages) {
            val mentionsUninstall = normalized.any {
                it.contains("uninstall") || it.contains("remove")
            }
            return mentionsOurApp && mentionsUninstall
        }

        // In com.android.settings:
        if (mentionsOurApp) {
            val isDangerousAppScreen = normalized.any {
                it.contains("force stop") ||
                    it.contains("uninstall") ||
                    it.contains("app info") ||
                    it.contains("accessibility") ||
                    it.contains("use make your phone yours") ||
                    it.contains("shortcut") ||
                    it.contains("disable") ||
                    it.contains("stop")
            }
            if (isDangerousAppScreen) return true
        }

        val isAccessibilityListScreen = normalized.any { it == "accessibility" || it.contains("accessibility") } &&
            normalized.any {
                it.contains("downloaded apps") ||
                    it.contains("installed apps") ||
                    it.contains("installed services") ||
                    it.contains("downloaded services")
            }
        return isAccessibilityListScreen
    }
}
