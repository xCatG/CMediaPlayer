package com.cattailsw.mediaplayer

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.PixelCopy
import android.view.SurfaceView
import androidx.compose.ui.test.*
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(UnstableApi::class)
class PlaybackTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private val vm get() = ViewModelProvider(ui.activity)[ExoHolderVM::class.java]
    private val settings get() = ViewModelProvider(ui.activity)[MainViewModel::class.java]

    private fun ready() {
        ui.waitUntil(15_000) {
            ui.runOnUiThread {
                check(vm.problem == null && !vm.directOnly) { "Playback failed or bypassed: ${vm.problem}" }
                vm.player?.playbackState == Player.STATE_READY && vm.player!!.videoFormat != null && vm.raster.width > 0
            }
        }
    }

    // Read the video layer itself. A Compose screenshot can miss a SurfaceView entirely.
    private fun pixels(): IntArray? {
        val surface = ui.runOnUiThread {
            ui.activity.findViewById<PlayerView>(R.id.video_view).videoSurfaceView as SurfaceView
        }
        if (!surface.holder.surface.isValid) return null
        val bitmap = Bitmap.createBitmap(320, 240, Bitmap.Config.ARGB_8888)
        val done = CountDownLatch(1)
        var result = -1
        PixelCopy.request(surface, bitmap, { result = it; done.countDown() }, Handler(Looper.getMainLooper()))
        assertTrue(done.await(4, TimeUnit.SECONDS))
        if (result != PixelCopy.SUCCESS) return null
        val pixels = IntArray(320 * 240)
        bitmap.getPixels(pixels, 0, 320, 0, 0, 320, 240)
        bitmap.recycle()
        return pixels.takeIf { data -> data.count { it and 255 > 30 } > data.size / 4 }
    }

    private fun sample(accept: (IntArray) -> Boolean = { true }): IntArray {
        var frame: IntArray? = null
        ui.waitUntil(8_000) {
            frame = pixels()
            frame?.let(accept) == true
        }
        return requireNotNull(frame)
    }

    private fun difference(a: IntArray, b: IntArray) =
        a.indices.sumOf { abs((a[it] and 255) - (b[it] and 255)) }.toDouble() / a.size

    @Test fun switchAllModesOnTheSamePausedFrame() {
        val before = ui.runOnIdle { settings.picture.also { settings.change(Picture(shape = FrameShape.CLASSIC)) } }
        try {
            ui.onNodeWithText("Picture mode").performClick()
            ready()
            ui.onNodeWithText("4:3").assertIsSelected()
            // STATE_READY can precede the first buffer on the new SurfaceView. Wait for the
            // post-seek frame, otherwise the baseline can include the old letterbox bars.
            val rendered = CountDownLatch(1)
            val listener = object : Player.Listener {
                override fun onRenderedFirstFrame() { rendered.countDown() }
            }
            ui.runOnIdle {
                vm.player!!.run { pause(); addListener(listener); seekTo(5_000) }
            }
            assertTrue(rendered.await(8, TimeUnit.SECONDS))
            ui.runOnIdle { vm.player!!.removeListener(listener) }
            ready()
            val original = sample { pixels -> pixels.take(3200).count { it and 255 > 10 } > 2600 }
            var previous = original
            for (mode in CrtMode.entries.drop(1)) {
                ui.onNodeWithText(mode.title).performScrollTo().performClick()
                ready()
                val changed = sample { difference(previous, it) > .5 && difference(original, it) > .5 }
                ui.runOnIdle {
                    assertEquals(mode, settings.picture.mode)
                    assertFalse(vm.directOnly)
                    assertFalse(vm.player!!.playWhenReady)
                    assertEquals(5_000L, vm.player!!.currentPosition)
                }
                Log.i("CrtTest", "${mode.name} blue MAE vs original = ${difference(original, changed)}")
                previous = changed
            }
            ui.onNodeWithContentDescription("Strength").performScrollTo()
                .performSemanticsAction(SemanticsActions.SetProgress) { it(0f) }
            ready()
            sample { difference(original, it) < .5 }
            ui.runOnIdle { assertEquals(0, settings.picture.strength) }
            ui.onNodeWithContentDescription("Strength")
                .performSemanticsAction(SemanticsActions.SetProgress) { it(100f) }
            ready()
            sample { difference(original, it) > .5 }
            ui.onNodeWithText("Original", substring = false).performScrollTo().performClick()
            ready()
            val restored = sample { difference(original, it) < .5 }
            Log.i("CrtTest", "Original restored MAE = ${difference(original, restored)}")
            ui.onNodeWithText("Done").performClick()
            ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() }
            ui.onNodeWithText("Open media").assertIsDisplayed()
            ui.runOnIdle { assertNull(vm.player) }
        } finally {
            ui.runOnUiThread { settings.change(before) }
        }
    }

    @Test fun rapidModeChangesAndBackgroundRespectPlaybackIntent() {
        ui.onNodeWithText("Night train").performClick()
        ready()
        val player = ui.runOnIdle {
            repeat(4) { CrtMode.entries.forEach { mode -> vm.applyPicture(Picture(mode)) } }
            vm.player!!
        }
        val start = ui.runOnIdle { player.currentPosition }
        ui.waitUntil(10_000) {
            ui.runOnUiThread { player.isPlaying && player.currentPosition > start + 400 }
        }
        sample()
        ui.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        ui.runOnUiThread {
            assertFalse(player.playWhenReady)
            assertTrue(vm.shouldPlay)
        }
        ui.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        ready()
        ui.runOnIdle {
            assertSame(player, vm.player)
            assertTrue(player.playWhenReady)
            player.pause()
        }
        ui.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        ui.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        ui.runOnIdle { assertFalse(player.playWhenReady) }
    }

    @Test fun movingVideoSurvivesRecreationAndBackClosesPictureFirst() {
        val before = ui.runOnIdle {
            settings.picture.also { settings.change(Picture(CrtMode.AFTERGLOW, shape = FrameShape.WIDE)) }
        }
        try {
            ui.onNodeWithText("Picture mode").performClick()
            ready()
            val player = ui.runOnIdle { vm.player!! }
            ui.waitUntil(10_000) { ui.runOnUiThread { player.isPlaying && player.currentPosition > 500 } }
            sample()
            ui.activityRule.scenario.recreate()
            ready()
            ui.onNodeWithText("16:9").assertIsSelected()
            ui.runOnIdle {
                assertSame(player, vm.player)
                assertTrue(player.playWhenReady)
                ui.activity.onBackPressedDispatcher.onBackPressed()
            }
            ui.onNodeWithText("Done").assertDoesNotExist()
            ui.runOnIdle { assertSame(player, vm.player) }
            sample()
        } finally {
            ui.runOnUiThread { settings.change(before) }
        }
    }
}
