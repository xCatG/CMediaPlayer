package com.cattailsw.mediaplayer

import android.content.res.Configuration
import android.net.Uri
import android.view.KeyEvent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DataSourceException
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(UnstableApi::class)
class SmbFixtureTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val vm get() = ViewModelProvider(ui.activity)[ExoHolderVM::class.java]
    private val browser get() = ViewModelProvider(ui.activity)[SmbBrowser::class.java]
    private val address = "10.0.2.2:24455/Media"
    private val root = checkNotNull(SmbLocation.parse(address))
    private fun password() = ui.activity.cacheDir.resolve("test-input").readText().trim().also { check(it.length == 20) }

    @Test fun rejectedLoginAndInvalidation() {
        val wifi = checkNotNull(ui.activity.getSystemService(android.net.ConnectivityManager::class.java).activeNetwork)
        val secret = (password() + "x").toCharArray()
        val login = SmbAccess(wifi, root, "viewer", secret)
        login.use {
            try {
                SmbLink(login).use { it.list(root) }
                fail("Expected sign-in failure")
            } catch (failure: Exception) {
                val issue = smbFailure(failure)
                val detail = issue.detail.orEmpty()
                assertTrue(detail.contains("STATUS_LOGON_FAILURE") || detail.contains("STATUS_ACCESS_DENIED"))
                assertFalse(detail.contains("viewer") || detail.contains(password()))
                val safe = issue.message.orEmpty()
                assertFalse(safe.contains("viewer"))
                assertFalse(safe.contains(password()))
                assertTrue(safe.contains("Sign-in") || safe.contains("denied"))
            }
        }
        assertTrue(secret.all { it == '\u0000' })
        try {
            login.credentials()
            fail("Revoked login was reusable")
        } catch (expected: SmbFailure) {
            assertEquals("Disconnected", expected.message)
        }
    }

    @Test fun rangesAndReopen() {
        val bytes = ui.activity.resources.openRawResource(R.raw.night_train).use { it.readBytes() }
        SmbAccess(checkNotNull(ui.activity.getSystemService(android.net.ConnectivityManager::class.java).activeNetwork), root, "viewer", password().toCharArray()).use { login ->
            SmbLink(login).use { link ->
                val dialect = link.connect().treeConnect.negotiatedProtocol.dialect
                android.util.Log.i("SmbTest", "Negotiated $dialect")
                assertEquals(InstrumentationRegistry.getArguments().getString("smbDialect") == "3", dialect.isSmb3x)
            }
            val rows = SmbLink(login).use { it.list(root) }
            assertEquals(listOf(SmbEntry("Clips", true)), rows)
            val source = SmbDataSource(login, "Clips\\Night train.webm")
            val uri = Uri.parse("cmedia://smb/file")
            for (start in listOf(bytes.size - 30, 720, 0, bytes.size)) {
                val count = minOf(310001, bytes.size - start)
                val spec = DataSpec.Builder().setUri(uri).setPosition(start.toLong()).setLength(310001).build()
                try {
                    assertEquals(310001L, source.open(spec))
                    if (start == 720) Thread.sleep(16_000) // Idle beyond the old socket timeout.
                    val read = ByteArray(count + 5)
                    var offset = 0
                    while (offset < count) {
                        val n = source.read(read, offset + 3, minOf(count - offset, 8109))
                        check(n > 0)
                        offset += n
                    }
                    assertArrayEquals(bytes.copyOfRange(start, start + count), read.copyOfRange(3, count + 3))
                    assertEquals(0, source.read(read, 0, 0))
                    assertEquals(-1, source.read(read, 0, 1))
                } finally {
                    source.close()
                    source.close()
                    assertNull(source.uri)
                }
            }
            try {
                source.open(DataSpec.Builder().setUri(uri).setPosition(3_200_000_000L).build())
                fail("Expected position error")
            } catch (expected: DataSourceException) {
                assertTrue(DataSourceException.isCausedByPositionOutOfRange(expected))
            } finally { source.close() }
        }
    }

    @Test fun playSeekAndReturn() {
        val tv = ui.activity.resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK ==
            Configuration.UI_MODE_TYPE_TELEVISION
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        fun key(code: Int) { instrumentation.sendKeyDownUpSync(code); ui.waitForIdle() }
        fun open(title: String) {
            ui.waitUntil(15000) {
                ui.runOnUiThread {
                    check(browser.error == null) { browser.error.orEmpty() }
                    !browser.busy
                } && ui.onAllNodesWithText(title).fetchSemanticsNodes().isNotEmpty()
            }
            val row = ui.onNodeWithText(title)
            if (tv) {
                ui.waitForIdle()
                row.assertIsFocused()
                key(KeyEvent.KEYCODE_DPAD_CENTER)
            } else row.performClick()
        }
        ui.runOnIdle { ViewModelProvider(ui.activity)[NetworkLibrary::class.java].discoverServers = { emptyList() } }
        open("Network")
        if (tv) {
            ui.onNodeWithText("Rescan").assertIsFocused()
            key(KeyEvent.KEYCODE_DPAD_UP)
        }
        open("Add folder")
        val fields = ui.onAllNodes(hasSetTextAction())
        fields[0].performTextReplacement(address)
        fields[1].performTextReplacement("viewer")
        fields[2].performTextReplacement(password())
        val connect = ui.onNodeWithText("Connect").assertIsEnabled()
        val visibleBeforeScroll = connect.isDisplayed()
        android.util.Log.i("SmbTest", "Connect visible before scroll = $visibleBeforeScroll")
        connect.performScrollTo().assertIsDisplayed().performClick()
        ui.runOnIdle { check(browser.busy || browser.page != null || browser.error != null) { "Connect did not fire" } }
        open("Clips")
        open("Night train.webm")
        fun awaitPlaying() = ui.waitUntil(15000) {
            ui.runOnUiThread {
                check(vm.problem == null) { vm.problem.orEmpty() }
                vm.player?.isPlaying == true && vm.player!!.currentPosition > 200 && vm.raster.width > 0 && !vm.directOnly
            }
        }
        awaitPlaying()
        val byteCount = ui.activity.resources.openRawResource(R.raw.night_train).use { it.readBytes().size.toLong() }
        ui.runOnIdle {
            val info = vm.probe!!.snapshot(vm.player!!).first().rows.toMap()
            assertEquals("SMB", info["Source"])
            assertEquals(MediaInfoText.bytes(byteCount), info["File size"])
            vm.player!!.seekTo(8000L)
        }
        awaitPlaying()
        ui.runOnIdle {
            assertTrue(vm.player!!.currentPosition >= 7900L)
            vm.player!!.seekTo(1000L)
        }
        awaitPlaying()
        ui.runOnIdle { assertTrue(vm.player!!.currentPosition < 7000L) }
        ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() }
        ui.onNodeWithText("Night train.webm").assertIsDisplayed()
        if (tv) ui.onNodeWithText("Night train.webm").assertIsFocused()
        ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() }
        ui.onNodeWithText("Clips").assertIsDisplayed()
        ui.onNodeWithText("Disconnect").performClick()
        ui.onNodeWithText("Add folder").assertIsDisplayed()
        ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() }
        ui.onNodeWithText("CMediaPlayer").assertIsDisplayed()
    }
}
