package com.antigravity.remote.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HostProfileTest {
    @Test
    fun remoteNormalizationInfersSchemeCorrectly() {
        assertEquals("http://100.64.0.10:8765", HostProfile.normalizeRemote("100.64.0.10:8765"))
        assertEquals("https://demo.ts.net:8443", HostProfile.normalizeRemote("https://demo.ts.net:8443/"))
        assertEquals("https://example.com", HostProfile.normalizeRemote("example.com"))
        assertEquals("https://example.com:443", HostProfile.normalizeRemote("example.com:443"))
        assertEquals("http://example.com:8765", HostProfile.normalizeRemote("example.com:8765"))
    }

    @Test
    fun probeEndpointsContainLanAndRemoteWithFlipFallbackWhenImplicit() {
        val profile = HostProfile(
            name = "Mac",
            baseURLString = "192.168.1.100:8765",
            remoteURLString = "myhost.ts.net:8443",
            useTLS = false
        )
        val eps = profile.probeEndpoints()
        assertEquals(3, eps.size)
        assertEquals("http://192.168.1.100:8765", eps[0].url)
        assertFalse(eps[0].isRemote)
        assertEquals("http://myhost.ts.net:8443", eps[1].url)
        assertTrue(eps[1].isRemote)
        assertEquals("https://myhost.ts.net:8443", eps[2].url)
        assertTrue(eps[2].isRemote)
    }

    @Test
    fun prePairedHostHasExplicitEndpointsWithoutDuplicateFlip() {
        val profile = HostProfile(
            name = "Demo MacBook",
            baseURLString = "http://192.168.1.100:8765",
            remoteURLString = "https://demo-mac.example.ts.net:8443",
            useTLS = false
        )
        val eps = profile.probeEndpoints()
        assertEquals(2, eps.size)
        assertEquals("http://192.168.1.100:8765", eps[0].url)
        assertEquals("https://demo-mac.example.ts.net:8443", eps[1].url)
    }
}
