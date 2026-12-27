package com.cattailsw.mediaplayer

import org.junit.Assert.*
import org.junit.Test

class CenterKeyReplayTest {
    private class FakeReplayPlayer(
        override var ended: Boolean = true,
        override var playWhenReady: Boolean = true,
        private val onSeek: (FakeReplayPlayer) -> Unit = {},
    ) : ReplayTarget {
        var seekCount = 0
            private set
        var playCount = 0
            private set
        var pauseCount = 0
            private set

        override fun seekToDefaultPosition() {
            seekCount++
            onSeek(this)
        }

        override fun play() {
            playCount++
            playWhenReady = true
        }

        override fun pause() {
            pauseCount++
            playWhenReady = false
        }
    }

    @Test fun endedReplaysInsteadOfPausingOnSynchronousSeekTransition() {
        // ExoPlayer can move STATE_ENDED -> STATE_BUFFERING inside seekToDefaultPosition().
        val target = FakeReplayPlayer(ended = true, playWhenReady = true) { it.ended = false }
        assertTrue(onCenterKey(target, 0))
        assertEquals(1, target.seekCount)
        assertEquals(1, target.playCount)
        assertEquals(0, target.pauseCount)
        assertTrue(target.playWhenReady)
    }

    @Test fun endedReplaysWhenPlayWhenReadyWasFalse() {
        val target = FakeReplayPlayer(ended = true, playWhenReady = false) { it.ended = false }
        assertTrue(onCenterKey(target, 0))
        assertEquals(1, target.seekCount)
        assertEquals(1, target.playCount)
        assertEquals(0, target.pauseCount)
        assertTrue(target.playWhenReady)
    }

    @Test fun endedReplaysEvenWhenSeekDoesNotChangeStateSynchronously() {
        val target = FakeReplayPlayer(ended = true, playWhenReady = true)
        assertTrue(onCenterKey(target, 0))
        assertEquals(1, target.seekCount)
        assertEquals(1, target.playCount)
        assertEquals(0, target.pauseCount)
    }

    @Test fun ordinaryPlayAndPauseStillToggle() {
        val playing = FakeReplayPlayer(ended = false, playWhenReady = true)
        assertTrue(onCenterKey(playing, 0))
        assertEquals(0, playing.seekCount)
        assertEquals(0, playing.playCount)
        assertEquals(1, playing.pauseCount)
        assertFalse(playing.playWhenReady)

        val paused = FakeReplayPlayer(ended = false, playWhenReady = false)
        assertTrue(onCenterKey(paused, 0))
        assertEquals(0, paused.seekCount)
        assertEquals(1, paused.playCount)
        assertEquals(0, paused.pauseCount)
        assertTrue(paused.playWhenReady)
    }

    @Test fun keyRepeatDoesNotRestartOrToggle() {
        for (repeat in 1..5) {
            val target = FakeReplayPlayer(ended = true, playWhenReady = true) { it.ended = false }
            assertFalse(onCenterKey(target, repeat))
            assertEquals(0, target.seekCount)
            assertEquals(0, target.playCount)
            assertEquals(0, target.pauseCount)
        }
    }
}
