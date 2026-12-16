package com.makeyourphoneyours.core.common

import java.util.Locale

/**
 * Utilities for normalizing user-entered domains, extracting hostnames from browser address bars,
 * and matching observed browser hosts against configured website rules.
 */
object DomainNormalizer {

    private val schemeRegex = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://")
    private val labelRegex = Regex("^[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?$")

    /**
     * Normalizes a user-supplied URL or domain string into a canonical host (e.g. `instagram.com`).
     * Strips leading `www.` or `m.` only when doing so leaves at least two dot-separated labels.
     * Returns null when the input is blank, contains whitespace, or is not a valid domain.
     */
    fun normalize(rawInput: String): String? {
        val host = extractHost(rawInput) ?: return null
        val stripped = when {
            host.startsWith("www.") && host.removePrefix("www.").count { it == '.' } >= 1 ->
                host.removePrefix("www.")
            host.startsWith("m.") && host.removePrefix("m.").count { it == '.' } >= 1 ->
                host.removePrefix("m.")
            else -> host
        }
        return if (isValidHostname(stripped)) stripped else null
    }

    /**
     * Extracts a lowercase hostname from raw browser URL bar text (which may omit scheme or include paths).
     * Rejects search queries (anything with spaces or missing a dot).
     */
    fun extractHost(rawUrl: String): String? {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() }) return null

        val lower = trimmed.lowercase(Locale.US)
        if (lower.startsWith("about:") ||
            lower.startsWith("chrome:") ||
            lower.startsWith("edge:") ||
            lower.startsWith("file:") ||
            lower.startsWith("content:") ||
            lower.startsWith("javascript:") ||
            lower.startsWith("data:")
        ) {
            return null
        }

        val withoutScheme = schemeRegex.replaceFirst(lower, "")
        val authority = withoutScheme.substringBefore('/').substringBefore('?').substringBefore('#')
        val withoutUserInfo = authority.substringAfterLast('@')
        val host = withoutUserInfo.substringBefore(':').trimEnd('.')

        return if (isValidHostname(host)) host else null
    }

    /**
     * Returns true when [observedHost] matches [ruleDomain] either exactly or as a subdomain.
     * For example: `m.instagram.com` matches `instagram.com`; `www.youtube.com` does NOT match
     * `music.youtube.com`.
     */
    fun matchesRule(observedHost: String, ruleDomain: String): Boolean {
        val observed = observedHost.trim().lowercase(Locale.US).trimEnd('.')
        val rule = ruleDomain.trim().lowercase(Locale.US).trimEnd('.')
        if (observed.isEmpty() || rule.isEmpty()) return false
        return observed == rule || observed.endsWith(".$rule")
    }

    private fun isValidHostname(host: String): Boolean {
        if (host.isEmpty() || host.length > 253 || !host.contains('.')) return false
        val labels = host.split('.')
        if (labels.size < 2) return false
        if (labels.any { it.isEmpty() || !labelRegex.matches(it) }) return false
        // Require TLD to contain at least one letter (avoids matching IPv4 addresses or decimals like 1.5).
        return labels.last().any { it in 'a'..'z' }
    }
}
