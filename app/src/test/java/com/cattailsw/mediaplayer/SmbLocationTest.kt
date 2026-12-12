package com.cattailsw.mediaplayer

import com.hierynomus.ntlm.messages.NtlmNegotiateFlag.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmbLocationTest {
    @Test fun rootsAndLiteralFolders() {
        val root = SmbLocation("nas", 445, "share", "")
        for (input in listOf("nas/share", "SMB://nas/share/", """\\nas\share""")) {
            assertEquals(input, root, SmbLocation.parse(input))
        }
        assertEquals(
            SmbLocation("nas", 445, "share name", "sub folder"),
            SmbLocation.parse("smb://nas/share name/sub folder")
        )
        assertEquals(
            SmbLocation("nas-1.home.arpa", 1445, "音樂", """現場\%2e%2e\A%2FB"""),
            SmbLocation.parse("""\\nas-1.home.arpa:1445\音樂/現場\%2e%2e/A%2FB/""")
        )
    }

    @Test fun onlyLanAddresses() {
        for (ip in listOf("192.168.1.1", "10.0.2.2", "172.16.1.1", "fd00::1")) {
            assertTrue(ip, privateSmbAddress(java.net.InetAddress.getByName(ip)))
        }
        for (ip in listOf("127.0.0.1", "0.0.0.0", "224.0.0.1", "169.254.1.1", "8.8.8.8", "::1", "2001:db8::1")) {
            assertFalse(ip, privateSmbAddress(java.net.InetAddress.getByName(ip)))
        }
    }

    @Test fun refusesUnprotectedExchange() {
        assertFalse(protectedExchange(emptySet()))
        assertFalse(protectedExchange(setOf(NTLMSSP_NEGOTIATE_KEY_EXCH)))
        assertFalse(protectedExchange(setOf(NTLMSSP_NEGOTIATE_SIGN)))
        assertTrue(protectedExchange(setOf(NTLMSSP_NEGOTIATE_SIGN, NTLMSSP_NEGOTIATE_KEY_EXCH)))
    }

    @Test fun numericHosts() {
        assertEquals(SmbLocation("192.168.2.10", 1, "a", ""), SmbLocation.parse("192.168.2.10:1/a"))
        for (ip in listOf("fd12:3456::a", "FC00::", "fd00:1:2:3:4:5:6:7")) {
            assertEquals(ip, SmbLocation(ip, 65535, "a", "b"), SmbLocation.parse("smb://[$ip]:65535/a/b"))
        }
    }

    @Test fun malformedLocations() {
        for (input in listOf(
            "", "nas", "nas/", "smb://", "/nas/share", "smb:///share", "smb:////nas/share",
            "file://nas/share", "http://nas/share", "smb://user@nas/share", "nas@host/share",
            "a b/share", "-nas/share", "a..b/share", "nas./share", "a%40b/share",
            "nas:/share", "nas:0/share", "nas:65536/share", "nas:+1/share", "nas:-1/share",
            "nas:4:5/share", "nas:999999999999/share", "127.1/a", "10.0.0.256/a", "10.0.00.1/a",
            "::1/a", "[::1/a", "[::1]x/a", "[::]/a", "[::1]/a", "[2001:db8::1]/a", "[fd00::1::2]/a",
            "[fd00:1]/a", "[fd00:::1]/a", "[fd00::12345]/a", "[fd00:1:2:3:4:5:6:7:8]/a",
            "nas/.", "nas/../folder", "nas//share", "nas/share//host/path", "nas/share/./x",
            "nas/share/..", "nas/share/.. /x", """nas/share/\\host\other""", "nas/share/C:/x",
            "nas/share/smb://host/b", "nas/share?a", "nas/share/file#b", "nas/\u0000", "nas/a\nb"
        )) assertNull(input, SmbLocation.parse(input))
    }

    @Test fun childStaysUnderParent() {
        val root = SmbLocation("nas", 1445, "share", "")
        val parent = requireNotNull(root.child("影 集"))
        assertEquals(root.copy(folder = "影 集"), parent)
        assertEquals(root.copy(folder = """影 集\100%"""), parent.child("100%"))
        for (name in listOf(
            "", " ", ".", "..", ".. ", "../x", """..\x""", "/x", "a/b", """a\b""",
            """\\other\share""", "smb://other", "C:", "a?b", "#x", "a\tb", "a\u007fb", "\u0085x"
        )) assertNull(name, parent.child(name))
    }

    @Test fun mediaUsesFinalExtensionOnly() {
        for (name in listOf(
            "a.MKV", "b.WEBM", "c.MP4", "d.m4v", "聲 音.FLAC", "f.ogg",
            "g.opus", "h.mp3", "i.m4a", "j.wav", "k.MkV"
        )) assertTrue(name, smbMediaName(name))
        for (name in listOf(
            "mp4", ".mkv", "a.m3u", "b.M3U8", "c.pls", "d.mpd", "e.jpg", "f.png",
            "g.mp4.exe", "h.bat", "i/m.mp4", "j.mp4?x"
        )) assertFalse(name, smbMediaName(name))
    }
}
