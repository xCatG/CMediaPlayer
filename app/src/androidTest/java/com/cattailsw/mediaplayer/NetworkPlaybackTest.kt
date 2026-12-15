package com.cattailsw.mediaplayer

import android.content.res.Configuration
import android.view.KeyEvent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.Closeable
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(UnstableApi::class)
class NetworkPlaybackTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val vm get() = ViewModelProvider(ui.activity)[ExoHolderVM::class.java]
    private val library get() = ViewModelProvider(ui.activity)[NetworkLibrary::class.java]
    private val tv get() = ui.activity.resources.configuration.uiMode and
        Configuration.UI_MODE_TYPE_MASK == Configuration.UI_MODE_TYPE_TELEVISION

    private fun server() = Fixture(ui.activity.resources.openRawResource(R.raw.night_train).use { it.readBytes() })

    private fun playing() {
        ui.waitUntil(15_000) {
            ui.runOnUiThread {
                check(vm.problem == null) { vm.problem.orEmpty() }
                vm.player?.isPlaying == true && vm.player!!.currentPosition > 200 &&
                    vm.raster.width > 0 && !vm.directOnly
            }
        }
    }

    private fun openRow(title: String) {
        ui.waitUntil(8_000) {
            ui.runOnUiThread {
                check(library.error == null) { library.error.orEmpty() }
                !library.busy
            } && ui.onAllNodesWithText(title).fetchSemanticsNodes().isNotEmpty()
        }
        val row = ui.onNodeWithText(title)
        if (tv) {
            ui.waitForIdle()
            row.assertIsFocused()
            InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
        } else row.performClick()
    }

    @Test fun browseServerFolderPlayAndReturn() {
        server().use { server ->
            connectManually(server)
            openRow("Test library")
            openRow("Recordings")
            awaitDisplayed("Local clip")
            if (!tv && ui.activity.resources.configuration.screenWidthDp < 680) {
                val requestsBeforeFilter = server.requests.toList()
                ui.onNodeWithText("All").assertIsDisplayed()
                ui.onNodeWithText("Folders").performClick()
                ui.onNodeWithText("No matches in this folder.").assertIsDisplayed()
                ui.onNodeWithText("Local clip").assertDoesNotExist()
                ui.onNodeWithText("Media").performClick()
                val search = ui.onNode(hasSetTextAction())
                search.performTextReplacement("absent")
                ui.onNodeWithText("Local clip").assertDoesNotExist()
                search.performTextReplacement("local")
                ui.onNodeWithText("Local clip").assertIsDisplayed()
                assertEquals(requestsBeforeFilter, server.requests.toList())
            }
            openRow("Local clip")
            playing()
            assertTrue(server.requests.containsAll(listOf("0", "movies", "/night.webm")))
            server.assertControlRequests()
            ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() }
            ui.onNodeWithText("Local clip").assertIsDisplayed()
            if (tv) ui.onNodeWithText("Local clip").assertIsFocused()
            if (!tv && ui.activity.resources.configuration.screenWidthDp < 680) {
                ui.onNode(hasSetTextAction()).assertTextContains("local")
                ui.onNodeWithText("Media").assertIsSelected()
                ui.onNodeWithContentDescription("Clear search").performClick()
            }
            ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() }
            ui.onNodeWithText("Recordings").assertIsDisplayed()
            ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() }
            ui.onNodeWithText("Test library").assertIsDisplayed()
            ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() }
            ui.onNodeWithText("CMediaPlayer").assertIsDisplayed()
        }
    }

    @Test fun mediaInfoReadsThePlayingDlnaStreamWithoutASecondRequest() {
        server().use { server ->
            connectManually(server)
            openRow("Test library")
            openRow("Recordings")
            openRow("Local clip")
            playing()
            val before = server.requests.toList()
            ui.runOnIdle { ui.activity.findViewById<GesturePlayerView>(R.id.video_view).showController() }
            ui.onNodeWithContentDescription("Media info").performClick()
            ui.onNodeWithText("DLNA").assertIsDisplayed()
            ui.onNodeWithText("VP9").assertExists()
            ui.onNodeWithText("480 × 360").assertExists()
            ui.onNodeWithText("800 kb/s").assertExists()
            // The HTTP length wins over an incorrect advertised resource size.
            val size = ui.activity.resources.openRawResource(R.raw.night_train).use { it.readBytes().size.toLong() }
            ui.onNodeWithText(checkNotNull(MediaInfoText.bytes(size))).assertExists()
            ui.onNodeWithText("Close").performClick()
            ui.runOnIdle { assertTrue(vm.player!!.playWhenReady) }
            assertEquals(before, server.requests.toList())
        }
    }

    @Test fun dlnaUsesDirectorySizeWhenStreamLengthIsUnknown() {
        server().use { server ->
            server.streamWithoutLength = true
            openRecordings(server, Page.CLIP)
            openRow("Local clip")
            playing()
            val size = ui.activity.resources.openRawResource(R.raw.night_train).use { it.readBytes().size.toLong() }
            ui.runOnIdle {
                val rows = vm.probe!!.snapshot(vm.player!!).first().rows.toMap()
                assertEquals(MediaInfoText.bytes(size), rows["File size"])
                assertTrue(rows.getValue("Avg. total bitrate").startsWith("≈ "))
                assertFalse("Server bitrate" in rows)
            }
        }
    }

    @Test fun openUrlRejectsInvalidAddressThenPlaysVideo() {
        server().use { server ->
            ui.onNodeWithText("Stream URL").performClick()
            val field = ui.onNode(hasSetTextAction())
            field.performTextReplacement("file:///sdcard/no")
            ui.onNodeWithText("Play").assertIsNotEnabled()
            field.performTextReplacement(server.base + "/night.webm")
            ui.onNodeWithText("Play").assertIsEnabled().performClick()
            playing()
            assertEquals(listOf("/night.webm"), server.requests.distinct())
        }
    }

    @Test fun networkScansOnceAcrossRotationAndAllowsRescanAfterSuccessAndFailure() {
        val results = CompletableDeferred<List<DlnaServer>>()
        var scans = 0
        ui.runOnIdle {
            library.discoverServers = {
                when (++scans) {
                    1 -> results.await()
                    2 -> throw IOException("Fixture offline")
                    else -> emptyList()
                }
            }
        }
        ui.onNodeWithText("Network").performClick()
        ui.onNodeWithText("Scanning…").assertIsNotEnabled()
        ui.onNodeWithText("Add folder").assertIsEnabled()
        ui.onNodeWithText("Add server").assertIsEnabled()
        ui.runOnIdle {
            library.search() // Simulate another action before the disabled button is redrawn.
            assertEquals(1, scans)
        }
        ui.activityRule.scenario.recreate()
        ui.onNodeWithText("Scanning…").assertIsNotEnabled()
        ui.runOnIdle { assertEquals(1, scans) }

        results.complete(listOf(DlnaServer("Test NAS", "http://127.0.0.1/control", "ContentDirectory")))
        awaitDisplayed("Test NAS")
        if (tv) ui.onNodeWithText("Test NAS").assertIsFocused()
        ui.onNodeWithText("Rescan").assertIsEnabled().performClick()
        ui.onNodeWithText("Couldn’t reach the server", substring = true).assertIsDisplayed()
        ui.onNodeWithText("Rescan").assertIsEnabled().performClick()
        ui.onNodeWithText("No media servers found.", substring = true).assertIsDisplayed()
        ui.runOnIdle { assertEquals(3, scans) }
    }

    @Test fun leavingNetworkCancelsDiscoveryAndReopeningStartsFresh() {
        var starts = 0
        var cancelled = false
        ui.runOnIdle {
            library.discoverServers = {
                if (++starts == 1) {
                    try { awaitCancellation() } finally { cancelled = true }
                }
                emptyList()
            }
        }
        ui.onNodeWithText("Network").performClick()
        ui.onNodeWithText("Scanning…").assertIsNotEnabled()
        ui.onNodeWithText("Back").performClick()
        ui.onNodeWithText("CMediaPlayer").assertIsDisplayed()
        ui.runOnIdle {
            assertTrue(cancelled)
            assertNull(library.page)
            assertFalse(library.busy)
        }
        ui.onNodeWithText("Network").performClick()
        ui.onNodeWithText("Rescan").assertIsEnabled()
        ui.runOnIdle { assertEquals(2, starts) }
    }

    private fun connectManually(server: Fixture) {
        // Manual connection must replace an in-flight scan, without ever sending real multicast.
        ui.runOnIdle { library.discoverServers = { awaitCancellation() } }
        ui.onNodeWithText("Network").performClick()
        ui.onNodeWithText("Scanning…").assertIsNotEnabled()
        ui.onNodeWithText("Add server").performClick()
        ui.onNode(hasSetTextAction()).performTextReplacement(server.base + "/device.xml")
        ui.onNodeWithText("Connect").assertIsEnabled().performClick()
    }

    private enum class Page { CLIP, EMPTY, JPEG }

    private fun openRecordings(server: Fixture, page: Page) {
        server.recordings = page
        connectManually(server)
        openRow("Test library")
        openRow("Recordings")
    }

    private fun awaitDisplayed(text: String) {
        ui.waitUntil(8_000) {
            ui.runOnUiThread { !library.busy } &&
                ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNodeWithText(text).assertIsDisplayed()
    }

    @Test fun emptyRecordingsRefreshShowsNewClip() {
        server().use { server ->
            openRecordings(server, Page.EMPTY)
            val message = "The server reports this folder is empty. Check its indexed folders and sharing settings."
            awaitDisplayed(message)
            ui.onNodeWithText("Refresh").assertIsDisplayed().assertIsEnabled()
            ui.onNodeWithText("Local clip").assertDoesNotExist()
            val previous = server.requests.count { it == "movies" }
            assertTrue("Expected initial Recordings browse", previous > 0)
            server.recordings = Page.CLIP
            openRow("Refresh")
            awaitDisplayed("Local clip")
            ui.onNodeWithText(message).assertDoesNotExist()
            if (tv) ui.onNodeWithText("Local clip").assertIsFocused()
            ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() }
            ui.onNodeWithText("Recordings").assertIsDisplayed()
            assertTrue("Refresh must browse Recordings again", server.requests.count { it == "movies" } > previous)
            server.assertControlRequests()
        }
    }

    @Test fun jpegOnlyRecordingsHasNoRefresh() {
        server().use { server ->
            openRecordings(server, Page.JPEG)
            awaitDisplayed("No playable media on this page.")
            ui.onNodeWithText("Refresh").assertDoesNotExist()
            server.assertControlRequests()
        }
    }

    private class Fixture(private val clip: ByteArray) : Closeable {
        private val socket = ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))
        val base = "http://127.0.0.1:${socket.localPort}"
        val requests = CopyOnWriteArrayList<String>()
        @Volatile var recordings = Page.CLIP
        @Volatile var streamWithoutLength = false
        private data class Control(val target: String, val valid: Boolean, val close: Boolean)
        private val controls = CopyOnWriteArrayList<Control>()
        private val service = "urn:schemas-upnp-org:service:ContentDirectory:1"
        private val worker = thread(isDaemon = true) {
            while (!socket.isClosed) {
                try {
                    socket.accept().use { respond(it) }
                } catch (_: IOException) {
                    // A seek or closing playback may cancel a response in flight.
                }
            }
        }

        // Assert on the instrumentation thread, including repeat browses after Refresh.
        fun assertControlRequests() {
            val seen = controls.toList()
            assertTrue("Missing descriptor, root or folder request",
                seen.map { it.target }.containsAll(listOf("descriptor", "0", "movies")))
            for (request in seen) {
                assertTrue("Expected descriptor GET or SOAP Browse POST for ${request.target}", request.valid)
                assertTrue("Missing Connection: close for ${request.target}", request.close)
            }
        }

        override fun close() {
            socket.close()
            worker.join(3_000)
            assertFalse(worker.isAlive)
        }

        private fun respond(connection: Socket) {
            connection.soTimeout = 2000
            val input = connection.getInputStream().bufferedReader(Charsets.US_ASCII)
            val request = input.readLine()?.split(' ') ?: return
            val method = request.first()
            val path = request.getOrNull(1) ?: return
            val headers = generateSequence { input.readLine() }.takeWhile { it.isNotEmpty() }
                .associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }
            val length = headers["content-length"]?.toInt() ?: 0
            val body = buildString { repeat(length) { append(input.read().toChar()) } }
            val close = headers["connection"].equals("close", ignoreCase = true)
            val data = when (path) {
                "/device.xml" -> {
                    controls.add(Control("descriptor", method == "GET", close))
                    """<root><device><deviceType>urn:schemas-upnp-org:device:MediaServer:1</deviceType>
                        <friendlyName>Test library</friendlyName><serviceList><service><serviceType>$service</serviceType>
                        <controlURL>/control</controlURL></service></serviceList></device></root>""".toByteArray()
                }
                "/control" -> {
                    val browse = method == "POST" && headers["soapaction"] == "\"$service#Browse\""
                    val id = body.substringAfter("<ObjectID>").substringBefore("</ObjectID>")
                    val hints = if (streamWithoutLength) "size=\"${clip.size}\"" else "size=\"5\" bitrate=\"100000\""
                    val row = when (id) {
                        "0" -> """<container id="movies"><dc:title>Recordings</dc:title></container>"""
                        "movies" -> when (recordings) {
                            Page.EMPTY -> ""
                            Page.JPEG -> """<item id="p"><dc:title>Photo</dc:title>
                                <res protocolInfo="http-get:*:image/jpeg:*">$base/photo.jpg</res></item>"""
                            Page.CLIP -> """<item id="v"><dc:title>Local clip</dc:title>
                                <res protocolInfo="http-get:*:video/webm:*" $hints>$base/night.webm</res></item>"""
                        }
                        else -> error("Unknown container")
                    }
                    controls.add(Control(id, browse && "<StartingIndex>0</StartingIndex>" in body, close))
                    requests.add(id)
                    val count = if (row.isEmpty()) 0 else 1
                    val result = """<DIDL-Lite xmlns:dc="http://purl.org/dc/elements/1.1/">$row</DIDL-Lite>"""
                        .replace("<", "&lt;").replace(">", "&gt;")
                    """<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body>
                        <u:BrowseResponse xmlns:u="$service"><Result>$result</Result><NumberReturned>$count</NumberReturned>
                        <TotalMatches>$count</TotalMatches></u:BrowseResponse></s:Body></s:Envelope>""".toByteArray()
                }
                "/night.webm" -> { requests.add(path); clip }
                else -> return
            }
            val range = headers["range"]?.substringAfter("bytes=")?.substringBefore('-')?.toIntOrNull()
            val start = range ?: 0
            val type = if (data === clip) "video/webm" else "text/xml"
            val head = buildString {
                if (range == null) append("HTTP/1.1 200 OK\r\n") else {
                    append("HTTP/1.1 206 Partial Content\r\nContent-Range: bytes $start-${data.lastIndex}/${data.size}\r\n")
                }
                append("Content-Type: $type\r\n")
                if (data !== clip || !streamWithoutLength) append("Content-Length: ${data.size - start}\r\n")
                append("Accept-Ranges: bytes\r\nConnection: close\r\n\r\n")
            }
            connection.getOutputStream().run {
                write(head.toByteArray())
                write(data, start, data.size - start)
                flush()
            }
        }
    }
}
