package com.cattailsw.mediaplayer

import org.junit.Assert.*
import org.junit.Test

class TvGrilleTest {
    private fun TvGrille.code(row: Int, index: Int, channel: Int) =
        bytes.get((row * length + index) * 4 + channel).toInt() and 255

    private fun TvGrille.prepare(mask: Float = .65f, scan: Float = .5f, absorption: Float = .35f) =
        update(floatArrayOf(width / 6f, .24f, 3f, 1f), width.toFloat(), height.toFloat(),
            height, mask, scan, absorption, .4f)

    @Test fun fullHdPreservesAverageLightAndBoundsEveryChannel() {
        val table = TvGrille(1920, 1080)
        table.prepare()
        assertEquals(15360, table.bytes.remaining())
        for (channel in 0..2) {
            val stripe = (0 until table.width).map { table.code(0, it, channel) }
            assertEquals(64.0, stripe.average(), 1.0)
            assertTrue(stripe.max() - stripe.min() > 40)
            assertTrue(stripe.indices.all { stripe[it] <= table.code(0, it, 3) })
        }
        assertTrue(table.code(1, 0, 0) < table.code(1, 1, 0))
        assertTrue(table.code(1, 0, 0) < table.code(1, 0, 1))
        assertTrue(table.code(1, 1, 0) > table.code(1, 1, 1))
        assertEquals(listOf(269, 270, 809, 810), (0 until table.height).filter { table.code(1, it, 3) < 255 })
    }

    @Test fun portraitAndRepeatedUpdatesRespectRowStride() {
        val table = TvGrille(721, 1280)
        table.prepare()
        table.prepare(0f, 0f, 0f)
        assertEquals(0, table.bytes.position())
        assertEquals(1280 * 8, table.bytes.remaining())
        for (i in 0 until table.width) for (c in 0..3) assertEquals(64, table.code(0, i, c))
        for (i in 0 until table.height) {
            for (c in 0..2) assertEquals(128, table.code(1, i, c))
            assertEquals(255, table.code(1, i, 3))
        }
    }

    @Test fun matchTheTvOutputWithoutThrowingAwayMobileOrNativeUhdDetail() {
        assertEquals(1.0, workingScale(1600, 1200, true, 1920, 1080), .00001)
        assertEquals(.5, workingScale(3840, 2160, true, 1920, 1080), .00001)
        assertEquals(.5, workingScale(2160, 3840, true, 1920, 1080), .00001)
        assertEquals(1.0, workingScale(3840, 2160, true, 3840, 2160), .00001)
        assertEquals(1.0, workingScale(3840, 2160, false, 1920, 1080), .00001)
        assertEquals(1.0, workingScale(1920, 1080, true, 1920, 1080), .00001)
        assertEquals(3.0, workingScale(480, 360, true, 1920, 1080), .00001)
    }

    @Test fun tvRecoversLastPresetWithoutRestoringInvisibleSliders() {
        val saved = Picture(CrtMode.T966, 14, 95, FrameShape.CLASSIC)
        assertEquals(Picture(CrtMode.T966, shape = FrameShape.CLASSIC), saved.forTv())
        assertEquals(CrtMode.T966, saved.preferredCrt("G200"))
        val zero = saved.copy(strength = 0)
        assertEquals(CrtMode.T966, zero.preferredCrt("G200"))
        val off = zero.forTv()
        assertEquals(Picture(shape = FrameShape.CLASSIC), off)
        assertEquals(CrtMode.G200, off.preferredCrt("G200"))
        for (bad in listOf(null, "ORIGINAL", "UNKNOWN")) assertEquals(CrtMode.FD, off.preferredCrt(bad))
    }
}
