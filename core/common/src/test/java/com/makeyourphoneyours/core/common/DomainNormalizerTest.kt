package com.makeyourphoneyours.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DomainNormalizerTest {

    @Test
    fun `normalize strips scheme, www, m, path, query, fragment, and port`() {
        assertEquals("instagram.com", DomainNormalizer.normalize("https://www.instagram.com/reels/123?foo=bar#top"))
        assertEquals("youtube.com", DomainNormalizer.normalize("http://m.youtube.com:443/watch?v=abc"))
        assertEquals("reddit.com", DomainNormalizer.normalize("  REDDIT.COM/r/android  "))
        assertEquals("x.com", DomainNormalizer.normalize("x.com."))
    }

    @Test
    fun `normalize preserves meaningful subdomains`() {
        assertEquals("music.youtube.com", DomainNormalizer.normalize("https://music.youtube.com/library"))
        assertEquals("old.reddit.com", DomainNormalizer.normalize("old.reddit.com"))
    }

    @Test
    fun `normalize rejects invalid inputs and search queries`() {
        assertNull(DomainNormalizer.normalize(""))
        assertNull(DomainNormalizer.normalize("   "))
        assertNull(DomainNormalizer.normalize("instagram"))
        assertNull(DomainNormalizer.normalize("how to block instagram"))
        assertNull(DomainNormalizer.normalize("about:blank"))
        assertNull(DomainNormalizer.normalize("chrome://settings"))
        assertNull(DomainNormalizer.normalize("192.168.1.1"))
        assertNull(DomainNormalizer.normalize("-bad.com"))
    }

    @Test
    fun `extractHost preserves www and m for matching`() {
        assertEquals("www.instagram.com", DomainNormalizer.extractHost("https://www.instagram.com/explore"))
        assertEquals("m.youtube.com", DomainNormalizer.extractHost("m.youtube.com/feed"))
        assertNull(DomainNormalizer.extractHost("cat videos"))
    }

    @Test
    fun `matchesRule matches exact and subdomains without overmatching parent`() {
        assertTrue(DomainNormalizer.matchesRule("instagram.com", "instagram.com"))
        assertTrue(DomainNormalizer.matchesRule("www.instagram.com", "instagram.com"))
        assertTrue(DomainNormalizer.matchesRule("m.instagram.com", "instagram.com"))
        assertFalse(DomainNormalizer.matchesRule("notinstagram.com", "instagram.com"))

        // Explicit subdomain should not match sibling or root domain.
        assertTrue(DomainNormalizer.matchesRule("music.youtube.com", "music.youtube.com"))
        assertTrue(DomainNormalizer.matchesRule("www.music.youtube.com", "music.youtube.com"))
        assertFalse(DomainNormalizer.matchesRule("www.youtube.com", "music.youtube.com"))
        assertFalse(DomainNormalizer.matchesRule("youtube.com", "music.youtube.com"))
    }
}
