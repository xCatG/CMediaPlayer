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
            // Skip LAN multicast. The real device XML, SOAP, DIDL, media and decoder paths run.
            ui.runOnIdle { library.search(server.base + "/device.xml") }
            openRow("Test library")
            openRow("Recordings")
            openRow("Local clip")
            playing()
            assertTrue(server.requests.containsAll(listOf("0", "movies", "/night.webm")))
            ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() }
            ui.onNodeWithText("Local clip").assertIsDisplayed()
            if (tv) ui.onNodeWithText("Local clip").assertIsFocused()
            ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() }
            ui.onNodeWithText("Recordings").assertIsDisplayed()
            ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() }
            ui.onNodeWithText("Test library").assertIsDisplayed()
            ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() }
            ui.onNodeWithText("CMediaPlayer").assertIsDisplayed()
        }
    }

    @Test fun openUrlRejectsInvalidAddressThenPlaysVideo() {
        server().use { server ->
            ui.onNodeWithText("Open URL").performClick()
            val field = ui.onNode(hasSetTextAction())
            field.performTextReplacement("file:///sdcard/no")
            ui.onNodeWithText("Play").assertIsNotEnabled()
            field.performTextReplacement(server.base + "/night.webm")
            ui.onNodeWithText("Play").assertIsEnabled().performClick()
            playing()
            assertEquals(listOf("/night.webm"), server.requests.distinct())
        }
    }

    private class Fixture(private val clip: ByteArray) : Closeable {
        private val socket = ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))
        val base = "http://127.0.0.1:${socket.localPort}"
        val requests = CopyOnWriteArrayList<String>()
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

        override fun close() {
            socket.close()
            worker.join(3_000)
            assertFalse(worker.isAlive)
        }

        private fun respond(connection: Socket) {
            connection.soTimeout = 2000
            val input = connection.getInputStream().bufferedReader(Charsets.US_ASCII)
            val path = input.readLine()?.split(' ')?.getOrNull(1) ?: return
            val headers = generateSequence { input.readLine() }.takeWhile { it.isNotEmpty() }
                .associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }
            val length = headers["content-length"]?.toInt() ?: 0
            val body = buildString { repeat(length) { append(input.read().toChar()) } }
            val data = when (path) {
                "/device.xml" -> """<root><device><deviceType>urn:schemas-upnp-org:device:MediaServer:1</deviceType>
                    <friendlyName>Test library</friendlyName><serviceList><service><serviceType>$service</serviceType>
                    <controlURL>/control</controlURL></service></serviceList></device></root>""".toByteArray()
                "/control" -> {
                    check(headers["soapaction"] == "\"$service#Browse\"")
                    val id = body.substringAfter("<ObjectID>").substringBefore("</ObjectID>")
                    requests.add(id)
                    val row = when (id) {
                        "0" -> """<container id="movies"><dc:title>Recordings</dc:title></container>"""
                        "movies" -> """<item id="v"><dc:title>Local clip</dc:title>
                            <res protocolInfo="http-get:*:video/webm:*">$base/night.webm</res></item>"""
                        else -> error("Unknown container")
                    }
                    val result = """<DIDL-Lite xmlns:dc="http://purl.org/dc/elements/1.1/">$row</DIDL-Lite>"""
                        .replace("<", "&lt;").replace(">", "&gt;")
                    """<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body>
                        <u:BrowseResponse xmlns:u="$service"><Result>$result</Result><NumberReturned>1</NumberReturned>
                        <TotalMatches>1</TotalMatches></u:BrowseResponse></s:Body></s:Envelope>""".toByteArray()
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
                append("Content-Type: $type\r\nContent-Length: ${data.size - start}\r\n")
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
