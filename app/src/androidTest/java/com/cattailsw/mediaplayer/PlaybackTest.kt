package com.cattailsw.mediaplayer

import android.content.res.Configuration
import android.net.Uri
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.test.platform.app.InstrumentationRegistry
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
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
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

    private val view get() = ui.activity.findViewById<GesturePlayerView>(R.id.video_view)

    private fun key(code: Int) {
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(code)
        ui.waitForIdle()
    }

    @Test fun tvQuickCrtKeepsFocusAcrossTheIdleTimeoutAndRouteChanges() {
        if (!ui.activity.tvDevice) return
        val before = ui.runOnIdle {
            (settings.picture to settings.lastCrt).also { settings.change(Picture(CrtMode.ORIGINAL)) }
        }
        try {
            ui.onNodeWithText("Night train").performClick()
            ready()
            ui.runOnIdle { view.hideController() }
            ui.waitUntil(5_000) { ui.runOnUiThread { !view.isControllerFullyVisible } }
            key(KeyEvent.KEYCODE_DPAD_UP)
            repeat(2) { key(KeyEvent.KEYCODE_DPAD_LEFT) }
            ui.onNodeWithText("CRT off").assertIsFocused()
            // Wait past the native controller's 3 s timeout while video is still playing.
            SystemClock.sleep(3_400)
            ui.onNodeWithText("CRT off").assertIsFocused()
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            ready()
            ui.runOnIdle {
                assertTrue(settings.picture.filtered)
                assertTrue(vm.player!!.playWhenReady)
                vm.player!!.pause()
            }
            ui.onNodeWithText("CRT on ·", substring = true).assertIsFocused()
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            ready()
            ui.runOnIdle {
                assertFalse(settings.picture.filtered)
                assertFalse(vm.player!!.playWhenReady)
            }
            ui.onNodeWithText("CRT off").assertIsFocused()
            key(KeyEvent.KEYCODE_BACK)
            ui.onNodeWithText("Network").assertIsFocused()
        } finally {
            ui.runOnUiThread { restorePicture(before) }
        }
    }

    @Test fun mediaInfoPreservesPauseAndRemoteFocus() {
        val tv = ui.activity.resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK ==
            Configuration.UI_MODE_TYPE_TELEVISION
        ui.onNodeWithText("Night train").performClick()
        ready()
        // A pause is acknowledged asynchronously. Seek to a fixed position, wait for
        // READY and check the exact position on both sides of the dialog.
        ui.runOnIdle {
            vm.player!!.pause()
            vm.player!!.seekTo(900)
            view.showController()
        }
        ready()
        val before = ui.runOnIdle { vm.player!!.currentPosition.also { assertEquals(900L, it) } }
        val button = ui.onNodeWithContentDescription("Media info")
        if (tv) {
            ui.runOnIdle { view.hideController() }
            ui.waitUntil(5_000) { ui.runOnUiThread { !view.isControllerFullyVisible } }
            key(KeyEvent.KEYCODE_DPAD_UP)
            key(KeyEvent.KEYCODE_DPAD_LEFT)
            button.assertIsFocused()
            key(KeyEvent.KEYCODE_DPAD_CENTER)
        } else button.performClick()
        ui.onNodeWithText("Built-in demo").assertIsDisplayed()
        ui.onNodeWithText("0:12").assertExists()
        ui.onNodeWithText("VP9").assertExists()
        ui.onNodeWithText("480 × 360").assertExists()
        ui.onNodeWithText("Avg. total bitrate").assertExists()
        ui.onNodeWithText("Audio").assertDoesNotExist()
        if (tv) {
            ui.onNodeWithText("Close").assertIsFocused()
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            key(KeyEvent.KEYCODE_BACK)
            button.assertIsFocused()
        } else ui.onNodeWithText("Close").performClick()
        ui.onNodeWithText("Media info").assertDoesNotExist()
        ui.runOnIdle {
            assertEquals(before, vm.player!!.currentPosition)
            assertFalse(vm.player!!.playWhenReady)
        }
    }

    @Test fun mpeg2ShowsAnExplanationOnlyWhenThePictureIsMissing() {
        val bytes = InstrumentationRegistry.getInstrumentation().context.assets
            .open("mpeg2-aac.ts").use { it.readBytes() }
        val item = Playback(Uri.parse("asset:///mpeg2-aac.ts"), "Codec test", false, false,
            source = DataSource.Factory { ByteArrayDataSource(bytes) })
        ui.runOnIdle { vm.open(item, Picture()) }
        fun waitForPlayback(ms: Long) {
            ui.waitUntil(35_000) { ui.runOnUiThread {
                check(vm.problem == null) { vm.problem.orEmpty() }
                vm.player!!.isPlaying && vm.player!!.currentPosition > ms
            } }
        }
        waitForPlayback(500)
        val hasVideo = ui.runOnIdle {
            val tracks = vm.player!!.currentTracks
            assertTrue(tracks.isTypeSelected(C.TRACK_TYPE_AUDIO))
            assertTrue(tracks.groups.any { it.getTrackFormat(0).sampleMimeType == "video/mpeg2" })
            tracks.isTypeSelected(C.TRACK_TYPE_VIDEO)
        }
        val explanation = "This device has no compatible decoder for MPEG-2 video."
        val benchmarkDirect = hasVideo && ui.activity.tvDevice
        if (benchmarkDirect) ui.runOnIdle {
            assertEquals(VideoRoute.DIRECT, vm.videoRoute)
            vm.startBenchmark()
            assertTrue(vm.benchmark.running)
        }
        fun checkBanner() {
            if (hasVideo) ui.onNodeWithText(explanation).assertDoesNotExist()
            else {
                ui.onNodeWithText("Audio only").assertIsDisplayed()
                ui.onNodeWithText(explanation).assertIsDisplayed()
            }
        }
        checkBanner()
        waitForPlayback(20_000)
        checkBanner()
        ui.runOnIdle {
            val player = vm.player!!
            assertTrue(player.audioDecoderCounters!!.apply { ensureUpdated() }.renderedOutputBufferCount > 0)
            val frames = player.videoDecoderCounters?.apply { ensureUpdated() }?.renderedOutputBufferCount ?: 0
            assertEquals(hasVideo, frames > 0)
            if (benchmarkDirect) {
                val summary = requireNotNull(vm.benchmark.latest).rows.toMap()
                assertEquals("Direct", summary["Picture"])
                assertEquals("Local file", summary["Test source"])
                assertEquals("MPEG-2", summary["Video codec"])
                assertNotNull(summary["Video decoder"])
                assertTrue(summary.getValue("Throughput").endsWith(" decoder fps"))
                assertFalse(summary.containsKey("GL median / p95"))
                assertFalse(summary.containsKey("Processing"))
                assertNotNull(summary["Viewport"])
                assertTrue(summary.getValue("Of those, input drops").toInt() >= 0)
                assertTrue(summary.getValue("Skips to keyframe").toInt() >= 0)
            }
            val details = vm.probe!!.snapshot(player).flatMap { it.rows }
            assertEquals(!hasVideo, details.contains("Audio only" to explanation))
            Log.i("CrtTest", "MPEG-2 position=${player.currentPosition} ms, frames=$frames, audio only=${!hasVideo}")
        }
        if (ui.activity.tvDevice) {
            val audio = ui.runOnIdle {
                vm.player!!.apply {
                    trackSelectionParameters = trackSelectionParameters.buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true).build()
                }
            }
            ui.waitUntil(5_000) { ui.runOnUiThread {
                audio.isPlaying && !audio.currentTracks.isTypeSelected(C.TRACK_TYPE_VIDEO)
            } }
            ui.runOnIdle {
                vm.applyPicture(Picture(CrtMode.FD))
                assertSame(audio, vm.player)
                assertNull(vm.pendingRoute)
            }
        }
        ui.runOnIdle {
            vm.close()
        }
        ui.onNodeWithText(explanation).assertDoesNotExist()
    }

    @Test fun unseekableTvStreamNeedsAnExplicitRestartToChangeRoute() {
        if (!ui.activity.tvDevice) return
        val bytes = InstrumentationRegistry.getInstrumentation().context.assets
            .open("mpeg2-aac.ts").use { it.readBytes() }
        val item = Playback(Uri.parse("asset:///mpeg2-aac.ts"), "Non-seekable", false, false,
            source = DataSource.Factory {
                val data = ByteArrayDataSource(bytes)
                object : DataSource by data {
                    override fun open(dataSpec: DataSpec): Long {
                        data.open(dataSpec)
                        return C.LENGTH_UNSET.toLong()
                    }
                }
            })
        ui.runOnIdle { vm.open(item, Picture()) }
        ui.waitUntil(15_000) { ui.runOnUiThread { vm.playing && vm.player!!.currentPosition > 500 } }
        ui.runOnIdle {
            val direct = vm.player!!
            assertFalse(direct.isCurrentMediaItemSeekable)
            if (!direct.currentTracks.isTypeSelected(C.TRACK_TYPE_VIDEO)) {
                vm.applyPicture(Picture(CrtMode.FD))
                assertSame(direct, vm.player)
                assertNull(vm.pendingRoute)
                vm.close()
                return@runOnIdle
            }
            vm.applyPicture(Picture(CrtMode.FD))
            assertEquals(VideoRoute.EFFECTS, vm.pendingRoute)
            assertSame(direct, vm.player)
            vm.applyPicture(Picture())
            assertNull(vm.pendingRoute)
            vm.restartForPicture()
            assertSame(direct, vm.player)
            vm.applyPicture(Picture(CrtMode.LIVING_ROOM))
            assertTrue(direct.currentPosition >= 500)
            vm.restartForPicture()
            assertNotSame(direct, vm.player)
            assertNull(vm.pendingRoute)
            assertEquals(VideoRoute.EFFECTS, vm.videoRoute)
        }
        if (ui.runOnIdle { vm.player == null }) return
        ui.waitUntil(15_000) { ui.runOnUiThread { vm.playing && vm.player!!.currentPosition > 500 } }
        ui.runOnIdle {
            val filtered = vm.player
            vm.applyPicture(Picture())
            assertSame(filtered, vm.player)
            assertEquals(VideoRoute.DIRECT, vm.pendingRoute)
            assertEquals(VideoRoute.EFFECTS, vm.videoRoute)
            vm.close()
        }
    }

    @Test fun playbackControls() {
        val television = ui.activity.resources.configuration.uiMode and
            Configuration.UI_MODE_TYPE_MASK == Configuration.UI_MODE_TYPE_TELEVISION
        if (television) {
            ui.onNodeWithText("Network").assertIsFocused()
            key(KeyEvent.KEYCODE_DPAD_LEFT)
            ui.onNodeWithText("Night train").assertIsFocused()
            key(KeyEvent.KEYCODE_DPAD_CENTER)
        } else ui.onNodeWithText("Night train").performClick()
        ready()
        val player = ui.runOnIdle {
            vm.player!!.apply {
                pause()
                seekTo(900)
            }
        }
        ready()
        if (television) {
            ui.runOnIdle { view.hideController() }
            ui.waitUntil(5_000) { ui.runOnUiThread { !view.isControllerFullyVisible } }
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            // Wait through the buffering cycle. A paused seek must not reopen the
            // native controls and turn the second skip into a focus move.
            ready()
            ui.runOnIdle {
                assertEquals(10_900L, player.currentPosition)
                assertFalse(view.isControllerFullyVisible)
            }
            key(KeyEvent.KEYCODE_DPAD_LEFT)
            ready()
            ui.runOnIdle {
                assertEquals(900L, player.currentPosition)
                assertFalse(view.isControllerFullyVisible)
            }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            ui.waitUntil(5_000) { ui.runOnUiThread { player.isPlaying } }
            key(KeyEvent.KEYCODE_MEDIA_PAUSE)
            ui.runOnIdle { assertFalse(player.playWhenReady); view.hideController() }
            ui.waitUntil(5_000) { ui.runOnUiThread { !view.isControllerFullyVisible } }
            key(KeyEvent.KEYCODE_DPAD_UP)
            ui.onNodeWithContentDescription("Playback speed").assertIsFocused()
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            // The activity toolbar and dialog each retain their own window focus.
            ui.onNode(hasText("1×") and hasAnyAncestor(isDialog()))
                .assertIsDisplayed().assertIsSelected().assertIsFocused()
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            key(KeyEvent.KEYCODE_DPAD_CENTER)
        } else {
            ui.onNodeWithContentDescription("Playback speed").performClick()
            ui.onNodeWithText("1.25×").performClick()
        }
        ui.runOnIdle {
            assertEquals(1.25f, player.playbackParameters.speed, .001f)
            assertFalse(player.playWhenReady)
        }
        if (television) {
            ui.runOnIdle { view.hideController() }
            ui.waitUntil(5_000) { ui.runOnUiThread { !view.isControllerFullyVisible } }
            key(KeyEvent.KEYCODE_DPAD_UP)
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            ui.onNodeWithText("Picture").assertIsFocused()
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            ui.onNodeWithText("Done").assertIsFocused()
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            ui.onNodeWithText("Done").assertIsNotFocused()
            key(KeyEvent.KEYCODE_BACK)
            ui.onNodeWithText("Done").assertDoesNotExist()
        } else {
            ui.runOnIdle { view.hideController() }
            ui.waitUntil(5_000) { ui.runOnUiThread { !view.isControllerFullyVisible } }
            gestures()
        }
    }

    // Send full pointer sequences through the view hierarchy, including child interception.
    private fun gestures() {
        ui.runOnIdle {
            val v = view
            val player = vm.player!!
            val time = SystemClock.uptimeMillis()
            fun send(action: Int, vararg xs: Float) {
                val props = Array(xs.size) { i ->
                    MotionEvent.PointerProperties().apply { id = i; toolType = MotionEvent.TOOL_TYPE_FINGER }
                }
                val coords = Array(xs.size) { i ->
                    MotionEvent.PointerCoords().apply { x = xs[i] * v.width; y = .4f * v.height; pressure = 1f }
                }
                val event = MotionEvent.obtain(time, SystemClock.uptimeMillis(), action, xs.size, props, coords,
                    0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
                try { assertTrue(v.dispatchTouchEvent(event)) } finally { event.recycle() }
            }
            fun twice(x: Float) = repeat(2) {
                send(MotionEvent.ACTION_DOWN, x)
                send(MotionEvent.ACTION_UP, x)
            }
            twice(.82f)
            assertEquals(10_900L, player.currentPosition)
            twice(.18f)
            assertEquals(900L, player.currentPosition)
            send(MotionEvent.ACTION_DOWN, .2f)
            send(MotionEvent.ACTION_MOVE, .6f)
            assertEquals(900L, player.currentPosition)
            send(MotionEvent.ACTION_UP, .6f)
            val target = player.currentPosition
            assertTrue(target in 5500..5900)
            send(MotionEvent.ACTION_DOWN, .4f)
            send(MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), .4f, .6f)
            send(MotionEvent.ACTION_MOVE, .3f, .7f)
            send(MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), .3f, .7f)
            send(MotionEvent.ACTION_UP, .3f)
            val surface = v.videoSurfaceView!!
            assertEquals(2f, surface.scaleX, .01f)
            assertEquals(1f, v.scaleX, .01f)
            send(MotionEvent.ACTION_DOWN, .4f)
            send(MotionEvent.ACTION_MOVE, .62f)
            send(MotionEvent.ACTION_UP, .62f)
            assertTrue(surface.translationX > 0)
            assertEquals(target, player.currentPosition)
            v.showController()
        }
        ui.onNodeWithContentDescription("Reset zoom").performClick()
        ui.runOnIdle {
            val surface = view.videoSurfaceView!!
            assertEquals(1f, surface.scaleX, .001f)
            assertEquals(0f, surface.translationX, .001f)
        }
    }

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

    private fun restorePicture(before: Pair<Picture, CrtMode>) {
        if (ui.activity.tvDevice && !before.first.filtered) settings.change(Picture(before.second))
        settings.change(before.first)
    }

    @Test fun benchmarkTracksPlaybackAcrossDemoLoopAndCancelsOnPause() {
        val before = ui.runOnIdle {
            (settings.picture to settings.lastCrt).also { settings.change(Picture(CrtMode.FD)) }
        }
        val tv = ui.activity.tvDevice
        try {
            ui.onNodeWithText("Night train").performClick()
            ready()
            ui.waitUntil(6_000) { ui.runOnUiThread { vm.playing && vm.player!!.currentPosition >= 350 } }
            val original = ui.runOnIdle { vm.player!! }
            fun info() {
                ui.runOnIdle { view.showController() }
                ui.onNodeWithContentDescription("Media info").performClick()
            }
            info()
            if (tv) {
                // Wait until the dialog has taken focus before injecting a key into its window.
                ui.onNodeWithText("Close").assertIsFocused()
                key(KeyEvent.KEYCODE_DPAD_LEFT)
                ui.onNodeWithText("Benchmark").assertIsFocused()
                key(KeyEvent.KEYCODE_DPAD_CENTER)
            } else ui.onNodeWithText("Benchmark").performClick()
            ui.onNodeWithText("Media info").assertDoesNotExist()
            ui.runOnIdle {
                assertTrue(vm.benchmark.running)
                vm.startBenchmark() // duplicate start must be inert
            }
            ui.waitUntil(25_000) { ui.runOnUiThread { !vm.benchmark.running } }
            val summary = ui.runOnIdle {
                assertSame(original, vm.player)
                assertTrue(original.playWhenReady)
                assertFalse(vm.directOnly)
                requireNotNull(vm.benchmark.latest).rows.toMap()
            }
            assertEquals(if (tv) "FD Trinitron + bloom" else "FD Trinitron", summary["Picture"])
            assertEquals("1440 × 1080", summary["Processing"])
            assertTrue(summary.getValue("Throughput").substringBefore(" ").toDouble() > 0)
            assertNotNull(summary["GL median / p95"])
            assertNotNull(summary["Decoder drops"])
            val log = ui.activity.getSharedPreferences("playback_benchmarks", 0).getString("runs", null)!!
            val runs = org.json.JSONArray(log)
            assertTrue(runs.length() in 1..20)
            val last = runs.getJSONObject(runs.length() - 1)
            assertTrue(last.getLong("elapsedMs") >= 15_000)
            assertTrue(last.getInt("glFrames") > 0)
            assertEquals(summary["Video codec"], last.getString("videoCodec"))
            assertTrue(last.getInt("droppedInputBuffers") in 0..last.getInt("decoderDrops"))
            assertTrue(last.getInt("keyframeSkips") >= 0)
            assertEquals("Built-in demo", last.getString("source"))
            assertFalse(log.contains("Night train") || log.contains("android.resource") || log.contains("://"))
            info()
            ui.onNodeWithText("Last benchmark").assertExists()
            ui.onNodeWithText("Benchmark").performClick()
            ui.runOnIdle {
                assertTrue(vm.benchmark.running)
            }
            ui.waitUntil(6_000) {
                ui.runOnUiThread { vm.benchmark.message?.endsWith(" s") == true }
            }
            ui.runOnIdle {
                original.pause()
            }
            ui.waitUntil(3_000) { ui.runOnUiThread { !vm.benchmark.running } }
            ui.runOnIdle {
                assertFalse(original.playWhenReady)
                assertEquals(log, ui.activity.getSharedPreferences("playback_benchmarks", 0).getString("runs", null))
            }
        } finally {
            ui.runOnUiThread { restorePicture(before) }
        }
    }

    @Test fun switchAllModesOnTheSamePausedFrame() {
        val before = ui.runOnIdle { (settings.picture to settings.lastCrt).also { settings.change(Picture(shape = FrameShape.CLASSIC)) } }
        try {
            ui.onNodeWithText("Picture mode").performClick()
            ready()
            ui.runOnIdle {
                assertEquals(if (ui.activity.tvDevice) VideoRoute.DIRECT else VideoRoute.EFFECTS, vm.videoRoute)
            }
            ui.onNodeWithText("4:3").assertIsSelected()
            // STATE_READY can precede the first buffer on the new SurfaceView. Wait for the
            // post-seek frame, otherwise the baseline can include the old letterbox bars.
            val rendered = CountDownLatch(1)
            val listener = object : Player.Listener {
                override fun onRenderedFirstFrame() { rendered.countDown() }
            }
            ui.runOnIdle {
                vm.player!!.run {
                    pause()
                    setPlaybackSpeed(1.25f)
                    trackSelectionParameters = trackSelectionParameters.buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
                    addListener(listener)
                    seekTo(5_000)
                }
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
                    assertEquals(VideoRoute.EFFECTS, vm.videoRoute)
                    assertFalse(vm.directOnly)
                    assertEquals(1.25f, vm.player!!.playbackParameters.speed, .001f)
                    assertTrue(C.TRACK_TYPE_TEXT in vm.player!!.trackSelectionParameters.disabledTrackTypes)
                    assertFalse(vm.player!!.playWhenReady)
                    assertEquals(5_000L, vm.player!!.currentPosition)
                }
                Log.i("CrtTest", "${mode.name} blue MAE vs original = ${difference(original, changed)}")
                previous = changed
            }
            if (ui.activity.tvDevice) {
                ui.onNodeWithText(CrtMode.G200.title).performScrollTo().performClick()
                ready()
                ui.onNodeWithContentDescription("Strength").assertDoesNotExist()
                ui.onNodeWithContentDescription("Corner falloff").assertDoesNotExist()
                val toggle = ui.onNodeWithText("CRT").performScrollTo().assertIsOn()
                toggle.performSemanticsAction(SemanticsActions.RequestFocus)
                toggle.assertIsFocused()
                key(KeyEvent.KEYCODE_DPAD_CENTER)
                ready()
                toggle.assertIsOff()
                toggle.assertIsFocused()
                ui.runOnIdle {
                    assertEquals(VideoRoute.DIRECT, vm.videoRoute)
                    assertEquals(1.25f, vm.player!!.playbackParameters.speed, .001f)
                    assertTrue(C.TRACK_TYPE_TEXT in vm.player!!.trackSelectionParameters.disabledTrackTypes)
                    val restored = MainViewModel(ui.activity.application)
                    assertFalse(restored.picture.filtered)
                    assertEquals(CrtMode.G200, restored.lastCrt)
                }
                sample { difference(original, it) < .5 }
                key(KeyEvent.KEYCODE_DPAD_CENTER)
                ready()
                toggle.assertIsOn()
                toggle.assertIsFocused()
                sample { difference(original, it) > .5 }
                ui.runOnIdle {
                    assertEquals(CrtMode.G200, settings.picture.mode)
                    assertEquals(VideoRoute.EFFECTS, vm.videoRoute)
                    assertFalse(vm.player!!.playWhenReady)
                    assertEquals(5_000L, vm.player!!.currentPosition)
                }
                key(KeyEvent.KEYCODE_DPAD_CENTER)
            } else {
                ui.onNodeWithContentDescription("Strength").performScrollTo()
                    .performSemanticsAction(SemanticsActions.SetProgress) { assertTrue(it(0f)) }
                ready()
                sample { difference(original, it) < .5 }
                ui.runOnIdle { assertEquals(0, settings.picture.strength) }
                ui.onNodeWithContentDescription("Strength")
                    .performSemanticsAction(SemanticsActions.SetProgress) { assertTrue(it(100f)) }
                ready()
                sample { difference(original, it) > .5 }
                ui.onNodeWithText("Original", substring = false).performScrollTo().performClick()
            }
            ready()
            val restored = sample { difference(original, it) < .5 }
            Log.i("CrtTest", "Original restored MAE = ${difference(original, restored)}")
            ui.onNodeWithText("Done").performClick()
            ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() }
            ui.onNodeWithText("CMediaPlayer").assertIsDisplayed()
            ui.runOnIdle { assertNull(vm.player) }
        } finally {
            ui.runOnUiThread { restorePicture(before) }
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
            (settings.picture to settings.lastCrt).also { settings.change(Picture(CrtMode.AFTERGLOW, shape = FrameShape.WIDE)) }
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
            ui.runOnUiThread { restorePicture(before) }
        }
    }
}
