package com.grabem.core.domain.util

import com.grabem.core.domain.model.Platform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlatformDetectorTest {

    @Test
    fun `matches threads_com and threads_net strictly including subdomains and rejects spoofs`() {
        assertEquals(Platform.THREADS, PlatformDetector.detectFromUrl("https://threads.com/@user/post/123"))
        assertEquals(Platform.THREADS, PlatformDetector.detectFromUrl("https://www.threads.com/@user/post/123"))
        assertEquals(Platform.THREADS, PlatformDetector.detectFromUrl("https://threads.net/@user/post/123"))
        assertEquals(Platform.THREADS, PlatformDetector.detectFromUrl("https://www.threads.net/t/abc"))
        assertEquals(Platform.THREADS, PlatformDetector.detectFromUrl("https://m.threads.com/t/abc"))

        // Spoofed domains must NEVER match via substring contains
        assertEquals(Platform.GENERIC, PlatformDetector.detectFromUrl("https://notthreads.com/@user/post/123"))
        assertEquals(Platform.GENERIC, PlatformDetector.detectFromUrl("https://threads.com.evil.org/post/123"))
        assertEquals(Platform.GENERIC, PlatformDetector.detectFromUrl("https://mythreads.net/post/123"))
        assertEquals(Platform.GENERIC, PlatformDetector.detectFromUrl("https://evil-instagram.com/p/123"))
        assertEquals(Platform.GENERIC, PlatformDetector.detectFromUrl("not a valid url"))

        assertTrue(PlatformDetector.matchesDomain("www.threads.com", "threads.com"))
        assertFalse(PlatformDetector.matchesDomain("fakethreads.com", "threads.com"))
    }
}
