package com.cattailsw.mediaplayer

import org.junit.Assert.*
import org.junit.Test

class StreamAddressTest {
    @Test fun explicitWebLinksOnly() {
        for (address in listOf("", "file:///x", "ftp://nas/file", "http:///x", "smb://pc/film",
            "https://name:pass@pc/v", "http://login@pc/", "http://a/\nx", "http://a/" + "a".repeat(8192)))
            assertNull(streamAddress(address))
        assertEquals("https://example.org/a%20b.m3u8?q=4", streamAddress(" https://example.org/a b.m3u8?q=4 "))
    }

    @Test fun localAddressPermission() {
        for (host in listOf("nas", "server.local", "192.168.1.8", "10.0.0.3", "172.31.0.1", "[fd01::1]"))
            assertTrue(host, isLocalHost(host))
        for (host in listOf("media.example.org", "172.32.1.1", "192.169.0.1", "2001:db8::11"))
            assertFalse(host, isLocalHost(host))
    }
}
