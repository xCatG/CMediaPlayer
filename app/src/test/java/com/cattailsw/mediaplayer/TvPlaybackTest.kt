package com.cattailsw.mediaplayer

import org.junit.Assert.*
import org.junit.Test

class TvPlaybackTest {
    @Test fun onlyUnfilteredTvAndFailureRecoveryBypassEffects() {
        for (mode in CrtMode.entries) for (strength in listOf(0, 100)) {
            val picture = Picture(mode, strength, shape = FrameShape.WIDE)
            assertEquals(if (mode == CrtMode.ORIGINAL || strength == 0) VideoRoute.DIRECT
                else VideoRoute.EFFECTS, videoRoute(true, picture, false))
            assertEquals(VideoRoute.EFFECTS, videoRoute(false, picture, false))
            for (tv in listOf(false, true))
                assertEquals(VideoRoute.DIRECT, videoRoute(tv, picture, true))
        }
    }

    @Test fun neverAutoRestartLiveOrUnseekableVideo() {
        assertTrue(canSwitchVideoRoute(true, false, false))
        assertFalse(canSwitchVideoRoute(false, false, false))
        assertFalse(canSwitchVideoRoute(true, true, false))
        assertFalse(canSwitchVideoRoute(true, false, true))
        assertFalse(canSwitchVideoRoute(false, true, true))
    }

    @Test fun classicMasksPreserveChannelMeansAndPeakBounds() {
        for ((pattern, strength) in listOf(0 to .46f, 0 to .56f, 1 to .55f, 2 to .36f)) {
            val tile = TvClassicMask(pattern, strength)
            assertEquals(6, tile.width)
            assertEquals(listOf(1, 5, 3)[pattern], tile.height)
            val pixels = tile.width * tile.height
            assertEquals(4 * pixels, tile.bytes.remaining())
            fun gain(i: Int, c: Int) = tile.bytes.get(4 * i + c).toInt() and 255
            for (c in 0..2) {
                val values = (0 until pixels).map { gain(it, c) }
                assertEquals(128.0, values.average(), .5)
                assertEquals(gain(0, 3), values.max())
            }
            for (i in 0 until pixels) {
                val primary = i % 3
                assertEquals(gain(0, 3), gain(i, 3))
                assertTrue(gain(i, primary) > gain(i, (primary + 1) % 3))
            }
            if (pattern == 1) assertTrue(gain(0, 0) < gain(3, 0))
            if (pattern == 2) assertTrue(gain(0, 0) < gain(1, 1))
        }
    }

    @Test fun benchmarkStoresOnlyDecoderComponentsAndValidCounterChanges() {
        for (component in listOf("c2.android.mpeg2.decoder", "OMX.vendor.video.decoder.mpeg2",
                "c2.example.mpeg2.decoder.secure"))
            assertEquals(component, benchmarkDecoder(component))
        for (value in listOf(null, "http://server/video", "c2.file.name/path", "c2.a.123?key=value",
                "OMX.a.name\n", "c2.a." + "x".repeat(124), "Title", "c2..mpeg2"))
            assertNull(benchmarkDecoder(value))
        assertEquals(4, counterDelta(5, 9))
        assertEquals(0, counterDelta(5, 5))
        assertNull(counterDelta(20, 3))
        assertNull(counterDelta(-1, 0))
    }
}
