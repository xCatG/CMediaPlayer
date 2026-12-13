package com.cattailsw.mediaplayer

import org.junit.Assert.assertEquals
import org.junit.Test

class VideoZoomTest {
    private fun assertZoom(expected: VideoZoom, actual: VideoZoom) {
        assertEquals(expected.scale, actual.scale, 0.0001f)
        assertEquals(expected.x, actual.x, 0.0001f)
        assertEquals(expected.y, actual.y, 0.0001f)
    }

    @Test
    fun offCenterPinchUsesPreviousFocusAndAddsPanOnce() {
        val zoom = VideoZoom().transform(2f, 600f, 100f, 30f, -15f, 800, 400, 2f)
        assertZoom(VideoZoom(2f, -170f, 85f), zoom)
    }

    @Test
    fun reversePinchFromMovedFocusRestoresPriorZoomAndOffset() {
        val start = VideoZoom(2f, 40f, -30f)
        val zoom = start.transform(1.5f, 600f, 100f, 20f, 10f, 800, 400, 2f)
        assertZoom(VideoZoom(3f, -20f, 15f), zoom)
        assertZoom(start, zoom.transform(2f / 3f, 620f, 110f, -20f, -10f, 800, 400, 2f))
    }

    @Test
    fun letterboxedVideoOnlyPansVerticallyOnceItExceedsViewportHeight() {
        // 800 x 400 fitted in 800 x 600.
        fun drag(scale: Float) = VideoZoom().transform(scale, 400f, 300f, 999f, -999f, 800, 600, 2f)
        assertZoom(VideoZoom(1.25f, 100f, 0f), drag(1.25f))
        assertZoom(VideoZoom(1.5f, 200f, 0f), drag(1.5f))
        val zoom = drag(2f)
        assertZoom(VideoZoom(2f, 400f, -100f), zoom)
        assertZoom(VideoZoom(2f, -400f, 100f), zoom.transform(1f, 0f, 0f, -999f, 999f, 800, 600, 2f))
        assertZoom(VideoZoom(1.25f, 100f, 0f), zoom.transform(0.625f, 400f, 300f, 0f, 0f, 800, 600, 2f))
    }

    @Test
    fun pillarboxedVideoCentersShortAxisAndBoundsPanByFittedWidth() {
        // 600 x 600 fitted in 800 x 600.
        fun drag(scale: Float) = VideoZoom().transform(scale, 400f, 300f, -999f, 999f, 800, 600, 1f)
        assertZoom(VideoZoom(1.25f, 0f, 75f), drag(1.25f))
        assertZoom(VideoZoom(2f, -200f, 300f), drag(2f))
    }

    @Test
    fun zoomCapUsesEffectiveFactorAndStillAllowsPan() {
        val start = VideoZoom(2f, 40f, -30f)
        val capped = start.transform(Float.MAX_VALUE, 600f, 100f, 0f, 0f, 800, 400, 2f)
        assertZoom(VideoZoom(4f, -120f, 40f), capped)
        assertZoom(VideoZoom(4f, -110f, 20f), capped.transform(2f, 50f, 10f, 10f, -20f, 800, 400, 2f))
    }

    @Test
    fun minimumScaleAlwaysResetsCenterEvenWithPan() {
        val start = VideoZoom(2f, 100f, 50f)
        for (factor in listOf(0.5f, Float.MIN_VALUE)) {
            assertEquals(VideoZoom(), start.transform(factor, 0f, 100f, 80f, -90f, 800, 400, 2f))
        }
    }

    @Test
    fun missingOrInvalidGeometryResetsZoom() {
        val start = VideoZoom(2f, 50f, 25f)
        fun resize(w: Int, h: Int, aspect: Float) = start.transform(1f, 0f, 0f, 0f, 0f, w, h, aspect)
        for (size in listOf(0, -1)) {
            assertEquals(VideoZoom(), resize(size, 400, 2f))
            assertEquals(VideoZoom(), resize(800, size, 2f))
        }
        for (aspect in listOf(0f, -1f, Float.NaN, Float.POSITIVE_INFINITY)) {
            assertEquals(VideoZoom(), resize(800, 400, aspect))
        }
    }

    @Test
    fun ignoresInvalidGesturesAndBoundsExtremeFiniteInput() {
        val start = VideoZoom(2f, 50f, 25f)
        for (factor in listOf(0f, -1f, Float.NaN, Float.POSITIVE_INFINITY)) {
            assertEquals(start, start.transform(factor, 0f, 0f, 5f, 5f, 800, 400, 2f))
        }
        assertEquals(start, start.transform(2f, Float.NaN, 0f, 0f, 0f, 800, 400, 2f))
        assertEquals(start, start.transform(2f, 0f, 0f, 0f, Float.NEGATIVE_INFINITY, 800, 400, 2f))
        val huge = Float.MAX_VALUE
        assertZoom(VideoZoom(4f, -1200f, 600f), VideoZoom().transform(4f, huge, -huge, huge, -huge, 800, 400, 2f))
    }
}
