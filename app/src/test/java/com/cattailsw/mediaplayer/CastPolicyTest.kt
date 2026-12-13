package com.cattailsw.mediaplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CastPolicyTest {
    @Test fun canonicalizesWebLinksWithoutChangingEncodedQueryValues() {
        assertEquals(
            "https://media.example.org/a%20b.m3u8?token=a%2Bb%2Fc%3D&part=2",
            castUrl(" HTTPS://MEDIA.Example.org:443/a b.m3u8?token=a%2Bb%2Fc%3D&part=2 ")
        )
        assertEquals("https://localhost.example.org/film", castUrl("https://localhost.example.org/film"))
    }

    @Test fun acceptsLanResourcesIncludingOpaqueDlnaPathsAndIpv6() {
        for (url in listOf("http://192.168.1.20:8200/res/42", "http://nas.local:9000/movie.mp4",
            "http://[fd01::2]:8200/res/42")) {
            assertEquals(url, castUrl(url))
        }
    }

    @Test fun rejectsMissingAndDeviceOnlySources() {
        for (value in listOf(null, "", " \t ", "file:///movies/a.mp4", "content://media/video/42",
            "cmedia://smb/file", "smb://nas/share/a.mp4", "android.resource://example/42",
            "ftp://media.example.org/a.mp4")) {
            assertNull(value, castUrl(value))
        }
    }

    @Test fun rejectsUserInfoAndInvalidStreamAddresses() {
        for (url in listOf("https://user@media.example.org/a", "http://user:pass@nas/a",
            "https://:pass@media.example.org/a", "http:///a", "https://nas:65536/a",
            "http://nas/a\nb", "http://nas/a\\b", "http://nas/" + "a".repeat(8192))) {
            assertNull(castUrl(url))
        }
    }

    @Test fun rejectsLocalhostNamesLoopbackAndUnspecifiedAddresses() {
        for (host in listOf("localhost", "LOCALHOST.", "media.localhost", "a.b.LocalHost.",
            "127.0.0.1", "127.42.0.7", "0.0.0.0", "[::]", "[::1]", "[0:0:0:0:0:0:0:1]",
            "[::ffff:127.0.0.1]", "[::ffff:7f2a:7]", "[::ffff:0.0.0.0]")) {
            assertNull(host, castUrl("https://$host:8443/film.mp4"))
        }
    }

    @Test fun rejectsAmbiguousNumericHostsEvenWhenTheyCouldRepresentLanAddresses() {
        for (host in listOf("127.1", "2130706433", "0x7f000001", "0177.0.0.1",
            "10.1", "010.0.0.1", "192.168.1.256")) {
            assertNull(host, castUrl("http://$host/res/42"))
        }
    }

    @Test fun recognizesHlsEvenWithConflictingContainerHints() {
        val hls = setOf("application/vnd.apple.mpegurl", "application/x-mpegurl")
        val mime = castMime("/live/index.M3u8", null, null)
        assertTrue("Unexpected HLS MIME $mime", mime != null && mime.lowercase() in hls)
        assertEquals(mime, castMime("/live/index.m3u8", "video/mp4", "audio/mpeg"))
    }

    @Test fun knownSuffixesTakePrecedenceOverContainerHints() {
        for ((suffix, expected) in listOf(
            "MkV" to "video/x-matroska", "MP4" to "video/mp4", "WebM" to "video/webm",
            "MpEg" to "video/mpeg", "MPG" to "video/mpeg", "Mp3" to "audio/mpeg",
            "FlAc" to "audio/flac", "M4A" to "audio/mp4"
        )) {
            val path = "/media/title.$suffix"
            assertEquals(path, expected, castMime(path, null, null))
            val conflicting = if (expected.startsWith("video/")) castMime(path, null, "audio/flac")
                else castMime(path, "video/mp4", null)
            assertEquals(path, expected, conflicting)
        }
    }

    @Test fun opaqueDlnaPathsCanUseSupportedContainerHints() {
        assertEquals("video/mp4", castMime("/res/42", "video/mp4", null))
        assertEquals("audio/mp4", castMime("/res/43", null, "audio/mp4"))
    }

    @Test fun unknownPathsAndElementaryStreamsDoNotImplyAContainer() {
        for (path in listOf("/res/42", "/movie.unknown", "/movie.mp4/res", "/song.mp3.bak")) {
            assertNull(path, castMime(path, null, null))
        }
        assertNull(castMime("/res/42", "video/avc", null))
        assertNull(castMime("/res/42", null, "audio/mp4a-latm"))
        assertNull(castMime("/res/42", "video/avc", "audio/mp4a-latm"))
        assertNull(castMime("/res/42", "video/x-unknown", "audio/x-unknown"))
        assertNull(castMime("/res/42", "application/octet-stream", null))
    }
}
