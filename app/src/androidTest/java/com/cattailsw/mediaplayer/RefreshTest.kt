package com.cattailsw.mediaplayer

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cattailsw.mediaplayer.ui.theme.CMediaPlayerTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RefreshTest {
    @get:Rule val ui = createComposeRule()

    @Test fun remoteControlsRespectReceiverStateAndDuration() {
        val state = mutableStateOf(CastPlayback("Test receiver", 15_000, 45_000, busy = false))
        var target = 0L
        var toggles = 0
        var stops = 0
        ui.setContent {
            CMediaPlayerTheme {
                RemoteControls(state.value, "Test video", "DLNA", { target = it }, { toggles++ }, { stops++ })
            }
        }
        ui.onNodeWithText("DLNA").assertExists()
        ui.onNodeWithContentDescription("Skip forward 10 seconds").performClick()
        ui.runOnIdle { assertEquals(25_000L, target) }
        ui.onNodeWithContentDescription("Skip back 10 seconds").performClick()
        ui.onNodeWithContentDescription("Play on TV").performClick()
        ui.runOnIdle {
            assertEquals(5_000L, target)
            assertEquals(1, toggles)
            state.value = state.value.copy(connected = false)
        }
        ui.onNodeWithContentDescription("Play on TV").assertIsNotEnabled()
        ui.onNodeWithContentDescription("Seek on TV").assertIsNotEnabled()
        ui.runOnIdle { state.value = state.value.copy(connected = true, duration = 0, playing = true) }
        ui.onNodeWithContentDescription("Seek on TV").assertDoesNotExist()
        ui.onNodeWithContentDescription("Skip back 10 seconds").assertIsNotEnabled()
        ui.onNodeWithContentDescription("Pause on TV").assertIsEnabled()
        ui.onNodeWithText("Stop casting").performScrollTo().performClick()
        ui.runOnIdle { assertEquals(1, stops) }
    }

    @Test fun mixedFolderSelectionKeepsSourceIndexWhenFiltered() {
        val entries = listOf(BrowserEntry("Music", true), BrowserEntry("Sample video", false),
            BrowserEntry("Clips", true), BrowserEntry("Sample audio", false))
        var opened = -1
        ui.setContent {
            CMediaPlayerTheme {
                MediaBrowser("Test library", "DLNA", entries, 0, false, null, false, null,
                    reload = {}, back = {}, hasMore = true, open = { opened = it })
            }
        }
        ui.onNodeWithText("Clips").performScrollTo().performClick()
        ui.runOnIdle { assertEquals(2, opened) }
        ui.onNode(hasSetTextAction()).performTextReplacement("absent")
        ui.onNodeWithText("No matches in the items loaded so far.").assertExists()
        ui.onNode(hasSetTextAction()).performTextReplacement("audio")
        ui.onNodeWithText("Sample video").assertDoesNotExist()
        ui.onNodeWithText("Sample audio").performClick()
        ui.runOnIdle { assertEquals(3, opened) }
    }
}
