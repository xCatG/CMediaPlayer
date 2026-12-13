package com.cattailsw.mediaplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameWindowTest {
    private val ms = 1_000_000L

    @Test fun zeroAndOneDrawHaveNoIntervals() {
        val window = FrameWindow(0L)
        assertEquals(FrameStats(0, 0.0, null, null, null), window.finish(2_000 * ms))
        window.record(500 * ms)
        assertEquals(FrameStats(1, 0.5, null, null, null), window.finish(2_000 * ms))
    }

    @Test fun irregularIntervalsUseBothMiddleValues() {
        val window = FrameWindow(0L)
        for (t in intArrayOf(0, 10, 50, 60, 80)) window.record(t * ms)
        assertEquals(FrameStats(5, 50.0, 15.0, 40.0, 40.0), window.finish(100 * ms))
    }

    @Test fun nearestRankSeparatesP95FromWorstStall() {
        val window = FrameWindow(0L)
        for (t in 0..18) window.record(t * 10 * ms)
        window.record(210 * ms)
        window.record(300 * ms)
        assertEquals(FrameStats(21, 70.0, 10.0, 30.0, 90.0), window.finish(300 * ms))
    }

    @Test fun fpsIncludesIdleTimeBeforeAndAfterDraws() {
        val window = FrameWindow(100 * ms)
        window.record(500 * ms)
        window.record(520 * ms)
        window.record(1_101 * ms)
        assertEquals(FrameStats(2, 2.0, 20.0, 20.0, 20.0), window.finish(1_100 * ms))
    }

    @Test fun ignoresInvalidTimesAndHandlesNonpositiveDuration() {
        val window = FrameWindow(100 * ms)
        for (t in intArrayOf(99, 100, 120, 120, 110, 130, 201)) window.record(t * ms)
        val empty = FrameStats(0, 0.0, null, null, null)
        assertEquals(empty, window.finish(99 * ms))
        assertEquals(empty, window.finish(100 * ms))
        assertEquals(FrameStats(3, 30.0, 15.0, 20.0, 20.0), window.finish(200 * ms))
    }

    @Test fun thirtyFpsForFifteenSeconds() {
        val window = FrameWindow(0L)
        repeat(450) { window.record(it * 1_000_000_000L / 30) }
        val stats = window.finish(15_000 * ms)
        assertEquals(450, stats.frames)
        assertEquals(30.0, stats.fps, 0.0)
        assertEquals(1000.0 / 30, stats.medianMs!!, 0.000001)
        assertEquals(1000.0 / 30, stats.p95Ms!!, 0.000001)
        assertEquals(1000.0 / 30, stats.maxMs!!, 0.000001)
    }

    @Test fun fullRateFitsEvenWithLaterOverflow() {
        val window = FrameWindow(0L)
        repeat(5_000) { window.record(it * 1_000_000_000L / 240) }
        assertEquals(3_600, window.finish(15_000 * ms - 1).frames)
    }

    @Test fun overflowIsReportedAtFinish() {
        val window = FrameWindow(0L)
        repeat(4_098) { window.record(it * ms) }
        assertEquals(4_096, window.finish(4_095 * ms).frames)
        val failure = runCatching { window.finish(4_096 * ms) }.exceptionOrNull()
        assertTrue(failure is IllegalStateException)
    }
}
