package com.sequmio.givlse

import org.junit.Assert.*
import org.junit.Test

class CommunityAvatarTest {
    @Test fun onlyGoogleHttpsPhotosAreLoaded() {
        val valid = "https://lh3.googleusercontent.com/a/example"
        assertEquals(valid, googleAvatarUrl(valid))
        assertNull(googleAvatarUrl(null))
        assertNull(googleAvatarUrl("http://lh3.googleusercontent.com/a"))
        assertNull(googleAvatarUrl("https://googleusercontent.com.evil.example/a"))
        assertNull(googleAvatarUrl("https://lh3.googleusercontent.com@evil.example/a"))
        assertNull(googleAvatarUrl("https://lh3.googleusercontent.com:444/a"))
        assertNull(googleAvatarUrl("https://evil.example/a"))
    }
}
