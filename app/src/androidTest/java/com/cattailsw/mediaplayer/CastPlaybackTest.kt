package com.cattailsw.mediaplayer

import android.media.session.MediaController
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.util.UnstableApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(UnstableApi::class)
class CastPlaybackTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val vm get() = ViewModelProvider(ui.activity)[ExoHolderVM::class.java]

    @Test fun nativeSessionControlsTheActualCrtPlayerAndLocalSourcesStayLocal() {
        ui.onNodeWithText("Night train").performClick()
        ui.waitUntil(15_000) {
            ui.runOnUiThread { vm.playing && vm.raster.width > 0 && !vm.directOnly }
        }
        ui.onNodeWithContentDescription("Cast").assertDoesNotExist()
        val session = ui.runOnIdle { castMediaSession(ui.activity, vm.player!!) }
        try {
            val controller = MediaController(ui.activity, session.platformToken).transportControls
            controller.pause()
            ui.waitUntil(5_000) { ui.runOnUiThread { !vm.player!!.playWhenReady } }
            controller.seekTo(2000)
            ui.waitUntil(5_000) { ui.runOnUiThread { vm.player!!.currentPosition == 2000L } }
            controller.play()
            ui.waitUntil(5_000) { ui.runOnUiThread { vm.playing && vm.player!!.currentPosition > 2000L } }
            ui.runOnIdle {
                vm.background()
                vm.pauseForCast()
                vm.foreground()
                assertFalse(vm.player!!.playWhenReady)
                assertFalse(vm.shouldPlay)
            }
        } finally {
            ui.runOnIdle { session.release() }
        }
    }

    @Test fun castOnlyOnSenderForWebStreamsWithoutStartingDiscovery() {
        val tv = ui.activity.tvDevice
        ui.runOnIdle {
            val uri = Uri.parse("https://media.invalid/video.mp4")
            // Eligibility alone must not resolve this URL or start discovery.
            val item = Playback(uri, "Synthetic", false, false)
            assertTrue(castEligible(item, false))
            assertFalse(castEligible(item, true))
            assertFalse(castEligible(item.copy(uri = Uri.parse("content://media/external/1")), tv))
            assertFalse(castEligible(item.copy(uri = Uri.parse("cmedia://smb/file")), tv))
            assertNull(vm.cast.context)
        }
    }
}
