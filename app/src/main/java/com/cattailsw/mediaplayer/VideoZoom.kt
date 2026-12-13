package com.cattailsw.mediaplayer

/** Video center offset (x, y) in pixels relative to the viewport center. */
data class VideoZoom(val scale: Float = 1f, val x: Float = 0f, val y: Float = 0f) {
    /** Focus is the previous centroid measured from the top left. Pan is its displacement. */
    fun transform(
        factor: Float,
        focusX: Float,
        focusY: Float,
        panX: Float,
        panY: Float,
        width: Int,
        height: Int,
        aspect: Float,
    ): VideoZoom {
        if (width <= 0 || height <= 0 || !aspect.isFinite() || aspect <= 0f) return VideoZoom()
        if (scale !in 1f..4f || !x.isFinite() || !y.isFinite()) return VideoZoom()
        if (!factor.isFinite() || factor <= 0f || !focusX.isFinite() || !focusY.isFinite() ||
            !panX.isFinite() || !panY.isFinite()
        ) return this

        val nextScale = (scale.toDouble() * factor).coerceIn(1.0, 4.0).toFloat()
        if (nextScale == 1f) return VideoZoom()
        val ratio = nextScale.toDouble() / scale
        val w = width.toDouble()
        val h = height.toDouble()
        val fittedWidth = minOf(w, h * aspect)
        val fittedHeight = minOf(h, w / aspect)

        fun offset(old: Float, focus: Float, pan: Float, viewport: Double, fitted: Double): Float {
            val limit = (fitted * nextScale - viewport) / 2.0
            if (limit <= 0.0) return 0f
            // Keep the same video point under the moving centroid, even at the zoom cap.
            val previous = if (scale == 1f) 0f else old
            val moved = previous * ratio + (focus - viewport / 2.0) * (1.0 - ratio) + pan
            return moved.coerceIn(-limit, limit).toFloat()
        }

        return VideoZoom(
            nextScale,
            offset(x, focusX, panX, w, fittedWidth),
            offset(y, focusY, panY, h, fittedHeight),
        )
    }
}
