package com.cattailsw.mediaplayer

import android.content.res.Configuration
import android.view.KeyEvent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SmbFormTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun manualLoginValidationGuestAndBack() {
        var scans = 0
        ui.runOnIdle {
            ViewModelProvider(ui.activity)[NetworkLibrary::class.java].discoverServers = {
                scans++
                emptyList()
            }
        }
        val tv = ui.activity.resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK ==
            Configuration.UI_MODE_TYPE_TELEVISION
        if (tv) {
            ui.waitForIdle()
            val keys = InstrumentationRegistry.getInstrumentation()
            ui.onNodeWithText("Network").assertIsFocused()
            keys.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            ui.waitForIdle()
            ui.onNodeWithText("Rescan").assertIsFocused()
            keys.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP)
            ui.waitForIdle()
            ui.onNodeWithText("Add folder").assertIsFocused()
            keys.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
        } else {
            ui.onNodeWithText("Network").performClick()
            ui.onNodeWithText("Add folder").performClick()
        }
        val fields = ui.onAllNodes(hasSetTextAction())
        fields.assertCountEquals(3)
        val connect = ui.onNodeWithText("Connect")
        connect.assertIsNotEnabled()
        fields[0].performTextReplacement("smb://user@nas/video")
        fields[1].performTextReplacement("viewer")
        connect.assertIsNotEnabled()
        fields[0].performTextReplacement("smb://nas/video")
        connect.assertIsEnabled()
        fields[1].performTextClearance()
        connect.assertIsNotEnabled()
        ui.onNode(isToggleable()).performClick()
        fields.assertCountEquals(1)
        connect.assertIsEnabled()
        ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() }
        ui.onNodeWithText("Network").assertIsDisplayed()
        ui.onNodeWithText("Add folder").assertIsDisplayed()
        ui.runOnIdle { check(scans == 1) { "Returning from SMB restarted discovery" } }
        ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() }
        ui.onNodeWithText("CMediaPlayer").assertIsDisplayed()
    }
}
