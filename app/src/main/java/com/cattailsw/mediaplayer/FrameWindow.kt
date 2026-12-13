package com.cattailsw.mediaplayer

internal data class FrameStats(
    val frames: Int,
    val fps: Double,
    val medianMs: Double?,
    val p95Ms: Double?,
    val maxMs: Double?,
)

/** Draw timestamps from System.nanoTime(), including both window boundaries. */
internal class FrameWindow(val startNs: Long) {
    // 15 s at 240 fps needs 3,600 slots. Keep the GL path allocation-free.
    private val offsets = LongArray(4096)
    private var size = 0
    private var firstOverflowNs = -1L

    @Synchronized
    fun record(nowNs: Long) {
        val offset = nowNs - startNs
        if (offset < 0 || (size > 0 && offset <= offsets[size - 1])) return
        if (size < offsets.size) {
            offsets[size++] = offset
        } else if (firstOverflowNs < 0) {
            firstOverflowNs = offset
        }
    }

    /** Fail only if the requested window includes a draw that did not fit. */
    @Synchronized
    fun finish(endNs: Long): FrameStats {
        val elapsed = endNs - startNs
        if (elapsed <= 0) return FrameStats(0, 0.0, null, null, null)
        check(firstOverflowNs < 0 || firstOverflowNs > elapsed) { "FrameWindow capacity exceeded" }

        var frames = size
        while (frames > 0 && offsets[frames - 1] > elapsed) frames--
        val fps = frames * 1_000_000_000.0 / elapsed
        if (frames < 2) return FrameStats(frames, fps, null, null, null)

        val gaps = LongArray(frames - 1) { offsets[it + 1] - offsets[it] }
        gaps.sort()
        val n = gaps.size
        val medianNs = (gaps[(n - 1) / 2].toDouble() + gaps[n / 2]) / 2
        val p95Ns = gaps[(95 * n - 1) / 100] // Nearest rank.
        return FrameStats(frames, fps, medianNs / 1e6, p95Ns / 1e6, gaps.last() / 1e6)
    }
}
