package com.makeyourphoneyours.feature.blocker.service

import android.view.accessibility.AccessibilityNodeInfo
import com.makeyourphoneyours.core.common.DomainNormalizer

/**
 * Extracts the current URL host from major Android browsers using AccessibilityNodeInfo.
 * Skips focused address bars so typing a URL or search query never triggers a premature block.
 */
object BrowserUrlExtractor {

    private val browserUrlBarIds: Map<String, List<String>> = mapOf(
        "com.android.chrome" to listOf("com.android.chrome:id/url_bar"),
        "com.chrome.beta" to listOf("com.chrome.beta:id/url_bar"),
        "com.chrome.dev" to listOf("com.chrome.dev:id/url_bar"),
        "com.chrome.canary" to listOf("com.chrome.canary:id/url_bar"),
        "com.brave.browser" to listOf("com.brave.browser:id/url_bar"),
        "org.mozilla.firefox" to listOf("org.mozilla.firefox:id/mozac_browser_toolbar_url_view"),
        "org.mozilla.firefox_beta" to listOf("org.mozilla.firefox_beta:id/mozac_browser_toolbar_url_view"),
        "com.microsoft.emmx" to listOf("com.microsoft.emmx:id/url_bar"),
        "com.sec.android.app.sbrowser" to listOf("com.sec.android.app.sbrowser:id/location_bar_edit_text"),
        "com.opera.browser" to listOf("com.opera.browser:id/url_field"),
        "com.opera.mini.native" to listOf("com.opera.mini.native:id/url_field"),
        "com.vivaldi.browser" to listOf("com.vivaldi.browser:id/url_bar"),
        "com.duckduckgo.mobile.android" to listOf("com.duckduckgo.mobile.android:id/omnibarTextInput"),
        "com.kiwibrowser.browser" to listOf("com.kiwibrowser.browser:id/url_bar"),
    )

    fun isSupportedBrowser(packageName: String): Boolean {
        return packageName in browserUrlBarIds ||
            packageName.contains("browser", ignoreCase = true) ||
            packageName.contains("chrome", ignoreCase = true)
    }

    fun extractHost(root: AccessibilityNodeInfo?, packageName: String): String? {
        if (root == null || !isSupportedBrowser(packageName)) return null

        val knownIds = browserUrlBarIds[packageName].orEmpty()
        for (viewId in knownIds) {
            val nodes = runCatching { root.findAccessibilityNodeInfosByViewId(viewId) }.getOrNull().orEmpty()
            for (node in nodes) {
                if (node.isFocused) return null
                val text = node.text?.toString().orEmpty()
                val host = DomainNormalizer.extractHost(text)
                if (host != null) return host
            }
        }

        // Fallback heuristic for updated view IDs or unlisted Chromium/Custom Tabs browsers.
        return findUrlHostHeuristic(root)
    }

    private fun findUrlHostHeuristic(root: AccessibilityNodeInfo): String? {
        val queue = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
        queue.add(root to 0)
        var visited = 0

        while (queue.isNotEmpty() && visited < 120) {
            val (node, depth) = queue.removeFirst()
            visited++

            val className = node.className?.toString().orEmpty()
            val isTextOrEdit = className.endsWith("EditText") || className.endsWith("TextView")
            if (isTextOrEdit && node.isVisibleToUser) {
                if (node.isFocused) {
                    return null
                }
                val viewId = node.viewIdResourceName.orEmpty()
                val looksLikeUrlField = viewId.contains("url", ignoreCase = true) ||
                    viewId.contains("address", ignoreCase = true) ||
                    viewId.contains("omnibar", ignoreCase = true) ||
                    viewId.contains("location", ignoreCase = true)

                if (looksLikeUrlField) {
                    val host = DomainNormalizer.extractHost(node.text?.toString().orEmpty())
                    if (host != null) return host
                }
            }

            if (depth < 10) {
                for (i in 0 until node.childCount) {
                    node.getChild(i)?.let { child ->
                        queue.add(child to depth + 1)
                    }
                }
            }
        }
        return null
    }
}
