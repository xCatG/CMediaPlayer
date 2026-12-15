package com.cattailsw.mediaplayer

import android.content.res.Configuration
import android.net.Uri
import android.view.KeyEvent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.util.UnstableApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.Closeable
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(UnstableApi::class)
class DebugErrorsTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val vm get() = ViewModelProvider(ui.activity)[ExoHolderVM::class.java]
    private val library get() = ViewModelProvider(ui.activity)[NetworkLibrary::class.java]

    private fun key(code: Int) {
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(code)
        ui.waitForIdle()
    }

    private fun assertRedacted() {
        // Check both windows, including unmerged labels. Keep offending text out of failures.
        for (value in listOf(MARKER, HOST)) {
            val leak = hasText(value, substring = true, ignoreCase = true) or
                hasContentDescription(value, substring = true, ignoreCase = true)
            assertTrue("Error UI exposed private request or response data",
                ui.onAllNodes(leak, useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        }
    }

    @Test fun forbiddenStreamShowsRedactedDetailsAndBackClearsPlayback() {
        ForbiddenServer("clip.webm").use { server ->
            ui.runOnIdle {
                val item = Playback(Uri.parse(server.url), "Test clip", external = false, demo = false)
                vm.open(item, Picture())
            }
            ui.waitUntil(15_000) { ui.runOnUiThread { vm.problem != null } }
            // Media3 can retry a single failing load before reporting the terminal error.
            val attempts = server.requests
            assertTrue("Expected loopback GET with query", attempts > 0)
            ui.onNodeWithText("Unable to play this media").assertIsDisplayed()
            assertRedacted()
            ui.onNodeWithText("Error details").assertDoesNotExist()
            val tv = ui.activity.resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK ==
                Configuration.UI_MODE_TYPE_TELEVISION
            val details = ui.onNodeWithText("Details").assertIsDisplayed()
            val retry = ui.onNodeWithText("Try again")
            if (tv) {
                retry.assertIsFocused()
                key(KeyEvent.KEYCODE_DPAD_RIGHT)
                details.assertIsFocused()
                key(KeyEvent.KEYCODE_DPAD_CENTER)
            } else details.performClick()

            val inDialog = hasAnyAncestor(isDialog())
            val title = hasText("Error details") and inDialog
            ui.waitUntil(5_000) { ui.onAllNodes(title).fetchSemanticsNodes().isNotEmpty() }
            ui.onNode(title).assertIsDisplayed()
            assertRedacted()
            for (text in listOf("HTTP 403", "InvalidResponseCodeException")) {
                val detail = hasText(text, substring = true) and inDialog
                assertTrue("Missing $text in dialog", ui.onAllNodes(detail).fetchSemanticsNodes().isNotEmpty())
            }
            val close = ui.onNode(hasText("Close") and inDialog).assertIsDisplayed()
            if (tv) {
                close.assertIsFocused()
                key(KeyEvent.KEYCODE_BACK)
            } else close.performClick()
            ui.onNode(isDialog()).assertDoesNotExist()
            server.assertRequested(attempts)
            val failed = ui.runOnIdle { vm.player }
            if (tv) {
                details.assertIsFocused()
                key(KeyEvent.KEYCODE_DPAD_LEFT)
                retry.assertIsFocused()
                key(KeyEvent.KEYCODE_DPAD_CENTER)
            } else retry.performClick()
            ui.waitUntil(15_000) { ui.runOnUiThread { vm.player !== failed && vm.problem != null } }
            server.assertRequested(attempts * 2)
            ui.runOnIdle { assertEquals(1, vm.problemDetails.count { it.heading == "Playback" }) }
            assertRedacted()
            ui.onNodeWithText("Unable to play this media").assertIsDisplayed()
            ui.onNodeWithText("Back").assertIsDisplayed().performClick()
            ui.onNodeWithText("CMediaPlayer").assertIsDisplayed()
            ui.onNodeWithText("Unable to play this media").assertDoesNotExist()
            ui.onNodeWithText("Error details").assertDoesNotExist()
            ui.runOnIdle {
                assertTrue("Playback error retained", vm.problem == null)
                assertTrue("Media retained", vm.media == null)
                assertNull(vm.player)
                assertTrue(vm.problemDetails.isEmpty())
            }
        }
    }

    @Test fun forbiddenManualDescriptionShowsRedactedInlineStatusAndBackClearsBrowser() {
        ForbiddenServer("device.xml").use { server ->
            // Manual entry sends the XML request directly to the loopback fixture.
            ui.runOnIdle { library.discoverServers = { emptyList() } }
            ui.onNodeWithText("Network").performClick()
            ui.onNodeWithText("Add server").performClick()
            ui.onNode(hasSetTextAction()).performTextReplacement(server.url)
            ui.onNodeWithText("Connect").performClick()
            ui.waitUntil(8_000) { ui.runOnUiThread { !library.busy && library.error != null } }
            server.assertRequested()
            ui.onNodeWithText("Media servers").assertIsDisplayed()
            ui.onNode(isDialog()).assertDoesNotExist()
            assertRedacted()
            ui.onNodeWithText("DLNA description · HTTP 403", substring = true).assertIsDisplayed()
            ui.onNodeWithText("Back").assertIsDisplayed().performClick()
            ui.onNodeWithText("CMediaPlayer").assertIsDisplayed()
            ui.onNodeWithText("HTTP 403", substring = true).assertDoesNotExist()
            ui.runOnIdle {
                assertTrue("Browser error retained", library.error == null)
                assertNull(library.page)
                assertFalse(library.busy)
            }
        }
    }

    private class ForbiddenServer(file: String) : Closeable {
        private val listener = ServerSocket(0, 2, InetAddress.getByName(HOST))
        private val target = "/$MARKER/$file?token=$MARKER"
        val url = "http://$HOST:${listener.localPort}$target"
        @Volatile var requests = 0
            private set
        @Volatile private var active: Socket? = null

        private val worker = thread(name = "loopback-403", isDaemon = true) {
            while (!listener.isClosed) {
                try {
                    listener.accept().use { socket ->
                        active = socket
                        if (!listener.isClosed) respond(socket)
                    }
                } catch (_: IOException) {
                    // Closing the listener or cancelling a request interrupts socket I/O.
                } finally {
                    active = null
                }
            }
        }

        private fun respond(socket: Socket) {
            socket.soTimeout = 2_000
            val input = socket.getInputStream().bufferedReader(Charsets.US_ASCII)
            val request = input.readLine() ?: return
            if (!request.startsWith("GET $target HTTP/")) return
            while (true) {
                val header = input.readLine() ?: return
                if (header.isEmpty()) break
            }
            val body = "Body $MARKER"
            val response = "HTTP/1.1 403 $MARKER\r\nX-Private: $MARKER\r\n" +
                "Content-Type: text/plain\r\nContent-Length: ${body.length}\r\n" +
                "Cache-Control: no-store\r\nConnection: close\r\n\r\n$body"
            requests++
            socket.getOutputStream().write(response.toByteArray(Charsets.US_ASCII))
        }

        fun assertRequested(expected: Int = 1) = assertEquals("Loopback GET count", expected, requests)

        override fun close() {
            listener.close()
            active?.close()
            worker.join(3_000)
            assertFalse("Loopback worker did not stop", worker.isAlive)
        }
    }

    private companion object {
        const val HOST = "127.0.0.1"
        const val MARKER = "PrivateFixture73"
    }
}
