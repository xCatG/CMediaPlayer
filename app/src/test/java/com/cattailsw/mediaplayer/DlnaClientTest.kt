package com.cattailsw.mediaplayer

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DlnaClientTest {
    private val service = "urn:schemas-upnp-org:service:ContentDirectory:2"
    private val host = "192.168.1.20"
    private val device = DlnaWire.endpoint("http://$host:8200/upnp/device.xml")
    private val serverType = "urn:schemas-upnp-org:device:MediaServer:1"

    @Test fun discoveryDistinguishesNoAdvertisementsFromFailedDescriptions() {
        val failed = Result.failure<DlnaServer>(DlnaFailure("HTTP 403"))
        val server = DlnaServer("Test", "http://$host/control", service)
        val ok = Result.success(server)
        assertTrue(describedServers(emptyList()).isEmpty())
        assertEquals(listOf(server), describedServers(listOf(failed, ok, ok)))
        val error = assertThrows(DlnaFailure::class.java) { describedServers(listOf(failed, failed)) }
        assertEquals("HTTP 403", error.detail)
    }

    private fun description(control: String, base: String = "") = """
        <d:root xmlns:d="urn:schemas-upnp-org:device-1-0">$base
          <d:device><d:deviceType>$serverType</d:deviceType><d:friendlyName>NAS &amp; TV</d:friendlyName>
            <d:serviceList>
              <d:service><d:serviceType>urn:schemas-upnp-org:service:ConnectionManager:1</d:serviceType>
                <d:controlURL>/wrong</d:controlURL></d:service>
              <d:service><d:serviceType>$service</d:serviceType><d:controlURL>$control</d:controlURL></d:service>
            </d:serviceList>
          </d:device>
        </d:root>"""

    private fun escape(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    private fun soap(result: String, counts: String = "") = """
        <env:Envelope xmlns:env="http://schemas.xmlsoap.org/soap/envelope/"><env:Body>
          <c:BrowseResponse xmlns:c="$service"><c:Result>$result</c:Result>$counts</c:BrowseResponse>
        </env:Body></env:Envelope>"""

    private fun didl(rows: String) = """
        <DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/"
                   xmlns:t="http://purl.org/dc/elements/1.1/" xmlns:u="urn:schemas-upnp-org:metadata-1-0/upnp/">
          $rows
        </DIDL-Lite>"""

    @Test fun searchAndRepliesAreSpecificToTheRespondingMediaServer() {
        assertTrue(DlnaWire.search.endsWith("ST: $serverType\r\n\r\n"))
        val reply = "HTTP/1.1 200 OK\r\nsT: $serverType\r\nLoCaTiOn: $device\r\n\r\n"
        assertEquals(device, DlnaWire.location(reply, host))
        assertNull(DlnaWire.location(reply, "192.168.1.21"))
        assertNull(DlnaWire.location(reply.replace("MediaServer", "MediaRenderer"), host))
        assertNull(DlnaWire.location(reply.replace("200", "404"), host))
        assertNull(DlnaWire.location(reply.replace("$host:", "user@$host:"), host))
        for (ip in listOf("127.0.0.1", "169.254.169.254", "203.0.113.1", "172.32.1.1")) {
            assertNull(DlnaWire.location(reply.replace(host, ip), ip))
        }
    }

    @Test fun manualUrlsAllowLoopbackAndEmulatorButRejectCredentialsAndNonLocalHosts() {
        for (name in listOf("10.0.2.2", "localhost", "127.0.0.1", "172.31.0.1")) {
            assertEquals(name, DlnaWire.endpoint("http://$name:8080/device").host)
        }
        for (bad in listOf("file:///device", "http://user:pass@$host/", "https://example.org/",
            "http://10.0.2.2.example.org/", "http://192.168.1.256/", "http://010.0.0.1/")) {
            assertThrows(IllegalArgumentException::class.java) { DlnaWire.endpoint(bad) }
        }
    }

    @Test fun resolvesControlRelativeToLocationOrUrlBaseAndKeepsServiceVersion() {
        val relative = DlnaWire.description(device, description("control"))
        assertEquals(DlnaServer("NAS & TV", "http://$host:8200/upnp/control", service), relative)
        val xml = description("../browse", "<URLBase>https://$host:9443/a/b/</URLBase>")
        assertEquals("https://$host:9443/a/browse", DlnaWire.description(device, xml).controlUrl)
    }

    @Test fun refusesForeignBasesAndControlEndpoints() {
        assertThrows(IllegalArgumentException::class.java) {
            DlnaWire.description(device, description("/control", "<URLBase>http://localhost/</URLBase>"))
        }
        for (bad in listOf("//10.0.0.3/control", "http://user@$host/", "file:///control")) {
            assertThrows(IOException::class.java) { DlnaWire.description(device, description(bad)) }
        }
    }

    @Test fun serializesBrowseDirectChildrenAndEscapesTheEntireId() {
        val xml = DlnaWire.envelope(service, "A&<\"'>\r中", 64)
        assertTrue(xml.contains("<u:Browse xmlns:u=\"$service\">"))
        assertTrue(xml.contains("<ObjectID>A&amp;&lt;&quot;&apos;&gt;&#13;中</ObjectID>"))
        assertTrue(xml.contains("<BrowseFlag>BrowseDirectChildren</BrowseFlag>"))
        assertTrue(xml.contains("<StartingIndex>64</StartingIndex><RequestedCount>64</RequestedCount>"))
        assertThrows(IllegalArgumentException::class.java) { DlnaWire.envelope("$service\r\nX: a", "0", 0) }
        assertThrows(IllegalArgumentException::class.java) { DlnaWire.envelope(service, "0", -1) }
    }

    @Test fun parsesEscapedDidlAndPagesByRawCountIncludingSkippedPhotos() {
        val rows = """
            <container id="a&amp;b"><t:title>劇集</t:title></container>
            <item id="1"><t:title>One &amp; Two</t:title>
              <res protocolInfo="http-get:*:image/jpeg:*">/thumbnail</res>
              <res protocolInfo="http-get:*:application/octet-stream:*">/preview.mp4</res>
              <res protocolInfo="http-get:*:video/mp4:*">http://$host:9000/movie?a=1&amp;b=2</res>
            </item>
            <item id="2"><res protocolInfo="http-get:*:image/png:*">/cover.png</res></item>
            <item id="3"><t:title>Track</t:title><res protocolInfo="http-get:*:audio/mpeg:*">song</res></item>"""
        val xml = soap(escape(didl(rows)), "<NumberReturned>4</NumberReturned><TotalMatches>20</TotalMatches>")
        val page = DlnaWire.page(device, xml, 8)
        assertEquals(listOf(
            DlnaItem("劇集", "a&b", null),
            DlnaItem("One & Two", "1", "http://$host:9000/movie?a=1&b=2", DlnaHints(mime = "video/mp4")),
            DlnaItem("Track", "3", "http://$host:8200/upnp/song", DlnaHints(mime = "audio/mpeg"))
        ), page.items)
        assertEquals(12, page.nextOffset)
        assertNull(DlnaWire.page(device, xml, 16).nextOffset)
    }

    @Test fun preferredResourceSuppliesItsOwnHintsEvenWhenTheFallbackHasTheSameUrl() {
        val rows = """
            <item id="movie">
              <res protocolInfo="http-get:*:image/jpeg:*" size="123" bitrate="1">/cover</res>
              <res protocolInfo="http-get:*:application/octet-stream:*" size="456" bitrate="2">/movie.mp4</res>
              <res protocolInfo="http-get:*:video/mp4:*" size="5368709120" bitrate="1250000">/movie.mp4</res>
              <res protocolInfo="http-get:*:video/mp4:*" size="789" bitrate="3">/other.mp4</res>
            </item>"""
        val item = DlnaWire.page(device, soap(escape(didl(rows))), 0).items.single()
        assertEquals("http://$host:8200/movie.mp4", item.url)
        assertEquals(DlnaHints(5_368_709_120L, 10_000_000L, "video/mp4"), item.hints)
    }

    @Test fun firstGenericFallbackKeepsItsHintsAndImagesStillCountForPaging() {
        val rows = """
            <item id="photo"><res size="50" bitrate="5">/photo.jpg</res></item>
            <item id="track"><u:class>object.item.audioItem</u:class>
              <res protocolInfo="http-get:*:image/png:*" size="60" bitrate="6">/art</res>
              <res protocolInfo="http-get:*:application/octet-stream:*" size="700" bitrate="4294967295">/stream</res>
              <res size="80" bitrate="8">/other.mp3</res>
            </item>"""
        val page = DlnaWire.page(device, soap(didl(rows), "<TotalMatches>3</TotalMatches>"), 0)
        val item = page.items.single()
        assertEquals("http://$host:8200/stream", item.url)
        assertEquals(DlnaHints(700L, 34_359_738_360L), item.hints)
        assertEquals(2, page.nextOffset)
    }

    @Test fun missingOrInvalidHintsAreIndependentAndNeverFilledFromAnotherResource() {
        val rows = """
            <item id="missing" size="1" bitrate="2">
              <res size="123" bitrate="456">/preview.mp4</res>
              <res protocolInfo="http-get:*:video/mp4:*">/movie</res>
            </item>
            <item id="zero"><res size="0" bitrate="0">/zero.mp3</res></item>
            <item id="negative"><res size="-1" bitrate="-2">/negative.mp3</res></item>
            <item id="invalid"><res size="bad" bitrate="1.5">/invalid.mp3</res></item>
            <item id="largeSize"><res size="9223372036854775808" bitrate="1">/a.mp3</res></item>
            <item id="largeRate"><res size="9223372036854775807" bitrate="4294967296">/b.mp3</res></item>"""
        val items = DlnaWire.page(device, soap(didl(rows)), 0).items
        assertEquals(listOf(
            DlnaHints(mime = "video/mp4"), DlnaHints(), DlnaHints(), DlnaHints(),
            DlnaHints(bitrateBps = 8L), DlnaHints(sizeBytes = Long.MAX_VALUE)
        ), items.map { it.hints })
    }

    @Test fun skipsUnsafeAndNonHttpResourcesWithoutTurningThemIntoFolders() {
        val rows = """
            <item id="bad"><res>file:///movie.mp4</res><res>//other.example/video.mp4</res>
              <res>http://user@$host/movie.mp4</res><res>http://10.0.2.2/movie.mp4</res>
              <res protocolInfo="rtsp-rtp-udp:*:video/mp4:*">/bad.mp4</res></item>
            <item id="good"><t:title>Live</t:title><u:class>object.item.audioItem</u:class>
              <res>/poster.jpg</res><res>/stream</res></item>"""
        val xml = soap("<![CDATA[${didl(rows)}]]>")
        assertEquals(DlnaPage(listOf(DlnaItem("Live", "good", "http://$host:8200/stream")), null),
            DlnaWire.page(device, xml, 0))
    }

    @Test fun filteredPageCanAdvanceButEmptyOrOverflowingPageStops() {
        val counts = "<NumberReturned>1</NumberReturned><TotalMatches>4294967295</TotalMatches>"
        val filtered = soap(didl("<item id=\"1\"><res>/a.jpg</res></item>"), counts)
        assertEquals(DlnaPage(emptyList(), 1), DlnaWire.page(device, filtered, 0))
        assertNull(DlnaWire.page(device, filtered, Int.MAX_VALUE).nextOffset)
        assertNull(DlnaWire.page(device, soap("", counts), 0).nextOffset)
    }

    @Test fun onlyExplicitZeroCountsOnAnEmptyFirstPageMeanEmptyFolder() {
        val zero = "<NumberReturned>0</NumberReturned><TotalMatches>0</TotalMatches>"
        val empty = soap(escape(didl("")), zero)
        assertTrue(DlnaWire.page(device, empty, 0).serverEmpty)
        assertTrue(DlnaWire.page(device, soap("", zero), 0).serverEmpty)
        assertFalse(DlnaWire.page(device, empty, 64).serverEmpty)
        assertFalse(DlnaWire.page(device, soap(""), 0).serverEmpty)
        val photo = didl("""<item id="thumb"><res>/cover.jpg</res></item>""")
        assertFalse(DlnaWire.page(device, soap(photo, zero), 0).serverEmpty)
        assertFalse(DlnaWire.page(device, soap("<unknown/>", zero), 0).serverEmpty)
        val conflicting = "<NumberReturned>0</NumberReturned><TotalMatches>1</TotalMatches>"
        assertFalse(DlnaWire.page(device, soap("", conflicting), 0).serverEmpty)
    }

    @Test fun rejectsDeclarationsInDeviceXmlAndInsideEscapedDidl() {
        val dtd = """<!DOCTYPE root [<!ENTITY x "expanded">]>"""
        assertThrows(IllegalArgumentException::class.java) {
            DlnaWire.description(device, dtd + description("/control"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            DlnaWire.page(device, soap(escape(dtd + "<DIDL-Lite/>")), 0)
        }
    }

    @Test fun rejectsExcessiveNestingAndSoapFaults() {
        val nested = "<a>".repeat(41) + "</a>".repeat(41)
        assertThrows(IllegalArgumentException::class.java) { DlnaWire.description(device, nested) }
        assertThrows(IllegalArgumentException::class.java) {
            DlnaWire.page(device, "<Envelope><Body><Fault/></Body></Envelope>", 0)
        }
    }
}
